package local.oss.chronicle.features.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FinishedBookTrackerTest {
    private val tracker = FinishedBookTracker()
    private val duration = 3_600_000L

    @Test
    fun `a book is finished once while its last minutes play`() {
        val lastFiveMinutes = duration - 300_000L..duration step 1_000L

        assertThat(lastFiveMinutes.count { isNewlyFinished(it) }).isEqualTo(1)
    }

    @Test
    fun `hearing the ending again is not another play`() {
        assertThat(isNewlyFinished(duration - 60_000L)).isTrue()
        assertThat(isNewlyFinished(duration - 300_000L)).isFalse()
        assertThat(isNewlyFinished(duration - 60_000L)).isFalse()
    }

    @Test
    fun `listening again from the start is another play`() {
        assertThat(isNewlyFinished(duration)).isTrue()
        assertThat(isNewlyFinished(0L)).isFalse()
        assertThat(isNewlyFinished(duration)).isTrue()
    }

    private fun isNewlyFinished(progress: Long) = tracker.isNewlyFinished("plex:1", progress, duration)
}
