package app.mediavault

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class BrowserChecks {
    @Test fun landingShortcuts() {
        assertEquals(4,BrowserStart.shortcuts.size)
        for((_,url) in BrowserStart.shortcuts) assertEquals(url,BrowserStart.destination(url))
        assertEquals("https://example.org/",BrowserStart.destination(" example.org "))
        assertTrue(BrowserStart.destination("nature film")!!.contains("search.brave.com"))
    }
    @Test fun landingRejectsUnsafeDestinations() {
        for(value in listOf("","  ","http://example.org","javascript:alert(1)","file:///etc","https://127.0.0.1","https://a.doubleclick.net"))
            assertNull(BrowserStart.destination(value))
    }
    @Test fun addresses() {
        assertEquals("https://example.org/clip",BrowserPolicy.address("example.org/clip"))
        assertTrue(BrowserPolicy.address("nature film").startsWith("https://search.brave.com/"))
        for(s in listOf("javascript:alert(1)","file:///etc","http://example.org","https://127.0.0.1",
            "https://a.doubleclick.net/ad","https://evil.local/path","https://a:b@example.org/"))
            assertThrows(IllegalArgumentException::class.java) { BrowserPolicy.address(s) }
        assertTrue(BrowserPolicy.allowed("https://notdoubleclick.net/path"))
    }
    @Test fun detectByPath() {
        assertEquals("mp4",Formats.suffix("https://example.org/FILM.MP4?token=abc"))
        assertEquals("",Formats.suffix("https://example.org/view?file=video.mp4"))
    }
    @Test fun documents() {
        assertTrue(Formats.match("pdf","%PDF-1.7".toByteArray()))
        assertTrue(Formats.match("txt","hello".toByteArray()))
        assertFalse(Formats.match("txt","<html>".toByteArray()))
        for(ext in Formats.original) assertFalse(Formats.match(ext,"MZ00ftypisom".toByteArray()))
        assertFalse(Formats.match("pdf","PK".toByteArray()))
    }
    @Test fun containers() {
        assertTrue(Formats.match("avi","RIFF0000AVI ".toByteArray()))
        assertFalse(Formats.match("avi","RIFF0000WAVE".toByteArray()))
        assertTrue(Formats.match("mov","0000moov".toByteArray()))
        assertTrue(Formats.match("m4v","0000ftypisom".toByteArray()))
        assertFalse(Formats.match("wmv","0000ftypisom".toByteArray()))
    }
    @Test fun originalAndQuickChoice() {
        val doc=Track("https://example.org/file.pdf",false,false,0,0,emptyMap())
        val preview=Preview("file",0,"",listOf(doc),true,"pdf")
        assertEquals("PDF",preview.quickFormat())
        assertEquals(setOf("PDF"),preview.choices.keys)
        val v=doc.copy(video=true,audio=true,height=720)
        assertEquals("1080p",Preview("Video",1,"",listOf(v,v.copy(height=1080))).quickFormat())
    }
    @Test fun validateText() {
        val file=File.createTempFile("testing",".txt")
        try {
            file.writeText("MediaVault ✓")
            Formats.validate("txt",file)
            file.writeText("bad\u0000data")
            assertThrows(Problem::class.java){ Formats.validate("txt",file) }
        } finally { file.delete() }
    }
}
