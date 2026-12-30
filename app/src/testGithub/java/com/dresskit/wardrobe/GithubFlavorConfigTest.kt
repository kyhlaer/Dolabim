package com.dresskit.wardrobe

import com.dresskit.wardrobe.data.AppUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubFlavorConfigTest {

    @Test
    fun `github flavor keeps in-app self updater enabled`() {
        assertEquals("github", BuildConfig.DISTRIBUTION_CHANNEL)
        assertTrue(BuildConfig.ENABLE_SELF_UPDATER)
        assertTrue(AppUpdateManager.isSelfUpdaterEnabled)
        assertEquals("github", AppUpdateManager.distributionChannel)
        assertEquals("com.dresskit.wardrobe", BuildConfig.APPLICATION_ID)
    }
}
