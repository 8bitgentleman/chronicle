package local.oss.chronicle.features.player

import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import org.junit.Test

class PlayerShutdownTest {
    private fun player(
        playWhenReady: Boolean = true,
        state: Int = Player.STATE_READY,
        itemCount: Int = 1,
        position: Long = 0L,
    ): Player =
        mockk {
            every { this@mockk.playWhenReady } returns playWhenReady
            every { playbackState } returns state
            every { mediaItemCount } returns itemCount
            every { currentPosition } returns position
        }

    @Test
    fun `keeps playing when swiped away mid-book`() {
        assertThat(player().shouldKeepPlayingInBackground()).isTrue()
    }

    @Test
    fun `keeps playing when swiped away while buffering`() {
        assertThat(player(state = Player.STATE_BUFFERING).shouldKeepPlayingInBackground()).isTrue()
    }

    @Test
    fun `shuts down when swiped away while paused, finished, stopped or empty`() {
        assertThat(player(playWhenReady = false).shouldKeepPlayingInBackground()).isFalse()
        assertThat(player(state = Player.STATE_ENDED).shouldKeepPlayingInBackground()).isFalse()
        assertThat(player(state = Player.STATE_IDLE).shouldKeepPlayingInBackground()).isFalse()
        assertThat(player(itemCount = 0).shouldKeepPlayingInBackground()).isFalse()
    }

    @Test
    fun `saves the real position after the player is stopped`() {
        assertThat(player(state = Player.STATE_IDLE, position = 90_000L).positionToSaveOnShutdown()).isEqualTo(90_000L)
    }

    @Test
    fun `never saves the zero position of an empty queue`() {
        assertThat(player(itemCount = 0, position = 0L).positionToSaveOnShutdown()).isNull()
    }
}
