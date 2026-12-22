package app.mediavault

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

object ExtractorUpdates {
    const val BUNDLED="2026.12.12"
    private const val JOB="stable-extractor"
    private val mutex=Mutex()
    private val digest=Regex("[a-f0-9]{64}")
    private fun sha(file:File)=MessageDigest.getInstance("SHA-256").digest(file.readBytes())
        .joinToString("") { "%02x".format(it) }
    private fun archive(c:Context,id:String)=File(c.noBackupFilesDir,"stable-$id.zip")
    fun active(c:Context,bundled:File):File {
        val hash=c.prefs.getString("stableHash","").orEmpty()
        if(!digest.matches(hash) || c.prefs.getString("stableVersion","").orEmpty()<=BUNDLED) return bundled
        return runCatching { archive(c,hash).takeIf { it.length() in 1..12000000 && sha(it)==hash } }.getOrNull() ?: bundled
    }
    fun auto(c:Context,on:Boolean) {
        c.prefs.edit().putBoolean("autoExtractor",on).apply()
        val wm=WorkManager.getInstance(c)
        if(!on) wm.cancelUniqueWork(JOB)
        else wm.enqueueUniquePeriodicWork(JOB,ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<StableWorker>(1,TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()).build())
    }
    suspend fun reset(c:Context)=withContext(Dispatchers.IO) {
        auto(c,false)
        mutex.withLock {
            c.prefs.edit().remove("stableVersion").remove("stableHash").commit()
        }
    }
    private fun get(url:String,max:Int):ByteArray {
        var next=url
        repeat(3) {
            val req=Request.Builder().url(Policy.url(next)).build()
            require(req.url.host in setOf("api.github.com","github.com","release-assets.githubusercontent.com","objects.githubusercontent.com"))
            Engine.client.newCall(req).execute().use { r ->
                if(r.isRedirect) next=requireNotNull(r.header("Location"))
                else {
                    check(r.code==200)
                    val body=requireNotNull(r.body)
                    require(body.contentLength()<=max)
                    val source=body.source()
                    require(!source.request(max+1L))
                    return source.readByteArray()
                }
            }
        }
        error("Unexpected redirect")
    }
    suspend fun update(c:Context)=withContext(Dispatchers.IO) {
        mutex.withLock {
            val release=JSONObject(String(get("https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest",500000),Charsets.UTF_8))
            val version=release.getString("tag_name")
            require(!release.getBoolean("prerelease") && !release.getBoolean("draft"))
            require(version.matches(Regex("[0-9]{4}[.][0-9]{2}[.][0-9]{2}")))
            LocalDate.parse(version,DateTimeFormatter.ofPattern("uuuu.MM.dd",java.util.Locale.US))
            if(version<=BUNDLED || version<c.prefs.getString("stableVersion",BUNDLED).orEmpty()) return@withLock "Already current"
            val assets=release.getJSONArray("assets")
            val asset=(0 until assets.length()).map { assets.getJSONObject(it) }.single { it.getString("name")=="yt-dlp" }
            val id=asset.getString("digest").also { require(it.startsWith("sha256:")) }.removePrefix("sha256:")
            require(digest.matches(id))
            val file=archive(c,id)
            if(!file.isFile || file.length() !in 1..12000000 || sha(file)!=id) {
                val url="https://github.com/yt-dlp/yt-dlp/releases/download/$version/yt-dlp"
                require(asset.getString("browser_download_url")==url)
                val tmp=File(c.noBackupFilesDir,"stable.tmp")
                try {
                    tmp.writeBytes(get(url,12000000))
                    require(tmp.length()==asset.getLong("size") && sha(tmp)==id)
                    Protection.checkFile(c,tmp)
                    ZipFile(tmp).use { require(it.getEntry("yt_dlp/__init__.py")!=null) }
                    ensureActive()
                    check(tmp.setReadOnly() && tmp.renameTo(file))
                } finally { tmp.delete() }
            }
            ensureActive()
            check(c.prefs.edit().putString("stableHash",id).putString("stableVersion",version).commit())
            "Using yt-dlp $version"
        }
    }
}
class StableWorker(val c:Context,p:WorkerParameters):CoroutineWorker(c,p) {
    override suspend fun doWork():Result {
        if(!c.prefs.getBoolean("autoExtractor",false)) return Result.success()
        return try { ExtractorUpdates.update(c);Result.success() }
        catch(e:CancellationException) { throw e }
        catch(_:Exception) { Result.failure() }
    }
}
