package io.github.richardyusan.a7znext.ui

import android.graphics.drawable.AnimatedImageDrawable
import android.widget.ImageView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.lang.tr
import io.github.richardyusan.a7znext.logic.App
import io.github.richardyusan.a7znext.logic.Panel
import io.github.richardyusan.a7znext.view.ImageViewer
import io.github.richardyusan.a7znext.view.Picture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val BAR = Color(0xB3000000)

@Composable
fun ImageViewerUi(app: App, v: ImageViewer) = Box(Modifier.fillMaxSize().background(Color.Black)) {
    val pages = v.pages
    val pager = rememberPagerState(v.page) { v.pages.size }
    var zoomed by remember { mutableStateOf(false) }
    LaunchedEffect(pager.settledPage) {
        v.page = pager.settledPage
        v.source.current = v.currentImage
        zoomed = false
    }
    LaunchedEffect(v.page) { if (pager.currentPage != v.page) pager.scrollToPage(v.page) }
    HorizontalPager(pager, Modifier.fillMaxSize(), key = { pages.getOrElse(it) { -1 - it } }, pageSpacing = 16.dp, userScrollEnabled = !zoomed) { page ->
        val k = pages.getOrElse(page) { return@HorizontalPager }
        ImagePage(v, k, page == pager.settledPage, onZoom = { if (page == pager.settledPage) zoomed = it }) { v.showBars = !v.showBars }
    }

    val k = v.currentImage
    AnimatedVisibility(v.showBars, Modifier.align(Alignment.TopCenter), fadeIn(), fadeOut()) {
        Row(Modifier.fillMaxWidth().background(BAR).systemBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallIconButton(Icons.Back, Lang[Ids.IDS_CLOSE], tint = Color.White, onClick = v::back)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(v.source.names.getOrElse(k) { "" }, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                val p by produceState<Picture?>(null, k) { value = null; value = runCatching { v.source.load(k) }.onFailure { if (it is CancellationException) throw it }.getOrNull() }
                val info = p?.let { "  ·  ${it.width} x ${it.height}  ·  ${Panel.formatSize((it.fileSize + 1023) / 1024)} KB" } ?: ""
                Text("${v.page + 1} / ${pages.size}$info", color = Color(0xFFD0D0D0), fontSize = 13.sp, maxLines = 1)
            }
        }
    }
    AnimatedVisibility(v.showBars, Modifier.align(Alignment.BottomCenter), fadeIn(), fadeOut()) {
        Row(Modifier.fillMaxWidth().background(BAR).systemBarsPadding().padding(vertical = 4.dp), Arrangement.SpaceEvenly) {
            SmallIconButton(Icons.Share, tr("Share"), size = 52.dp, tint = Color.White) { app.launch { v.share() } }
            SmallIconButton(Icons.Rotate, tr("Rotate"), size = 52.dp, tint = Color.White) { v.rotate() }
            SmallIconButton(Icons.OpenIn, Lang[Ids.IDM_OPEN_OUTSIDE], size = 52.dp, tint = Color.White) { app.launch { v.openOutside() } }
            SmallIconButton(Icons.InfoLine, Lang[Ids.IDM_PROPERTIES], size = 52.dp, tint = Color.White) { app.launch { v.info() } }
            if (!v.source.isArchive) SmallIconButton(Icons.Trash, Lang[Ids.IDM_DELETE], size = 52.dp, tint = Color.White) { app.launch { v.delete() } }
        }
    }
}

private sealed class Loaded {
    class Ok(val p: Picture) : Loaded()
    class Failed(val text: String) : Loaded()
}

/** Image with zoom: pinch, double tap */
@Composable
private fun ImagePage(v: ImageViewer, k: Int, active: Boolean, onZoom: (Boolean) -> Unit, onTap: () -> Unit) {
    val state by produceState<Loaded?>(null, k) {
        value = try {
            Loaded.Ok(v.source.load(k))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Loaded.Failed(e.message ?: e.toString())
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val scope = rememberCoroutineScope()
        val box = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val scale = remember { Animatable(1f) }
        val offset = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
        val angle = v.rotation(k).intValue
        val rotation by animateFloatAsState(angle.toFloat(), label = "rotation")
        val p = (state as? Loaded.Ok)?.p
        val turned = angle / 90 % 2 != 0
        // size of image on the screen with scale 1
        val fit = p?.let { minOf(box.width / (if (turned) it.height else it.width), box.height / (if (turned) it.width else it.height)) } ?: 1f
        val shown = p?.let { Size((if (turned) it.height else it.width) * fit, (if (turned) it.width else it.height) * fit) } ?: box
        // the original size of small images can be reached too
        val maxScale = maxOf(6f, 4f / fit)
        fun limit(o: Offset, s: Float): Offset {
            val x = maxOf(0f, (shown.width * s - box.width) / 2)
            val y = maxOf(0f, (shown.height * s - box.height) / 2)
            return Offset(o.x.coerceIn(-x, x), o.y.coerceIn(-y, y))
        }
        LaunchedEffect(active, angle) { if (!active || angle != 0) { scale.snapTo(1f); offset.snapTo(Offset.Zero); if (active) onZoom(false) } }
        Box(
            Modifier.fillMaxSize()
                .pointerInput(p, turned) {
                    detectTapGestures(onTap = { onTap() }, onDoubleTap = { at ->
                        if (p == null) return@detectTapGestures
                        scope.launch {
                            val to = if (scale.value > 1.05f) 1f else maxOf(2.5f, box.width / shown.width, box.height / shown.height).coerceAtMost(maxScale)
                            onZoom(to > 1f)
                            val c = at - Offset(box.width / 2, box.height / 2)
                            launch { offset.animateTo(if (to == 1f) Offset.Zero else limit(c * (1 - to), to)) }
                            scale.animateTo(to)
                        }
                    })
                }
                .pointerInput(p, turned) {
                    if (p == null) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val count = event.changes.count { it.pressed }
                            // one finger moves pages, if the image isn't zoomed
                            if (count >= 2 || scale.value > 1.01f) {
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                if (zoom != 1f || pan != Offset.Zero) {
                                    val old = scale.value
                                    val s = (old * zoom).coerceIn(1f, maxScale)
                                    val c = event.calculateCentroid(useCurrent = false).let { if (it == Offset.Unspecified) Offset.Zero else it - Offset(box.width / 2, box.height / 2) }
                                    val o = limit((offset.value - c) * (s / old) + c + pan, s)
                                    scope.launch { scale.snapTo(s); offset.snapTo(o) }
                                    onZoom(s > 1.01f)
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            when (val s = state) {
                null -> CircularProgressIndicator(Modifier.size(40.dp), color = Color.White)
                is Loaded.Failed -> Text(s.text, Modifier.padding(32.dp), color = Color.White, fontSize = 15.sp, textAlign = TextAlign.Center)
                is Loaded.Ok -> {
                    val base = fitOf(s.p, box, false)
                    val layer = Modifier.fillMaxSize().graphicsLayer {
                        val r = scale.value * (fitOf(s.p, box, turned) / base)
                        scaleX = r
                        scaleY = r
                        translationX = offset.value.x
                        translationY = offset.value.y
                        rotationZ = rotation
                    }
                    val b = s.p.bitmap
                    if (b != null) Image(b.asImageBitmap(), v.source.names[k], layer, contentScale = ContentScale.Fit)
                    else AndroidView({ c -> ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER } }, layer) { view ->
                        view.setImageDrawable(s.p.drawable)
                        if (android.os.Build.VERSION.SDK_INT >= 28) (s.p.drawable as? AnimatedImageDrawable)?.let { if (active) it.start() else it.stop() }
                    }
                }
            }
        }
    }
}

private fun fitOf(p: Picture, box: Size, turned: Boolean) =
    minOf(box.width / (if (turned) p.height else p.width), box.height / (if (turned) p.width else p.height))
