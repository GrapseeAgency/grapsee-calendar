package com.grapsee.calendar

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.os.Bundle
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import java.io.File
import java.io.IOException
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
    protected open fun quickAddInitialInput(): String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val exportWriter = ViewModelProvider(this)[CalendarPickerExportWriter::class.java]
        val accountOwner = if (javaClass == MainActivity::class.java)
            ViewModelProvider(this)[CalendarNativeAccountOwner::class.java] else null
        enableEdgeToEdge()
        setContent {
            val colors = calendarMaterialScheme(calendarSurfaceColors(isSystemInDarkTheme()))
            MaterialTheme(colorScheme = colors) {
                CalendarScreen(::calendarDate, ::calendarMinute, ::calendarStore, ::loadCalendar, ::workspaceDefaults,
                    javaClass == MainActivity::class.java, exportWriter, ::quickAddInitialInput, accountOwner)
            }
        }
    }
}

/** Finishes the user's chosen write across configuration changes without retaining an Activity. */
internal class CalendarPickerExportWriter : ViewModel() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var writing by mutableStateOf(false)
        private set
    var feedback by mutableStateOf<String?>(null)
        private set
    fun dismissFeedback() { feedback = null }

    fun finish(context: Context, staging: CalendarBulkExportStaging, token: String?, destination: Uri?) {
        if (token == null && (destination == null || writing)) return
        val appContext = context.applicationContext
        writing = true
        scope.launch {
            val expired = "This export expired or was interrupted. Generate it again to save a file."
            val message = try {
                // Finish this one result even if the UI is destroyed while copying or closing the file.
                withContext(NonCancellable + Dispatchers.IO) {
                    when {
                        destination == null -> { staging.discard(token); null }
                        token == null -> expired
                        else -> {
                            staging.consume(token) {
                                if (destination.scheme != "content") throw IOException()
                                appContext.contentResolver.openOutputStream(destination, "w")
                            }
                            "Calendar file saved."
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: CalendarBulkExportUnavailable) {
                expired
            } catch (_: Exception) {
                "Could not finish writing the calendar file. Check the destination."
            } finally {
                writing = false
            }
            if (message != null) feedback = message
        }
    }

    override fun onCleared() {
        scope.cancel()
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
    exportWriter: CalendarPickerExportWriter,
    newQuickInput: () -> String,
    accountOwner: CalendarNativeAccountOwner?,
) {
    val ctx = LocalContext.current
    val nativeLinkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        accountOwner?.browserResult(result.data.takeIf { result.resultCode == Activity.RESULT_OK })
    }
    val store = remember { openStore(ctx.applicationContext) }
    val fallbackWorkspace = remember { openDefaults() }
    val scope = rememberCoroutineScope()
    val staging = remember(ctx.applicationContext) {
        CalendarBulkExportStaging(File(ctx.applicationContext.cacheDir, "calendar-export-staging"))
    }
    val stateHolder = rememberSaveableStateHolder()
    val settingsWrites = remember { Mutex() }
    val noticeWrites = remember { Mutex() }
    var committedNotice by remember { mutableStateOf<NoticePreferences?>(null) }
    var committedAutoBackup by remember { mutableStateOf(false) }
    var data by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var workspace by remember { mutableStateOf(fallbackWorkspace) }
    var savedWorkspace by remember { mutableStateOf(fallbackWorkspace) }
    var settingsRevision by remember { mutableLongStateOf(0L) }
    var workspaceReady by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var dataFeedback by rememberSaveable { mutableStateOf<String?>(null) }
    val feedback = dataFeedback ?: exportWriter.feedback
    fun closeFeedback() {
        if (dataFeedback != null) dataFeedback = null
        else exportWriter.dismissFeedback()
    }
    LaunchedEffect(feedback) {
        if (feedback != null) {
            delay(10_000)
            closeFeedback()
        }
    }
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
    fun showAccount() {
        if (busy || routes.last() == "account") return
        val prior = routes.lastIndexOf("account")
        // Reuse an earlier account screen only if it does not discard an editor above it.
        if (prior >= 0 && routes.lastIndexOf("editor") < prior) {
            routes = ArrayList(routes.take(prior + 1))
        } else push("account")
    }
    fun protectOpenDraft(): Boolean {
        if ("editor" !in routes) return false
        error = "An event draft is already open. Go back to finish or cancel it first."
        return true
    }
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
    // Android instance state contains these opaque handles, never calendar bytes.
    var pendingIcsToken by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingJsonToken by rememberSaveable { mutableStateOf<String?>(null) }
    val exportPending = pendingIcsToken != null || pendingJsonToken != null
    var backupPoints by remember { mutableStateOf<List<CalendarBackupPoint>>(emptyList()) }
    var importPreview by remember { mutableStateOf<List<Entry>?>(null) }
    var shortcutRequest by rememberSaveable { mutableStateOf<String?>(null) }
    var eventShortcut by rememberSaveable { mutableStateOf<String?>(null) }
    var quickOpen by rememberSaveable { mutableStateOf(false) }
    var quickSeedWire by rememberSaveable { mutableStateOf<String?>(null) }
    val quickSeed=remember(quickSeedWire){quickSeedWire?.let { runCatching { Codec.decode(it).singleOrNull() }.getOrNull() }}

    LaunchedEffect(staging) {
        withContext(Dispatchers.IO) {
            try { staging.purgeExpired() }
            catch (_: Exception) { android.util.Log.w("CalendarExport", "Private export cache could not be cleaned.") }
        }
    }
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
        savedWorkspace = workspace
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

    var platformDelivery by remember { mutableStateOf(allowNotices && noticePermissionGranted(ctx)) }
    DisposableEffect(ctx, allowNotices) {
        val lifecycle = (ctx as? LifecycleOwner)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME)
                platformDelivery = allowNotices && noticePermissionGranted(ctx)
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(allowNotices, ready, committedNotice, data, platformDelivery) {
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
    val displayZone=rememberCalendarDisplayZone()
    val searchEvents by remember(data,today,displayZone) { derivedStateOf {
        val from=today.minusYears(1)
        val to=today.plusYears(1)
        val near=projectDeviceOccurrences(data,from,to,displayZone)
        val remote=data.flatMap { projectDeviceOccurrence(it,it.day,displayZone) }.filter { it.day !in from..to }
        val later=data.flatMap { firstDeviceOccurrenceAfter(it,to,displayZone) }
        (near+remote+later).distinctBy{it.occurrenceKey}
    } }

    fun showDetail(event: Entry) {
        if (!ready || busy) return
        detailId = event.id
        detailDate = event.occurrenceDay?.toString()
        push("detail")
    }
    fun newDraft(target: LocalDate, minute: Int? = null, title: String = "", copy: Entry? = null): Boolean {
        if (!ready || busy || protectOpenDraft() || target !in CALENDAR_FIRST_DAY..CALENDAR_LAST_DAY) return false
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
        return true
    }
    fun edit(event: Entry): Boolean {
        if (!ready || busy || protectOpenDraft()) return false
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
        return true
    }
    fun updateWorkspace(next: CalendarWorkspace) {
        if (!workspaceReady) {
            error = "Saved settings could not be opened; this change was not saved."
            return
        }
        val revision = ++settingsRevision
        workspace = next
        scope.launch {
            settingsWrites.withLock {
                try {
                    withContext(Dispatchers.IO) { store.workspace.save(next) }
                    savedWorkspace = next
                    committedNotice = next.notice
                    committedAutoBackup = next.autoBackup
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (settingsRevision == revision) workspace = savedWorkspace
                    error = "Could not save these settings. The last saved settings are still available."
                }
            }
        }
    }
    fun startQuickDraft(draft:Entry) {
        if(!newDraft(draft.day,draft.start,draft.title))return
        val seed=draft.copy(id=draftId)
        quickSeedWire=Codec.encode(listOf(seed))
        quickOpen=false
    }
    fun handleShortcut(command:String) {
        if (command!="guide" && protectOpenDraft()) return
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
        } else if(!newDraft(day)) return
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
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri ->
        val token = pendingIcsToken
        pendingIcsToken = null
        exportWriter.finish(ctx, staging, token, uri)
    }
    val jsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val token = pendingJsonToken
        pendingJsonToken = null
        exportWriter.finish(ctx, staging, token, uri)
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
    fun stageExport(json: Boolean, filename: String, prepare: () -> ByteArray) {
        if (!ready || busy || exportWriter.writing || pendingIcsToken != null || pendingJsonToken != null) return
        busy = true
        scope.launch {
            var staged: String? = null
            var deliveredToPicker = false
            try {
                // Only the selected and redacted bytes returned by prepare are written to private cache.
                withContext(Dispatchers.IO) { staged = staging.stage(prepare()) }
                if (json) {
                    pendingJsonToken = staged
                    jsonPicker.launch(filename)
                } else {
                    pendingIcsToken = staged
                    picker.launch(filename)
                }
                deliveredToPicker = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: ActivityNotFoundException) {
                error = "No document picker is available."
            } catch (invalid: IllegalArgumentException) {
                error = invalid.message?.take(120) ?: "Could not prepare the selected events."
            } catch (_: Exception) {
                error = "Could not prepare the selected events."
            } finally {
                if (!deliveredToPicker) {
                    if (json) pendingJsonToken = null else pendingIcsToken = null
                }
                busy = false
                if (!deliveredToPicker && staged != null) {
                    // A destroyed composition may cancel while stage() is still doing disk IO.
                    withContext(NonCancellable + Dispatchers.IO) { staging.discard(staged) }
                }
            }
        }
    }
    fun exportData(selection: CalendarDataSelection) {
        val saved = data
        val filename = if (selection.json) "Grapsee-Calendar.json" else "Grapsee-Calendar.ics"
        stageExport(selection.json, filename) { makeCalendarFile(saved, selection) }
    }
    fun doBackup() {
        if(!ready||busy)return
        busy=true
        val before=data
        scope.launch {
            val r=withContext(Dispatchers.IO){runCatching { store.backups.save(before);store.backups.list() }}
            busy=false
            r.onSuccess{backupPoints=it;dataFeedback="Private event backup saved."}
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
                keep to runCatching { store.backups.list() }.getOrDefault(emptyList())
            }}
            busy=false
            r.onSuccess { pair -> data=pair.first;backupPoints=pair.second
                dataFeedback=if(point==null)"Saved events cleared; private copy kept." else "Saved events restored." }
                .onFailure { error="Could not change saved events. Calendar did not reset the workspace." }
        }
    }
    suspend fun integrityLabel():String = withContext(Dispatchers.IO) {
        runCatching {
            val body=store.load()
            val settings=store.workspace.load(fallbackWorkspace)
            "Pass · ${body.size} events, ${settings.templates.size} templates"
        }.getOrElse { "Could not verify the local files. Nothing changed." }
    }
    fun requestExport(id: String) {
        if (busy || exportWriter.writing || exportPending) return
        includeNotes = false
        exportTarget = id
    }

    CompositionLocalProvider(LocalCalendarWorkspace provides workspace,
        LocalCalendarDisplayZone provides displayZone,LocalCalendarAccountNavigation provides ::showAccount) {
        val selectedColors = calendarMaterialScheme(calendarSurfaceColors())
        MaterialTheme(colorScheme = selectedColors) {
          // Resolve palette only after the saved app appearance is in scope.
          CalendarTactileHost {
            Box(Modifier.fillMaxSize()) {
                stateHolder.SaveableStateProvider(current) {
                when (current) {
                    "home" -> CalendarHome(
                        day = day, today = today, entries = data, ready = ready, busy = busy,
                        onChooseDay = { if (it in CALENDAR_FIRST_DAY..CALENDAR_LAST_DAY) dayKey = it.toString() },
                        onToday = { today = initialDate(); nowMinute = clockMinute(); dayKey = today.toString() },
                        onNew = { newDraft(day) },
                        onOpen = ::showDetail,
                        currentMinute = nowMinute,
                        onNewAt = { date, minute -> newDraft(date, minute) },
                        onSearch = { push("search") },
                        onCalendars = { push("calendars") },
                        onSettings = ::showAccount,
                        onShowWeekNumbers = { updateWorkspace(workspace.copy(showWeekNumbers=it)) },
                        externalShortcut=shortcutRequest,onShortcutHandled={shortcutRequest=null},onAppShortcut=::handleShortcut,
                    )
                    "search" -> CalendarSearchScreen(
                        searchEvents, workspace.calendars, today, "", ::back, ::showDetail,
                        { text -> newDraft(day, title = text) }, ::showAccount,
                    )
                    "calendars" -> CalendarSetsScreen(data, workspace, ::updateWorkspace, ::back, ::showAccount)
                    "templates" -> CalendarTemplatesScreen(
                        workspace, ::updateWorkspace, ::back,
                        { template ->
                            if (routes.size >= 2 && routes[routes.lastIndex - 1] == "editor")
                                pendingTemplate = template.id
                            else applyTemplate(template)
                        }, ::showAccount,
                    )
                    "account" -> CalendarAccountPanel(
                        workspace, ::back, onGeneral={push("settings")}, onCalendars={push("calendars")},
                        onAppearance={push("appearance")}, onTemplates={push("templates")}, onAlerts={push("alerts")},
                        onLocations={push("links")}, onPrivacy={push("offline")}, onData={push("data")},
                        native = accountOwner?.ui ?: CalendarNativeAccountUi(),
                        onPanelOpened = { accountOwner?.panelOpened() },
                        onNativeLink = { accountOwner?.link { nativeLinkLauncher.launch(it) } },
                        onNativeUnlink = { accountOwner?.unlink() },
                        previewMode = !allowNotices,
                    )
                    "settings","appearance" -> CalendarSettingsScreen(
                        workspace, data.size, store.storageBytes(), ::updateWorkspace, ::back,
                        { push("data") }, { newDraft(day) }, { push("alerts") },
                        {push("links")},{push("shortcuts")},{push("data")},{push("offline")},
                        appearanceOnly = current=="appearance",
                    )
                    "links" -> CalendarLinksScreen(workspace.links,data,
                        onSave={updateWorkspace(workspace.copy(links=it));back()},onBack=::back,
                        onQuickAdd={handleShortcut("quick")},onAlerts={push("alerts")})
                    "shortcuts" -> CalendarKeyboardGuide(::back,::showAccount,::handleShortcut,{handleShortcut("quick")})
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
                        val event = source?.let { s -> detailDate?.let {
                            val occurrence=LocalDate.parse(it)
                            if(effectiveEventDates(s,occurrence,occurrence).none())null
                            else if(occurrence==s.day)s else s.copy(day=occurrence,occurrenceDay=occurrence,seriesStartDay=s.day)
                        } ?: if(detailDate==null)s else null }
                        if (event == null || source == null) {
                            LaunchedEffect(ready) { if (ready) back() }
                        } else CalendarEventDetail(
                            event, workspace.bucket(event.bucketId).name, ::back, { edit(source) },
                            { requestExport(event.id) }, { newDraft(event.day, copy = source) },
                            { removing = event.id }, { newDraft(event.day) }, ::showAccount,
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
                                    dayKey = eventDeviceStartDay(event,displayZone).toString()
                                    if (saved != null) { detailId = event.id; detailDate=null; back() } else home()
                                }
                            }, onTemplates = { selected,zone,rule ->
                                templateDate = selected.toString()
                                templateZone = zone
                                templateRepeat = encodeEditorRepeat(rule)
                                push("templates")
                            }, onSettings = ::showAccount, onAlerts = { push("alerts") },
                            defaultTimedZone = workspace.defaultTimeZoneId.takeIf {
                                saved==null && template==null && quickSeed==null && copied==null && start==null
                            },
                        )
                    }
                }
            }

                if (feedback != null) TactileStatus(feedback,::closeFeedback,
                    Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                        .padding(bottom=12.dp))
            }

            if (quickOpen) CalendarQuickAddPanel(today, day, workspace, onCancel = { quickOpen = false },
                onCreate = ::startQuickDraft, initialInput = newQuickInput())
            eventShortcut?.let { action ->
                val options=remember(data,day,displayZone){projectDeviceOccurrences(data,day,day,displayZone).distinctBy{it.sourceOccurrenceKey}}
                TactileAlert(onDismissRequest={eventShortcut=null},title={Text("Choose an event")},
                    text={Column(verticalArrangement=Arrangement.spacedBy(7.dp)) {
                        if(options.isEmpty())Text("No events on the selected day.")
                        options.forEach { displayed ->
                            TactileOption(displayed.title,
                                subtitle=displayed.start?.let { calendarTime(it,workspace.clock24) } ?: "All day",
                                glyph=TactileGlyph.Calendar,onClick={
                                eventShortcut=null
                                val source=data.firstOrNull{it.id==displayed.id}
                                if(source!=null) when(action){
                                    "edit" -> edit(source)
                                    "delete" -> {showDetail(displayed);removing=source.id}
                                    "duplicate" -> newDraft(displayed.occurrenceDay ?: displayed.day,copy=source)
                                    "all-day" -> {
                                        if (edit(source)) quickSeedWire=Codec.encode(listOf(
                                            if(source.start==null)source.copy(start=540,end=540+workspace.defaultDuration)
                                            else source.copy(start=null,end=null,zoneId=null)
                                        ))
                                    }
                                }
                            })
                        }
                    }},confirmButton={TactileAction("Cancel",{eventShortcut=null})})
            }
            importPreview?.let { list ->
                val existing=data.map{it.id.lowercase(java.util.Locale.ROOT)}.toHashSet()
                val bucket=workspace.bucket(workspace.defaultCalendarId)
                val incoming=list.filter{it.id.lowercase(java.util.Locale.ROOT) !in existing}
                    .map{it.copy(category=bucket.category,calendarId=bucket.id)}
                TactileAlert(onDismissRequest={importPreview=null},title={Text("Import calendar events?")},
                    text={Text("${incoming.size} new events into ${bucket.name}. ${list.size-incoming.size} existing identifiers will be skipped. Calendar will not import invitations, alarms or accounts.")},
                    confirmButton={TactileAction("Import ${incoming.size} events",{
                        persist(data+incoming) {importPreview=null}
                    },primary=true,enabled=incoming.isNotEmpty()&&!busy)},
                    dismissButton={TactileAction("Cancel",{importPreview=null})})
            }

            pendingTemplate?.let { id ->
                workspace.templates.firstOrNull { it.id == id }?.let { template ->
                    TactileAlert(
                        onDismissRequest = { pendingTemplate = null },
                        title = { Text("Replace draft fields?") },
                        text = {
                            Text("Use “${template.title}” for this draft? Your selected date stays the same. The title, time, calendar, location, link and notes will be replaced. Nothing is saved until you tap Save.")
                        },
                        confirmButton = { TactileAction("Replace fields",{ applyTemplate(template) },primary=true) },
                        dismissButton = { TactileAction("Keep draft",{ pendingTemplate = null }) },
                    )
                }
            }
            removing?.let { id ->
                TactileAlert(onDismissRequest = { if (!busy) removing = null },
                    title = { Text(if(data.any { it.id==id && it.repeat!=null }) "Delete this series?" else "Delete this event?") },
                    text = { Text(if(data.any { it.id==id && it.repeat!=null }) "All occurrences will be removed from this device." else "It will be removed from this device.") },
                    confirmButton = {
                        TactileAction("Delete",{
                            persist(data.filterNot { it.id == id }) { removing = null; back() }
                        },primary=true,enabled=!busy,dangerous=true)
                    },
                    dismissButton = { TactileAction("Keep event",{ removing = null },enabled=!busy) },
                )
            }
            exportTarget?.let { id ->
                val selected = data.firstOrNull { it.id == id }
                TactileAlert(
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
                        TactileAction("Save .ics file", {
                            val notes = includeNotes
                            val saved = data
                            exportTarget = null
                            stageExport(false, if (id == "all") "Grapsee-Calendar.ics" else "Grapsee-event.ics") {
                                if (id == "all") CalendarExport.calendar(saved, notes)
                                else CalendarExport.bytes(requireNotNull(selected), notes)
                            }
                        },primary=true,enabled=!busy && !exportWriter.writing && !exportPending)
                    },
                    dismissButton = { TactileAction("Cancel",{ exportTarget = null }) },
                )
            }
            error?.let { msg ->
                TactileAlert(
                    onDismissRequest = { if (ready) error = null },
                    title = { Text("Calendar unavailable") }, text = { Text(msg) },
                    confirmButton = { TactileAction(if (ready) "OK" else "Retry",
                        { if (!ready) retry++; error = null },primary=true) },
                )
            }
          }
        }
    }
}
