package app.mediavault

import org.junit.*
import org.junit.Assert.*

class FormatChecks {
    private fun track(video:Boolean,audio:Boolean,height:Int)=
        Track("https://example.org/media",video,audio,height,100,emptyMap())
    @Test fun separateTracks() {
        val audio=track(false,true,0)
        val video=track(true,false,2160)
        val muxed=track(true,true,720)
        val choices=Preview("Clip",1,"",listOf(audio,video,muxed,track(true,true,4320))).choices
        assertEquals(listOf(video,audio),choices["2160p"])
        assertEquals(listOf(muxed),choices["720p"])
        assertEquals(listOf(audio),choices["MP3"])
        assertFalse(choices.containsKey("4320p"))
    }
    @Test fun audioOnly() {
        assertEquals(setOf("M4A","MP3"),Preview("Audio",1,"",listOf(track(false,true,0))).choices.keys)
    }
}
