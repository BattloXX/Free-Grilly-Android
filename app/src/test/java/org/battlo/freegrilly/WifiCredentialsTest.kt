package org.battlo.freegrilly

import org.battlo.freegrilly.ui.onboarding.isOpenWifi
import org.battlo.freegrilly.ui.onboarding.isValidWifiPassword
import org.battlo.freegrilly.ui.onboarding.isValidWifiSsid
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiCredentialsTest {
    @Test
    fun ssidLengthUsesUtf8BytesAndKeepsSpaces() {
        assertFalse(isValidWifiSsid(""))
        assertTrue(isValidWifiSsid(" A "))
        assertTrue(isValidWifiSsid("ü".repeat(16)))
        assertFalse(isValidWifiSsid("ü".repeat(16) + "a"))
        assertFalse(isValidWifiSsid("a".repeat(33)))
    }

    @Test
    fun wpaPasswordRequiresEightToSixtyThreeCharacters() {
        assertFalse(isValidWifiPassword("a".repeat(7), openNetwork = false))
        assertTrue(isValidWifiPassword("a".repeat(8), openNetwork = false))
        assertTrue(isValidWifiPassword("ä".repeat(63), openNetwork = false))
        assertFalse(isValidWifiPassword("a".repeat(64), openNetwork = false))
        assertFalse(isValidWifiPassword("😀".repeat(7), openNetwork = false))
    }

    @Test
    fun openNetworkUsesAnEmptyPassword() {
        assertTrue(isOpenWifi("Open"))
        assertFalse(isOpenWifi("wpa2_psk"))
        assertFalse(isOpenWifi(""))
        assertTrue(isValidWifiPassword("", openNetwork = true))
        assertFalse(isValidWifiPassword("12345678", openNetwork = true))
        assertFalse(isValidWifiPassword("", openNetwork = false))
    }
}
