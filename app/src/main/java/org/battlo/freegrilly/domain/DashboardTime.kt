package org.battlo.freegrilly.domain

import java.text.DateFormat
import java.util.Date

fun finishTime(readingAtMs: Long, etaSeconds: Int, clock: DateFormat): String? =
    etaSeconds.takeIf { it >= 0 }?.let { clock.format(Date(readingAtMs + it * 1_000L)) }

fun readingAgeMinutes(readingAtMs: Long, nowMs: Long): Int =
    ((nowMs - readingAtMs).coerceAtLeast(0L) / 60_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
