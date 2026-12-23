package com.grapsee.calendar

import android.app.DatePickerDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.app.TimePickerDialog
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    internal open fun workspaceDefaults(): CalendarWorkspace = CalendarWorkspace()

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
                CalendarScreen(::calendarDate, ::calendarMinute, ::calendarStore, ::loadCalendar, ::workspaceDefaults, javaClass == MainActivity::class.java)
            }
        }
    }
}

@Composable
private fun CalendarScreen(
    initialDate: () -> LocalDate,
    clockMinute: () -> Int,
    openStore: (Context) -> Store,
    loadEvents: (Store) -> List<Entry>,
    openDefaults: () -> CalendarWorkspace,
    allowNotices: Boolean,
) {
    val ctx = LocalContext.current
    val store = remember { openStore(ctx.applicationContext) }
    val fallbackWorkspace = remember { openDefaults() }
    val scope = rememberCoroutineScope()
    val stateHolder = rememberSaveableStateHolder()
    val settingsWrites = remember { Mutex() }
    val noticeWrites = remember { Mutex() }
    var committedNotice by remember { mutableStateOf<NoticePreferences?>(null) }
    var committedAutoBackup by remember { mutableStateOf(false) }
    var data by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var workspace by remember { mutableStateOf(fallbackWorkspace) }
    var workspaceReady by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var exportWriting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var today by remember { mutableStateOf(initialDate()) }
    var nowMinute by remember { mutableIntStateOf(clockMinute()) }
    var dayKey by rememberSaveable { mutableStateOf(today.toString()) }
    val day = LocalDate.parse(dayKey)
    var routes by rememberSaveable { mutableStateOf(arrayListOf("home")) }
    val current = routes.last()
    fun push(key: String) { if (routes.last() != key) routes = ArrayList(routes + key) }
    fun back() { if (routes.size > 1 && !busy) routes = ArrayList(routes.dropLast(1)) }
    fun home() { routes = arrayListOf("home") }
    BackHandler(routes.size > 1) { back() }

    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailDate by rememberSaveable { mutableStateOf<String?>(null) }
    var editorId by rememberSaveable { mutableStateOf<String?>(null) }
    var draftId by rememberSaveable { mutableStateOf("") }
    var draftDayKey by rememberSaveable { mutableStateOf(day.toString()) }
    var draftMinute by rememberSaveable { mutableStateOf<Int?>(null) }
    var draftText by rememberSaveable { mutableStateOf("") }
    var draftTemplate by rememberSaveable { mutableStateOf<String?>(null) }
    var templateDate by rememberSaveable { mutableStateOf<String?>(null) }
    var templateZone by rememberSaveable { mutableStateOf<String?>(null) }
    var templateRepeat by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingTemplate by rememberSaveable { mutableStateOf<String?>(null) }
    var duplicateOf by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var exportTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var includeNotes by rememberSaveable { mutableStateOf(false) }
    var exportSnapshot by rememberSaveable { mutableStateOf<ByteArray?>(null) }
    var jsonSnapshot by rememberSaveable { mutableStateOf<ByteArray?>(null) }
    var backupPoints by remember { mutableStateOf<List<CalendarBackupPoint>>(emptyList()) }
    var importPreview by remember { mutableStateOf<List<Entry>?>(null) }
    var shortcutRequest by rememberSaveable { mutableStateOf<String?>(null) }
    var eventShortcut by rememberSaveable { mutableStateOf<String?>(null) }
    var quickOpen by rememberSaveable { mutableStateOf(false) }
    var quickSeedWire by rememberSaveable { mutableStateOf<String?>(null) }
    val quickSeed=remember(quickSeedWire){quickSeedWire?.let { runCatching { Codec.decode(it).singleOrNull() }.getOrNull() }}

    LaunchedEffect(Unit) {
        while (true) {
            today = initialDate()
            nowMinute = clockMinute()
            delay(15_000)
        }
    }
    LaunchedEffect(retry) {
        ready = false
        workspaceReady = false
        val prefs = withContext(Dispatchers.IO) { runCatching { store.workspace.load(fallbackWorkspace) } }
        workspace = prefs.getOrDefault(fallbackWorkspace)
        workspaceReady = prefs.isSuccess
        committedNotice = prefs.getOrNull()?.notice
        committedAutoBackup=prefs.getOrNull()?.autoBackup == true
        backupPoints=withContext(Dispatchers.IO){runCatching { store.backups.list() }.getOrDefault(emptyList())}
        runCatching { withContext(Dispatchers.IO) { loadEvents(store) } }
            .onSuccess {
                data = it
                ready = true
                error = if (workspaceReady) null else "Settings could not be opened. Your saved settings have not been replaced."
            }
            .onFailure { error = "Could not open your calendar. Your saved file has not been replaced." }
    }

    LaunchedEffect(allowNotices, ready, committedNotice, data) {
        val notice=committedNotice
        if(allowNotices && ready && notice!=null) withContext(Dispatchers.IO) {
            noticeWrites.withLock {
                runCatching { syncCalendarNotices(ctx.applicationContext,data,notice) }
                    .onFailure { android.util.Log.w("CalendarNotices","Local reminders could not be refreshed.") }
                runCatching { reconcileCalendarDigest(ctx.applicationContext,notice) }
                    .onFailure { android.util.Log.w("CalendarNotices","Local digest could not be refreshed.") }
            }
        }
    }
    LaunchedEffect(ready,committedAutoBackup,today,data) {
        if(ready && committedAutoBackup) {
            backupPoints=withContext(Dispatchers.IO) {
                runCatching { store.backups.ensureToday(data);store.backups.list() }.getOrDefault(backupPoints)
            }
        }
    }
    val searchEvents by remember(data,today) { derivedStateOf {
        val from=today.minusYears(1)
        val to=today.plusYears(1)
        occurrencesBetween(data,from,to) + data.filter { it.day !in from..to }
    } }

    fun showDetail(event: Entry) {
        if (!ready || busy) return
        detailId = event.id
        detailDate = event.occurrenceDay?.toString()
        push("detail")
    }
    fun newDraft(target: LocalDate, minute: Int? = null, title: String = "", copy: Entry? = null) {
        if (!ready || busy) return
        stateHolder.removeState("editor")
        editorId = null
        quickSeedWire=null
        draftId = UUID.randomUUID().toString()
        draftDayKey = target.toString()
        draftMinute = minute?.coerceIn(0, 1438)
        draftText = title.take(160)
        draftTemplate = null
        templateZone = null
        templateRepeat = null
        duplicateOf = copy?.id
        push("editor")
    }
    fun edit(event: Entry) {
        stateHolder.removeState("editor")
        editorId = event.id
        quickSeedWire=null
        draftId = event.id
        draftDayKey = event.day.toString()
        draftTemplate = null
        templateZone = null
        templateRepeat = null
        duplicateOf = null
        push("editor")
    }
    fun updateWorkspace(next: CalendarWorkspace) {
        if (!workspaceReady) {
            error = "Saved settings could not be opened; this change was not saved."
            return
        }
        val before = workspace
        workspace = next
        scope.launch {
            runCatching { settingsWrites.withLock { withContext(Dispatchers.IO) { store.workspace.save(next) } } }
                .onSuccess { committedNotice = next.notice;committedAutoBackup=next.autoBackup }
                .onFailure {
                    if (workspace == next) workspace = before
                    error = it.message?.takeIf(String::isNotBlank) ?: "Could not save these settings."
                }
        }
    }
    fun startQuickDraft(draft:Entry) {
        if(!ready||busy)return
        newDraft(draft.day,draft.start,draft.title)
        val seed=draft.copy(id=draftId)
        quickSeedWire=Codec.encode(listOf(seed))
        quickOpen=false
    }
    fun handleShortcut(command:String) {
        when(command) {
            "quick" -> {if(ready&&!busy){home();quickOpen=true}}
            "guide" -> if(current!="shortcuts")push("shortcuts")
            "new" -> {home();newDraft(day)}
            "search" -> {home();push("search")}
            "calendars","focus" -> {home();push("calendars")}
            "edit","delete","duplicate","all-day" -> {home();eventShortcut=command}
            else -> {home();shortcutRequest=command}
        }
    }

    fun applyTemplate(template: CalendarTemplate) {
        val inEditor = current == "templates" && routes.size >= 2 && routes[routes.lastIndex - 1] == "editor"
        if (inEditor) {
            draftDayKey = templateDate ?: draftDayKey
            back()
        } else newDraft(day)
        // Reset the fields only after an explicit choice; keep editorId and identity
        // when applying to an existing draft rather than creating another event.
        stateHolder.removeState("editor")
        duplicateOf = null
        draftTemplate = template.id
        templateDate = null
        pendingTemplate = null
        val count = if (template.uses == Int.MAX_VALUE) Int.MAX_VALUE else template.uses + 1
        updateWorkspace(workspace.copy(templates = listOf(template.copy(uses = count)) + workspace.templates.filterNot { it.id == template.id }))
    }
    fun persist(next: List<Entry>, then: () -> Unit) {
        if (!ready || busy) return
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { store.save(next) } }
                .onSuccess {
                    data = next.sortedWith(Entry.order)
                    busy = false
                    then()
                }
                .onFailure { error = "Could not save the change. Please try again." }
            busy = false
        }
    }
    fun acceptExport(destination: Uri?, snapshot: ByteArray?) {
        if (exportWriting) return
        exportWriting = true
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
                        CalendarDocumentResult.NO_SNAPSHOT -> "This export was interrupted. Tap Save .ics file again."
                        CalendarDocumentResult.SAVED -> "Event file saved."
                    }
                },
                onFailure = { "Could not finish writing the event file. Check the destination." },
            )
            if (message != null) Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri ->
        val snapshot = exportSnapshot
        exportSnapshot = null
        acceptExport(uri, snapshot)
    }
    val jsonPicker=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val snapshot=jsonSnapshot
        jsonSnapshot=null
        acceptExport(uri,snapshot)
    }
    val importPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null && uri.scheme=="content" && ready && !busy) {
            busy=true
            scope.launch {
                val result=withContext(Dispatchers.IO){runCatching {
                    val stream=requireNotNull(ctx.contentResolver.openInputStream(uri)){"Could not read the selected file."}
                    stream.use { importCalendarIcs(it.readCalendarFile()) }
                }}
                busy=false
                result.onSuccess { importPreview=it }
                    .onFailure { error=if(it is IllegalArgumentException)it.message.orEmpty().take(140).ifBlank{"This calendar file is unsupported."}
                        else "Could not read that calendar file. Your events are unchanged." }
            }
        }
    }
    fun exportData(selection:CalendarDataSelection) {
        if(exportWriting||busy)return
        busy=true
        val saved=data
        scope.launch {
            val result=withContext(Dispatchers.IO) { runCatching { makeCalendarFile(saved,selection) } }
            busy=false
            result.onSuccess { bytes ->
                try {
                    if(selection.json) { jsonSnapshot=bytes;jsonPicker.launch("Grapsee-Calendar.json") }
                    else { exportSnapshot=bytes;picker.launch("Grapsee-Calendar.ics") }
                } catch (_: ActivityNotFoundException) {
                    jsonSnapshot=null;exportSnapshot=null;error="No file picker is available."
                }
            }.onFailure { error=it.message?.take(120) ?: "Could not prepare the selected events." }
        }
    }
    fun doBackup() {
        if(!ready||busy)return
        busy=true
        val before=data
        scope.launch {
            val r=withContext(Dispatchers.IO){runCatching { store.backups.save(before);store.backups.list() }}
            busy=false
            r.onSuccess{backupPoints=it;Toast.makeText(ctx,"Private event backup saved.",Toast.LENGTH_SHORT).show()}
                .onFailure{error="Could not save the private backup. No events were changed."}
        }
    }
    fun replaceFromBackup(point:CalendarBackupPoint?) {
        if(!ready||busy)return
        val before=data
        busy=true
        scope.launch {
            val r=withContext(Dispatchers.IO){runCatching {
                val keep=if(point==null)emptyList() else store.backups.restore(point)
                // The safety copy must succeed before replacing current saved events.
                if(before.isNotEmpty())store.backups.save(before)
                store.save(keep)
                keep to store.backups.list()
            }}
            busy=false
            r.onSuccess { pair -> data=pair.first;backupPoints=pair.second
                Toast.makeText(ctx,if(point==null)"Saved events cleared; private copy kept." else "Saved events restored.",Toast.LENGTH_LONG).show() }
                .onFailure { error="Could not change saved events. Calendar did not reset the workspace." }
        }
    }
    fun integrityLabel():String = runCatching {
        val body=store.load()
        val settings=store.workspace.load(fallbackWorkspace)
        "Pass · ${body.size} events, ${settings.templates.size} templates"
    }.getOrElse { "Could not verify the local files. Nothing changed." }
    fun requestExport(id: String) {
        if (exportWriting) return
        includeNotes = false
        exportTarget = id
    }

    CompositionLocalProvider(LocalCalendarWorkspace provides workspace) {
        val dark = calendarDarkTheme()
        val selectedColors = if (dark) darkColorScheme(primary = Color(0xffa9c0ff)) else
            lightColorScheme(primary = Color(0xff305cb8), surface = Color(0xfffaf9f4), background = Color(0xfffaf9f4))
        MaterialTheme(colorScheme = selectedColors) {
            stateHolder.SaveableStateProvider(current) {
                when (current) {
                    "home" -> CalendarHome(
                        day = day, today = today, entries = data, ready = ready, busy = busy,
                        onChooseDay = { dayKey = it.toString() },
                        onToday = { today = initialDate(); nowMinute = clockMinute(); dayKey = today.toString() },
                        onNew = { newDraft(day) },
                        onOpen = ::showDetail,
                        currentMinute = nowMinute,
                        onNewAt = { date, minute -> newDraft(date, minute) },
                        onSearch = { push("search") },
                        onCalendars = { push("calendars") },
                        onSettings = { push("settings") },
                        onShowWeekNumbers = { updateWorkspace(workspace.copy(showWeekNumbers=it)) },
                        externalShortcut=shortcutRequest,onShortcutHandled={shortcutRequest=null},onAppShortcut=::handleShortcut,
                    )
                    "search" -> CalendarSearchScreen(
                        searchEvents, workspace.calendars, today, "", ::back, ::showDetail,
                        { text -> newDraft(day, title = text) }, { push("settings") },
                    )
                    "calendars" -> CalendarSetsScreen(data, workspace, ::updateWorkspace, ::back) { push("settings") }
                    "templates" -> CalendarTemplatesScreen(
                        workspace, ::updateWorkspace, ::back,
                        { template ->
                            if (routes.size >= 2 && routes[routes.lastIndex - 1] == "editor")
                                pendingTemplate = template.id
                            else applyTemplate(template)
                        }, { push("settings") },
                    )
                    "settings" -> CalendarSettingsScreen(
                        workspace, data.size, store.storageBytes(), ::updateWorkspace, ::back,
                        { push("data") }, { newDraft(day) }, { push("alerts") },
                        {push("links")},{push("shortcuts")},{push("data")},{push("offline")},
                    )
                    "links" -> CalendarLinksScreen(workspace.links,data,
                        onSave={updateWorkspace(workspace.copy(links=it));back()},onBack=::back,
                        onQuickAdd={handleShortcut("quick")},onAlerts={push("alerts")})
                    "shortcuts" -> CalendarKeyboardGuide(::back,{push("settings")},::handleShortcut,{handleShortcut("quick")})
                    "offline" -> CalendarOfflineScreen(workspace,data,store.storageBytes(),::integrityLabel,{push("data")},::back)
                    "data" -> CalendarDataScreen(workspace,data,store.storageBytes(),backupPoints,::back,
                        onExport=::exportData,onBackup=::doBackup,onRestore={replaceFromBackup(it)},
                        onImport={if(ready&&!busy)runCatching{importPicker.launch(arrayOf("text/calendar","text/plain","application/octet-stream"))}
                            .onFailure{error="No compatible file picker is available."}},
                        onClear={replaceFromBackup(null)},onOffline={push("offline")},
                        onAutoBackup={if(!busy)updateWorkspace(workspace.copy(autoBackup=it))})
                    "alerts" -> CalendarAlertSettingsScreen(workspace,
                        onSave={ updateWorkspace(workspace.copy(notice=it)); back() },
                        onBack=::back, onQuickAdd={ newDraft(day) }, allowDelivery=allowNotices)
                    "detail" -> {
                        val source = data.firstOrNull { it.id == detailId }
                        val event = source?.let { s -> detailDate?.let { s.copy(day=LocalDate.parse(it)) } ?: s }
                        if (event == null || source == null) {
                            LaunchedEffect(ready) { if (ready) back() }
                        } else CalendarEventDetail(
                            event, workspace.bucket(event.bucketId).name, ::back, { edit(source) },
                            { requestExport(event.id) }, { newDraft(event.day, copy = source) },
                            { removing = event.id }, { newDraft(event.day) }, { push("settings") },
                        )
                    }
                    "editor" -> {
                        val saved = data.firstOrNull { it.id == editorId }
                        val targetDay = LocalDate.parse(draftDayKey)
                        val default = workspace.bucket(workspace.defaultCalendarId)
                        val template = workspace.templates.firstOrNull { it.id == draftTemplate }
                        val copied = data.firstOrNull { it.id == duplicateOf }
                        val start = draftMinute
                        val seed = template?.draft(targetDay, saved?.id ?: draftId)?.copy(
                            zoneId=templateZone, repeat=decodeEditorRepeat(templateRepeat)) ?: quickSeed ?: saved
                            ?: copied?.copy(id = draftId, day=targetDay, title = (copied.title.take(153) + " copy"),
                                repeat=if(copied.day==targetDay) copied.repeat else null)
                            ?: Entry(draftId, draftText, targetDay, start,
                                start?.let { (it + workspace.defaultDuration).coerceAtMost(1439) },
                                "", default.category, calendarId = default.id)
                        if (ready && (editorId == null || saved != null)) CalendarEventForm(
                            saved, seed, workspace.calendars, busy, data,
                            onCancel = { back() },
                            onSave = { event ->
                                persist(data.filterNot { it.id == event.id } + event) {
                                    dayKey = event.day.toString()
                                    if (saved != null) { detailId = event.id; detailDate=null; back() } else home()
                                }
                            }, onTemplates = { selected,zone,rule ->
                                templateDate = selected.toString()
                                templateZone = zone
                                templateRepeat = encodeEditorRepeat(rule)
                                push("templates")
                            }, onSettings = { push("settings") }, onAlerts = { push("alerts") },
                        )
                    }
                }
            }

            if(quickOpen) CalendarQuickAddPanel(today,day,workspace,onCancel={quickOpen=false},onCreate=::startQuickDraft)
            eventShortcut?.let { action ->
                val options=remember(data,day){occurrencesBetween(data,day,day)}
                AlertDialog(onDismissRequest={eventShortcut=null},title={Text("Choose an event")},
                    text={Column(Modifier.heightIn(max=340.dp).verticalScroll(rememberScrollState())) {
                        if(options.isEmpty())Text("No events on the selected day.")
                        options.forEach { displayed ->
                            TextButton(onClick={
                                eventShortcut=null
                                val source=data.firstOrNull{it.id==displayed.id}
                                if(source!=null) when(action){
                                    "edit" -> edit(source)
                                    "delete" -> {showDetail(displayed);removing=source.id}
                                    "duplicate" -> newDraft(displayed.day,copy=source)
                                    "all-day" -> {
                                        edit(source)
                                        quickSeedWire=Codec.encode(listOf(
                                            if(source.start==null)source.copy(start=540,end=540+workspace.defaultDuration)
                                            else source.copy(start=null,end=null,zoneId=null)
                                        ))
                                    }
                                }
                            }){Text(displayed.title)}
                        }
                    }},confirmButton={TextButton(onClick={eventShortcut=null}){Text("Cancel")}})
            }
            importPreview?.let { list ->
                val existing=data.map{it.id.lowercase(java.util.Locale.ROOT)}.toHashSet()
                val bucket=workspace.bucket(workspace.defaultCalendarId)
                val incoming=list.filter{it.id.lowercase(java.util.Locale.ROOT) !in existing}
                    .map{it.copy(category=bucket.category,calendarId=bucket.id)}
                AlertDialog(onDismissRequest={importPreview=null},title={Text("Import calendar events?")},
                    text={Text("${incoming.size} new events into ${bucket.name}. ${list.size-incoming.size} existing identifiers will be skipped. Calendar will not import invitations, alarms or accounts.")},
                    confirmButton={TextButton(enabled=incoming.isNotEmpty()&&!busy,onClick={
                        persist(data+incoming) {importPreview=null}
                    }){Text("Import ${incoming.size} events")}},
                    dismissButton={TextButton(onClick={importPreview=null}){Text("Cancel")}})
            }

            pendingTemplate?.let { id ->
                workspace.templates.firstOrNull { it.id == id }?.let { template ->
                    AlertDialog(
                        onDismissRequest = { pendingTemplate = null },
                        title = { Text("Replace draft fields?") },
                        text = {
                            Text("Use “${template.title}” for this draft? Your selected date stays the same. The title, time, calendar, location, link and notes will be replaced. Nothing is saved until you tap Save.")
                        },
                        confirmButton = { TextButton(onClick = { applyTemplate(template) }) { Text("Replace fields") } },
                        dismissButton = { TextButton(onClick = { pendingTemplate = null }) { Text("Keep draft") } },
                    )
                }
            }
            removing?.let { id ->
                AlertDialog(onDismissRequest = { if (!busy) removing = null },
                    title = { Text(if(data.any { it.id==id && it.repeat!=null }) "Delete this series?" else "Delete this event?") },
                    text = { Text(if(data.any { it.id==id && it.repeat!=null }) "All occurrences will be removed from this device." else "It will be removed from this device.") },
                    confirmButton = {
                        TextButton(enabled = !busy, onClick = {
                            persist(data.filterNot { it.id == id }) { removing = null; back() }
                        }) { Text("Delete") }
                    },
                    dismissButton = { TextButton(enabled = !busy, onClick = { removing = null }) { Text("Keep event") } },
                )
            }
            exportTarget?.let { id ->
                val selected = data.firstOrNull { it.id == id }
                AlertDialog(
                    onDismissRequest = { exportTarget = null },
                    title = { Text(if (id == "all") "Export Calendar" else "Export saved event") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(selected?.title ?: "${data.size} saved events")
                            Row(Modifier.fillMaxWidth().toggleable(includeNotes, role = Role.Checkbox,
                                onValueChange = { includeNotes = it }), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = includeNotes, onCheckedChange = null)
                                Text("Include saved notes")
                            }
                            Text(if (includeNotes) "The full saved notes will be included." else "Saved notes are not included.")
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            val out = runCatching {
                                if (id == "all") CalendarExport.calendar(data, includeNotes)
                                else CalendarExport.bytes(requireNotNull(selected), includeNotes)
                            }
                            exportTarget = null
                            out.onSuccess {
                                exportSnapshot = it
                                try { picker.launch(if (id == "all") "Grapsee-Calendar.ics" else "Grapsee-event.ics") }
                                catch (_: ActivityNotFoundException) {
                                    exportSnapshot = null
                                    error = "No document picker is available."
                                }
                            }.onFailure { error = "Could not prepare this calendar export." }
                        }) { Text("Save .ics file") }
                    },
                    dismissButton = { TextButton(onClick = { exportTarget = null }) { Text("Cancel") } },
                )
            }
            error?.let { msg ->
                AlertDialog(
                    onDismissRequest = { if (ready) error = null },
                    title = { Text("Calendar unavailable") }, text = { Text(msg) },
                    confirmButton = { TextButton(onClick = { if (!ready) retry++; error = null }) {
                        Text(if (ready) "OK" else "Retry")
                    } },
                )
            }
        }
    }
}
