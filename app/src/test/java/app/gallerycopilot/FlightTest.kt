package app.gallerycopilot

import kotlin.math.hypot
import org.junit.Assert.*
import org.junit.Test

class FlightTest {
    @Test fun everyButtonProducesItsOwnGestureAndPreview() {
        val next = Photo("next", "1", "Camera", 0, 1)
        val previous = next.copy(uri = "previous")
        for (move in Move.entries) {
            val drag = move.buttonDrag(76f)
            assertEquals(move, gesture(drag.x, drag.y, 76f))
            val expected = when (move) {
                Move.Favorite -> null
                Move.Undo -> previous
                else -> next
            }
            assertEquals(expected, dragPreview(drag.x, drag.y, next, previous))
            if (move.fliesOut()) {
                val flight = path(drag.x, drag.y, drag.vx, drag.vy)
                assertTrue(flight.dx * drag.x + flight.dy * drag.y > 0f)
                assertEquals(0f, flight.dx * drag.y - flight.dy * drag.x, .001f)
            } else {
                assertEquals(0f, drag.x)
                assertTrue(drag.y > 0f)
                assertEquals(1f, currentPhotoAlpha(move, 1f))
            }
        }
    }

    private fun path(x: Float, y: Float, vx: Float, vy: Float) =
        releaseFlight(1200, 1600, .75f, x, y, vx, vy, 180f)

    @Test fun undoFliesOutAlongRightwardReleaseAngle() {
        for (vy in listOf(-840f, 0f, 840f)) {
            val move = gesture(460f, 55f, 76f)
            assertEquals(Move.Undo, move)
            assertTrue(move.fliesOut())
            val p = path(460f, 55f, 2100f, vy)
            assertTrue(p.dx > 0f)
            assertEquals(vy / 2100f, p.dy / p.dx, .001f)
            assertEquals(0f, currentPhotoAlpha(move, 1f))
            assertEquals(1f, nextPhotoAlpha(460f, 76f, move, 1f))
        }
    }

    @Test fun curvedSwipeFollowsFinalTangentAndSpeed() {
        val p = path(-400f, -40f, -2000f, 900f)
        assertTrue(p.dx < 0 && p.dy > 0)
        assertEquals(-.45f, p.dy / p.dx, .0001f)
        assertEquals(hypot(2000f, 900f), hypot(p.dx, p.dy) * p.initialRate * 1000f / FLIGHT_MS, .01f)
        assertTrue(-400f + p.dx <= -1599.9f)
    }

    @Test fun upwardSwipeContinuesDiagonally() {
        val p = path(120f, -380f, 700f, -2100f)
        assertEquals(-3f, p.dy / p.dx, .001f)
        assertTrue(-380f + p.dy <= -1799.9f)
    }

    @Test fun pausedOrReversedSwipeUsesOverallDirection() {
        for (vx in listOf(0f, 30f, 2000f)) {
            val p = path(-400f, 100f, vx, 0f)
            assertTrue(p.dx < 0)
            assertEquals(-.25f, p.dy / p.dx, .001f)
        }
    }

    @Test fun fastFlickNeverBacktracks() {
        val p = path(-400f, 0f, -30000f, 0f)
        assertEquals(0f, p.fraction(0f))
        assertEquals(1f, p.fraction(1f))
        for (i in 1..100) assertTrue(p.fraction(i / 100f) >= p.fraction((i - 1) / 100f))
    }
}
