package app.gallerycopilot

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.util.Locale
import kotlin.coroutines.resume

private suspend fun readLocation(context: Context, photo: Photo, publish: (String) -> Unit): String {
    val coords = withContext(Dispatchers.IO) {
        val uri = MediaStore.setRequireOriginal(Uri.parse(photo.uri))
        context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
            val exif = ExifInterface(fd.fileDescriptor)
            FloatArray(2).takeIf { exif.getLatLong(it) }
        }
    } ?: return "无拍摄地点信息"

    val lat = coords[0].toDouble()
    val lon = coords[1].toDouble()
    val coordinates = String.format(Locale.ROOT, "%.5f°, %.5f°", lat, lon)
    publish(coordinates)
    val address = withTimeoutOrNull(4000) {
        withContext(Dispatchers.IO) { lookup(context, lat, lon) }
    } ?: return coordinates
    return listOfNotNull(address.adminArea, address.locality, address.subLocality, address.thoroughfare)
        .filter { it.isNotBlank() }.distinct().joinToString(" · ").ifBlank { coordinates }
}

@Composable
fun PhotoLocation(photos: List<Photo>, allowed: Boolean, visible: Boolean,
                  grant: () -> Unit, settings: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val locations = remember(scope, allowed) {
        LocationWindow(scope) { photo, publish -> readLocation(context, photo, publish) }
    }
    DisposableEffect(locations) { onDispose { locations.close() } }
    LaunchedEffect(locations, photos) {
        if (allowed) locations.update(photos)
    }
    // Keep both the active and upcoming lookups alive while the controls are hidden.
    if (!visible) return
    val photo = photos.first()
    var explain by remember(photo.previewKey) { mutableStateOf(false) }
    val result by locations.label.collectAsState()
    val label = locations.cached(photo) ?: result?.takeIf { it.first == photo.previewKey }?.second
        ?: "正在读取拍摄地点…"
    Text(if (allowed) label else "点击允许读取拍摄地点",
        modifier = Modifier.then(if (allowed) Modifier else Modifier.clickable { explain = true })
            .padding(horizontal = 16.dp, vertical = 4.dp),
        color = if (allowed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (explain) AlertDialog(onDismissRequest = { explain = false },
        title = { Text("显示拍摄地点") },
        text = { Text("读取当前照片和后续最多 4 张照片中的经纬度，交由系统地名服务查询地点。该服务可能联网。不会获取手机的实时位置。") },
        confirmButton = { TextButton({ explain = false; grant() }) { Text("允许读取") } },
        dismissButton = { TextButton({ explain = false; settings() }) { Text("权限设置") } })
}

@Suppress("DEPRECATION")
private suspend fun lookup(context: Context, lat: Double, lon: Double): Address? {
    if (!Geocoder.isPresent()) return null
    val geocoder = Geocoder(context, Locale.SIMPLIFIED_CHINESE)
    if (Build.VERSION.SDK_INT < 33) return geocoder.getFromLocation(lat, lon, 1)?.firstOrNull()
    return suspendCancellableCoroutine { continuation ->
        geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
            override fun onGeocode(addresses: MutableList<Address>) {
                if (continuation.isActive) continuation.resume(addresses.firstOrNull())
            }
            override fun onError(errorMessage: String?) {
                if (continuation.isActive) continuation.resume(null)
            }
        })
    }
}
