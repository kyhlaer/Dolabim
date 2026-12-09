package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.SocialFeedService
import com.dresskit.wardrobe.data.SocialProfileService
import com.dresskit.wardrobe.model.SavedPostRef
import com.dresskit.wardrobe.model.SocialPostData
import com.dresskit.wardrobe.ui.components.PhotoZoomMath
import com.dresskit.wardrobe.ui.components.SwipeAxis
import com.dresskit.wardrobe.ui.components.SwipeAxisLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialUxAndBookmarksUnitTest {

    // (a) Balanced horizontal swipe axis lock tests
    @Test
    fun hardenedSwipeAxisLockBlocksDiagonalAndVerticalEarly() {
        assertEquals(18f, SwipeAxisLock.MIN_HORIZONTAL_THRESHOLD_DP, 0.001f)
        assertEquals(1.75f, SwipeAxisLock.HORIZONTAL_TO_VERTICAL_RATIO, 0.001f)
        assertEquals(10f, SwipeAxisLock.VERTICAL_LOCK_THRESHOLD_DP, 0.001f)
        assertTrue(SwipeAxisLock.PAGER_SNAP_POSITIONAL_THRESHOLD in 0.28f..0.32f)
        assertTrue(SwipeAxisLock.MIN_FLING_VELOCITY_DP_PER_SEC in 420f..500f)

        val minHoriz = SwipeAxisLock.MIN_HORIZONTAL_THRESHOLD_DP
        val vertLock = SwipeAxisLock.VERTICAL_LOCK_THRESHOLD_DP

        // Vertical lead (|dy| > 10dp and |dy| >= |dx|) locks vertical before horizontal can activate
        assertEquals(
            SwipeAxis.VERTICAL,
            SwipeAxisLock.resolveAxis(totalDx = 9f, totalDy = 11f, minHorizontalPx = minHoriz, verticalSlopPx = vertLock)
        )

        // Diagonal drag at exact boundary (|dx| == |dy| * 1.75) locks vertical
        assertEquals(
            SwipeAxis.VERTICAL,
            SwipeAxisLock.resolveAxis(totalDx = 35f, totalDy = 20f, minHorizontalPx = minHoriz, verticalSlopPx = vertLock)
        )
        assertFalse(SwipeAxisLock.shouldCommitHorizontalSwipe(totalDx = 35f, totalDy = 20f, minHorizontalPx = minHoriz))

        // Deliberate natural horizontal drag commits fluidly
        assertEquals(
            SwipeAxis.HORIZONTAL,
            SwipeAxisLock.resolveAxis(totalDx = 24f, totalDy = 10f, minHorizontalPx = minHoriz, verticalSlopPx = vertLock)
        )
        assertTrue(SwipeAxisLock.shouldCommitHorizontalSwipe(totalDx = 24f, totalDy = 10f, minHorizontalPx = minHoriz))
    }

    // (b) High-resolution post & avatar compression budget tests
    @Test
    fun postPhotoAndAvatarBudgetsStayStrictlyWithinFirestoreLimits() {
        // 1-2 photo post budget: high res (1280..1440px), <= 210,000 chars (Firestore rule max 220,000)
        val (side1, maxChars1) = SocialFeedService.postPhotoBudgetForCount(1)
        assertTrue("1-photo side should be 1280..1440", side1 in 1280..1440)
        assertTrue("1-photo budget should be <= 210,000", maxChars1 <= 210_000)

        // 3-4 photo post budget: 1080..1200px, total 4 photos < 850,000 chars (safely under 1 MiB doc limit)
        val (side4, maxChars4) = SocialFeedService.postPhotoBudgetForCount(4)
        assertTrue("4-photo side should be 1080..1200", side4 in 1080..1200)
        assertTrue("4-photo per-photo budget should be <= 210,000", maxChars4 <= 210_000)
        assertTrue("4-photo combined total must be < 850,000 chars", maxChars4 * 4 < 850_000)

        // Profile avatar & thumb budgets (Firestore rules: 75,000 & 40,000)
        assertTrue("Full avatar side should be >= 480", SocialProfileService.AVATAR_FULL_SIZE >= 480)
        assertTrue("Full avatar max chars should be <= 72,000", SocialProfileService.AVATAR_FULL_MAX_CHARS <= 72_000)
        assertTrue("Thumb avatar side should be >= 240", SocialProfileService.AVATAR_THUMB_SIZE >= 240)
        assertTrue("Thumb avatar max chars should be <= 39,000", SocialProfileService.AVATAR_THUMB_MAX_CHARS <= 39_000)

        // Simulate smart quality encoder on a high-detail 4000x3000 photo for 1 photo & 4 photos
        fun fakeEncode(w: Int, h: Int, q: Int): String {
            val estimatedChars = ((w.toLong() * h.toLong() * q.toLong()) / 420L).toInt().coerceAtLeast(1000)
            return "data:image/jpeg;base64," + "A".repeat(estimatedChars)
        }

        val singleEncoded = SocialFeedService.encodeWithSmartQualityBudget(
            initialWidth = 4000,
            initialHeight = 3000,
            maxSide = side1,
            maxChars = maxChars1,
            encodeAttempt = ::fakeEncode
        )
        assertNotNull(singleEncoded)
        assertTrue("Encoded single post photo <= 210,000 chars", singleEncoded!!.length <= 210_000)

        val quadEncoded = (1..4).map {
            SocialFeedService.encodeWithSmartQualityBudget(
                initialWidth = 4000,
                initialHeight = 3000,
                maxSide = side4,
                maxChars = maxChars4,
                encodeAttempt = ::fakeEncode
            )!!
        }
        assertTrue("Every photo in 4-photo post <= 210,000 chars", quadEncoded.all { it.length <= 210_000 })
        assertTrue("4-photo total length < 850,000 chars", quadEncoded.sumOf { it.length } < 850_000)

        val avatarEncoded = SocialFeedService.encodeWithSmartQualityBudget(
            initialWidth = 512,
            initialHeight = 512,
            maxSide = SocialProfileService.AVATAR_FULL_SIZE,
            maxChars = SocialProfileService.AVATAR_FULL_MAX_CHARS,
            minSide = 256,
            encodeAttempt = ::fakeEncode
        )
        assertNotNull(avatarEncoded)
        assertTrue("Encoded avatar <= 72,000 chars", avatarEncoded!!.length <= 72_000)
    }

    // (c) Zoom & pan boundary calculation tests
    @Test
    fun photoZoomMathClampsScaleAndPanWithinBounds() {
        assertEquals(1f, PhotoZoomMath.clampScale(0.2f), 0.001f)
        assertEquals(8f, PhotoZoomMath.clampScale(15f), 0.001f)
        assertEquals(3.5f, PhotoZoomMath.clampScale(3.5f), 0.001f)
        assertEquals(1f, PhotoZoomMath.clampScale(Float.NaN), 0.001f)

        // At 1x zoom, pan is strictly (0, 0) and pager/dismiss is enabled
        val (x1, y1) = PhotoZoomMath.clampOffset(120f, -90f, 400f, 800f, 1f)
        assertEquals(0f, x1, 0.001f)
        assertEquals(0f, y1, 0.001f)
        assertTrue(PhotoZoomMath.isPagerAndDismissEnabled(1f))

        // At 3x zoom on 400x800 viewport: maxX = 400*(3-1)/2 = 400, maxY = 800*(3-1)/2 = 800
        val (x3, y3) = PhotoZoomMath.clampOffset(550f, -950f, 400f, 800f, 3f)
        assertEquals(400f, x3, 0.001f)
        assertEquals(-800f, y3, 0.001f)
        assertFalse(PhotoZoomMath.isPagerAndDismissEnabled(3f))

        // Double tap toggles 1x <-> 2.8x
        assertEquals(2.8f, PhotoZoomMath.nextDoubleTapScale(1f), 0.001f)
        assertEquals(1f, PhotoZoomMath.nextDoubleTapScale(2.8f), 0.001f)
        assertEquals(1f, PhotoZoomMath.nextDoubleTapScale(5.5f), 0.001f)
    }

    // (d) Post bookmarking, unbookmarking, descending savedAtMs sorting, and deleted post resilience
    @Test
    fun savedPostsToggleSortSerializeAndHandleDeletedPostsCleanly() {
        val empty = emptyList<SavedPostRef>()
        val (step1, saved1) = SocialFeedService.toggleSavedPostInList(
            current = empty,
            postId = "p_alpha12345",
            ownerUid = "user_a",
            isPrivate = false,
            nowMs = 1_000L
        )
        assertTrue(saved1)
        assertEquals(1, step1.size)

        val (step2, saved2) = SocialFeedService.toggleSavedPostInList(
            current = step1,
            postId = "p_bravo67890",
            ownerUid = "user_b",
            isPrivate = true,
            nowMs = 3_000L
        )
        assertTrue(saved2)
        val (step3, saved3) = SocialFeedService.toggleSavedPostInList(
            current = step2,
            postId = "p_charlie111",
            ownerUid = "user_c",
            isPrivate = false,
            nowMs = 2_000L
        )
        assertTrue(saved3)

        // Most recently saved must come first (3000 -> 2000 -> 1000)
        assertEquals(listOf("p_bravo67890", "p_charlie111", "p_alpha12345"), step3.map { it.postId })

        // JSON backup roundtrip preserves order and fields
        val json = SocialFeedService.serializeSavedPostRefsToString(step3)
        val parsed = SocialFeedService.parseSavedPostRefsJson(json)
        assertEquals(step3, parsed)

        // Deleted/inaccessible post (mapped to null) is cleanly skipped & reported as stale without crashing
        fun fakePost(id: String) = SocialPostData(
            postId = id,
            ownerUid = "uid_$id",
            ownerUsername = "user_$id",
            ownerDisplayName = "User $id",
            ownerAvatar = "",
            postKind = "outfit",
            caption = "Caption $id",
            mediaType = "text",
            photos = emptyList(),
            posterBase64 = "",
            chunkCount = 0,
            videoMime = "",
            videoDurationSec = 0,
            attachedItemName = "",
            attachedCategory = "",
            attachedPriceText = "",
            attachedProductUrl = "",
            createdAtMs = 1_700_000_000_000L,
            editedAtMs = 0L
        )

        val resolvedMap = mapOf(
            "p_bravo67890" to fakePost("p_bravo67890"),
            "p_charlie111" to null, // deleted on server
            "p_alpha12345" to fakePost("p_alpha12345")
        )
        val (orderedPosts, staleIds) = SocialFeedService.orderAndFilterSavedPosts(parsed, resolvedMap)
        assertEquals(listOf("p_bravo67890", "p_alpha12345"), orderedPosts.map { it.postId })
        assertEquals(listOf("p_charlie111"), staleIds)

        // Unsaving removes post immediately
        val (afterUnsave, savedAfter) = SocialFeedService.toggleSavedPostInList(
            current = step3,
            postId = "p_bravo67890",
            ownerUid = "user_b",
            isPrivate = true,
            nowMs = 4_000L
        )
        assertFalse(savedAfter)
        assertEquals(listOf("p_charlie111", "p_alpha12345"), afterUnsave.map { it.postId })
    }
}
