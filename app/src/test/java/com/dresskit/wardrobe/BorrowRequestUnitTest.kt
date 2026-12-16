package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.BorrowRequestService
import com.dresskit.wardrobe.data.DirectMessageService
import com.dresskit.wardrobe.data.SocialFeedService
import com.dresskit.wardrobe.data.SocialProfileService
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.BorrowDurationPreset
import com.dresskit.wardrobe.model.BorrowEligibility
import com.dresskit.wardrobe.model.BorrowRequestData
import com.dresskit.wardrobe.model.BorrowStatus
import com.dresskit.wardrobe.model.DmConversation
import com.dresskit.wardrobe.model.FollowRelation
import com.dresskit.wardrobe.model.PublicProfileHeader
import com.dresskit.wardrobe.model.SocialNotificationData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BorrowRequestUnitTest {

    private fun sampleRequest(
        status: String = BorrowStatus.PENDING,
        respondedAtMs: Long = 0L,
        durationLabel: String = "Hafta Sonu",
        note: String = "Cumartesi akşamı giymek için ödünç alabilir miyim?"
    ) = BorrowRequestData(
        reqId = "brw_1770000001000_a1b2c3d4",
        requesterUid = "uid_ayse",
        requesterUsername = "ayse_k",
        requesterDisplayName = "Ayşe Kaya",
        requesterAvatar = "data:image/jpeg;base64,/9j/4AAQSkZJRg==",
        ownerUid = "uid_mert",
        ownerUsername = "mert_d",
        ownerDisplayName = "Mert Demir",
        itemId = "favorites_item_42",
        itemName = "Bej Trençkot",
        itemThumb = "data:image/jpeg;base64,/9j/4AAQSkZJRg==",
        durationLabel = durationLabel,
        note = note,
        status = status,
        createdAtMs = 1_770_000_001_000L,
        respondedAtMs = respondedAtMs,
        updatedAtMs = if (respondedAtMs > 0L) respondedAtMs else 1_770_000_001_000L
    )

    @Test
    fun mutualFriendshipAndEligibilityRules_enforceEveryConstraint() {
        // Own profile -> HiddenSelf
        assertEquals(
            BorrowEligibility.HiddenSelf,
            BorrowRequestService.evaluateBorrowEligibility(
                viewerUid = "uid_mert",
                ownerUid = "uid_mert",
                itemSection = "favorites",
                myFollowStatus = "accepted",
                ownerFollowsMeStatus = "accepted"
            )
        )

        // Blocked by me or against me -> HiddenBlocked
        assertEquals(
            BorrowEligibility.HiddenBlocked,
            BorrowRequestService.evaluateBorrowEligibility(
                viewerUid = "uid_ayse",
                ownerUid = "uid_mert",
                itemSection = "favorites",
                myFollowStatus = "accepted",
                ownerFollowsMeStatus = "accepted",
                isBlockedByMe = true
            )
        )
        assertEquals(
            BorrowEligibility.HiddenBlocked,
            BorrowRequestService.evaluateBorrowEligibility(
                viewerUid = "uid_ayse",
                ownerUid = "uid_mert",
                itemSection = "selected",
                myFollowStatus = "accepted",
                ownerFollowsMeStatus = "accepted",
                hasBlockedMe = true
            )
        )

        // Wishlist item -> WishlistItem (no borrow request allowed)
        assertEquals(
            BorrowEligibility.WishlistItem,
            BorrowRequestService.evaluateBorrowEligibility(
                viewerUid = "uid_ayse",
                ownerUid = "uid_mert",
                itemSection = "wishlist",
                myFollowStatus = "accepted",
                ownerFollowsMeStatus = "accepted"
            )
        )

        // No follow -> NotMutualFriend
        assertTrue(
            BorrowRequestService.evaluateBorrowEligibility(
                viewerUid = "uid_ayse",
                ownerUid = "uid_mert",
                itemSection = "favorites",
                myFollowStatus = null,
                ownerFollowsMeStatus = null
            ) is BorrowEligibility.NotMutualFriend
        )

        // One-way follow (viewer follows owner only) -> NotMutualFriend
        val oneWayOut = BorrowRequestService.evaluateBorrowEligibility(
            viewerUid = "uid_ayse",
            ownerUid = "uid_mert",
            itemSection = "selected",
            myFollowStatus = "accepted",
            ownerFollowsMeStatus = null
        )
        assertTrue(oneWayOut is BorrowEligibility.NotMutualFriend)
        assertEquals("accepted", (oneWayOut as BorrowEligibility.NotMutualFriend).myFollowStatus)
        assertNull(oneWayOut.ownerFollowsMeStatus)

        // One-way follow (owner follows viewer only) -> NotMutualFriend (Follow Back)
        val oneWayIn = BorrowRequestService.evaluateBorrowEligibility(
            viewerUid = "uid_ayse",
            ownerUid = "uid_mert",
            itemSection = "custom",
            myFollowStatus = null,
            ownerFollowsMeStatus = "accepted"
        )
        assertTrue(oneWayIn is BorrowEligibility.NotMutualFriend)
        assertNull((oneWayIn as BorrowEligibility.NotMutualFriend).myFollowStatus)
        assertEquals("accepted", oneWayIn.ownerFollowsMeStatus)

        // Pending follow -> NotMutualFriend
        val pendingRel = BorrowRequestService.evaluateBorrowEligibility(
            viewerUid = "uid_ayse",
            ownerUid = "uid_mert",
            itemSection = "favorites",
            myFollowStatus = "pending",
            ownerFollowsMeStatus = "accepted"
        )
        assertTrue(pendingRel is BorrowEligibility.NotMutualFriend)
        assertEquals("pending", (pendingRel as BorrowEligibility.NotMutualFriend).myFollowStatus)

        // Mutual accepted friends + owned sections -> CanRequest
        for (sec in listOf("favorites", "selected", "custom")) {
            assertEquals(
                BorrowEligibility.CanRequest,
                BorrowRequestService.evaluateBorrowEligibility(
                    viewerUid = "uid_ayse",
                    ownerUid = "uid_mert",
                    itemSection = sec,
                    myFollowStatus = "accepted",
                    ownerFollowsMeStatus = "accepted"
                )
            )
        }

        // Active pending & active accepted states
        val pendingReq = sampleRequest(status = BorrowStatus.PENDING)
        val eligPending = BorrowRequestService.evaluateBorrowEligibility(
            viewerUid = "uid_ayse",
            ownerUid = "uid_mert",
            itemSection = "favorites",
            myFollowStatus = "accepted",
            ownerFollowsMeStatus = "accepted",
            activeRequest = pendingReq
        )
        assertTrue(eligPending is BorrowEligibility.ActivePending)
        assertEquals(pendingReq.reqId, (eligPending as BorrowEligibility.ActivePending).request.reqId)

        val acceptedReq = sampleRequest(status = BorrowStatus.ACCEPTED, respondedAtMs = 1_770_000_005_000L)
        val eligAccepted = BorrowRequestService.evaluateBorrowEligibility(
            viewerUid = "uid_ayse",
            ownerUid = "uid_mert",
            itemSection = "favorites",
            myFollowStatus = "accepted",
            ownerFollowsMeStatus = "accepted",
            activeRequest = acceptedReq
        )
        assertTrue(eligAccepted is BorrowEligibility.ActiveAccepted)
    }

    @Test
    fun firestoreSchema_serializesExact17Fields_andRoundTripsCleanly() {
        val req = sampleRequest(status = BorrowStatus.PENDING, respondedAtMs = 0L)
        val generatedId = BorrowRequestService.generateReqId(1_770_000_001_000L, "abcd1234")
        assertTrue(BorrowRequestService.isValidReqId(generatedId))
        assertTrue(generatedId.startsWith("brw_"))
        assertFalse(BorrowRequestService.isValidReqId("short"))
        assertFalse(BorrowRequestService.isValidReqId("bad id with spaces!"))

        // Exact 17 fields check (no missing, no extra)
        val fieldMap = BorrowRequestService.toFieldMap(req)
        assertEquals(17, fieldMap.size)
        assertEquals(BorrowRequestService.EXACT_FIELD_NAMES, fieldMap.keys)
        assertEquals(0L, fieldMap["respondedAtMs"])
        assertEquals("pending", fieldMap["status"])

        // Round-trip parsing via parseFieldMap
        val stringFields = fieldMap.filterValues { it is String }.mapValues { it.value.toString() }
        val longFields = fieldMap.filterValues { it is Long }.mapValues { it.value as Long }
        val parsed = BorrowRequestService.parseFieldMap(
            docName = "projects/dolabim-stats/databases/(default)/documents/borrow_requests/${req.reqId}",
            stringFields = stringFields,
            longFields = longFields
        )
        assertNotNull(parsed)
        assertEquals(req, parsed)

        // Unsafe / oversized itemThumb stripped to ""
        val badThumbReq = req.copy(itemThumb = "javascript:alert(1)", requesterAvatar = "not-an-image")
        val sanitized = BorrowRequestService.toFieldMap(badThumbReq)
        assertEquals("", sanitized["itemThumb"])
        assertEquals("", sanitized["requesterAvatar"])
    }

    @Test
    fun statusTransitions_enforceOwnerRequesterRoles_andDoubleResponseProtection() {
        // Owner can accept or decline pending
        assertTrue(BorrowRequestService.canTransitionStatus("pending", "accepted", "uid_mert", "uid_ayse", "uid_mert"))
        assertTrue(BorrowRequestService.canTransitionStatus("pending", "declined", "uid_mert", "uid_ayse", "uid_mert"))
        // Requester CANNOT accept or decline pending
        assertFalse(BorrowRequestService.canTransitionStatus("pending", "accepted", "uid_ayse", "uid_ayse", "uid_mert"))
        assertFalse(BorrowRequestService.canTransitionStatus("pending", "declined", "uid_ayse", "uid_ayse", "uid_mert"))

        // Requester can cancel pending; owner CANNOT cancel pending
        assertTrue(BorrowRequestService.canTransitionStatus("pending", "cancelled", "uid_ayse", "uid_ayse", "uid_mert"))
        assertFalse(BorrowRequestService.canTransitionStatus("pending", "cancelled", "uid_mert", "uid_ayse", "uid_mert"))

        // Owner can mark accepted -> returned; requester CANNOT
        assertTrue(BorrowRequestService.canTransitionStatus("accepted", "returned", "uid_mert", "uid_ayse", "uid_mert"))
        assertFalse(BorrowRequestService.canTransitionStatus("accepted", "returned", "uid_ayse", "uid_ayse", "uid_mert"))

        // Double-response protection: already responded / cancelled / returned cannot re-transition
        assertFalse(BorrowRequestService.canTransitionStatus("accepted", "declined", "uid_mert", "uid_ayse", "uid_mert"))
        assertFalse(BorrowRequestService.canTransitionStatus("accepted", "accepted", "uid_mert", "uid_ayse", "uid_mert"))
        assertFalse(BorrowRequestService.canTransitionStatus("declined", "accepted", "uid_mert", "uid_ayse", "uid_mert"))
        assertFalse(BorrowRequestService.canTransitionStatus("cancelled", "accepted", "uid_mert", "uid_ayse", "uid_mert"))
        assertFalse(BorrowRequestService.canTransitionStatus("returned", "accepted", "uid_mert", "uid_ayse", "uid_mert"))
        assertFalse(BorrowRequestService.canTransitionStatus("pending", "returned", "uid_mert", "uid_ayse", "uid_mert"))
    }

    @Test
    fun notificationAndDmCardPayloads_matchExactCrossPlatformSchema() {
        val req = sampleRequest(durationLabel = "Hafta Sonu", note = "Cuma akşamı için")

        // Notifications
        val reqNotif = BorrowRequestService.buildNotificationPayload("borrow_request", req)
        assertEquals("borrow_request", reqNotif.type)
        assertEquals(req.reqId, reqNotif.postId)
        assertEquals(req.ownerUid, reqNotif.postOwnerUid)
        assertTrue(reqNotif.previewText.length <= 160)
        assertEquals("Bej Trençkot", BorrowRequestService.extractItemNameFromPreview(reqNotif.previewText))

        val accNotif = BorrowRequestService.buildNotificationPayload("borrow_accepted", req)
        assertEquals("borrow_accepted", accNotif.type)
        assertEquals("Bej Trençkot", BorrowRequestService.extractItemNameFromPreview(accNotif.previewText))

        val decNotif = BorrowRequestService.buildNotificationPayload("borrow_declined", req)
        assertEquals("borrow_declined", decNotif.type)
        assertEquals("Bej Trençkot", BorrowRequestService.extractItemNameFromPreview(decNotif.previewText))

        // Notification routing opens DM
        val notifData = SocialNotificationData(
            notifId = "n_borrow_1",
            targetUid = "uid_mert",
            type = "borrow_request",
            fromUid = "uid_ayse",
            fromUsername = "ayse_k",
            fromDisplayName = "Ayşe Kaya",
            fromAvatar = "",
            postId = req.reqId,
            postOwnerUid = req.ownerUid,
            previewText = reqNotif.previewText,
            read = false,
            createdAtMs = 1_770_000_001_000L
        )
        val route = SocialFeedService.resolveNotificationAction(notifData)
        assertEquals(SocialFeedService.NotificationAction.OpenDm("uid_ayse"), route)

        // DM borrow_request card payload
        val dmReq = BorrowRequestService.buildBorrowRequestDmPayload(req)
        assertEquals("borrow_request", dmReq.msgType)
        assertEquals(req.reqId, dmReq.sharedPostId)
        assertEquals(req.ownerUid, dmReq.sharedPostOwnerUid)
        assertEquals("mert_d", dmReq.sharedPostOwnerUsername)
        assertEquals("Bej Trençkot · Hafta Sonu", dmReq.sharedPostCaption)
        assertEquals("Cuma akşamı için", dmReq.text)
        assertEquals("Ödünç isteği: Bej Trençkot", dmReq.lastMessageText)
        val (parsedName, parsedDur) = BorrowRequestService.parseBorrowRequestCaption(dmReq.sharedPostCaption)
        assertEquals("Bej Trençkot", parsedName)
        assertEquals("Hafta Sonu", parsedDur)

        // Default text when note is blank
        val dmReqNoNote = BorrowRequestService.buildBorrowRequestDmPayload(req.copy(note = "", durationLabel = ""))
        assertEquals("Bej Trençkot", dmReqNoNote.sharedPostCaption)
        assertEquals("\"Bej Trençkot\" parçasını ödünç almak istiyor.", dmReqNoNote.text)

        // DM borrow_response card payloads
        val dmAcc = BorrowRequestService.buildBorrowResponseDmPayload(req, accepted = true)
        assertEquals("borrow_response", dmAcc.msgType)
        assertEquals("accepted|Bej Trençkot", dmAcc.sharedPostCaption)
        assertEquals("Ödünç isteğini onayladı: Bej Trençkot", dmAcc.lastMessageText)
        val parsedAcc = BorrowRequestService.parseBorrowResponseCaption(dmAcc.sharedPostCaption)
        assertTrue(parsedAcc.accepted)
        assertEquals("Bej Trençkot", parsedAcc.itemName)

        val dmDec = BorrowRequestService.buildBorrowResponseDmPayload(req, accepted = false)
        assertEquals("borrow_response", dmDec.msgType)
        assertEquals("declined|Bej Trençkot", dmDec.sharedPostCaption)
        assertEquals("Ödünç isteğini reddetti: Bej Trençkot", dmDec.lastMessageText)
        val parsedDec = BorrowRequestService.parseBorrowResponseCaption(dmDec.sharedPostCaption)
        assertFalse(parsedDec.accepted)
        assertEquals("Bej Trençkot", parsedDec.itemName)

        // DM conversation preview TR & EN localization
        val convReq = DmConversation(
            convId = "uid_ayse_uid_mert",
            lastMessageType = "borrow_request",
            lastMessageText = dmReq.lastMessageText
        )
        assertEquals("Ödünç isteği: Bej Trençkot", DirectMessageService.formatConversationPreview(convReq, "uid_mert", isEnglish = false))
        assertEquals("Borrow request: Bej Trençkot", DirectMessageService.formatConversationPreview(convReq, "uid_mert", isEnglish = true))

        val convAcc = DmConversation(
            convId = "uid_ayse_uid_mert",
            lastMessageType = "borrow_response",
            lastMessageText = dmAcc.lastMessageText
        )
        assertEquals("Approved borrow request: Bej Trençkot", DirectMessageService.formatConversationPreview(convAcc, "uid_ayse", isEnglish = true))
    }

    @Test
    fun trEnFormattingAndProfileMutualFriendBundle_workConsistently() {
        // OS notifications TR & EN
        val (trReqTitle, trReqBody) = BorrowRequestService.formatOsNotification("borrow_request", "@ayse_k", "\"Bej Trençkot\" parçasını ödünç almak istiyor.", isTurkish = true)
        assertEquals("Yeni Ödünç İsteği", trReqTitle)
        assertEquals("@ayse_k, \"Bej Trençkot\" parçasını ödünç almak istiyor. Onaylıyor musun?", trReqBody)

        val (enReqTitle, enReqBody) = BorrowRequestService.formatOsNotification("borrow_request", "@ayse_k", "\"Bej Trençkot\" parçasını ödünç almak istiyor.", isTurkish = false)
        assertEquals("New Borrow Request", enReqTitle)
        assertEquals("@ayse_k wants to borrow \"Bej Trençkot\". Approve or decline?", enReqBody)

        val (trAccTitle, trAccBody) = BorrowRequestService.formatOsNotification("borrow_accepted", "@mert_d", "\"Bej Trençkot\" için ödünç alma isteğini onayladı.", isTurkish = true)
        assertEquals("Ödünç İsteğin Onaylandı", trAccTitle)
        assertEquals("@mert_d, \"Bej Trençkot\" için ödünç alma isteğini onayladı!", trAccBody)

        val (trDecTitle, trDecBody) = BorrowRequestService.formatOsNotification("borrow_declined", "@mert_d", "\"Bej Trençkot\" için ödünç alma isteğini reddetti.", isTurkish = true)
        assertEquals("Ödünç İsteğin Reddedildi", trDecTitle)
        assertEquals("@mert_d, \"Bej Trençkot\" için ödünç alma isteğini şu an için reddetti.", trDecBody)

        // Confirm prompt & duration labels
        assertEquals(
            "@mert_d adlı arkadaşına \"Bej Trençkot\" için ödünç alma isteği göndermek istediğine emin misin?",
            BorrowRequestService.formatConfirmPrompt("mert_d", "Bej Trençkot", AppLanguage.TR)
        )
        assertEquals(
            "Are you sure you want to send a borrow request to @mert_d for \"Bej Trençkot\"?",
            BorrowRequestService.formatConfirmPrompt("mert_d", "Bej Trençkot", AppLanguage.EN)
        )
        assertEquals("Weekend", BorrowDurationPreset.formatDurationLabel("Hafta Sonu", AppLanguage.EN))
        assertEquals("1–2 Days", BorrowDurationPreset.formatDurationLabel("1–2 Gün", AppLanguage.EN))
        assertEquals("1 Week", BorrowDurationPreset.formatDurationLabel("1 Hafta", AppLanguage.EN))
        assertEquals("", BorrowDurationPreset.formatDurationLabel("Fark Etmez", AppLanguage.TR))

        // Profile bundle mutual friend assembly
        val header = PublicProfileHeader("uid_mert", "mert_d", "mert_d", "Mert", "", "", emptyList(), false, 1L)
        val mutualBundle = SocialProfileService.assembleProfileBundleResilient(
            myUid = "uid_ayse",
            header = header,
            blockedResult = Result.success(emptySet<String>() to emptySet()),
            followersResult = Result.success(listOf(FollowRelation("f1", "uid_ayse", "uid_mert", "accepted", 1L, 1L))),
            followingResult = Result.success(listOf(FollowRelation("f2", "uid_mert", "uid_ayse", "accepted", 1L, 1L))),
            contentResult = Result.success(null),
            showcaseResult = Result.success(emptyList())
        )
        assertTrue(mutualBundle.isMutualFriend)
        assertEquals("accepted", mutualBundle.followStatus)
        assertEquals("accepted", mutualBundle.followsMeStatus)

        val oneWayBundle = SocialProfileService.assembleProfileBundleResilient(
            myUid = "uid_ayse",
            header = header,
            blockedResult = Result.success(emptySet<String>() to emptySet()),
            followersResult = Result.success(listOf(FollowRelation("f1", "uid_ayse", "uid_mert", "accepted", 1L, 1L))),
            followingResult = Result.success(emptyList()),
            contentResult = Result.success(null),
            showcaseResult = Result.success(emptyList())
        )
        assertFalse(oneWayBundle.isMutualFriend)
        assertEquals("accepted", oneWayBundle.followStatus)
        assertNull(oneWayBundle.followsMeStatus)
    }
}
