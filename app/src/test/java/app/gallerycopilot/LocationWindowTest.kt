package app.gallerycopilot

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class LocationWindowTest {
    private val photos = (0..30).map { Photo("p$it", "1", "a${it % 2}", 1, 1) }

    @Test fun windowFollowsAlbumDecisionsAndUndo() {
        val deck = Deck(photos, mapOf(photos[2].key to -1L))
        deck.album = "a0"
        val initial = listOf(0,4,6,8,10).map { photos[it] }
        assertEquals(initial, deck.locationWindow())
        deck.move(Move.Keep)
        assertEquals(photos[4], deck.locationWindow().first())
        deck.move(Move.Undo)
        assertEquals(initial, deck.locationWindow())
    }

    @Test fun movingForwardAndBackReusesFinishedLookups() = runBlocking {
        val calls = mutableListOf<String>()
        val reader = LocationWindow(this) { p, _ -> calls.add(p.uri); p.uri }
        reader.update(photos)
        repeat(5) { yield() }
        assertEquals(5, calls.size)
        reader.update(photos.drop(1))
        assertEquals("p1", reader.label.value?.second)
        yield()
        reader.update(photos)
        assertEquals("p0", reader.label.value?.second)
        assertEquals(6, calls.size)
        reader.close()
        assertNull(reader.cached(photos.first()))
    }

    @Test fun inFlightWorkIsPromotedAndObsoleteJobsCancel() = runBlocking {
        val calls = mutableListOf<String>()
        val cancelled = mutableListOf<String>()
        val reader = LocationWindow(this) { p, _ ->
            calls.add(p.uri)
            try { awaitCancellation() } finally { cancelled.add(p.uri) }
        }
        try {
            reader.update(photos)
            yield()
            assertEquals(listOf("p0","p1","p2"), calls)
            reader.update(photos.drop(1))
            yield()
            assertEquals(listOf("p0","p1","p2","p3"), calls)
            assertEquals(listOf("p0"), cancelled)
        } finally { reader.close() }
    }

    @Test fun failuresUseCoordinatesAndDoNotBlockOtherPhotos() = runBlocking {
        val reader = LocationWindow(this) { p, publish ->
            if (p == photos[0]) {
                publish("coords")
                error("unavailable")
            }
            "no GPS"
        }
        reader.update(photos.take(2))
        yield()
        assertEquals("coords", reader.label.value?.second)
        assertEquals("no GPS", reader.cached(photos[1]))
        reader.close()
    }
}
