package app.mediavault

import kotlinx.coroutines.*
import java.io.*
import java.util.concurrent.atomic.AtomicLong

/** The initial response remains available if either auxiliary request fails. */
object Ranges {
    fun eligible(size:Long,tag:String,ranges:String?,encoding:String?) =
        size in 12L*1024*1024..TransferPolicy.LIMIT && TransferPolicy.validTag(tag) &&
        ranges.equals("bytes",true) && (encoding==null || encoding.equals("identity",true))

    fun matches(first:Long,end:Long,total:Long,tag:String,status:Int,receivedTag:String?,
                header:String?,length:Long)=status==206 && TransferPolicy.validTag(tag) &&
        tag==receivedTag && header=="bytes $first-${end-1}/$total" && length==end-first

    suspend fun copy(file:File,first:Long,end:Long,input:InputStream,add:suspend(Long)->Unit) {
        RandomAccessFile(file,"rw").use { dest ->
            dest.seek(first)
            val buf=ByteArray(128*1024)
            var remaining=end-first
            while(remaining>0) {
                currentCoroutineContext().ensureActive()
                val n=input.read(buf,0,minOf(remaining,buf.size.toLong()).toInt())
                if(n<=0) throw EOFException()
                dest.write(buf,0,n)
                remaining-=n
                add(n.toLong())
            }
        }
    }

    suspend fun receive(file:File,prefix:ByteArray,input:InputStream,total:Long,
                        part:suspend(Long,Long,suspend(Long)->Unit)->Unit,
                        progress:suspend(Long)->Unit):Unit=coroutineScope {
        file.writeBytes(prefix)
        var contiguous=prefix.size.toLong()
        val count=AtomicLong(contiguous)
        val add:suspend(Long)->Unit={ n -> progress(count.addAndGet(n)) }
        val cut=total/3
        try {
            coroutineScope {
                val other=(1..2).map { i -> async(Dispatchers.IO) {
                    try {
                        part(i*cut,if(i==2) total else 2*cut,add)
                        true
                    } catch(_:IOException) { false }
                } }
                copy(file,contiguous,cut,input) { n -> contiguous+=n;add(n) }
                if(!other.awaitAll().all { it }) {
                    count.set(cut)
                    copy(file,cut,total,input) { n -> contiguous+=n;add(n) }
                }
                if(file.length()!=total || count.get()!=total) throw IOException()
                contiguous=total
            }
        } finally {
            // Never expose a sparse file to the regular resume path.
            if(contiguous<total) RandomAccessFile(file,"rw").use { it.setLength(contiguous) }
        }
    }
}
