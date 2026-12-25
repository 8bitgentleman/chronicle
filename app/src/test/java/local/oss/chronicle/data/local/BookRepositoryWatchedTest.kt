package local.oss.chronicle.data.local

import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import local.oss.chronicle.data.model.Audiobook
import local.oss.chronicle.data.sources.plex.PlexMediaService
import local.oss.chronicle.data.sources.plex.ScopedPlexServiceFactory
import org.junit.Test
import java.io.IOException

class BookRepositoryWatchedTest {
    private val bookDao = mockk<BookDao>(relaxed = true)
    private val service = mockk<PlexMediaService>(relaxed = true)
    private val serviceFactory =
        mockk<ScopedPlexServiceFactory> {
            every { getOrCreateService(any()) } returns service
        }
    private val repository =
        BookRepository(
            bookDao = bookDao,
            prefsRepo = mockk(relaxed = true),
            plexPrefsRepo = mockk(relaxed = true),
            plexMediaService = mockk(relaxed = true),
            chapterRepository = mockk(relaxed = true),
            chapterDao = mockk(relaxed = true),
            serverConnectionResolver = mockk(relaxed = true),
            scopedPlexServiceFactory = serviceFactory,
        )

    init {
        coEvery { bookDao.getAudiobookAsync("plex:1") } returns
            Audiobook(id = "plex:1", libraryId = "plex:library:1", source = 1L)
    }

    @Test
    fun `setWatched succeeds once Plex has marked the book`() =
        runTest {
            assertThat(repository.setWatched("plex:1")).isTrue()

            coVerify { service.watched("1", any()) }
            coVerify { bookDao.setWatched("plex:1") }
        }

    @Test
    fun `setWatched changes nothing when Plex can't be reached`() =
        runTest {
            coEvery { service.watched(any(), any()) } throws IOException("offline")

            assertThat(repository.setWatched("plex:1")).isFalse()

            coVerify(exactly = 0) { bookDao.setWatched(any()) }
            coVerify(exactly = 0) { bookDao.resetBookProgress(any()) }
        }
}
