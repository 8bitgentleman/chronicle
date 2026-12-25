package local.oss.chronicle.features.player

import android.support.v4.media.MediaDescriptionCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class FinishedTrackTest {
    @Test
    fun `moving on to the next track finishes the track before it`() {
        val finished = finishedTrackId(positionIn("plex:1"), Player.DISCONTINUITY_REASON_AUTO_TRANSITION)

        assertThat(finished).isEqualTo("plex:1")
    }

    @Test
    fun `seeking to another track finishes nothing`() {
        assertThat(finishedTrackId(positionIn("plex:1"), Player.DISCONTINUITY_REASON_SEEK)).isNull()
    }

    private fun positionIn(trackId: String): Player.PositionInfo {
        val description = MediaDescriptionCompat.Builder().setMediaId(trackId).build()
        val mediaItem = MediaItem.Builder().setUri("https://example.com/file.mp3").setTag(description).build()
        return Player.PositionInfo(null, 0, mediaItem, null, 0, 60_000L, 60_000L, -1, -1)
    }
}
