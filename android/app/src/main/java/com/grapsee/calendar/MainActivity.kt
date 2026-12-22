package com.grapsee.calendar

import android.app.DatePickerDialog
import android.content.ActivityNotFoundException
import android.app.TimePickerDialog
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val colors =
                if (isSystemInDarkTheme())
                    darkColorScheme(primary = Color(0xff9cd6c8), secondary = Color(0xffe8bf9e))
                else
                    lightColorScheme(
                        primary = Color(0xff19574b),
                        onPrimary = Color.White,
                        primaryContainer = Color(0xffd7ece4),
                        secondary = Color(0xff83502d),
                        background = Color(0xfffaf8f2),
                        surface = Color(0xfffaf8f2),
                    )
            MaterialTheme(colorScheme = colors) { CalendarScreen() }
        }
    }
}

private val monthLabel = DateTimeFormatter.ofPattern("MMMM uuuu")
private val dayLabel = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)

private fun clock(m: Int) =
    LocalTime.of(m / 60, m % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

@Composable
private fun CalendarScreen() {
    val ctx = LocalContext.current
    val store = remember { Store(ctx.applicationContext) }
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var exportWriting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var dayKey by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    val day = LocalDate.parse(dayKey)
    var agenda by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(retry) {
        ready = false
        runCatching { withContext(Dispatchers.IO) { store.load() } }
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
    val shown =
        data.filter { if (agenda) YearMonth.from(it.day) == YearMonth.from(day) else it.day == day }
    Scaffold(
        floatingActionButton = {
            if (ready)
                ExtendedFloatingActionButton(
                    onClick = { if (!busy) editing = "new" },
                    text = { Text("New event") },
                    icon = { Text("+") },
                )
        }
    ) { insets ->
        LazyColumn(
            Modifier.fillMaxSize().padding(insets),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    "GRAPSEE  /  CALENDAR",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        monthLabel.format(day),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(onClick = { dayKey = LocalDate.now().toString() }) { Text("Today") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = !agenda,
                        onClick = { agenda = false },
                        label = { Text("Month") },
                    )
                    Spacer(Modifier.width(6.dp))
                    FilterChip(
                        selected = agenda,
                        onClick = { agenda = true },
                        label = { Text("Agenda") },
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        enabled = YearMonth.from(day) > YearMonth.of(1900, 1),
                        onClick = { dayKey = day.minusMonths(1).toString() },
                        modifier = Modifier.semantics { contentDescription = "Previous month" },
                    ) {
                        Text("‹")
                    }
                    TextButton(
                        enabled = YearMonth.from(day) < YearMonth.of(2100, 12),
                        onClick = { dayKey = day.plusMonths(1).toString() },
                        modifier = Modifier.semantics { contentDescription = "Next month" },
                    ) {
                        Text("›")
                    }
                }
            }
            if (!agenda) item { MonthGrid(day, data) { dayKey = it.toString() } }
            item {
                Text(
                    if (agenda) "This month" else dayLabel.format(day),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            if (!ready)
                item {
                    if (error == null) Text("Opening your calendar…")
                    else
                        Button(
                            onClick = {
                                error = null
                                retry++
                            }
                        ) {
                            Text("Retry opening calendar")
                        }
                }
            if (ready && shown.isEmpty())
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Column(Modifier.fillMaxWidth().padding(20.dp)) {
                            Text("Nothing scheduled", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (agenda) "Events you add to this month will appear here."
                                else "Add an event to plan this day."
                            )
                        }
                    }
                }
            items(shown, key = { it.id }) { e ->
                ElevatedCard(
                    onClick = { if (!busy) editing = e.id },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            (if (agenda)
                                e.day.format(DateTimeFormatter.ofPattern("EEE d")) + "  ·  "
                            else "") +
                                (e.start?.let { clock(it) + " – " + clock(e.end!!) } ?: "All day"),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(e.title, style = MaterialTheme.typography.titleMedium)
                        if (e.notes.isNotEmpty())
                            Text(e.notes, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
    val editId = editing
    if (ready && editId != null) {
        val event = data.find { it.id == editId }
        if (editId == "new" || event != null)
            key(editId) {
                EventEditor(
                    event,
                    day,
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
private fun MonthGrid(selectedDay: LocalDate, entries: List<Entry>, choose: (LocalDate) -> Unit) {
    val month = YearMonth.from(selectedDay)
    val first = month.atDay(1)
    val offset = first.dayOfWeek.value - 1
    val rows = (offset + month.lengthOfMonth() + 6) / 7
    val counts = entries.groupingBy { it.day }.eachCount()
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp)) {
            Row {
                listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(it, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            repeat(rows) { row ->
                Row {
                    repeat(7) { col ->
                        val n = row * 7 + col - offset + 1
                        if (n !in 1..month.lengthOfMonth())
                            Spacer(Modifier.weight(1f).height(48.dp))
                        else {
                            val d = month.atDay(n)
                            val active = d == selectedDay
                            val count = counts[d] ?: 0
                            Box(
                                Modifier.weight(1f)
                                    .height(48.dp)
                                    .background(
                                        if (active) MaterialTheme.colorScheme.primaryContainer
                                        else Color.Transparent,
                                        RoundedCornerShape(12.dp),
                                    )
                                    .clickable { choose(d) }
                                    .clearAndSetSemantics {
                                        role = Role.Button
                                        selected = active
                                        contentDescription =
                                            dayLabel.format(d) + ", " + count + " events"
                                        onClick {
                                            choose(d)
                                            true
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    n.toString(),
                                    fontWeight =
                                        if (active || d == LocalDate.now()) FontWeight.Bold
                                        else FontWeight.Normal,
                                )
                                if (count > 0)
                                    Box(
                                        Modifier.align(Alignment.BottomCenter)
                                            .padding(bottom = 4.dp)
                                            .size(4.dp)
                                            .background(
                                                MaterialTheme.colorScheme.secondary,
                                                RoundedCornerShape(4.dp),
                                            )
                                    )
                            }
                        }
                    }
                }
            }
        }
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
) {
    val ctx = LocalContext.current
    var title by rememberSaveable { mutableStateOf(event?.title ?: "") }
    var notes by rememberSaveable { mutableStateOf(event?.notes ?: "") }
    var date by rememberSaveable { mutableStateOf((event?.day ?: selectedDay).toString()) }
    var allDay by rememberSaveable { mutableStateOf(event?.start == null) }
    var start by rememberSaveable { mutableIntStateOf(event?.start ?: 540) }
    var end by rememberSaveable { mutableIntStateOf(event?.end ?: 600) }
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
