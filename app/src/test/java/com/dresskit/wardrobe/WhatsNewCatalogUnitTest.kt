package com.dresskit.wardrobe

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewQuilt
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Shield
import com.dresskit.wardrobe.data.AppUpdateManager
import com.dresskit.wardrobe.data.WhatsNewCatalog
import com.dresskit.wardrobe.ui.components.resolveWhatsNewIconVector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsNewCatalogUnitTest {

    @Test
    fun `closed icon catalog contains exact 12 keys and every key resolves to a non-empty vector`() {
        val expectedKeys = setOf(
            "shield", "sparkles", "wardrobe", "layout", "chat", "social",
            "camera", "palette", "bell", "lock", "rocket", "check"
        )
        assertEquals(expectedKeys, WhatsNewCatalog.ALLOWED_ICON_KEYS)
        assertEquals("sparkles", WhatsNewCatalog.DEFAULT_ICON_KEY)

        expectedKeys.forEach { key ->
            assertEquals(key, WhatsNewCatalog.resolveIconKey(key))
            assertEquals(key, WhatsNewCatalog.resolveIconKey("  ${key.uppercase()}  "))
            val vector = resolveWhatsNewIconVector(key)
            assertNotNull("Expected vector for key=$key", vector)
            assertTrue("Expected non-empty vector name for key=$key", vector.name.isNotBlank())
        }
    }

    @Test
    fun `unknown, misspelled, blank, or null icon keys strictly fall back to sparkles`() {
        val invalidKeys = listOf(null, "", "   ", "unknown_icon", "sheild", "checkroom", "autoAwesome", "123")
        invalidKeys.forEach { badKey ->
            assertEquals(
                "Expected sparkles fallback for key=$badKey",
                "sparkles",
                WhatsNewCatalog.resolveIconKey(badKey)
            )
            assertEquals(
                "Expected AutoAwesome vector fallback for key=$badKey",
                Icons.Outlined.AutoAwesome,
                resolveWhatsNewIconVector(badKey)
            )
        }
    }

    @Test
    fun `active version matches BuildConfig VERSION_NAME`() {
        assertEquals("1.43.312", BuildConfig.VERSION_NAME)
        assertEquals(59, BuildConfig.VERSION_CODE)
        assertEquals(BuildConfig.VERSION_NAME, WhatsNewCatalog.ACTIVE_VERSION)
        assertEquals("v${BuildConfig.VERSION_NAME}", WhatsNewCatalog.ACTIVE_VERSION_TAG)
    }

    @Test
    fun `v143312 highlights use closed catalog icons, TR+EN copy, and zero DressKit or telemetry branding`() {
        val highlights = WhatsNewCatalog.CURRENT_HIGHLIGHTS
        assertEquals(4, highlights.size)
        assertEquals(listOf("camera", "social", "layout", "shield"), highlights.map { it.iconKey })

        assertEquals(Icons.Outlined.PhotoCamera, resolveWhatsNewIconVector(highlights[0].iconKey))
        assertEquals(Icons.Outlined.Group, resolveWhatsNewIconVector(highlights[1].iconKey))
        assertEquals(Icons.AutoMirrored.Outlined.ViewQuilt, resolveWhatsNewIconVector(highlights[2].iconKey))
        assertEquals(Icons.Outlined.Shield, resolveWhatsNewIconVector(highlights[3].iconKey))

        val forbiddenTerms = listOf("dresskit", "telemetri", "telemetry", "analytics", "/geo", "istatistik toplama")
        highlights.forEach { item ->
            assertTrue(item.iconKey in WhatsNewCatalog.ALLOWED_ICON_KEYS)
            assertTrue(item.titleTr.isNotBlank())
            assertTrue(item.descTr.isNotBlank())
            assertTrue(item.titleEn.isNotBlank())
            assertTrue(item.descEn.isNotBlank())

            val combined = "${item.titleTr} ${item.descTr} ${item.titleEn} ${item.descEn}"
            forbiddenTerms.forEach { term ->
                assertFalse("User-visible copy must never mention '$term': $combined", combined.contains(term, ignoreCase = true))
            }
        }

        assertEquals(highlights.size, AppUpdateManager.DEFAULT_WHATS_NEW_TR.size)
        assertEquals(highlights.size, AppUpdateManager.DEFAULT_WHATS_NEW_EN.size)
        assertTrue(AppUpdateManager.DEFAULT_WHATS_NEW_TR.none { it.contains("dresskit", ignoreCase = true) })
        assertTrue(AppUpdateManager.DEFAULT_WHATS_NEW_EN.none { it.contains("dresskit", ignoreCase = true) })
    }

    @Test
    fun `whats new launch gating shows once for v143312 and suppresses after dismissal`() {
        assertTrue(AppUpdateManager.shouldShowWhatsNewOnLaunch(null, WhatsNewCatalog.ACTIVE_VERSION))
        assertTrue(AppUpdateManager.shouldShowWhatsNewOnLaunch("1.43.311", WhatsNewCatalog.ACTIVE_VERSION))
        assertFalse(AppUpdateManager.shouldShowWhatsNewOnLaunch("1.43.312", WhatsNewCatalog.ACTIVE_VERSION))
        assertFalse(AppUpdateManager.shouldShowWhatsNewOnLaunch("v1.43.312", WhatsNewCatalog.ACTIVE_VERSION))
    }
}
