package local.oss.chronicle.features.library

import com.google.common.truth.Truth.assertThat
import local.oss.chronicle.data.model.Audiobook
import org.junit.Test

class AudiobookDiffCallbackTest {
    private val book = Audiobook(id = "plex:1", libraryId = "plex:library:1", source = 1L, duration = 1_000L)

    @Test
    fun `marking a book as played redraws it`() {
        assertThat(isDrawnTheSame(book.copy(viewCount = 1L))).isFalse()
    }

    @Test
    fun `changes which aren't shown don't redraw a book`() {
        assertThat(isDrawnTheSame(book.copy(lastViewedAt = 5L))).isTrue()
    }

    private fun isDrawnTheSame(changed: Audiobook) = AudiobookDiffCallback().areContentsTheSame(book, changed)
}
