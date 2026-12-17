package com.dresskit.wardrobe.ui.navigation

import com.dresskit.wardrobe.model.ClothingCategory
import com.dresskit.wardrobe.model.GarmentColor
import com.dresskit.wardrobe.model.Season
import com.dresskit.wardrobe.ui.theme.computeResponsiveMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WardrobeBackNavigatorTest {

    @Test
    fun backFromWishlistItemDetail_closesDetailAndPreservesWishlistState() {
        val state = WardrobeViewState(
            wishlistOnly = true,
            selectedCategory = ClothingCategory.TOP
        )
        val action = resolveAppBackAction(
            isAddingOrEditing = false,
            hasSelectedItem = true,
            hasActiveOutfitDetail = false,
            currentTab = 0,
            wardrobeState = state
        )
        assertEquals(AppBackAction.CloseItemDetail, action)
        assertTrue(state.wishlistOnly)
        assertEquals(ClothingCategory.TOP, state.selectedCategory)
    }

    @Test
    fun backFromWishlistAddEdit_closesEditorAndPreservesWishlistState() {
        val state = WardrobeViewState(wishlistOnly = true)
        val action = resolveAppBackAction(
            isAddingOrEditing = true,
            hasSelectedItem = true,
            hasActiveOutfitDetail = false,
            currentTab = 0,
            wardrobeState = state
        )
        assertEquals(AppBackAction.CloseAddEdit, action)
        assertTrue(state.wishlistOnly)
    }

    @Test
    fun backFromWishlistFilterSheet_closesSheetBeforeClearingFilters() {
        val state = WardrobeViewState(
            wishlistOnly = true,
            selectedColor = GarmentColor.BLACK,
            showFilterSheet = true
        )
        val action = resolveAppBackAction(
            isAddingOrEditing = false,
            hasSelectedItem = false,
            hasActiveOutfitDetail = false,
            currentTab = 0,
            wardrobeState = state
        )
        assertEquals(AppBackAction.CloseWardrobeFilterSheet, action)
    }

    @Test
    fun backFromWishlistSearch_closesSearchFirst() {
        val state = WardrobeViewState(
            wishlistOnly = true,
            showSearch = true,
            searchQuery = "ceket"
        )
        val action = resolveAppBackAction(
            isAddingOrEditing = false,
            hasSelectedItem = false,
            hasActiveOutfitDetail = false,
            currentTab = 0,
            wardrobeState = state
        )
        assertEquals(AppBackAction.CloseWardrobeSearch, action)
    }

    @Test
    fun backFromWishlistWithActiveSubFilters_clearsSubFiltersAndStaysInWishlist() {
        val state = WardrobeViewState(
            wishlistOnly = true,
            selectedCategory = ClothingCategory.OUTERWEAR,
            selectedSeason = Season.WINTER
        )
        val action = resolveAppBackAction(
            isAddingOrEditing = false,
            hasSelectedItem = false,
            hasActiveOutfitDetail = false,
            currentTab = 0,
            wardrobeState = state
        )
        assertEquals(AppBackAction.ClearWishlistFilters, action)

        val cleared = state.clearSubFiltersKeepingMode()
        assertTrue(cleared.wishlistOnly)
        assertNull(cleared.selectedCategory)
        assertNull(cleared.selectedSeason)
        assertFalse(cleared.hasActiveSubFilters)
    }

    @Test
    fun backFromWishlistRoot_exitsWishlistToWardrobe() {
        val state = WardrobeViewState(wishlistOnly = true)
        val action = resolveAppBackAction(
            isAddingOrEditing = false,
            hasSelectedItem = false,
            hasActiveOutfitDetail = false,
            currentTab = 0,
            wardrobeState = state
        )
        assertEquals(AppBackAction.ExitWishlistToWardrobe, action)
    }

    @Test
    fun backFromOtherTab_navigatesToWardrobeTab() {
        val action = resolveAppBackAction(
            isAddingOrEditing = false,
            hasSelectedItem = false,
            hasActiveOutfitDetail = false,
            currentTab = 2,
            wardrobeState = WardrobeViewState()
        )
        assertEquals(AppBackAction.NavigateToWardrobeTab, action)
    }

    @Test
    fun backFromWardrobeRoot_showsExitConfirm() {
        val action = resolveAppBackAction(
            isAddingOrEditing = false,
            hasSelectedItem = false,
            hasActiveOutfitDetail = false,
            currentTab = 0,
            wardrobeState = WardrobeViewState()
        )
        assertEquals(AppBackAction.ShowExitConfirm, action)
    }

    @Test
    fun responsiveMetrics_switchesToDesktopOnTabletLandscapeAndWideScreens() {
        val phonePortrait = computeResponsiveMetrics(screenWidthDp = 390, isLandscape = false)
        assertFalse(phonePortrait.isDesktopLayout)
        assertEquals(2, phonePortrait.gridColumns)

        val tabletPortrait = computeResponsiveMetrics(screenWidthDp = 768, isLandscape = false)
        assertFalse(tabletPortrait.isDesktopLayout)
        assertEquals(3, tabletPortrait.gridColumns)

        val tabletLandscape = computeResponsiveMetrics(screenWidthDp = 800, isLandscape = true)
        assertTrue(tabletLandscape.isDesktopLayout)
        assertEquals(4, tabletLandscape.gridColumns)

        val wideTablet = computeResponsiveMetrics(screenWidthDp = 1024, isLandscape = true)
        assertTrue(wideTablet.isDesktopLayout)
        assertEquals(4, wideTablet.gridColumns)
    }
}
