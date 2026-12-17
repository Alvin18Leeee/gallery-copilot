package app.gallerycopilot

import kotlin.math.abs
import kotlin.math.roundToInt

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

internal fun reviewBlur(arrival: Float, scrubFraction: Float) =
    maxOf(previewBlur(arrival), 7f * scrubFraction)

// Ignore net horizontal jitter each time the user starts from the anchor.
internal class ScrubStart(private val threshold: Float) {
    private var displacement = 0f
    private var started = false

    fun accept(dx: Float): Float {
        if (started) return dx
        displacement += dx
        if (abs(displacement) <= threshold) return 0f
        started = true
        return displacement - displacement.coerceIn(-threshold, threshold)
    }
}

internal class ScrubCursor(private val start: Int, private val total: Int, private val threshold: Float,
                           initial: Int = start) {
    private var gate = ScrubStart(threshold)
    private var position = initial.toFloat()

    fun move(dx: Float, rate: Float): Int {
        val previous = position.roundToInt()
        val raw = position + gate.accept(dx) * rate
        position = raw.coerceIn(0f, total.toFloat())
        val next = position.roundToInt()
        if (next == start && (previous != start || raw != position)) {
            // Discard fractional drift as well as the previous start threshold.
            position = start.toFloat()
            gate = ScrubStart(threshold)
        }
        return next
    }
}

// A fast drag can pass the starting photo between two pointer events.
internal fun reachedScrubAnchor(start: Int, previous: Int, current: Int) =
    (previous < start && current >= start) || (previous > start && current <= start)

// Photos per horizontal pixel. Vertical movement only changes subsequent deltas.
internal fun scrubRate(total: Int, width: Float, precision: Int, step: Float): Float {
    val full = total / width
    return when (precision) {
        -1 -> full / 2
        1 -> full / 24
        2 -> minOf(full / 48, 1f / step)
        else -> full / 6
    }
}

class Deck(photos: List<Photo>, saved: Map<String, Long>, queued: Map<String, Long> = emptyMap()) {
    // A queued photo can still carry a staged flag. Older saves only have decisions.
    private val ranks = queued.toMutableMap()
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
        subset.forEach { if (it.key in decisions && it.key !in ranks) history.add(it) else queue.add(it) }
        if (ranks.isNotEmpty()) queue.sortBy { ranks[it.key] ?: Long.MAX_VALUE }
        history.sortBy { abs(decisions.getValue(it.key)) }
    }

    fun move(action: Move): Photo? {
        if (action == Move.Favorite) return null // Favorites never count as review decisions.
        if (action == Move.Undo) {
            val p = history.removeLastOrNull() ?: return null
            ranks.remove(p.key)
            decisions.remove(p.key)
            staged.remove(p)
            queue.addFirst(p)
            return p
        }
        val p = queue.removeFirstOrNull() ?: return null
        ranks.remove(p.key)
        history.add(p)
        sequence++
        decisions[p.key] = if (action == Move.Stage) {
            staged.add(p)
            -sequence
        } else {
            staged.remove(p)
            sequence
        }
        return p
    }

    fun rank(p: Photo) = ranks[p.key]

    fun photoAt(index: Int) = if (index < reviewed) history.getOrNull(index)
        else queue.getOrNull(index - reviewed)

    fun stagedSince(target: Int) = history.subList(target, reviewed).count { it in staged }

    // Only called after the last confirmation. A temporary seek changes the live
    // cursor, preserving saved review membership independently of staging.
    fun seek(target: Int, persist: Boolean, keepStaged: Boolean): List<Photo> {
        require(target in 0..subset.size)
        if (target == reviewed) return emptyList()
        val forward = target > reviewed
        val moved = if (forward) queue.take(target - reviewed) else history.drop(target)
        if (forward) {
            repeat(moved.size) { history.add(queue.removeFirst()) }
        } else {
            history.subList(target, reviewed).clear()
            moved.asReversed().forEach { queue.addFirst(it) }
        }
        for (p in moved) {
            if (!keepStaged) staged.remove(p) else if (forward) staged.add(p)
            if (!persist) {
                val previous = decisions[p.key]
                if (p in staged) {
                    if (previous == null) ranks.putIfAbsent(p.key, Long.MAX_VALUE)
                    decisions[p.key] = -abs(previous ?: ++sequence)
                } else if (previous != null) {
                    if (p.key in ranks) decisions.remove(p.key) else decisions[p.key] = abs(previous)
                }
            }
        }
        if (!persist) return moved

        // Reconcile earlier temporary jumps as well. Preserve actual undo and
        // replay order even when edits from different albums were interleaved.
        val changed = mutableListOf<Photo>()
        var last = 0L
        history.forEachIndexed { index, p ->
            val order = abs(decisions[p.key] ?: 0)
            if (ranks.remove(p.key) != null || order <= last || (forward && index >= target - moved.size)) {
                sequence++
                decisions[p.key] = if (p in staged) -sequence else sequence
                changed.add(p)
                last = sequence
            } else last = order
        }
        // Leave the untouched tail in MediaStore order for newly added photos.
        val replayEnd = queue.indexOfLast { it.key in decisions || it.key in ranks }
        val end = if (forward) replayEnd else maxOf(replayEnd, moved.lastIndex)
        for (index in 0..end) {
            val p = queue[index]
            ranks[p.key] = index.toLong()
            if (p !in staged) decisions.remove(p.key)
            changed.add(p)
        }
        return changed
    }

    fun value(p: Photo) = decisions[p.key]

    fun restore(p: Photo) {
        if (!staged.remove(p)) return
        decisions.remove(p.key)
        ranks.remove(p.key)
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
        decisions.remove(original.key)?.let { decisions[replacement.key] = it }
        ranks.remove(original.key)?.let { ranks[replacement.key] = it }
        if (staged.remove(original)) staged.add(replacement)
        queue[0] = replacement
        return true
    }

    fun restart(): List<Photo> {
        val changed = history + queue.filter { it.key in decisions || it.key in ranks }
        changed.forEach {
            ranks.remove(it.key)
            decisions.remove(it.key)
            staged.remove(it)
        }
        rebuild()
        return changed
    }
}
