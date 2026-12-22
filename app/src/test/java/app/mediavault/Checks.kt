package app.mediavault

import org.junit.*
import org.junit.Assert.*
import java.io.*
import java.net.InetAddress
import javax.crypto.KeyGenerator
import javax.crypto.AEADBadTagException

class Checks {
    @Test fun links() {
        assertEquals("https://example.org/v?a=2",Policy.url("https://Example.org/v?a=2#xx"))
        for(v in listOf("file:///a","http://a.org","https://x:y@example.com","https://example.org:8443",
            "https://localhost","https://a.local","https://evil.com\n--exec")) assertThrows(IllegalArgumentException::class.java){Policy.url(v)}
    }
    @Test fun network() {
        for(ip in listOf("127.0.0.1","192.168.0.1","169.254.169.254","100.64.0.1","10.0.0.8","172.31.0.1","::1","0.0.0.0","224.0.0.1"))
            assertFalse(Policy.publicIp(InetAddress.getByName(ip)))
        assertTrue(Policy.publicIp(InetAddress.getByName("8.8.8.8")))
    }
    @Test fun signatures() {
        assertTrue(Policy.media("0000ftypisom".toByteArray()))
        assertTrue(Policy.media("ID3".toByteArray()))
        for(s in listOf("PK","MZ","<html>","#!/bin/sh","RIFF0000WEBP")) assertFalse(Policy.media(s.toByteArray()))
    }
    @Test fun vault() {
        val key=KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val src=File.createTempFile("src","bin")
        val dst=File.createTempFile("dst","bin")
        try {
            val bytes=ByteArray(Crypto.BLOCK+500){it.toByte()}
            src.writeBytes(bytes)
            Crypto.write(key,"id",src,dst){}
            val copy=ByteArray(bytes.size)
            Crypto.Reader(key,"id",src.length(),dst).use {
                assertEquals(500,it.read(Crypto.BLOCK.toLong(),copy,Crypto.BLOCK,500))
                assertEquals(Crypto.BLOCK,it.read(0,copy,0,bytes.size))
                assertEquals(-1,it.read(src.length(),copy,0,1))
                assertArrayEquals(bytes,copy)
            }
            fun reject(id:String) {
                Crypto.Reader(key,id,src.length(),dst).use {
                    assertThrows(AEADBadTagException::class.java){it.read(0,copy,0,1)}
                }
            }
            reject("other")
            RandomAccessFile(dst,"rw").use { val b=it.read();it.seek(0);it.write(b xor 1) }
            reject("id")
        } finally {src.delete();dst.delete()}
    }
}
