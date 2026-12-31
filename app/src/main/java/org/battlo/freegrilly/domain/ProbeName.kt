package org.battlo.freegrilly.domain

import org.battlo.freegrilly.data.device.model.Probe

/** The name someone gave this probe, or null for an empty one and the grill's own "Probe 4". */
fun customProbeName(probe: Probe): String? =
    probe.name.trim().takeUnless { it.isEmpty() || it.equals("Probe ${probe.id}", ignoreCase = true) }
