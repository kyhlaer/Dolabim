package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.SocialFeedService
import com.dresskit.wardrobe.data.SocialNotificationService
import com.dresskit.wardrobe.model.CommentLikeState
import com.dresskit.wardrobe.model.PostCommentData
import com.dresskit.wardrobe.model.SocialNotificationData
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SocialAndNotificationUnitTest {

    @Test
    fun commentCountHelpers_resolveFallbackAndClampAtZero() {
        // Stored field fallback when subcollection count not yet fetched
        assertEquals(0, SocialFeedService.resolveCommentCount(storedCount = 0, fetchedCount = null))
        assertEquals(4, SocialFeedService.resolveCommentCount(storedCount = 4, fetchedCount = null))
        assertEquals(0, SocialFeedService.resolveCommentCount(storedCount = -3, fetchedCount = null))

        // Fetched subcollection count overrides stale/missing stored field
        assertEquals(7, SocialFeedService.resolveCommentCount(storedCount = 0, fetchedCount = 7))
        assertEquals(0, SocialFeedService.resolveCommentCount(storedCount = 5, fetchedCount = 0))

        // Live increment/decrement never goes negative
        assertEquals(1, SocialFeedService.adjustCommentCount(0, +1))
        assertEquals(3, SocialFeedService.adjustCommentCount(2, +1))
        assertEquals(1, SocialFeedService.adjustCommentCount(2, -1))
        assertEquals(0, SocialFeedService.adjustCommentCount(1, -1))
        assertEquals(0, SocialFeedService.adjustCommentCount(0, -1))
        assertEquals(0, SocialFeedService.adjustCommentCount(0, -5))
    }

    @Test
    fun coldStartNotificationDispatch_refreshesExpiredTokenAndHandlesFailures() {
        // 1. Blank UID skips without spawning an anonymous account
        var credCalls = 0
        val noAccount = SocialNotificationService.executeColdStartDispatch(
            persistedUid = "",
            loadCredentials = { credCalls++; "uid1" to "tok1" },
            fetchPage = { _, _ -> emptyList() },
            hydrateAndNotify = { _, _ -> }
        )
        assertEquals(SocialNotificationService.DispatchOutcome.SKIPPED_NO_ACCOUNT, noAccount)
        assertEquals(0, credCalls)

        // 2. Cold-start 401 triggers forceRefreshAuthCredentials and succeeds on retry
        val refreshFlags = mutableListOf<Boolean>()
        var fetchAttempts = 0
        val delivered = mutableListOf<String>()
        val notif = SocialNotificationData(
            notifId = "dm_1001",
            targetUid = "uid_me",
            type = "dm_message",
            fromUid = "uid_friend",
            fromUsername = "friend",
            fromDisplayName = "Friend",
            fromAvatar = "",
            postId = "",
            postOwnerUid = "",
            previewText = "Selam!",
            read = false,
            createdAtMs = 1_770_000_001_000L
        )
        val recovered = SocialNotificationService.executeColdStartDispatch(
            persistedUid = "uid_me",
            loadCredentials = { force ->
                refreshFlags.add(force)
                if (force) "uid_me" to "fresh_token" else "uid_me" to "stale_token"
            },
            fetchPage = { _, token ->
                fetchAttempts++
                if (token == "stale_token") throw IllegalStateException("Sosyal veriler yüklenemedi (401)")
                listOf("notifications/uid_me/items/dm_1001" to notif)
            },
            hydrateAndNotify = { token, page ->
                assertEquals("fresh_token", token)
                delivered.addAll(page.map { it.second.notifId })
            }
        )
        assertEquals(SocialNotificationService.DispatchOutcome.SUCCESS, recovered)
        assertEquals(listOf(false, true), refreshFlags)
        assertEquals(2, fetchAttempts)
        assertEquals(listOf("dm_1001"), delivered)

        // 3. Transient network outage returns RETRY_TRANSIENT
        val retryOutcome = SocialNotificationService.executeColdStartDispatch(
            persistedUid = "uid_me",
            loadCredentials = { null },
            fetchPage = { _, _ -> emptyList() },
            hydrateAndNotify = { _, _ -> }
        )
        assertEquals(SocialNotificationService.DispatchOutcome.RETRY_TRANSIENT, retryOutcome)
    }

    @Test
    fun notificationDeduplication_filtersReadAlreadyShownAndOldItems() {
        val base = 1_770_000_000_000L
        fun makeNotif(id: String, ts: Long, read: Boolean = false) = SocialNotificationData(
            notifId = id,
            targetUid = "u1",
            type = "post_comment",
            fromUid = "u2",
            fromUsername = "ali",
            fromDisplayName = "Ali",
            fromAvatar = "",
            postId = "p_1",
            postOwnerUid = "u1",
            previewText = "Harika!",
            read = read,
            createdAtMs = ts
        )

        val rows = listOf(
            makeNotif("n_old", base - 1000L),
            makeNotif("n_same_a", base),
            makeNotif("n_same_z", base),
            makeNotif("n_read", base + 5000L, read = true),
            makeNotif("n_dup", base + 6000L),
            makeNotif("n_fresh", base + 7000L)
        )

        val fresh = SocialNotificationService.filterFreshNotifications(
            rows = rows,
            baselineMs = base,
            lastId = "n_same_m",
            shownIds = setOf("n_dup")
        )
        assertEquals(listOf("n_same_z", "n_fresh"), fresh.map { it.notifId })

        val pruned = SocialNotificationService.pruneShownIds((1..250).map { "id_$it" }.toSet(), maxSize = 200)
        assertEquals(200, pruned.size)
    }

    @Test
    fun notificationBuilders_neverUseOpaqueLauncherIcon_andUseMonochromeStatIcon() {
        val javaRoot = listOf(
            File("src/main/java"),
            File("app/src/main/java")
        ).firstOrNull { it.exists() }
        assertTrue("app/src/main/java must exist for static icon audit", javaRoot != null)

        val ktFiles = javaRoot!!.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        var builderCount = 0
        for (file in ktFiles) {
            val content = file.readText()
            if (!content.contains("NotificationCompat.Builder")) continue
            builderCount++
            assertFalse(
                "${file.name} must not pass ic_launcher to setSmallIcon",
                content.contains("setSmallIcon(R.mipmap.ic_launcher")
            )
            assertFalse(
                "${file.name} must not pass ic_launcher_foreground to setSmallIcon",
                content.contains("setSmallIcon(R.drawable.ic_launcher_foreground")
            )
            assertTrue(
                "${file.name} must use R.drawable.ic_stat_dolabim in setSmallIcon",
                content.contains("setSmallIcon(R.drawable.ic_stat_dolabim)")
            )
        }
        assertTrue("Expected at least 2 notification builders audited", builderCount >= 2)

        val drawableFile = listOf(
            File("src/main/res/drawable/ic_stat_dolabim.xml"),
            File("app/src/main/res/drawable/ic_stat_dolabim.xml")
        ).firstOrNull { it.exists() }
        assertTrue("ic_stat_dolabim.xml must exist", drawableFile != null)
        val xml = drawableFile!!.readText()
        assertTrue(xml.contains("android:width=\"24dp\""))
        assertTrue(xml.contains("android:height=\"24dp\""))
        assertTrue(xml.contains("#FFFFFF"))
    }

    @Test
    fun commentReplyIdEncoding_roundTripsAndFlattensNestedReplies() {
        val parentId = "c_Ab3_dE-7HjKm9p"
        val replyId = SocialFeedService.buildReplyCommentId(parentId, nonceOverride = "Aa1Bb2Cc3D")
        assertTrue("Reply ID must stay within Firestore 48-char limit", replyId.length <= 48)
        assertTrue("Reply ID must match safe ID charset", replyId.matches(Regex("^[A-Za-z0-9_-]{8,48}$")))
        assertEquals(parentId, SocialFeedService.parseParentCommentIdFromId(replyId))

        // Replying to a reply always flattens to the root top-level comment
        val replyToReplyId = SocialFeedService.buildReplyCommentId(replyId, nonceOverride = "Zz9Yy8Xx7W")
        assertEquals(parentId, SocialFeedService.parseParentCommentIdFromId(replyToReplyId))

        // Top-level comment IDs must not be mistaken for replies
        assertEquals("", SocialFeedService.parseParentCommentIdFromId(parentId))
        assertEquals("", SocialFeedService.parseParentCommentIdFromId("c_1234567890abcd"))
    }

    @Test
    fun commentReplyMentionComposeAndExtract_preservesSingleHandleAndClampsLength() {
        assertEquals("@ayse Çok şık olmuş!", SocialFeedService.composeReplyStoredText("Çok şık olmuş!", "ayse"))
        assertEquals("@ayse Çok şık olmuş!", SocialFeedService.composeReplyStoredText("@ayse Çok şık olmuş!", "@ayse"))
        assertEquals("@ayse", SocialFeedService.composeReplyStoredText("", "ayse"))
        val longText = "a".repeat(600)
        assertEquals(500, SocialFeedService.composeReplyStoredText(longText, "ayse").length)

        val (mention, body) = SocialFeedService.extractLeadingReplyMention("@ayse Harika kombin!", isReply = true)
        assertEquals("@ayse", mention)
        assertEquals("Harika kombin!", body)

        val (mediaMention, mediaBody) = SocialFeedService.extractLeadingReplyMention("@ayse", isReply = true)
        assertEquals("@ayse", mediaMention)
        assertEquals("", mediaBody)

        // Top-level comment starting with @handle must NOT be stripped
        val (topMention, topBody) = SocialFeedService.extractLeadingReplyMention("@ayse selam", isReply = false)
        assertEquals(null, topMention)
        assertEquals("@ayse selam", topBody)
    }

    @Test
    fun commentThreading_groupsRepliesChronologicallyAndPromotesOrphans() {
        fun mk(id: String, ts: Long, text: String = "hi", parentId: String = "", mediaType: String = "none") =
            PostCommentData(
                commentId = id,
                postId = "p_12345678",
                authorUid = "u_$id",
                authorUsername = "user_$id",
                authorDisplayName = "User $id",
                authorAvatar = "",
                text = text,
                mediaType = mediaType,
                mediaBase64 = "",
                mediaUrl = "",
                createdAtMs = ts,
                parentCommentId = parentId
            )

        val c1 = mk("c_parentOne00001", 1000L, "İlk yorum")
        val c2 = mk("c_parentTwo00002", 2000L, "İkinci yorum")
        val r1 = mk(SocialFeedService.buildReplyCommentId(c1.commentId, "1111111111"), 3000L, "@user_1 yanıt 1")
        val r2 = mk(SocialFeedService.buildReplyCommentId(c1.commentId, "2222222222"), 1500L, "@user_1 yanıt 0")
        val orphan = mk(SocialFeedService.buildReplyCommentId("c_deletedParent1", "3333333333"), 2500L, "@old sahipsiz yanıt")

        val threads = SocialFeedService.buildCommentThreads(listOf(c2, r1, c1, orphan, r2))
        assertEquals(3, threads.size)
        assertEquals(c1.commentId, threads[0].parent.commentId)
        assertEquals(listOf(r2.commentId, r1.commentId), threads[0].replies.map { it.commentId })
        assertEquals(c2.commentId, threads[1].parent.commentId)
        assertTrue(threads[1].replies.isEmpty())
        assertEquals(orphan.commentId, threads[2].parent.commentId)
        assertTrue(threads[2].replies.isEmpty())

        // Total count matches exact flat input
        assertEquals(5, threads.sumOf { 1 + it.replies.size })

        // Expansion threshold: <= 2 auto-expanded, >= 3 collapsed unless overridden
        assertTrue(SocialFeedService.isCommentThreadExpanded(c1.commentId, 2, emptyMap()))
        assertFalse(SocialFeedService.isCommentThreadExpanded(c1.commentId, 3, emptyMap()))
        assertTrue(SocialFeedService.isCommentThreadExpanded(c1.commentId, 3, mapOf(c1.commentId to true)))
        assertFalse(SocialFeedService.isCommentThreadExpanded(c1.commentId, 1, mapOf(c1.commentId to false)))

        // Reply notification helpers & preview snippet formatting
        assertTrue(SocialFeedService.isCommentReplyNotification("post_comment", "↩ Teşekkürler!"))
        assertFalse(SocialFeedService.isCommentReplyNotification("post_comment", "Normal yorum"))
        assertEquals("Teşekkürler!", SocialFeedService.stripCommentReplyPrefix("↩ Teşekkürler!"))
        assertEquals("yanıt 1", SocialFeedService.formatReplyPreviewSnippet(r1, isTurkish = true))
        assertEquals("[Fotoğraf]", SocialFeedService.formatReplyPreviewSnippet(mk("c_img0000000001", 10L, "", "", "image"), isTurkish = true))
        assertEquals("[Photo]", SocialFeedService.formatReplyPreviewSnippet(mk("c_img0000000002", 10L, "", "", "image"), isTurkish = false))
        assertEquals("[GIF]", SocialFeedService.formatReplyPreviewSnippet(mk("c_gif0000000001", 10L, "", "", "gif"), isTurkish = true))
    }

    @Test
    fun commentLikes_compactCountFormatterMatchesTrAndEn() {
        assertEquals("", SocialFeedService.formatCompactLikeCount(0, isTurkish = true))
        assertEquals("", SocialFeedService.formatCompactLikeCount(-5, isTurkish = false))
        assertEquals("1", SocialFeedService.formatCompactLikeCount(1, isTurkish = true))
        assertEquals("12", SocialFeedService.formatCompactLikeCount(12, isTurkish = false))
        assertEquals("999", SocialFeedService.formatCompactLikeCount(999, isTurkish = true))
        assertEquals("1B", SocialFeedService.formatCompactLikeCount(1000, isTurkish = true))
        assertEquals("1K", SocialFeedService.formatCompactLikeCount(1000, isTurkish = false))
        assertEquals("1,2B", SocialFeedService.formatCompactLikeCount(1200, isTurkish = true))
        assertEquals("1.2K", SocialFeedService.formatCompactLikeCount(1200, isTurkish = false))
        assertEquals("12,5B", SocialFeedService.formatCompactLikeCount(12500, isTurkish = true))
        assertEquals("12.5K", SocialFeedService.formatCompactLikeCount(12500, isTurkish = false))
        assertEquals("120B", SocialFeedService.formatCompactLikeCount(120000, isTurkish = true))
        assertEquals("120K", SocialFeedService.formatCompactLikeCount(120000, isTurkish = false))
        assertEquals("1,5M", SocialFeedService.formatCompactLikeCount(1500000, isTurkish = true))
        assertEquals("1.5M", SocialFeedService.formatCompactLikeCount(1500000, isTurkish = false))
    }

    @Test
    fun commentLikes_aggregationOptimisticRollbackAndSpamLockWorkForCommentsAndReplies() = runBlocking {
        val parentId = "c_parentOne00001"
        val replyId = SocialFeedService.buildReplyCommentId(parentId, nonceOverride = "Aa1Bb2Cc3D")

        // Aggregation deduplicates UIDs per comment and computes likedByMe
        val aggregated = SocialFeedService.aggregateCommentLikes(
            records = listOf(
                parentId to "u_alice",
                parentId to "u_me",
                parentId to "u_me", // duplicate ignored
                replyId to "u_bob"
            ),
            myUid = "u_me"
        )
        assertEquals(CommentLikeState(count = 2, likedByMe = true), aggregated[parentId])
        assertEquals(CommentLikeState(count = 1, likedByMe = false), aggregated[replyId])

        // Optimistic toggle never produces negative count
        assertEquals(CommentLikeState(count = 1, likedByMe = true), SocialFeedService.applyOptimisticCommentLike(CommentLikeState(0, false)))
        assertEquals(CommentLikeState(count = 0, likedByMe = false), SocialFeedService.applyOptimisticCommentLike(CommentLikeState(1, true)))
        assertEquals(CommentLikeState(count = 0, likedByMe = false), SocialFeedService.applyOptimisticCommentLike(CommentLikeState(0, true)))

        // Happy path + rollback on failure + per-comment spam lock (independent across parent & reply)
        val states = mutableMapOf(
            parentId to CommentLikeState(count = 2, likedByMe = false),
            replyId to CommentLikeState(count = 0, likedByMe = false)
        )
        val inFlight = mutableSetOf<String>()

        // 1) Rollback when server rejects (e.g. 403 / network error)
        val failedRes = SocialFeedService.executeOptimisticCommentLikeToggle(
            commentId = parentId,
            states = states,
            inFlight = inFlight
        ) { desired ->
            assertTrue(desired)
            // Optimistic state is already visible while request is in-flight
            assertEquals(CommentLikeState(count = 3, likedByMe = true), states[parentId])
            Result.failure(IllegalStateException("403"))
        }
        assertTrue(failedRes!!.isFailure)
        assertEquals(CommentLikeState(count = 2, likedByMe = false), states[parentId])
        assertFalse(parentId in inFlight)

        // 2) Rapid double-tap spam protection on same comment; concurrent toggle on reply still runs
        val gate = CompletableDeferred<Unit>()
        var parentServerCalls = 0
        var replyServerCalls = 0

        val firstTap = async {
            SocialFeedService.executeOptimisticCommentLikeToggle(
                commentId = parentId,
                states = states,
                inFlight = inFlight
            ) { desired ->
                parentServerCalls++
                gate.await()
                Result.success(desired)
            }
        }
        // Wait until firstTap holds lock
        while (parentId !in inFlight) {
            kotlinx.coroutines.yield()
        }
        // Second rapid tap on SAME comment is dropped by in-flight lock
        val duplicateTap = SocialFeedService.executeOptimisticCommentLikeToggle(
            commentId = parentId,
            states = states,
            inFlight = inFlight
        ) { desired ->
            parentServerCalls++
            Result.success(desired)
        }
        assertNull(duplicateTap)

        // Concurrent tap on REPLY succeeds independently
        val replyTap = SocialFeedService.executeOptimisticCommentLikeToggle(
            commentId = replyId,
            states = states,
            inFlight = inFlight
        ) { desired ->
            replyServerCalls++
            Result.success(desired)
        }
        assertTrue(replyTap!!.isSuccess)
        assertEquals(CommentLikeState(count = 1, likedByMe = true), states[replyId])

        gate.complete(Unit)
        val firstOutcome = firstTap.await()
        assertTrue(firstOutcome!!.isSuccess)
        assertEquals(1, parentServerCalls)
        assertEquals(1, replyServerCalls)
        assertEquals(CommentLikeState(count = 3, likedByMe = true), states[parentId])
        assertTrue(inFlight.isEmpty())
    }

    @Test
    fun commentLikeNotification_skipsOwnCommentDeduplicatesAndParsesPrefix() {
        val sentKeys = mutableSetOf<String>()
        val cid = "c_parentOne00001"

        // Own comment -> NEVER notify
        assertFalse(SocialFeedService.shouldSendCommentLikeNotification("u_me", "u_me", sentKeys, cid))

        // Other user's comment -> notify once, then deduplicate repeat like/unlike cycles
        assertTrue(SocialFeedService.shouldSendCommentLikeNotification("u_me", "u_other", sentKeys, cid))
        sentKeys.add("u_me_$cid")
        assertFalse(SocialFeedService.shouldSendCommentLikeNotification("u_me", "u_other", sentKeys, cid))

        // Deterministic notification ID format & stability
        val nid1 = SocialFeedService.buildCommentLikeNotifId("u_me", cid)
        val nid2 = SocialFeedService.buildCommentLikeNotifId("u_me", cid)
        val nidOther = SocialFeedService.buildCommentLikeNotifId("u_me", "c_otherComment99")
        assertEquals(nid1, nid2)
        assertNotEquals(nid1, nidOther)
        assertTrue(nid1.startsWith("cl_"))
        assertTrue(nid1.matches(Regex("^[A-Za-z0-9_-]{8,48}$")))

        // Notification classification with deterministic ID prevents false positives on post captions starting with "♥ "
        assertTrue(SocialFeedService.isCommentLikeNotification("post_like", "♥ Çok yakışmış!", nid1))
        assertTrue(SocialFeedService.isCommentLikeNotification("post_like", "♥ ", nid1))
        assertTrue(SocialFeedService.isCommentLikeNotification("comment_like", "Çok yakışmış!", "n_abc1234567890"))
        assertFalse(SocialFeedService.isCommentLikeNotification("post_like", "♥ Benim gönderim", "n_abc1234567890"))
        assertFalse(SocialFeedService.isCommentLikeNotification("post_like", "Gönderini beğendi", "n_abc1234567890"))
        assertEquals("Çok yakışmış!", SocialFeedService.stripCommentLikePrefix("♥ Çok yakışmış!"))
        assertEquals("", SocialFeedService.stripCommentLikePrefix("♥"))
        assertEquals("[Photo]", SocialFeedService.localizeNotificationSnippet("[Fotoğraf]", isTurkish = false))
        assertEquals("[Fotoğraf]", SocialFeedService.localizeNotificationSnippet("[Photo]", isTurkish = true))
    }
}
