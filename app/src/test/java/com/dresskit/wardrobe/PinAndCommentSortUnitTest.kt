package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.DirectMessageService
import com.dresskit.wardrobe.data.SocialFeedService
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.CommentSortMode
import com.dresskit.wardrobe.model.DmConversation
import com.dresskit.wardrobe.model.DmMessage
import com.dresskit.wardrobe.model.DmPinnedMessage
import com.dresskit.wardrobe.model.LocalProfileConfig
import com.dresskit.wardrobe.model.PinDurationOption
import com.dresskit.wardrobe.model.PinTimeUtils
import com.dresskit.wardrobe.model.PostCommentData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinAndCommentSortUnitTest {

    private fun mkComment(
        id: String,
        ts: Long,
        text: String = "Yorum $id",
        parentId: String = ""
    ) = PostCommentData(
        commentId = id,
        postId = "p_12345678",
        authorUid = "u_$id",
        authorUsername = "user_$id",
        authorDisplayName = "User $id",
        authorAvatar = "",
        text = text,
        mediaType = "none",
        mediaBase64 = "",
        mediaUrl = "",
        createdAtMs = ts,
        parentCommentId = parentId
    )

    private fun mkConv(status: String = "accepted") = DmConversation(
        convId = "uidA_uidB",
        participantUids = listOf("uidA", "uidB"),
        uid1 = "uidA",
        uid2 = "uidB",
        status = status,
        requesterUid = "uidA",
        recipientUid = "uidB"
    )

    private fun mkDmMsg(
        msgId: String,
        msgType: String = "text",
        text: String = "Harika kombin!",
        isDeleted: Boolean = false
    ) = DmMessage(
        msgId = msgId,
        convId = "uidA_uidB",
        senderUid = "uidB",
        msgType = msgType,
        text = text,
        isDeleted = isDeleted,
        createdAtMs = 1_764_000_000_000L
    )

    @Test
    fun commentSorting_newestPopularRepliesPinnedAndFreshVisibility() {
        val cOld = mkComment("c_old0000001", 1000L, "Eski ama popüler")
        val cMid = mkComment("c_mid0000002", 2000L, "Orta tarihli, yanıtlı")
        val cTieNew = mkComment("c_tieNew0003", 3000L, "Eşit beğeni yeni")
        val cNew = mkComment("c_new0000004", 4000L, "En yeni yorum")
        val rEarly = mkComment(SocialFeedService.buildReplyCommentId(cMid.commentId, "1111111111"), 2100L, "@user_mid yanıt 1")
        val rLate = mkComment(SocialFeedService.buildReplyCommentId(cMid.commentId, "2222222222"), 2500L, "@user_mid yanıt 2")

        val allComments = listOf(cOld, cMid, cTieNew, cNew, rLate, rEarly)
        val likes = mapOf(
            cOld.commentId to 12,
            cMid.commentId to 5,
            cTieNew.commentId to 5,
            cNew.commentId to 0
        )

        // 1. Default NEWEST: createdAtMs descending, replies chronological under parent
        val newest = SocialFeedService.buildSortedCommentThreads(
            comments = allComments,
            sortMode = CommentSortMode.NEWEST,
            likeCountsByCommentId = likes
        )
        assertEquals(
            listOf(cNew.commentId, cTieNew.commentId, cMid.commentId, cOld.commentId),
            newest.map { it.parent.commentId }
        )
        val midInNewest = newest.first { it.parent.commentId == cMid.commentId }
        assertEquals(listOf(rEarly.commentId, rLate.commentId), midInNewest.replies.map { it.commentId })

        // 2. POPULAR: likeCount desc -> reply count desc -> createdAtMs desc
        val popular = SocialFeedService.buildSortedCommentThreads(
            comments = allComments,
            sortMode = CommentSortMode.POPULAR,
            likeCountsByCommentId = likes
        )
        assertEquals(
            listOf(cOld.commentId, cMid.commentId, cTieNew.commentId, cNew.commentId),
            popular.map { it.parent.commentId }
        )
        assertEquals(listOf(rEarly.commentId, rLate.commentId), popular[1].replies.map { it.commentId })

        // 3. Pinned comment stays 1st without duplication in BOTH NEWEST and POPULAR
        val newestPinned = SocialFeedService.buildSortedCommentThreads(
            comments = allComments,
            sortMode = CommentSortMode.NEWEST,
            likeCountsByCommentId = likes,
            activePinnedCommentId = cOld.commentId
        )
        assertEquals(
            listOf(cOld.commentId, cNew.commentId, cTieNew.commentId, cMid.commentId),
            newestPinned.map { it.parent.commentId }
        )
        assertEquals(1, newestPinned.count { it.parent.commentId == cOld.commentId })

        val popularPinned = SocialFeedService.buildSortedCommentThreads(
            comments = allComments,
            sortMode = CommentSortMode.POPULAR,
            likeCountsByCommentId = likes,
            activePinnedCommentId = cNew.commentId
        )
        assertEquals(
            listOf(cNew.commentId, cOld.commentId, cMid.commentId, cTieNew.commentId),
            popularPinned.map { it.parent.commentId }
        )
        assertEquals(1, popularPinned.count { it.parent.commentId == cNew.commentId })

        // 4. Fresh comment posted while in POPULAR mode appears right under pinned comment
        val cFresh = mkComment("c_fresh00005", 5000L, "Az önce yazıldı")
        val popularWithFresh = SocialFeedService.buildSortedCommentThreads(
            comments = allComments + cFresh,
            sortMode = CommentSortMode.POPULAR,
            likeCountsByCommentId = likes,
            activePinnedCommentId = cOld.commentId,
            freshTopCommentIds = listOf(cFresh.commentId)
        )
        assertEquals(
            listOf(cOld.commentId, cFresh.commentId, cMid.commentId, cTieNew.commentId, cNew.commentId),
            popularWithFresh.map { it.parent.commentId }
        )
    }

    @Test
    fun pinDurations_activeCheckAndTrEnFormatting() {
        val baseNow = 1_764_000_000_000L
        assertEquals(baseNow + 86_400_000L, PinDurationOption.computeExpiresAtMs("24h", baseNow))
        assertEquals(baseNow + 604_800_000L, PinDurationOption.computeExpiresAtMs("7d", baseNow))
        assertEquals(baseNow + 2_592_000_000L, PinDurationOption.computeExpiresAtMs("30d", baseNow))
        assertEquals(0L, PinDurationOption.computeExpiresAtMs("permanent", baseNow))

        // Active / expired / permanent
        assertTrue(PinTimeUtils.isPinActive(0L, baseNow))
        assertTrue(PinTimeUtils.isPinActive(baseNow + 1_000L, baseNow))
        assertFalse(PinTimeUtils.isPinActive(baseNow, baseNow))
        assertFalse(PinTimeUtils.isPinActive(baseNow - 1_000L, baseNow))

        // Full remaining labels (TR & EN)
        assertEquals("Kalıcı", PinTimeUtils.formatRemainingLabel(0L, AppLanguage.TR, baseNow))
        assertEquals("Permanent", PinTimeUtils.formatRemainingLabel(0L, AppLanguage.EN, baseNow))

        assertEquals("<1s kaldı", PinTimeUtils.formatRemainingLabel(baseNow + 1_800_000L, AppLanguage.TR, baseNow))
        assertEquals("<1h left", PinTimeUtils.formatRemainingLabel(baseNow + 1_800_000L, AppLanguage.EN, baseNow))

        assertEquals("23s kaldı", PinTimeUtils.formatRemainingLabel(baseNow + 23L * 3_600_000L + 60_000L, AppLanguage.TR, baseNow))
        assertEquals("23h left", PinTimeUtils.formatRemainingLabel(baseNow + 23L * 3_600_000L + 60_000L, AppLanguage.EN, baseNow))

        assertEquals("6g kaldı", PinTimeUtils.formatRemainingLabel(baseNow + 6L * 86_400_000L + 3_600_000L, AppLanguage.TR, baseNow))
        assertEquals("6d left", PinTimeUtils.formatRemainingLabel(baseNow + 6L * 86_400_000L + 3_600_000L, AppLanguage.EN, baseNow))

        // Compact labels for DM sticky banner
        assertEquals("24s", PinTimeUtils.formatRemainingLabel(baseNow + 86_400_000L, AppLanguage.TR, baseNow, compact = true))
        assertEquals("24h", PinTimeUtils.formatRemainingLabel(baseNow + 86_400_000L, AppLanguage.EN, baseNow, compact = true))
        assertEquals("6g", PinTimeUtils.formatRemainingLabel(baseNow + 6L * 86_400_000L + 10_000L, AppLanguage.TR, baseNow, compact = true))
        assertEquals("6d", PinTimeUtils.formatRemainingLabel(baseNow + 6L * 86_400_000L + 10_000L, AppLanguage.EN, baseNow, compact = true))
        assertEquals("Kalıcı", PinTimeUtils.formatRemainingLabel(0L, AppLanguage.TR, baseNow, compact = true))
    }

    @Test
    fun commentPin_schemaValidationAndExactSevenFields() {
        val nowMs = 1_764_000_000_000L
        val exp7d = PinDurationOption.computeExpiresAtMs("7d", nowMs)

        val parsed = SocialFeedService.parseCommentPinFieldMap(
            docName = "projects/dolabim-stats/databases/(default)/documents/public_posts/p_12345678/pins/current",
            stringFields = mapOf(
                "pinId" to "current",
                "postId" to "p_12345678",
                "commentId" to "c_abc12345",
                "pinnedByUid" to "owner_uid_1",
                "durationKey" to "7d"
            ),
            longFields = mapOf(
                "pinnedAtMs" to nowMs,
                "expiresAtMs" to exp7d
            )
        )
        assertNotNull(parsed)
        assertEquals("current", parsed!!.pinId)
        assertEquals("7d", parsed.durationKey)
        assertEquals(exp7d, parsed.expiresAtMs)

        val map = SocialFeedService.commentPinToFieldMap(parsed)
        assertEquals(
            setOf("pinId", "postId", "commentId", "pinnedByUid", "durationKey", "pinnedAtMs", "expiresAtMs"),
            map.keys
        )

        // Permanent pin must have expiresAtMs == 0L
        val permanent = SocialFeedService.buildValidatedCommentPin(
            pinId = "current",
            postId = "p_12345678",
            commentId = "c_abc12345",
            pinnedByUid = "owner_uid_1",
            durationKey = "permanent",
            pinnedAtMs = nowMs,
            expiresAtMs = 0L
        )
        assertNotNull(permanent)
        assertEquals(0L, permanent!!.expiresAtMs)

        // Rejects invalid pinId, invalid durationKey, non-zero permanent expiresAtMs, or expired <= pinnedAtMs
        assertNull(
            SocialFeedService.buildValidatedCommentPin(
                pinId = "other",
                postId = "p_12345678",
                commentId = "c_abc12345",
                pinnedByUid = "owner_uid_1",
                durationKey = "7d",
                pinnedAtMs = nowMs,
                expiresAtMs = exp7d
            )
        )
        assertNull(
            SocialFeedService.buildValidatedCommentPin(
                pinId = "current",
                postId = "p_12345678",
                commentId = "c_abc12345",
                pinnedByUid = "owner_uid_1",
                durationKey = "1y",
                pinnedAtMs = nowMs,
                expiresAtMs = exp7d
            )
        )
        assertNull(
            SocialFeedService.buildValidatedCommentPin(
                pinId = "current",
                postId = "p_12345678",
                commentId = "c_abc12345",
                pinnedByUid = "owner_uid_1",
                durationKey = "permanent",
                pinnedAtMs = nowMs,
                expiresAtMs = exp7d
            )
        )
    }

    @Test
    fun dmPin_schemaExactTenFieldsDeletionFallbackAndMaxThreeEviction() {
        val nowMs = 1_764_000_000_000L
        val conv = mkConv("accepted")
        val declinedConv = mkConv("declined")
        val textMsg = mkDmMsg("m_1001", "text", "  Yarın   buluşalım mı?  ")
        val photoMsg = mkDmMsg("m_1002", "photo", "")
        val audioMsg = mkDmMsg("m_1003", "audio", "")
        val deletedMsg = mkDmMsg("m_1004", "text", "silindi", isDeleted = true)

        assertTrue(DirectMessageService.canPinDmMessage(conv, textMsg))
        assertFalse(DirectMessageService.canPinDmMessage(conv, deletedMsg))
        assertFalse(DirectMessageService.canPinDmMessage(declinedConv, textMsg))
        assertFalse(DirectMessageService.canPinDmMessage(conv, textMsg, isBlockedByMe = true))
        assertFalse(DirectMessageService.canPinDmMessage(conv, textMsg, hasBlockedMe = true))

        assertEquals("Yarın buluşalım mı?", DirectMessageService.buildDmPinPreviewText(textMsg, isTurkish = true))
        assertEquals("Fotoğraf", DirectMessageService.buildDmPinPreviewText(photoMsg, isTurkish = true))
        assertEquals("Voice Message", DirectMessageService.buildDmPinPreviewText(audioMsg, isTurkish = false))

        val longProfile = LocalProfileConfig(displayName = "A".repeat(70), username = "ayse")
        assertEquals(50, DirectMessageService.buildDmPinActorName(longProfile).length)

        val longPreviewMsg = mkDmMsg("m_long", "text", "B".repeat(220))
        assertEquals(160, DirectMessageService.buildDmPinPreviewText(longPreviewMsg).length)

        val parsed = DirectMessageService.parseDmPinFieldMap(
            docName = "dm_conversations/uidA_uidB/pins/m_1001",
            stringFields = mapOf(
                "pinId" to "m_1001",
                "convId" to "uidA_uidB",
                "msgId" to "m_1001",
                "pinnedByUid" to "uidA",
                "pinnedByName" to "Ayşe",
                "previewText" to "Yarın buluşalım mı?",
                "msgType" to "text",
                "durationKey" to "24h"
            ),
            longFields = mapOf(
                "pinnedAtMs" to nowMs,
                "expiresAtMs" to nowMs + 86_400_000L
            )
        )
        assertNotNull(parsed)
        val serialized = DirectMessageService.dmPinToFieldMap(parsed!!)
        assertEquals(
            setOf(
                "pinId",
                "convId",
                "msgId",
                "pinnedByUid",
                "pinnedByName",
                "previewText",
                "msgType",
                "durationKey",
                "pinnedAtMs",
                "expiresAtMs"
            ),
            serialized.keys
        )

        // Filtering hides expired and deleted messages
        fun mkPin(msgId: String, pinnedAt: Long, expiresAt: Long) = DmPinnedMessage(
            pinId = msgId,
            convId = "uidA_uidB",
            msgId = msgId,
            pinnedByUid = "uidA",
            pinnedByName = "Ayşe",
            previewText = "Mesaj $msgId",
            msgType = "text",
            durationKey = if (expiresAt == 0L) "permanent" else "24h",
            pinnedAtMs = pinnedAt,
            expiresAtMs = expiresAt
        )

        val p1 = mkPin("m_1", nowMs - 30_000L, 0L)
        val p2 = mkPin("m_2", nowMs - 20_000L, nowMs + 60_000L)
        val p3 = mkPin("m_3", nowMs - 10_000L, nowMs + 120_000L)
        val pExpired = mkPin("m_exp", nowMs - 90_000L, nowMs - 1_000L)

        val activeFiltered = DirectMessageService.filterActiveDmPins(
            pins = listOf(p1, p2, p3, pExpired),
            deletedMsgIds = setOf("m_2"),
            nowMs = nowMs
        )
        assertEquals(listOf("m_3", "m_1"), activeFiltered.map { it.msgId })

        // Max-3 eviction: pinning 4th active message evicts oldest (m_1)
        val evictionsFor4th = DirectMessageService.resolveDmPinEvictions(
            activePins = listOf(p1, p2, p3, pExpired),
            targetMsgId = "m_4",
            nowMs = nowMs
        )
        assertEquals(listOf("m_1"), evictionsFor4th.map { it.msgId })

        // Updating duration of already-active pin does NOT evict anything
        val evictionsForUpdate = DirectMessageService.resolveDmPinEvictions(
            activePins = listOf(p1, p2, p3),
            targetMsgId = "m_2",
            nowMs = nowMs
        )
        assertTrue(evictionsForUpdate.isEmpty())
    }
}
