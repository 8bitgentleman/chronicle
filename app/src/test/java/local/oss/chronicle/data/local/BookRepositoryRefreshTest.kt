package local.oss.chronicle.data.local

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import local.oss.chronicle.data.model.Audiobook
import local.oss.chronicle.data.model.PlexLibrary
import local.oss.chronicle.data.sources.plex.PlexMediaService
import local.oss.chronicle.data.sources.plex.PlexPrefsRepo
import local.oss.chronicle.data.sources.plex.model.MediaType
import local.oss.chronicle.data.sources.plex.model.PlexDirectory
import local.oss.chronicle.data.sources.plex.model.PlexMediaContainer
import local.oss.chronicle.data.sources.plex.model.PlexMediaContainerWrapper
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** A refresh may only delete local books once the server's complete list of books is known. */
class BookRepositoryRefreshTest {
    private val bookDao = mockk<BookDao>(relaxed = true)
    private val prefsRepo = mockk<PrefsRepo>(relaxed = true)
    private val plexPrefsRepo = mockk<PlexPrefsRepo>(relaxed = true)
    private val plexMediaService = mockk<PlexMediaService>()

    private val repository =
        BookRepository(
            bookDao = bookDao,
            prefsRepo = prefsRepo,
            plexPrefsRepo = plexPrefsRepo,
            plexMediaService = plexMediaService,
            chapterRepository = mockk(relaxed = true),
            chapterDao = mockk(relaxed = true),
            serverConnectionResolver = mockk(relaxed = true),
            scopedPlexServiceFactory = mockk(relaxed = true),
        )

    @Before
    fun setUp() {
        every { prefsRepo.offlineMode } returns false
        every { plexPrefsRepo.library } returns PlexLibrary(name = "Books", type = MediaType.ARTIST, id = "1")
        every { bookDao.getAudiobooks() } returns listOf(localBook("plex:1"), localBook("plex:2"))
    }

    @Test
    fun `refresh keeps local books when the server is unreachable`() =
        runTest {
            coEvery { plexMediaService.retrieveAlbumPage(any(), any(), any()) } throws IOException("offline")

            repository.refreshDataPaginated()

            verify(exactly = 0) { bookDao.removeAll(any()) }
        }

    @Test
    fun `refresh keeps local books when the connection drops between pages`() =
        runTest {
            coEvery { plexMediaService.retrieveAlbumPage(any(), 0, any()) } returns page("1", totalSize = 2)
            coEvery { plexMediaService.retrieveAlbumPage(any(), 100, any()) } throws IOException("dropped")

            repository.refreshDataPaginated()

            verify(exactly = 0) { bookDao.removeAll(any()) }
        }

    @Test
    fun `refresh removes books which were deleted from the server`() =
        runTest {
            coEvery { plexMediaService.retrieveAlbumPage(any(), any(), any()) } returns page("1", totalSize = 1)

            repository.refreshDataPaginated()

            coVerify { bookDao.removeAll(listOf("plex:2")) }
        }

    private fun page(
        bookId: String,
        totalSize: Long,
    ) = PlexMediaContainerWrapper(
        PlexMediaContainer(
            metadata = listOf(PlexDirectory(ratingKey = bookId)),
            size = 1,
            totalSize = totalSize,
        ),
    )

    private fun localBook(id: String) =
        Audiobook(id = id, libraryId = "plex:library:1", source = 1L, title = id, isCached = true)
}
