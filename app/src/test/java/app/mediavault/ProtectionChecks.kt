package app.mediavault

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class ProtectionChecks {
    private fun index(vararg values:String)=SignatureIndex(values.sorted().joinToString("\n",postfix="\n").toByteArray())
    private val empty=SignatureIndex(byteArrayOf())
    private fun rules(name:String)=SignatureIndex(File("src/main/assets/protection/$name.txt").readBytes())
    @Test fun exactAndChildDomainsOnly() {
        val block=index("ads.example.org","bad.example.com","zz.io")
        assertTrue(block.blocks("media.ADS.example.org."))
        assertTrue(block.blocks("zz.io"))
        assertFalse(block.blocks("goodads.example.org"))
        assertFalse(block.blocks("example.org"))
        assertFalse(block.blocks("ads.example.org.evil.net"))
        assertFalse(empty.blocks("example.org"))
    }
    @Test fun bundledIndexes() {
        for(name in listOf("ads","threats","hashes")) {
            val file=File("src/main/assets/protection/$name.txt")
            val data=rules(name)
            assertTrue(data.count>100000)
            var last=""
            file.forEachLine {
                assertTrue(it>last)
                assertTrue(it in data)
                last=it
            }
        }
    }
    @Test fun knownHashIsDetectedAcrossChunks() {
        val content="inert test fixture".toByteArray()
        val match=MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
        val scan=LocalScan(index(match))
        content.forEach {scan.add(byteArrayOf(it),1)}
        assertEquals("Known malware hash match",scan.finding())
        assertNull(LocalScan.stream(content.inputStream(),empty) {})
    }
    @Test fun normalMediaAndOrdinaryPdf() {
        for(data in listOf("0000ftypisom","%PDF-1.7 /Pages /JSample other","ID3 album","Plain text"))
            assertNull(LocalScan.stream(data.byteInputStream(),empty) {})
    }
    @Test fun activeDocumentAndExecutableIndicators() {
        val pdf=LocalScan(empty)
        listOf("%PDF-1.","7 /JavaS","cript 9").forEach {pdf.add(it.toByteArray(),it.length)}
        assertTrue(pdf.finding()!!.startsWith("PDF"))
        val office=byteArrayOf(0xd0.toByte(),0xcf.toByte(),0x11,0xe0.toByte())+ByteArray(20)+"VBA".toByteArray(Charsets.UTF_16LE)
        assertTrue(LocalScan.stream(office.inputStream(),empty) {}!!.startsWith("Office"))
        assertTrue(LocalScan.stream("MZbinary".byteInputStream(),empty) {}!!.startsWith("Executable"))
    }
    @Test fun readErrorsNeverReportSuccess() {
        assertThrows(java.io.IOException::class.java) {
            LocalScan.stream("sample".byteInputStream(),empty) {throw java.io.IOException()}
        }
    }
}
