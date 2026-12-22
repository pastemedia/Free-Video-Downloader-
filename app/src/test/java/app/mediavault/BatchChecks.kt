package app.mediavault

import java.io.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.system.measureTimeMillis

class BatchChecks {
    @Test fun distinctAndBounded() {
        val link="https://example.org/a"
        assertEquals(1,QueuePlan.parse("$link\n$link#clip\n").size)
        assertThrows(IllegalArgumentException::class.java) { QueuePlan.parse("http://example.org/") }
        assertThrows(IllegalArgumentException::class.java) { QueuePlan.parse((1..51).joinToString("\n") { "$link$it" }) }
    }
    @Test fun meterExcludesResumedBytes() {
        var now=0L
        val meter=TransferMeter { now }
        assertNull(meter.sample(0,1000))
        now=500
        assertNull(meter.sample(0,1100))
        now=1000
        assertEquals(300L,meter.sample(1,200))
        now=2000
        assertEquals(50L,meter.sample(0,1150))
    }
    @Test fun formats() {
        assertEquals("MP3",QueuePlan.format("Original","https://example.org/music.mp3?x=3"))
        assertEquals("PDF",QueuePlan.format("Original","https://example.org/book.PDF"))
        val list=linkedSetOf("1080p","720p","MP3")
        assertEquals("1080p",QueuePlan.choose(list,"Best p"))
        assertNull(QueuePlan.choose(list,"2160p"))
        assertEquals("MP3",QueuePlan.choose(list,"MP3"))
    }
    @Test fun validatesRange() {
        val tag="\"v1\""
        assertTrue(Ranges.eligible(16000000,tag,"bytes",null))
        assertFalse(Ranges.eligible(16000000,"W/$tag","bytes",null))
        assertFalse(Ranges.eligible(16000000,tag,"bytes","gzip"))
        assertTrue(Ranges.matches(10,20,30,tag,206,tag,"bytes 10-19/30",10))
        assertFalse(Ranges.matches(10,20,30,tag,206,tag,"bytes 10-20/30",10))
        assertFalse(Ranges.matches(10,20,30,tag,200,tag,"bytes 10-19/30",10))
        assertFalse(Ranges.matches(10,20,30,tag,206,"\"new\"","bytes 10-19/30",10))
    }
    private fun simulate(fail:Boolean) {
        val data=ByteArray(if(fail) 456799 else 12*1024*1024+19) { (it%251).toByte() }
        val total=data.size.toLong()
        val file=File.createTempFile("range","test")
        fun stream(offset:Long)=object:ByteArrayInputStream(data,offset.toInt(),data.size-offset.toInt()) {
            override fun read(b:ByteArray,off:Int,len:Int):Int {
                if(!fail) Thread.sleep(12)
                return super.read(b,off,len)
            }
        }
        try {
            runBlocking {
                val single=measureTimeMillis { Ranges.copy(file,0,total,stream(0)) {} }
                assertArrayEquals(data,file.readBytes())
                val multi=measureTimeMillis {
                    Ranges.receive(file,data.copyOf(16),stream(16),total,{ a,b,advance ->
                        if(fail && b==total) throw IOException()
                        Ranges.copy(file,a,b,stream(a),advance)
                    }) {}
                }
                assertArrayEquals(data,file.readBytes())
                println("simulated per-stream delay single=$single ms parallel=$multi ms fallback=$fail")
            }
        } finally { file.delete() }
    }
    @Test fun parallel()=simulate(false)
    @Test fun fallback()=simulate(true)
    @Test fun interruptedTransferKeepsOnlyPrefix() {
        val file=File.createTempFile("range","partial")
        try {
            assertThrows(EOFException::class.java) {
                runBlocking {
                    Ranges.receive(file,ByteArray(16),ByteArray(4).inputStream(),900,{ a,b,add ->
                        Ranges.copy(file,a,b,ByteArray(300).inputStream(),add)
                    }) {}
                }
            }
            assertEquals(20L,file.length())
        } finally {file.delete()}
    }
}
