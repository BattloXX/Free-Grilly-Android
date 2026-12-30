package org.battlo.freegrilly

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.battlo.freegrilly.data.api.models.GrillStatusResponse
import org.battlo.freegrilly.data.api.models.GrillyPlusProbePatch
import org.battlo.freegrilly.data.api.models.ProbeConfig
import org.battlo.freegrilly.di.NetworkModule
import org.junit.Assert.*
import org.junit.Test

class ProbeSerializationTest {
    private val json = NetworkModule.json

    @Test fun grillyPlusIncludesExplicitZeroLimits() {
        val patch = GrillyPlusProbePatch(probeId = 2, targetTemperature = 0f, minimumTemperature = 0f)
        val fields = json.parseToJsonElement(json.encodeToString(patch)).jsonObject
        assertEquals(0f, fields.getValue("target_temperature").jsonPrimitive.float, 0f)
        assertEquals(0f, fields.getValue("minimum_temperature").jsonPrimitive.float, 0f)
    }

    @Test fun grillyPlusRenameOmitsBothLimits() {
        val patch = GrillyPlusProbePatch(probeId = 2, name = "Innenraum")
        val fields = json.parseToJsonElement(json.encodeToString(patch)).jsonObject
        assertFalse("target_temperature" in fields)
        assertFalse("minimum_temperature" in fields)
    }

    @Test fun freeGrillyFullConfigIncludesZeroLimits() {
        val config = ProbeConfig(id = 2, targetTemperature = 0f, minimumTemperature = 0f)
        val fields = json.parseToJsonElement(json.encodeToString(config)).jsonObject
        assertEquals(0f, fields.getValue("target_temperature").jsonPrimitive.float, 0f)
        assertEquals(0f, fields.getValue("minimum_temperature").jsonPrimitive.float, 0f)
    }

    @Test fun lidOpenDecodesAndDefaultsToFalse() {
        val state = json.decodeFromString<GrillStatusResponse>(
            """{"probes":[{"id":1,"lid_open":true},{"id":2,"lid_open":false},{"id":3}]}""",
        )
        assertEquals(listOf(true, false, false), state.probes.map { it.lidOpen })
    }
}
