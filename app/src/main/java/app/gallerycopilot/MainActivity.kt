package app.gallerycopilot

import android.Manifest.permission.*
import android.app.Application
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.activity.viewModels
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*

private val access get() = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VISUAL_USER_SELECTED)
    Build.VERSION.SDK_INT >= 33 -> arrayOf(READ_MEDIA_IMAGES)
    else -> arrayOf(READ_EXTERNAL_STORAGE)
}

class MainActivity : ComponentActivity() {
    private val library by viewModels<Library>()
    private val request = registerForActivityResult(RequestMultiplePermissions()) { refresh() }
    private val location = registerForActivityResult(RequestPermission()) {
        if (!it) message("未获得照片位置权限，可在应用设置中开启")
        refresh()
    }
    private var returningFromFavorite = false
    private val favorite = registerForActivityResult(StartIntentSenderForResult()) {
        val photo = library.requested
        if (photo != null && library.deck != null) {
            returningFromFavorite = !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
            if (it.resultCode == RESULT_OK) library.syncFavorite(photo)
            else library.requested = null
        } else {
            library.requested = null
            refresh()
        }
    }

    private fun favoritePhoto(photo: Photo) {
        if (library.requested != null || library.deck?.current != photo) return
        try {
            val pending = MediaStore.createFavoriteRequest(contentResolver, listOf(Uri.parse(photo.uri)), !photo.favorite)
            library.requested = photo
            favorite.launch(IntentSenderRequest.Builder(pending.intentSender).build())
        } catch (_: Exception) {
            library.requested = null
            message("无法请求系统收藏")
        }
    }
    private val trash = registerForActivityResult(StartIntentSenderForResult()) {
        if (it.resultCode == RESULT_OK) {
            library.confirmed()
            message("已移入系统回收站")
        } else message("已取消，仍保留在待清理列表")
        refresh()
    }

    private fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    private fun refresh() {
        library.canReadLocation = checkSelfPermission(ACCESS_MEDIA_LOCATION) == PERMISSION_GRANTED
        val granted = access.indexOfFirst { checkSelfPermission(it) == PERMISSION_GRANTED }
        library.load(granted)
    }

    private fun submit() {
        val items = library.deck?.staged?.take(200).orEmpty()
        if (items.isEmpty()) return
        try {
            val pending = MediaStore.createTrashRequest(contentResolver,
                items.map { Uri.parse(it.uri) }, true)
            library.submitted = items
            trash.launch(IntentSenderRequest.Builder(pending.intentSender).build())
        } catch (_: Exception) {
            message("无法请求回收，请检查相册访问权限")
            refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        if (returningFromFavorite) {
            returningFromFavorite = false
            if (access.indexOfFirst { checkSelfPermission(it) == PERMISSION_GRANTED } == library.permission &&
                library.canReadLocation == (checkSelfPermission(ACCESS_MEDIA_LOCATION) == PERMISSION_GRANTED)) return
        }
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Gallery uses a dark background even when the system theme is light.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            Gallery(library, { request.launch(access) }, {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")))
            }, ::submit, ::refresh, { location.launch(ACCESS_MEDIA_LOCATION) }, ::favoritePhoto)
        }
    }
}

class Library(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("review", 0)
    private val albumPrefs = app.getSharedPreferences("album_filter", 0)
    var deck by mutableStateOf<Deck?>(null)
    var revision by mutableIntStateOf(0)
    var permission by mutableIntStateOf(-1)
    var error by mutableStateOf(false)
    var busy by mutableStateOf(true)
    var submitted = emptyList<Photo>()
    var canReadLocation by mutableStateOf(false)
    var requested by mutableStateOf<Photo?>(null)
    private var job: Job? = null

    fun selectAlbum(name: String?) {
        val currentDeck = deck ?: return
        albumPrefs.edit().putString("selectedAlbum", name).apply()
        currentDeck.album = name
        revision++
    }

    fun syncFavorite(photo: Photo) {
        val originalDeck = deck ?: return
        viewModelScope.launch {
            try {
                val updated = withContext(Dispatchers.IO) {
                    readPhotos(Uri.parse(photo.uri)).singleOrNull()
                }
                if (deck !== originalDeck) return@launch
                if (updated == null || !originalDeck.updateFavorite(photo, updated)) {
                    load(permission)
                } else save(listOf(photo, updated))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (deck === originalDeck) load(permission)
            } finally {
                requested = null
            }
        }
    }

    fun load(granted: Int) {
        job?.cancel()
        permission = granted
        error = false
        busy = granted >= 0
        if (!busy) {
            deck = null
            return
        }
        job = viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) { savedDeck(readPhotos()) }
                val selectedAlbum = albumPrefs.getString("selectedAlbum", null)
                deck = loaded.apply {
                    if (selectedAlbum in albums) album = selectedAlbum
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                deck = null
                error = true
            }
            busy = false
        }
    }

    internal fun savedDeck(photos: List<Photo>): Deck {
        val decisions = mutableMapOf<String, Long>()
        val ranks = mutableMapOf<String, Long>()
        prefs.all.forEach { (key, value) ->
            if (value is Long) {
                if (key.startsWith("queue:")) ranks[key.removePrefix("queue:")] = value
                else decisions[key] = value
            }
        }
        return Deck(photos, decisions, ranks)
    }

    fun save(changed: List<Photo>) {
        val editor = prefs.edit()
        changed.forEach { p ->
            val rank = deck?.rank(p)
            if (rank == null) editor.remove("queue:${p.key}") else editor.putLong("queue:${p.key}", rank)
            val value = deck?.value(p)
            if (value == null) editor.remove(p.key) else editor.putLong(p.key, value)
        }
        editor.apply()
        revision++
    }

    fun confirmed() {
        val editor = prefs.edit()
        submitted.forEach { editor.remove(it.key).remove("queue:${it.key}") }
        editor.apply()
        submitted = emptyList()
    }

    private fun readPhotos(collection: Uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI): List<Photo> = run {
        val fields = arrayOf("_id", "bucket_display_name", "date_added", "_size",
            "generation_modified", "datetaken", "volume_name", "is_favorite")
        val resolver = getApplication<Application>().contentResolver
        resolver.query(collection, fields, "is_pending=0 AND is_trashed=0", null,
            "date_added DESC, _id DESC")?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val base = MediaStore.Images.Media.getContentUri(c.getString(6))
                    add(Photo(ContentUris.withAppendedId(base, c.getLong(0)).toString(),
                        "${c.getLong(2)}-${c.getLong(3)}-${c.getLong(4)}",
                        c.getString(1) ?: "其他", c.getLong(5).takeIf { it > 0 }
                            ?: (c.getLong(2) * 1000), c.getLong(3), c.getInt(7) == 1, c.getLong(5) > 0))
                }
            }
        } ?: error("MediaStore unavailable")
    }
}
