package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.AppUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PlayFlavorConfigTest {

    @Test
    fun `play flavor completely disables in-app self updater`() {
        assertEquals("play", BuildConfig.DISTRIBUTION_CHANNEL)
        assertFalse(BuildConfig.ENABLE_SELF_UPDATER)
        assertFalse(AppUpdateManager.isSelfUpdaterEnabled)
        assertEquals("play", AppUpdateManager.distributionChannel)
        assertEquals("com.dresskit.wardrobe", BuildConfig.APPLICATION_ID)
    }
}
