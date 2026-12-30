package org.battlo.freegrilly.data.api.models

import kotlinx.serialization.Serializable

@Serializable
data class CrashReport(val crash: Boolean, val task: String = "")
