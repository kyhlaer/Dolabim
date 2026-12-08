package com.dresskit.wardrobe.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dresskit.wardrobe.data.SocialProfileService
import com.dresskit.wardrobe.model.localizedText
import com.dresskit.wardrobe.ui.theme.DressKitStyle
import com.dresskit.wardrobe.ui.theme.LocalAppLanguage
import java.util.Locale
import kotlin.math.abs

object PhotoZoomMath {
    const val MIN_SCALE = 1f
    const val MAX_SCALE = 8f
    const val DOUBLE_TAP_SCALE = 2.8f
    const val ZOOM_ACTIVE_EPSILON = 1.02f

    fun clampScale(scale: Float): Float =
        if (scale.isFinite()) scale.coerceIn(MIN_SCALE, MAX_SCALE) else MIN_SCALE

    fun maxPanOffset(viewportSize: Float, scale: Float): Float {
        val s = clampScale(scale)
        if (!viewportSize.isFinite() || viewportSize <= 0f || s <= MIN_SCALE) return 0f
        return (viewportSize * (s - 1f)) / 2f
    }

    fun clampOffset(
        offsetX: Float,
        offsetY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        scale: Float
    ): Pair<Float, Float> {
        val s = clampScale(scale)
        if (s <= MIN_SCALE) return 0f to 0f
        val maxX = maxPanOffset(viewportWidth, s)
        val maxY = maxPanOffset(viewportHeight, s)
        val safeX = if (offsetX.isFinite()) offsetX else 0f
        val safeY = if (offsetY.isFinite()) offsetY else 0f
        return safeX.coerceIn(-maxX, maxX) to safeY.coerceIn(-maxY, maxY)
    }

    fun nextDoubleTapScale(currentScale: Float): Float =
        if (currentScale > 1.05f) MIN_SCALE else DOUBLE_TAP_SCALE

    fun stepZoomScale(currentScale: Float, stepDelta: Float): Float =
        clampScale(currentScale + stepDelta)

    fun isPagerAndDismissEnabled(scale: Float): Boolean =
        clampScale(scale) <= ZOOM_ACTIVE_EPSILON
}

@Composable
fun ZoomablePhotoLightboxDialog(
    photos: List<String>,
    initialIndex: Int = 0,
    title: String = "",
    subtitle: String = "",
    isAvatar: Boolean = false,
    fallbackInitial: String = "",
    onDismiss: () -> Unit
) {
    val lang = LocalAppLanguage.current
    val density = LocalDensity.current
    val dismissThresholdPx = remember(density) { with(density) { 105.dp.toPx() } }
    val safePhotos = remember(photos) { photos.filter { it.isNotBlank() } }
    val clampedInitial = remember(safePhotos, initialIndex) {
        if (safePhotos.isEmpty()) 0 else initialIndex.coerceIn(0, safePhotos.lastIndex)
    }
    val pagerState = rememberPagerState(
        initialPage = clampedInitial,
        pageCount = { maxOf(1, safePhotos.size) }
    )

    var scale by remember { mutableFloatStateOf(PhotoZoomMath.MIN_SCALE) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var dismissDragY by remember { mutableFloatStateOf(0f) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(pagerState.currentPage) {
        scale = PhotoZoomMath.MIN_SCALE
        offsetX = 0f
        offsetY = 0f
        dismissDragY = 0f
    }

    fun applyScale(targetScale: Float, focusX: Float = 0f, focusY: Float = 0f) {
        val nextScale = PhotoZoomMath.clampScale(targetScale)
        if (nextScale <= PhotoZoomMath.MIN_SCALE) {
            scale = PhotoZoomMath.MIN_SCALE
            offsetX = 0f
            offsetY = 0f
            return
        }
        val vw = viewportSize.width.toFloat()
        val vh = viewportSize.height.toFloat()
        val ratio = if (scale > 0f) nextScale / scale else 1f
        val rawX = if (focusX != 0f && vw > 0f) {
            val dx = focusX - vw / 2f
            (offsetX - dx) * ratio + dx
        } else {
            offsetX * ratio
        }
        val rawY = if (focusY != 0f && vh > 0f) {
            val dy = focusY - vh / 2f
            (offsetY - dy) * ratio + dy
        } else {
            offsetY * ratio
        }
        val (cx, cy) = PhotoZoomMath.clampOffset(rawX, rawY, vw, vh, nextScale)
        scale = nextScale
        offsetX = cx
        offsetY = cy
        dismissDragY = 0f
    }

    val isZoomed = !PhotoZoomMath.isPagerAndDismissEnabled(scale)
    val backdropAlpha = (0.94f - (abs(dismissDragY) / (dismissThresholdPx * 3.2f))).coerceIn(0.45f, 0.94f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = backdropAlpha))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = safePhotos.size > 1 && !isZoomed,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val rawUrl = safePhotos.getOrNull(page).orEmpty()
                val bmp = remember(rawUrl) {
                    if (rawUrl.isNotBlank()) SocialProfileService.decodeDataUrlToBitmap(rawUrl)?.asImageBitmap()
                    else null
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { viewportSize = it }
                        .pointerInput(page, safePhotos.size) {
                            detectTapGestures(
                                onDoubleTap = { tapOffset ->
                                    val target = PhotoZoomMath.nextDoubleTapScale(scale)
                                    applyScale(target, tapOffset.x, tapOffset.y)
                                },
                                onTap = {
                                    if (isAvatar && !isZoomed && bmp == null) {
                                        onDismiss()
                                    }
                                }
                            )
                        }
                        .pointerInput(page, safePhotos.size) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                var verticalDismissActive = false
                                var totalDx = 0f
                                var totalDy = 0f
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.filter { it.pressed }
                                    if (pressed.isEmpty()) break

                                    if (pressed.size >= 2) {
                                        verticalDismissActive = false
                                        dismissDragY = 0f
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        val centroid = event.calculateCentroid(useCurrent = false)
                                        if (zoomChange != 1f || panChange != androidx.compose.ui.geometry.Offset.Zero) {
                                            val nextScale = PhotoZoomMath.clampScale(scale * zoomChange)
                                            val vw = viewportSize.width.toFloat()
                                            val vh = viewportSize.height.toFloat()
                                            val ratio = if (scale > 0f) nextScale / scale else 1f
                                            val dx = if (vw > 0f) centroid.x - vw / 2f else 0f
                                            val dy = if (vh > 0f) centroid.y - vh / 2f else 0f
                                            val nextX = (offsetX - dx) * ratio + dx + panChange.x
                                            val nextY = (offsetY - dy) * ratio + dy + panChange.y
                                            val (cx, cy) = PhotoZoomMath.clampOffset(nextX, nextY, vw, vh, nextScale)
                                            scale = nextScale
                                            offsetX = cx
                                            offsetY = cy
                                        }
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    } else {
                                        val change = pressed.first()
                                        val delta = change.position - change.previousPosition
                                        totalDx += delta.x
                                        totalDy += delta.y
                                        if (!PhotoZoomMath.isPagerAndDismissEnabled(scale)) {
                                            val vw = viewportSize.width.toFloat()
                                            val vh = viewportSize.height.toFloat()
                                            val (cx, cy) = PhotoZoomMath.clampOffset(
                                                offsetX + delta.x,
                                                offsetY + delta.y,
                                                vw,
                                                vh,
                                                scale
                                            )
                                            offsetX = cx
                                            offsetY = cy
                                            if (change.positionChanged()) change.consume()
                                        } else {
                                            if (!verticalDismissActive && totalDy > 18f && abs(totalDy) > abs(totalDx) * 1.4f) {
                                                verticalDismissActive = true
                                            }
                                            if (verticalDismissActive) {
                                                dismissDragY = (dismissDragY + delta.y).coerceAtLeast(0f)
                                                if (change.positionChanged()) change.consume()
                                            }
                                        }
                                    }
                                }
                                if (verticalDismissActive && dismissDragY >= dismissThresholdPx && PhotoZoomMath.isPagerAndDismissEnabled(scale)) {
                                    onDismiss()
                                } else {
                                    dismissDragY = 0f
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (isAvatar) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.graphicsLayer {
                                translationY = dismissDragY
                            }
                        ) {
                            val avatarModifier = if (isZoomed) {
                                Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                        translationX = offsetX
                                        translationY = offsetY
                                    }
                            } else {
                                Modifier
                                    .size(280.dp)
                                    .clip(CircleShape)
                            }
                            if (bmp != null) {
                                if (isZoomed) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = title.ifBlank { subtitle },
                                        contentScale = ContentScale.Fit,
                                        modifier = avatarModifier
                                    )
                                } else {
                                    Surface(
                                        modifier = Modifier.size(280.dp),
                                        shape = CircleShape,
                                        color = DressKitStyle.secondarySurface(),
                                        border = BorderStroke(2.dp, Color.White.copy(alpha = 0.25f))
                                    ) {
                                        Image(
                                            bitmap = bmp,
                                            contentDescription = title.ifBlank { subtitle },
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            } else {
                                Surface(
                                    modifier = Modifier.size(260.dp),
                                    shape = CircleShape,
                                    color = DressKitStyle.secondarySurface(),
                                    border = BorderStroke(2.dp, Color.White.copy(alpha = 0.25f))
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        val initial = fallbackInitial.ifBlank {
                                            (title.ifBlank { subtitle }).trim().firstOrNull()?.uppercaseChar()?.toString() ?: "D"
                                        }
                                        Text(
                                            text = initial,
                                            style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.Bold),
                                            color = DressKitStyle.accentColor()
                                        )
                                    }
                                }
                            }
                            if (!isZoomed && (title.isNotBlank() || subtitle.isNotBlank())) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    if (title.isNotBlank()) {
                                        Text(
                                            text = title,
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            color = Color.White
                                        )
                                    }
                                    if (subtitle.isNotBlank()) {
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White.copy(alpha = 0.72f)
                                        )
                                    }
                                }
                            }
                        }
                    } else if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = title.ifBlank { null },
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp, vertical = 24.dp)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offsetX
                                    translationY = offsetY + dismissDragY
                                }
                        )
                    }
                }
            }

            // Top bar: page indicator & close button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (safePhotos.size > 1) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.Black.copy(alpha = 0.56f)
                    ) {
                        Text(
                            text = "${pagerState.currentPage + 1}/${safePhotos.size}",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                } else {
                    Box(modifier = Modifier.size(1.dp))
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = localizedText(lang, "Kapat", "Close"),
                        tint = Color.White
                    )
                }
            }

            // Bottom floating zoom controls (- / 1x / +)
            if (safePhotos.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Black.copy(alpha = 0.62f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 24.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        IconButton(
                            onClick = { applyScale(PhotoZoomMath.stepZoomScale(scale, -0.75f)) },
                            enabled = scale > PhotoZoomMath.MIN_SCALE + 0.01f,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Remove,
                                contentDescription = localizedText(lang, "Uzaklaştır", "Zoom out"),
                                tint = if (scale > PhotoZoomMath.MIN_SCALE + 0.01f) Color.White else Color.White.copy(alpha = 0.35f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = if (scale <= 1.02f) "1x" else String.format(Locale.US, "%.1fx", scale),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { applyScale(PhotoZoomMath.MIN_SCALE) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                        IconButton(
                            onClick = { applyScale(PhotoZoomMath.stepZoomScale(scale, 0.75f)) },
                            enabled = scale < PhotoZoomMath.MAX_SCALE - 0.01f,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = localizedText(lang, "Yakınlaştır", "Zoom in"),
                                tint = if (scale < PhotoZoomMath.MAX_SCALE - 0.01f) Color.White else Color.White.copy(alpha = 0.35f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
