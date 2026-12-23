package com.grapsee.calendar

import java.time.LocalDate
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

object Codec {
    fun decode(s: String): List<Entry> {
        val root = JSONObject(s)
        check(root.get("version") == 1)
        val a = root.getJSONArray("events")
        val entries =
            (0 until a.length()).map { i ->
                val v = a.getJSONObject(i)
                check(listOf("id", "title", "day", "notes").all { v.get(it) is String })
                check(
                    listOf("start", "end").all { v.get(it) == JSONObject.NULL || v.get(it) is Int }
                )
                check(listOf("location", "url", "calendarId", "zoneId").all { !v.has(it) || v.get(it) is String })
                Entry(
                        v.getString("id"),
                        v.getString("title"),
                        LocalDate.parse(v.getString("day")),
                        if (v.isNull("start")) null else v.getInt("start"),
                        if (v.isNull("end")) null else v.getInt("end"),
                        v.getString("notes"),
                        if (v.has("category")) EventCategory.fromWire(v.getString("category"))
                        else EventCategory.GENERAL,
                        v.optString("location", ""),
                        v.optString("url", ""),
                        if (v.has("calendarId")) v.getString("calendarId") else null,
                        if (v.has("zoneId")) v.getString("zoneId") else null,
                        if (v.has("repeat")) decodeRepeat(v.getJSONObject("repeat")) else null,
                    )
                    .validate()
            }
        check(entries.map { it.id }.distinct().size == entries.size)
        return entries.sortedWith(Entry.order)
    }

    fun encode(items: List<Entry>): String {
        check(items.map { it.id }.distinct().size == items.size)
        val arr = JSONArray()
        items.forEach { e ->
            require(e.occurrenceDay == null && e.seriesStartDay == null) { "Save the series, not a generated occurrence." }
            e.validate()
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("title", e.title)
                    .put("day", e.day.toString())
                    .put("start", e.start ?: JSONObject.NULL)
                    .put("end", e.end ?: JSONObject.NULL)
                    .put("notes", e.notes)
                    .also {
                        if (e.category != EventCategory.GENERAL) it.put("category", e.category.wire)
                        if (e.location.isNotEmpty()) it.put("location", e.location)
                        if (e.url.isNotEmpty()) it.put("url", e.url)
                        e.calendarId?.let { id -> it.put("calendarId", id) }
                        e.zoneId?.let { zone -> it.put("zoneId", zone) }
                        e.repeat?.let { repeat -> it.put("repeat", encodeRepeat(repeat)) }
                    }
            )
        }
        return JSONObject().put("version", 1).put("events", arr).toString()
    }

    private fun decodeRepeat(obj: JSONObject): CalendarRepeat {
        val frequency = obj.getString("unit")
        val unit = RepeatUnit.entries.singleOrNull { it.name.lowercase(Locale.ROOT) == frequency }
            ?: error("Unsupported recurrence frequency.")
        fun number(key: String): Int = (obj.get(key) as? Int) ?: error("Invalid recurrence number.")
        val weekdayList = obj.optJSONArray("weekdays")
        check(!obj.has("weekdays") || weekdayList != null)
        val weekdays = if (weekdayList == null) emptySet() else
            (0 until weekdayList.length()).map { weekdayList.get(it) as? Int ?: error("Invalid weekday.") }.toSet()
        return CalendarRepeat(
            unit,
            if (obj.has("interval")) number("interval") else 1,
            weekdays,
            if (obj.has("until")) LocalDate.parse(obj.getString("until")) else null,
            if (obj.has("count")) number("count") else null,
        )
    }

    private fun encodeRepeat(repeat: CalendarRepeat): JSONObject = JSONObject()
        .put("unit", repeat.unit.name.lowercase(Locale.ROOT))
        .put("interval", repeat.interval)
        .also {
            if (repeat.weekdays.isNotEmpty()) it.put("weekdays", JSONArray(repeat.weekdays.sorted()))
            repeat.until?.let { day -> it.put("until", day.toString()) }
            repeat.count?.let { count -> it.put("count", count) }
        }
}
