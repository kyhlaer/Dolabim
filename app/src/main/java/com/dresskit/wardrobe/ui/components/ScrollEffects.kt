package com.dresskit.wardrobe.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerScope
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class SwipeAxis {
    UNDECIDED,
    VERTICAL,
    HORIZONTAL
}

object SwipeAxisLock {
    const val HORIZONTAL_TO_VERTICAL_RATIO = 1.6f
    const val MIN_HORIZONTAL_THRESHOLD_DP = 28f
    const val PAGER_SNAP_POSITIONAL_THRESHOLD = 0.38f

    fun resolveAxis(
        totalDx: Float,
        totalDy: Float,
        minHorizontalPx: Float,
        verticalSlopPx: Float,
        ratio: Float = HORIZONTAL_TO_VERTICAL_RATIO
    ): SwipeAxis {
        val absX = abs(totalDx)
        val absY = abs(totalDy)
        if (absX >= minHorizontalPx && absX > absY * ratio) {
            return SwipeAxis.HORIZONTAL
        }
        if (absY >= verticalSlopPx && absX <= absY * ratio) {
            return SwipeAxis.VERTICAL
        }
        return SwipeAxis.UNDECIDED
    }

    fun shouldCommitHorizontalSwipe(
        totalDx: Float,
        totalDy: Float,
        minHorizontalPx: Float,
        ratio: Float = HORIZONTAL_TO_VERTICAL_RATIO
    ): Boolean {
        val absX = abs(totalDx)
        val absY = abs(totalDy)
        return absX >= minHorizontalPx && absX > absY * ratio
    }
}

private class ScaledTouchSlopViewConfiguration(
    private val delegate: ViewConfiguration,
    override val touchSlop: Float
) : ViewConfiguration by delegate

fun Modifier.horizontalSwipeAxisGuard(
    minHorizontalThreshold: Dp = SwipeAxisLock.MIN_HORIZONTAL_THRESHOLD_DP.dp,
    ratio: Float = SwipeAxisLock.HORIZONTAL_TO_VERTICAL_RATIO
): Modifier = composed {
    val density = LocalDensity.current
    val viewConfig = LocalViewConfiguration.current
    val minHorizontalPx = with(density) { minHorizontalThreshold.toPx() }
    val verticalSlopPx = viewConfig.touchSlop
    this.pointerInput(minHorizontalPx, verticalSlopPx, ratio) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val pointerId = down.id
            var totalDx = 0f
            var totalDy = 0f
            var lockedAxis = SwipeAxis.UNDECIDED
            while (true) {
                val initialEvent = awaitPointerEvent(PointerEventPass.Initial)
                val initialChange = initialEvent.changes.firstOrNull { it.id == pointerId } ?: break
                if (!initialChange.pressed) break
                val delta = initialChange.position - initialChange.previousPosition
                totalDx += delta.x
                totalDy += delta.y
                if (lockedAxis == SwipeAxis.UNDECIDED) {
                    lockedAxis = SwipeAxisLock.resolveAxis(
                        totalDx = totalDx,
                        totalDy = totalDy,
                        minHorizontalPx = minHorizontalPx,
                        verticalSlopPx = verticalSlopPx,
                        ratio = ratio
                    )
                }
                val mainEvent = awaitPointerEvent(PointerEventPass.Main)
                val mainChange = mainEvent.changes.firstOrNull { it.id == pointerId } ?: break
                if (!mainChange.pressed) break
                if (lockedAxis == SwipeAxis.VERTICAL && mainChange.positionChanged()) {
                    mainChange.consume()
                }
            }
        }
    }
}

@Composable
fun BalancedHorizontalPager(
    state: PagerState,
    modifier: Modifier = Modifier,
    beyondViewportPageCount: Int = PagerDefaults.BeyondViewportPageCount,
    minHorizontalThreshold: Dp = SwipeAxisLock.MIN_HORIZONTAL_THRESHOLD_DP.dp,
    snapPositionalThreshold: Float = SwipeAxisLock.PAGER_SNAP_POSITIONAL_THRESHOLD,
    snapDurationMs: Int = 360,
    pageContent: @Composable PagerScope.(page: Int) -> Unit
) {
    val originalViewConfig = LocalViewConfiguration.current
    val density = LocalDensity.current
    val pagerTouchSlopPx = remember(originalViewConfig, density, minHorizontalThreshold) {
        maxOf(originalViewConfig.touchSlop, with(density) { minHorizontalThreshold.toPx() })
    }
    val pagerViewConfig = remember(originalViewConfig, pagerTouchSlopPx) {
        ScaledTouchSlopViewConfiguration(originalViewConfig, pagerTouchSlopPx)
    }
    val flingBehavior = PagerDefaults.flingBehavior(
        state = state,
        pagerSnapDistance = PagerSnapDistance.atMost(1),
        snapPositionalThreshold = snapPositionalThreshold,
        snapAnimationSpec = tween(
            durationMillis = snapDurationMs,
            easing = FastOutSlowInEasing
        )
    )
    CompositionLocalProvider(LocalViewConfiguration provides pagerViewConfig) {
        HorizontalPager(
            state = state,
            modifier = modifier,
            beyondViewportPageCount = beyondViewportPageCount,
            flingBehavior = flingBehavior
        ) { page ->
            CompositionLocalProvider(LocalViewConfiguration provides originalViewConfig) {
                Box(modifier = Modifier.horizontalSwipeAxisGuard(minHorizontalThreshold)) {
                    pageContent(page)
                }
            }
        }
    }
}

/**
 * Adds a clipped spring overscroll bounce so scrolled content never overlaps headers above it.
 */
fun Modifier.bouncyOverscroll(maxOffsetPx: Float = 56f): Modifier = composed {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val cur = offset.value
                if (cur != 0f && source == NestedScrollSource.UserInput) {
                    if ((cur > 0f && available.y < 0f) || (cur < 0f && available.y > 0f)) {
                        val next = cur + available.y * 0.55f
                        val clamped = if (cur > 0f) next.coerceAtLeast(0f) else next.coerceAtMost(0f)
                        val consumed = (clamped - cur) / 0.55f
                        scope.launch { offset.snapTo(clamped) }
                        return Offset(0f, consumed)
                    }
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (available.y != 0f && source == NestedScrollSource.UserInput) {
                    val resistance = 0.24f
                    val next = (offset.value + available.y * resistance)
                        .coerceIn(-maxOffsetPx, maxOffsetPx)
                    scope.launch { offset.snapTo(next) }
                    return available
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (abs(available.y) > 400f && offset.value == 0f) {
                    val kick = (available.y * 0.012f).coerceIn(-maxOffsetPx * 0.4f, maxOffsetPx * 0.4f)
                    offset.snapTo(kick)
                }
                if (offset.value != 0f) {
                    offset.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioLowBouncy,
                            stiffness = Spring.StiffnessLow
                        )
                    )
                }
                return Velocity.Zero
            }
        }
    }

    this
        .clipToBounds()
        .nestedScroll(connection)
        .graphicsLayer {
            val yOff = offset.value
            val stretch = 1f + (abs(yOff) / maxOffsetPx) * 0.018f
            transformOrigin = if (yOff >= 0f) TransformOrigin(0.5f, 0f) else TransformOrigin(0.5f, 1f)
            translationY = yOff * 0.35f
            scaleY = stretch
        }
}
