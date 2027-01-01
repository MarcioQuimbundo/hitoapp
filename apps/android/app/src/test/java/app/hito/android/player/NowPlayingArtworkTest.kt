package app.hito.android.player

import org.junit.Assert.assertEquals
import org.junit.Test

class NowPlayingArtworkTest {
    @Test
    fun aLargeCoverIsScaledToFitTheSystemControlsAndKeepsItsShape() {
        assertEquals(512 to 512, NowPlayingArtwork.fitted(3000, 3000))
        assertEquals(512 to 256, NowPlayingArtwork.fitted(1000, 500))
        assertEquals(1 to 512, NowPlayingArtwork.fitted(1, 4000))
    }

    @Test
    fun aSmallCoverKeepsItsSize() {
        assertEquals(300 to 200, NowPlayingArtwork.fitted(300, 200))
        assertEquals(512 to 512, NowPlayingArtwork.fitted(512, 512))
    }
}
