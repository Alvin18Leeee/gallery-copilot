package app.gallerycopilot

import kotlin.math.abs

data class Photo(val uri: String, val version: String, val album: String,
                 val date: Long, val bytes: Long, val favorite: Boolean = false,
                 val hasCaptureTime: Boolean = true,
                 val previewKey: String = "$uri#$version") {
    val key = "$uri#$version"
}
enum class Move { Keep, Undo, Stage, Favorite }

private const val MAX_DRAG_ALPHA = 0.60f

fun Move?.fliesOut() = this == Move.Keep || this == Move.Stage || this == Move.Undo

fun currentPhotoAlpha(action: Move?, progress: Float) =
    if (action.fliesOut()) 1f - progress else 1f

fun nextPhotoAlpha(distance: Float, threshold: Float, action: Move?, progress: Float): Float {
    val drag = (distance / threshold).coerceIn(0f, 1f) * MAX_DRAG_ALPHA
    val target = if (action.fliesOut()) 1f else 0f
    return drag + (target - drag) * progress
}

// Keep the background soft until the outgoing photo has been released.
fun previewBlur(alpha: Float): Float = when {
    alpha <= 0f -> 0f
    alpha <= MAX_DRAG_ALPHA -> 7f - 3f * alpha / MAX_DRAG_ALPHA
    else -> 4f * (1f - alpha) / (1f - MAX_DRAG_ALPHA)
}

fun photoElevation(distance: Float, threshold: Float, progress: Float): Float =
    9f * (distance / threshold).coerceIn(0f, 1f) * (1f - progress)

fun gesture(x: Float, y: Float, threshold: Float): Move? = when {
    -y >= threshold && -y > abs(x) * 1.25f -> Move.Stage
    y >= threshold && y > abs(x) * 1.25f -> Move.Favorite
    abs(x) >= threshold && abs(x) > abs(y) * 1.25f ->
        if (x > 0) Move.Undo else Move.Keep
    else -> null
}

// Constrain the visual offset only. The original displacement still determines intent.
fun downwardDrag(x: Float, y: Float) = y > 0f && y >= abs(x)
fun dragX(x: Float, y: Float) = if (downwardDrag(x, y)) 0f else x

fun dragPreview(x: Float, y: Float, next: Photo?, previous: Photo?): Photo? = when {
    downwardDrag(x, y) -> null
    x > abs(y) -> previous
    else -> next
}

class Deck(photos: List<Photo>, saved: Map<String, Long>) {
    // Photo.date already falls back to date_added. Stable ties keep MediaStore's order.
    private val entries = photos.toMutableList().apply { sortByDescending { it.date } }
    val photos: List<Photo> get() = entries
    private val decisions = saved.toMutableMap()
    private var sequence = saved.values.maxOfOrNull { abs(it) } ?: 0L
    val albums = photos.map { it.album }.distinct()
    var album: String? = null
        set(value) {
            field = value
            subset = if (value == null) entries else entries.filter { it.album == value }
            rebuild()
        }
    var subset: List<Photo> = entries
        private set
    private val history = mutableListOf<Photo>()
    val undoTarget: Photo? get() = history.lastOrNull()
    private val queue = ArrayDeque<Photo>()
    val current get() = queue.firstOrNull()
    val next get() = queue.getOrNull(1)
    fun locationWindow() = queue.take(1 + LOCATION_LOOKAHEAD)
    val reviewed get() = history.size
    val staged = linkedSetOf<Photo>()

    init {
        photos.filterTo(staged) { (decisions[it.key] ?: 0) < 0 }
        rebuild()
    }

    private fun rebuild() {
        history.clear()
        queue.clear()
        subset.forEach { if (it.key in decisions) history.add(it) else queue.add(it) }
        history.sortBy { abs(decisions.getValue(it.key)) }
    }

    fun move(action: Move): Photo? {
        if (action == Move.Favorite) return null // Favorites never count as review decisions.
        if (action == Move.Undo) {
            val p = history.removeLastOrNull() ?: return null
            decisions.remove(p.key)
            staged.remove(p)
            queue.addFirst(p)
            return p
        }
        val p = queue.removeFirstOrNull() ?: return null
        history.add(p)
        sequence++
        decisions[p.key] = if (action == Move.Stage) {
            staged.add(p)
            -sequence
        } else sequence
        return p
    }

    fun value(p: Photo) = decisions[p.key]

    fun restore(p: Photo) {
        if (!staged.remove(p)) return
        decisions.remove(p.key)
        rebuild()
    }

    fun resumeReview() = rebuild()

    // Use the new MediaStore version for future decisions, and keep the decoded preview.
    fun updateFavorite(original: Photo, updated: Photo): Boolean {
        if (current != original || original.uri != updated.uri || original.date != updated.date ||
            original.bytes != updated.bytes || original.album != updated.album) return false
        val replacement = updated.copy(previewKey = original.previewKey)
        entries[entries.indexOf(original)] = replacement
        if (subset !== entries) subset = subset.map { if (it == original) replacement else it }
        queue[0] = replacement
        return true
    }

    fun restart(): List<Photo> {
        val changed = history.toList()
        changed.forEach {
            decisions.remove(it.key)
            staged.remove(it)
        }
        rebuild()
        return changed
    }
}
