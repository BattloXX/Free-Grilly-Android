package org.battlo.freegrilly.data.api.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GrillTimer(
    val done: Boolean = false,
    val id: Int = 0,
    val name: String = "",
    @SerialName("remaining_s") val remainingSeconds: Int = 0,
    @SerialName("length_s") val lengthSeconds: Int = 0,
    val probe: Int = 0,
)

@Serializable
data class StartTimerRequest(val name: String, val minutes: Int)

@Serializable
data class CancelTimerRequest(val id: Int)

@Serializable
data class StepSetting(val action: String, val temperature: Int)

@Serializable
data class ConfiguredStep(
    val action: String,
    val temperature: Int,
    val done: Boolean = false,
    val ignored: Boolean = false,
)
