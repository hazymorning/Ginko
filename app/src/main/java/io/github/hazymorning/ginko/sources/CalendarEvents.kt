package io.github.hazymorning.ginko.sources

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import io.github.hazymorning.ginko.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Upcoming events from the phone's calendars, for templates with the calendar permission. */
class CalendarEvents(private val context: Context) {
    fun accessGranted(): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /**
     * The events of the visible calendars from [now] to [DAYS] days later that have not ended,
     * without cancelled ones and invitations the user declined; null without calendar access.
     */
    suspend fun upcoming(now: ZonedDateTime): JsonArray? = withContext(Dispatchers.IO) {
        if (!accessGranted()) return@withContext null
        val begin = now.toInstant().toEpochMilli()
        val end = now.plusDays(DAYS).toInstant().toEpochMilli()
        val events = mutableListOf<CalendarEvent>()
        try {
            CalendarContract.Instances.query(context.contentResolver, PROJECTION, begin, end)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val status = cursor.getInt(STATUS)
                    val attendance = cursor.getInt(SELF_STATUS)
                    if (status == CalendarContract.Events.STATUS_CANCELED) continue
                    if (attendance == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                    events +=
                        CalendarEvent(
                            id = cursor.getLong(EVENT_ID),
                            title = cursor.getString(TITLE)?.takeIf(String::isNotBlank),
                            begin = cursor.getLong(BEGIN),
                            end = cursor.getLong(END),
                            allDay = cursor.getInt(ALL_DAY) == 1,
                            color = cursor.getInt(COLOR),
                            location = cursor.getString(LOCATION)?.takeIf(String::isNotBlank),
                            calendar = cursor.getString(CALENDAR)?.takeIf(String::isNotBlank),
                        )
                }
            }
        } catch (_: SecurityException) {
            // Access was withdrawn in the system settings since the check above.
            return@withContext null
        }
        toJson(events, now)
    }

    private fun toJson(events: List<CalendarEvent>, now: ZonedDateTime): JsonArray {
        val today = now.toLocalDate()
        val nowMillis = now.toInstant().toEpochMilli()
        val untitled = context.getString(R.string.event_untitled)
        return buildJsonArray {
            events
                .filter { if (it.allDay) utcDate(it.end).isAfter(today) else it.end > nowMillis }
                .sortedWith(compareBy({ it.day(now) }, { !it.allDay }, { it.begin }))
                .take(MAX_EVENTS)
                .forEach { event ->
                    add(
                        buildJsonObject {
                            put("id", event.id)
                            put("title", event.title ?: untitled)
                            // All-day events are dates (end exclusive), as the calendar stores them in UTC.
                            put("start", if (event.allDay) utcDate(event.begin).toString() else local(event.begin, now))
                            put("end", if (event.allDay) utcDate(event.end).toString() else local(event.end, now))
                            put("allDay", event.allDay)
                            put("color", "#%06x".format(event.color and RGB_MASK))
                            put("location", event.location)
                            put("calendar", event.calendar)
                        },
                    )
                }
        }
    }

    private class CalendarEvent(
        val id: Long,
        val title: String?,
        val begin: Long,
        val end: Long,
        val allDay: Boolean,
        val color: Int,
        val location: String?,
        val calendar: String?,
    ) {
        fun day(now: ZonedDateTime): LocalDate =
            if (allDay) utcDate(begin) else Instant.ofEpochMilli(begin).atZone(now.zone).toLocalDate()
    }

    private companion object {
        const val DAYS = 7L
        const val MAX_EVENTS = 30
        const val RGB_MASK = 0xFFFFFF

        val PROJECTION =
            arrayOf(
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.DISPLAY_COLOR,
                CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
                CalendarContract.Instances.STATUS,
                CalendarContract.Instances.SELF_ATTENDEE_STATUS,
            )
        const val EVENT_ID = 0
        const val TITLE = 1
        const val BEGIN = 2
        const val END = 3
        const val ALL_DAY = 4
        const val COLOR = 5
        const val LOCATION = 6
        const val CALENDAR = 7
        const val STATUS = 8
        const val SELF_STATUS = 9

        fun utcDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate()

        fun local(millis: Long, now: ZonedDateTime): String = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
            Instant
                .ofEpochMilli(millis)
                .atZone(now.zone)
                .toOffsetDateTime()
                .truncatedTo(ChronoUnit.SECONDS),
        )
    }
}
