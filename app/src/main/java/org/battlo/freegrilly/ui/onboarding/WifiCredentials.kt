package org.battlo.freegrilly.ui.onboarding

internal fun isValidWifiSsid(ssid: String): Boolean = ssid.encodeToByteArray().size in 1..32

internal fun isValidWifiPassword(password: String, openNetwork: Boolean): Boolean =
    if (openNetwork) password.isEmpty() else password.codePointCount(0, password.length) in 8..63

internal fun isOpenWifi(encryption: String): Boolean =
    encryption.trim().lowercase() in setOf("open", "none", "wifi_auth_open")
