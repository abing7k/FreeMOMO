package com.freemomo.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Computes timezone-aware logical study days supporting night-owl rollover hours
 * (default 04:00 AM, matching learner habits where 01:30 AM still counts toward the current night's session).
 */
object StudyDayCalculator {
    private val FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun logicalDate(
        instant: Instant,
        rolloverHour: Int = 4,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): LocalDate {
        val safeRollover = rolloverHour.coerceIn(0, 12)
        val zoned = ZonedDateTime.ofInstant(instant, zoneId)
        return if (zoned.hour < safeRollover) {
            zoned.toLocalDate().minusDays(1)
        } else {
            zoned.toLocalDate()
        }
    }

    fun studyDayKey(
        instant: Instant,
        rolloverHour: Int = 4,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String = logicalDate(instant, rolloverHour, zoneId).format(FORMATTER)

    fun startOfStudyDay(
        date: LocalDate,
        rolloverHour: Int = 4,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Instant {
        val safeRollover = rolloverHour.coerceIn(0, 12)
        return date.atTime(safeRollover, 0).atZone(zoneId).toInstant()
    }

    fun endOfStudyDay(
        date: LocalDate,
        rolloverHour: Int = 4,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Instant = startOfStudyDay(date.plusDays(1), rolloverHour, zoneId).minusMillis(1)

    fun parseStudyDay(studyDay: String): LocalDate =
        LocalDate.parse(studyDay, FORMATTER)
}
