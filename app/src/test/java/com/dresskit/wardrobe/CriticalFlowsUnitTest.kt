package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.BackupManager
import com.dresskit.wardrobe.data.PersonalColorAnalyzer
import com.dresskit.wardrobe.data.SocialFeedService
import com.dresskit.wardrobe.data.SocialNotificationService
import com.dresskit.wardrobe.data.SocialProfileService
import com.dresskit.wardrobe.data.WardrobeRepository
import com.dresskit.wardrobe.data.requireSocialRead
import com.dresskit.wardrobe.data.socialQueryRows
import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.FollowRelation
import com.dresskit.wardrobe.model.PublicProfileHeader
import com.dresskit.wardrobe.model.SocialNotificationData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CriticalFlowsUnitTest {

    private fun filledArgbPixels(w: Int, h: Int, r: Int, g: Int, b: Int, a: Int = 255): IntArray {
        val px = ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
        return IntArray(w * h) { px }
    }

    @Test
    fun skinExtraction_handlesWarmCoolDeepShadowAndExtremeInputs() {
        val scenarios = listOf(
            "warm_cast" to Triple(245, 195, 120),
            "cool_cast" to Triple(140, 145, 180),
            "deep_skin" to Triple(72, 46, 34),
            "shadowed_dark" to Triple(24, 18, 14),
            "overexposed_bright" to Triple(250, 245, 240)
        )

        scenarios.forEach { (label, rgb) ->
            val pixels = filledArgbPixels(40, 40, rgb.first, rgb.second, rgb.third)
            val samples = PersonalColorAnalyzer.extractSkinSamplesFromPixels(
                width = 40,
                height = 40,
                pixels = pixels
            )
            assertTrue("$label should extract non-empty skin samples", samples.isNotEmpty())
            val profile = PersonalColorAnalyzer.analyzeSkinSamples(
                skinRgb = samples,
                ambientRgb = rgb,
                lang = AppLanguage.TR
            )
            assertTrue("$label flattering colors empty", profile.flatteringColors.isNotEmpty())
            assertTrue("$label avoid colors empty", profile.avoidColors.isNotEmpty())
            assertTrue("$label summary blank", profile.summaryText.isNotBlank())
        }
    }

    @Test
    fun backupHelpers_parseAndroidAndWebHexes_andRejectPathTraversal() {
        // Hex parsing handles Android numeric Long and Web "#RRGGBB" / "#AARRGGBB" strings
        assertEquals(0xFF1A2B3CL, WardrobeRepository.parseExtractedHex(0xFF1A2B3CL))
        assertEquals(0xFF1A2B3CL, WardrobeRepository.parseExtractedHex("#1A2B3C"))
        assertEquals(0xFF1A2B3CL, WardrobeRepository.parseExtractedHex("1a2b3c"))
        assertEquals(0x801A2B3CL, WardrobeRepository.parseExtractedHex("#801A2B3C"))
        assertNull(WardrobeRepository.parseExtractedHex("not_a_hex"))
        assertNull(WardrobeRepository.parseExtractedHex(null))

        // Restore photo file resolution allows safe keys and blocks traversal
        val tempRoot = Files.createTempDirectory("dresskit_backup_test").toFile()
        try {
            val photosDir = File(tempRoot, "photos").apply { mkdirs() }
            val safeJpg = BackupManager.resolveSafeRestorePhotoFile(photosDir, "orig_item_1.jpg")
            assertNotNull(safeJpg)
            assertEquals("orig_item_1.jpg", safeJpg?.name)

            val safeNoExt = BackupManager.resolveSafeRestorePhotoFile(photosDir, "bgrm_ph_42")
            assertNotNull(safeNoExt)
            assertEquals("bgrm_ph_42", safeNoExt?.name)

            assertNull(BackupManager.resolveSafeRestorePhotoFile(photosDir, "../wardrobe_data.json"))
            assertNull(BackupManager.resolveSafeRestorePhotoFile(photosDir, "..\\wardrobe_data.json"))
            assertNull(BackupManager.resolveSafeRestorePhotoFile(photosDir, "sub/file.jpg"))
            assertNull(BackupManager.resolveSafeRestorePhotoFile(photosDir, "sub\\file.jpg"))
            assertNull(BackupManager.resolveSafeRestorePhotoFile(photosDir, "/etc/passwd"))
            assertNull(BackupManager.resolveSafeRestorePhotoFile(photosDir, "C:\\Windows\\System32\\cmd.exe"))
            assertNull(BackupManager.resolveSafeRestorePhotoFile(photosDir, ".hidden"))
            assertNull(BackupManager.resolveSafeRestorePhotoFile(photosDir, "   "))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun notificationCursor_filtersReadOlderEqualAndAlreadyShown() {
        val baseNotif = SocialNotificationData(
            notifId = "n_200",
            targetUid = "user1",
            type = "post_like",
            fromUid = "user2",
            fromUsername = "ali",
            fromDisplayName = "Ali",
            fromAvatar = "",
            postId = "post1",
            postOwnerUid = "user1",
            previewText = "Beğendi",
            read = false,
            createdAtMs = 1_764_000_000_000L
        )
        val rows = listOf(
            baseNotif.copy(notifId = "n_read", read = true, createdAtMs = 1_764_000_010_000L),
            baseNotif.copy(notifId = "n_old", createdAtMs = 1_763_999_999_000L),
            baseNotif.copy(notifId = "n_100", createdAtMs = 1_764_000_000_000L), // <= lastId "n_150"
            baseNotif.copy(notifId = "n_200", createdAtMs = 1_764_000_000_000L), // > lastId "n_150"
            baseNotif.copy(notifId = "n_shown", createdAtMs = 1_764_000_020_000L),
            baseNotif.copy(notifId = "n_new", createdAtMs = 1_764_000_030_000L)
        )

        val fresh = SocialNotificationService.filterFreshNotifications(
            rows = rows,
            baselineMs = 1_764_000_000_000L,
            lastId = "n_150",
            shownIds = setOf("n_shown")
        )
        val ids = fresh.map { it.notifId }
        assertEquals(listOf("n_200", "n_new"), ids)
        assertFalse(ids.contains("n_read"))
        assertFalse(ids.contains("n_old"))
        assertFalse(ids.contains("n_100"))
        assertFalse(ids.contains("n_shown"))
    }

    @Test
    fun socialReadGuards_handleQuota429ServerErrorsAndStrictFallback() {
        requireSocialRead(200)
        requireSocialRead(204)

        try {
            requireSocialRead(429)
            fail("Expected 429 to throw IllegalStateException")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("429"))
        }

        try {
            requireSocialRead(0)
            fail("Expected 0 network failure to throw IllegalStateException")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("0"))
        }

        try {
            requireSocialRead(503)
            fail("Expected 503 to throw IllegalStateException")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("503"))
        }

        // strict = true propagates HTTP error; strict = false degrades cleanly without throwing
        assertNotNull(socialQueryRows(429, "{}", strict = false))
        assertNotNull(socialQueryRows(503, "not-json", strict = false))
        try {
            socialQueryRows(429, "{}", strict = true)
            fail("Expected strict 429 query to throw")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("429"))
        }
        try {
            socialQueryRows(503, "not-json", strict = true)
            fail("Expected strict 503 query to throw")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("503"))
        }
    }

    @Test
    fun notificationAction_routesByImmutableFromUidEvenAfterUsernameChange() {
        val base = SocialNotificationData(
            notifId = "n_change_1",
            targetUid = "my_uid_1",
            type = "follow_request",
            fromUid = "uid_sender_immutable_42",
            fromUsername = "old_deleted_handle",
            fromDisplayName = "Old Name",
            fromAvatar = "",
            postId = "",
            postOwnerUid = "",
            previewText = "seni takip etmek istedi",
            read = false,
            createdAtMs = 1_764_000_050_000L
        )

        listOf("follow_request", "follow_accepted", "new_follower").forEach { kind ->
            val act = SocialFeedService.resolveNotificationAction(base.copy(type = kind))
            assertEquals(SocialFeedService.NotificationAction.OpenProfile("uid_sender_immutable_42"), act)
        }

        listOf("dm_message", "dm_request", "dm_post_reply").forEach { kind ->
            val act = SocialFeedService.resolveNotificationAction(base.copy(type = kind))
            assertEquals(SocialFeedService.NotificationAction.OpenDm("uid_sender_immutable_42"), act)
        }

        val likeAct = SocialFeedService.resolveNotificationAction(
            base.copy(type = "post_like", postId = "p_abc1234567", postOwnerUid = "my_uid_1")
        )
        assertEquals(
            SocialFeedService.NotificationAction.OpenPost("p_abc1234567", "my_uid_1", "uid_sender_immutable_42"),
            likeAct
        )

        val commentAct = SocialFeedService.resolveNotificationAction(
            base.copy(type = "post_comment", postId = "p_xyz9876543", postOwnerUid = "")
        )
        assertEquals(
            SocialFeedService.NotificationAction.OpenPost("p_xyz9876543", "my_uid_1", "uid_sender_immutable_42"),
            commentAct
        )
    }

    @Test
    fun notificationHydration_refreshesStaleUsernameDisplayNameAndAvatarFromLiveProfiles() {
        val stale = SocialNotificationData(
            notifId = "n_1",
            targetUid = "me",
            type = "new_follower",
            fromUid = "uid_actor_1",
            fromUsername = "eski_ad",
            fromDisplayName = "Eski Ad",
            fromAvatar = "data:image/jpeg;base64,OLD",
            postId = "",
            postOwnerUid = "",
            previewText = "seni takip etmeye başladı",
            read = false,
            createdAtMs = 1_764_000_060_000L
        )
        val unmapped = stale.copy(notifId = "n_2", fromUid = "uid_missing_99", fromUsername = "legacy_user")
        val liveProfile = PublicProfileHeader(
            uid = "uid_actor_1",
            username = "yeni_ad",
            usernameLower = "yeni_ad",
            displayName = "Yeni İsim",
            bio = "Minimalist",
            avatarBase64 = "data:image/jpeg;base64,NEW",
            styleTags = listOf("Minimalist"),
            isPrivate = false,
            updatedAtMs = 1_764_000_070_000L
        )

        val hydrated = SocialFeedService.hydrateNotificationsWithProfiles(
            notifications = listOf(stale, unmapped),
            profilesByUid = mapOf("uid_actor_1" to liveProfile)
        )
        assertEquals(2, hydrated.size)
        assertEquals("uid_actor_1", hydrated[0].fromUid)
        assertEquals("yeni_ad", hydrated[0].fromUsername)
        assertEquals("Yeni İsim", hydrated[0].fromDisplayName)
        assertEquals("data:image/jpeg;base64,NEW", hydrated[0].fromAvatar)

        // Missing live profile preserves original notification values without crashing
        assertEquals("uid_missing_99", hydrated[1].fromUid)
        assertEquals("legacy_user", hydrated[1].fromUsername)
    }

    @Test
    fun profileBundleResilience_opensCleanlyWhenSubcollectionsOrSideQueriesFail() {
        val publicHeader = PublicProfileHeader(
            uid = "uid_target_1",
            username = "zeynep_style",
            usernameLower = "zeynep_style",
            displayName = "Zeynep",
            bio = "",
            avatarBase64 = "",
            styleTags = emptyList(),
            isPrivate = false,
            updatedAtMs = 1_764_000_080_000L
        )

        // Case 1: content/main missing, showcase PERMISSION_DENIED, blocks & follows fail -> header still opens!
        val degradedPublic = SocialProfileService.assembleProfileBundleResilient(
            myUid = "uid_viewer",
            header = publicHeader,
            blockedResult = Result.failure(IllegalStateException("403")),
            followersResult = Result.failure(IllegalStateException("429")),
            followingResult = Result.failure(IllegalStateException("503")),
            contentResult = Result.failure(IllegalStateException("404")),
            showcaseResult = Result.failure(IllegalStateException("PERMISSION_DENIED"))
        )
        assertEquals("uid_target_1", degradedPublic.header.uid)
        assertEquals("zeynep_style", degradedPublic.header.username)
        assertTrue(degradedPublic.canViewContent)
        assertNull(degradedPublic.content)
        assertTrue(degradedPublic.showcaseItems.isEmpty())
        assertEquals(0, degradedPublic.followersCount)
        assertFalse(degradedPublic.isBlockedByMe)
        assertFalse(degradedPublic.hasBlockedMe)

        // Case 2: private profile with PERMISSION_DENIED on subcollections -> lock state, header intact
        val privateHeader = publicHeader.copy(uid = "uid_priv_2", isPrivate = true)
        val lockedPrivate = SocialProfileService.assembleProfileBundleResilient(
            myUid = "uid_viewer",
            header = privateHeader,
            blockedResult = Result.success(emptySet<String>() to emptySet()),
            followersResult = Result.success(
                listOf(FollowRelation("uid_viewer_uid_priv_2", "uid_viewer", "uid_priv_2", "pending", 1L, 1L))
            ),
            followingResult = Result.success(emptyList()),
            contentResult = Result.failure(IllegalStateException("PERMISSION_DENIED")),
            showcaseResult = Result.failure(IllegalStateException("PERMISSION_DENIED"))
        )
        assertFalse(lockedPrivate.canViewContent)
        assertEquals("pending", lockedPrivate.followStatus)
        assertNull(lockedPrivate.content)
        assertTrue(lockedPrivate.showcaseItems.isEmpty())

        // Case 3: blocked user -> blocked flag set, counts hidden, header intact
        val blockedBundle = SocialProfileService.assembleProfileBundleResilient(
            myUid = "uid_viewer",
            header = publicHeader,
            blockedResult = Result.success(setOf("uid_target_1") to emptySet()),
            followersResult = Result.failure(IllegalStateException("skipped")),
            followingResult = Result.failure(IllegalStateException("skipped")),
            contentResult = Result.failure(IllegalStateException("skipped")),
            showcaseResult = Result.failure(IllegalStateException("skipped"))
        )
        assertTrue(blockedBundle.isBlockedByMe)
        assertFalse(blockedBundle.canViewContent)
        assertEquals(0, blockedBundle.followersCount)
    }
}
