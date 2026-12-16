package app.gallerycopilot

data class Zoom(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    // Express the fitted review image relative to the full-screen image.
    companion object {
        fun reviewFrame(width: Int, height: Int, aspect: Float,
                        left: Float, top: Float, w: Float, h: Float): Zoom {
            if (width <= 0 || height <= 0 || w <= 0 || h <= 0 || aspect <= 0) return Zoom()
            val ratio = minOf(w / aspect, h) / minOf(width / aspect, height.toFloat())
            return Zoom(ratio, left + (w - width) / 2f, top + (h - height) / 2f)
        }
    }

    fun toward(target: Zoom, progress: Float): Zoom {
        if (progress <= 0f) return this
        if (progress >= 1f) return target
        return Zoom(scale + (target.scale - scale) * progress,
            x + (target.x - x) * progress, y + (target.y - y) * progress)
    }

    fun doubleTap(width: Int, height: Int, aspect: Float): Zoom {
        if (scale > 1f || width <= 0 || height <= 0 || aspect <= 0f) return Zoom()
        val ratio = aspect * height / width
        return Zoom(maxOf(ratio, 1f / ratio))
    }

    fun change(width: Int, height: Int, aspect: Float, factor: Float,
               focusX: Float, focusY: Float, dx: Float, dy: Float): Zoom {
        // A wide panorama may need more than 5x to cover the viewport.
        val next = (scale * factor).coerceIn(1f, maxOf(scale, 5f))
        if (next <= 1.001f) return Zoom()
        val w = minOf(width.toFloat(), height * aspect)
        val h = minOf(height.toFloat(), width / aspect)
        fun axis(offset: Float, focus: Float, pan: Float, size: Float, view: Int): Float {
            val limit = maxOf(0f, (size * next - view) / 2f)
            val center = focus - view / 2f
            return (center + (offset - center) * next / scale + pan).coerceIn(-limit, limit)
        }
        return Zoom(next, axis(x, focusX, dx, w, width), axis(y, focusY, dy, h, height))
    }
}
