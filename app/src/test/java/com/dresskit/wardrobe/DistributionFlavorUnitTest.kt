package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.AnalyticsService
import com.dresskit.wardrobe.data.AppUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DistributionFlavorUnitTest {

    @Test
    fun `BuildConfig distribution channel matches self updater flag and AppUpdateManager state`() {
        val channel = BuildConfig.DISTRIBUTION_CHANNEL
        assertTrue(
            "Unexpected distribution channel: $channel",
            channel == "github" || channel == "play"
        )
        assertEquals(channel == "github", BuildConfig.ENABLE_SELF_UPDATER)
        assertEquals(BuildConfig.ENABLE_SELF_UPDATER, AppUpdateManager.isSelfUpdaterEnabled)
        assertEquals(channel, AppUpdateManager.distributionChannel)
        assertEquals(BuildConfig.ENABLE_SELF_UPDATER, AppUpdateManager.shouldRunSelfUpdateFlow())
    }

    @Test
    fun `shouldRunSelfUpdateFlow enforces explicit flag override`() {
        assertTrue(AppUpdateManager.shouldRunSelfUpdateFlow(enabled = true))
        assertFalse(AppUpdateManager.shouldRunSelfUpdateFlow(enabled = false))
    }

    @Test
    fun `telemetry schema preserves Firestore android platform across all distribution flavors`() {
        val uid = "user_PlayFlavor01"
        val sessionId = "${uid}_1764000000000"
        val deviceMap = AnalyticsService.buildDeviceSchemaMap(
            uid = uid,
            anonTag = "A-PLAY",
            platform = "android",
            appVersion = BuildConfig.VERSION_NAME,
            deviceModel = "Pixel 9",
            osInfo = "Android 15",
            screenSize = "1080x2424",
            language = "TR",
            theme = "MODERN",
            timezone = "Europe/Istanbul",
            country = "Turkey",
            city = "Istanbul",
            region = "Marmara",
            firstSeenAtMs = 1764000000000L,
            lastSeenAtMs = 1764000005000L,
            sessionCount = 1,
            totalDurationSec = 5L,
            activeSessionId = sessionId,
            lastTab = "wardrobe",
            isOnline = true,
            wardrobeItemCount = 0,
            wishlistCount = 0,
            outfitCount = 0,
            lifetimeFeatureCounts = emptyMap(),
            lifetimeTabSeconds = emptyMap(),
            lifetimeFeatureSeconds = emptyMap(),
            errorCount = 0,
            lastError = ""
        )
        assertEquals("android", deviceMap["platform"])
        assertEquals("com.dresskit.wardrobe", BuildConfig.APPLICATION_ID)
    }
}
