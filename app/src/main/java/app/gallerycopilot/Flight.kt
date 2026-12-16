package app.gallerycopilot

import kotlin.math.hypot

const val FLIGHT_MS = 190
const val BUTTON_DRAG_MS = 155

data class ButtonDrag(val x: Float, val y: Float) {
    val vx get() = x * 1000f / BUTTON_DRAG_MS
    val vy get() = y * 1000f / BUTTON_DRAG_MS
}

fun Move.buttonDrag(threshold: Float): ButtonDrag {
    val distance = threshold * 1.25f
    return when (this) {
        Move.Keep -> ButtonDrag(-distance, 0f)
        Move.Stage -> ButtonDrag(0f, -distance)
        Move.Favorite -> ButtonDrag(0f, distance)
        Move.Undo -> ButtonDrag(distance, 0f)
    }
}

data class Flight(val dx: Float, val dy: Float, val initialRate: Float) {
    // Start at the finger's speed, then accelerate enough to clear the viewport.
    fun fraction(t: Float) = t * (initialRate + (1f - initialRate) * t)
}

fun releaseFlight(width: Int, height: Int, aspect: Float, x: Float, y: Float,
                  vx: Float, vy: Float, minSpeed: Float): Flight {
    val speed = hypot(vx, vy)
    val distance = hypot(x, y)
    if (distance == 0f) return Flight(0f, 0f, 0f)
    // Ignore lift-off jitter and a last-moment reversal toward the center.
    val useVelocity = speed > minSpeed && x * vx + y * vy > 0f
    val ux = if (useVelocity) vx / speed else x / distance
    val uy = if (useVelocity) vy / speed else y / distance
    val photoWidth = minOf(width.toFloat(), height * aspect)
    val photoHeight = minOf(height.toFloat(), width / aspect)
    val radius = hypot(photoWidth, photoHeight) / 2f
    // Intersect the release ray with the viewport expanded by the rotating photo.
    fun travel(offset: Float, direction: Float, size: Int): Float {
        if (direction == 0f) return Float.POSITIVE_INFINITY
        val edge = size / 2f + radius
        return ((if (direction > 0f) edge else -edge) - offset) / direction
    }
    val length = minOf(travel(x, ux, width), travel(y, uy, height)).coerceAtLeast(1f)
    val rate = if (useVelocity) (speed * FLIGHT_MS / 1000f / length).coerceAtMost(2f) else 0f
    return Flight(ux * length, uy * length, rate)
}
