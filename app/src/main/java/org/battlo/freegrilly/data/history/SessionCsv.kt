package org.battlo.freegrilly.data.history

import org.battlo.freegrilly.domain.TempUtils
import java.io.Writer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun writeSessionCsv(
    writer: Writer,
    headers: List<String>,
    samples: List<TempSampleEntity>,
    unit: String,
    locale: Locale,
    zone: ZoneId = ZoneId.systemDefault(),
    probeName: (Int) -> String,
) {
    // Local time in a form spreadsheets recognize as a date.
    val clock = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT).withZone(zone)
    writer.write("\uFEFF")
    writer.write(headers.joinToString(";", transform = ::csvText))
    writer.write("\r\n")
    for (sample in samples) {
        val time = clock.format(Instant.ofEpochMilli(sample.tsMs))
        val temperature = TempUtils.displayTemp(sample.tempCx10 / 10f, unit)
        writer.write(csvText(time))
        writer.write(";")
        writer.write(csvText(probeName(sample.probeId)))
        writer.write(";")
        writer.write(String.format(locale, "%.1f", temperature))
        writer.write("\r\n")
    }
}

private fun csvText(value: String): String {
    val firstVisible = value.firstOrNull {
        !it.isWhitespace() && !it.isISOControl() && Character.getType(it) != Character.FORMAT.toInt()
    }
    val needsPrefix = (firstVisible != null && firstVisible in "=+-@＝＋－＠") ||
        value.firstOrNull()?.let { it in "\t\r\n" } == true
    val text = if (needsPrefix) "'$value" else value
    return "\"${text.replace("\"", "\"\"")}\""
}
