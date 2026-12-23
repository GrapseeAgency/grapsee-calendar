package com.grapsee.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class CalendarDataSelection(
    val calendarIds: Set<String>,
    val start: LocalDate? = null,
    val end: LocalDate? = null,
    val json: Boolean = false,
    val includeNotes: Boolean = false,
    val includeDetails: Boolean = false,
)
internal data class CalendarBackupPoint(val key: String, val display: String)

private data class DataColors(
    val page: Color, val content: Color, val card: Color, val stroke: Color,
    val text: Color, val muted: Color, val accent: Color, val blueFill: Color,
    val danger: Color, val chip: Color,
)
private val dataLight = DataColors(
    Color(0xfffcfbf7), Color(0xfff8f5f0), Color(0xfffcfbf6), Color(0xffdcd7ce),
    Color(0xff171814), Color(0xff555247), Color(0xff2854a0), Color(0xffe1e8f8),
    Color(0xff963939), Color(0xffece6df),
)
private val dataDark = DataColors(
    Color(0xff17191d), Color(0xff1d1f24), Color(0xff27292f), Color(0xff494b52),
    Color(0xfff3f1ed), Color(0xffc4c1b7), Color(0xffa9c5ff), Color(0xff293d61),
    Color(0xffffacac), Color(0xff34363c),
)
private val dataCard = RoundedCornerShape(10.dp)
private val downloadBlue = Color(0xff2d63d9)
private val dataInset = 13.5.dp
private val dataRule = .65.dp
private val dataRowHeight = 28.15.dp
private val dataInner = 11.7.dp
private enum class DataGlyph { BACK, CHEVRON, PERSON, DOWNLOAD, EXPORT, WARNING }
@Composable
private fun DataIcon(kind: DataGlyph, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val s = size.minDimension / 20f
        fun line(x: Float, y: Float, x2: Float, y2: Float) {
            drawLine(color, Offset(s*x,s*y), Offset(s*x2,s*y2), 1.35f*s, cap=StrokeCap.Round)
        }
        when (kind) {
            DataGlyph.BACK -> { line(12.5f,3f,6.5f,10f); line(6.5f,10f,12.5f,17f) }
            DataGlyph.CHEVRON -> { line(7f,4f,12f,10f); line(12f,10f,7f,16f) }
            DataGlyph.PERSON -> {
                drawCircle(color, 3f*s, Offset(10f*s,7f*s), style=Stroke(1.25f*s))
                line(4f,16f,6.25f,12f); line(6.25f,12f,13.75f,12f); line(13.75f,12f,16f,16f)
            }
            DataGlyph.DOWNLOAD, DataGlyph.EXPORT -> {
                val down = kind == DataGlyph.DOWNLOAD
                line(10f,if(down) 3f else 2f,10f,if(down) 12f else 13f)
                val tip = if(down) 12f else 2f
                val wing = if(down) 8f else 6f
                line(6f,wing,10f,tip); line(10f,tip,14f,wing)
                val edge = if(down) 13f else 8f
                line(3f,edge,3f,17f); line(3f,17f,17f,17f); line(17f,17f,17f,edge)
                if(!down) { line(3f,edge,6f,edge); line(14f,edge,17f,edge) }
            }
            DataGlyph.WARNING -> {
                line(10f,2f,2f,17f); line(2f,17f,18f,17f); line(18f,17f,10f,2f)
                line(10f,7f,10f,11f); drawCircle(color,.9f*s,Offset(10f*s,14f*s))
            }
        }
    }
}

@Composable
private fun DataGroup(label: String, colors: DataColors, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(label,Modifier.semantics{heading()}.padding(bottom=6.dp),color=colors.muted,fontSize=11.sp,lineHeight=14.sp)
        Column(Modifier.fillMaxWidth().shadow(1.25.dp,dataCard).clip(dataCard)
            .background(colors.card).border(.75.dp,colors.stroke,dataCard),content=content)
    }
}

@Composable
private fun DataRow(label: String, colors: DataColors, value: String? = null, caption: String? = null,
                    tag: String? = null, danger: Boolean = false, badge: Boolean = false, last: Boolean = false,
                    height: Dp = if(caption==null) dataRowHeight else 45.3.dp,
                    action: (() -> Unit)? = null) {
    val titleInk = if(danger) colors.danger else colors.text
    val valueInk = if(danger) colors.danger else colors.muted
    BoxWithConstraints(Modifier.fillMaxWidth()
        .then(if(tag!=null) Modifier.testTag(tag) else Modifier)
        .then(if(action!=null) Modifier.clickable(role=Role.Button,onClick=action) else Modifier)) {
        val scaled = LocalDensity.current.fontScale > 1.25f
        val crowded = maxWidth < 325.dp && value!=null && label.length + value.length > 37
        val stacked = scaled || crowded
        val cap = maxWidth * .58f
        val minimum = if(action != null && scaled) maxOf(height,48.dp) else height
        Row(Modifier.fillMaxWidth().heightIn(min=minimum)
            .padding(horizontal=dataInner,vertical=if(caption==null) 5.dp else 6.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label,color=titleInk,fontSize=12.sp,lineHeight=15.sp)
                caption?.let { Text(it,color=colors.muted,fontSize=10.5.sp,lineHeight=14.sp) }
                if(stacked && value!=null) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        if(danger) {
                            DataIcon(DataGlyph.WARNING,titleInk,Modifier.size(12.dp));Spacer(Modifier.width(4.dp))
                        }
                        Text(value,color=valueInk,fontSize=11.sp,lineHeight=14.sp)
                    }
                }
            }
            if(!stacked && value!=null) {
                Spacer(Modifier.width(7.dp))
                if(danger) {
                    DataIcon(DataGlyph.WARNING,titleInk,Modifier.size(13.dp))
                    Spacer(Modifier.width(5.dp))
                }
                Text(value,Modifier.widthIn(max=cap).then(if(badge) Modifier
                    .background(colors.chip,RoundedCornerShape(4.dp)).padding(horizontal=5.dp,vertical=2.dp)
                    else Modifier),color=valueInk,fontSize=11.75.sp,lineHeight=15.sp,textAlign=TextAlign.End)
            }
            if(action!=null && !danger) {
                Spacer(Modifier.width(6.dp))
                DataIcon(DataGlyph.CHEVRON,colors.muted.copy(alpha=.6f),Modifier.size(11.dp))
            }
        }
    }
    if(!last) HorizontalDivider(Modifier.padding(start=dataInner),thickness=dataRule,color=colors.stroke)
}

@Composable
private fun DataToggle(label: String, detail: String, checked: Boolean, colors: DataColors,
                       tag: String, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().testTag(tag).heightIn(min=45.2.dp)
        .toggleable(checked,role=Role.Switch,onValueChange=onChange)
        .padding(horizontal=dataInner,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label,color=colors.text,fontSize=12.sp,lineHeight=16.sp)
            Text(detail,color=colors.muted,fontSize=10.5.sp,lineHeight=14.sp)
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(37.5.dp,23.dp).clip(CircleShape)
            .background(if(checked) downloadBlue else colors.stroke).padding(2.dp)) {
            Box(Modifier.align(if(checked) Alignment.CenterEnd else Alignment.CenterStart)
                .size(19.dp).shadow(1.dp,CircleShape).background(Color.White,CircleShape))
        }
    }
}
@Composable
private fun DataAction(label: String, kind: DataGlyph, colors: DataColors, tag: String,
                       prominent: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = (if(prominent) colors.accent else colors.text).let { if(enabled) it else colors.muted }
    val shape = RoundedCornerShape(if(prominent) 8.dp else 9.dp)
    Row(Modifier.fillMaxWidth().heightIn(min=33.8.dp).testTag(tag)
        .then(if(prominent) Modifier else Modifier.shadow(1.dp,shape))
        .clip(shape).background(if(prominent) colors.blueFill else colors.content)
        .then(if(prominent) Modifier else Modifier.border(.75.dp,colors.stroke,shape))
        .clickable(enabled=enabled,role=Role.Button,onClick=onClick).padding(horizontal=10.dp,vertical=7.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
        DataIcon(kind,ink,Modifier.size(15.dp))
        Spacer(Modifier.width(7.dp))
        Text(label,color=ink,fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.Medium,textAlign=TextAlign.Center)
    }
}
private fun dataCount(n: Int, noun: String) = "$n $noun" + if(n==1) "" else "s"
private fun storageLabel(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(java.util.Locale.getDefault(),"%.1f MB",bytes/(1024.0*1024.0))
    bytes >= 1024L -> String.format(java.util.Locale.getDefault(),"%.1f KB",bytes/1024.0)
    else -> "${bytes.coerceAtLeast(0)} B"
}
private fun dateLabel(day: LocalDate) = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

@Composable
internal fun CalendarDataScreen(
    workspace: CalendarWorkspace, events: List<Entry>, storageBytes: Long, backups: List<CalendarBackupPoint>,
    onBack: () -> Unit, onExport: (CalendarDataSelection) -> Unit, onBackup: () -> Unit,
    onRestore: (CalendarBackupPoint) -> Unit, onImport: () -> Unit, onClear: () -> Unit,
    onOffline: () -> Unit, onAutoBackup: (Boolean) -> Unit,
) {
    val colors = if(calendarDarkTheme()) dataDark else dataLight
    val available = remember(workspace.calendars) { workspace.calendars.map { it.id }.toSet() }
    var ids by remember(available) { mutableStateOf(available) }
    var pendingIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var from by remember { mutableStateOf<LocalDate?>(null) }
    var through by remember { mutableStateOf<LocalDate?>(null) }
    var rangeStart by remember { mutableStateOf(LocalDate.now().coerceIn(CALENDAR_FIRST_DAY,CALENDAR_LAST_DAY)) }
    var rangeEnd by remember { mutableStateOf(rangeStart) }
    var json by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var pane by remember { mutableStateOf<String?>(null) }
    var restoreTarget by remember { mutableStateOf<CalendarBackupPoint?>(null) }
    var clearText by remember { mutableStateOf("") }
    val selection = CalendarDataSelection(ids,from,through,json,notes,details)
    val inCalendars = remember(events,ids) { events.filter { it.bucketId in ids } }
    val unbounded = from == null && through == null
    val chosenCount by key(inCalendars,from,through) {
        produceState<Int?>(initialValue=if(unbounded) inCalendars.size else null) {
            if(!unbounded) {
                val first=from ?: CALENDAR_FIRST_DAY
                val last=through ?: CALENDAR_LAST_DAY
                value=withContext(Dispatchers.Default) {
                    inCalendars.sumOf { series ->
                        ensureActive()
                        effectiveEventDates(series,first,last).count()
                    }
                }
            }
        }
    }
    val recordsLabel = chosenCount?.let { dataCount(it,if(unbounded) "event" else "occurrence") } ?: "Counting…"
    val years = remember(inCalendars) { inCalendars.minOfOrNull { it.day.year }?.let { first ->
        val last = inCalendars.maxOf { it.day.year }; if(first==last) "$first" else "$first – $last"
    } }
    val relative = if(from==null && through==null) listOfNotNull(recordsLabel,years).joinToString(", ")
        else "${from?.let(::dateLabel) ?: "First"} – ${through?.let(::dateLabel) ?: "Last"} • $recordsLabel"
    val names = workspace.calendars.filter { it.id in ids }.joinToString(", ") { it.name }
    fun redact() { notes=false; details=false }
    fun updateCustomDate(start: Boolean, chosen: LocalDate) {
        if(start) { rangeStart=chosen; if(rangeEnd<chosen) rangeEnd=chosen }
        else { rangeEnd=chosen; if(rangeStart>chosen) rangeStart=chosen }
        pane="custom"
    }
    fun applyRange(start: LocalDate?, end: LocalDate?) {
        if(from!=start || through!=end) redact()
        from=start;through=end;pane=null
    }
    BackHandler(onBack=onBack)
    ProvideTextStyle(LocalTextStyle.current.copy(letterSpacing=0.sp)) {
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.page).windowInsetsPadding(WindowInsets.safeDrawing)
        .testTag("calendar-data-management")) {
        val short = maxHeight < 400.dp
        Column(Modifier.align(Alignment.TopCenter).widthIn(max=580.dp).fillMaxSize()) {
        val safeTop=WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
        val safeBottom=WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
        Spacer(Modifier.height(if(short) 0.dp else (41.5.dp-safeTop).coerceIn(0.dp,25.dp)))
        Row(Modifier.fillMaxWidth().heightIn(min=46.5.dp).padding(end=14.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(41.dp,44.dp).clickable(role=Role.Button,onClick=onBack)
                .semantics{contentDescription="Back to settings"}.testTag("calendar-data-back"),contentAlignment=Alignment.Center) {
                DataIcon(DataGlyph.BACK,colors.text,Modifier.size(18.dp))
            }
            Text("Export & Data Management",Modifier.weight(1f),color=colors.text,fontSize=17.sp,lineHeight=21.sp,
                fontWeight=FontWeight.SemiBold)
            Box(Modifier.size(26.dp,44.dp).clickable(role=Role.Button){pane="profile"}
                .semantics{contentDescription="Calendar profile and privacy"},contentAlignment=Alignment.Center) {
                Box(Modifier.size(24.dp).background(colors.chip,CircleShape),contentAlignment=Alignment.Center) {
                    DataIcon(DataGlyph.PERSON,colors.muted,Modifier.size(16.dp))
                }
            }
        }
        HorizontalDivider(thickness=dataRule,color=colors.stroke)
        Column(Modifier.weight(1f).fillMaxWidth().background(colors.content).verticalScroll(rememberScrollState())
            .padding(start=dataInset,end=dataInset,top=14.dp,bottom=10.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            DataGroup("EXPORT CALENDAR DATA (.ICS / JSON)",colors) {
                DataRow("Export Format",colors,if(json) "Calendar JSON (.json)" else "iCalendar (.ics) – Standard",
                    tag="calendar-data-format",action={pane="format"})
                DataRow("Calendars to Include",colors,tag="calendar-data-calendars",action={pendingIds=ids;pane="calendars"})
                Row(Modifier.fillMaxWidth().heightIn(min=dataRowHeight).clickable(role=Role.Button){pendingIds=ids;pane="calendars"}
                    .padding(horizontal=dataInner,vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(if(ids.isEmpty()) "None selected" else "${ids.size} selected ($names)",
                        Modifier.weight(1f),color=colors.muted,fontSize=11.75.sp,lineHeight=15.sp,textAlign=TextAlign.End)
                    Spacer(Modifier.width(6.dp));DataIcon(DataGlyph.CHEVRON,colors.muted.copy(alpha=.6f),Modifier.size(11.dp))
                }
                HorizontalDivider(Modifier.padding(start=dataInner),thickness=dataRule,color=colors.stroke)
                DataRow("Date Range",colors,if(from==null && through==null) "All time ($relative)" else relative,
                    tag="calendar-data-range",action={pane="range"})
                val privacy = listOfNotNull("notes".takeIf{notes},"locations & links".takeIf{details})
                DataRow("Privacy & Sensitive Data",colors,if(privacy.isEmpty()) "Notes & details excluded"
                    else "Include " + privacy.joinToString(" + "),tag="calendar-data-privacy",action={pane="privacy"})
                Column(Modifier.fillMaxWidth().padding(start=dataInner,end=dataInner,top=10.1.dp,bottom=9.dp)) {
                    DataAction(if(json) "Generate .json Export File" else "Generate .ics Export File",
                        DataGlyph.DOWNLOAD,colors,"calendar-data-generate",false,enabled=(chosenCount ?: 0)>0) { onExport(selection); redact() }
                    Text(if(chosenCount==null) "Counting events in this date range…"
                        else if(chosenCount==0) "No events in this selection."
                        else if(from!=null || through!=null) "Only matching dates; repeats exported as individual occurrences."
                        else if(json) "Calendar event records • choose where to save"
                        else "Standard .ics file • works in compatible calendar apps",
                        Modifier.fillMaxWidth().padding(top=4.dp),color=colors.muted,fontSize=10.5.sp,lineHeight=14.sp,
                        textAlign=TextAlign.Center)
                }
            }
            DataGroup("LOCAL BACKUP & RESTORE",colors) {
                DataToggle("Automatic Backups","Keep rolling daily local backups on this device",
                    workspace.autoBackup,colors,"calendar-data-auto-backup",onAutoBackup)
                HorizontalDivider(Modifier.padding(start=dataInner),thickness=dataRule,color=colors.stroke)
                DataRow("Backup Destination",colors,"On-device storage • ${dataCount(backups.size,"backup")} retained",
                    action={pane="destination"})
                DataRow("Create Manual Backup Now",colors,backups.firstOrNull()?.let{"Last: ${it.display}"} ?: "No backups yet",
                    tag="calendar-data-backup",badge=backups.isNotEmpty(),height=33.5.dp,action=onBackup)
                DataRow("Restore from Backup",colors,"View ${dataCount(backups.size,"local backup")}",
                    tag="calendar-data-restore",last=true,height=29.dp,action={pane="backups"})
            }
            DataGroup("DATA SYNC & STORAGE",colors) {
                DataRow("Local Data Size",colors,storageLabel(storageBytes)+" • on-device files")
                DataRow("Attachment Storage",colors,"No attachments stored",tag="calendar-data-offline",action=onOffline)
                DataRow("Clear Attachment Cache",colors,"No cache to clear",tag="calendar-data-attachment-cache",
                    action={pane="attachments"})
                DataRow("Clear All Local Data",colors,"Remove saved events",tag="calendar-data-clear",danger=true,last=true,
                    height=28.5.dp,action={clearText="";pane="clear"})
            }
            DataGroup("IMPORT DATA",colors) {
                DataRow("Import .ics / .ical File",colors,caption="Review and merge events into your calendar",
                    tag="calendar-data-import",action=onImport)
                DataRow("Sync with Local System Calendar",colors,"Not connected",badge=true,last=true,
                    height=33.5.dp,action={pane="sync"})
            }
        }
        HorizontalDivider(thickness=dataRule,color=colors.stroke)
        val footerBase=if(short) 7.dp else (30.dp-safeBottom).coerceIn(4.dp,11.dp)
        Box(Modifier.fillMaxWidth().background(colors.page)
            .padding(start=dataInset,end=dataInset,top=if(short) 5.dp else 9.8.dp,bottom=footerBase)) {
            DataAction("Share / Export All Data",DataGlyph.EXPORT,colors,"calendar-data-export-all",true,
                enabled=events.isNotEmpty()) { pane="all" }
        }
        }
    }
    }
    val close: () -> Unit = { pane=null }
    fun closeRestore() { restoreTarget=null; pane=null }
    fun closeClear() { clearText=""; pane=null }
    when(pane) {
        "format" -> TactileModal(onDismissRequest=close,modifier=Modifier.testTag("calendar-data-format-dialog")) {
            TactileHeader("Export Format","Choose a format before generating the file.")
            DataModalBody {
                TactileOption("iCalendar (.ics)","Standard calendar interchange",
                    glyph=TactileGlyph.Ics,cue=TactileCue.Check,
                    selected=!json,modifier=dataRadio("calendar-data-format-ics",!json)) {
                    if(json) redact()
                    json=false
                    pane=null
                }
                TactileOption("Calendar JSON (.json)","Structured saved event records",
                    glyph=TactileGlyph.Json,cue=TactileCue.Check,
                    selected=json,modifier=dataRadio("calendar-data-format-json",json)) {
                    if(!json) redact()
                    json=true
                    pane=null
                }
            }
            TactileFooter(dismiss={ TactileAction("Cancel",close) })
        }
        "calendars" -> TactileModal(onDismissRequest=close,modifier=Modifier.testTag("calendar-data-calendars-dialog")) {
            val selectedAll=pendingIds==available
            TactileHeader("Calendars to Include",dataCount(pendingIds.size,"calendar")+" selected")
            DataModalBody {
                TactileOption(if(selectedAll) "Deselect all" else "Select all",
                    glyph=TactileGlyph.CalendarCheck,cue=if(selectedAll) TactileCue.None else TactileCue.Add,
                    modifier=Modifier.testTag("calendar-data-select-all")) {
                    pendingIds=if(selectedAll) emptySet() else available
                }
                workspace.calendars.forEach { bucket ->
                    val selected=bucket.id in pendingIds
                    DataModalToggle(bucket.name,bucket.category.label,selected,Role.Checkbox,
                        "calendar-data-bucket-${bucket.id}",TactileGlyph.Calendar) {
                        pendingIds=if(selected) pendingIds-bucket.id else pendingIds+bucket.id
                    }
                }
            }
            TactileFooter(dismiss={ TactileAction("Cancel",close) },
                confirm={ TactileAction("Done",{
                    if(ids!=pendingIds) redact()
                    ids=pendingIds
                    pane=null
                },primary=true) })
        }
        "range" -> TactileModal(onDismissRequest=close,modifier=Modifier.testTag("calendar-data-range-dialog")) {
            val today=LocalDate.now().coerceIn(CALENDAR_FIRST_DAY,CALENDAR_LAST_DAY)
            val thisYear=today.withDayOfYear(1) to today.withMonth(12).withDayOfMonth(31)
            val recent=maxOf(CALENDAR_FIRST_DAY,today.minusDays(29)) to today
            TactileHeader("Date Range","Both selected dates are included.")
            DataModalBody {
                DataRangeOption("All time","Keeps any saved repeat rules",unbounded,"calendar-data-range-all",
                    TactileGlyph.Layers) {
                    applyRange(null,null)
                }
                DataRangeOption("Last 30 days","Includes today",from==recent.first && through==recent.second,
                    "calendar-data-range-recent",TactileGlyph.Clock) { applyRange(recent.first,recent.second) }
                DataRangeOption("This year","January through December",from==thisYear.first && through==thisYear.second,
                    "calendar-data-range-year",TactileGlyph.Calendar) { applyRange(thisYear.first,thisYear.second) }
                val customSelected=!unbounded && (from to through)!=recent && (from to through)!=thisYear
                TactileOption("Custom range…","Choose exact start and end dates",glyph=TactileGlyph.CalendarCheck,
                    cue=TactileCue.Check,selected=customSelected,
                    modifier=dataRadio("calendar-data-range-custom",customSelected)) {
                    rangeStart=from ?: today
                    rangeEnd=through ?: today
                    pane="custom"
                }
            }
            TactileFooter(dismiss={ TactileAction("Cancel",close) })
        }
        "custom" -> TactileModal(onDismissRequest=close,modifier=Modifier.testTag("calendar-data-custom-dialog")) {
            TactileHeader("Custom Date Range","Both dates are included.")
            DataModalBody {
                TactileOption("Start",dateLabel(rangeStart),glyph=TactileGlyph.Calendar,
                    modifier=Modifier.testTag("calendar-data-custom-start")) { pane="custom-start" }
                TactileOption("End",dateLabel(rangeEnd),glyph=TactileGlyph.CalendarCheck,
                    modifier=Modifier.testTag("calendar-data-custom-end")) { pane="custom-end" }
            }
            TactileFooter(dismiss={ TactileAction("Cancel",close) },
                confirm={ TactileAction("Apply",{applyRange(rangeStart,rangeEnd)},primary=true) })
        }
        "custom-start","custom-end" -> {
            val start=pane=="custom-start"
            TactileDatePicker(initial=if(start) rangeStart else rangeEnd,
                first=CALENDAR_FIRST_DAY,last=CALENDAR_LAST_DAY,
                onDismissRequest={pane="custom"},onConfirm={chosen -> updateCustomDate(start,chosen)},
                title=if(start) "Choose Start Date" else "Choose End Date")
        }
        "privacy" -> {
            var pendingNotes by remember(notes) { mutableStateOf(notes) }
            var pendingDetails by remember(details) { mutableStateOf(details) }
            TactileModal(onDismissRequest=close,modifier=Modifier.testTag("calendar-data-privacy-dialog")) {
                TactileHeader("Privacy & Sensitive Data","Export files can be read by other apps. Include only what you want to share.")
                DataModalBody {
                    DataModalToggle("Include event notes","Export full saved descriptions",pendingNotes,Role.Switch,
                        "calendar-export-include-notes",TactileGlyph.File){pendingNotes=!pendingNotes}
                    DataModalToggle("Include locations & links","Export saved places and event URLs",pendingDetails,Role.Switch,
                        "calendar-export-include-details",TactileGlyph.Shield){pendingDetails=!pendingDetails}
                }
                TactileFooter(dismiss={ TactileAction("Cancel",close) },
                    confirm={ TactileAction("Done",{notes=pendingNotes;details=pendingDetails;pane=null},primary=true) })
            }
        }
        "profile" -> TactileModal(onDismissRequest=close,modifier=Modifier.testTag("calendar-data-profile-dialog")) {
            TactileHeader("Local Calendar","Calendar stores events locally and does not sync them to Grapsee. You choose where each export is saved.",
                status="Local-first")
            TactileFooter(confirm={ TactileAction("Done",close,primary=true) })
        }
        "attachments" -> TactileModal(onDismissRequest=close,modifier=Modifier.testTag("calendar-data-attachments-dialog")) {
            TactileHeader("Attachment Cache","This Calendar does not store attachments. There is no cache to clear.")
            DataModalBody {
                TactileOption("Offline & Storage","View your saved local data",glyph=TactileGlyph.Offline) {
                    pane=null
                    onOffline()
                }
            }
            TactileFooter(confirm={ TactileAction("Done",close,primary=true) })
        }
        "destination","sync" -> {
            val destination=pane=="destination"
            TactileModal(onDismissRequest=close,modifier=Modifier.testTag(
                if(destination) "calendar-data-destination-dialog" else "calendar-data-sync-dialog")) {
                if(destination) TactileHeader("Backup Destination",
                    "Backups are stored privately on this device. Export a file if you want a separate copy.",status="On-device")
                else TactileHeader("System Calendar Sync",
                    "No system calendar is connected. Grapsee does not read or change device-calendar entries.",
                    status="Not connected")
                TactileFooter(confirm={ TactileAction("Done",close,primary=true) })
            }
        }
        "backups" -> TactileModal(onDismissRequest=close,modifier=Modifier.testTag("calendar-data-backups-dialog")) {
            TactileHeader("Restore from Backup",if(backups.isEmpty()) "There are no local backups to restore."
                else "Choose a local backup to review before restoring.")
            DataModalBody {
                backups.forEach { point ->
                    TactileOption(point.display,"Saved events only",glyph=TactileGlyph.Restore,
                        modifier=Modifier.testTag("calendar-data-backup-point-${point.key}")) {
                        restoreTarget=point
                        pane="restore"
                    }
                }
            }
            TactileFooter(dismiss={ TactileAction("Cancel",close) })
        }
        "restore" -> restoreTarget?.let { point ->
            TactileModal(onDismissRequest=::closeRestore,modifier=Modifier.testTag("calendar-data-restore-dialog")) {
                TactileHeader("Restore this backup?",
                    "${point.display} • replaces saved events only. Templates and settings stay unchanged.")
                TactileFooter(dismiss={ TactileAction("Cancel",::closeRestore) },
                    confirm={ TactileAction("Restore",{closeRestore();onRestore(point)},primary=true) })
            }
        }
        "clear" -> TactileModal(onDismissRequest=::closeClear,modifier=Modifier.testTag("calendar-data-clear-dialog")) {
            TactileHeader("Clear All Local Data?",
                "This removes saved events after creating a private safety backup. Templates and settings stay unchanged; backups remain available.")
            DataModalBody {
                OutlinedTextField(clearText,{clearText=it.take(10)},singleLine=true,label={Text("Type CLEAR to confirm")},
                    modifier=Modifier.fillMaxWidth().testTag("calendar-data-clear-text"),
                    shape=RoundedCornerShape(12.dp),
                    colors=OutlinedTextFieldDefaults.colors(
                        focusedContainerColor=TactileField,unfocusedContainerColor=TactileField,
                        focusedTextColor=TactileInk,unfocusedTextColor=TactileInk,
                        focusedLabelColor=TactileCobalt,unfocusedLabelColor=TactileMuted,
                        focusedBorderColor=TactileCobalt,unfocusedBorderColor=TactileBorder,
                        cursorColor=TactileCobalt,
                        selectionColors=TextSelectionColors(TactileCobalt,TactileTint),
                    ))
            }
            TactileFooter(
                dismiss={ TactileAction("Cancel",::closeClear) },
                confirm={ TactileAction("Clear local data",{
                    if(clearText=="CLEAR") { closeClear(); onClear() }
                },primary=true,enabled=clearText=="CLEAR",dangerous=true) },
            )
        }
        "all" -> TactileModal(onDismissRequest=close,modifier=Modifier.testTag("calendar-data-export-all-dialog")) {
            TactileHeader("Export all calendar events?",
                "Save ${dataCount(events.size,"event")} as ${if(json) "JSON" else "iCalendar"}. Notes, locations and links are excluded. This does not include settings or backup files.")
            TactileFooter(dismiss={ TactileAction("Cancel",close) },
                confirm={ TactileAction("Choose where to save",{
                    pane=null
                    redact()
                    onExport(CalendarDataSelection(available,json=json))
                },primary=true,enabled=events.isNotEmpty()) })
        }
    }
}

@Composable
private fun DataRangeOption(title: String, subtitle: String, selected: Boolean, tag: String,
                            glyph: TactileGlyph, action: () -> Unit) {
    TactileOption(title,subtitle,glyph=glyph,
        cue=TactileCue.Check,selected=selected,
        modifier=dataRadio(tag,selected),onClick=action)
}

private fun dataRadio(tag: String, checked: Boolean): Modifier = Modifier.testTag(tag).semantics {
    role=Role.RadioButton
    selected=checked
}

@Composable
private fun DataModalToggle(title: String, subtitle: String, checked: Boolean, kind: Role,
                            tag: String, glyph: TactileGlyph, action: () -> Unit) {
    TactileOption(title,subtitle,glyph=glyph,cue=if(checked) TactileCue.Check else TactileCue.None,
        selected=checked,modifier=Modifier.testTag(tag).semantics {
            role=kind
            toggleableState=if(checked) ToggleableState.On else ToggleableState.Off
        },onClick=action)
}

@Composable
private fun ColumnScope.DataModalBody(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.weight(1f,fill=false).fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
}
