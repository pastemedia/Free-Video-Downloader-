package app.mediavault

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class SpeedChecks {
    private val video=Track("https://example.org/v",true,false,720,800,emptyMap())
    private val audio=Track("https://example.org/a",false,true,0,200,emptyMap(),"mp4a.40.2")
    private val preview=Preview("Clip",1,"",listOf(audio,video))

    @Test fun cacheBoundToOneJobAndOneUse() {
        val cache=RecentTracks { preview.createdNanos+1 }
        cache.remember("job",preview,"720p")
        assertNull(cache.take("other"))
        assertEquals(listOf(video,audio),cache.take("job"))
        assertNull(cache.take("job"))
    }
    @Test fun expiredLinksAreResolvedAgain() {
        var now=preview.createdNanos
        val cache=RecentTracks { now }
        cache.remember("job",preview,"MP3")
        now+=TimeUnit.MINUTES.toNanos(2)
        assertNull(cache.take("job"))
        cache.remember("late",preview,"MP3")
        assertNull(cache.take("late"))
    }
    @Test fun tracksOverlapAndKeepOrder() {
        runBlocking {
            val first=CompletableDeferred<Unit>()
            val second=CompletableDeferred<Unit>()
            val tracks=withTimeout(5000) {
                Speed.fetchTracks(listOf(video,audio)) { i,t ->
                    if(i==0) { first.complete(Unit);second.await() }
                    else { second.complete(Unit);first.await() }
                    t
                }
            }
            assertEquals(listOf(video,audio),tracks)
        }
    }
    @Test fun progressWeightedByBytes() {
        val p=DownloadProgress(listOf(video,audio))
        assertEquals(20,p.update(1,200,200,true))
        assertEquals(60,p.update(0,400,800))
        assertNull(p.update(0,401,800))
        assertEquals(99,p.update(0,800,800,true))
    }
    @Test fun preferMatchingSourceFormat() {
        val mp3=audio.copy(codec="mp3")
        val opus=audio.copy(codec="opus")
        val choices=preview.copy(tracks=listOf(video,audio,mp3,opus)).choices
        assertEquals(listOf(audio),choices["M4A"])
        assertEquals(listOf(mp3),choices["MP3"])
        assertEquals(listOf(video,audio),choices["720p"])
        val small=video.copy(audio=true,size=400)
        val big=video.copy(audio=true,size=8000)
        assertEquals(listOf(small),preview.copy(tracks=listOf(small,big)).choices["MP3"])
    }
    @Test fun onlyCompatibleAudioIsCopied() {
        assertTrue(Speed.canCopy("m4a",audio.codec))
        assertTrue(Speed.canCopy("mp4","audio/mp4a-latm"))
        assertTrue(Speed.canCopy("mp3","mp3"))
        assertFalse(Speed.canCopy("mp4","opus"))
        assertFalse(Speed.canCopy("mp3","aac"))
        assertFalse(Speed.canCopy("m4a","mp3"))
    }
}
