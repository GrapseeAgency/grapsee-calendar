package com.grapsee.calendar

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CodecTest {
    private val d = LocalDate.of(2028, 2, 29)

    private fun e(id: String, s: Int? = null, n: Int? = null) =
        Entry.create("Read 📖", d, s, n, "Line 1\nLine 2", id)

    @Test
    fun empty() {
        assertEquals(emptyList<Entry>(), Codec.decode(Codec.encode(emptyList())))
    }

    @Test
    fun roundTripSorted() {
        val a = e("a")
        val b = e("b", 60, 120)
        assertEquals(listOf(a, b), Codec.decode(Codec.encode(listOf(b, a))))
    }

    @Test
    fun legacyEntriesAndCategoriesRoundTrip() {
        val legacy = """{"version":1,"events":[{"id":"old","title":"Legacy entry","day":"2028-02-29","start":null,"end":null,"notes":""}]}"""
        assertEquals(EventCategory.GENERAL, Codec.decode(legacy).single().category)
        val all = EventCategory.entries.map { e(it.wire).copy(category = it) }
        val saved = Codec.encode(all)
        assertEquals(all.sortedWith(Entry.order), Codec.decode(saved))
        for (category in EventCategory.entries.filter { it != EventCategory.GENERAL }) {
            assertTrue(saved.contains("\"category\":\"${category.wire}\""))
        }
        val invalid = saved.replace("\"category\":\"work\"", "\"category\":17")
        assertTrue(runCatching { Codec.decode(invalid) }.isFailure)
    }

    @Test
    fun preserveEditAndDelete() {
        val a = e("a")
        val b = e("b")
        val edit = a.copy(title = "Revised")
        assertEquals(
            listOf(edit),
            Codec.decode(Codec.encode(listOf(a, b).filterNot { it.id == "b" }.map { edit })),
        )
    }

    @Test
    fun corrupt() {
        for (s in listOf("", "{}", "{\"version\":5,\"events\":[]}")) assertTrue(
            runCatching { Codec.decode(s) }.isFailure
        )
    }

    @Test
    fun rejectDuplicates() {
        val a = e("a")
        assertTrue(runCatching { Codec.encode(listOf(a, a)) }.isFailure)
    }

    @Test
    fun rejectTypes() {
        val raw = org.json.JSONObject(Codec.encode(listOf(e("a"))))
        raw.getJSONArray("events").getJSONObject(0).put("notes", 34)
        assertTrue(runCatching { Codec.decode(raw.toString()) }.isFailure)
    }

    @Test
    fun requireBothTimeFields() {
        val raw = org.json.JSONObject(Codec.encode(listOf(e("a"))))
        raw.getJSONArray("events").getJSONObject(0).remove("start")
        assertTrue(runCatching { Codec.decode(raw.toString()) }.isFailure)
    }
}
