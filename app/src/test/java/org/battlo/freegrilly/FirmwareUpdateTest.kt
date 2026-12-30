package org.battlo.freegrilly

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.battlo.freegrilly.data.api.models.DeviceInfo
import org.battlo.freegrilly.data.device.model.GrillState
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.data.update.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FirmwareUpdateTest {
    @get:Rule val folder = TemporaryFolder()

    private val current = DeviceInfo(uuid = "grill", firmwareVersion = "26.12.29")
    private val updated = current.copy(firmwareVersion = "v26.12.30")

    @Test
    fun successRequiresTargetVersionAndMatchingUuid() = runBlocking {
        val grill = FakeGrill(replies = listOf(current, updated.copy(uuid = "neighbour"), updated))
        assertEquals(FirmwareOutcome.Confirmed(updated), grill.run())
        assertEquals(1, grill.uploads)
        assertEquals(3, grill.reads)
        assertEquals(0, grill.reconnects)
    }

    @Test
    fun oldVersionAfterWaitingMeansUpdateNotInstalled() = runBlocking {
        val grill = FakeGrill(replies = listOf(current, current), rediscovered = current)
        assertEquals(FirmwareOutcome.NotInstalled, grill.run())
        assertEquals(1, grill.reconnects)
    }

    @Test
    fun noReplyOrResponseFromAnotherGrillLeavesConfirmationPending() = runBlocking {
        val grill = FakeGrill(replies = listOf(null, updated.copy(uuid = "neighbour")))
        assertEquals(FirmwareOutcome.NoReply, grill.run())
        assertEquals(1, grill.reconnects)
    }

    @Test
    fun reconnectAtNewAddressCanConfirmTheTargetVersion() = runBlocking {
        val grill = FakeGrill(replies = listOf(null, null), rediscovered = updated)
        assertEquals(FirmwareOutcome.Confirmed(updated), grill.run())
        assertEquals(1, grill.reconnects)
    }

    @Test
    fun connectionLostWhileWaitingForUploadResponseStillChecksVersion() = runBlocking {
        val grill = FakeGrill(transfer = FirmwareTransfer.ResponseLost, replies = listOf(null, updated))
        assertEquals(FirmwareOutcome.Confirmed(updated), grill.run())
    }

    @Test
    fun changedSelectionStopsBeforeUpload() = runBlocking {
        val grill = FakeGrill(selected = false)
        assertEquals(FirmwareOutcome.DeviceChanged, grill.run())
        assertEquals(0, grill.uploads)
        assertEquals(0, grill.reads)
    }

    @Test
    fun unauthorizedUploadDoesNotAttemptToConfirm() = runBlocking {
        val grill = FakeGrill(transfer = firmwareHttpFailure(401, supportsPassword = true, "Wrong admin password"))
        assertEquals(FirmwareOutcome.UploadFailed(FirmwareTransfer.WrongPassword), grill.run())
        assertEquals(0, grill.reads)
        assertEquals(0, grill.reconnects)
    }

    @Test
    fun rejectionPreservesErrorAndUnreachableGrillDoesNotTriggerRestartWait() = runBlocking {
        for (error in listOf(FirmwareTransfer.Rejected("Not enough space"), FirmwareTransfer.Unreachable)) {
            val grill = FakeGrill(transfer = error, replies = listOf(updated))
            assertEquals(FirmwareOutcome.UploadFailed(error), grill.run())
            assertEquals(0, grill.reads)
        }
    }

    @Test(expected = CancellationException::class)
    fun cancellationPropagates() = runBlocking<Unit> {
        transferFirmware(
            stillSelected = { true },
            upload = { throw CancellationException() },
            verify = { error("Cancelled upload must not start verification") },
        )
    }

    @Test
    fun verifiesOptionalDigestAndRejectsWrongChecksum() {
        val firmware = folder.newFile().apply { writeBytes(byteArrayOf(0xe9.toByte(), 1, 2)) }
        val digest = "sha256:2963fb0a6854370c509018b4b8aa885d27c3c28b5cf3a2a44d55c3a35c8dfd9e"
        assertTrue(isValidFirmware(firmware, 3, digest))
        assertTrue(isValidFirmware(firmware, 3, null))
        assertFalse(isValidFirmware(firmware, 3, digest.dropLast(1) + "0"))
        assertFalse(isValidFirmware(firmware, 4, digest))
    }

    @Test
    fun rejectsWrongImageHeaderEvenWithoutDigest() {
        val firmware = folder.newFile().apply { writeBytes(byteArrayOf(0xff.toByte(), 1, 2)) }
        assertFalse(isValidFirmware(firmware, 3, null))
    }

    @Test
    fun preflightBlocksLowBatteryWithoutChargingAndAllowsLegacyMissingFields() {
        assertEquals(FirmwarePreflight.LOW_BATTERY, preflight(GrillState(batteryPercentage = 0)))
        assertEquals(FirmwarePreflight.LOW_BATTERY, preflight(GrillState(batteryPercentage = 29, batteryCharging = false)))
        assertEquals(FirmwarePreflight.READY, preflight(GrillState(batteryPercentage = 29, batteryCharging = true)))
        assertEquals(FirmwarePreflight.READY, preflight(GrillState(batteryPercentage = 30)))
        assertEquals(FirmwarePreflight.READY, preflight(GrillState()))
    }

    @Test
    fun preflightWarnsForConnectedProbeActiveTimerOrAlarm() {
        assertEquals(FirmwarePreflight.WARN, preflight(GrillState(probes = listOf(Probe(id = 1, connected = true)))))
        assertEquals(FirmwarePreflight.WARN, preflight(GrillState(timerActive = true)))
        assertEquals(FirmwarePreflight.WARN, preflight(GrillState(alarmActive = true)))
        assertEquals(FirmwarePreflight.WARN, firmwarePreflight(GrillState(), demo = false, pendingAlarm = true))
        assertEquals(FirmwarePreflight.LOW_BATTERY, preflight(GrillState(batteryPercentage = 10, timerActive = true)))
    }

    @Test
    fun demoAndMissingStatusAreUnavailable() {
        assertEquals(FirmwarePreflight.UNAVAILABLE, firmwarePreflight(GrillState(), demo = true, pendingAlarm = false))
        assertEquals(FirmwarePreflight.UNAVAILABLE, firmwarePreflight(null, demo = false, pendingAlarm = false))
    }

    @Test
    fun checkIsDueOnFirstConnectionAndAtTwentyFourHours() {
        val lastCheck = 100L
        assertTrue(firmwareCheckDue(null, lastCheck))
        assertFalse(firmwareCheckDue(lastCheck, lastCheck + FIRMWARE_CHECK_INTERVAL_MS - 1))
        assertTrue(firmwareCheckDue(lastCheck, lastCheck + FIRMWARE_CHECK_INTERVAL_MS))
        assertFalse(firmwareCheckDue(lastCheck, lastCheck - 1))
    }

    @Test
    fun keepsFullReleaseNotesWhileMakingMarkdownReadable() {
        val longLine = "x".repeat(400)
        val markdown = "## Release\n- **Fixed** timer\n- [Details](https://example.test)\n" +
            "```text\n$longLine\n```"
        val readable = firmwareReleaseText(markdown)
        assertTrue(readable.startsWith("Release\n• Fixed timer\n• Details (https://example.test)"))
        assertTrue(readable.contains(longLine))
        assertFalse(readable.contains("```"))
    }

    private fun preflight(state: GrillState) = firmwarePreflight(state, demo = false, pendingAlarm = false)

    private class FakeGrill(
        private val selected: Boolean = true,
        private val transfer: FirmwareTransfer = FirmwareTransfer.Accepted,
        private val replies: List<DeviceInfo?> = emptyList(),
        private val rediscovered: DeviceInfo? = null,
    ) {
        var uploads = 0
            private set
        var reads = 0
            private set
        var reconnects = 0
            private set

        suspend fun run() = transferFirmware(
            stillSelected = { selected },
            upload = { uploads++; transfer },
            verify = {
                confirmFirmware(
                    uuid = "grill",
                    version = "26.12.30",
                    waitForRestart = { probe ->
                        for (reply in replies.indices) if (probe()) break
                    },
                    readInfo = { replies[reads++] },
                    reconnect = { reconnects++; rediscovered },
                )
            },
        )
    }
}
