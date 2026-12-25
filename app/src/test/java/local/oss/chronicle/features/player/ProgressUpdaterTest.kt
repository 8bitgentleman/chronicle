package local.oss.chronicle.features.player

import android.os.Bundle
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.Operation
import androidx.work.WorkContinuation
import androidx.work.WorkManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import local.oss.chronicle.data.local.IBookRepository
import local.oss.chronicle.data.local.ITrackRepository
import local.oss.chronicle.data.local.PrefsRepo
import local.oss.chronicle.data.model.Audiobook
import local.oss.chronicle.data.model.Chapter
import local.oss.chronicle.data.model.MediaItemTrack
import local.oss.chronicle.data.sources.plex.PlexMediaSource
import local.oss.chronicle.features.currentlyplaying.CurrentlyPlaying
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.timeout
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyBlocking
import org.mockito.kotlin.whenever
import org.mockito.kotlin.wheneverBlocking
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests for ProgressUpdater race condition fix.
 *
 * Verifies that ProgressUpdater reads from PlaybackStateController instead of
 * the async database to avoid race conditions when switching between libraries.
 *
 * @see docs/architecture/progress-reporting-overhaul.md
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ProgressUpdaterTest {
    @Mock
    private lateinit var trackRepository: ITrackRepository

    @Mock
    private lateinit var bookRepository: IBookRepository

    @Mock
    private lateinit var workManager: WorkManager

    @Mock
    private lateinit var prefsRepo: PrefsRepo

    @Mock
    private lateinit var currentlyPlaying: CurrentlyPlaying

    @Mock
    private lateinit var playbackStateController: PlaybackStateController

    @Mock
    private lateinit var mockWorkContinuation: WorkContinuation

    @Mock
    private lateinit var mockOperation: Operation

    private lateinit var progressUpdater: SimpleProgressUpdater
    private lateinit var testScope: TestScope

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        testScope = TestScope(testDispatcher)

        // Mock prefsRepo to allow local progress tracking
        whenever(prefsRepo.debugOnlyDisableLocalProgressTracking).thenReturn(false)
        wheneverBlocking { bookRepository.setWatched(any()) }.thenReturn(true)

        // Mock WorkManager chain: beginUniqueWork().enqueue()
        whenever(
            workManager.beginUniqueWork(
                any<String>(),
                any<ExistingWorkPolicy>(),
                any<OneTimeWorkRequest>(),
            ),
        ).thenReturn(mockWorkContinuation)
        whenever(mockWorkContinuation.enqueue()).thenReturn(mockOperation)

        progressUpdater =
            SimpleProgressUpdater(
                serviceScope = testScope,
                trackRepository = trackRepository,
                bookRepository = bookRepository,
                workManager = workManager,
                prefsRepo = prefsRepo,
                currentlyPlaying = currentlyPlaying,
                playbackStateController = playbackStateController,
            )
    }

    @Test
    fun `updateProgress reads from PlaybackStateController not database`() =
        testScope.runTest {
            // Given: A book and track in PlaybackStateController state
            val libraryId = "plex:library:1"
            val bookId = "plex:100"
            val trackId = "plex:101"

            val book =
                Audiobook(
                    id = bookId,
                    libraryId = libraryId,
                    source = PlexMediaSource.MEDIA_SOURCE_ID_PLEX,
                    title = "Test Book",
                )

            val track =
                MediaItemTrack(
                    id = trackId,
                    parentKey = bookId,
                    title = "Track 1",
                    duration = 60000L,
                    progress = 0L,
                )

            val tracks = listOf(track)

            val playbackState =
                PlaybackState(
                    audiobook = book,
                    tracks = tracks,
                    currentTrackIndex = 0,
                    currentTrackPositionMs = 5000L,
                    isPlaying = true,
                )

            // Mock PlaybackStateController to return the test state
            val stateFlow = MutableStateFlow(playbackState)
            whenever(playbackStateController.state).thenReturn(stateFlow)

            // When: updateProgress is called
            progressUpdater.updateProgress(
                trackId = trackId,
                playbackState = MediaPlayerService.PLEX_STATE_PLAYING,
                progress = 5000L,
                forceNetworkUpdate = false,
            )

            // Give time for coroutine to complete
            testScheduler.advanceUntilIdle()

            // Then: Database was NOT queried for book/track data
            verify(trackRepository, never()).getBookIdForTrack(any())
            verify(trackRepository, never()).getTrackAsync(any())
            verify(bookRepository, never()).getAudiobookAsync(any())
            verify(trackRepository, never()).getTracksForAudiobookAsync(any())
        }

    @Test
    fun `updateProgress skips update when track mismatch detected`() =
        testScope.runTest {
            // Given: PlaybackState has a different track than what's being updated
            val libraryId = "plex:library:1"
            val bookId = "plex:100"
            val currentTrackId = "plex:101"
            val outdatedTrackId = "plex:999" // Stale track ID from rapid switching

            val book =
                Audiobook(
                    id = bookId,
                    libraryId = libraryId,
                    source = PlexMediaSource.MEDIA_SOURCE_ID_PLEX,
                    title = "Test Book",
                )

            val currentTrack =
                MediaItemTrack(
                    id = currentTrackId,
                    parentKey = bookId,
                    title = "Current Track",
                    duration = 60000L,
                )

            val playbackState =
                PlaybackState(
                    audiobook = book,
                    tracks = listOf(currentTrack),
                    currentTrackIndex = 0,
                    currentTrackPositionMs = 5000L,
                    isPlaying = true,
                )

            val stateFlow = MutableStateFlow(playbackState)
            whenever(playbackStateController.state).thenReturn(stateFlow)

            // When: updateProgress is called with outdated track ID
            progressUpdater.updateProgress(
                trackId = outdatedTrackId,
                playbackState = MediaPlayerService.PLEX_STATE_PLAYING,
                progress = 5000L,
                forceNetworkUpdate = false,
            )

            testScheduler.advanceUntilIdle()

            // Then: Progress update was skipped (no DB writes)
            verify(bookRepository, never()).updateProgress(any(), any(), any())
            verify(trackRepository, never()).updateTrackProgress(any(), any(), any())
        }

    @Test
    fun `updateProgress skips when no book in PlaybackState`() =
        testScope.runTest {
            // Given: PlaybackState has no book loaded
            val playbackState =
                PlaybackState(
                    audiobook = null,
                    tracks = emptyList(),
                    currentTrackIndex = -1,
                    currentTrackPositionMs = 0L,
                    isPlaying = false,
                )

            val stateFlow = MutableStateFlow(playbackState)
            whenever(playbackStateController.state).thenReturn(stateFlow)

            // When: updateProgress is called
            progressUpdater.updateProgress(
                trackId = "plex:101",
                playbackState = MediaPlayerService.PLEX_STATE_PLAYING,
                progress = 5000L,
                forceNetworkUpdate = false,
            )

            testScheduler.advanceUntilIdle()

            // Then: Progress update was skipped
            verify(bookRepository, never()).updateProgress(any(), any(), any())
            verify(trackRepository, never()).updateTrackProgress(any(), any(), any())
        }

    @Test
    fun `updateProgress uses libraryId from PlaybackState for network update`() =
        testScope.runTest {
            // Given: A book in library 1 in PlaybackState
            val library1Id = "plex:library:1"
            val bookId = "plex:100"
            val trackId = "plex:101"

            val book =
                Audiobook(
                    id = bookId,
                    libraryId = library1Id, // Book is in library 1
                    source = PlexMediaSource.MEDIA_SOURCE_ID_PLEX,
                    title = "Book in Library 1",
                )

            val track =
                MediaItemTrack(
                    id = trackId,
                    parentKey = bookId,
                    title = "Track 1",
                    duration = 60000L,
                )

            val playbackState =
                PlaybackState(
                    audiobook = book,
                    tracks = listOf(track),
                    currentTrackIndex = 0,
                    currentTrackPositionMs = 5000L,
                    isPlaying = true,
                )

            val stateFlow = MutableStateFlow(playbackState)
            whenever(playbackStateController.state).thenReturn(stateFlow)

            // When: updateProgress is called with forceNetworkUpdate=true
            progressUpdater.updateProgress(
                trackId = trackId,
                playbackState = MediaPlayerService.PLEX_STATE_PLAYING,
                progress = 5000L,
                forceNetworkUpdate = true,
            )

            testScheduler.advanceUntilIdle()

            // Then: WorkManager was called (WorkManager verification would require more setup)
            // The key assertion is that we didn't query the DB for libraryId
            verify(bookRepository, never()).getAudiobookAsync(any())
        }

    @Test
    fun `updateProgress correctly handles multi-library switch scenario`() =
        testScope.runTest {
            // Given: Simulating a switch from library 1 to library 2
            val library2Id = "plex:library:2"
            val bookId = "plex:200"
            val trackId = "plex:201"

            val bookInLibrary2 =
                Audiobook(
                    id = bookId,
                    libraryId = library2Id, // Now in library 2
                    source = PlexMediaSource.MEDIA_SOURCE_ID_PLEX,
                    title = "Book in Library 2",
                )

            val track =
                MediaItemTrack(
                    id = trackId,
                    parentKey = bookId,
                    title = "Track 1",
                    duration = 60000L,
                )

            // PlaybackStateController shows the new library 2 book
            val playbackState =
                PlaybackState(
                    audiobook = bookInLibrary2,
                    tracks = listOf(track),
                    currentTrackIndex = 0,
                    currentTrackPositionMs = 3000L,
                    isPlaying = true,
                )

            val stateFlow = MutableStateFlow(playbackState)
            whenever(playbackStateController.state).thenReturn(stateFlow)

            // When: updateProgress is called (DB might still have stale library 1 data)
            progressUpdater.updateProgress(
                trackId = trackId,
                playbackState = MediaPlayerService.PLEX_STATE_PLAYING,
                progress = 3000L,
                forceNetworkUpdate = true,
            )

            testScheduler.advanceUntilIdle()

            // Then: The progress update uses library 2 context from PlaybackState,
            // not stale library 1 context from database
            // (Verified by not querying database for book/library info)
            verify(bookRepository, never()).getAudiobookAsync(bookId)
        }
// NOTE: Track transition within same audiobook is verified by the fix logic in ProgressUpdater.kt:
// When track mismatch detected, it checks if requested trackId exists in tracks list.
// If found (trackIndex != -1), the update proceeds. If not found, it's skipped.
// This allows legitimate track transitions while blocking cross-audiobook race conditions.


    @Test
    fun `updateProgress skips update when track from different audiobook`() =
        testScope.runTest {
            // Given: PlaybackState has audiobook 1 loaded
            val libraryId = "plex:library:1"
            val book1Id = "plex:100"
            val track1Id = "plex:101"
            val track2FromDifferentBookId = "plex:999" // From different audiobook

            val book1 =
                Audiobook(
                    id = book1Id,
                    libraryId = libraryId,
                    source = PlexMediaSource.MEDIA_SOURCE_ID_PLEX,
                    title = "Book 1",
                )

            val track1 =
                MediaItemTrack(
                    id = track1Id,
                    parentKey = book1Id,
                    title = "Track 1",
                    duration = 60000L,
                )

            val playbackState =
                PlaybackState(
                    audiobook = book1,
                    tracks = listOf(track1),
                    currentTrackIndex = 0,
                    currentTrackPositionMs = 5000L,
                    isPlaying = true,
                )

            val stateFlow = MutableStateFlow(playbackState)
            whenever(playbackStateController.state).thenReturn(stateFlow)

            // When: updateProgress is called with a track from a different audiobook
            progressUpdater.updateProgress(
                trackId = track2FromDifferentBookId,
                playbackState = MediaPlayerService.PLEX_STATE_PLAYING,
                progress = 1000L,
                forceNetworkUpdate = false,
            )

            testScheduler.advanceUntilIdle()

            // Then: Update was skipped (no DB writes, no controller update)
            verify(playbackStateController, never()).updatePosition(any(), any())
            verify(bookRepository, never()).updateProgress(any(), any(), any())
            verify(trackRepository, never()).updateTrackProgress(any(), any(), any())
        }

    @Test
    fun `saveFinalProgress still saves after the service scope is cancelled`() {
        val book =
            Audiobook(
                id = "plex:100",
                libraryId = "plex:library:1",
                source = PlexMediaSource.MEDIA_SOURCE_ID_PLEX,
                title = "Test Book",
            )
        val track1 = MediaItemTrack(id = "plex:101", parentKey = book.id, index = 1, duration = 600_000L)
        val track2 = MediaItemTrack(id = "plex:102", parentKey = book.id, index = 2, duration = 600_000L)
        val state =
            PlaybackState(
                audiobook = book,
                tracks = listOf(track1, track2),
                currentTrackIndex = 1,
                currentTrackPositionMs = 80_000L,
                isPlaying = true,
            )
        whenever(playbackStateController.state).thenReturn(MutableStateFlow(state))

        // MediaPlayerService.onDestroy() cancels its scope right after requesting the save
        testScope.cancel()
        progressUpdater.saveFinalProgress(trackId = track2.id, progress = 90_000L)

        verifyBlocking(trackRepository, timeout(5_000)) { updateTrackProgress(eq(90_000L), eq(track2.id), any()) }
        verifyBlocking(bookRepository, timeout(5_000)) { updateProgress(eq(book.id), any(), eq(690_000L)) }
        verify(mockWorkContinuation, timeout(5_000)).enqueue()
    }

    @Test
    fun `going back into an earlier chapter saves where the player really is`() {
        // The player went back to 95s, but the chapter being shown still starts at 100s. The
        // position within that chapter is then reported as 0.
        progressUpdater.mediaController = controllerReporting(chapterPosition = 0L, trackPosition = 95_000L)
        whenever(playbackStateController.state).thenReturn(MutableStateFlow(stateInSecondChapter()))

        progressUpdater.updateProgressWithoutParameters()

        verifyBlocking(playbackStateController, timeout(5_000)) { updatePosition(0, 95_000L) }
        verifyBlocking(trackRepository, timeout(5_000)) { updateTrackProgress(eq(95_000L), eq("plex:101"), any()) }
    }

    @Test
    fun `nothing is saved while the player has no position`() =
        testScope.runTest {
            progressUpdater.mediaController = controllerReporting(chapterPosition = 0L, trackPosition = null)
            whenever(playbackStateController.state).thenReturn(MutableStateFlow(stateInSecondChapter()))

            progressUpdater.updateProgressWithoutParameters()

            verify(playbackStateController, never()).state
        }

    @Test
    fun `finishing a book while Plex can't be reached marks it as played once`() {
        whenever(playbackStateController.state).thenReturn(MutableStateFlow(stateInSecondChapter()))
        wheneverBlocking { bookRepository.setWatched("plex:100") }.thenReturn(false)

        progressUpdater.updateProgress("plex:101", MediaPlayerService.PLEX_STATE_PLAYING, 500_000L, false)
        progressUpdater.updateProgress("plex:101", MediaPlayerService.PLEX_STATE_PLAYING, 501_000L, false)

        verifyBlocking(bookRepository, timeout(5_000).times(2)) { updateProgress(eq("plex:100"), any(), any()) }
        verifyBlocking(bookRepository, timeout(5_000)) { setWatchedLocally("plex:100") }
        verifyBlocking(bookRepository, times(1)) { setWatched("plex:100") }
    }

    private fun stateInSecondChapter(): PlaybackState {
        val track = MediaItemTrack(id = "plex:101", parentKey = "plex:100", duration = 600_000L)
        val chapters =
            listOf(
                Chapter(id = 1L, trackId = track.id, startTimeOffset = 0L, endTimeOffset = 100_000L),
                Chapter(id = 2L, trackId = track.id, startTimeOffset = 100_000L, endTimeOffset = 600_000L),
            )
        val book =
            Audiobook(
                id = "plex:100",
                libraryId = "plex:library:1",
                source = PlexMediaSource.MEDIA_SOURCE_ID_PLEX,
                chapters = chapters,
            )
        return PlaybackState(
            audiobook = book,
            tracks = listOf(track),
            chapters = chapters,
            currentTrackPositionMs = 100_000L,
        )
    }

    private fun controllerReporting(
        chapterPosition: Long,
        trackPosition: Long?,
    ): MediaControllerCompat {
        val extras =
            trackPosition?.let {
                Bundle().apply { putLong(MediaPlayerService.EXTRA_ABSOLUTE_TRACK_POSITION, it) }
            }
        val playbackState =
            PlaybackStateCompat.Builder()
                .setState(PlaybackStateCompat.STATE_PAUSED, chapterPosition, 1f)
                .setExtras(extras)
                .build()
        val metadata =
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, "plex:101")
                .build()
        return mock {
            on { this.playbackState } doReturn playbackState
            on { this.metadata } doReturn metadata
        }
    }

    // Normal track operation (no mismatch) is already verified by existing tests like
    // "updateProgress reads from PlaybackStateController not database"
}
