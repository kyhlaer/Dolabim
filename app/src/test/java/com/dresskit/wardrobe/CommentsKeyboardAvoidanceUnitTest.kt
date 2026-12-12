package com.dresskit.wardrobe

import android.view.WindowManager
import com.dresskit.wardrobe.ui.screens.COMMENTS_DIALOG_SOFT_INPUT_MODE
import com.dresskit.wardrobe.ui.screens.resolveBoundedSocialMediaHeightPx
import com.dresskit.wardrobe.ui.screens.resolveCommentsKeyboardLayoutMetrics
import com.dresskit.wardrobe.ui.screens.resolveSocialPostMediaLayout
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
    fun phoneKeyboardOpenDoesNotSubtractStatusBarOffsetFromIme() {
        // Reproduces Samsung OneUI phone where dialog starts below status bar (y=96, height=2304, bottom=2400)
        // while hostDecor is 0..2400 and SwiftKey covers 1500..2400 (900px).
        val metrics = resolveCommentsKeyboardLayoutMetrics(
            composeImeBottomPx = 900,
            dialogRootImeBottomPx = 900,
            activityRootImeBottomPx = 900,
            composeNavBottomPx = 72,
            dialogRootNavBottomPx = 72,
            activityRootNavBottomPx = 72,
            statusTopPx = 96,
            dialogTopOnScreenPx = 96,
            dialogBottomOnScreenPx = 2400,
            hostBottomOnScreenPx = 2400,
            visibleBottomOnScreenPx = 1500,
            keyboardExtraBottomPx = 36,
            restExtraBottomPx = 48,
            imeDetectionThresholdPx = 330
        )
        assertTrue(metrics.isKeyboardVisible)
        assertEquals(0, metrics.topPaddingPx)
        assertEquals(900, metrics.effectiveImeBottomPx)
        assertEquals(936, metrics.composerBottomPaddingPx)
    }

    @Test
    fun tabletBottomComposerClearsGestureBarAndDialogOverflow() {
        // Reproduces tablet where dialog extends slightly past visible display frame / gesture bar
        val metrics = resolveCommentsKeyboardLayoutMetrics(
            composeImeBottomPx = 0,
            dialogRootImeBottomPx = 0,
            activityRootImeBottomPx = 0,
            composeNavBottomPx = 0,
            dialogRootNavBottomPx = 0,
            activityRootNavBottomPx = 48,
            statusTopPx = 48,
            dialogTopOnScreenPx = 48,
            dialogBottomOnScreenPx = 1648,
            hostBottomOnScreenPx = 1600,
            visibleBottomOnScreenPx = 1552,
            keyboardExtraBottomPx = 36,
            restExtraBottomPx = 48,
            imeDetectionThresholdPx = 330
        )
        assertFalse(metrics.isKeyboardVisible)
        assertEquals(0, metrics.topPaddingPx)
        assertEquals(0, metrics.effectiveImeBottomPx)
        // Must clear the full 96px obscured bottom + 48px rest padding
        assertEquals(144, metrics.composerBottomPaddingPx)
    }

    @Test
    fun tabletDockedKeyboardRaisesComposerAboveKeyboard() {
        val metrics = resolveCommentsKeyboardLayoutMetrics(
            composeImeBottomPx = 620,
            dialogRootImeBottomPx = 620,
            activityRootImeBottomPx = 620,
            composeNavBottomPx = 64,
            dialogRootNavBottomPx = 64,
            activityRootNavBottomPx = 64,
            statusTopPx = 48,
            dialogTopOnScreenPx = 0,
            dialogBottomOnScreenPx = 1600,
            hostBottomOnScreenPx = 1600,
            visibleBottomOnScreenPx = 980,
            keyboardExtraBottomPx = 36,
            restExtraBottomPx = 48,
            imeDetectionThresholdPx = 330
        )
        assertTrue(metrics.isKeyboardVisible)
        assertEquals(48, metrics.topPaddingPx)
        assertEquals(620, metrics.effectiveImeBottomPx)
        assertEquals(656, metrics.composerBottomPaddingPx)
    }

    @Test
    fun physicallyShrunkDialogWindowAvoidsDoublePadding() {
        val metrics = resolveCommentsKeyboardLayoutMetrics(
            composeImeBottomPx = 0,
            dialogRootImeBottomPx = 860,
            activityRootImeBottomPx = 860,
            composeNavBottomPx = 0,
            dialogRootNavBottomPx = 0,
            activityRootNavBottomPx = 120,
            statusTopPx = 84,
            dialogTopOnScreenPx = 0,
            dialogBottomOnScreenPx = 1540,
            hostBottomOnScreenPx = 2400,
            visibleBottomOnScreenPx = 1540,
            keyboardExtraBottomPx = 36,
            restExtraBottomPx = 48,
            imeDetectionThresholdPx = 330
        )
        assertTrue(metrics.isKeyboardVisible)
        assertEquals(0, metrics.effectiveImeBottomPx)
        assertEquals(36, metrics.composerBottomPaddingPx)
    }

    @Test
    fun closingKeyboardRestoresExactRestPaddingWithZeroLeftoverGap() {
        val closedMetrics = resolveCommentsKeyboardLayoutMetrics(
            composeImeBottomPx = 0,
            dialogRootImeBottomPx = 0,
            activityRootImeBottomPx = 0,
            composeNavBottomPx = 72,
            dialogRootNavBottomPx = 72,
            activityRootNavBottomPx = 72,
            statusTopPx = 96,
            dialogTopOnScreenPx = 0,
            dialogBottomOnScreenPx = 2400,
            hostBottomOnScreenPx = 2400,
            visibleBottomOnScreenPx = 2328,
            keyboardExtraBottomPx = 36,
            restExtraBottomPx = 48,
            imeDetectionThresholdPx = 330
        )
        assertFalse(closedMetrics.isKeyboardVisible)
        assertEquals(96, closedMetrics.topPaddingPx)
        assertEquals(0, closedMetrics.effectiveImeBottomPx)
        assertEquals(120, closedMetrics.composerBottomPaddingPx)
    }

    @Test
    fun tabletSocialPostMediaPreservesFullPhotoWithoutCropping() {
        val portrait = resolveSocialPostMediaLayout(bitmapWidth = 750, bitmapHeight = 1000, isTablet = true)
        assertEquals(0.75f, portrait.aspectRatio, 0.001f)
        assertEquals(520, portrait.maxHeightDp)
        assertTrue("Tablet portrait posts must use Fit scale so faces/outfits are never cut in half", portrait.useFitScale)

        val landscape = resolveSocialPostMediaLayout(bitmapWidth = 1200, bitmapHeight = 900, isTablet = true)
        assertEquals(1.333f, landscape.aspectRatio, 0.01f)
        assertTrue(landscape.useFitScale)

        val phoneSquare = resolveSocialPostMediaLayout(bitmapWidth = 1000, bitmapHeight = 1000, isTablet = false)
        assertEquals(1.0f, phoneSquare.aspectRatio, 0.001f)
        assertFalse(phoneSquare.useFitScale)

        val phoneUltraTall = resolveSocialPostMediaLayout(bitmapWidth = 450, bitmapHeight = 1000, isTablet = false)
        assertEquals(0.75f, phoneUltraTall.aspectRatio, 0.001f)
        assertTrue(phoneUltraTall.useFitScale)
    }

    @Test
    fun verticalNineBySixteenPostHeightNeverExceedsBoundedContainer() {
        val phoneSpec = resolveSocialPostMediaLayout(bitmapWidth = 1080, bitmapHeight = 1920, isTablet = false)
        assertEquals(0.75f, phoneSpec.aspectRatio, 0.001f)
        assertEquals(420, phoneSpec.maxHeightDp)
        assertTrue("9:16 photo on phone must use Fit scale so outfit is not clipped", phoneSpec.useFitScale)

        // Typical phone card inner width (360dp @ 3x = 1080px): 1080 / 0.75 = 1440px > 1260px maxHeight -> must clamp strictly to 1260px
        val phoneHeightPx = resolveBoundedSocialMediaHeightPx(
            widthPx = 1080,
            aspectRatio = phoneSpec.aspectRatio,
            minHeightPx = 210 * 3,
            maxHeightPx = phoneSpec.maxHeightDp * 3
        )
        assertEquals(1260, phoneHeightPx)

        // Tablet card inner width (600dp @ 2x = 1200px): 1200 / 0.75 = 1600px > 1040px maxHeight -> must clamp strictly to 1040px
        val tabletSpec = resolveSocialPostMediaLayout(bitmapWidth = 1080, bitmapHeight = 1920, isTablet = true)
        val tabletHeightPx = resolveBoundedSocialMediaHeightPx(
            widthPx = 1200,
            aspectRatio = tabletSpec.aspectRatio,
            minHeightPx = tabletSpec.minHeightDp * 2,
            maxHeightPx = tabletSpec.maxHeightDp * 2
        )
        assertEquals(1040, tabletHeightPx)

        // Wide landscape photo respects minHeight floor
        val landscapeSpec = resolveSocialPostMediaLayout(bitmapWidth = 1920, bitmapHeight = 1080, isTablet = false)
        val narrowPhoneWidePhotoPx = resolveBoundedSocialMediaHeightPx(
            widthPx = 900,
            aspectRatio = landscapeSpec.aspectRatio,
            minHeightPx = 630,
            maxHeightPx = 1260
        )
        assertEquals(630, narrowPhoneWidePhotoPx)

        // Invalid/zero dimensions stay safely clamped to minHeight
        assertEquals(630, resolveBoundedSocialMediaHeightPx(0, 0.75f, 630, 1260))
        assertEquals(630, resolveBoundedSocialMediaHeightPx(1080, 0f, 630, 1260))
        assertEquals(630, resolveBoundedSocialMediaHeightPx(1080, Float.NaN, 630, 1260))
    }
}
