package app.mediavault

import org.junit.Assert.*
import org.junit.Test

class SecurityChecks {
    @Test fun rejectAmbiguousAndLocalNames() {
        for(host in listOf("127.0.0.1","127.1","0x7f.0x01","0177.0.0.1","[::1]",
            "router.lan","host.internal","evil.local.","localhost.","a..org","foo.home.arpa"))
            assertThrows(IllegalArgumentException::class.java) { Policy.url("https://$host/path") }
        assertEquals("example.org", browserHost("https://EXAMPLE.org/watch?x=1"))
    }
    @Test fun disguisedExecutables() {
        for(prefix in listOf("MZ00","PK00","\u007fELF","dex\n","#!ab"))
            assertFalse(Policy.media((prefix+"ftypisom").toByteArray()))
    }
    @Test fun safeDisplayTitles() {
        assertEquals("clip.mp4",Policy.safeTitle("clip\u202e.mp4\n"))
        assertEquals("Media",Policy.safeTitle("\u200b"))
        assertEquals(160,Policy.safeTitle("a".repeat(500)).length)
    }
}
