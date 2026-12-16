package app.gallerycopilot

import kotlin.math.*

fun decodeSize(w: Int, h: Int, width: Int, height: Int): Pair<Int, Int> {
    val cover = max(width.toDouble() / w, height.toDouble() / h)
    val scale = minOf(1.0, cover, sqrt(6_000_000.0 / w / h), 8192.0 / max(w,h))
    return max(1, (w * scale).roundToInt()) to max(1, (h * scale).roundToInt())
}

data class Clip(val offset: Long, val length: Long)

private val item = Regex("""<(?:(?:\w+):)?Item\s[^>]{1,2048}>""")
private val semantic = Regex("""\bSemantic\s*=\s*["']MotionPhoto["']""")
private val lengthAttr = Regex("""\bLength\s*=\s*["'](\d+)["']""")
private val legacy = Regex("""\bMicroVideoOffset\s*=\s*["'](\d+)["']""")

fun motionClip(header: String, size: Long, read: (Long) -> ByteArray): Clip? {
    if (size < 32 || !header.contains("xmpmeta")) return null
    val tag = item.findAll(header).firstOrNull { semantic.containsMatchIn(it.value) }
    val match = tag?.let { lengthAttr.find(it.value) } ?: legacy.find(header)
    val length = match?.groupValues?.get(1)?.toLongOrNull() ?: return null
    if (length !in 24 until size) return null
    val offset = size - length
    val bytes = read(offset)
    if (bytes.size < 12 || String(bytes, 4, 4, Charsets.US_ASCII) != "ftyp") return null
    val box = java.nio.ByteBuffer.wrap(bytes).int
    if (box < 12 || box > length) return null
    return Clip(offset, length)
}
