package local.oss.chronicle.features.player

/**
 * Decides when a book being played should be marked as played: once each time it is listened to,
 * rather than on every progress update near its end.
 */
class FinishedBookTracker {
    private var finishedBookId: String? = null

    /** Whether reaching [progress] finishes the book, and it wasn't already finished before */
    @Synchronized
    fun isNewlyFinished(
        bookId: String,
        progress: Long,
        duration: Long,
    ): Boolean {
        // Going back a little to hear the ending again isn't another play, but starting over is
        if (bookId == finishedBookId && progress < duration / 2) {
            finishedBookId = null
        }
        // The duration is 0 until the book's tracks have been loaded
        val isNearEnd = duration > 0 && duration - progress <= ProgressUpdater.BOOK_FINISHED_END_OFFSET_MILLIS
        if (!isNearEnd || bookId == finishedBookId) {
            return false
        }
        finishedBookId = bookId
        return true
    }
}
