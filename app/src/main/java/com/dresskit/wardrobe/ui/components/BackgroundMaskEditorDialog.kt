package com.dresskit.wardrobe.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AutoFixOff
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dresskit.wardrobe.data.ImageStorage
import com.dresskit.wardrobe.data.StudioCutoutProcessor
import com.dresskit.wardrobe.model.localizedText
import com.dresskit.wardrobe.ui.theme.DressKitStyle
import com.dresskit.wardrobe.ui.theme.LocalAppLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class BgActionMode {
    REMOVE_BACKGROUND,
    EDIT_BACKGROUND
}

fun resolveBgActionMode(
    useOriginalPhotos: Boolean,
    useCatalogPhotos: Boolean,
    hasCatalogForSlot: Boolean
): BgActionMode {
    val isCatalogActive = !useOriginalPhotos && useCatalogPhotos && hasCatalogForSlot
    val isCutoutActive = !useOriginalPhotos && !isCatalogActive
    return if (isCutoutActive) BgActionMode.EDIT_BACKGROUND else BgActionMode.REMOVE_BACKGROUND
}

enum class MaskToolMode {
    ERASE,
    RESTORE,
    PAN_ZOOM
}

/**
 * Pure JVM mask brush engine with soft feathered circular stamping, 20-step Undo/Redo history,
 * and Reset-to-Auto. 1:1 equivalent to Web MaskBrushEngine in docs/js/bg-mask-editor.js.
 */
class MaskBrushHistory(
    val width: Int,
    val height: Int,
    initialMask: ByteArray,
    autoMask: ByteArray,
    val maxHistory: Int = 20
) {
    private val expectedSize = max(1, width) * max(1, height)
    val autoMask: ByteArray = if (autoMask.size == expectedSize) autoMask.copyOf() else ByteArray(expectedSize) { 0xFF.toByte() }
    var mask: ByteArray = if (initialMask.size == expectedSize) initialMask.copyOf() else this.autoMask.copyOf()
        private set

    private val undoStack = ArrayDeque<ByteArray>()
    private val redoStack = ArrayDeque<ByteArray>()
    private var preStrokeSnapshot: ByteArray? = null
    private var dirtyInStroke: Boolean = false

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoDepth: Int get() = undoStack.size
    val redoDepth: Int get() = redoStack.size

    fun beginStroke() {
        preStrokeSnapshot = mask.copyOf()
        dirtyInStroke = false
    }

    fun paintSegment(x0: Float, y0: Float, x1: Float, y1: Float, radiusPx: Float, isErase: Boolean): Boolean {
        val r = radiusPx.coerceAtLeast(1.5f)
        val dist = hypot((x1 - x0).toDouble(), (y1 - y0).toDouble()).toFloat()
        val step = max(1f, r * 0.28f)
        val steps = max(1, ceil(dist / step).toInt())
        var changed = false
        for (s in 0..steps) {
            val t = if (steps == 0) 1f else s.toFloat() / steps.toFloat()
            val cx = x0 + (x1 - x0) * t
            val cy = y0 + (y1 - y0) * t
            if (stampCircle(cx, cy, r, isErase)) changed = true
        }
        if (changed) dirtyInStroke = true
        return changed
    }

    private fun stampCircle(cx: Float, cy: Float, radius: Float, isErase: Boolean): Boolean {
        val minX = max(0, floor(cx - radius).toInt())
        val maxX = min(width - 1, ceil(cx + radius).toInt())
        val minY = max(0, floor(cy - radius).toInt())
        val maxY = min(height - 1, ceil(cy + radius).toInt())
        if (maxX < minX || maxY < minY) return false

        val rSq = radius * radius
        val innerR = radius * 0.84f
        val featherSpan = max(0.5f, radius - innerR)
        val target = if (isErase) 0 else 255
        var changed = false

        for (y in minY..maxY) {
            val dy = y - cy
            val dySq = dy * dy
            val row = y * width
            for (x in minX..maxX) {
                val dx = x - cx
                val dSq = dx * dx + dySq
                if (dSq > rSq) continue
                val idx = row + x
                val prev = mask[idx].toInt() and 0xFF
                val next = if (dSq > innerR * innerR) {
                    val d = sqrt(dSq)
                    val edgeAlpha = (1f - (d - innerR) / featherSpan).coerceIn(0f, 1f)
                    if (isErase) {
                        min(prev, (prev * (1f - edgeAlpha)).roundToInt())
                    } else {
                        max(prev, (prev + (255 - prev) * edgeAlpha).roundToInt())
                    }
                } else {
                    target
                }
                if (next != prev) {
                    mask[idx] = next.coerceIn(0, 255).toByte()
                    changed = true
                }
            }
        }
        return changed
    }

    fun endStroke() {
        val snap = preStrokeSnapshot
        if (dirtyInStroke && snap != null) {
            pushUndo(snap)
            redoStack.clear()
        }
        preStrokeSnapshot = null
        dirtyInStroke = false
    }

    private fun pushUndo(snapshot: ByteArray) {
        undoStack.addLast(snapshot)
        while (undoStack.size > maxHistory) {
            undoStack.removeFirst()
        }
    }

    fun undo(): Boolean {
        if (undoStack.isEmpty()) return false
        redoStack.addLast(mask.copyOf())
        while (redoStack.size > maxHistory) redoStack.removeFirst()
        mask = undoStack.removeLast()
        return true
    }

    fun redo(): Boolean {
        if (redoStack.isEmpty()) return false
        pushUndo(mask.copyOf())
        mask = redoStack.removeLast()
        return true
    }

    fun resetToAuto(): Boolean {
        if (mask.contentEquals(autoMask)) return false
        pushUndo(mask.copyOf())
        redoStack.clear()
        mask = autoMask.copyOf()
        return true
    }

    fun alphaAt(x: Int, y: Int): Int {
        if (x !in 0 until width || y !in 0 until height) return 0
        return mask[y * width + x].toInt() and 0xFF
    }
}

private fun tryExtractExistingTransparentAlpha(
    cutoutBmp: Bitmap?,
    workW: Int,
    workH: Int
): ByteArray? {
    if (cutoutBmp == null || cutoutBmp.width <= 0 || cutoutBmp.height <= 0) return null
    val origRatio = workW.toFloat() / workH.toFloat().coerceAtLeast(1f)
    val cutRatio = cutoutBmp.width.toFloat() / cutoutBmp.height.toFloat().coerceAtLeast(1f)
    if (abs(origRatio - cutRatio) > 0.08f) return null
    val scaled = if (cutoutBmp.width == workW && cutoutBmp.height == workH) {
        cutoutBmp
    } else {
        Bitmap.createScaledBitmap(cutoutBmp, workW, workH, true)
    }
    val px = IntArray(workW * workH)
    scaled.getPixels(px, 0, workW, 0, 0, workW, workH)
    if (scaled !== cutoutBmp) scaled.recycle()
    var hasTransparent = false
    val out = ByteArray(workW * workH) { i ->
        val a = (px[i] ushr 24) and 0xFF
        if (a < 250) hasTransparent = true
        a.toByte()
    }
    return if (hasTransparent) out else null
}

private fun exportTransparentPngBitmap(
    origFull: Bitmap,
    maskBytes: ByteArray,
    maskW: Int,
    maskH: Int
): Bitmap {
    val maxSide = max(origFull.width, origFull.height).coerceAtLeast(1)
    val scale = min(1f, 1080f / maxSide.toFloat())
    val outW = (origFull.width * scale).roundToInt().coerceAtLeast(32)
    val outH = (origFull.height * scale).roundToInt().coerceAtLeast(32)

    val maskArgb = IntArray(maskW * maskH) { i ->
        val a = maskBytes[i].toInt() and 0xFF
        (a shl 24) or 0x00FFFFFF
    }
    val maskBmp = Bitmap.createBitmap(maskArgb, maskW, maskH, Bitmap.Config.ARGB_8888)
    val scaledMask = Bitmap.createScaledBitmap(maskBmp, outW, outH, true)
    maskBmp.recycle()

    val outBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(outBmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(
        origFull,
        android.graphics.Rect(0, 0, origFull.width, origFull.height),
        android.graphics.Rect(0, 0, outW, outH),
        paint
    )
    paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    canvas.drawBitmap(scaledMask, 0f, 0f, paint)
    scaledMask.recycle()
    return outBmp
}

private class MaskEditorLoadedState(
    val origFull: Bitmap,
    val workW: Int,
    val workH: Int,
    val origWorkPixels: IntArray,
    val engine: MaskBrushHistory,
    val displayBitmap: Bitmap
) {
    fun refreshDisplayBitmap() {
        val pixels = IntArray(workW * workH)
        val m = engine.mask
        for (i in pixels.indices) {
            val a = m[i].toInt() and 0xFF
            pixels[i] = (a shl 24) or (origWorkPixels[i] and 0x00FFFFFF)
        }
        displayBitmap.setPixels(pixels, 0, workW, 0, 0, workW, workH)
    }

    fun recycle() {
        if (!displayBitmap.isRecycled) displayBitmap.recycle()
        if (!origFull.isRecycled) origFull.recycle()
    }
}

@Composable
fun BackgroundMaskEditorDialog(
    originalFileName: String,
    currentCutoutFileName: String?,
    onApply: (Bitmap) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val density = LocalDensity.current

    var loaded by remember(originalFileName, currentCutoutFileName) {
        mutableStateOf<MaskEditorLoadedState?>(null)
    }
    var loadError by remember(originalFileName, currentCutoutFileName) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var toolMode by remember { mutableStateOf(MaskToolMode.ERASE) }
    var brushSizeDp by remember { mutableFloatStateOf(28f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var renderTick by remember { mutableIntStateOf(0) }
    var activeCursor by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(originalFileName, currentCutoutFileName) {
        val result = withContext(Dispatchers.IO) {
            val origBmp = ImageStorage.decodePhotoBitmap(context, originalFileName) ?: return@withContext null
            val maxSide = max(origBmp.width, origBmp.height).coerceAtLeast(1)
            val wScale = min(1f, 768f / maxSide.toFloat())
            val workW = (origBmp.width * wScale).roundToInt().coerceAtLeast(32)
            val workH = (origBmp.height * wScale).roundToInt().coerceAtLeast(32)

            val scaledOrig = if (origBmp.width == workW && origBmp.height == workH) {
                origBmp
            } else {
                Bitmap.createScaledBitmap(origBmp, workW, workH, true)
            }
            val workPixels = IntArray(workW * workH)
            scaledOrig.getPixels(workPixels, 0, workW, 0, 0, workW, workH)
            if (scaledOrig !== origBmp) scaledOrig.recycle()

            val autoMask = StudioCutoutProcessor.extractGarmentAlphaMask(context, origBmp, workW, workH)
            val existingCutoutBmp = if (!currentCutoutFileName.isNullOrBlank() && currentCutoutFileName.endsWith(".png", ignoreCase = true)) {
                ImageStorage.decodePhotoBitmap(context, currentCutoutFileName)
            } else {
                null
            }
            val existingAlpha = try {
                tryExtractExistingTransparentAlpha(existingCutoutBmp, workW, workH)
            } finally {
                if (existingCutoutBmp != null && !existingCutoutBmp.isRecycled) existingCutoutBmp.recycle()
            }

            val engine = MaskBrushHistory(
                width = workW,
                height = workH,
                initialMask = existingAlpha ?: autoMask,
                autoMask = autoMask
            )
            val displayBmp = Bitmap.createBitmap(workW, workH, Bitmap.Config.ARGB_8888)
            MaskEditorLoadedState(
                origFull = origBmp,
                workW = workW,
                workH = workH,
                origWorkPixels = workPixels,
                engine = engine,
                displayBitmap = displayBmp
            ).also { it.refreshDisplayBitmap() }
        }
        if (result == null) {
            loadError = true
        } else {
            loaded = result
            renderTick++
        }
    }

    Dialog(
        onDismissRequest = {
            if (!saving) {
                loaded?.recycle()
                onCancel()
            }
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF141413))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                // Top Toolbar: Cancel, Title, Undo, Redo, Reset
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        enabled = !saving,
                        onClick = {
                            loaded?.recycle()
                            onCancel()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = localizedText(lang, "İptal", "Cancel"),
                            tint = Color.White
                        )
                    }
                    Text(
                        text = localizedText(lang, "Arka Planı Düzenle", "Edit Background"),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                    )
                    val canUndo = loaded?.engine?.canUndo == true && !saving && renderTick >= 0
                    val canRedo = loaded?.engine?.canRedo == true && !saving && renderTick >= 0
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        IconButton(
                            enabled = canUndo,
                            onClick = {
                                val st = loaded ?: return@IconButton
                                if (st.engine.undo()) {
                                    st.refreshDisplayBitmap()
                                    renderTick++
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Undo,
                                contentDescription = localizedText(lang, "Geri Al", "Undo"),
                                tint = if (canUndo) Color.White else Color.White.copy(alpha = 0.34f)
                            )
                        }
                        IconButton(
                            enabled = canRedo,
                            onClick = {
                                val st = loaded ?: return@IconButton
                                if (st.engine.redo()) {
                                    st.refreshDisplayBitmap()
                                    renderTick++
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Redo,
                                contentDescription = localizedText(lang, "İleri Al", "Redo"),
                                tint = if (canRedo) Color.White else Color.White.copy(alpha = 0.34f)
                            )
                        }
                        IconButton(
                            enabled = loaded != null && !saving,
                            onClick = {
                                val st = loaded ?: return@IconButton
                                if (st.engine.resetToAuto()) {
                                    st.refreshDisplayBitmap()
                                    renderTick++
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.RestartAlt,
                                contentDescription = localizedText(lang, "Sıfırla", "Reset"),
                                tint = if (loaded != null && !saving) Color.White else Color.White.copy(alpha = 0.34f)
                            )
                        }
                    }
                }

                // Interactive Checkerboard + Mask Painting Canvas Stage
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(Color(0xFF1A1A18))
                        .clipToBounds(),
                    contentAlignment = Alignment.Center
                ) {
                    val stageW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                    val stageH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                    val st = loaded
                    if (loadError) {
                        Text(
                            text = localizedText(lang, "Fotoğraf açılamadı", "Could not load photo"),
                            color = Color.White.copy(alpha = 0.78f)
                        )
                    } else if (st == null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
                            Text(
                                text = localizedText(lang, "Maske hazırlanıyor...", "Preparing mask..."),
                                color = Color.White.copy(alpha = 0.85f),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    } else {
                        val padPx = with(density) { 12.dp.toPx() }
                        val fitScale = min((stageW - padPx * 2f) / st.workW, (stageH - padPx * 2f) / st.workH).coerceAtLeast(0.05f)
                        val baseW = st.workW * fitScale
                        val baseH = st.workH * fitScale
                        val checkerTilePx = with(density) { 12.dp.toPx() }
                        val brushRadiusPx = with(density) { (brushSizeDp / 2f).dp.toPx() }

                        fun clampPanOffsets(z: Float, px: Float, py: Float): Pair<Float, Float> {
                            if (z <= 1.001f) return 0f to 0f
                            val maxX = max(0f, (baseW * z - stageW * 0.35f) / 2f)
                            val maxY = max(0f, (baseH * z - stageH * 0.35f) / 2f)
                            return px.coerceIn(-maxX, maxX) to py.coerceIn(-maxY, maxY)
                        }

                        var lastTapTimeMs by remember { mutableStateOf(0L) }

                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(st, toolMode, brushRadiusPx, stageW, stageH, saving) {
                                    if (saving) return@pointerInput
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        var wasPinch = false
                                        var painting = false
                                        var lastWorkPt: Offset? = null
                                        var totalMoved = 0f

                                        fun drawRectNow(): Pair<Offset, Size> {
                                            val dw = baseW * zoom
                                            val dh = baseH * zoom
                                            val left = stageW / 2f - dw / 2f + panX
                                            val top = stageH / 2f - dh / 2f + panY
                                            return Offset(left, top) to Size(dw, dh)
                                        }

                                        fun toWork(p: Offset): Offset {
                                            val (tl, sz) = drawRectNow()
                                            return Offset(
                                                ((p.x - tl.x) / sz.width.coerceAtLeast(1f)) * st.workW,
                                                ((p.y - tl.y) / sz.height.coerceAtLeast(1f)) * st.workH
                                            )
                                        }

                                        if (toolMode != MaskToolMode.PAN_ZOOM) {
                                            painting = true
                                            st.engine.beginStroke()
                                            val (_, sz) = drawRectNow()
                                            val workR = (brushRadiusPx / sz.width.coerceAtLeast(1f)) * st.workW
                                            val wp = toWork(down.position)
                                            activeCursor = down.position
                                            st.engine.paintSegment(wp.x, wp.y, wp.x, wp.y, workR, toolMode == MaskToolMode.ERASE)
                                            st.refreshDisplayBitmap()
                                            renderTick++
                                            lastWorkPt = wp
                                        }

                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val pressed = event.changes.filter { it.pressed }
                                            if (pressed.isEmpty()) break

                                            if (pressed.size >= 2) {
                                                if (painting) {
                                                    st.engine.endStroke()
                                                    painting = false
                                                    lastWorkPt = null
                                                    activeCursor = null
                                                }
                                                wasPinch = true
                                                val zChange = event.calculateZoom()
                                                val pChange = event.calculatePan()
                                                val centroid = event.calculateCentroid(useCurrent = false)
                                                val nextZ = (zoom * zChange).coerceIn(1f, 5f)
                                                val ratio = nextZ / zoom
                                                val dx = centroid.x - stageW / 2f
                                                val dy = centroid.y - stageH / 2f
                                                val (cx, cy) = clampPanOffsets(
                                                    nextZ,
                                                    (panX - dx) * ratio + dx + pChange.x,
                                                    (panY - dy) * ratio + dy + pChange.y
                                                )
                                                zoom = nextZ
                                                panX = cx
                                                panY = cy
                                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                                            } else if (!wasPinch) {
                                                val ch = pressed.first()
                                                val delta = ch.position - ch.previousPosition
                                                totalMoved += hypot(delta.x.toDouble(), delta.y.toDouble()).toFloat()
                                                if (toolMode == MaskToolMode.PAN_ZOOM) {
                                                    val (cx, cy) = clampPanOffsets(zoom, panX + delta.x, panY + delta.y)
                                                    panX = cx
                                                    panY = cy
                                                    if (ch.positionChanged()) ch.consume()
                                                } else if (painting) {
                                                    activeCursor = ch.position
                                                    val (_, sz) = drawRectNow()
                                                    val workR = (brushRadiusPx / sz.width.coerceAtLeast(1f)) * st.workW
                                                    val wp = toWork(ch.position)
                                                    val prev = lastWorkPt ?: wp
                                                    if (st.engine.paintSegment(prev.x, prev.y, wp.x, wp.y, workR, toolMode == MaskToolMode.ERASE)) {
                                                        st.refreshDisplayBitmap()
                                                        renderTick++
                                                    }
                                                    lastWorkPt = wp
                                                    if (ch.positionChanged()) ch.consume()
                                                }
                                            }
                                        }

                                        if (painting) {
                                            st.engine.endStroke()
                                            activeCursor = null
                                            renderTick++
                                        } else if (toolMode == MaskToolMode.PAN_ZOOM && !wasPinch && totalMoved < 14f) {
                                            val now = System.currentTimeMillis()
                                            if (now - lastTapTimeMs < 290L) {
                                                lastTapTimeMs = 0L
                                                val nextZ = if (zoom > 1.15f) 1f else 2.5f
                                                val ratio = nextZ / zoom
                                                val dx = down.position.x - stageW / 2f
                                                val dy = down.position.y - stageH / 2f
                                                val (cx, cy) = clampPanOffsets(nextZ, (panX - dx) * ratio + dx, (panY - dy) * ratio + dy)
                                                zoom = nextZ
                                                panX = cx
                                                panY = cy
                                            } else {
                                                lastTapTimeMs = now
                                            }
                                        }
                                    }
                                }
                        ) {
                            // Read renderTick so Canvas redraws on every brush stroke/undo/redo
                            @Suppress("UNUSED_VARIABLE")
                            val tickGuard = renderTick

                            val dw = baseW * zoom
                            val dh = baseH * zoom
                            val left = size.width / 2f - dw / 2f + panX
                            val top = size.height / 2f - dh / 2f + panY

                            // Draw checkerboard + masked image clipped to garment frame
                            clipRect(left = left, top = top, right = left + dw, bottom = top + dh) {
                                drawRect(
                                    color = Color.White,
                                    topLeft = Offset(left, top),
                                    size = Size(dw, dh)
                                )
                                val cols = ceil(dw / checkerTilePx).toInt().coerceAtLeast(1)
                                val rows = ceil(dh / checkerTilePx).toInt().coerceAtLeast(1)
                                val darkTile = Color(0xFFE6E6E4)
                                for (r in 0 until rows) {
                                    for (c in 0 until cols) {
                                        if ((r + c) % 2 == 0) {
                                            drawRect(
                                                color = darkTile,
                                                topLeft = Offset(left + c * checkerTilePx, top + r * checkerTilePx),
                                                size = Size(checkerTilePx, checkerTilePx)
                                            )
                                        }
                                    }
                                }
                                drawImage(
                                    image = st.displayBitmap.asImageBitmap(),
                                    dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                                    dstSize = IntSize(dw.roundToInt().coerceAtLeast(1), dh.roundToInt().coerceAtLeast(1))
                                )
                            }

                            drawRect(
                                color = Color.White.copy(alpha = 0.25f),
                                topLeft = Offset(left, top),
                                size = Size(dw, dh),
                                style = Stroke(width = 1.dp.toPx())
                            )

                            // Live brush circle indicator under finger while drawing
                            val cursor = activeCursor
                            if (cursor != null && toolMode != MaskToolMode.PAN_ZOOM) {
                                val ringColor = if (toolMode == MaskToolMode.ERASE) Color(0xFFEF4444) else Color(0xFF22C55E)
                                drawCircle(
                                    color = ringColor.copy(alpha = 0.16f),
                                    radius = brushRadiusPx,
                                    center = cursor
                                )
                                drawCircle(
                                    color = ringColor,
                                    radius = brushRadiusPx,
                                    center = cursor,
                                    style = Stroke(width = 2.dp.toPx())
                                )
                                drawCircle(
                                    color = Color.White.copy(alpha = 0.78f),
                                    radius = (brushRadiusPx - 2.dp.toPx()).coerceAtLeast(1f),
                                    center = cursor,
                                    style = Stroke(width = 1.dp.toPx())
                                )
                            }
                        }

                        if (zoom > 1.03f) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.Black.copy(alpha = 0.62f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = String.format(Locale.US, "%.1fx", zoom),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                // Bottom Brush Tools & Apply/Cancel Bar (always safe above navigation bar)
                Surface(
                    color = Color(0xFF1E1E1C),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // 3 Mode chips: Erase / Restore / Zoom-Pan
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val modes = listOf(
                                Triple(MaskToolMode.ERASE, localizedText(lang, "Sil", "Erase"), Icons.Outlined.AutoFixOff),
                                Triple(MaskToolMode.RESTORE, localizedText(lang, "Geri Getir", "Restore"), Icons.Outlined.Brush),
                                Triple(MaskToolMode.PAN_ZOOM, localizedText(lang, "Yakınlaştır", "Zoom/Pan"), Icons.Outlined.OpenWith)
                            )
                            modes.forEach { (m, lbl, icon) ->
                                val active = toolMode == m
                                val bg = when {
                                    active && m == MaskToolMode.ERASE -> Color(0xFFDC2626)
                                    active && m == MaskToolMode.RESTORE -> Color(0xFF16A34A)
                                    active && m == MaskToolMode.PAN_ZOOM -> Color.White
                                    else -> Color(0xFF2B2B28)
                                }
                                val fg = if (active && m == MaskToolMode.PAN_ZOOM) Color(0xFF141413) else Color.White
                                Surface(
                                    onClick = { toolMode = m },
                                    shape = RoundedCornerShape(DressKitStyle.chipCorner()),
                                    color = bg,
                                    border = BorderStroke(1.dp, if (active) bg else Color.White.copy(alpha = 0.14f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = lbl,
                                            color = fg,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        // Brush Size Slider with Live Preview Dot
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = localizedText(lang, "Fırça", "Brush"),
                                color = Color(0xFFC8C8C2),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Slider(
                                value = brushSizeDp,
                                onValueChange = { brushSizeDp = it },
                                valueRange = 8f..72f,
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = Color.White,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            val dotDp = (brushSizeDp * 0.42f).coerceIn(6f, 28f).dp
                            val dotColor = when (toolMode) {
                                MaskToolMode.ERASE -> Color(0xFFEF4444)
                                MaskToolMode.RESTORE -> Color(0xFF22C55E)
                                MaskToolMode.PAN_ZOOM -> Color.White
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(dotDp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                            }
                        }

                        // Cancel & Apply Actions
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                enabled = !saving,
                                onClick = {
                                    loaded?.recycle()
                                    onCancel()
                                },
                                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                border = BorderStroke(1.dp, Color(0xFF555550)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                            ) {
                                Text(localizedText(lang, "İptal", "Cancel"), maxLines = 1)
                            }
                            Button(
                                enabled = loaded != null && !saving,
                                onClick = {
                                    val st = loaded ?: return@Button
                                    saving = true
                                    val exported = exportTransparentPngBitmap(
                                        origFull = st.origFull,
                                        maskBytes = st.engine.mask,
                                        maskW = st.workW,
                                        maskH = st.workH
                                    )
                                    st.recycle()
                                    onApply(exported)
                                },
                                shape = RoundedCornerShape(DressKitStyle.buttonCorner()),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White,
                                    contentColor = Color(0xFF141413)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(localizedText(lang, "Uygula", "Apply"), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}
