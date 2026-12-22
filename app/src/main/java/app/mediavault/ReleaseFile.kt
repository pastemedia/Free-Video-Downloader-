package app.mediavault

import android.content.*
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import java.io.*
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.*

val Item.mime get()=Formats.types[ext] ?: "application/octet-stream"
fun Item.filename()=name().replace(Regex("[^\\p{L}\\p{N} ._-]"),"_").take(70).trim('.',' ').ifEmpty {"Media"}+"."+ext

fun Item.copyTo(c:Context,stream:OutputStream,check:()->Unit) {
    Crypto.Reader(key,id,size,file(c)).use { reader ->
        val buffer=ByteArray(Crypto.BLOCK)
        try {
            var pos=0L
            while(pos<size) {
                check()
                val n=reader.read(pos,buffer,0,buffer.size)
                if(n<=0) throw EOFException()
                stream.write(buffer,0,n)
                pos+=n
            }
        } finally { buffer.fill(0) }
    }
}

class ShareProvider:ContentProvider() {
    private data class Grant(val item:Item,val name:String,val expires:Long)
    companion object {
        private val grants=ConcurrentHashMap<Uri,Grant>()
        private val writers=Executors.newFixedThreadPool(2)
        fun share(c:MainActivity,item:Item,name:String) {
            val uri=Uri.Builder().scheme("content").authority(c.packageName+".share")
                .appendPath(UUID.randomUUID().toString()).appendPath(name).build()
            val timeout=600_000L
            grants[uri]=Grant(item,name,SystemClock.elapsedRealtime()+timeout)
            val app=c.applicationContext
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                grants.remove(uri)
                app.revokeUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },timeout)
            val send=Intent(Intent.ACTION_SEND).apply {
                type=item.mime
                putExtra(Intent.EXTRA_STREAM,uri)
                clipData=ClipData.newRawUri(name,uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            c.startActivity(Intent.createChooser(send,"Share a copy"))
        }
    }
    private fun find(uri:Uri)=grants[uri]?.takeIf { it.expires>SystemClock.elapsedRealtime() }
    override fun onCreate()=true
    override fun getType(uri:Uri):String?=find(uri)?.item?.mime
    override fun query(uri:Uri,projection:Array<out String>?,selection:String?,args:Array<out String>?,sort:String?):Cursor? {
        val grant=find(uri) ?: return null
        val supported=listOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE)
        val cols=projection?.filter { it in supported } ?: supported
        return MatrixCursor(cols.toTypedArray()).apply {
            addRow(cols.map { if(it==OpenableColumns.SIZE) grant.item.size else grant.name })
        }
    }
    override fun openFile(uri:Uri,mode:String):ParcelFileDescriptor {
        if(mode!="r") throw FileNotFoundException()
        val grant=find(uri) ?: throw FileNotFoundException()
        val pipe=ParcelFileDescriptor.createReliablePipe()
        writers.execute {
            try {
                val output=ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
                grant.item.copyTo(requireNotNull(context),output) {}
                output.close()
            } catch(_:Exception) { runCatching { pipe[1].closeWithError("Unable to read file") } }
        }
        return pipe[0]
    }
    override fun insert(uri:Uri,values:ContentValues?):Uri?=throw UnsupportedOperationException()
    override fun update(uri:Uri,values:ContentValues?,selection:String?,args:Array<out String>?):Int=throw UnsupportedOperationException()
    override fun delete(uri:Uri,selection:String?,args:Array<out String>?):Int=throw UnsupportedOperationException()
}
