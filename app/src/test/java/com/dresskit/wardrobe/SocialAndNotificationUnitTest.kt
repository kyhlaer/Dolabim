package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.SocialFeedService
import com.dresskit.wardrobe.data.SocialNotificationService
import com.dresskit.wardrobe.model.SocialNotificationData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
