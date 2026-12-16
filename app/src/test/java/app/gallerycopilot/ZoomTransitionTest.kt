package app.gallerycopilot

import org.junit.Assert.*
import org.junit.Test

class ZoomTransitionTest {
    @Test fun portraitStartsInsideReviewFrame() {
        val start = Zoom.reviewFrame(1220, 2656, .5f, 0f, 501f, 1220f, 1654f)
        assertEquals(1654f, start.scale * 2440f, .01f)
        assertEquals(0f, start.x)
        assertEquals(0f, start.y)
    }

    @Test fun landscapeStartsAtOriginalWidthAndOffset() {
        val start = Zoom.reviewFrame(1220, 2656, 1.5f, 30f, 460f, 1100f, 1600f)
        assertEquals(1100f, start.scale * 1220, .01f)
        assertEquals(-30f, start.x)
        assertEquals(-68f, start.y)
    }

    @Test fun panAndScaleReverseWithoutJumping() {
        val start = Zoom(.6f, 0f, -10f)
        val end = Zoom(3f, 240f, 60f)
        assertEquals(start, start.toward(end, 0f))
        assertEquals(end, start.toward(end, 1f))
        val middle = start.toward(end, .5f)
        assertEquals(1.8f, middle.scale, .001f)
        assertEquals(120f, middle.x)
        assertEquals(25f, middle.y)
        val frames = (10 downTo 0).map { start.toward(end, it / 10f) }
        assertTrue(frames.zipWithNext().all { (a,b) -> a.scale > b.scale && a.x > b.x })
        assertEquals(start, frames.last())
    }
}
