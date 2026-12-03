package com.termux.app

import com.termux.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneRootBrandingTest {

    @Test
    fun rootBrandingAndPorts_areIsolatedFromUpstream() {
        assertEquals("com.agy.rt", BuildConfig.APPLICATION_ID)
        assertTrue(BuildConfig.VERSION_NAME.contains("-root."))
        assertEquals(4410, AntigravityEngine.HUB_PORT)
        assertEquals(4411, AntigravityEngine.BRIDGE_PORT)
        assertEquals("com.agy.rt.phone.v1", PhoneRootBroker.NAME)
        assertTrue(
            InAppUpdater.isAllowedUpdateUrl(
                "https://github.com/natsukiro/antigravity-android/releases/download/v1.2.1-beta-root.1/AntigravityUpdate-v1.2.1-beta-root.1-universal-lite.apk"
            )
        )
    }
}
