package com.grapsee.calendar

import android.util.AtomicFile
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import java.io.File
import java.io.FileNotFoundException
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

internal data class CalendarBucket(val id: String, val name: String, val category: EventCategory)
internal data class CalendarFocus(val id: String, val name: String, val calendarIds: Set<String>)
internal data class CalendarTemplate(
    val id: String,
    val title: String,
    val category: EventCategory,
    val start: Int?,
    val end: Int?,
    val location: String,
    val notes: String,
    val url: String,
    val calendarId: String?,
    val uses: Int = 0,
) {
    fun draft(day: LocalDate, id: String) =
        Entry(id, title, day, start, end, notes, category, location, url, calendarId)
}
internal val defaultCalendarBuckets = EventCategory.entries.map { CalendarBucket(it.wire, it.label, it) }
internal fun defaultFocusSets() = listOf(
    CalendarFocus("work-mode", "Work Mode", setOf("work", "focus")),
    CalendarFocus("personal-only", "Personal Only", setOf("personal")),
    CalendarFocus("deep-work", "Deep Work", setOf("focus")),
)
internal data class CalendarWorkspace(
    val calendars: List<CalendarBucket> = defaultCalendarBuckets,
    val focusSets: List<CalendarFocus> = defaultFocusSets(),
    val hidden: Set<String> = emptySet(),
    val activeFocus: String? = null,
    val templates: List<CalendarTemplate> = emptyList(),
    val startOnSunday: Boolean = true,
    val clock24: Boolean = true,
    val defaultDuration: Int = 60,
    val theme: String = "system",
    val defaultCalendarId: String = "general",
    val showWeekNumbers: Boolean = false,
    val notice: NoticePreferences = NoticePreferences(),
    val links: CalendarLinkPreferences = CalendarLinkPreferences(),
    val autoBackup: Boolean = false,
    val eventTypography: String = "standard",
    val monthGridStyle: String = "dots",
    val colorPalette: String = "classic",
    val defaultTimeZoneId: String? = null,
) {
    fun bucket(id: String) = calendars.firstOrNull { it.id == id } ?: defaultCalendarBuckets.first()
    fun shows(event: Entry): Boolean {
        val id = if (calendars.any { it.id == event.bucketId }) event.bucketId else event.category.wire
        return id !in hidden &&
            (activeFocus == null || focusSets.firstOrNull { it.id == activeFocus }?.calendarIds?.contains(id) != false)
    }
}

internal val LocalCalendarWorkspace = staticCompositionLocalOf { CalendarWorkspace() }

@Composable
internal fun calendarDarkTheme(): Boolean =
    calendarAppearanceIsDark(LocalCalendarWorkspace.current.theme, isSystemInDarkTheme())

internal fun weekStart(day: LocalDate, sunday: Boolean): LocalDate =
    day.minusDays((if (sunday) day.dayOfWeek.value % 7 else day.dayOfWeek.value - 1).toLong())

internal fun calendarTime(minutes: Int, clock24: Boolean): String {
    val h = minutes / 60
    val m = minutes % 60
    return if (clock24) "%02d:%02d".format(java.util.Locale.getDefault(), h, m)
    // Projected intervals can end at 24:00 without assigning their endpoint to the next day's grid.
    // In the 12-hour convention that exclusive boundary is midnight, not noon.
    else "%d:%02d %s".format(java.util.Locale.getDefault(), if (h % 12 == 0) 12 else h % 12, m, if (h % 24 < 12) "AM" else "PM")
}

internal class CalendarWorkspaceStore(path: File) {
    private val file = AtomicFile(path)
    fun storageBytes() = file.baseFile.length()
    fun load(fallback: CalendarWorkspace): CalendarWorkspace {
        val raw = try { file.openRead().bufferedReader().use { it.readText() } }
        catch (e: FileNotFoundException) {
            if (file.baseFile.exists()) throw e
            return fallback
        }
        return CalendarWorkspaceCodec.decode(raw)
    }
    fun save(next: CalendarWorkspace) {
        val bytes = CalendarWorkspaceCodec.encode(next).encodeToByteArray()
        val handle = file.startWrite()
        try { handle.write(bytes); file.finishWrite(handle) }
        catch (e: Exception) { file.failWrite(handle); throw e }
    }
}

internal object CalendarWorkspaceCodec {
    private const val VERSION = 1
    private fun bucket(b: CalendarBucket) =
        JSONObject().put("id", b.id).put("name", b.name).put("category", b.category.wire)
    private fun set(f: CalendarFocus) =
        JSONObject().put("id", f.id).put("name", f.name).put("calendars", JSONArray(f.calendarIds.toList()))
    private fun template(t: CalendarTemplate): JSONObject = JSONObject()
        .put("id", t.id).put("title", t.title).put("category", t.category.wire)
        .put("start", t.start ?: JSONObject.NULL).put("end", t.end ?: JSONObject.NULL)
        .put("location", t.location).put("notes", t.notes).put("url", t.url)
        .put("calendar", t.calendarId ?: JSONObject.NULL).put("uses", t.uses)
    private fun <T> array(a: JSONArray, read: (Int) -> T) = (0 until a.length()).map(read)
    private fun JSONObject.textOrNull(key: String) = if (isNull(key)) null else getString(key)
    private fun JSONObject.numOrNull(key: String) = if (isNull(key)) null else getInt(key)
    // Only absence denotes an older file. Explicit null, wrong types or
    // unknown values are malformed rather than silently rewritten.
    private fun JSONObject.preference(key:String,default:String):String =
        if(!has(key))default else get(key) as? String ?: error("Invalid calendar preference: $key")

    private fun notification(prefs: NoticePreferences): JSONObject = JSONObject()
        .put("firstLead", prefs.firstLead ?: JSONObject.NULL)
        .put("secondLead", prefs.secondLead ?: JSONObject.NULL)
        .put("allDayMinute", prefs.allDayMinute)
        .put("localEnabled", prefs.localEnabled)
        .put("snoozeMinutes", prefs.snoozeMinutes)
        .put("conflictWarning", prefs.conflictWarning)
        .put("quietStart", prefs.quietStart ?: JSONObject.NULL)
        .put("quietEnd", prefs.quietEnd ?: JSONObject.NULL)
        .put("mutedCalendars", JSONArray(prefs.mutedCalendarIds.toList()))
        .put("travelLead", prefs.travelLead ?: JSONObject.NULL)
        .put("digestMinute", prefs.digestMinute ?: JSONObject.NULL)

    fun encode(next: CalendarWorkspace): String {
        validate(next)
        return JSONObject().put("version", VERSION)
            .put("calendars", JSONArray(next.calendars.map(::bucket)))
            .put("sets", JSONArray(next.focusSets.map(::set)))
            .put("hidden", JSONArray(next.hidden.toList())).put("active", next.activeFocus ?: JSONObject.NULL)
            .put("templates", JSONArray(next.templates.map(::template))).put("sunday", next.startOnSunday)
            .put("clock24", next.clock24).put("duration", next.defaultDuration).put("theme", next.theme)
            .put("defaultCalendar", next.defaultCalendarId).put("weekNumbers", next.showWeekNumbers)
            .put("notice", notification(next.notice))
            .put("autoBackup",next.autoBackup)
            .put("defaultTimeZoneId", next.defaultTimeZoneId ?: JSONObject.NULL)
            .put("eventTypography",next.eventTypography).put("monthGridStyle",next.monthGridStyle).put("colorPalette",next.colorPalette)
            .put("links",JSONObject().put("video",next.links.videoProvider).put("map",next.links.mapProvider)
                .put("suggest",next.links.locationSuggestions).put("locationLink",next.links.showLocationLink)
                .put("venues",JSONArray(next.links.recentVenues))).toString()
    }
    fun decode(raw: String): CalendarWorkspace {
        val json = JSONObject(raw)
        require(json.get("version") == VERSION)
        fun data(name: String) = json.getJSONArray(name)
        val buckets = data("calendars").let { a -> array(a) { i ->
            val item = a.getJSONObject(i)
            CalendarBucket(item.getString("id"), item.getString("name"), EventCategory.fromWire(item.getString("category")))
        } }
        val sets = data("sets").let { a -> array(a) { i ->
            val item = a.getJSONObject(i)
            CalendarFocus(item.getString("id"), item.getString("name"),
                item.getJSONArray("calendars").let { ids -> array(ids, ids::getString).toSet() })
        } }
        val templates = data("templates").let { a -> array(a) { i ->
            val t = a.getJSONObject(i)
            CalendarTemplate(t.getString("id"), t.getString("title"), EventCategory.fromWire(t.getString("category")),
                t.numOrNull("start"), t.numOrNull("end"), t.getString("location"), t.getString("notes"),
                t.getString("url"), t.textOrNull("calendar"), t.getInt("uses"))
        } }
        val notice = json.optJSONObject("notice")?.let { n ->
            NoticePreferences(n.numOrNull("firstLead"), n.numOrNull("secondLead"), n.getInt("allDayMinute"),
                n.getBoolean("localEnabled"), n.getInt("snoozeMinutes"), n.getBoolean("conflictWarning"),
                n.numOrNull("quietStart"), n.numOrNull("quietEnd"),
                n.getJSONArray("mutedCalendars").let { muted -> array(muted, muted::getString).toSet() },
                travelLead=n.numOrNull("travelLead"), digestMinute=n.numOrNull("digestMinute"))
        } ?: NoticePreferences()
        val links=json.optJSONObject("links")?.let { item ->
            CalendarLinkPreferences(item.getString("video"),item.getString("map"),item.getBoolean("suggest"),
                item.getBoolean("locationLink"),item.optJSONArray("venues")?.let { array(it,it::getString) }.orEmpty())
        } ?: CalendarLinkPreferences()
        return CalendarWorkspace(
            buckets, sets, data("hidden").let { array(it, it::getString).toSet() }, json.textOrNull("active"), templates,
            json.getBoolean("sunday"), json.getBoolean("clock24"), json.getInt("duration"),
            json.getString("theme"), json.getString("defaultCalendar"),
            showWeekNumbers=json.optBoolean("weekNumbers",false), notice=notice, links=links, autoBackup=json.optBoolean("autoBackup",false),
            eventTypography=json.preference("eventTypography","standard"),
            monthGridStyle=json.preference("monthGridStyle","dots"),
            colorPalette=json.preference("colorPalette","classic"),
            defaultTimeZoneId=if(json.isNull("defaultTimeZoneId"))null else
                (json.get("defaultTimeZoneId") as? String ?: error("Invalid default time zone.")),
        ).also(::validate)
    }
    private fun validate(state: CalendarWorkspace) {
        val ids = state.calendars.map { it.id }.toSet()
        val focusIds = state.focusSets.map { it.id }.toSet()
        require(defaultCalendarBuckets.all { it.id in ids } && state.calendars.size == ids.size && ids.size <= 100)
        require(state.defaultCalendarId in ids && state.hidden.all { it in ids })
        state.defaultTimeZoneId?.let(::calendarZone)
        require(state.links.videoProvider in setOf("google","zoom","teams","manual"))
        require(state.links.mapProvider in setOf("system","google","osm"))
        require(state.links.recentVenues.size<=30 && state.links.recentVenues.all{it.isNotBlank()&&it.length<=240})
        val notice = state.notice
        require(listOfNotNull(notice.firstLead, notice.secondLead).all { it in 0..10080 })
        require(notice.allDayMinute in 0..1439 && notice.snoozeMinutes in 1..MAX_SNOOZE_MINUTES)
        require(notice.travelLead == null || notice.travelLead in 1..1440)
        require(notice.digestMinute == null || notice.digestMinute in 0..1439)
        require((notice.quietStart == null) == (notice.quietEnd == null))
        require(listOfNotNull(notice.quietStart, notice.quietEnd).all { it in 0..1439 })
        require(notice.mutedCalendarIds.all { it in ids })
        require(state.activeFocus == null || state.activeFocus in focusIds)
        require(state.defaultDuration in 15..240 && state.theme in setOf("system", "light", "dark"))
        require(state.eventTypography in setOf("compact","standard","large")) { "Unknown event typography size." }
        require(state.monthGridStyle in setOf("dots","labels")) { "Unknown month grid style." }
        require(state.colorPalette in setOf("classic","earth","monochrome")) { "Unknown event color palette." }
        val idRegex = Regex("[a-z0-9_-]{1,80}")
        require(state.calendars.all { it.id.matches(idRegex) && it.name.isNotBlank() && it.name.length <= 80 })
        require(state.focusSets.size == focusIds.size && focusIds.size <= 100)
        require(state.focusSets.all {
            it.id.matches(idRegex) && it.name.isNotBlank() && it.name.length <= 80 && it.calendarIds.all(ids::contains)
        })
        require(state.templates.size <= 500 && state.templates.map { it.id }.distinct().size == state.templates.size)
        state.templates.forEach {
            require(it.id.matches(idRegex) && it.uses >= 0 && (it.calendarId == null || it.calendarId in ids))
            it.draft(LocalDate.of(2000, 1, 1), it.id).validate()
        }
    }
}
