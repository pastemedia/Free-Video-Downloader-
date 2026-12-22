package app.mediavault

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.datasource.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import androidx.compose.ui.platform.LocalContext
import java.io.IOException
import kotlinx.coroutines.*

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class VaultSource(val c:Context,val item:Item):BaseDataSource(false) {
    private var reader:Crypto.Reader?=null
    private var pos=0L
    private var uri:Uri?=null
    override fun getUri()=uri
    override fun open(spec:DataSpec):Long {
        transferInitializing(spec)
        pos=spec.position
        if(pos>item.size) throw IOException()
        uri=spec.uri
        reader=Crypto.Reader(key,item.id,item.size,item.file(c))
        transferStarted(spec)
        return if(spec.length==C.LENGTH_UNSET.toLong()) item.size-pos else spec.length
    }
    override fun read(buffer:ByteArray,offset:Int,length:Int):Int {
        try {
            val n=reader!!.read(pos,buffer,offset,length)
            if(n>0) { pos+=n; bytesTransferred(n) }
            return n
        } catch(e:Exception) { throw IOException("Cannot open protected media",e) }
    }
    override fun close() {
        reader?.close()
        if(reader!=null) transferEnded()
        reader=null
        uri=null
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun Watch(item:Item,back:()->Unit) {
    val c=LocalContext.current
    val host=androidx.activity.compose.LocalActivity.current as MainActivity
    val player=remember(item.id) {
        ExoPlayer.Builder(c).build().apply {
            setMediaSource(ProgressiveMediaSource.Factory { VaultSource(c,item) }
                .createMediaSource(MediaItem.fromUri("vault://local/media.${item.ext}")))
            prepare()
            playWhenReady=true
        }
    }
    DisposableEffect(player) {
        val observer=androidx.lifecycle.LifecycleEventObserver { _,event ->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_STOP) player.pause()
        }
        host.lifecycle.addObserver(observer)
        onDispose {
            host.lifecycle.removeObserver(observer)
            player.release()
        }
    }
    Column(Modifier.fillMaxSize()) {
        TextButton(onClick=back) { Text("‹  Back to library") }
        AndroidView(factory={ PlayerView(it).apply { this.player=player; setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING) } },
            modifier=Modifier.fillMaxSize())
    }
}

suspend fun export(c:Context,item:Item)=withContext(Dispatchers.IO) {
    val resolver=c.contentResolver
    val video=item.ext=="mp4"
    val collection=if(video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val values=ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME,item.name().replace(Regex("[^\\p{L}\\p{N} ._-]"),"_").take(70)+"."+item.ext)
        put(MediaStore.MediaColumns.MIME_TYPE,when(item.ext) { "mp4"->"video/mp4"; "m4a"->"audio/mp4"; else->"audio/mpeg" })
        put(MediaStore.MediaColumns.RELATIVE_PATH,if(video) "Movies/MediaVault" else "Music/MediaVault")
        put(MediaStore.MediaColumns.IS_PENDING,1)
    }
    val uri=resolver.insert(collection,values) ?: throw IOException()
    try {
        Crypto.Reader(key,item.id,item.size,item.file(c)).use { reader ->
            requireNotNull(resolver.openOutputStream(uri)).use { out ->
                val buf=ByteArray(Crypto.BLOCK)
                var pos=0L
                while(pos<item.size) {
                    ensureActive()
                    val n=reader.read(pos,buf,0,buf.size)
                    out.write(buf,0,n)
                    pos+=n
                }
            }
        }
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING,0)
        check(resolver.update(uri,values,null,null)==1)
    } catch(e:Exception) { resolver.delete(uri,null,null);throw e }
}
