package app.mediavault

import android.app.*
import android.content.Context
import android.content.pm.ServiceInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import java.io.*
import java.util.concurrent.TimeUnit

val Context.prefs get()=getSharedPreferences("settings",Context.MODE_PRIVATE)

fun schedule(c:Context,item:Item,direct:Boolean=false,delayMs:Long=0) {
    val constraints=Constraints.Builder().apply {
        if(c.prefs.getBoolean("wifi",false)) setRequiredNetworkRequest(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),NetworkType.UNMETERED)
        else setRequiredNetworkType(NetworkType.CONNECTED)
    }.build()
    val task=OneTimeWorkRequestBuilder<Transfer>().setInputData(workDataOf("id" to item.id,"direct" to direct))
        .setInitialDelay(delayMs.coerceAtLeast(0),TimeUnit.MILLISECONDS).setConstraints(constraints).addTag(item.id)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,20,TimeUnit.SECONDS).build()
    WorkManager.getInstance(c).enqueueUniqueWork("media-"+item.id,ExistingWorkPolicy.REPLACE,task)
}

private class ExpiredStream:IOException()

class Transfer(val c:Context,p:WorkerParameters):CoroutineWorker(c,p) {
    private val db=VaultDB.items(c)
    private val token=inputData.getString("id")!!
    private val meter=TransferMeter()
    private fun measure(index:Int,count:Long) {
        meter.sample(index,count)?.let { rates[token]=it }
    }
    private val alertId=(token.hashCode() and 0x7fffffff).coerceAtLeast(1)
    private val alertGate=Mutex()
    private var lastAlert=0L
    private var shown=-1
    private fun notification(stage:String,percent:Int):Notification {
        val open=android.content.Intent(c,MainActivity::class.java).setAction("app.mediavault.TRANSFERS")
            .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val tap=PendingIntent.getActivity(c,0,open,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val known=stage=="Downloading" && percent>0
        return Notification.Builder(c,"jobs").setSmallIcon(android.R.drawable.stat_sys_download)
            .setVisibility(Notification.VISIBILITY_SECRET).setOngoing(true).setOnlyAlertOnce(true)
            .setContentTitle("MediaVault").setContentText(if(known) "$stage · $percent%" else stage)
            .setContentIntent(tap).setProgress(100,if(known) percent else 0,!known).build()
    }
    private suspend fun report(stage:String,percent:Int)=alertGate.withLock {
        if(stage=="Downloading" && percent<=shown) return@withLock
        if(stage=="Downloading") shown=percent
        db.progress(token,stage,percent)
        val now=android.os.SystemClock.elapsedRealtime()
        if(stage=="Downloading" && percent>0 && now-lastAlert<1500) return@withLock
        lastAlert=now
        if(android.os.Build.VERSION.SDK_INT<33 ||
            c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)==android.content.pm.PackageManager.PERMISSION_GRANTED) {
            try { c.getSystemService(NotificationManager::class.java).notify(alertId,notification(stage,percent)) }
            catch(_:SecurityException) { /* Notification access can be revoked mid-transfer. */ }
        }
    }
    companion object {
        val rates=java.util.concurrent.ConcurrentHashMap<String,Long>()
        val gate=Mutex()
        private val slots=Semaphore(2)
        private val lanes=Array(32) { Mutex() }
        suspend fun pause(c:Context,item:Item)=gate.withLock {
            if(VaultDB.items(c).pause(item.id)>0) jobs[item.id]?.cancel()
        }
        private val jobs=java.util.concurrent.ConcurrentHashMap<String,Job>()
        suspend fun cancel(c:Context,item:Item)=gate.withLock {
            val db=VaultDB.items(c)
            if(db.get(item.id)?.state in busy+"Paused") {
                db.status(item.id,"Cancelled")
                c.prefs.edit().remove("due"+item.id).apply()
                WorkManager.getInstance(c).cancelUniqueWork("media-"+item.id)
                Speed.recent.take(item.id)
                jobs[item.id]?.cancel()
                withContext(Dispatchers.IO) { item.stage(c).deleteRecursively() }
            }
        }
    }
    private suspend fun active() {
        currentCoroutineContext().ensureActive()
        if(db.get(token)?.state !in busy) throw CancellationException("Inactive download")
    }

    private suspend fun download(track:Track,file:File,index:Int,progress:DownloadProgress,raw:String?) {
        val marker=File(file.path+".etag")
        val resource=TransferPolicy.resource(track.url)
        val saved=if(marker.exists() && marker.length()<=1200) marker.readLines() else emptyList()
        val etag=if(saved.firstOrNull()==resource) saved.getOrNull(1).orEmpty() else ""
        val start=if(TransferPolicy.validTag(etag) && file.length()>=16) file.length() else 0L
        val headers=track.headers.toMutableMap()
        if(start>0) {
            headers["Range"]="bytes=$start-"
            headers["If-Range"]=etag
        }
        Engine.fetch(track.url,headers).use { r ->
            if(r.code==416) { marker.delete();throw IOException() }
            if(r.code in listOf(401,403,404,410)) throw ExpiredStream()
            if(!r.isSuccessful) throw IOException()
            val body=r.body ?: throw IOException()
            val responseTag=r.header("ETag").orEmpty()
            val finalResource=TransferPolicy.resource(r.request.url.toString())
            val target=try {
                if(r.code==206 && saved.getOrNull(2)!=finalResource) throw IOException()
                TransferPolicy.expectedSize(r.code,start,etag,responseTag,
                    r.header("Content-Range"),body.contentLength())
            } catch(e:IOException) { marker.delete(); throw e }
            val resume=r.code==206
            var count=if(resume) start else 0L
            if(target>TransferPolicy.LIMIT) throw Problem("File too large.")
            if(target>0 && file.parentFile!!.usableSpace<target*2-count+TransferPolicy.RESERVE)
                throw Problem("Free up storage and retry.")
            val stream=DataInputStream(body.byteStream())
            val head=ByteArray(if(raw=="txt" && target in 1L..15L) target.toInt() else 16)
            val prefix=if(resume) {
                DataInputStream(file.inputStream()).use { it.readFully(head) }
                head
            } else if(raw=="txt") {
                var n=0
                while(n<head.size) {
                    val amount=stream.read(head,n,head.size-n)
                    if(amount<0) break
                    n+=amount
                }
                head.copyOf(n)
            } else {
                stream.readFully(head)
                head
            }
            val recognized=if(raw==null) Policy.media(prefix) else Formats.match(raw,prefix)
            if(!recognized) throw Problem("Unrecognized media. File blocked.")
            if(!resume && r.code==200 && raw !in Formats.documents && c.prefs.getBoolean("accelerate",true) &&
                Ranges.eligible(target,responseTag,r.header("Accept-Ranges"),r.header("Content-Encoding"))) {
                if(marker.exists() && !marker.delete()) throw IOException()
                val tick=java.util.concurrent.atomic.AtomicLong()
                try {
                    Ranges.receive(file,prefix,stream,target,{ first,end,add ->
                        val extra=if(r.request.url.host==okhttp3.Request.Builder().url(track.url).build().url.host)
                            track.headers else emptyMap()
                        Engine.fetch(r.request.url.toString(),extra+mapOf("Range" to "bytes=$first-${end-1}",
                            "If-Range" to responseTag)).use { peer ->
                            val data=peer.body ?: throw IOException()
                            if(peer.request.url!=r.request.url || peer.header("Content-Encoding","identity")!="identity" ||
                                !Ranges.matches(first,end,target,responseTag,peer.code,peer.header("ETag"),
                                    peer.header("Content-Range"),data.contentLength())) throw IOException()
                            Ranges.copy(file,first,end,data.byteStream(),add)
                        }
                    }) { bytes ->
                        val now=android.os.SystemClock.elapsedRealtime()
                        val old=tick.get()
                        if(now-old>=500 && tick.compareAndSet(old,now)) {
                            active()
                            if(file.parentFile!!.usableSpace<TransferPolicy.RESERVE) throw Problem("Insufficient storage.")
                            measure(index,bytes)
                            progress.update(index,bytes,target)?.let { report("Downloading",it) }
                        }
                    }
                } catch(e:CancellationException) {
                    if(file.length() in 16 until target) marker.writeText("$resource\n$responseTag\n$finalResource")
                    throw e
                }
                progress.update(index,target,target,true)?.let { report("Downloading",it) }
                return
            }
            var last=0L
            FileOutputStream(file,resume).buffered(131072).use { out ->
                if(TransferPolicy.validTag(responseTag))
                    marker.writeText("$resource\n$responseTag\n$finalResource")
                else marker.delete()
                if(!resume) { out.write(prefix); count=prefix.size.toLong() }
                val buffer=ByteArray(65536)
                while(true) {
                    val n=stream.read(buffer)
                    if(n<0) break
                    currentCoroutineContext().ensureActive()
                    if(target>=0 && count+n>target) throw Problem("Unexpected response length.")
                    if(count+n>TransferPolicy.LIMIT) throw Problem("File too large.")
                    out.write(buffer,0,n)
                    count+=n
                    val now=android.os.SystemClock.elapsedRealtime()
                    if(now-last>=500) {
                        last=now
                        active()
                        if(file.parentFile!!.usableSpace<TransferPolicy.RESERVE) throw Problem("Insufficient storage.")
                        measure(index,count)
                        progress.update(index,count,target)?.let { report("Downloading",it) }
                    }
                }
            }
            if(target>=0 && count!=target) throw IOException()
            progress.update(index,count,target,true)?.let { report("Downloading",it) }
        }
    }

    override suspend fun doWork():Result = lanes[token.hashCode() and 31].withLock {
        slots.withPermit { runTransfer() }
    }
    private suspend fun runTransfer():Result=supervisorScope {
        val work=async(Dispatchers.IO,start=CoroutineStart.LAZY) { process() }
        jobs[token]=work
        try {
            work.await()
        } catch(e:CancellationException) {
            currentCoroutineContext().ensureActive()
            Result.success()
        } finally {
            jobs.remove(token,work)
            rates.remove(token)
        }
    }

    private suspend fun process():Result=withContext(Dispatchers.IO) {
        c.prefs.edit().remove("due$token").apply()
        val item=db.get(token) ?: return@withContext Result.success()
        val dir=item.stage(c)
        if(item.state=="Paused") return@withContext Result.success()
        if(item.state !in busy) {
            dir.deleteRecursively()
            return@withContext Result.success()
        }
        var clean=true
        try {
            val manager=c.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("jobs","Downloads",NotificationManager.IMPORTANCE_LOW))
            try {
                setForeground(ForegroundInfo(alertId,notification("Checking",0),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
            } catch(e:IllegalStateException) {
                if(runAttemptCount>=3) throw Problem("Android delayed background work. Open the app and retry.")
                clean=false
                db.progress(token,"Retrying",0)
                return@withContext Result.retry()
            }
            db.progress(token,"Checking",0)
            dir.mkdirs()
            val output=File(dir,"output.${item.ext}")
            val temp=File(dir,"sealed")
            output.delete()
            temp.delete()
            Protection.ready(c)
            val url=item.link()
            suspend fun resolve():List<Track> {
                val preview=Engine.inspect(c,url)
                val selected=QueuePlan.choose(preview.choices.keys,item.format)
                    ?: throw Problem("Requested format unavailable.")
                db.rename(token,Crypto.seal(key,preview.title.toByteArray(),"title$token"))
                return preview.choices.getValue(selected)
            }
            val raw=item.ext.takeIf { it in Formats.original }
            val cached=Speed.recent.take(token)
            val directExt=url.substringBefore('?').substringAfterLast('.').lowercase()
            val fastDirect=item.format=="Best p" && directExt=="mp4" ||
                item.format in setOf("M4A","MP3") && directExt in setOf("m4a","mp3","aac","wav","opus","flac","ogg","mp4")
            var tracks=if(raw!=null || fastDirect || inputData.getBoolean("direct",false)) {
                listOf(Track(url,item.ext=="mp4",true,0,0,emptyMap()))
            } else cached ?: resolve()
            suspend fun fetch(selected:List<Track>):List<File> {
                val progress=DownloadProgress(selected)
                return Speed.fetchTracks(selected) { i,t ->
                    active()
                    val file=File(dir,"source$i")
                    download(t,file,i,progress,raw)
                    file
                }
            }
            val files=try {
                fetch(tracks)
            } catch(e:ExpiredStream) {
                if(cached==null) throw e
                active()
                tracks=resolve()
                fetch(tracks)
            }
            active()
            report("Scanning",100)
            files.forEach { Protection.checkFile(c,it) }
            active()
            if(raw!=null) {
                val file=files.single()
                Formats.validate(raw,file)
                if(raw !in Formats.documents) {
                    val check=MediaExtractor()
                    try {
                        check.setDataSource(file.path)
                        if((0 until check.trackCount).none {
                            check.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/")==true
                        }) throw Problem("Unsupported video.")
                    } catch(e:IOException) {
                        if(raw !in setOf("avi","wmv","mov")) throw Problem("Unsupported video.")
                    } finally { check.release() }
                }
                if(!file.renameTo(output)) throw IOException()
            } else {
                report("Converting",100)
                Engine.convert(c,dir,files,output,tracks.last().codec)
                Protection.checkFile(c,output)
                val extractor=MediaExtractor()
                try {
                    extractor.setDataSource(output.path)
                    val kind=if(item.ext=="mp4") "video/" else "audio/"
                    if((0 until extractor.trackCount).none {
                        extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(kind)==true
                    }) throw Problem("Media validation failed.")
                } finally { extractor.release() }
            }
            active()
            report("Encrypting",100)
            val job=currentCoroutineContext()
            files.forEach { it.delete() }
            if(dir.usableSpace<output.length()+TransferPolicy.RESERVE)
                throw Problem("Free up storage and retry.")
            Crypto.write(key,token,output,temp) { job.ensureActive() }
            gate.withLock {
                active()
                if(!temp.renameTo(item.file(c))) throw IOException()
                db.status(token,"Saved",100,output.length())
            }
        } catch(e:CancellationException) {
            clean=withContext(NonCancellable) { db.get(token)?.state in listOf(null,"Cancelled") }
            throw e
        } catch(e:Exception) {
            if(e is IOException && runAttemptCount<2 && db.get(token)?.state in busy) {
                db.progress(token,"Retrying",0)
                clean=false
                return@withContext Result.retry()
            }
            db.progress(token,if(e is Risk) "Blocked · ${e.reason}" else (e as? Problem)?.hint ?: "Unable to save. Check link, storage and network.",0)
        } finally {
            if(clean) dir.deleteRecursively()
            else {
                File(dir,"output.${item.ext}").delete()
                File(dir,"sealed").delete()
                dir.listFiles()?.filter { it.name.matches(Regex("source[0-9]+")) }?.forEach {
                    if(!File(it.path+".etag").isFile) it.delete()
                }
            }
        }
        Result.success()
    }
}

suspend fun requeue(c:Context,item:Item)=withContext(NonCancellable+Dispatchers.IO) {
    val db=VaultDB.items(c)
    if(db.requeue(item.id,item.state)>0) {
        val due=c.prefs.getLong("due"+item.id,0L)
        try { schedule(c,item,delayMs=due-System.currentTimeMillis()) }
        catch(_:Exception) { db.status(item.id,"Scheduling failed") }
    }
}
