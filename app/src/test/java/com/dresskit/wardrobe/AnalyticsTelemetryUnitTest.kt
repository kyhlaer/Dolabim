package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.AnalyticsService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyticsTelemetryUnitTest {

    @Test
    fun `distributionChannel maps play and github flavors to 1 to 1 telemetry contract`() {
        assertEquals("play_store", AnalyticsService.resolveDistributionChannel("play"))
        assertEquals("github_apk", AnalyticsService.resolveDistributionChannel("github"))
        val expectedActive = if (BuildConfig.DISTRIBUTION_CHANNEL == "play") "play_store" else "github_apk"
        assertEquals(expectedActive, AnalyticsService.resolveDistributionChannel())
    }

    @Test
    fun `trafficSource maps app launch and deep link cleanly without raw URLs`() {
        assertEquals("app_direct", AnalyticsService.resolveTrafficSource(hasDeepLink = false))
        assertEquals("deep_link", AnalyticsService.resolveTrafficSource(hasDeepLink = true))
    }

    @Test
    fun `startupMs clamps into 0 to 60000 range`() {
        assertEquals(0, AnalyticsService.clampStartupMs(-250L))
        assertEquals(0, AnalyticsService.clampStartupMs(0L))
        assertEquals(1340, AnalyticsService.clampStartupMs(1340L))
        assertEquals(60000, AnalyticsService.clampStartupMs(120000L))
    }

    @Test
    fun `formFactor classifies phone, tablet, and desktop consistently`() {
        assertEquals("phone", AnalyticsService.resolveFormFactor(widthDp = 390, isTouchDevice = true))
        assertEquals("phone", AnalyticsService.resolveFormFactor(widthDp = 599, isTouchDevice = false))
        assertEquals("tablet", AnalyticsService.resolveFormFactor(widthDp = 600, isTouchDevice = true))
        assertEquals("tablet", AnalyticsService.resolveFormFactor(widthDp = 840, isTouchDevice = false))
        assertEquals("tablet", AnalyticsService.resolveFormFactor(widthDp = 1280, isTouchDevice = true))
        assertEquals("desktop", AnalyticsService.resolveFormFactor(widthDp = 1280, isTouchDevice = false))
    }

    @Test
    fun `language is always normalized to clean uppercase code`() {
        assertEquals("TR", AnalyticsService.normalizeLanguageCode("tr"))
        assertEquals("EN", AnalyticsService.normalizeLanguageCode("en"))
        assertEquals("TR", AnalyticsService.normalizeLanguageCode("tr-TR"))
        assertEquals("EN", AnalyticsService.normalizeLanguageCode("en_US"))
        assertEquals("TR", AnalyticsService.normalizeLanguageCode(""))
        assertEquals("TR", AnalyticsService.normalizeLanguageCode(null))
    }

    @Test
    fun `geo normalization converts Turkish districts and ASCII names to clean provinces`() {
        val kepez = AnalyticsService.normalizeGeoResult(
            country = "Turkey",
            countryCode = "TR",
            region = "Antalya",
            city = "Kepez"
        )
        assertEquals("Türkiye", kepez.country)
        assertEquals("Antalya", kepez.city)
        assertEquals("Antalya", kepez.region)

        val sehzadeler = AnalyticsService.normalizeGeoResult(
            country = "Turkiye",
            countryCode = "",
            region = "",
            city = "Sehzadeler"
        )
        assertEquals("Türkiye", sehzadeler.country)
        assertEquals("Manisa", sehzadeler.city)
        assertEquals("Manisa", sehzadeler.region)

        val kocasinan = AnalyticsService.normalizeGeoResult(
            country = "Turkey",
            countryCode = "TR",
            region = "",
            city = "Kocasinan"
        )
        assertEquals("Türkiye", kocasinan.country)
        assertEquals("Kayseri", kocasinan.city)
        assertEquals("Kayseri", kocasinan.region)

        val izmir = AnalyticsService.normalizeGeoResult(
            country = "Turkey",
            countryCode = "TR",
            region = "Izmir Province",
            city = "Bornova"
        )
        assertEquals("Türkiye", izmir.country)
        assertEquals("İzmir", izmir.city)
        assertEquals("İzmir", izmir.region)

        val foreign = AnalyticsService.normalizeGeoResult(
            country = "Germany",
            countryCode = "DE",
            region = "Bavaria",
            city = "Munich"
        )
        assertEquals("Germany", foreign.country)
        assertEquals("Munich", foreign.city)
        assertEquals("Bavaria", foreign.region)
    }

    @Test
    fun `fetchGeoWithFallback uses worker geo first and falls back cleanly on error`() {
        val primary = AnalyticsService.fetchGeoWithFallback(
            primaryFetcher = {
                """{"ok":true,"province":"İzmir","city":"İzmir","region":"İzmir","country":"Türkiye","countryCode":"TR","timezone":"Europe/Istanbul","source":"cloudflare_geo"}"""
            },
            fallbackFetcher = { error("Fallback must not be called when primary succeeds") }
        )
        assertNotNull(primary)
        assertEquals("Türkiye", primary?.country)
        assertEquals("İzmir", primary?.city)
        assertEquals("İzmir", primary?.region)

        val fallback = AnalyticsService.fetchGeoWithFallback(
            primaryFetcher = { null },
            fallbackFetcher = {
                """{"success":true,"country":"Turkey","country_code":"TR","region":"Antalya","city":"Kepez"}"""
            }
        )
        assertNotNull(fallback)
        assertEquals("Türkiye", fallback?.country)
        assertEquals("Antalya", fallback?.city)
        assertEquals("Antalya", fallback?.region)

        val bothFailed = AnalyticsService.fetchGeoWithFallback(
            primaryFetcher = { null },
            fallbackFetcher = { """{"success":false}""" }
        )
        assertNull(bothFailed)
    }

    @Test
    fun `device and session schema maps carry 1 to 1 extended telemetry fields and strip cleanly on 403`() {
        val uid = "user_TelTest01"
        val sessionId = "${uid}_1764000000000"
        val devMap = AnalyticsService.buildDeviceSchemaMap(
            uid = uid,
            anonTag = "A-TEST",
            platform = "android",
            appVersion = "v1.43.312",
            deviceModel = "Pixel 9",
            osInfo = "Android 15",
            screenSize = "1080x2424",
            language = "tr",
            theme = "MODERN",
            timezone = "Europe/Istanbul",
            country = "Türkiye",
            city = "İzmir",
            region = "İzmir",
            firstSeenAtMs = 1764000000000L,
            lastSeenAtMs = 1764000010000L,
            sessionCount = 3,
            totalDurationSec = 120L,
            activeSessionId = sessionId,
            lastTab = "outfits",
            isOnline = true,
            wardrobeItemCount = 18,
            wishlistCount = 4,
            outfitCount = 7,
            lifetimeFeatureCounts = mapOf("whats_new_open" to 1),
            lifetimeTabSeconds = mapOf("outfits" to 40),
            lifetimeFeatureSeconds = emptyMap(),
            errorCount = 0,
            lastError = "",
            profileUsername = "stylist",
            distributionChannel = "play_store",
            trafficSource = "app_direct",
            startupMs = 1280,
            formFactor = "phone"
        )
        assertEquals("1.43.312", devMap["appVersion"])
        assertEquals("TR", devMap["language"])
        assertEquals(7L, devMap["outfitCount"])
        assertEquals("play_store", devMap["distributionChannel"])
        assertEquals("app_direct", devMap["trafficSource"])
        assertEquals(1280L, devMap["startupMs"])
        assertEquals("phone", devMap["formFactor"])

        val stripped = AnalyticsService.stripExtendedSchemaFields(devMap)
        assertFalse(stripped.containsKey("distributionChannel"))
        assertFalse(stripped.containsKey("trafficSource"))
        assertFalse(stripped.containsKey("startupMs"))
        assertFalse(stripped.containsKey("formFactor"))
        assertTrue(stripped.containsKey("profileUsername"))
        assertEquals(7L, stripped["outfitCount"])

        val sessMap = AnalyticsService.buildSessionSchemaMap(
            uid = uid,
            sessionId = sessionId,
            anonTag = "A-TEST",
            platform = "android",
            appVersion = "",
            deviceModel = "Pixel 9",
            osInfo = "Android 15",
            screenSize = "1080x2424",
            language = "en",
            theme = "MODERN_DARK",
            timezone = "Europe/Istanbul",
            country = "Türkiye",
            city = "İstanbul",
            region = "İstanbul",
            entrySource = "deep_link",
            networkType = "wifi",
            startedAtMs = 1764000000000L,
            lastActiveAtMs = 1764000020000L,
            durationSec = 20,
            activeTab = "outfits",
            isOnline = true,
            tabSeconds = mapOf("outfits" to 20),
            featureCounts = mapOf("media_moderation_pass" to 1, "item_detail_modal_open" to 2),
            featureSeconds = emptyMap(),
            recentEvents = listOf("1764000000000|feature|media_moderation_pass|post"),
            wardrobeStats = mapOf("items" to 18, "wishlist" to 4, "outfits" to 7),
            distributionChannel = "github_apk",
            trafficSource = "deep_link",
            startupMs = 950,
            formFactor = "tablet"
        )
        assertEquals("1.43.312", sessMap["appVersion"])
        assertEquals("EN", sessMap["language"])
        assertEquals("github_apk", sessMap["distributionChannel"])
        assertEquals("deep_link", sessMap["trafficSource"])
        assertEquals(950L, sessMap["startupMs"])
        assertEquals("tablet", sessMap["formFactor"])
        @Suppress("UNCHECKED_CAST")
        val wStats = sessMap["wardrobeStats"] as Map<String, Int>
        assertEquals(7, wStats["outfits"])
    }
}
