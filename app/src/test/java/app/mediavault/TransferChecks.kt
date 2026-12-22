package app.mediavault

import java.io.File
import java.io.IOException
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Test

class TransferChecks {
    private val tag="\"v1\""
    @Test fun exactTailAccepted() {
        for(n in listOf(80L,-1L)) assertEquals(100L,
            TransferPolicy.expectedSize(206,20,tag,tag,"bytes 20-99/100",n))
    }
    @Test fun wrongOrShortRangeRejected() {
        for(header in listOf(null,"bytes 20-59/100","bytes 0-99/100","bytes 20-99/*","bytes 20-99/9999999999999999999999"))
            assertThrows(IOException::class.java) { TransferPolicy.expectedSize(206,20,tag,tag,header,80) }
        assertThrows(IOException::class.java) { TransferPolicy.expectedSize(206,20,tag,tag,"bytes 20-99/100",70) }
    }
    @Test fun changedOrWeakTagsRejected() {
        assertFalse(TransferPolicy.validTag("W/"+tag))
        assertFalse(TransferPolicy.validTag("\"unterminated"))
        assertThrows(IOException::class.java) { TransferPolicy.expectedSize(206,20,tag,"\"v2\"","bytes 20-99/100",80) }
        assertNotEquals(TransferPolicy.resource("https://example.org/a"),TransferPolicy.resource("https://example.org/b"))
    }
    @Test fun fullRestartAndUnsolicitedResponse() {
        assertEquals(200L,TransferPolicy.expectedSize(200,20,tag,null,null,200))
        assertThrows(IOException::class.java) { TransferPolicy.expectedSize(206,0,"",null,"bytes 0-7/8",8) }
    }
    @Test fun vaultFileCompatibility() {
        val key=KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val src=File.createTempFile("raw",".tmp")
        val dst=File.createTempFile("vault",".tmp")
        try {
            for(n in listOf(1,Crypto.BLOCK,Crypto.BLOCK+1)) {
                val data=ByteArray(n){it.toByte()}
                src.writeBytes(data)
                Crypto.write(key,"id",src,dst){}
                val sealed=dst.readBytes()
                val first=minOf(n,Crypto.BLOCK)
                assertArrayEquals(data.copyOf(first),Crypto.open(key,sealed.copyOf(first+28),"id/$n/0"))
                if(n>first) assertArrayEquals(data.copyOfRange(first,n),
                    Crypto.open(key,sealed.copyOfRange(first+28,sealed.size),"id/$n/$first"))
                dst.writeBytes(Crypto.seal(key,data.copyOf(first),"id/$n/0"))
                Crypto.Reader(key,"id",n.toLong(),dst).use { reader ->
                    val clear=ByteArray(first)
                    assertEquals(first,reader.read(0,clear,0,first))
                    assertArrayEquals(data.copyOf(first),clear)
                }
            }
        } finally { src.delete();dst.delete() }
    }
}
