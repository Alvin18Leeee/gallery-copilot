package app.gallerycopilot

import org.junit.Assert.*
import org.junit.Test

class SeekTest {
    private val photos = List(6) { Photo("p$it", "1", "album${it % 2}", 10L - it, 10) }
    private val decisions = mutableMapOf<String, Long>()
    private val ranks = mutableMapOf<String, Long>()
    private fun reload() = Deck(photos, decisions, ranks)
    private val deck = reload()

    private fun save(changed: List<Photo>) {
        for (p in changed) {
            deck.value(p)?.let { decisions[p.key] = it } ?: decisions.remove(p.key)
            deck.rank(p)?.let { ranks[p.key] = it } ?: ranks.remove(p.key)
        }
    }

    @Test fun releaseWaitsForExplicitConfirmationAndResumesWithFreshThreshold() {
        val scrub = ScrubState()
        assertEquals(30, scrub.begin(30))
        scrub.preview = 60
        scrub.finish(30, false)
        assertTrue(scrub.active)
        assertFalse(scrub.dragging)
        assertFalse(scrub.confirming)
        assertEquals(60, scrub.target)
        val cursor = ScrubCursor(30, 100, 12f, scrub.begin(30))
        assertEquals(60, cursor.move(-10f, 1f))
        assertEquals(30, cursor.move(-32f, 1f))
        assertEquals(30, cursor.move(-10f, 1f))
        scrub.preview = cursor.move(-7f, 1f)
        scrub.finish(30, false)
        assertEquals(25, scrub.target)
        assertFalse(scrub.confirming)
        scrub.confirm()
        assertTrue(scrub.confirming)
        assertTrue(scrub.active)
        scrub.cancel()
        assertFalse(scrub.active)
    }

    @Test fun cancellingOrReturningToAnchorClearsPendingPreview() {
        val scrub = ScrubState()
        repeat(3) { mode ->
            scrub.begin(30)
            scrub.preview = 40
            scrub.finish(30, false)
            assertEquals(40, scrub.begin(30))
            if (mode == 0) scrub.cancelling = true
            if (mode == 1) scrub.preview = 30
            scrub.finish(30, mode == 2)
            assertFalse(scrub.active)
            assertFalse(scrub.cancelling)
            assertNull(scrub.target)
        }
    }

    @Test fun anchorFeedbackOnlyOnArrivalOrCrossing() {
        val path = listOf(10, 10, 12, 11, 10, 10, 9, 13, 8, 10)
        assertEquals(listOf(10, 13, 8, 10), path.zipWithNext().mapNotNull { (from, to) ->
            to.takeIf { reachedScrubAnchor(10, from, to) }
        })
        assertTrue(reachedScrubAnchor(0, 1, 0))
        assertTrue(reachedScrubAnchor(20, 19, 20))
    }

    @Test fun returningToAnchorRearmsJitterFilterInBothDirections() {
        val cursor = ScrubCursor(50, 100, 12f)
        repeat(3) {
            assertEquals(53, cursor.move(15f, 1f))
            assertEquals(50, cursor.move(-2.6f, 1f))
            assertEquals(50, cursor.move(-11f, 1f))
            assertEquals(49, cursor.move(-2f, 1f))
            assertEquals(50, cursor.move(1f, 1f))
            assertEquals(50, cursor.move(6f, 1f))
            assertEquals(50, cursor.move(-6f, 1f))
        }
    }

    @Test fun draggingBeyondQueueStartCannotBypassJitterFilter() {
        val cursor = ScrubCursor(0, 100, 12f)
        assertEquals(0, cursor.move(-40f, 1f))
        assertEquals(0, cursor.move(10f, 1f))
        assertEquals(1, cursor.move(3f, 1f))
    }

    @Test fun initialJitterIsDiscardedWithoutLosingLaterFineAdjustments() {
        for (sign in listOf(-1f, 1f)) {
            val gate = ScrubStart(12f)
            repeat(10) {
                assertEquals(0f, gate.accept(8f * sign))
                assertEquals(0f, gate.accept(-8f * sign))
            }
            assertEquals(0f, gate.accept(12f * sign))
            assertEquals(2f * sign, gate.accept(2f * sign))
            assertEquals(-.5f * sign, gate.accept(-.5f * sign))
        }
    }

    @Test fun scrubBlurRemainsAtFullStrengthWhenAnimationFinishes() {
        assertEquals(0f, reviewBlur(1f, 0f))
        assertEquals(3.5f, reviewBlur(1f, .5f))
        assertEquals(7f, reviewBlur(1f, 1f))
        assertEquals(previewBlur(.3f), reviewBlur(.3f, 0f))
    }

    @Test fun upwardDragAcceleratesWithoutTrackingTheFingerAndDownwardDragSlows() {
        fun rate(level: Int) = scrubRate(4800, 400f, level, 18f)
        assertEquals(6f, rate(-1), .001f)
        assertEquals(2f, rate(0), .001f)
        assertEquals(.5f, rate(1), .001f)
        assertEquals(1f, rate(2) * 18f, .001f)
        assertTrue(scrubRate(12, 400f, 2, 18f) < scrubRate(12, 400f, 1, 18f))
    }

    @Test fun temporarySkipPersistsOnlyMarkersAndSubsequentDecisions() {
        save(deck.seek(3, false, true))
        assertEquals(photos[3], deck.current)
        save(listOf(deck.move(Move.Keep)!!))
        val loaded = reload()
        assertEquals(1, loaded.reviewed)
        assertEquals(photos[0], loaded.current)
        assertEquals(photos.take(3).toSet(), loaded.staged)
        loaded.move(Move.Keep)
        assertFalse(photos[0] in loaded.staged)
    }

    @Test fun temporaryRewindRemovesOnlyRequestedMarkers() {
        save(deck.seek(5, true, true))
        assertEquals(3, deck.stagedSince(2))
        save(deck.seek(2, false, false))
        assertEquals(photos[2], deck.current)
        assertEquals(photos[5], reload().current)
        assertEquals(photos.take(2).toSet(), reload().staged)
    }

    @Test fun savedRewindReplaysInUndoOrderAcrossAlbums() {
        deck.album = "album0"
        save(deck.seek(3, true, true))
        deck.album = null
        save(deck.seek(4, true, false))
        assertEquals(photos[2], deck.photoAt(1))
        save(deck.seek(1, true, true))
        val loaded = reload()
        assertEquals(photos[2], loaded.current)
        assertEquals(photos[4], loaded.next)
        assertEquals(photos[1], loaded.photoAt(3))
        assertEquals(3, loaded.staged.size)
        assertEquals(photos[0], loaded.undoTarget)
        assertNull(loaded.photoAt(-1))
        assertNull(loaded.photoAt(6))
    }

    @Test fun persistedJumpReconcilesTemporarySkipsAndAllowsRestart() {
        save(deck.seek(5, false, false))
        save(deck.seek(2, true, false))
        assertEquals(photos[2], reload().current)
        save(deck.seek(6, true, true))
        assertNull(reload().current)
        save(deck.seek(0, true, true))
        assertEquals(4, reload().staged.size)
        save(deck.restart())
        assertTrue(ranks.isEmpty())
        assertTrue(decisions.isEmpty())
    }

    @Test fun replayedFavoriteKeepsMarkerAndReplacesOldVersion() {
        save(deck.seek(2, true, true))
        save(deck.seek(0, true, true))
        val original = deck.current!!
        val updated = original.copy(version = "2", favorite = true)
        assertTrue(deck.updateFavorite(original, updated))
        save(listOf(original, updated))
        assertNull(decisions[original.key])
        assertNull(ranks[original.key])
        val loaded = Deck(deck.photos, decisions, ranks)
        assertTrue(loaded.current!! in loaded.staged)
        assertEquals(updated.key, loaded.current!!.key)
    }
}
