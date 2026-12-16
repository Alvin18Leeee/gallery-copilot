package app.gallerycopilot

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

const val LOCATION_LOOKAHEAD = 4
private const val MAX_CACHED = 24

// All scheduling and cache writes run on the caller's UI scope. The reader handles IO.
class LocationWindow(
    private val scope: CoroutineScope,
    private val read: suspend (Photo, (String) -> Unit) -> String
) {
    private val cache = LinkedHashMap<String, String>(MAX_CACHED, .75f, true)
    private val jobs = mutableMapOf<String, Job>()
    private var window = emptyList<Photo>()
    private val current = MutableStateFlow<Pair<String, String>?>(null)
    val label = current.asStateFlow()

    fun update(photos: List<Photo>) {
        window = photos.take(1 + LOCATION_LOOKAHEAD)
        val keys = window.map { it.previewKey }
        for (key in jobs.keys.toList()) {
            if (key !in keys) jobs.remove(key)?.cancel()
        }
        val first = keys.firstOrNull()
        // Undo can move an active foreground lookup into the background.
        keys.drop(1).filter { it in jobs }.drop(2).forEach { jobs.remove(it)?.cancel() }
        if (first != current.value?.first) {
            current.value = first?.let { key -> cache[key]?.let { key to it } }
        }
        schedule()
    }

    fun cached(photo: Photo) = cache[photo.previewKey]

    fun close() {
        update(emptyList())
        cache.clear()
        current.value = null
    }

    private fun schedule() {
        val first = window.firstOrNull()?.previewKey ?: return
        for (photo in window) {
            val key = photo.previewKey
            if (key in cache || key in jobs) continue
            if (key != first && jobs.keys.count { it != first } >= 2) break
            val job = scope.launch(start = CoroutineStart.LAZY) {
                var fallback = "无法读取拍摄地点"
                val result = try {
                    read(photo) { coordinates ->
                        fallback = coordinates
                        if (isActive && window.firstOrNull()?.previewKey == key)
                            current.value = key to coordinates
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    fallback
                }
                ensureActive()
                jobs.remove(key)
                cache[key] = result
                if (cache.size > MAX_CACHED) cache.remove(cache.keys.first())
                if (window.firstOrNull()?.previewKey == key) current.value = key to result
                schedule()
            }
            jobs[key] = job
            job.start()
        }
    }
}
