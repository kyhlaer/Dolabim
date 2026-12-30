package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.AnimatedGifGenerator
import com.dresskit.wardrobe.data.BanStatusRecord
import com.dresskit.wardrobe.data.ContentModerationEngine
import com.dresskit.wardrobe.data.SafetyAndModerationService
import com.dresskit.wardrobe.data.UgcReportRecord
import com.dresskit.wardrobe.data.UserQuotaRecord
import com.dresskit.wardrobe.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModerationAndSafetyUnitTest {

    @Test
    fun moderation_blocksBypassTricksAndProfanity_allowsSafeTrAndEnWords() {
        val blockedInputs = listOf(
            "s\u200Bi\u200Bk\u200Bt\u200Bi\u200Br git",
            "оrоspu çocuğu", // Cyrillic 'о'
            "f\u03C5ck you", // Greek upsilon 'υ' -> 'u'
            "\u0443arrak", // Cyrillic 'у' -> 'y'
            "51kt1r",
            "0r0spu",
            "f@ck",
            "s.i.k",
            "a-m-k",
            "f_u_c_k",
            "o r o s p u",
            "siiiiktir",
            "fuuuuck",
            "kendini öldür",
            "kill yourself",
            "deneme bonusu hemen al",
            "freespin kazanmak icin tikla",
            "bit.ly/free-bonus-123",
            "aaaaaaaaaaaaa",
            "k\u0301\u0302\u0303\u0304zalgo"
        )
        for (sample in blockedInputs) {
            val res = ContentModerationEngine.moderateText(sample, lang = AppLanguage.TR)
            assertFalse("Expected blocked: $sample", res.allowed)
            assertTrue("Expected message for: $sample", res.message.isNotBlank())
        }

        val safeInputs = listOf(
            "Çok şık bir kombin olmuş!",
            "Salatalık yeşili gömlek çok yakışmış",
            "Sıkıntı yok, askılı bluz ve baskılı tişört harika",
            "Amblem detayı ve kısık ışıkta etek rengi mükemmel",
            "Kasıtlı olarak oversize tercih ettim",
            "Classic cocktail dress from Scunthorpe",
            "Assassin's Creed vintage hoodie",
            "Minimalist streetwear class look"
        )
        for (sample in safeInputs) {
            val res = ContentModerationEngine.moderateText(sample, lang = AppLanguage.TR)
            assertTrue("False positive on safe text: '$sample' (${res.category})", res.allowed)
        }
    }

    @Test
    fun moderation_blocksAllReservedUsernames_allowsCleanUsernames() {
        val expectedReserved = listOf(
            "admin", "administrator", "mod", "moderator", "dolabim", "dresskit",
            "support", "destek", "official", "resmi", "system", "sistem", "root",
            "staff", "help", "yardim", "security", "guvenlik", "kyhlaer", "kyhrae",
            "info", "contact", "iletisim", "privacy", "gizlilik", "terms", "kurallar"
        )
        assertEquals(27, ContentModerationEngine.RESERVED_USERNAMES.size)
        for (u in expectedReserved) {
            assertTrue("Expected reserved: $u", ContentModerationEngine.isReservedUsername(u))
            assertFalse("Expected validation rejection: $u", ContentModerationEngine.validateUsernameModeration(u).allowed)
        }
        assertFalse(ContentModerationEngine.isReservedUsername("ali_stil99"))
        assertTrue(ContentModerationEngine.validateUsernameModeration("ali_stil99").allowed)
        assertTrue(ContentModerationEngine.validateUsernameModeration("sik_kombin").allowed.not())
    }

    @Test
    fun firestoreQuota_enforcesExact11Fields_twoStepDayRolloverAndImmutableConsent() {
        val yesterday = UserQuotaRecord(
            uid = "u123",
            dayKey = "2026-12-28",
            dailyPostCount = 3,
            dailyVideoPostCount = 1,
            dailyBorrowCount = 5,
            dailyReportCount = 4,
            lastPostAtMs = 1798400000000L,
            lastCommentAtMs = 1798400100000L,
            lastDmAtMs = 1798400200000L,
            communityGuidelinesAcceptedAtMs = 1798300000000L,
            updatedAtMs = 1798400200000L
        )
        val todayMs = 1798545600000L // 2026-12-29 UTC
        val (rolloverReset, nextDoc) = SafetyAndModerationService.computeQuotaTransition(
            existing = yesterday,
            uid = "u123",
            nowMs = todayMs
        ) { cur, t ->
            cur.copy(
                dailyPostCount = cur.dailyPostCount + 1,
                lastPostAtMs = maxOf(cur.lastPostAtMs, t),
                communityGuidelinesAcceptedAtMs = 0L, // attempt to overwrite must be ignored
                updatedAtMs = t
            )
        }

        // Step 1 reset doc zeros daily counts while preserving monotonic last*AtMs and immutable consent
        assertNotNull(rolloverReset)
        assertEquals("2026-12-29", rolloverReset!!.dayKey)
        assertEquals(0, rolloverReset.dailyPostCount)
        assertEquals(0, rolloverReset.dailyVideoPostCount)
        assertEquals(0, rolloverReset.dailyBorrowCount)
        assertEquals(0, rolloverReset.dailyReportCount)
        assertEquals(yesterday.lastPostAtMs, rolloverReset.lastPostAtMs)
        assertEquals(yesterday.lastCommentAtMs, rolloverReset.lastCommentAtMs)
        assertEquals(yesterday.lastDmAtMs, rolloverReset.lastDmAtMs)
        assertEquals(yesterday.communityGuidelinesAcceptedAtMs, rolloverReset.communityGuidelinesAcceptedAtMs)

        // Step 2 next doc increments post count to 1, stays monotonic, keeps immutable consent
        assertEquals("2026-12-29", nextDoc.dayKey)
        assertEquals(1, nextDoc.dailyPostCount)
        assertEquals(todayMs, nextDoc.lastPostAtMs)
        assertEquals(yesterday.communityGuidelinesAcceptedAtMs, nextDoc.communityGuidelinesAcceptedAtMs)

        // Exact 11 fields in serialized Firestore map
        val fieldMap = SafetyAndModerationService.buildUserQuotaFieldMap(nextDoc)
        assertEquals(11, fieldMap.size)
        assertEquals(
            setOf(
                "uid", "dayKey", "dailyPostCount", "dailyVideoPostCount", "dailyBorrowCount",
                "dailyReportCount", "lastPostAtMs", "lastCommentAtMs", "lastDmAtMs",
                "communityGuidelinesAcceptedAtMs", "updatedAtMs"
            ),
            fieldMap.keys
        )
    }

    @Test
    fun firestoreReportAndBan_matchExactFieldSchemas() {
        val now = 1798545600000L
        val rep = UgcReportRecord(
            reportId = "rep_1798545600000_abcdef",
            reporterUid = "uid_a",
            reporterUsername = "alice",
            targetType = "post",
            targetId = "p_12345678",
            targetOwnerUid = "uid_b",
            targetOwnerUsername = "bob",
            convId = "",
            reason = "harassment",
            details = "Uygunsuz yorum",
            snapshotText = "test",
            status = "open",
            createdAtMs = now,
            updatedAtMs = now
        )
        val fields = SafetyAndModerationService.buildReportFieldMap(rep)
        assertEquals(14, fields.size)
        assertEquals(
            setOf(
                "reportId", "reporterUid", "reporterUsername", "targetType", "targetId",
                "targetOwnerUid", "targetOwnerUsername", "convId", "reason", "details",
                "snapshotText", "status", "createdAtMs", "updatedAtMs"
            ),
            fields.keys
        )
        assertEquals("open", fields["status"])

        val permBan = BanStatusRecord("u1", "banned", "Spam", 0L, now - 1000, now, "admin")
        assertTrue(SafetyAndModerationService.isBanActive(permBan, now))
        assertTrue(SafetyAndModerationService.formatBanStatusMessage(permBan, AppLanguage.TR, now).contains("Kalıcı"))

        val expiredMute = BanStatusRecord("u1", "muted", "Spam", now - 5000, now - 10000, now - 10000, "admin")
        assertFalse(SafetyAndModerationService.isBanActive(expiredMute, now))
        assertEquals("", SafetyAndModerationService.formatBanStatusMessage(expiredMute, AppLanguage.TR, now))

        val activeMute = BanStatusRecord("u1", "muted", "Spam", now + 60_000, now, now, "admin")
        assertTrue(SafetyAndModerationService.isBanActive(activeMute, now))
        assertTrue(SafetyAndModerationService.formatBanStatusMessage(activeMute, AppLanguage.EN, now).contains("muted"))
    }

    @Test
    fun mediaGuards_enforceStrictMagicBytesAndSafeGifUrls() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val webp = "RIFF\u0000\u0000\u0000\u0000WEBP".toByteArray(Charsets.US_ASCII)
        val gif = "GIF89a\u0001\u0000".toByteArray(Charsets.US_ASCII)
        val svg = "<svg xmlns='http://www.w3.org/2000/svg'></svg>".toByteArray(Charsets.UTF_8)
        val html = "<!DOCTYPE html><html></html>".toByteArray(Charsets.UTF_8)
        val zip = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

        assertTrue(SafetyAndModerationService.hasStrictSocialImageMagicBytes(jpeg, allowGif = false))
        assertTrue(SafetyAndModerationService.hasStrictSocialImageMagicBytes(png, allowGif = false))
        assertTrue(SafetyAndModerationService.hasStrictSocialImageMagicBytes(webp, allowGif = false))
        assertFalse(SafetyAndModerationService.hasStrictSocialImageMagicBytes(gif, allowGif = false))
        assertTrue(SafetyAndModerationService.hasStrictSocialImageMagicBytes(gif, allowGif = true))
        assertFalse(SafetyAndModerationService.hasStrictSocialImageMagicBytes(svg, allowGif = true))
        assertFalse(SafetyAndModerationService.hasStrictSocialImageMagicBytes(html, allowGif = true))
        assertFalse(SafetyAndModerationService.hasStrictSocialImageMagicBytes(zip, allowGif = true))

        assertTrue(AnimatedGifGenerator.isSafeExternalGifUrl("https://media.tenor.com/abc123/style.gif"))
        assertTrue(AnimatedGifGenerator.isSafeExternalGifUrl("https://media.giphy.com/media/xyz/giphy.gif"))
        assertFalse(AnimatedGifGenerator.isSafeExternalGifUrl("https://media.tenor.com/abc/bad.svg"))
        assertFalse(AnimatedGifGenerator.isSafeExternalGifUrl("https://media.tenor.com/abc/page.html"))
        assertFalse(AnimatedGifGenerator.isSafeExternalGifUrl("javascript:alert(1)"))
        assertFalse(AnimatedGifGenerator.isSafeExternalGifUrl("data:image/svg+xml;base64,PHN2Zz4="))
        assertFalse(AnimatedGifGenerator.isSafeExternalGifUrl("http://media.tenor.com/abc/style.gif"))
        assertNull(SafetyAndModerationService.parseBanDoc(null))
    }
}
