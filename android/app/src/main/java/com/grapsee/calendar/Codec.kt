package com.grapsee.calendar

import java.time.LocalDate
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
                check(listOf("location", "url", "calendarId").all { !v.has(it) || v.get(it) is String })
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
                    }
            )
        }
        return JSONObject().put("version", 1).put("events", arr).toString()
    }
}
