package com.dresskit.wardrobe.ui.navigation

import com.dresskit.wardrobe.model.ClothingCategory
import com.dresskit.wardrobe.model.ClothingSubCategory
import com.dresskit.wardrobe.model.GarmentColor
import com.dresskit.wardrobe.model.Season
import com.dresskit.wardrobe.model.StyleTag

data class WardrobeViewState(
    val wishlistOnly: Boolean = false,
    val onSaleOnly: Boolean = false,
    val favoritesOnly: Boolean = false,
    val selectedCategory: ClothingCategory? = null,
    val selectedSubCategory: ClothingSubCategory? = null,
    val selectedColor: GarmentColor? = null,
    val selectedSeason: Season? = null,
    val selectedStyle: StyleTag? = null,
    val showSearch: Boolean = false,
    val searchQuery: String = "",
    val showFilterSheet: Boolean = false
) {
    val hasActiveSubFilters: Boolean
        get() = selectedCategory != null ||
            selectedSubCategory != null ||
            selectedColor != null ||
            selectedSeason != null ||
            selectedStyle != null ||
            favoritesOnly ||
            onSaleOnly

    fun clearSubFiltersKeepingMode(): WardrobeViewState = copy(
        favoritesOnly = false,
        onSaleOnly = false,
        selectedCategory = null,
        selectedSubCategory = null,
        selectedColor = null,
        selectedSeason = null,
        selectedStyle = null,
        showFilterSheet = false
    )
}

sealed interface AppBackAction {
    data object CloseAddEdit : AppBackAction
    data object CloseItemDetail : AppBackAction
    data object CloseOutfitDetail : AppBackAction
    data object CloseWardrobeFilterSheet : AppBackAction
    data object CloseWardrobeSearch : AppBackAction
    data object ClearWishlistFilters : AppBackAction
    data object ExitWishlistToWardrobe : AppBackAction
    data object NavigateToWardrobeTab : AppBackAction
    data object ShowExitConfirm : AppBackAction
}

fun resolveAppBackAction(
    isAddingOrEditing: Boolean,
    hasSelectedItem: Boolean,
    hasActiveOutfitDetail: Boolean,
    currentTab: Int,
    wardrobeState: WardrobeViewState
): AppBackAction = when {
    isAddingOrEditing -> AppBackAction.CloseAddEdit
    hasSelectedItem -> AppBackAction.CloseItemDetail
    hasActiveOutfitDetail -> AppBackAction.CloseOutfitDetail
    currentTab == 0 && wardrobeState.showFilterSheet -> AppBackAction.CloseWardrobeFilterSheet
    currentTab == 0 && wardrobeState.showSearch -> AppBackAction.CloseWardrobeSearch
    currentTab == 0 && wardrobeState.wishlistOnly && wardrobeState.hasActiveSubFilters -> AppBackAction.ClearWishlistFilters
    currentTab == 0 && wardrobeState.wishlistOnly -> AppBackAction.ExitWishlistToWardrobe
    currentTab != 0 -> AppBackAction.NavigateToWardrobeTab
    else -> AppBackAction.ShowExitConfirm
}
