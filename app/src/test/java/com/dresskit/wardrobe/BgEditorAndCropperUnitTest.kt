package com.dresskit.wardrobe

import com.dresskit.wardrobe.ui.components.BgActionMode
import com.dresskit.wardrobe.ui.components.CropperLayoutSpec
import com.dresskit.wardrobe.ui.components.MaskBrushHistory
import com.dresskit.wardrobe.ui.components.PhotoZoomMath
import com.dresskit.wardrobe.ui.components.resolveBgActionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BgEditorAndCropperUnitTest {

    @Test
    fun bgButtonCycleTransitionsBetweenRemoveAndEdit() {
        // 1. Original active -> button must be "Arka Planı Kaldır" (REMOVE_BACKGROUND)
        assertEquals(
            BgActionMode.REMOVE_BACKGROUND,
            resolveBgActionMode(useOriginalPhotos = true, useCatalogPhotos = false, hasCatalogForSlot = false)
        )

        // 2. Cutout active after BG removal -> button turns into "Arka Planı Düzenle" (EDIT_BACKGROUND)
        assertEquals(
            BgActionMode.EDIT_BACKGROUND,
            resolveBgActionMode(useOriginalPhotos = false, useCatalogPhotos = false, hasCatalogForSlot = false)
        )

        // 3. User switches back to "Orijinal" -> button reverts to "Arka Planı Kaldır"
        assertEquals(
            BgActionMode.REMOVE_BACKGROUND,
            resolveBgActionMode(useOriginalPhotos = true, useCatalogPhotos = false, hasCatalogForSlot = true)
        )

        // 4. User switches to Catalog photo -> button is "Arka Planı Kaldır" (not editing cutout)
        assertEquals(
            BgActionMode.REMOVE_BACKGROUND,
            resolveBgActionMode(useOriginalPhotos = false, useCatalogPhotos = true, hasCatalogForSlot = true)
        )

        // 5. Catalog flag true but slot has no catalog -> falls back to cutout active -> EDIT_BACKGROUND
        assertEquals(
            BgActionMode.EDIT_BACKGROUND,
            resolveBgActionMode(useOriginalPhotos = false, useCatalogPhotos = true, hasCatalogForSlot = false)
        )
    }

    @Test
    fun maskBrushEraseRestoreUndoRedoAndResetWorkCorrectly() {
        val w = 40
        val h = 40
        // Auto mask: left half foreground (255), right half transparent (0)
        val autoMask = ByteArray(w * h) { idx ->
            val x = idx % w
            if (x < 20) 0xFF.toByte() else 0x00.toByte()
        }
        val engine = MaskBrushHistory(w, h, autoMask, autoMask, maxHistory = 20)
        assertFalse(engine.canUndo)
        assertFalse(engine.canRedo)
        assertEquals(255, engine.alphaAt(10, 20))
        assertEquals(0, engine.alphaAt(30, 20))

        // Stroke 1: Erase on foreground pixel (10, 20)
        engine.beginStroke()
        assertTrue(engine.paintSegment(10f, 20f, 10f, 20f, radiusPx = 5f, isErase = true))
        engine.endStroke()
        assertEquals(0, engine.alphaAt(10, 20))
        assertTrue(engine.canUndo)
        assertFalse(engine.canRedo)

        // Stroke 2: Restore on background pixel (30, 20)
        engine.beginStroke()
        assertTrue(engine.paintSegment(30f, 20f, 30f, 20f, radiusPx = 5f, isErase = false))
        engine.endStroke()
        assertEquals(255, engine.alphaAt(30, 20))
        assertEquals(2, engine.undoDepth)

        // Undo stroke 2 -> pixel (30, 20) returns to 0, (10, 20) stays 0
        assertTrue(engine.undo())
        assertEquals(0, engine.alphaAt(30, 20))
        assertEquals(0, engine.alphaAt(10, 20))
        assertTrue(engine.canRedo)

        // Redo stroke 2 -> pixel (30, 20) becomes 255 again
        assertTrue(engine.redo())
        assertEquals(255, engine.alphaAt(30, 20))
        assertFalse(engine.canRedo)

        // Reset to auto -> both (10, 20)=255 and (30, 20)=0 restored, and reset itself is undoable
        assertTrue(engine.resetToAuto())
        assertEquals(255, engine.alphaAt(10, 20))
        assertEquals(0, engine.alphaAt(30, 20))
        assertTrue(engine.undo())
        assertEquals(0, engine.alphaAt(10, 20))
        assertEquals(255, engine.alphaAt(30, 20))
    }

    @Test
    fun maskBrushHistorySupportsAtLeast15UndoRedoSteps() {
        val w = 32
        val h = 32
        val initial = ByteArray(w * h) { 0xFF.toByte() }
        val engine = MaskBrushHistory(w, h, initial, initial, maxHistory = 20)

        // Perform 18 distinct strokes at different coordinates
        for (i in 0 until 18) {
            val x = (i % 6) * 5f + 2f
            val y = (i / 6) * 9f + 4f
            engine.beginStroke()
            engine.paintSegment(x, y, x, y, radiusPx = 2f, isErase = true)
            engine.endStroke()
        }
        assertTrue("Undo depth must be >= 15", engine.undoDepth >= 15)
        assertEquals(18, engine.undoDepth)

        // Undo 15 steps and redo all 15 steps cleanly
        repeat(15) { assertTrue(engine.undo()) }
        assertEquals(15, engine.redoDepth)
        repeat(15) { assertTrue(engine.redo()) }
        assertEquals(0, engine.redoDepth)
    }

    @Test
    fun cropperBottomBarRemainsFullyVisibleAcrossDevicesAndNavModes() {
        val profiles = listOf(
            Triple(640, 24, 48), // Compact phone + 3-button nav
            Triple(740, 32, 48), // Medium phone + 3-button nav
            Triple(844, 44, 24), // Modern tall phone + gesture nav
            Triple(915, 48, 48)  // Large phone + 3-button nav
        )
        for ((screenH, statusH, navH) in profiles) {
            assertTrue(
                "Cropper bottom buttons must fit with >=16dp margin on height=$screenH nav=$navH",
                CropperLayoutSpec.isBottomActionRowFullyVisible(screenH, statusH, navH)
            )
            assertTrue(
                "Canvas must have positive height on height=$screenH",
                CropperLayoutSpec.computeAvailableCanvasHeightDp(screenH, statusH, navH) >= 360
            )
        }
        assertTrue(CropperLayoutSpec.MIN_BOTTOM_BREATHING_DP >= 16)
        assertTrue(CropperLayoutSpec.MIN_BUTTON_HEIGHT_DP >= 44)
    }

    @Test
    fun lightboxFreeZoomMathRemainsActiveWithoutVisibleButtons() {
        assertEquals(PhotoZoomMath.DOUBLE_TAP_SCALE, PhotoZoomMath.nextDoubleTapScale(1f), 0.001f)
        assertEquals(PhotoZoomMath.MIN_SCALE, PhotoZoomMath.nextDoubleTapScale(2.8f), 0.001f)
        assertEquals(PhotoZoomMath.MAX_SCALE, PhotoZoomMath.clampScale(15f), 0.001f)
        assertFalse(PhotoZoomMath.isPagerAndDismissEnabled(2.2f))
        assertTrue(PhotoZoomMath.isPagerAndDismissEnabled(1f))
    }
}
