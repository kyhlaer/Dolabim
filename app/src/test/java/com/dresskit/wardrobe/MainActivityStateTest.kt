package com.dresskit.wardrobe

import com.dresskit.wardrobe.model.DeepLinkTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainActivityStateTest {

    @Test
    fun socialOverlayState_routesAllDeepLinkTargets() {
        val state = SocialOverlayState()

        state.handleIncomingTarget(DeepLinkTarget.SharedItem("item-123"))
        assertEquals("item-123", state.activeSharedItemId)

        state.handleIncomingTarget(DeepLinkTarget.SharedOutfit("outfit-456"))
        assertEquals("outfit-456", state.activeSharedOutfitId)

        state.handleIncomingTarget(DeepLinkTarget.UserProfile("kyhlaer", isUid = false))
        assertEquals("kyhlaer" to true, state.activeOtherProfile)

        state.handleIncomingTarget(DeepLinkTarget.UserProfile("uid-789", isUid = true))
        assertEquals("uid-789" to false, state.activeOtherProfile)

        state.handleIncomingTarget(DeepLinkTarget.SocialPost("post-1", "owner-2"))
        assertEquals("post-1" to "owner-2", state.activeSocialPostTarget)
    }

    @Test
    fun socialOverlayState_startsCleanWithZeroUnreadCounts() {
        val state = SocialOverlayState()
        assertEquals(0, state.pendingRequestsCount)
        assertEquals(0, state.unreadNotificationsCount)
        assertEquals(0, state.unreadDmCount)
        assertNull(state.activeSharedItemId)
        assertNull(state.activeSharedOutfitId)
        assertNull(state.activeOtherProfile)
        assertNull(state.activeSocialPostTarget)
    }

    @Test
    fun socialOverlayState_dismissAllClearsEveryOverlay() {
        val state = SocialOverlayState()
        state.showProfileHub = true
        state.showDiscoverDialog = true
        state.showActivityHeartDialog = true
        state.showDmInboxDialog = true
        state.activeSharedItemId = "item-123"
        state.activeSharedOutfitId = "outfit-456"
        state.activeOtherProfile = "kyhlaer" to true
        state.activeSocialPostTarget = "post-1" to "owner-2"

        state.dismissAll()

        assertEquals(false, state.showProfileHub)
        assertEquals(false, state.showDiscoverDialog)
        assertEquals(false, state.showActivityHeartDialog)
        assertEquals(false, state.showDmInboxDialog)
        assertNull(state.replyPostInDmTarget)
        assertNull(state.forwardPostInDmTarget)
        assertNull(state.sharingItemTarget)
        assertNull(state.activeSharedItemId)
        assertNull(state.sharingOutfitTarget)
        assertNull(state.activeSharedOutfitId)
        assertNull(state.activeSocialPostTarget)
        assertNull(state.activeOtherProfile)
    }
}
