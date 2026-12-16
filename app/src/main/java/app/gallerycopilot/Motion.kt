package app.gallerycopilot

import android.content.ContentResolver
import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileInputStream

suspend fun findClip(resolver: ContentResolver, photo: Photo): Clip? = withContext(Dispatchers.IO) {
    try {
        resolver.openFileDescriptor(Uri.parse(photo.uri), "r")?.use { fd ->
            val input = FileInputStream(fd.fileDescriptor)
            val size = input.channel.size()
            fun readAt(pos: Long, count: Int): ByteArray {
                input.channel.position(pos)
                val bytes = ByteArray(count)
                var n = 0
                while (n < count) {
                    val got = input.read(bytes, n, count - n)
                    if (got <= 0) break
                    n += got
                }
                return if (n == count) bytes else bytes.copyOf(n)
            }
            val metadata = String(readAt(0, minOf(size, 524288L).toInt()), Charsets.ISO_8859_1)
            motionClip(metadata, size) { readAt(it, 12) }
        }
    } catch (_: Exception) { null }
}

@Composable
fun Motion(photo: Photo, clip: Clip, fit: Boolean, stop: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) stop()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    AndroidView(
        factory = { MotionView(it, photo, clip, fit, stop) },
        modifier = Modifier.fillMaxSize(),
        onRelease = { it.close() }
    )
}

private class MotionView(context: Context, val photo: Photo, val clip: Clip,
                         val fit: Boolean, val stop: () -> Unit) :
    TextureView(context), TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var videoWidth = 0
    private var videoHeight = 0

    init {
        alpha = 0f
        isOpaque = false
        surfaceTextureListener = this
    }

    fun close() {
        val old = player
        player = null
        old?.release()
        surface?.release()
        surface = null
        alpha = 0f
    }

    private fun failed() {
        close()
        android.widget.Toast.makeText(context, "无法播放这张实况照片", android.widget.Toast.LENGTH_SHORT).show()
        stop()
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, w: Int, h: Int) {
        try {
            surface = Surface(texture)
            val media = MediaPlayer()
            player = media
            media.setSurface(surface)
            media.setVolume(0f, 0f)
            media.setOnErrorListener { mp, _, _ ->
                if (mp === player) failed()
                true
            }
            media.setOnVideoSizeChangedListener { _, vw, vh ->
                videoWidth = vw
                videoHeight = vh
                transformVideo()
            }
            media.setOnPreparedListener { mp ->
                if (mp === player) {
                    mp.isLooping = true
                    mp.start()
                }
            }
            checkNotNull(context.contentResolver.openFileDescriptor(Uri.parse(photo.uri), "r")).use {
                media.setDataSource(it.fileDescriptor, clip.offset, clip.length)
            }
            media.prepareAsync()
        } catch (_: Exception) { failed() }
    }

    private fun transformVideo() {
        if (videoWidth <= 0 || videoHeight <= 0 || width <= 0 || height <= 0) return
        val x = width.toFloat() / videoWidth
        val y = height.toFloat() / videoHeight
        val scale = if (fit) minOf(x, y) else maxOf(x, y)
        setTransform(Matrix().apply { setScale(scale / x, scale / y, width / 2f, height / 2f) })
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        if (player != null && alpha == 0f) alpha = 1f
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, w: Int, h: Int) = transformVideo()
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        close()
        return true
    }
}
