package org.battlo.freegrilly.ui.update

import androidx.annotation.StringRes
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.update.UpdateCheckResult.Reason

@get:StringRes
internal val Reason.messageRes: Int
    get() = when (this) {
        Reason.RELEASE_REQUEST -> R.string.update_check_network_failed
        Reason.INVALID_RELEASE -> R.string.update_check_release_invalid
        Reason.DEVICE_UNREACHABLE -> R.string.update_check_device_unreachable
    }
