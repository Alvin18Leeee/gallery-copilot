package app.gallerycopilot

import org.junit.Assert.*
import org.junit.Test

class DeckTest {
    private val a = Photo("a", "1", "Camera", 1, 10)
    private val b = Photo("b", "1", "Screenshots", 1, 20)
    private val c = Photo("c", "1", "Camera", 1, 30)
    private val photos = listOf(a, b, c)
    private val deck = Deck(photos, emptyMap())

    @Test fun reviewUsesCaptureOrFallbackDateAndKeepsMediaOrderForTies() {
        val imported = a.copy(date = 1000L)
        val undated = b.copy(date = 2000L, hasCaptureTime = false)
        val recent = c.copy(date = 3000L)
        val tied = recent.copy(uri = "d")
        val loaded = Deck(listOf(imported, undated, recent, tied), mapOf(recent.key to 1L))
        assertEquals(listOf(recent, tied, undated, imported), loaded.photos)
        assertEquals(tied, loaded.current)
        assertEquals(undated, loaded.next)
        loaded.album = "Camera"
        assertEquals(tied, loaded.current)
        assertEquals(imported, loaded.next)
    }

    private fun preview(x: Float, y: Float = 0f) = dragPreview(x, y, deck.next, deck.undoTarget)

    @Test fun rightDragShowsUndoTargetEvenBeforeThreshold() {
        assertNull(preview(10f))
        deck.move(Move.Keep)
        assertEquals(a, preview(10f))
        assertEquals(a, preview(110f, -35f))
        assertEquals(c, preview(-10f))
        assertEquals(c, preview(5f, -90f))
        assertEquals(b, deck.current)
        assertEquals(1, deck.reviewed)
    }

    @Test fun repeatedRightDragsMatchActualUndoIncludingStagedPhotos() {
        deck.move(Move.Keep)
        deck.move(Move.Stage)
        assertNull(deck.next)
        assertEquals(b, preview(90f))
        assertEquals(preview(90f), deck.move(Move.Undo))
        assertEquals(a, preview(90f))
        assertEquals(preview(90f), deck.move(Move.Undo))
        assertNull(preview(90f))
    }

    @Test fun rightDragUsesFilteredHistoryAfterReload() {
        val loaded = Deck(photos, mapOf(a.key to -1L, b.key to 2L))
        loaded.album = "Camera"
        assertEquals(a, dragPreview(90f, 0f, loaded.next, loaded.undoTarget))
        assertEquals(a, loaded.move(Move.Undo))
    }

    @Test fun downwardDragNeverRevealsEitherNeighbor() {
        deck.move(Move.Keep)
        assertNull(preview(1f, 10f))
        assertNull(preview(-40f, 100f))
        assertNull(preview(50f, 90f))
        assertEquals(c, preview(0f, -90f))
        assertEquals(a, preview(100f, 25f))
    }

    @Test fun downwardDragHasNoHorizontalMotionAndPreservesIntent() {
        for (x in listOf(-60f, 0f, 70f)) {
            assertEquals(0f, dragX(x, 100f))
            assertEquals(Move.Favorite, gesture(x, 100f, 76f))
        }
        assertNull(gesture(90f, 100f, 76f))
        assertEquals(90f, dragX(90f, -100f))
    }

    @Test fun undoSharpensFromExistingPreviewWithoutDimmingAgain() {
        val values = (0..10).map { nextPhotoAlpha(100f, 76f, Move.Undo, it / 10f) }
        assertEquals(.6f, values.first())
        assertEquals(1f, values.last())
        assertTrue(values.zipWithNext().all { (a,b) -> b > a && previewBlur(b) < previewBlur(a) })
        assertEquals(0f, currentPhotoAlpha(Move.Undo, 1f))
        assertTrue(Move.Undo.fliesOut())
        assertFalse(Move.Favorite.fliesOut())
    }

    @Test fun completedAlbumCanUndoStagedAndKeptPhotos() {
        val saved = Deck(photos, mapOf(a.key to 1L, b.key to -2L, c.key to 3L))
        assertNull(saved.current)
        assertEquals(c, saved.move(Move.Undo))
        assertEquals(b, saved.move(Move.Undo))
        assertTrue(saved.staged.isEmpty())
    }

    @Test fun rejectsAmbiguousAndShortGestures() {
        assertNull(gesture(1f, -75f, 76f))
        assertNull(gesture(95f, -95f, 76f))
        assertNull(gesture(90f, 100f, 76f))
        assertEquals(Move.Favorite, gesture(1f, 100f, 76f))
    }

    @Test fun revealTracksDragBeforeRelease() {
        assertEquals(0f, nextPhotoAlpha(0f, 76f, null, 0f))
        assertEquals(.3f, nextPhotoAlpha(38f, 76f, null, 0f))
        assertEquals(.6f, nextPhotoAlpha(76f, 76f, Move.Stage, 0f))
        assertEquals(.6f, nextPhotoAlpha(152f, 76f, Move.Keep, 0f))
    }

    @Test fun shadowFollowsDragAndDisappearsAtRest() {
        assertEquals(0f, photoElevation(0f, 76f, 0f))
        assertEquals(4.5f, photoElevation(38f, 76f, 0f))
        assertEquals(9f, photoElevation(160f, 76f, 0f))
        assertEquals(0f, photoElevation(160f, 76f, 1f))
    }

    @Test fun nextPhotoStaysSoftUntilReleaseAndSharpensOnAdvance() {
        assertEquals(0f, previewBlur(0f))
        assertTrue(previewBlur(.3f) > previewBlur(.6f))
        for (move in listOf(Move.Keep, Move.Stage)) {
            val radii = (0..10).map { previewBlur(nextPhotoAlpha(152f, 76f, move, it / 10f)) }
            assertEquals(4f, radii.first(), .001f)
            assertTrue(radii.zipWithNext().all { (a, b) -> a > b })
            assertEquals(0f, radii.last())
        }
    }

    @Test fun returnFadesOnlyTheNextPhoto() {
        assertEquals(.15f, nextPhotoAlpha(38f, 76f, null, .5f))
        for (action in listOf(null, Move.Favorite)) {
            assertEquals(1f, currentPhotoAlpha(action, .5f))
            assertEquals(1f, currentPhotoAlpha(action, 1f))
            assertEquals(0f, nextPhotoAlpha(100f, 76f, action, 1f))
        }
    }

    @Test fun releaseCrossfadesOnlyWhenAdvancing() {
        for (action in listOf(Move.Stage, Move.Keep)) {
            assertEquals(1f, currentPhotoAlpha(action, 0f))
            assertEquals(.5f, currentPhotoAlpha(action, .5f))
            assertEquals(0f, currentPhotoAlpha(action, 1f))
            assertEquals(.8f, nextPhotoAlpha(100f, 76f, action, .5f), .0001f)
            assertEquals(1f, nextPhotoAlpha(100f, 76f, action, 1f))
        }
    }

    @Test fun directions() {
        assertEquals(Move.Stage, gesture(8f, -90f, 76f))
        assertEquals(Move.Keep, gesture(-77f, -2f, 76f))
        assertEquals(Move.Undo, gesture(85f, 2f, 76f))
    }

    @Test fun undoRestoresOrder() {
        assertNull(deck.move(Move.Undo))
        deck.move(Move.Keep)
        deck.move(Move.Stage)
        assertEquals(c, deck.current)
        assertEquals(b, deck.move(Move.Undo))
        assertTrue(deck.staged.isEmpty())
        deck.move(Move.Undo)
        assertEquals(a, deck.current)
        assertEquals(b, deck.next)
    }

    @Test fun filteredUndoPreservesOtherAlbums() {
        deck.move(Move.Stage)
        deck.move(Move.Stage)
        deck.album = "Camera"
        assertEquals(c, deck.current)
        deck.move(Move.Undo)
        assertEquals(setOf(b), deck.staged)
        deck.restore(b)
        deck.album = null
        assertEquals(0, deck.reviewed)
        assertEquals(b, deck.next)
    }

    @Test fun restoreProgressAndRestart() {
        val loaded = Deck(photos, mapOf(a.key to -2L, c.key to 1L, b.key to 3L))
        assertNull(loaded.current)
        assertEquals(setOf(a), loaded.staged)
        assertEquals(b, loaded.move(Move.Undo))
        loaded.resumeReview()
        assertEquals(b, loaded.current)
        assertEquals(listOf(c, a), loaded.restart())
        assertTrue(loaded.staged.isEmpty())
        assertEquals(a, loaded.current)
        assertEquals(0, loaded.reviewed)
    }

    @Test fun restartOnlyResetsSelectedAlbum() {
        deck.move(Move.Keep)
        deck.move(Move.Stage)
        deck.move(Move.Stage)
        deck.album = "Camera"
        deck.restart()
        assertEquals(setOf(b), deck.staged)
        assertEquals(a, deck.current)
        deck.album = null
        assertEquals(1, deck.reviewed)
        assertEquals(c, deck.next)
    }

    @Test fun unconfirmedFavoriteNeverAdvances() {
        assertNull(deck.move(Move.Favorite))
        assertEquals(a, deck.current)
        assertEquals(0, deck.reviewed)
    }

    @Test fun favoriteToggleKeepsPreviewButUsesNewVersionForDecisions() {
        deck.move(Move.Stage)
        val original = deck.current!!
        for (favorite in listOf(true, false)) {
            val updated = Photo("b", if (favorite) "2" else "3", "Screenshots", 1, 20, favorite)
            assertTrue(deck.updateFavorite(deck.current!!, updated))
            assertEquals(updated.key, deck.current!!.key)
            assertEquals(favorite, deck.current!!.favorite)
            assertEquals(original.previewKey, deck.current!!.previewKey)
            assertEquals(c, deck.next)
            assertEquals(1, deck.reviewed)
            assertEquals(setOf(a), deck.staged)
            assertNull(deck.value(updated))
        }
        val kept = deck.move(Move.Keep)!!
        assertNotNull(deck.value(kept))
        assertNull(deck.value(original))
        assertEquals(c, Deck(deck.photos, mapOf(a.key to -1L, kept.key to 2L)).current)
    }

    @Test fun favoriteSurvivesAlbumSwitchWithoutResettingQueue() {
        deck.album = "Camera"
        assertTrue(deck.updateFavorite(a, a.copy(favorite = true)))
        assertTrue(deck.subset.first().favorite)
        assertEquals(c, deck.next)
        deck.album = null
        assertTrue(deck.current!!.favorite)
        assertEquals(b, deck.next)
    }

    @Test fun staleFavoriteResultCannotReplaceAnotherPreview() {
        assertFalse(deck.updateFavorite(a, a.copy(bytes = 25)))
        assertFalse(deck.updateFavorite(a, b))
        deck.move(Move.Keep)
        assertFalse(deck.updateFavorite(a, a.copy(favorite = true)))
        assertEquals(b, deck.current)
    }

    @Test fun doubleTapCoversWideAndTallImagesThenRestoresFit() {
        val filled = Zoom().doubleTap(1200, 1600, 1.5f)
        assertEquals(Zoom(2f), filled)
        assertEquals(Zoom(), filled.doubleTap(1200, 1600, 1.5f))
        assertEquals(Zoom(1.5f), Zoom().doubleTap(1200, 1600, .5f))
        val alreadyFillsScreen = Zoom().doubleTap(1200, 1600, .75f)
        assertEquals(Zoom(2f), alreadyFillsScreen)
        assertEquals(Zoom(), alreadyFillsScreen.doubleTap(1200, 1600, .75f))
    }

    @Test fun fullScreenZoomUsesEntirePhoneAndAllowsPanning() {
        val zoom = Zoom().doubleTap(1220, 2656, 4f / 3f)
        assertEquals(2656f, 1220f / (4f / 3f) * zoom.scale, .01f)
        val moved = zoom.change(1220, 2656, 4f / 3f, 1f, 610f, 1328f, 200f, 50f)
        assertEquals(200f, moved.x, .01f)
        assertEquals(0f, moved.y, .01f)
        assertEquals(Zoom(), moved.change(1220, 2656, 4f / 3f, .2f, 610f, 1328f, 0f, 0f))
    }

    @Test fun doubleTapKeepsTheTappedPointInPlaceWithinPhotoBounds() {
        val fit = Zoom()
        assertEquals(Zoom(2f, 300f, -400f), fit.doubleTap(1200, 1600, .75f, 300f, 1200f))
        assertEquals(Zoom(2f, 300f, 0f), fit.doubleTap(1200, 1600, 1.5f, 300f, 1200f))
        assertEquals(Zoom(8f, 4200f, 0f), fit.doubleTap(1200, 1600, 6f, 0f, 800f))
    }

    @Test fun panoramaCanPanAtFullCoverage() {
        val filled = Zoom().doubleTap(1200, 1600, 6f)
        assertEquals(Zoom(8f), filled)
        assertEquals(Zoom(8f,100f,0f), filled.change(1200,1600,6f,1f,600f,800f,100f,0f))
    }

    @Test fun zoomClampsPanAndReturnsToFit() {
        val z = Zoom().change(1200, 1600, 2f, 2f, 300f, 800f, 0f, 0f)
        assertEquals(Zoom(2f,300f,0f), z)
        assertEquals(Zoom(2f,600f,0f), z.change(1200,1600,2f,1f,0f,0f,900f,800f))
        assertEquals(Zoom(), z.change(1200,1600,2f,0.4f,300f,800f,0f,0f))
    }

    @Test fun changedOrInaccessiblePhotosAreNeverSubmitted() {
        val loaded = Deck(listOf(a.copy(version = "2")), mapOf(a.key to -1L, b.key to -2L))
        assertTrue(loaded.staged.isEmpty())
        assertEquals(0, loaded.reviewed)
    }
}
