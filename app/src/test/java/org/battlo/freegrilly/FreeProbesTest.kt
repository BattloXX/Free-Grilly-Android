package org.battlo.freegrilly

import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.domain.customProbeName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FreeProbesTest {
    @Test fun `the grill's own names do not count as set up`() {
        assertNull(customProbeName(Probe(id = 4, name = "Probe 4")))
        assertNull(customProbeName(Probe(id = 4, name = " ")))
    }

    @Test fun `a given name is kept`() {
        assertEquals("Lachs", customProbeName(Probe(id = 2, name = "Lachs")))
        assertEquals("Probe 4", customProbeName(Probe(id = 2, name = "Probe 4")))
    }
}
