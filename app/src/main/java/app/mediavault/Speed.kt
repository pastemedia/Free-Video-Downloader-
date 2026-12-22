package app.mediavault

import kotlinx.coroutines.*
import java.util.concurrent.TimeUnit

/** Signed stream URLs belong only to the queued item, never to WorkManager's database. */
class RecentTracks(private val now:()->Long={System.nanoTime()}) {
    private data class Selection(val created:Long,val tracks:List<Track>)
    private val pending=linkedMapOf<String,Selection>()
    private val lifetime=TimeUnit.MINUTES.toNanos(2)

    @Synchronized fun remember(id:String,preview:Preview,format:String) {
        val tracks=preview.choices[format] ?: return
        if(preview.direct || now()-preview.createdNanos !in 0 until lifetime) return
        if(pending.size>=8) pending.remove(pending.keys.first())
        pending[id]=Selection(preview.createdNanos,tracks)
    }

    @Synchronized fun take(id:String):List<Track>? {
        val selection=pending.remove(id) ?: return null
        return selection.tracks.takeIf { now()-selection.created in 0 until lifetime }
    }
}

object Speed {
    val recent=RecentTracks()

    fun canCopy(ext:String,codec:String):Boolean = when(ext) {
        "mp4","m4a" -> codec=="aac" || codec=="audio/mp4a-latm" || codec.startsWith("mp4a.40.")
        "mp3" -> codec=="mp3" || codec=="audio/mpeg"
        else -> false
    }

    suspend fun <T> fetchTracks(tracks:List<Track>,fetch:suspend (Int,Track)->T):List<T> = coroutineScope {
        require(tracks.size in 1..2)
        tracks.mapIndexed { i,t -> async(Dispatchers.IO) { fetch(i,t) } }.awaitAll()
    }
}

class DownloadProgress(tracks:List<Track>) {
    private val totals=LongArray(tracks.size) { tracks[it].size.coerceIn(0,TransferPolicy.LIMIT) }
    private val received=LongArray(tracks.size)
    private var previous=-1
    @Synchronized fun update(index:Int,count:Long,total:Long,done:Boolean=false):Int? {
        received[index]=count
        if(done) totals[index]=count else if(total>0) totals[index]=total
        val percent=if(totals.any { it<=0 }) 0
            else (100*received.sum()/totals.sum()).coerceIn(0,99).toInt()
        if(percent<=previous) return null
        previous=percent
        return percent
    }
}

class TransferMeter(private val clock:()->Long={System.nanoTime()/1000000L}) {
    private val bytes=LongArray(2)
    private var previous=-1L
    private var stamp=0L
    @Synchronized fun sample(index:Int,count:Long):Long? {
        val now=clock()
        bytes[index]=count
        val total=bytes.sum()
        if(previous<0 || total<previous) { stamp=now;previous=total;return null }
        if(now-stamp<900) return null
        val rate=(total-previous)*1000/(now-stamp)
        stamp=now
        previous=total
        return rate
    }
}
