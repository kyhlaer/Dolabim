package com.dresskit.wardrobe.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
    const val HORIZONTAL_TO_VERTICAL_RATIO = 1.75f
    const val MIN_HORIZONTAL_THRESHOLD_DP = 18f
    const val VERTICAL_LOCK_THRESHOLD_DP = 10f
    const val PAGER_SNAP_POSITIONAL_THRESHOLD = 0.30f
    const val MIN_FLING_VELOCITY_DP_PER_SEC = 450f

    fun resolveAxis(
        totalDx: Float,
        totalDy: Float,
        minHorizontalPx: Float,
        verticalSlopPx: Float,
        ratio: Float = HORIZONTAL_TO_VERTICAL_RATIO
    ): SwipeAxis {
        val absX = abs(totalDx)
        val absY = abs(totalDy)
        if (absY > verticalSlopPx && absY >= absX) {
            return SwipeAxis.VERTICAL
        }
        if (absX >= minHorizontalPx && absX > absY * ratio) {
            return SwipeAxis.HORIZONTAL
        }
        if (absX >= minHorizontalPx && absX <= absY * ratio) {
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

private class HighVelocityGateFlingBehavior(
    private val delegate: TargetedFlingBehavior,
    private val minVelocityPx: Float
) : TargetedFlingBehavior {
    override suspend fun ScrollScope.performFling(
        initialVelocity: Float,
        onRemainingScrollOffsetUpdate: (Float) -> Unit
    ): Float {
        val effectiveVelocity = if (abs(initialVelocity) >= minVelocityPx) initialVelocity else 0f
        return with(delegate) {
            performFling(effectiveVelocity, onRemainingScrollOffsetUpdate)
        }
    }
}

/**
 * Consumes any leftover horizontal drag or fling inside nested horizontal containers
 * (filter chip LazyRows, carousels, discovery strips) so edge overscroll NEVER leaks
 * into the outer main tab HorizontalPager.
 */
fun Modifier.consumeRemainingHorizontalScroll(): Modifier = composed {
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset = if (available.x != 0f) Offset(available.x, 0f) else Offset.Zero

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
                if (available.x != 0f) Velocity(available.x, 0f) else Velocity.Zero
        }
    }
    this.nestedScroll(connection)
}

private class ScaledTouchSlopViewConfiguration(
    private val delegate: ViewConfiguration,
    override val touchSlop: Float
) : ViewConfiguration by delegate

private class PagerAxisLockHolder {
    var axis: SwipeAxis = SwipeAxis.UNDECIDED
}

/**
 * Passively tracks pointer motion on the Initial pass without ever consuming vertical drag events,
 * so nested vertical scroll containers (such as LazyColumn in the Social feed) always scroll freely.
 */
fun Modifier.horizontalSwipeAxisGuard(
    minHorizontalThreshold: Dp = SwipeAxisLock.MIN_HORIZONTAL_THRESHOLD_DP.dp,
    ratio: Float = SwipeAxisLock.HORIZONTAL_TO_VERTICAL_RATIO
): Modifier = this

@Composable
fun BalancedHorizontalPager(
    state: PagerState,
    modifier: Modifier = Modifier,
    beyondViewportPageCount: Int = PagerDefaults.BeyondViewportPageCount,
    userScrollEnabled: Boolean = true,
    minHorizontalThreshold: Dp = SwipeAxisLock.MIN_HORIZONTAL_THRESHOLD_DP.dp,
    verticalLockThreshold: Dp = SwipeAxisLock.VERTICAL_LOCK_THRESHOLD_DP.dp,
    ratio: Float = SwipeAxisLock.HORIZONTAL_TO_VERTICAL_RATIO,
    snapPositionalThreshold: Float = SwipeAxisLock.PAGER_SNAP_POSITIONAL_THRESHOLD,
    snapAnimationSpec: AnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    ),
    pageContent: @Composable PagerScope.(page: Int) -> Unit
) {
    val originalViewConfig = LocalViewConfiguration.current
    val density = LocalDensity.current
    val minHorizontalPx = remember(density, minHorizontalThreshold) {
        with(density) { minHorizontalThreshold.toPx() }
    }
    val verticalLockPx = remember(density, verticalLockThreshold) {
        with(density) { verticalLockThreshold.toPx() }
    }
    val pagerTouchSlopPx = remember(originalViewConfig, minHorizontalPx) {
        maxOf(originalViewConfig.touchSlop, minHorizontalPx)
    }
    val pagerViewConfig = remember(originalViewConfig, pagerTouchSlopPx) {
        ScaledTouchSlopViewConfiguration(originalViewConfig, pagerTouchSlopPx)
    }
    val axisHolder = remember { PagerAxisLockHolder() }
    var verticalLocked by remember { mutableStateOf(false) }

    val axisLockNestedScroll = remember(axisHolder) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput &&
                    axisHolder.axis == SwipeAxis.VERTICAL &&
                    available.x != 0f
                ) {
                    return Offset(available.x, 0f)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (axisHolder.axis == SwipeAxis.VERTICAL && available.x != 0f) {
                    return Velocity(available.x, 0f)
                }
                return Velocity.Zero
            }
        }
    }

    val minFlingVelocityPx = remember(density) {
        with(density) { SwipeAxisLock.MIN_FLING_VELOCITY_DP_PER_SEC.dp.toPx() }
    }
    val baseFlingBehavior = PagerDefaults.flingBehavior(
        state = state,
        pagerSnapDistance = PagerSnapDistance.atMost(1),
        snapPositionalThreshold = snapPositionalThreshold,
        snapAnimationSpec = snapAnimationSpec
    )
    val flingBehavior = remember(baseFlingBehavior, minFlingVelocityPx) {
        HighVelocityGateFlingBehavior(baseFlingBehavior, minFlingVelocityPx)
    }
    val axisObserverModifier = Modifier
        .pointerInput(minHorizontalPx, verticalLockPx, ratio, userScrollEnabled) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val pointerId = down.id
                var totalDx = 0f
                var totalDy = 0f
                axisHolder.axis = SwipeAxis.UNDECIDED
                verticalLocked = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) break
                        val delta = change.position - change.previousPosition
                        totalDx += delta.x
                        totalDy += delta.y
                        if (axisHolder.axis == SwipeAxis.UNDECIDED) {
                            val resolved = SwipeAxisLock.resolveAxis(
                                totalDx = totalDx,
                                totalDy = totalDy,
                                minHorizontalPx = minHorizontalPx,
                                verticalSlopPx = verticalLockPx,
                                ratio = ratio
                            )
                            if (resolved != SwipeAxis.UNDECIDED) {
                                axisHolder.axis = resolved
                                if (resolved == SwipeAxis.VERTICAL) {
                                    verticalLocked = true
                                }
                            }
                        }
                    }
                } finally {
                    axisHolder.axis = SwipeAxis.UNDECIDED
                    verticalLocked = false
                }
            }
        }
        .nestedScroll(axisLockNestedScroll)

    CompositionLocalProvider(LocalViewConfiguration provides pagerViewConfig) {
        HorizontalPager(
            state = state,
            modifier = modifier.then(axisObserverModifier),
            beyondViewportPageCount = beyondViewportPageCount,
            userScrollEnabled = userScrollEnabled && !verticalLocked,
            flingBehavior = flingBehavior
        ) { page ->
            CompositionLocalProvider(LocalViewConfiguration provides originalViewConfig) {
                Box {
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
