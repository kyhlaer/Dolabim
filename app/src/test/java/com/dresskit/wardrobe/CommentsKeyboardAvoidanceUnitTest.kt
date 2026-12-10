package com.dresskit.wardrobe

import android.view.WindowManager
import com.dresskit.wardrobe.ui.screens.COMMENTS_DIALOG_SOFT_INPUT_MODE
import com.dresskit.wardrobe.ui.screens.resolveCommentsKeyboardLayoutMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CommentsKeyboardAvoidanceUnitTest {

    @Test
    fun manifestDeclaresAdjustResizeForMainActivity() {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        )
        val manifest = candidates.firstOrNull { it.exists() }
            ?: error("AndroidManifest.xml not found in expected module paths")
        val xml = manifest.readText()
        assertTrue(
            "MainActivity must declare android:windowSoftInputMode=\"adjustResize\"",
            xml.contains("android:windowSoftInputMode=\"adjustResize\"")
        )
    }

    @Test
    @Suppress("DEPRECATION")
    fun commentsDialogUsesAdjustResizeSoftInputMode() {
        assertEquals(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
            COMMENTS_DIALOG_SOFT_INPUT_MODE
        )
    }

    @Test
    fun closedKeyboardUsesNavigationBarInsetOnly() {
        val metrics = resolveCommentsKeyboardLayoutMetrics(
            composeImeBottomPx = 0,
            rootImeBottomPx = 0,
            navBottomPx = 126,
            dialogWindowShrunkPx = 0,
            keyboardExtraBottomPx = 24,
            restExtraBottomPx = 36,
            shrinkDetectionThresholdPx = 330
        )
        assertFalse(metrics.isKeyboardVisible)
        assertEquals(0, metrics.effectiveImeBottomPx)
        assertEquals(162, metrics.composerBottomPaddingPx)
    }

    @Test
    fun edgeToEdgeOpenKeyboardAvoidsDoublePaddingWithNavigationBar() {
        val metrics = resolveCommentsKeyboardLayoutMetrics(
            composeImeBottomPx = 900,
            rootImeBottomPx = 900,
            navBottomPx = 126,
            dialogWindowShrunkPx = 0,
            keyboardExtraBottomPx = 24,
            restExtraBottomPx = 36,
            shrinkDetectionThresholdPx = 330
        )
        assertTrue(metrics.isKeyboardVisible)
        assertEquals(900, metrics.effectiveImeBottomPx)
        // Must be ime + keyboardExtraBottomPx (924), NOT ime + navBottomPx + keyboardExtraBottomPx (1050)
        assertEquals(924, metrics.composerBottomPaddingPx)
    }

    @Test
    fun fallbackRootImeInsetRaisesComposerWhenComposeImeIsZero() {
        val metrics = resolveCommentsKeyboardLayoutMetrics(
            composeImeBottomPx = 0,
            rootImeBottomPx = 840,
            navBottomPx = 120,
            dialogWindowShrunkPx = 0,
            keyboardExtraBottomPx = 24,
            restExtraBottomPx = 36,
            shrinkDetectionThresholdPx = 330
        )
        assertTrue(metrics.isKeyboardVisible)
        assertEquals(840, metrics.effectiveImeBottomPx)
        assertEquals(864, metrics.composerBottomPaddingPx)
    }

    @Test
    fun shrunkDialogWindowSubtractsShrinkToPreventBlankGap() {
        val metrics = resolveCommentsKeyboardLayoutMetrics(
            composeImeBottomPx = 0,
            rootImeBottomPx = 860,
            navBottomPx = 120,
            dialogWindowShrunkPx = 860,
            keyboardExtraBottomPx = 24,
            restExtraBottomPx = 36,
            shrinkDetectionThresholdPx = 330
        )
        assertTrue(metrics.isKeyboardVisible)
        assertEquals(0, metrics.effectiveImeBottomPx)
        assertEquals(24, metrics.composerBottomPaddingPx)
    }

    @Test
    fun closingKeyboardRestoresExactRestPaddingWithZeroLeftoverGap() {
        val openMetrics = resolveCommentsKeyboardLayoutMetrics(
            composeImeBottomPx = 910,
            rootImeBottomPx = 910,
            navBottomPx = 126,
            dialogWindowShrunkPx = 0,
            keyboardExtraBottomPx = 24,
            restExtraBottomPx = 36,
            shrinkDetectionThresholdPx = 330
        )
        assertTrue(openMetrics.isKeyboardVisible)
        assertEquals(934, openMetrics.composerBottomPaddingPx)

        val closedMetrics = resolveCommentsKeyboardLayoutMetrics(
            composeImeBottomPx = 0,
            rootImeBottomPx = 0,
            navBottomPx = 126,
            dialogWindowShrunkPx = 0,
            keyboardExtraBottomPx = 24,
            restExtraBottomPx = 36,
            shrinkDetectionThresholdPx = 330
        )
        assertFalse(closedMetrics.isKeyboardVisible)
        assertEquals(0, closedMetrics.effectiveImeBottomPx)
        assertEquals(162, closedMetrics.composerBottomPaddingPx)
    }
}
