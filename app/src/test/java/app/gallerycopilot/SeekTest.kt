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
