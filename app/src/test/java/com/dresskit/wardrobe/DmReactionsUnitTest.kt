package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.DirectMessageService
import com.dresskit.wardrobe.data.parseBlockDocGetStatus
import com.dresskit.wardrobe.data.socialQueryRows
import com.dresskit.wardrobe.model.DmConversation
import com.dresskit.wardrobe.model.DmMessage
import com.dresskit.wardrobe.model.DmMessageReaction
import com.dresskit.wardrobe.model.DmReactionOperation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DmReactionsUnitTest {

    private fun sampleConv(status: String = "accepted") = DmConversation(
        convId = "uidA_uidB",
        participantUids = listOf("uidA", "uidB"),
        uid1 = "uidA",
        uid2 = "uidB",
        status = status,
        requesterUid = "uidA",
        recipientUid = "uidB"
    )

    private fun sampleMsg(msgId: String = "m_1001_abcd", isDeleted: Boolean = false) = DmMessage(
        msgId = msgId,
        convId = "uidA_uidB",
        senderUid = "uidB",
        msgType = "text",
        text = "Harika kombin!",
        isDeleted = isDeleted,
        createdAtMs = 1_764_000_000_000L
    )

    @Test
    fun parserAndSchema_validatesSixMandatoryFieldsAndEmojiBounds() {
        val parsed = DirectMessageService.parseReactionFieldMap(
            docName = "projects/dolabim-stats/databases/(default)/documents/dm_conversations/uidA_uidB/reactions/m_1001_abcd_uidA",
            stringFields = mapOf(
                "reactionId" to "m_1001_abcd_uidA",
                "convId" to "uidA_uidB",
                "msgId" to "m_1001_abcd",
                "uid" to "uidA",
                "emoji" to "❤️"
            ),
            longFields = mapOf("updatedAtMs" to 1_764_000_010_000L)
        )
        assertNotNull(parsed)
        assertEquals("m_1001_abcd_uidA", parsed!!.reactionId)
        assertEquals("uidA_uidB", parsed.convId)
        assertEquals("m_1001_abcd", parsed.msgId)
        assertEquals("uidA", parsed.uid)
        assertEquals("❤️", parsed.emoji)
        assertEquals(1_764_000_010_000L, parsed.updatedAtMs)

        // Exact 6 mandatory fields matching firestore.rules 1:1
        val serialized = DirectMessageService.reactionToFieldMap(parsed)
        assertEquals(
            setOf("reactionId", "convId", "msgId", "uid", "emoji", "updatedAtMs"),
            serialized.keys
        )

        // Derives reactionId from document path when omitted
        val fromPath = DirectMessageService.parseReactionFieldMap(
            docName = "dm_conversations/uidA_uidB/reactions/m_1001_abcd_uidB",
            stringFields = mapOf(
                "msgId" to "m_1001_abcd",
                "uid" to "uidB",
                "emoji" to "🔥"
            ),
            longFields = mapOf("updatedAtMs" to 1_764_000_020_000L),
            fallbackConvId = "uidA_uidB"
        )
        assertNotNull(fromPath)
        assertEquals("m_1001_abcd_uidB", fromPath!!.reactionId)
        assertEquals("uidA_uidB", fromPath.convId)

        // Rejects mismatched reactionId, empty emoji, >16 char emoji, control chars, or angle brackets
        assertNull(
            DirectMessageService.buildValidatedReaction(
                reactionId = "wrong_id",
                convId = "uidA_uidB",
                msgId = "m_1001_abcd",
                uid = "uidA",
                emoji = "❤️",
                updatedAtMs = 1L
            )
        )
        assertFalse(DmMessageReaction.isValidEmoji(""))
        assertFalse(DmMessageReaction.isValidEmoji("   "))
        assertFalse(DmMessageReaction.isValidEmoji("a".repeat(17)))
        assertFalse(DmMessageReaction.isValidEmoji("<img src=x>"))
        assertFalse(DmMessageReaction.isValidEmoji("❤️\n"))
        assertTrue(DmMessageReaction.isValidEmoji("a".repeat(16)))
        assertEquals(listOf("❤️", "😂", "😮", "😢", "🔥", "👍"), DmMessageReaction.QUICK_EMOJIS)
        assertEquals(listOf("😍", "👏", "🙏", "💯", "✨", "🫶", "😎", "🤯", "🥳", "👀"), DmMessageReaction.EXTENDED_EMOJIS)
    }

    @Test
    fun reactionLifecycle_addReplaceToggleDeleteAndSummaryFormatting() {
        val conv = sampleConv()
        val msg = sampleMsg()

        // 1. Add reaction (UPSERT)
        val added = DirectMessageService.applyOptimisticReaction(
            currentMap = emptyMap(),
            conv = conv,
            msg = msg,
            myUid = "uidA",
            emoji = "❤️",
            nowMs = 1000L
        )
        assertNotNull(added)
        assertEquals(DmReactionOperation.UPSERT, added!!.operation)
        assertNull(added.previousReaction)
        assertEquals("m_1001_abcd_uidA", added.targetReaction?.reactionId)
        assertEquals("❤️", added.targetReaction?.emoji)
        assertEquals("❤️", DirectMessageService.summarizeMessageReactions(added.nextMap[msg.msgId].orEmpty(), "uidA")?.displayText)

        // Partner also reacts with ❤️ -> "❤️ 2"
        val withPartnerSame = DirectMessageService.applyOptimisticReaction(
            currentMap = added.nextMap,
            conv = conv,
            msg = msg,
            myUid = "uidB",
            emoji = "❤️",
            nowMs = 1100L
        )!!
        val sameSummary = DirectMessageService.summarizeMessageReactions(withPartnerSame.nextMap[msg.msgId].orEmpty(), "uidA")!!
        assertEquals("❤️ 2", sameSummary.displayText)
        assertEquals(2, sameSummary.totalCount)
        assertTrue(sameSummary.hasMine)

        // 2. Replace own emoji ❤️ -> 😂 (UPSERT) -> "❤️ 😂"
        val replaced = DirectMessageService.applyOptimisticReaction(
            currentMap = withPartnerSame.nextMap,
            conv = conv,
            msg = msg,
            myUid = "uidA",
            emoji = "😂",
            nowMs = 1200L
        )!!
        assertEquals(DmReactionOperation.UPSERT, replaced.operation)
        assertEquals("❤️", replaced.previousReaction?.emoji)
        assertEquals("😂", replaced.targetReaction?.emoji)
        val diffSummary = DirectMessageService.summarizeMessageReactions(replaced.nextMap[msg.msgId].orEmpty(), "uidA")!!
        assertEquals("❤️ 😂", diffSummary.displayText)
        assertEquals("😂", diffSummary.myEmoji)
        assertTrue(diffSummary.hasMine)

        // 3. Selecting same emoji 😂 again toggles off (DELETE), keeping partner's ❤️ intact
        val removed = DirectMessageService.applyOptimisticReaction(
            currentMap = replaced.nextMap,
            conv = conv,
            msg = msg,
            myUid = "uidA",
            emoji = "😂",
            nowMs = 1300L
        )!!
        assertEquals(DmReactionOperation.DELETE, removed.operation)
        assertEquals("😂", removed.previousReaction?.emoji)
        assertNull(removed.targetReaction)
        val afterRemove = DirectMessageService.summarizeMessageReactions(removed.nextMap[msg.msgId].orEmpty(), "uidA")!!
        assertEquals("❤️", afterRemove.displayText)
        assertFalse(afterRemove.hasMine)
        assertNull(afterRemove.myEmoji)
    }

    @Test
    fun guards_blockDeletedMessagesDeclinedConversationsAndBlockedUsers() {
        val activeConv = sampleConv(status = "accepted")
        val declinedConv = sampleConv(status = "declined")
        val activeMsg = sampleMsg(isDeleted = false)
        val deletedMsg = sampleMsg(isDeleted = true)

        assertTrue(DirectMessageService.canReactToMessage(activeConv, activeMsg))
        assertFalse(DirectMessageService.canReactToMessage(activeConv, deletedMsg))
        assertFalse(DirectMessageService.canReactToMessage(declinedConv, activeMsg))
        assertFalse(DirectMessageService.canReactToMessage(activeConv, activeMsg, isBlockedByMe = true))
        assertFalse(DirectMessageService.canReactToMessage(activeConv, activeMsg, hasBlockedMe = true))

        assertNull(
            DirectMessageService.applyOptimisticReaction(
                currentMap = emptyMap(),
                conv = activeConv,
                msg = deletedMsg,
                myUid = "uidA",
                emoji = "❤️"
            )
        )
        assertNull(
            DirectMessageService.applyOptimisticReaction(
                currentMap = emptyMap(),
                conv = declinedConv,
                msg = activeMsg,
                myUid = "uidA",
                emoji = "❤️"
            )
        )
        assertNull(
            DirectMessageService.applyOptimisticReaction(
                currentMap = emptyMap(),
                conv = activeConv,
                msg = activeMsg,
                myUid = "uidA",
                emoji = "❤️",
                isBlockedByMe = true
            )
        )
    }

    @Test
    fun optimisticExecution_rollsBackOn403And429AndPreservesInFlightDuringSync() = runBlocking {
        val conv = sampleConv()
        val msg = sampleMsg()
        val partnerReaction = DmMessageReaction(
            reactionId = "m_1001_abcd_uidB",
            convId = conv.convId,
            msgId = msg.msgId,
            uid = "uidB",
            emoji = "🔥",
            updatedAtMs = 900L
        )
        var state: Map<String, List<DmMessageReaction>> = mapOf(msg.msgId to listOf(partnerReaction))
        var observedOptimisticEmoji: String? = null

        // 1. Server 403 on add -> optimistically appears, then rolls back cleanly while keeping partner's 🔥
        val addFail403 = DirectMessageService.executeOptimisticReaction(
            getCurrentMap = { state },
            setCurrentMap = { state = it },
            conv = conv,
            msg = msg,
            myUid = "uidA",
            emoji = "❤️",
            nowMs = 1000L,
            performUpsert = {
                observedOptimisticEmoji = state[msg.msgId]?.firstOrNull { r -> r.uid == "uidA" }?.emoji
                Result.failure(IllegalStateException("Bu mesaja tepki izni yok (403)"))
            },
            performDelete = { _, _, _ -> Result.success(Unit) }
        )
        assertTrue(addFail403.isFailure)
        assertEquals("❤️", observedOptimisticEmoji)
        assertEquals(listOf(partnerReaction), state[msg.msgId])

        // 2. Successful add, then server 429 on delete -> restores previous ❤️ on rollback
        val addOk = DirectMessageService.executeOptimisticReaction(
            getCurrentMap = { state },
            setCurrentMap = { state = it },
            conv = conv,
            msg = msg,
            myUid = "uidA",
            emoji = "❤️",
            nowMs = 1100L,
            performUpsert = { Result.success(it) },
            performDelete = { _, _, _ -> Result.success(Unit) }
        )
        assertTrue(addOk.isSuccess)
        assertEquals("❤️", state[msg.msgId]?.firstOrNull { it.uid == "uidA" }?.emoji)

        var observedDuringDelete: DmMessageReaction? = partnerReaction
        val delFail429 = DirectMessageService.executeOptimisticReaction(
            getCurrentMap = { state },
            setCurrentMap = { state = it },
            conv = conv,
            msg = msg,
            myUid = "uidA",
            emoji = "❤️",
            nowMs = 1200L,
            performUpsert = { Result.success(it) },
            performDelete = { _, _, _ ->
                observedDuringDelete = state[msg.msgId]?.firstOrNull { it.uid == "uidA" }
                Result.failure(IllegalStateException("Çok fazla istek (429)"))
            }
        )
        assertTrue(delFail429.isFailure)
        assertNull(observedDuringDelete)
        assertEquals("❤️", state[msg.msgId]?.firstOrNull { it.uid == "uidA" }?.emoji)
        assertEquals("🔥", state[msg.msgId]?.firstOrNull { it.uid == "uidB" }?.emoji)

        // 3. Server poll merge must preserve in-flight local optimistic reaction while taking fresh partner update
        val freshPartner = partnerReaction.copy(emoji = "👏", updatedAtMs = 1500L)
        val merged = DirectMessageService.mergeServerReactions(
            serverList = listOf(freshPartner),
            currentMap = state,
            pendingMsgIds = setOf(msg.msgId),
            myUid = "uidA"
        )
        assertEquals("❤️", merged[msg.msgId]?.firstOrNull { it.uid == "uidA" }?.emoji)
        assertEquals("👏", merged[msg.msgId]?.firstOrNull { it.uid == "uidB" }?.emoji)
    }

    @Test
    fun concurrentFailures_rollBackToServerConfirmedStateRatherThanUnconfirmedOptimistic() = runBlocking {
        val conv = sampleConv()
        val msg = sampleMsg()
        val partnerReaction = DmMessageReaction(
            reactionId = "m_1001_abcd_uidB",
            convId = conv.convId,
            msgId = msg.msgId,
            uid = "uidB",
            emoji = "🔥",
            updatedAtMs = 900L
        )
        var state: Map<String, List<DmMessageReaction>> = mapOf(msg.msgId to listOf(partnerReaction))
        val tracker = DirectMessageService.DmReactionMutationTracker()

        // 1. First unconfirmed ❤️ and second 😂 both fail (403/429) -> must roll back to server-confirmed null (not ❤️!)
        val gate1 = CompletableDeferred<Unit>()
        val gate2 = CompletableDeferred<Unit>()
        val job1 = async(start = CoroutineStart.UNDISPATCHED) {
            DirectMessageService.executeOptimisticReaction(
                getCurrentMap = { state },
                setCurrentMap = { state = it },
                conv = conv,
                msg = msg,
                myUid = "uidA",
                emoji = "❤️",
                nowMs = 1000L,
                tracker = tracker,
                performUpsert = {
                    gate1.await()
                    Result.failure(IllegalStateException("403"))
                },
                performDelete = { _, _, _ -> Result.success(Unit) }
            )
        }
        val job2 = async(start = CoroutineStart.UNDISPATCHED) {
            DirectMessageService.executeOptimisticReaction(
                getCurrentMap = { state },
                setCurrentMap = { state = it },
                conv = conv,
                msg = msg,
                myUid = "uidA",
                emoji = "😂",
                nowMs = 1001L,
                tracker = tracker,
                performUpsert = {
                    gate2.await()
                    Result.failure(IllegalStateException("429"))
                },
                performDelete = { _, _, _ -> Result.success(Unit) }
            )
        }
        assertEquals("😂", state[msg.msgId]?.firstOrNull { it.uid == "uidA" }?.emoji)
        gate1.complete(Unit)
        gate2.complete(Unit)
        assertTrue(job1.await().isFailure)
        assertTrue(job2.await().isFailure)
        assertNull("Unconfirmed ❤️ must NOT be restored on double failure", state[msg.msgId]?.firstOrNull { it.uid == "uidA" })
        assertEquals(listOf(partnerReaction), state[msg.msgId])
        assertTrue(tracker.pendingMsgIds().isEmpty())

        // 2. First mutation succeeds (❤️ confirmed), second (😂) fails -> must roll back to confirmed ❤️
        val gate3 = CompletableDeferred<Unit>()
        val gate4 = CompletableDeferred<Unit>()
        val okJob = async(start = CoroutineStart.UNDISPATCHED) {
            DirectMessageService.executeOptimisticReaction(
                getCurrentMap = { state },
                setCurrentMap = { state = it },
                conv = conv,
                msg = msg,
                myUid = "uidA",
                emoji = "❤️",
                nowMs = 2000L,
                tracker = tracker,
                performUpsert = { r ->
                    gate3.await()
                    Result.success(r)
                },
                performDelete = { _, _, _ -> Result.success(Unit) }
            )
        }
        val failJob = async(start = CoroutineStart.UNDISPATCHED) {
            DirectMessageService.executeOptimisticReaction(
                getCurrentMap = { state },
                setCurrentMap = { state = it },
                conv = conv,
                msg = msg,
                myUid = "uidA",
                emoji = "😂",
                nowMs = 2001L,
                tracker = tracker,
                performUpsert = {
                    gate4.await()
                    Result.failure(IllegalStateException("429"))
                },
                performDelete = { _, _, _ -> Result.success(Unit) }
            )
        }
        gate3.complete(Unit)
        assertTrue(okJob.await().isSuccess)
        gate4.complete(Unit)
        assertTrue(failJob.await().isFailure)
        assertEquals("❤️", state[msg.msgId]?.firstOrNull { it.uid == "uidA" }?.emoji)
        assertTrue(tracker.pendingMsgIds().isEmpty())
    }

    @Test
    fun blockStatusParsing_failsClosedOnErrorsAndHandles404() {
        assertTrue(parseBlockDocGetStatus(200))
        assertFalse(parseBlockDocGetStatus(404))

        listOf(0, 403, 429, 500).forEach { errCode ->
            var threw = false
            try {
                parseBlockDocGetStatus(errCode)
            } catch (_: IllegalStateException) {
                threw = true
            }
            assertTrue("parseBlockDocGetStatus($errCode) must fail closed", threw)

            var queryThrew = false
            try {
                socialQueryRows(errCode, "", strict = true)
            } catch (_: IllegalStateException) {
                queryThrew = true
            }
            assertTrue("socialQueryRows($errCode, strict=true) must fail closed", queryThrew)
        }
    }

    @Test
    fun reactionConversationPreview_formatsInstagramStyleInTrAndEn() {
        assertTrue(DirectMessageService.isHeartReactionEmoji("❤️"))
        assertTrue(DirectMessageService.isHeartReactionEmoji("❤"))
        assertFalse(DirectMessageService.isHeartReactionEmoji("😂"))

        val partnerLikeText = DirectMessageService.buildReactionConversationPreview("❤️", reactedToOwnMessage = false)
        assertEquals("❤️ Mesajını beğendi", partnerLikeText)

        val partnerEmojiText = DirectMessageService.buildReactionConversationPreview("😂", reactedToOwnMessage = false)
        assertEquals("Mesajına 😂 emojisini bıraktı", partnerEmojiText)

        val convPartnerLiked = DmConversation(
            convId = "uidA_uidB",
            uid1 = "uidA",
            uid2 = "uidB",
            lastMessageText = partnerLikeText,
            lastMessageType = "text",
            lastMessageSenderUid = "uidB",
            lastMessageAtMs = 5000L,
            updatedAtMs = 5000L
        )
        assertEquals("❤️ Mesajını beğendi", DirectMessageService.formatConversationPreview(convPartnerLiked, "uidA", isEnglish = false))
        assertEquals("❤️ Liked your message", DirectMessageService.formatConversationPreview(convPartnerLiked, "uidA", isEnglish = true))
        assertEquals("❤️ Bir mesajı beğendin", DirectMessageService.formatConversationPreview(convPartnerLiked, "uidB", isEnglish = false))
        assertEquals("❤️ You liked a message", DirectMessageService.formatConversationPreview(convPartnerLiked, "uidB", isEnglish = true))
        assertTrue(convPartnerLiked.hasUnreadFromPartner("uidA"))
        assertFalse(convPartnerLiked.copy(uid2LastReadAtMs = 5000L).hasUnreadFromPartner("uidB"))

        val convPartnerEmoji = convPartnerLiked.copy(lastMessageText = partnerEmojiText)
        assertEquals("Mesajına 😂 emojisini bıraktı", DirectMessageService.formatConversationPreview(convPartnerEmoji, "uidA", isEnglish = false))
        assertEquals("Reacted 😂 to your message", DirectMessageService.formatConversationPreview(convPartnerEmoji, "uidA", isEnglish = true))
        assertEquals("Bir mesaja 😂 emojisini bıraktın", DirectMessageService.formatConversationPreview(convPartnerEmoji, "uidB", isEnglish = false))
        assertEquals("You reacted 😂 to a message", DirectMessageService.formatConversationPreview(convPartnerEmoji, "uidB", isEnglish = true))
    }
}
