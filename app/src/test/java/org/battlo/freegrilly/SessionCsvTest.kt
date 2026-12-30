package org.battlo.freegrilly

import org.battlo.freegrilly.data.history.TempSampleEntity
import org.battlo.freegrilly.data.history.writeSessionCsv
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.StringWriter
import java.time.ZoneId
import java.util.Locale

class SessionCsvTest {
    @Test
    fun `CSV uses a UTF-8 BOM semicolons localized temperatures and quoted text`() {
        val writer = StringWriter()
        writeSessionCsv(
            writer, listOf("Zeit", "Sonde", "Temperatur (°F)"),
            listOf(
                TempSampleEntity(sessionId = 1, probeId = 1, tsMs = 0, tempCx10 = 630),
                TempSampleEntity(sessionId = 1, probeId = 2, tsMs = 1_000, tempCx10 = -400),
            ),
            "fahrenheit", Locale.GERMANY, ZoneId.of("Europe/Vienna"),
        ) { id -> if (id == 1) "Keule; \"links\"\noben" else "  =1+1" }

        val csv = writer.toString()
        assertArrayEquals(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()), csv.toByteArray(Charsets.UTF_8).copyOf(3))
        assertEquals(
            "\uFEFF\"Zeit\";\"Sonde\";\"Temperatur (°F)\"\r\n" +
                "\"1970-01-01 01:00:00\";\"Keule; \"\"links\"\"\noben\";145,4\r\n" +
                "\"1970-01-01 01:00:01\";\"'  =1+1\";-40,0\r\n",
            csv,
        )
    }

    @Test
    fun `CSV neutralizes spreadsheet formulas after leading control characters`() {
        val names = listOf("\t=1", "\n+1", " -1", "\uFEFF@SUM(1)", "＝1")
        val writer = StringWriter()
        writeSessionCsv(
            writer, listOf("Time", "Probe", "Temperature (°C)"),
            names.indices.map { TempSampleEntity(sessionId = 1, probeId = it, tsMs = 0, tempCx10 = 625) },
            "celcius", Locale.UK, ZoneId.of("Europe/Vienna"), names::get,
        )
        val expected = names.joinToString("") { "\"1970-01-01 01:00:00\";\"'$it\";62.5\r\n" }
        assertEquals(expected, writer.toString().substringAfter("\r\n"))
    }
}
