package com.grapsee.calendar

import android.app.DatePickerDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.app.TimePickerDialog
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import java.io.IOException
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

open class MainActivity : ComponentActivity() {
    // In-process instrumentation can use an isolated calendar and deterministic date.
    internal companion object {
        @Volatile var todayProvider: () -> LocalDate = { LocalDate.now() }
        @Volatile var minuteProvider: () -> Int = { LocalTime.now().let { it.hour * 60 + it.minute } }
        @Volatile var storeProvider: (Context) -> Store = { Store(it) }
    }

    protected open fun calendarDate(): LocalDate = todayProvider()
    protected open fun calendarMinute(): Int = minuteProvider()
    protected open fun calendarStore(context: Context): Store = storeProvider(context)
    protected open fun loadCalendar(store: Store): List<Entry> = store.load()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val colors =
                if (isSystemInDarkTheme())
                    darkColorScheme(primary = Color(0xffa9c0ff), secondary = Color(0xff9dccb7), background = Color(0xff17191d), surface = Color(0xff17191d))
                else
                    lightColorScheme(
                        primary = Color(0xff305cb8),
                        onPrimary = Color.White,
                        primaryContainer = Color(0xffe7edf9),
                        secondary = Color(0xff7a519c),
                        background = Color(0xfffaf9f4),
                        surface = Color(0xfffaf9f4),
                    )
            MaterialTheme(colorScheme = colors) {
                CalendarScreen(::calendarDate, ::calendarMinute, ::calendarStore, ::loadCalendar)
            }
        }
    }
}

private val dayLabel = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)

private fun clock(m: Int) =
    LocalTime.of(m / 60, m % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

@Composable
private fun CalendarScreen(
    initialDate: () -> LocalDate,
    clockMinute: () -> Int,
    openStore: (Context) -> Store,
    loadEvents: (Store) -> List<Entry>,
) {
    val ctx = LocalContext.current
    val store = remember { openStore(ctx.applicationContext) }
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var exportWriting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var today by remember { mutableStateOf(initialDate()) }
    var nowMinute by remember { mutableIntStateOf(clockMinute()) }
    LaunchedEffect(Unit) {
        while (true) {
            today = initialDate()
            nowMinute = clockMinute()
            delay(15_000)
        }
    }
    var dayKey by rememberSaveable { mutableStateOf(today.toString()) }
    val day = LocalDate.parse(dayKey)
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var draftDayKey by rememberSaveable { mutableStateOf<String?>(null) }
    var draftMinute by rememberSaveable { mutableStateOf<Int?>(null) }
    fun newDraft(target: LocalDate, minute: Int?) {
        if (!ready || busy) return
        draftDayKey = target.toString()
        draftMinute = minute?.coerceIn(0, 1438)
        editing = "new"
    }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(retry) {
        ready = false
        runCatching { withContext(Dispatchers.IO) { loadEvents(store) } }
            .onSuccess {
                data = it
                ready = true
                error = null
            }
            .onFailure {
                error = "Could not open your calendar. Your saved file has not been replaced."
            }
    }
    fun acceptExport(destination: Uri?, snapshot: ByteArray?) {
        if (exportWriting) return
        exportWriting = true
        // The calendar owns an accepted file write, even if the editor is dismissed.
        val appContext = ctx.applicationContext
        launchCalendarDocumentWrite(
            scope, Dispatchers.IO, destination, snapshot,
            open = { selected ->
                if (selected.scheme != "content") throw IOException()
                appContext.contentResolver.openOutputStream(selected, "w")
            },
        ) { result ->
            exportWriting = false
            val message = result.fold(
                onSuccess = {
                    when (it) {
                        CalendarDocumentResult.CANCELLED -> null
                        CalendarDocumentResult.NO_SNAPSHOT ->
                            "This export was interrupted. Tap Save .ics file again."
                        CalendarDocumentResult.SAVED -> "Event file saved."
                    }
                },
                onFailure = {
                    "Could not finish writing the event file. Check the selected folder before trying again."
                },
            )
            if (message != null) Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
        }
    }
    fun persist(next: List<Entry>, then: () -> Unit) {
        if (!ready || busy) return
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { store.save(next) } }
                .onSuccess {
                    data = next.sortedWith(Entry.order)
                    then()
                }
                .onFailure { error = "Could not save the change. Please try again." }
            busy = false
        }
    }
    CalendarHome(
        day = day,
        today = today,
        entries = data,
        ready = ready,
        busy = busy,
        onChooseDay = { dayKey = it.toString() },
        onToday = {
            today = initialDate()
            nowMinute = clockMinute()
            dayKey = today.toString()
        },
        onNew = { newDraft(day, null) },
        onOpen = { if (ready && !busy) editing = it.id },
        currentMinute = nowMinute,
        onNewAt = ::newDraft,
    )
    val editId = editing
    if (ready && editId != null) {
        val event = data.find { it.id == editId }
        if (editId == "new" || event != null)
            key(editId) {
                EventEditor(
                    event,
                    if (editId == "new") draftDayKey?.let { LocalDate.parse(it) } ?: day else day,
                    busy,
                    { if (!busy) editing = null },
                    { e ->
                        persist(data.filterNot { it.id == e.id } + e) {
                            dayKey = e.day.toString()
                            editing = null
                        }
                    },
                    { removing = event?.id },
                    exportWriting = exportWriting,
                    onDocumentChosen = ::acceptExport,
                    suggestedMinute = draftMinute.takeIf { editId == "new" },
                )
            }
    }
    removing?.let { id ->
        AlertDialog(
            onDismissRequest = { if (!busy) removing = null },
            title = { Text("Delete this event?") },
            text = { Text("It will be removed from this device.") },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        persist(data.filterNot { it.id == id }) {
                            removing = null
                            editing = null
                        }
                    },
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { removing = null }) { Text("Keep event") }
            },
        )
    }
    error?.let { msg ->
        AlertDialog(
            onDismissRequest = { if (ready) error = null },
            title = { Text("Calendar unavailable") },
            text = { Text(msg) },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (!ready) retry++
                        error = null
                    }
                ) {
                    Text(if (ready) "OK" else "Retry")
                }
            },
        )
    }
}

@Composable
private fun EventEditor(
    event: Entry?,
    selectedDay: LocalDate,
    busy: Boolean,
    cancel: () -> Unit,
    save: (Entry) -> Unit,
    delete: () -> Unit,
    exportWriting: Boolean,
    onDocumentChosen: (Uri?, ByteArray?) -> Unit,
    suggestedMinute: Int? = null,
) {
    val ctx = LocalContext.current
    var title by rememberSaveable { mutableStateOf(event?.title ?: "") }
    var notes by rememberSaveable { mutableStateOf(event?.notes ?: "") }
    var date by rememberSaveable { mutableStateOf((event?.day ?: selectedDay).toString()) }
    var allDay by rememberSaveable { mutableStateOf(event?.start == null && suggestedMinute == null) }
    var start by rememberSaveable { mutableIntStateOf(event?.start ?: suggestedMinute ?: 540) }
    var end by rememberSaveable {
        mutableIntStateOf(event?.end ?: suggestedMinute?.let { (it + 60).coerceAtMost(1439) } ?: 600)
    }
    var category by rememberSaveable { mutableStateOf(event?.category ?: EventCategory.GENERAL) }
    var categoryMenu by remember { mutableStateOf(false) }
    var warning by rememberSaveable { mutableStateOf<String?>(null) }
    fun pickTime(m: Int, onDone: (Int) -> Unit) {
        TimePickerDialog(
                ctx,
                { _, h, min -> onDone(h * 60 + min) },
                m / 60,
                m % 60,
                android.text.format.DateFormat.is24HourFormat(ctx),
            )
            .show()
    }
    Dialog(onDismissRequest = { if (!busy) cancel() }) {
        Surface(shape = RoundedCornerShape(20.dp)) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    if (event == null) "New event" else "Edit event",
                    style = MaterialTheme.typography.headlineSmall,
                )
                OutlinedTextField(
                    title,
                    { if (it.length <= 160) title = it },
                    singleLine = true,
                    label = { Text("Title") },
                )
                OutlinedButton(
                    onClick = {
                        val d = LocalDate.parse(date)
                        DatePickerDialog(
                                ctx,
                                { _, y, m, n -> date = LocalDate.of(y, m + 1, n).toString() },
                                d.year,
                                d.monthValue - 1,
                                d.dayOfMonth,
                            )
                            .show()
                    }
                ) {
                    Text(dayLabel.format(LocalDate.parse(date)))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("All day", Modifier.weight(1f))
                    Switch(
                        checked = allDay,
                        onCheckedChange = { allDay = it },
                        modifier = Modifier.semantics { contentDescription = "All day" },
                    )
                }
                if (!allDay) {
                    TextButton(onClick = { pickTime(start) { start = it } }) {
                        Text("Starts: " + clock(start))
                    }
                    TextButton(onClick = { pickTime(end) { end = it } }) {
                        Text("Ends: " + clock(end))
                    }
                }
                OutlinedTextField(
                    notes,
                    { if (it.length <= 4000) notes = it },
                    label = { Text("Notes (optional)") },
                    maxLines = 4,
                )
                Box {
                    OutlinedButton(onClick = { categoryMenu = true }, enabled = !busy) {
                        Text("Calendar: " + category.label)
                    }
                    DropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                        EventCategory.entries.forEach { item ->
                            DropdownMenuItem(text = { Text(item.label) }, onClick = {
                                category = item
                                categoryMenu = false
                            })
                        }
                    }
                }
                warning?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(
                    enabled = !busy,
                    onClick = {
                        runCatching {
                                Entry.create(
                                    title,
                                    LocalDate.parse(date),
                                    if (allDay) null else start,
                                    if (allDay) null else end,
                                    notes,
                                    event?.id ?: UUID.randomUUID().toString(),
                                    category,
                                )
                            }
                            .onSuccess(save)
                            .onFailure { warning = it.message }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (busy) "Saving…" else "Save event")
                }
                if (event != null)
                    EventExportPanel(
                        event, enabled = !busy && !exportWriting, onDocumentChosen = onDocumentChosen,
                    )
                Row {
                    TextButton(enabled = !busy, onClick = cancel) { Text("Cancel") }
                    if (event != null)
                        TextButton(enabled = !busy, onClick = delete) { Text("Delete event") }
                }
            }
        }
    }
}

@Composable
private fun EventExportPanel(
    event: Entry,
    enabled: Boolean,
    onDocumentChosen: (Uri?, ByteArray?) -> Unit,
) {
    // Retain only this selected snapshot while the system picker is open, including rotation.
    var pending by rememberSaveable { mutableStateOf<ByteArray?>(null) }
    var includeNotes by remember(event.id) { mutableStateOf(false) }
    val canExport = enabled && pending == null
    val hasNotes = event.notes.isNotEmpty()
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/calendar"),
    ) { destination ->
        val export = pending
        pending = null
        onDocumentChosen(destination, export)
    }
    Text("Export saved event", style = MaterialTheme.typography.titleMedium)
    Text(event.title, style = MaterialTheme.typography.bodyMedium)
    Text(
        dayLabel.format(event.day) + " · " +
            (event.start?.let { clock(it) + " – " + clock(requireNotNull(event.end)) } ?: "All day"),
        style = MaterialTheme.typography.bodySmall,
    )
    Text(
        "The file includes this saved title, date, time (if set), local event ID and export time. " +
            "Unsaved edits are never included.",
        style = MaterialTheme.typography.bodySmall,
    )
    if (hasNotes) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(
                    value = includeNotes,
                    enabled = canExport,
                    role = Role.Checkbox,
                    onValueChange = { includeNotes = it },
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = includeNotes, onCheckedChange = null, enabled = canExport)
            Text("Include saved notes")
        }
    }
    Text(
        when {
            !hasNotes -> "This event has no saved notes."
            includeNotes -> "The full saved notes will be included in this file."
            else -> "Saved notes are not included."
        },
        style = MaterialTheme.typography.bodySmall,
    )
    OutlinedButton(
        enabled = canExport,
        onClick = {
            status = null
            val exportNotes = hasNotes && includeNotes
            includeNotes = false
            try {
                pending = CalendarExport.bytes(event, includeNotes = exportNotes)
                launcher.launch("grapsee-event.ics")
            } catch (_: ActivityNotFoundException) {
                pending = null
                status = "This device has no file picker for calendar files."
            } catch (_: IllegalArgumentException) {
                pending = null
                status = "Could not prepare the saved event for export."
            }
        },
    ) {
        Text("Save .ics file")
    }
    status?.let {
        Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}
