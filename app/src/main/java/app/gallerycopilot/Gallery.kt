package app.gallerycopilot

import android.net.Uri
import android.text.format.Formatter
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculatePan
import android.graphics.ImageDecoder
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter

private val ink = Color(0xFF10141C)
private val panel = Color(0xFF1D2531)
private val mint = Color(0xFFA1F3D1)
private val coral = Color(0xFFFFAD9E)
private val muted = Color(0xFFAAB6C8)
private val gold = Color(0xFFFFD680)

@Composable
private fun actionColors(move: Move, favorite: Boolean): ButtonColors {
    val accent = when (move) {
        Move.Keep -> mint
        Move.Stage -> coral
        Move.Favorite -> gold
        Move.Undo -> Color.White
    }
    return if (move == Move.Favorite && favorite) ButtonDefaults.buttonColors(gold, ink)
        else ButtonDefaults.buttonColors(panel, accent)
}
private val round = RoundedCornerShape(22.dp)

private class ViewerState {
    var value by mutableStateOf<Zoom?>(null)
    val immersive by derivedStateOf { value != null }
    var closing by mutableStateOf(false)
    var reviewBounds = Rect.Zero
    val progress = Animatable(0f)
    private var zoomTarget: Zoom? = null
    private var zoomJob: Job? = null

    fun doubleTap(scope: CoroutineScope, screen: IntSize, aspect: Float, offsetFromCenter: Offset) {
        val start = value
        // A tap in the review card is measured against its smaller fitted photo.
        val focus = if (start == null) offsetFromCenter / Zoom.reviewFrame(
            screen.width, screen.height, aspect, 0f, 0f, reviewBounds.width, reviewBounds.height
        ).scale else offsetFromCenter
        val target = (zoomTarget ?: start ?: Zoom()).doubleTap(screen.width, screen.height, aspect,
            screen.width / 2f + focus.x, screen.height / 2f + focus.y)
        stopZoom()
        if (start == null) {
            value = target
            return
        }
        zoomTarget = target
        zoomJob = scope.launch {
            animate(0f, 1f, animationSpec = tween(240)) { fraction, _ ->
                value = start.toward(target, fraction)
            }
            zoomTarget = null
        }
    }

    fun stopZoom() {
        zoomJob?.cancel()
        zoomJob = null
        zoomTarget = null
    }

    fun exit() {
        stopZoom()
        if (value != null) closing = true
    }
}

@Composable
private fun ImmersiveBars() {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    DisposableEffect(window, view) {
        val controller = WindowCompat.getInsetsController(window, view)
        val original = controller.systemBarsBehavior
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = original
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Gallery(lib: Library, grant: () -> Unit, settings: () -> Unit,
            submit: () -> Unit, retry: () -> Unit, location: () -> Unit, favorite: (Photo) -> Unit) {
    var review by rememberSaveable { mutableStateOf(false) }
    BackHandler(review) { review = false }
    lib.revision
    val deck = lib.deck
    val screen = LocalWindowInfo.current.containerSize
    // null is review mode. A full-screen photo may itself fit at exactly 1x.
    val viewing = remember(deck, deck?.current?.previewKey, deck?.album, screen, lib.busy, review) {
        ViewerState()
    }
    val immersive = viewing.immersive
    BackHandler(immersive) { viewing.exit() }
    if (immersive && !viewing.closing) ImmersiveBars()
    // Keep the full-screen layout through the last frame of the reverse animation.
    LaunchedEffect(viewing, immersive, viewing.closing) {
        if (!immersive) return@LaunchedEffect
        if (viewing.closing) {
            viewing.progress.animateTo(0f, tween(245))
            viewing.value = null
            viewing.closing = false
        } else {
            viewing.progress.animateTo(1f, tween(285))
        }
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = mint, background = ink,
        surface = panel, onPrimary = ink, onBackground = Color.White)) {
        Surface(Modifier.fillMaxSize(), color = ink, contentColor = Color.White) {
            Column(Modifier.windowInsetsPadding(if (immersive) WindowInsets(0)
                else WindowInsets.safeDrawing.union(WindowInsets.systemBarsIgnoringVisibility))
                .widthIn(max = if (immersive) Dp.Infinity else 650.dp)
                .padding(horizontal = if (review || lib.deck?.current == null) 18.dp else 0.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    lib.busy -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                    lib.error -> {
                        Spacer(Modifier.weight(1f))
                        Text("暂时无法读取相册")
                        Button(retry) { Text("重新加载") }
                        Spacer(Modifier.weight(1f))
                    }
                    deck == null || deck.photos.isEmpty() -> {
                        Spacer(Modifier.weight(1f))
                        Image(painterResource(R.drawable.copilot), null,
                            Modifier.size(92.dp))
                        Text("Gallery Copilot", fontSize = 30.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(vertical = 18.dp))
                        Text(if (deck == null) "左滑保留，右滑撤销，上滑待清理，下滑收藏" else "还没有可整理的照片", fontSize = 14.sp)
                        Text("照片仅在本机处理，清理前可逐张复核", color = muted,
                            fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp))
                        Spacer(Modifier.weight(1f))
                        Button(if (lib.permission == 0) retry else grant,
                            Modifier.fillMaxWidth().height(56.dp)) {
                            Text(if (lib.permission == 0) "刷新相册" else "选择可访问的照片")
                        }
                        TextButton(settings) { Text("打开权限设置") }
                    }
                    review -> Review(deck.staged.toList(), deck, lib, { review = false }, submit)
                    else -> {
                        val stagedCount = deck.staged.size
                        val count = deck.reviewed
                        val total = deck.subset.size
                        val album = deck.album
                        val scrub = remember(deck, album, lib.revision, immersive) { ScrubState() }
                        BackHandler(scrub.target != null && !scrub.confirming) { scrub.cancel() }
                        if (!immersive) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                                Image(painterResource(R.drawable.copilot), null, Modifier.size(34.dp))
                                Text("  Gallery Copilot", fontWeight = FontWeight.Bold, fontSize = 18.sp,
                                    modifier = Modifier.weight(1f))
                                TextButton({ review = true }, enabled = !scrub.active) { Text("待清理  $stagedCount", color = coral) }
                            }
                            if (lib.permission == 1) TextButton(grant) { Text("仅显示已授权照片 · 更改范围") }
                            var menu by remember { mutableStateOf(false) }
                            Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    TextButton({ menu = true }, enabled = !scrub.active) { Text((album ?: "全部照片") + "  ▾", maxLines = 1) }
                                    DropdownMenu(menu, { menu = false }) {
                                        (listOf(null) + deck.albums).forEach { name ->
                                            DropdownMenuItem({ Text(name ?: "全部照片") }, {
                                                deck.album = name
                                                lib.revision++
                                                menu = false
                                            })
                                        }
                                    }
                                }
                                var options by remember { mutableStateOf(false) }
                                TextButton({ options = true }, enabled = !scrub.active) {
                                    Text("已整理  $count / $total  ▾", color = muted, fontSize = 13.sp)
                                }
                                if (options) AlertDialog(onDismissRequest = { options = false },
                                    title = { Text(deck.album ?: "全部照片") },
                                    text = { Text("继续清理会跳过已处理的照片。重新清理会清除当前范围内的保留和待清理标记，从第一张开始。系统收藏不受影响。") },
                                    confirmButton = {
                                        TextButton({ deck.resumeReview(); lib.revision++; options = false }) { Text("继续清理") }
                                    },
                                    dismissButton = {
                                        TextButton({ lib.save(deck.restart()); options = false }) { Text("重新清理", color = coral) }
                                    })
                            }
                            key(deck, album, lib.revision) { QueueProgress(deck, lib, scrub) }
                        }
                        val photo = deck.current
                        var button by remember(deck, album, photo?.previewKey) { mutableStateOf<Move?>(null) }
                        var returning by remember(deck, album) { mutableStateOf<String?>(null) }
                        val incoming = returning != null && returning == photo?.key
                        val act: (Move, Boolean) -> Unit = { move, fromSwipe ->
                            if (!scrub.active && viewing.value == null && deck.current == photo && lib.requested == null &&
                                (returning == null || returning != photo?.key)) {
                                if (move == Move.Favorite && photo != null) favorite(photo)
                                else {
                                    deck.move(move)?.let { changed ->
                                        returning = if (move == Move.Undo && !fromSwipe) changed.key else null
                                        lib.save(listOf(changed))
                                    }
                                }
                            }
                        }
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()
                            .onGloballyPositioned {
                                if (viewing.value == null) viewing.reviewBounds = it.boundsInRoot()
                            }
                            .drawBehind {
                                if (immersive) drawRect(Color.Black, alpha = viewing.progress.value)
                            }, Alignment.Center) {
                            if (photo == null) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("这一组整理完了", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                                    if (deck.staged.isNotEmpty()) Button({ review = true },
                                        Modifier.padding(top = 14.dp)) { Text("复核待清理照片") }
                                }
                            } else key(photo.previewKey, album) {
                                Swipe(photo, deck.next, deck.undoTarget,
                                    constraints.maxWidth, constraints.maxHeight, incoming, { returning = null },
                                    button, { button = null }, screen, viewing, scrub.active, act)
                            }
                            if (scrub.active) {
                                // Keep touches on the pending preview away from the photo gestures.
                                Box(Modifier.matchParentSize().pointerInput(Unit) {
                                    awaitEachGesture { awaitFirstDown().consume() }
                                })
                                if (scrub.dragging) CancelScrubZone(scrub)
                                else if (!scrub.confirming) PendingScrubActions(scrub, count)
                            }
                        }
                        if (!immersive) {
                            val ctx = LocalContext.current
                            Text(if (photo == null) "可以切换相册继续整理" else
                                (if (photo.hasCaptureTime) "" else "入库 ") +
                                DateTimeFormatter.ofPattern("yyyy 年 M 月 d 日 HH:mm").format(
                                    Instant.ofEpochMilli(photo.date).atZone(ZoneId.systemDefault())) +
                                    "   ·   " + Formatter.formatShortFileSize(ctx, photo.bytes),
                                color = muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                        }
                        if (photo != null) key(deck, album, lib.canReadLocation) {
                            PhotoLocation(deck.locationWindow(), lib.canReadLocation, !immersive, location, settings)
                        }
                        if (!immersive) {
                            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp), Arrangement.spacedBy(6.dp)) {
                                listOf(Move.Keep to "← 保留", Move.Stage to "↑ 待清理",
                                    Move.Favorite to (if (photo?.favorite == true) "♥ 已收藏" else "↓ 收藏"), Move.Undo to "→ 撤销")
                                    .forEach { (m, label) ->
                                        Button({
                                            // A completed album has no foreground photo to drag away.
                                            if (photo == null) act(m, false)
                                            else if (!incoming && button == null && lib.requested == null) button = m
                                        }, Modifier.weight(1f).height(52.dp),
                                            enabled = !scrub.active && (if (m == Move.Undo) deck.reviewed > 0 else photo != null),
                                            contentPadding = PaddingValues(0.dp),
                                            colors = actionColors(m, photo?.favorite == true)) { Text(label, fontSize = 13.sp) }
                                    }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Swipe(photo: Photo, next: Photo?, previous: Photo?, width: Int, height: Int,
                  incoming: Boolean, landed: () -> Unit, button: Move?, consumed: () -> Unit,
                  screen: IntSize, viewing: ViewerState, scrubbing: Boolean,
                  act: (Move, Boolean) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val clip by produceState<Clip?>(null, photo.previewKey) { value = findClip(resolver, photo) }
    var playing by remember { mutableStateOf(false) }
    val immersive = viewing.immersive
    var aspect by remember { mutableFloatStateOf(width.toFloat() / height.coerceAtLeast(1)) }
    var delta by remember { mutableStateOf(Offset.Zero) }
    val limit = with(LocalDensity.current) { 76.dp.toPx() }
    val minSpeed = with(LocalDensity.current) { 60.dp.toPx() }
    var flight by remember { mutableStateOf<Flight?>(null) }
    val progress = remember { Animatable(0f) }
    val scrubFraction = animateFloatAsState(if (scrubbing) 1f else 0f, tween(240), label = "Scrub blur")
    val softening by remember { derivedStateOf { scrubFraction.value > 0f } }
    val arrival = remember { Animatable(if (incoming) 0f else 1f) }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(incoming, ready) {
        if (incoming && ready) {
            arrival.animateTo(1f, tween(220, easing = LinearOutSlowInEasing))
            landed()
        }
    }
    val scope = rememberCoroutineScope()
    var finishing by remember { mutableStateOf(false) }
    var touching by remember { mutableStateOf(false) }
    var pressing by remember { mutableStateOf<Move?>(null) }
    var moving by remember { mutableStateOf(false) }
    val undoAllowed by rememberUpdatedState(previous != null)
    fun direction() = gesture(delta.x, delta.y, limit)?.takeUnless { it == Move.Undo && !undoAllowed }
    val action = direction()
    val latest by rememberUpdatedState(act)
    fun finish(move: Move?, velocity: Velocity, drag: ButtonDrag? = null) {
        if (finishing) return
        finishing = true
        scope.launch {
            if (drag != null) {
                pressing = move
                animate(0f, 1f, animationSpec = tween(BUTTON_DRAG_MS, easing = LinearEasing)) { t, _ ->
                    delta = Offset(drag.x * t, drag.y * t)
                }
                pressing = null
            }
            flight = if (move.fliesOut()) releaseFlight(width, height, aspect,
                delta.x, delta.y, velocity.x, velocity.y, minSpeed) else null
            progress.animateTo(1f, when {
                move.fliesOut() -> tween(FLIGHT_MS, easing = LinearEasing)
                else -> tween(145)
            })
            if (move != null) latest(move, true)
            delta = Offset.Zero
            flight = null
            progress.snapTo(0f)
            finishing = false
        }
    }
    LaunchedEffect(button) {
        val move = button ?: return@LaunchedEffect
        if (!immersive && !touching && !finishing && !incoming && (move != Move.Undo || undoAllowed)) {
            val drag = move.buttonDrag(limit)
            finish(move, Velocity(drag.vx, drag.vy), drag)
        }
        consumed()
    }
    // Start the release animation at the opacity reached under the finger.
    val underneath = if (immersive) null else if (incoming) next else dragPreview(delta.x, delta.y, next, previous)
    if (underneath != null) key(underneath.previewKey) {
        val reveal = {
            if (incoming) 1f - arrival.value
            else nextPhotoAlpha(delta.getDistance(), limit, action, progress.value)
        }
        Box(Modifier.fillMaxSize().clearAndSetSemantics {}.graphicsLayer {
            alpha = reveal()
        }, Alignment.Center) { Picture(underneath, screen.width, screen.height, blurRadius = { previewBlur(reveal()) }) }
    }
    val view = LocalView.current
    // Keep the pointer coroutine alive while the toolbar and system bars disappear.
    Box(Modifier.fillMaxSize().pointerInput(viewing, screen) {
        var lastTap: Long? = null
        var lastPosition = Offset.Zero
        var pendingTap: Job? = null
        val doubleTapSlop = android.view.ViewConfiguration.get(view.context).scaledDoubleTapSlop
        awaitEachGesture {
            val down = awaitFirstDown()
            if (finishing || arrival.value < 1f || viewing.closing) return@awaitEachGesture
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            val second = lastTap?.let {
                down.uptimeMillis - it in viewConfiguration.doubleTapMinTimeMillis..viewConfiguration.doubleTapTimeoutMillis &&
                    (down.position - lastPosition).getDistance() <= doubleTapSlop
            } == true
            lastTap = null
            pendingTap?.cancel()
            fun tap(time: Long) {
                if (second) {
                    viewing.doubleTap(scope, screen, aspect,
                        down.position - Offset(size.width / 2f, size.height / 2f))
                } else {
                    lastTap = time
                    lastPosition = down.position
                    val wasImmersive = viewing.value != null
                    pendingTap = scope.launch {
                        delay(viewConfiguration.doubleTapTimeoutMillis)
                        if (finishing || viewing.closing || touching) return@launch
                        if (wasImmersive) viewing.exit()
                        else if (viewing.value == null) viewing.value = Zoom()
                    }
                }
            }
            down.consume()
            var dragging = false
            var held = false
            var inspecting = viewing.value != null
            var multiple = false
            touching = true
            try {
                while (true) {
                    val event = if (dragging || held || multiple) awaitPointerEvent() else {
                        val left = viewConfiguration.longPressTimeoutMillis -
                            (currentEvent.changes.first().uptimeMillis - down.uptimeMillis)
                        withTimeoutOrNull(left.coerceAtLeast(1L)) { awaitPointerEvent() }
                    }
                    if (viewing.closing) break
                    if (event == null) {
                        held = true
                        playing = clip != null
                        continue
                    }
                    if (event.changes.size > 1) {
                        held = false
                        inspecting = true
                        multiple = true
                        playing = false
                        delta = Offset.Zero
                    }
                    if (inspecting && !held) {
                        if (event.changes.any { it.isConsumed }) break
                        if ((event.changes.first().position - down.position).getDistance() > viewConfiguration.touchSlop)
                            dragging = true
                        moving = multiple || dragging
                        val focus = event.calculateCentroid(useCurrent = false)
                        val pan = event.calculatePan()
                        if (moving && focus.isSpecified) {
                            viewing.stopZoom()
                            val updated = (viewing.value ?: Zoom()).change(
                                screen.width, screen.height, aspect, event.calculateZoom(),
                                focus.x + (screen.width - size.width) / 2f,
                                focus.y + (screen.height - size.height) / 2f, pan.x, pan.y)
                            if (updated.scale > 1f || viewing.value != null) viewing.value = updated
                        }
                        event.changes.forEach { it.consume() }
                        if (event.changes.none { it.pressed }) {
                            if (multiple && viewing.value?.scale == 1f) viewing.exit()
                            if (!multiple && !dragging) tap(event.changes.first().uptimeMillis)
                            break
                        }
                        continue
                    }
                    val point = event.changes.singleOrNull()
                    if (point == null || point.id != down.id || point.isConsumed) break
                    point.consume()
                    if (held) {
                        if (!point.pressed) break
                        continue
                    }
                    val movement = point.position - down.position
                    tracker.addPosition(point.uptimeMillis, point.position)
                    if (movement.getDistance() > viewConfiguration.touchSlop) dragging = true
                    if (dragging) {
                        moving = true
                        delta = movement
                    }
                    if (!point.pressed) {
                        if (dragging) finish(direction(), tracker.calculateVelocity()) else tap(point.uptimeMillis)
                        break
                    }
                }
            } finally {
                touching = false
                moving = false
                playing = false
                if (!finishing) delta = Offset.Zero
            }
        }
    }, Alignment.Center) {
        // Gesture input stays fixed. Only the fitted photo and its motion video move.
        Box(Modifier.aspectRatio(aspect).graphicsLayer {
            val zoom = if (immersive) {
                val bounds = viewing.reviewBounds
                val start = Zoom.reviewFrame(screen.width, screen.height, aspect,
                    bounds.left, bounds.top, bounds.width, bounds.height)
                start.toward(viewing.value ?: Zoom(), viewing.progress.value)
            } else Zoom()
            val f = progress.value
            alpha = currentPhotoAlpha(action, f)
            shadowElevation = photoElevation(delta.getDistance(), limit, f).dp.toPx()
            val path = flight
            if (incoming) alpha = arrival.value
            if (path != null) {
                val t = path.fraction(f)
                translationX = delta.x + path.dx * t
                translationY = delta.y + path.dy * t
            } else {
                val remaining = 1f - f
                translationX = dragX(delta.x, delta.y) * remaining + zoom.x
                translationY = delta.y * remaining + zoom.y
            }
            rotationZ = (translationX - zoom.x) / width * 6
            scaleX = zoom.scale
            scaleY = zoom.scale
        }, Alignment.Center) {
            val blurRadius: (() -> Float)? = if (incoming || softening) {
                { reviewBlur(arrival.value, scrubFraction.value) }
            } else null
            Picture(photo, screen.width, screen.height, blurRadius = blurRadius) {
                if (it > 0f) aspect = it
                ready = true
            }
            if (playing) clip?.let { Motion(photo, it, true) { playing = false } }
        }
        if (clip != null && !immersive && !incoming && !moving && !finishing) Text(if (playing) "◉  实况" else "◉  实况 · 长按播放",
            Modifier.align(Alignment.TopStart).padding(12.dp).background(ink.copy(alpha = .65f), round)
                .padding(horizontal = 12.dp, vertical = 6.dp), fontSize = 12.sp)
    }
    val hint = pressing ?: action
    if (!immersive && hint != null && (!finishing || pressing != null)) {
        val colors = actionColors(hint, photo.favorite)
        val label = when (hint) {
            Move.Stage -> "加入待清理"
            Move.Favorite -> if (photo.favorite) "取消收藏" else "收藏"
            Move.Keep -> "保留"
            Move.Undo -> "撤销上一步"
        }
        Text(if (pressing != null) label else "松手$label", color = colors.contentColor, fontWeight = FontWeight.Bold,
            modifier = Modifier.background(colors.containerColor, round).padding(16.dp))
    }
}

private val previews = object : android.util.LruCache<String, android.graphics.Bitmap>(56 * 1024 * 1024) {
    override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.allocationByteCount
}

@Composable
private fun Picture(photo: Photo, width: Int, height: Int = 0, blurRadius: (() -> Float)? = null,
                    onAspect: ((Float) -> Unit)? = null) {
    val resolver = LocalContext.current.contentResolver
    var failed by remember(photo.previewKey) { mutableStateOf(false) }
    val cacheKey = "${photo.previewKey}/$width/$height"
    val cached = remember(cacheKey) { previews.get(cacheKey)?.asImageBitmap() }
    val bitmap by produceState<ImageBitmap?>(cached, cacheKey) {
        if (cached != null) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(photo.uri)
                val bitmap = if (height == 0) resolver.loadThumbnail(uri, Size(width, width), null)
                else ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                    val (w, h) = decodeSize(info.size.width, info.size.height, width, height)
                    decoder.setTargetSize(w, h)
                }
                previews.put(cacheKey, bitmap)
                bitmap.asImageBitmap()
            }.getOrNull()
        }
        failed = value == null
    }
    val image = bitmap
    LaunchedEffect(image, failed) {
        if (image != null) onAspect?.invoke(image.width.toFloat() / image.height)
        else if (failed) onAspect?.invoke(0f)
    }
    if (image != null) {
        // Clip the result of the blur in a separate outer layer. Clamp only controls
        // sampling at the edge and does not bound the RenderEffect's output.
        val frame = if (height == 0) Modifier.fillMaxSize()
            else Modifier.aspectRatio(image.width.toFloat() / image.height).clipToBounds()
        val layer = if (blurRadius != null && Build.VERSION.SDK_INT >= 31) frame.graphicsLayer {
            val radius = blurRadius().dp.toPx()
            renderEffect = if (radius > .1f) BlurEffect(radius, radius, TileMode.Clamp) else null
        } else frame
        Image(image, "照片", layer,
            contentScale = if (height == 0) ContentScale.Crop else ContentScale.FillBounds,
            filterQuality = FilterQuality.Medium)
        if (blurRadius != null && Build.VERSION.SDK_INT < 31) {
            // Android 11 lacks RenderEffect. Precompute one soft layer off the UI thread.
            val soft by produceState<ImageBitmap?>(null, image) {
                value = withContext(Dispatchers.Default) {
                    android.graphics.Bitmap.createScaledBitmap(image.asAndroidBitmap(),
                        (image.width / 32).coerceAtLeast(1), (image.height / 32).coerceAtLeast(1),
                        true).asImageBitmap()
                }
            }
            soft?.let {
                Image(it, null, frame.graphicsLayer {
                    alpha = (blurRadius() / 4f).coerceIn(0f, 1f)
                }, contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.Low)
            }
        }
    }
    else if (failed) Text("预览不可用", color = muted)
    else CircularProgressIndicator(Modifier.size(22.dp))
}

@Composable
private fun ColumnScope.Review(photos: List<Photo>, deck: Deck, lib: Library, back: () -> Unit, submit: () -> Unit) {
    val batch = photos.take(200)
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(back) {
            Text(buildAnnotatedString {
                withStyle(SpanStyle(fontSize = 13.sp)) { append("◁") }
                append(" 返回")
            })
        }
        Spacer(Modifier.weight(1f))
        Text("待清理  ${photos.size} 张", fontWeight = FontWeight.Bold, fontSize = 19.sp)
    }
    if (photos.isEmpty()) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Text("还没有待清理的照片", color = muted) }
        return
    }
    Text("所有相册 · 点按照片可移出待清理列表", color = muted, fontSize = 14.sp)
    LazyVerticalGrid(GridCells.Adaptive(100.dp), Modifier.weight(1f).padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(photos, key = { it.key }) { p ->
            Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(panel)
                .clickable(onClickLabel = "移出待清理") { deck.restore(p); lib.save(listOf(p)) }, Alignment.Center) {
                Picture(p, 360)
                Text(" − ", Modifier.align(Alignment.TopEnd).background(ink.copy(alpha = .72f), round))
            }
        }
    }
    Text(if (photos.size > 200) "本次处理前 200 张，系统将请求确认" else "下一步由系统确认，移入回收站后不会立即释放空间",
        fontSize = 12.sp, color = muted)
    Button(submit, Modifier.fillMaxWidth().padding(vertical = 14.dp).height(54.dp),
        colors = ButtonDefaults.buttonColors(coral, ink)) {
        Text("移入回收站  ·  ${batch.size} 张  /  " + Formatter.formatShortFileSize(ctx, batch.sumOf { it.bytes }))
    }
}

internal class ScrubState {
    var preview by mutableStateOf<Int?>(null)
    var target by mutableStateOf<Int?>(null)
        private set
    var confirming by mutableStateOf(false)
        private set
    val dragging by derivedStateOf { preview != null }
    val active by derivedStateOf { dragging || target != null }
    var barOrigin = Offset.Zero
    var cancelBounds = Rect.Zero
    var cancelling by mutableStateOf(false)

    fun begin(start: Int): Int {
        val initial = target ?: start
        preview = initial
        target = null
        return initial
    }

    fun confirm() {
        if (target != null) confirming = true
    }

    fun cancel() {
        confirming = false
        target = null
    }

    fun finish(start: Int, cancelled: Boolean) {
        val destination = preview ?: return
        if (!cancelled && !cancelling && destination != start) target = destination
        preview = null
        cancelling = false
        cancelBounds = Rect.Zero
    }
}

@Composable
private fun BoxScope.PendingScrubActions(scrub: ScrubState, start: Int) {
    val destination = scrub.target ?: return
    val label = if (destination < start) "重新整理 ${start - destination} 张" else "跳过 ${destination - start} 张"
    Row(Modifier.align(BiasAlignment(0f, .46f)).background(ink.copy(alpha = .9f), RoundedCornerShape(32.dp))
        .padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        TextButton(scrub::cancel) { Text("取消", color = Color.White) }
        Button(scrub::confirm) { Text(label) }
    }
}

@Composable
private fun BoxScope.CancelScrubZone(scrub: ScrubState) {
    val inside = scrub.cancelling
    val shape = RoundedCornerShape(32.dp)
    Box(Modifier.align(BiasAlignment(0f, .46f)).size(176.dp, 64.dp)
        .onGloballyPositioned { scrub.cancelBounds = it.boundsInRoot() }
        .background(if (inside) coral else ink.copy(alpha = .86f), shape)
        .border(1.dp, if (inside) coral else muted, shape),
        contentAlignment = Alignment.Center) {
        Text(if (inside) "松手取消" else "拖到这里取消",
            color = if (inside) ink else Color.White, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun QueueProgress(deck: Deck, lib: Library, scrub: ScrubState) {
    val haptics = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val total = deck.subset.size
    val start = deck.reviewed
    var preview by scrub::preview
    val target = scrub.target
    val tick = if (Build.VERSION.SDK_INT >= 34) HapticFeedbackType.SegmentTick else HapticFeedbackType.TextHandleMove
    var precision by remember { mutableIntStateOf(0) }
    val index = preview ?: target ?: start
    val active = scrub.active && !scrub.confirming
    val growing = pressed || active
    val thickness by animateFloatAsState(if (growing) 8f else 4f,
        tween(if (growing) LocalViewConfiguration.current.longPressTimeoutMillis.toInt() else 180),
        label = "Progress thickness")
    val rounding by animateFloatAsState(if (active) 1f else 0f, tween(140), label = "Progress marker")
    // Keep the original track footprint while giving long presses a larger target.
    Box(Modifier.fillMaxWidth().height(4.dp).zIndex(1f)) {
        Canvas(Modifier.fillMaxWidth().requiredHeight(32.dp)
            .onGloballyPositioned { scrub.barOrigin = it.localToRoot(Offset.Zero) }
            .progressSemantics(index.toFloat() / total)
            .pointerInput(lib.requested) {
                if (lib.requested != null) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        pressed = false
                    }
                }
            }
            .pointerInput(start, total, lib.requested) {
                if (lib.requested != null) return@pointerInput
                val inset = 2.dp.toPx()
                val width = (size.width - 2 * inset).coerceAtLeast(1f)
                var originY = 0f
                lateinit var cursor: ScrubCursor
                detectDragGesturesAfterLongPress(
                    onDragStart = { point ->
                        originY = point.y
                        val initial = scrub.begin(start)
                        cursor = ScrubCursor(start, total, maxOf(viewConfiguration.touchSlop, 20.dp.toPx()), initial)
                        precision = 0
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onDragCancel = { scrub.finish(start, cancelled = true) },
                    onDragEnd = { scrub.finish(start, cancelled = false) }
                ) { change, delta ->
                    val wasInside = scrub.cancelling
                    scrub.cancelling = scrub.barOrigin + change.position in scrub.cancelBounds
                    if (scrub.cancelling != wasInside) haptics.performHapticFeedback(tick)
                    if (scrub.cancelling || wasInside) return@detectDragGesturesAfterLongPress
                    val depth = change.position.y - originY
                    precision = when {
                        depth <= -40.dp.toPx() -> -1
                        depth >= 144.dp.toPx() -> 2
                        depth >= 56.dp.toPx() -> 1
                        else -> 0
                    }
                    val rate = scrubRate(total, width, precision, 18.dp.toPx())
                    val next = cursor.move(delta.x, rate)
                    if (reachedScrubAnchor(start, preview ?: start, next)) {
                        haptics.performHapticFeedback(tick)
                    }
                    preview = next
                }
            }) {
            val stroke = thickness.dp.toPx()
            val side = stroke + rounding * 2.dp.toPx()
            val left = Offset(side / 2, center.y)
            val right = Offset(size.width - left.x, center.y)
            val thumb = left + (right - left) * (index.toFloat() / total)
            drawLine(panel, left, right, stroke, StrokeCap.Round)
            drawLine(mint, left, thumb, stroke, StrokeCap.Round)
            if (active) {
                // Extend above and below the thumb so the anchor stays visible at rest.
                val anchor = left + (right - left) * (start.toFloat() / total)
                val tick = Offset(0f, 7.dp.toPx())
                drawLine(Color(0xFFD2D6DC), anchor - tick, anchor + tick, 3.dp.toPx(), StrokeCap.Round)
            }
            drawRoundRect(Color(0xFF439F86), thumb - Offset(side / 2, side / 2),
                androidx.compose.ui.geometry.Size(side, side), CornerRadius(side * rounding / 2))
        }
        if (active) {
            Column(Modifier.matchParentSize().wrapContentHeight(Alignment.Top, unbounded = true)
                .offset(y = 12.dp).padding(horizontal = 8.dp).background(panel, round).padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                val label = if (index == total) "队列末尾" else "第 ${index + 1} 张 / $total"
                val mode = if (!scrub.dragging) "长按进度条继续调整" else when (precision) {
                    -1 -> "快速调节"
                    2 -> "逐张微调"
                    1 -> "慢速 · 继续下拉可微调"
                    else -> "上拉加速 · 下拉微调"
                }
                Text("$label  ·  $mode", fontSize = 13.sp, color = mint)
                Row(Modifier.padding(top = 6.dp).heightIn(max = 76.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (i in index - 2..index + 2) {
                        val p = deck.photoAt(i)
                        val shape = RoundedCornerShape(10.dp)
                        Box(Modifier.weight(1f).aspectRatio(1f).clip(shape).background(ink)
                            .then(if (i == index) Modifier.border(2.dp, mint, shape) else Modifier),
                            Alignment.Center) {
                            if (p != null) key(p.previewKey) { Picture(p, 180) }
                            else if (i == total) Text("末尾", color = muted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
    if (scrub.confirming && target != null) {
        SeekDialog(deck, target, scrub::cancel) { persist, stage ->
            scrub.cancel()
            lib.save(deck.seek(target, persist, stage))
        }
    }
}

@Composable
private fun SeekDialog(deck: Deck, target: Int, cancel: () -> Unit, apply: (Boolean, Boolean) -> Unit) {
    val forward = target > deck.reviewed
    val count = kotlin.math.abs(target - deck.reviewed)
    val staged = remember { if (forward) 0 else deck.stagedSince(target) }
    var persist by remember { mutableStateOf<Boolean?>(null) }
    val first = persist == null
    val title = when {
        first && forward -> "跳过 $count 张照片？"
        first -> "重新整理 $count 张照片？"
        forward -> "如何处理跳过的 $count 张？"
        else -> "其中 $staged 张已在待清理中"
    }
    val description = when {
        first -> {
            val location = if (target == deck.subset.size) "将移至队列末尾。" else "将从第 ${target + 1} 张开始。"
            location + "仅本次跳转不保存位置，待清理标记仍会保存。"
        }
        forward -> "加入待清理后仍可撤回，不会立即删除。"
        else -> "是否保留这些照片的待清理标记？"
    }
    fun choose(second: Boolean) {
        if (!first) apply(persist == true, second)
        else if (forward || staged > 0) persist = second
        else apply(second, false)
    }
    AlertDialog(onDismissRequest = cancel, title = { Text(title) }, text = { Text(description) },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                TextButton({ choose(false) }) {
                    Text(when { first -> "仅本次"; forward -> "全部保留"; else -> "移出待清理" })
                }
                TextButton({ choose(true) }) {
                    Text(when { first -> "下次也从这里继续"; forward -> "全部加入待清理"; else -> "保持待清理" })
                }
                TextButton(cancel) { Text("取消", color = muted) }
            }
        })
}
