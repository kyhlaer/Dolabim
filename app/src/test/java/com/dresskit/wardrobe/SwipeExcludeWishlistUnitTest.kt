package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.OutfitRecommendationEngine
import com.dresskit.wardrobe.data.PriceTrackerService
import com.dresskit.wardrobe.data.WeatherCondition
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.ClothingCategory
import com.dresskit.wardrobe.model.ClothingItem
import com.dresskit.wardrobe.model.ClothingSubCategory
import com.dresskit.wardrobe.model.GarmentColor
import com.dresskit.wardrobe.model.GenderPreference
import com.dresskit.wardrobe.model.Season
import com.dresskit.wardrobe.model.StyleTag
import com.dresskit.wardrobe.ui.components.SwipeAxis
import com.dresskit.wardrobe.ui.components.SwipeAxisLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeExcludeWishlistUnitTest {

    private fun sampleItem(
        id: String,
        name: String,
        category: ClothingCategory,
        subCategory: ClothingSubCategory,
        color: GarmentColor = GarmentColor.BLACK,
        excludeFromOutfits: Boolean = false,
        isWishlist: Boolean = false
    ) = ClothingItem(
        id = id,
        name = name,
        category = category,
        subCategory = subCategory,
        styleTag = StyleTag.CASUAL,
        seasons = listOf(Season.ALL),
        colors = listOf(color),
        photoFileNames = listOf("$id.jpg"),
        isWishlist = isWishlist,
        excludeFromOutfits = excludeFromOutfits
    )

    @Test
    fun excludedItemsNeverAppearInAnyAutomaticOutfitRecommendation() {
        val excludedTop = sampleItem(
            id = "ex_top",
            name = "Ev Tişörtü",
            category = ClothingCategory.TOP,
            subCategory = ClothingSubCategory.TSHIRT,
            color = GarmentColor.WHITE,
            excludeFromOutfits = true
        )
        val excludedBottom = sampleItem(
            id = "ex_bot",
            name = "Pijama Altı",
            category = ClothingCategory.BOTTOM,
            subCategory = ClothingSubCategory.SWEATPANTS,
            color = GarmentColor.GRAY,
            excludeFromOutfits = true
        )
        val excludedShoe = sampleItem(
            id = "ex_shoe",
            name = "Ev Terliği",
            category = ClothingCategory.SHOES,
            subCategory = ClothingSubCategory.SLIPPER,
            color = GarmentColor.BEIGE,
            excludeFromOutfits = true
        )
        val items = listOf(
            excludedTop,
            excludedBottom,
            excludedShoe,
            sampleItem("ok_top1", "Siyah Tişört", ClothingCategory.TOP, ClothingSubCategory.TSHIRT, GarmentColor.BLACK),
            sampleItem("ok_top2", "Beyaz Gömlek", ClothingCategory.TOP, ClothingSubCategory.SHIRT, GarmentColor.WHITE),
            sampleItem("ok_bot1", "Lacivert Jean", ClothingCategory.BOTTOM, ClothingSubCategory.JEANS, GarmentColor.NAVY),
            sampleItem("ok_shoe1", "Beyaz Sneaker", ClothingCategory.SHOES, ClothingSubCategory.SNEAKER, GarmentColor.WHITE)
        )
        val excludedIds = setOf(excludedTop.id, excludedBottom.id, excludedShoe.id)

        // 1. Daily / weather outfit suggestions
        for (cond in WeatherCondition.entries) {
            val suggestions = OutfitRecommendationEngine.suggestOutfits(
                items = items,
                weather = cond,
                targetDayLabel = "Bugün",
                recentSignatures = mutableListOf(),
                lastUsedPrimaryIds = mutableSetOf(),
                count = 4,
                lang = AppLanguage.TR,
                genderPref = GenderPreference.UNISEX
            )
            assertTrue("Should generate suggestions from non-excluded items for $cond", suggestions.isNotEmpty())
            suggestions.forEach { s ->
                assertTrue(
                    "Excluded item leaked into suggestOutfits ($cond)",
                    s.items.none { it.id in excludedIds }
                )
            }
        }

        // 2. Mood outfit suggestions across all moods
        for (mood in OutfitRecommendationEngine.OutfitMood.entries) {
            val moodPick = OutfitRecommendationEngine.suggestMoodOutfit(
                items = items,
                mood = mood,
                weather = WeatherCondition.COOL,
                lang = AppLanguage.TR,
                genderPref = GenderPreference.UNISEX
            )
            assertNotNull("Should generate mood outfit for $mood", moodPick)
            assertTrue(
                "Excluded item leaked into suggestMoodOutfit ($mood)",
                moodPick!!.items.none { it.id in excludedIds }
            )
        }

        // 3. Smart travel packing plan
        val forecasts = OutfitRecommendationEngine.generateFallbackWeeklyForecast(AppLanguage.TR)
        val travel = OutfitRecommendationEngine.generateTravelPlan(
            items = items,
            destinationLabel = "İzmir",
            forecasts = forecasts,
            tripDays = 4,
            lang = AppLanguage.TR
        )
        assertTrue(travel.dayPlans.isNotEmpty())
        assertTrue(travel.packingChecklist.none { it.id in excludedIds })
        travel.dayPlans.forEach { dp ->
            assertTrue(dp.outfit.items.none { it.id in excludedIds })
        }
    }

    @Test
    fun whenAllOrAlmostAllItemsExcludedAutomaticSuggestionsReturnEmpty() {
        val items = listOf(
            sampleItem("a", "Excluded Top", ClothingCategory.TOP, ClothingSubCategory.TSHIRT, excludeFromOutfits = true),
            sampleItem("b", "Excluded Bottom", ClothingCategory.BOTTOM, ClothingSubCategory.JEANS, excludeFromOutfits = true),
            sampleItem("c", "Only Eligible Top", ClothingCategory.TOP, ClothingSubCategory.SHIRT, excludeFromOutfits = false)
        )

        val daily = OutfitRecommendationEngine.suggestOutfits(
            items = items,
            weather = WeatherCondition.WARM,
            targetDayLabel = "Bugün",
            recentSignatures = mutableListOf(),
            lastUsedPrimaryIds = mutableSetOf()
        )
        assertTrue(daily.isEmpty())

        val mood = OutfitRecommendationEngine.suggestMoodOutfit(
            items = items,
            mood = OutfitRecommendationEngine.OutfitMood.CHILL
        )
        assertNull(mood)

        val travel = OutfitRecommendationEngine.generateTravelPlan(
            items = items,
            destinationLabel = "Ankara",
            forecasts = OutfitRecommendationEngine.generateFallbackWeeklyForecast(AppLanguage.TR),
            tripDays = 3
        )
        assertTrue(travel.dayPlans.isEmpty())
        assertTrue(travel.packingChecklist.isEmpty())
    }

    @Test
    fun wishlistPriceDropPartialRiseAndFullDiscountEnd() {
        val baseItem = ClothingItem(
            id = "wish_1",
            name = "Bomber Mont",
            category = ClothingCategory.OUTERWEAR,
            subCategory = ClothingSubCategory.COAT,
            seasons = listOf(Season.WINTER),
            colors = listOf(GarmentColor.BLACK),
            photoFileNames = listOf("coat.jpg"),
            isWishlist = true,
            priceText = "1.000 TL",
            productUrl = "https://example.com/coat",
            lastCheckedPrice = 1000.0,
            previousPrice = 0.0,
            priceDropped = false
        )

        // Step 1: Drop from 1000 -> 700 (30% off)
        val step1 = PriceTrackerService.applyFetchedPriceToItem(baseItem, 700.0, nowMs = 1_000L)
        assertTrue(step1.dropped)
        assertFalse(step1.priceIncreased)
        assertFalse(step1.discountEnded)
        assertTrue(step1.updatedItem.priceDropped)
        assertEquals(700.0, step1.updatedItem.lastCheckedPrice, 0.01)
        assertEquals(1000.0, step1.updatedItem.previousPrice, 0.01)
        assertEquals(30, step1.discountPercent)
        assertEquals(1, step1.updatedItem.priceHistory.size)
        assertEquals(700.0, step1.updatedItem.priceHistory.last().price, 0.01)

        // Step 2: Partial rise 700 -> 850 (still discounted vs original 1000 -> 15% off)
        val step2 = PriceTrackerService.applyFetchedPriceToItem(step1.updatedItem, 850.0, nowMs = 2_000L)
        assertFalse(step2.dropped)
        assertTrue(step2.priceIncreased)
        assertFalse(step2.discountEnded)
        assertTrue(step2.updatedItem.priceDropped)
        assertEquals(850.0, step2.updatedItem.lastCheckedPrice, 0.01)
        assertEquals(1000.0, step2.updatedItem.previousPrice, 0.01)
        assertEquals(15, step2.discountPercent)
        assertEquals(2, step2.updatedItem.priceHistory.size)
        assertEquals(850.0, step2.updatedItem.priceHistory.last().price, 0.01)

        // Step 3: Full return to original 850 -> 1000 (discount completely ended!)
        val step3 = PriceTrackerService.applyFetchedPriceToItem(step2.updatedItem, 1000.0, nowMs = 3_000L)
        assertFalse(step3.dropped)
        assertTrue(step3.priceIncreased)
        assertTrue(step3.discountEnded)
        assertFalse(step3.updatedItem.priceDropped)
        assertEquals(1000.0, step3.updatedItem.lastCheckedPrice, 0.01)
        assertEquals(0.0, step3.updatedItem.previousPrice, 0.01)
        assertEquals(0, step3.discountPercent)
        assertEquals(3, step3.updatedItem.priceHistory.size)
        assertEquals(1000.0, step3.updatedItem.priceHistory.last().price, 0.01)

        // Step 4: Jump above original from discounted state (700 -> 1250)
        val step4 = PriceTrackerService.applyFetchedPriceToItem(step1.updatedItem, 1250.0, nowMs = 4_000L)
        assertFalse(step4.dropped)
        assertTrue(step4.priceIncreased)
        assertTrue(step4.discountEnded)
        assertFalse(step4.updatedItem.priceDropped)
        assertEquals(1250.0, step4.updatedItem.lastCheckedPrice, 0.01)
        assertEquals(0.0, step4.updatedItem.previousPrice, 0.01)
        assertEquals("1.250 TL", step4.updatedItem.priceText)
        assertEquals(0, step4.discountPercent)
    }

    @Test
    fun wishlistAutoCheckIntervalsMatchSpecification() {
        assertTrue(
            "Periodic interval should be within 3-4 hours",
            PriceTrackerService.PERIODIC_CHECK_INTERVAL_HOURS in 3L..4L
        )
        assertTrue(
            "Foreground cooldown should be within 30-60 minutes",
            PriceTrackerService.FOREGROUND_AUTO_CHECK_COOLDOWN_MS in (30L * 60_000L)..(60L * 60_000L)
        )
    }

    @Test
    fun swipeAxisLockProtectsVerticalScrollAndCommitsClearHorizontalSwipes() {
        assertEquals(1.75f, SwipeAxisLock.HORIZONTAL_TO_VERTICAL_RATIO, 0.001f)
        assertEquals(18f, SwipeAxisLock.MIN_HORIZONTAL_THRESHOLD_DP, 0.001f)
        assertEquals(10f, SwipeAxisLock.VERTICAL_LOCK_THRESHOLD_DP, 0.001f)
        assertTrue(SwipeAxisLock.PAGER_SNAP_POSITIONAL_THRESHOLD in 0.28f..0.32f)
        assertTrue(SwipeAxisLock.MIN_FLING_VELOCITY_DP_PER_SEC in 420f..500f)

        val minHoriz = SwipeAxisLock.MIN_HORIZONTAL_THRESHOLD_DP
        val vertLock = SwipeAxisLock.VERTICAL_LOCK_THRESHOLD_DP

        // Vertical lead (|dy| > 10 and |dy| >= |dx|) locks to VERTICAL immediately
        assertEquals(
            SwipeAxis.VERTICAL,
            SwipeAxisLock.resolveAxis(totalDx = 4f, totalDy = 11f, minHorizontalPx = minHoriz, verticalSlopPx = vertLock)
        )
        assertEquals(
            SwipeAxis.VERTICAL,
            SwipeAxisLock.resolveAxis(totalDx = 11f, totalDy = 11f, minHorizontalPx = minHoriz, verticalSlopPx = vertLock)
        )

        // Steep diagonal drag (dx=24, dy=15 -> ratio 1.6 <= 1.75) locks to VERTICAL and does not commit horizontal
        assertEquals(
            SwipeAxis.VERTICAL,
            SwipeAxisLock.resolveAxis(totalDx = 24f, totalDy = 15f, minHorizontalPx = minHoriz, verticalSlopPx = vertLock)
        )
        assertFalse(SwipeAxisLock.shouldCommitHorizontalSwipe(totalDx = 24f, totalDy = 15f, minHorizontalPx = minHoriz))

        // Small horizontal slip below 18dp threshold stays UNDECIDED
        assertEquals(
            SwipeAxis.UNDECIDED,
            SwipeAxisLock.resolveAxis(totalDx = 14f, totalDy = 4f, minHorizontalPx = minHoriz, verticalSlopPx = vertLock)
        )
        assertFalse(SwipeAxisLock.shouldCommitHorizontalSwipe(totalDx = 14f, totalDy = 4f, minHorizontalPx = minHoriz))

        // Natural thumb horizontal swipe (dx=-24, dy=11 -> |dx| >= 18 and ratio 2.18 > 1.75) locks to HORIZONTAL and commits
        assertEquals(
            SwipeAxis.HORIZONTAL,
            SwipeAxisLock.resolveAxis(totalDx = -24f, totalDy = 11f, minHorizontalPx = minHoriz, verticalSlopPx = vertLock)
        )
        assertTrue(SwipeAxisLock.shouldCommitHorizontalSwipe(totalDx = -24f, totalDy = 11f, minHorizontalPx = minHoriz))
    }
}
