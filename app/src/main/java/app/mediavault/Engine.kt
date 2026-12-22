package app.mediavault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.*
import okhttp3.*
import org.json.JSONObject
import java.io.*
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

class Problem(val hint:String):Exception(hint)
data class Track(val url:String,val video:Boolean,val audio:Boolean,val height:Int,val size:Long,val headers:Map<String,String>,val codec:String="")
data class Preview(val title:String,val seconds:Int,val thumb:String,val tracks:List<Track>,val direct:Boolean=false,val original:String?=null) {
    val createdNanos=System.nanoTime()
    private val audioOnly=tracks.filter { it.audio && !it.video }
    private fun preferred(ext:String)=audioOnly.lastOrNull { Speed.canCopy(ext,it.codec) }
        ?: audioOnly.lastOrNull() ?: tracks.filter { it.audio }.minByOrNull {
            if(it.size>0) it.size else Long.MAX_VALUE
        }
    val audio=preferred("m4a")
    val choices = linkedMapOf<String,List<Track>>().apply {
        if(original!=null) put(original.uppercase(),tracks)
        tracks.filter { it.video && it.height<=2160 }.sortedByDescending { it.height }.forEach { t ->
            val label=if(t.height>0) "${t.height}p" else "Original p"
            if(t.audio || audio==null || !audio.video) putIfAbsent(label,listOfNotNull(t,audio?.takeUnless { t.audio }))
        }
        audio?.let { put("M4A",listOf(it)) }
        preferred("mp3")?.let { put("MP3",listOf(it)) }
    }
}

object Engine {
    val client=OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
        .dns(object:Dns {
            override fun lookup(hostname:String):List<InetAddress> {
                if(Protection.rules?.threats?.blocks(hostname)==true) throw Problem("Blocked threat domain.")
                return InetAddress.getAllByName(hostname)
                .filter(Policy::publicIp).ifEmpty { throw UnknownHostException() }
            }
        })
        .followRedirects(false).followSslRedirects(false)
        .readTimeout(30,TimeUnit.SECONDS).build()

    fun fetch(url:String,headers:Map<String,String> = emptyMap()):Response {
        var next=Policy.url(url)
        var forwardHeaders=true
        repeat(6) {
            if(Protection.rules?.threats?.blocks(browserHost(next))==true) throw Problem("Blocked threat domain.")
            val req=Request.Builder().url(next).header("Accept-Encoding","identity")
            if(forwardHeaders) headers.forEach { (name,value)-> req.header(name,value) }
            val r=client.newCall(req.build()).execute()
            if(!r.isRedirect) return r
            r.use {
                val location=it.header("Location") ?: throw IOException()
                val redirect=it.request.url.resolve(location) ?: throw IOException()
                if(redirect.host!=it.request.url.host) forwardHeaders=false
                next=Policy.url(redirect.toString())
            }
        }
        throw Problem("Too many redirects.")
    }

    suspend fun thumbnail(url:String):Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            fetch(url).use { r ->
                require(r.isSuccessful)
                val body=r.body ?: return@use null
                if(body.contentLength()>2097152) return@use null
                val buf=ByteArray(if(body.contentLength() in 1L..2097152L) body.contentLength().toInt() else 2097152)
                var n=0
                val input=body.byteStream()
                while(n<buf.size) {
                    val k=input.read(buf,n,buf.size-n)
                    if(k<0) break
                    n+=k
                }
                val scan=LocalScan(Protection.rules?.hashes ?: return@use null)
                scan.add(buf,n)
                if(scan.finding()!=null) return@use null
                val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                BitmapFactory.decodeByteArray(buf,0,n,opts)
                require(opts.outWidth in 1..5000 && opts.outHeight in 1..5000)
                opts.inJustDecodeBounds=false
                while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize>800)
                    opts.inSampleSize*=2
                BitmapFactory.decodeByteArray(buf,0,n,opts)
            }
        }.getOrNull()
    }

    private suspend fun run(c:Context,dir:File,args:List<String>,timeout:Long):String = coroutineScope {
        val base=File(c.noBackupFilesDir,"youtubedl-android/packages")
        val python="$base/python/usr"
        val pb=ProcessBuilder(args).directory(dir).redirectError(ProcessBuilder.Redirect.to(File("/dev/null")))
        pb.environment().apply {
            put("LD_LIBRARY_PATH","$python/lib:$base/ffmpeg/usr/lib")
            put("SSL_CERT_FILE","$python/etc/tls/cert.pem")
            put("PYTHONHOME",python)
            put("HOME",dir.path)
            put("TMPDIR",c.cacheDir.path)
        }
        val p=pb.start()
        val read=async(Dispatchers.IO) {
            val stream=ByteArrayOutputStream()
            val bytes=ByteArray(8192)
            p.inputStream.use { input ->
                while(true) {
                    val n=input.read(bytes)
                    if(n<0) break
                    if(stream.size()+n>4000000) throw Problem("Response too large.")
                    stream.write(bytes,0,n)
                }
            }
            stream.toString("UTF-8")
        }
        try {
            val end=android.os.SystemClock.elapsedRealtime()+timeout
            while(p.isAlive) {
                if(android.os.SystemClock.elapsedRealtime()>end) throw IOException("Timeout")
                delay(150)
            }
            if(p.exitValue()!=0) throw Problem(if(timeout>100000) "Conversion failed. Try another format." else
                "No accessible media. This site may require sign-in or block downloads.")
            read.await()
        } finally { if(p.isAlive) p.destroyForcibly() }
    }

    suspend fun inspect(c:Context,url:String):Preview=withContext(Dispatchers.IO) {
        Policy.url(url)
        val parsed=Request.Builder().url(url).build().url
        client.dns.lookup(parsed.host)
        val name=parsed.pathSegments.last()
        val ext=name.substringAfterLast('.', "").lowercase()
        if(ext in Formats.original) {
            val source=Track(url,false,false,0,0,emptyMap())
            return@withContext Preview(Policy.safeTitle(name.substringBeforeLast('.')),0,"",listOf(source),true,ext)
        }
        if(ext in listOf("mp4","m4a","mp3","ogg","opus","wav","flac","aac")) {
            val direct=fetch(url).use { r ->
                if(r.code!=200) return@use null
                val bytes=ByteArray(16)
                val body=r.body ?: return@use null
                DataInputStream(body.byteStream()).readFully(bytes)
                if(!Policy.media(bytes)) return@use null
                val track=Track(url,ext=="mp4",true,0,body.contentLength(),emptyMap())
                Preview(Policy.safeTitle(name.substringBeforeLast('.')),0,"",listOf(track),direct=true)
            }
            if(direct!=null) return@withContext direct
        }
        val json=metadata(c,url,false)
        val formats=json.getJSONArray("formats")
        val tracks=buildList {
            for(i in 0 until formats.length()) {
                val f=formats.getJSONObject(i)
                val src=runCatching { Policy.url(f.getString("url")) }.getOrNull() ?: continue
                val ext=f.optString("ext")
                val video=f.optString("vcodec")!="none" && ext !in listOf("mp3","m4a","ogg","opus","flac","wav","aac")
                val audio=f.optString("acodec")!="none"
                if(video && ext!="mp4") continue
                val h=f.optJSONObject("http_headers")
                val headers=mutableMapOf<String,String>()
                for(name in listOf("User-Agent","Accept")) {
                    val value=h?.optString(name).orEmpty()
                    if(value.isNotEmpty() && value.all { it in ' '..'~' }) headers[name]=value
                }
                add(Track(src,video,audio,f.optInt("height"),f.optLong("filesize",f.optLong("filesize_approx")),headers,f.optString("acodec")))
            }
        }
        val preview=Preview(Policy.safeTitle(json.optString("title","Media")),json.optInt("duration"),json.optString("thumbnail"),tracks)
        if(preview.choices.isEmpty()) throw Problem("No supported HTTPS file found. Live, protected and segmented streams are unavailable.")
        preview
    }



    private suspend fun metadata(c:Context,url:String,playlist:Boolean):JSONObject {
        YoutubeDL.init(c)
        val bin=c.applicationInfo.nativeLibraryDir
        val script=c.assets.open("resolve.py").bufferedReader().use { it.readText() }
        val archive=File(c.noBackupFilesDir,"youtubedl-android/yt-dlp/yt-dlp")
        // The library normally keeps a previous version after an APK upgrade.
        synchronized(this@Engine) {
            val stamp=File(archive.parentFile,"bundled-version")
            val version=c.packageManager.getPackageInfo(c.packageName,0).longVersionCode.toString()
            if(!stamp.exists() || stamp.readText()!=version) {
                val temp=File(archive.parentFile,"new.zip")
                c.resources.openRawResource(R.raw.ytdlp).use { src -> temp.outputStream().use { src.copyTo(it) } }
                check(temp.renameTo(archive))
                stamp.writeText(version)
            }
        }
        val args=listOf("$bin/libpython.so","-B","-c",script,ExtractorUpdates.active(c,archive).path,"$bin/libqjs.so",url)
        val raw=run(c,c.cacheDir,if(playlist) args+"playlist" else args,75000)
        return JSONObject(raw.trim().lines().last())
    }

    suspend fun playlist(c:Context,url:String):List<Candidate> = withContext(Dispatchers.IO) {
        val link=Policy.url(url)
        client.dns.lookup(Request.Builder().url(link).build().url.host)
        val entries=metadata(c,link,true).getJSONArray("entries")
        buildList {
            for(i in 0 until minOf(QueuePlan.LIMIT,entries.length())) {
                val row=entries.getJSONArray(i)
                val src=runCatching { Policy.url(row.getString(0)) }.getOrNull() ?: continue
                add(Candidate(src,Policy.safeTitle(row.getString(1))))
            }
        }.distinctBy { it.url }
    }

    private fun audioMime(file:File):String {
        val reader=android.media.MediaExtractor()
        return try {
            reader.setDataSource(file.path)
            (0 until reader.trackCount).mapNotNull {
                reader.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)
            }.firstOrNull { it.startsWith("audio/") }.orEmpty()
        } catch(_:Exception) { "" } finally { reader.release() }
    }

    suspend fun convert(c:Context,d:File,inputs:List<File>,out:File,codec:String) {
        FFmpeg.init(c)
        val cmd=mutableListOf(c.applicationInfo.nativeLibraryDir+"/libffmpeg.so","-nostdin","-y","-v","error")
        for(file in inputs) cmd+=listOf("-protocol_whitelist","file","-format_whitelist","mov,mp4,m4a,3gp,3g2,mj2,matroska,webm,mp3,aac,ogg,wav,flac","-i",file.path)
        cmd+=listOf("-map_metadata","-1","-map_chapters","-1","-sn","-dn")
        if(out.extension=="mp4") {
            cmd+=listOf("-map","0:v:0","-map",if(inputs.size>1)"1:a:0" else "0:a:0?","-c:v","copy")
        } else cmd+=listOf("-vn","-map","0:a:0")
        val actual=if(codec in setOf("","null","unknown")) audioMime(inputs.last()) else codec
        if(Speed.canCopy(out.extension,actual)) {
            try {
                run(c,d,cmd+listOf("-c:a","copy",out.path),3600000)
                return
            } catch(_:Problem) {
                // A container can reject an otherwise compatible stream. Retry with encoding.
                out.delete()
            }
        }
        cmd+=listOf("-c:a",if(out.extension=="mp3") "libmp3lame" else "aac")
        if(out.extension!="mp4") cmd+=listOf("-b:a","192k")
        run(c,d,cmd+out.path,3600000)
    }
}
