package com.grapsee.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

private data class FindPalette(
    val paper: Color, val wash: Color, val card: Color, val stroke: Color,
    val field: Color, val ink: Color, val muted: Color, val blue: Color,
    val selection: Color, val selectionLine: Color, val footer: Color,
)
@Composable private fun findPalette(): FindPalette {
    val c=calendarSurfaceColors()
    return FindPalette(c.page,c.agenda,c.card,c.border,c.addField,c.ink,c.secondary,c.accent,c.todaySurface,c.selectedLine,c.page)
}
private val findInset = 14.dp
private val findShape = RoundedCornerShape(10.dp)
private val findButtonBlue: Color @Composable get() = calendarSurfaceColors().primary
private val chipShape = RoundedCornerShape(8.dp)

@Composable
private fun findHeaderLead(compact: Boolean): Dp {
    // Reference input and title center at y67/390 reference framebuffer.
    val inset = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    return if (compact) 0.dp else (45.dp - inset).coerceIn(0.dp, 22.dp)
}

@Composable
private fun FindTextAction(text: String, ink: Color, modifier: Modifier = Modifier, action: () -> Unit) {
    Box(modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = action),
        contentAlignment = Alignment.Center) {
        Text(text, color = ink, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable private fun categoryInk(category: EventCategory): Color = calendarCategoryAccent(category,when (category) {
    EventCategory.GENERAL -> Color(0xff738c90)
    EventCategory.WORK -> Color(0xff3365cb)
    EventCategory.PERSONAL -> Color(0xff349d6e)
    EventCategory.FOCUS -> Color(0xff9b6dc8)
})
private fun findCount(count: Int, word: String = "event") = "$count $word" + if (count == 1) "" else "s"
private fun clockRange(event: Entry, clock24: Boolean): String =
    if (event.start == null || event.end == null) "All day"
    else "${calendarTime(event.start, clock24)} – ${calendarTime(event.end, clock24)}"
private fun span(event: Entry): String? {
    val minutes = (event.end ?: return null) - (event.start ?: return null)
    return listOfNotNull((minutes / 60).takeIf { it > 0 }?.let { "${it}h" },
        (minutes % 60).takeIf { it > 0 }?.let { "${it}m" }).joinToString(" ")
}

private enum class FindGlyph {
    BACK, SEARCH, CLOSE, PROFILE, PLUS, DOWN, CHECK, STACK, TARGET, CASE, EYE, HOUSE, LEAF, GRID, GLOBE, WATCH, LOCK
}
@Composable private fun FindIcon(type: FindGlyph, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 24
        fun edge(x1: Float, y1: Float, x2: Float, y2: Float) {
            drawLine(color, Offset(x1*u,y1*u), Offset(x2*u,y2*u), 1.6f*u, StrokeCap.Round)
        }
        fun circle(x: Float, y: Float, r: Float) {
            drawCircle(color, r*u, Offset(x*u,y*u), style=Stroke(1.6f*u))
        }
        when (type) {
            FindGlyph.BACK -> { edge(15f,4f,7f,12f); edge(7f,12f,15f,20f) }
            FindGlyph.SEARCH -> { circle(10f,10f,6.8f); edge(15f,15f,21f,21f) }
            FindGlyph.CLOSE -> { edge(7f,7f,17f,17f); edge(17f,7f,7f,17f) }
            FindGlyph.PROFILE -> {
                circle(12f,12f,10f); circle(12f,9f,3f)
                edge(6f,18f,9f,15f); edge(9f,15f,15f,15f); edge(15f,15f,18f,18f)
            }
            FindGlyph.PLUS -> { edge(5f,12f,19f,12f); edge(12f,5f,12f,19f) }
            FindGlyph.DOWN -> { edge(6f,9f,12f,15f); edge(12f,15f,18f,9f) }
            FindGlyph.CHECK -> { edge(4f,12f,9f,17f); edge(9f,17f,19f,7f) }
            FindGlyph.STACK -> {
                edge(3f,8f,12f,3f); edge(12f,3f,21f,8f); edge(21f,8f,12f,13f); edge(12f,13f,3f,8f)
                edge(3f,13f,12f,18f); edge(12f,18f,21f,13f)
                edge(3f,17f,12f,22f); edge(12f,22f,21f,17f)
            }
            FindGlyph.TARGET -> {
                circle(12f,12f,8f); circle(12f,12f,3f)
                edge(12f,1f,12f,5f); edge(12f,19f,12f,23f); edge(1f,12f,5f,12f); edge(19f,12f,23f,12f)
            }
            FindGlyph.CASE -> {
                fun segment(x:Float,y:Float,w:Float,h:Float) = drawRoundRect(color,
                    topLeft=Offset(x*u,y*u),size=androidx.compose.ui.geometry.Size(w*u,h*u),
                    cornerRadius=androidx.compose.ui.geometry.CornerRadius(2*u),style=Stroke(1.5f*u))
                segment(3f,7f,18f,13f); segment(8f,3f,8f,4f); edge(3f,12f,21f,12f)
            }
            FindGlyph.EYE -> {
                drawOval(color,topLeft=Offset(2*u,6*u),size=androidx.compose.ui.geometry.Size(20*u,12*u),style=Stroke(1.4f*u))
                circle(12f,12f,3f)
            }
            FindGlyph.HOUSE -> {
                edge(2f,11f,12f,3f); edge(12f,3f,22f,11f)
                edge(5f,10f,5f,21f); edge(19f,10f,19f,21f); edge(5f,21f,19f,21f)
                edge(10f,21f,10f,15f); edge(10f,15f,14f,15f); edge(14f,15f,14f,21f)
            }
            FindGlyph.LEAF -> {
                rotate(-42f) {
                    drawOval(color,topLeft=Offset(3*u,7*u),size=androidx.compose.ui.geometry.Size(18*u,10*u),style=Stroke(1.4f*u))
                    edge(1f,12f,16f,12f)
                }
            }
            FindGlyph.GRID -> {
                drawRoundRect(color,topLeft=Offset(3*u,4*u),size=androidx.compose.ui.geometry.Size(18*u,16*u),
                    cornerRadius=androidx.compose.ui.geometry.CornerRadius(2*u),style=Stroke(1.4f*u))
                edge(3f,9f,21f,9f)
                for (x in listOf(7f,12f,17f)) for (y in listOf(12f,16f))
                    drawCircle(color,0.9f*u,Offset(x*u,y*u))
            }
            FindGlyph.GLOBE -> {
                circle(12f,12f,9.5f)
                drawOval(color,topLeft=Offset(7*u,2.5f*u),size=androidx.compose.ui.geometry.Size(10*u,19*u),style=Stroke(1.2f*u))
                edge(3f,12f,21f,12f); edge(5f,7f,19f,7f); edge(5f,17f,19f,17f)
            }
            FindGlyph.WATCH -> {
                circle(12f,14f,7.5f); edge(12f,10f,12f,15f); edge(12f,3f,12f,6.5f); edge(9f,3f,15f,3f)
            }
            FindGlyph.LOCK -> {
                edge(7f,11f,7f,8f); edge(17f,11f,17f,8f); edge(7f,8f,10f,5f)
                edge(10f,5f,14f,5f); edge(14f,5f,17f,8f)
                drawRoundRect(color,topLeft=Offset(5*u,11*u),size=androidx.compose.ui.geometry.Size(14*u,10*u),
                    cornerRadius=androidx.compose.ui.geometry.CornerRadius(2*u),style=Stroke(1.4f*u))
            }
        }
    }
}
@Composable private fun FindIconButton(
    icon: FindGlyph, label: String, color: Color, onClick: () -> Unit, width: Int = 44, tag: String? = null, height: Int = 44,
) {
    Box(Modifier.size(width.dp,height.dp).then(if (tag == null) Modifier else Modifier.testTag(tag))
        .clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        FindIcon(icon, color, Modifier.size(19.dp))
    }
}

@Composable private fun FindChip(
    text: String, palette: FindPalette, action: () -> Unit, active: Boolean = false,
    dot: Color? = null, menu: Boolean = false, shaded: Boolean = false, toggle: Boolean = false,
) {
    val interaction = if (toggle) Modifier.selectable(active, role = Role.Checkbox, onClick = action)
        else Modifier.clickable(role = Role.Button, onClick = action)
    Row(Modifier.widthIn(max = 216.dp).heightIn(min = 27.dp).clip(chipShape)
        .background(if (active) palette.selection else if (shaded) palette.field else palette.card)
        .border(0.75.dp, if (active) palette.selectionLine else palette.stroke, chipShape)
        .then(interaction)
        .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (dot != null) Spacer(Modifier.size(7.dp).background(dot, CircleShape))
        Text(text, Modifier.weight(1f, fill = false), color = if (active) palette.blue else palette.ink,
            fontSize = 11.5.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (menu) FindIcon(FindGlyph.DOWN, palette.muted, Modifier.size(12.dp))
    }
}
@Composable private fun FindFooter(text: String, palette: FindPalette, action: () -> Unit) {
    HorizontalDivider(thickness = 0.75.dp, color = palette.stroke)
    Box(Modifier.fillMaxWidth().background(palette.paper)
        .padding(start = findInset, end = findInset, top = 10.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).shadow(1.dp, findShape).clip(findShape)
            .background(palette.footer).border(0.75.dp,palette.stroke,findShape)
            .clickable(role = Role.Button, onClick = action).padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            FindIcon(FindGlyph.PLUS, palette.muted, Modifier.size(17.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, color = palette.muted, fontSize = 11.75.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
@Composable private fun FindFab(label: String, action: () -> Unit) {
    Box(Modifier.size(42.dp).shadow(5.dp, CircleShape).clip(CircleShape).background(findButtonBlue)
        .clickable(role = Role.Button, onClick = action)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        FindIcon(FindGlyph.PLUS, calendarSurfaceColors().onPrimary, Modifier.size(22.dp))
    }
}
@Composable private fun FindSectionLabel(title: String, palette: FindPalette, modifier: Modifier = Modifier) {
    Text(title, modifier.semantics { heading() }, color = palette.muted, fontSize = 11.sp, lineHeight = 14.sp)
}
private enum class FindDate(val label: String) {
    ANY("Any time"), UPCOMING("Upcoming"), TODAY("Today"), PAST("Past");
    fun includes(date: LocalDate, today: LocalDate): Boolean = when (this) {
        ANY -> true
        UPCOMING -> date >= today
        TODAY -> date == today
        PAST -> date < today
    }
}

private fun categorySheetGlyph(category: EventCategory): TactileGlyph = when (category) {
    EventCategory.GENERAL -> TactileGlyph.Calendar
    EventCategory.WORK -> TactileGlyph.Work
    EventCategory.PERSONAL -> TactileGlyph.Leaf
    EventCategory.FOCUS -> TactileGlyph.Target
}

private fun FindDate.sheetGlyph(): TactileGlyph = when (this) {
    FindDate.ANY -> TactileGlyph.Calendar
    FindDate.UPCOMING -> TactileGlyph.ArrowRight
    FindDate.TODAY -> TactileGlyph.Day
    FindDate.PAST -> TactileGlyph.ArrowLeft
}

@Composable
private fun LocalCalendarNameField(value: String, label: String, onValueChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onValueChange, label = { Text(label) },
        modifier = Modifier.fillMaxWidth(), singleLine = true,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = TactileField, unfocusedContainerColor = TactileField,
            disabledContainerColor = TactileField, errorContainerColor = TactileField,
            focusedBorderColor = TactilePrimary, unfocusedBorderColor = TactileBorder,
            focusedTextColor = TactileInk, unfocusedTextColor = TactileInk,
        ))
}

@Composable
internal fun CalendarSearchScreen(
    events: List<Entry>, calendars: List<CalendarBucket>, today: LocalDate, initialQuery: String,
    onBack: () -> Unit, onOpen: (Entry) -> Unit, onAdd: (String) -> Unit, onSettings: () -> Unit,
) {
    val palette = findPalette()
    var query by rememberSaveable(initialQuery) { mutableStateOf(initialQuery) }
    var calendarId by rememberSaveable { mutableStateOf<String?>(null) }
    var date by rememberSaveable { mutableStateOf(FindDate.ANY) }
    var category by rememberSaveable { mutableStateOf<EventCategory?>(null) }
    var locationOnly by rememberSaveable { mutableStateOf(false) }
    var menu by rememberSaveable { mutableStateOf<String?>(null) }
    val bucketById = remember(calendars) { calendars.associateBy { it.id } }
    val matches = remember(events, bucketById, query, calendarId, category, date, locationOnly, today) {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        events.filter { event ->
            val bucket = bucketById[event.bucketId]
            val fields = listOf(event.title, event.location, event.notes, event.url,
                bucket?.name.orEmpty(), event.category.label).joinToString(" ")
            (calendarId == null || event.bucketId == calendarId) &&
                (category == null || (bucket?.category ?: event.category) == category) &&
                date.includes(event.day, today) && (!locationOnly || event.location.isNotBlank()) &&
                words.all { fields.contains(it, ignoreCase = true) }
        }.sortedWith(Entry.order)
    }
    val upcoming = matches.filter { it.day >= today }
    val past = matches.filter { it.day < today }.asReversed()
    val add = { onAdd(query.trim()) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    BackHandler(onBack = onBack)
    BoxWithConstraints(Modifier.fillMaxSize().background(palette.paper).windowInsetsPadding(WindowInsets.safeDrawing)
        .imePadding().testTag("calendar.search.screen")) {
        val compact = maxHeight < 340.dp
        val veryShort = maxHeight < 185.dp
        val narrow = maxWidth < 350.dp
        Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp,end = 6.dp,top = findHeaderLead(compact)),
            verticalAlignment = Alignment.CenterVertically) {
            FindIconButton(FindGlyph.BACK, "Back to calendar", palette.ink, onBack, if (narrow) 34 else 40)
            Row(Modifier.weight(1f).heightIn(min = 30.dp).clip(chipShape).background(palette.field)
                .border(0.75.dp, palette.stroke, chipShape).padding(start = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                FindIcon(FindGlyph.SEARCH, palette.muted, Modifier.size(16.dp))
                Spacer(Modifier.width(7.dp))
                BasicTextField(value=query, onValueChange={ query = it }, singleLine=true,
                    modifier=Modifier.weight(1f).testTag("search-query")
                        .semantics { contentDescription = "Search events" },
                    textStyle=TextStyle(color=palette.ink,fontSize=13.sp,lineHeight=17.sp),
                    cursorBrush=SolidColor(palette.ink),
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
                    keyboardActions=KeyboardActions(onSearch={ focus.clearFocus(); keyboard?.hide() }),
                    decorationBox={ inner ->
                        Box(Modifier.padding(vertical=6.dp)) {
                            if (query.isEmpty()) Text("Search events", color=palette.muted, fontSize=13.sp, lineHeight=17.sp, maxLines=1, overflow=TextOverflow.Ellipsis)
                            inner()
                        }
                    })
                if (query.isNotEmpty()) {
                    Box(Modifier.size(30.dp,30.dp).clickable(role=Role.Button){query=""}
                        .semantics{contentDescription="Clear search"},contentAlignment=Alignment.Center) {
                        Box(Modifier.size(13.dp).background(palette.muted.copy(alpha=0.50f),CircleShape),
                            contentAlignment=Alignment.Center) { FindIcon(FindGlyph.CLOSE,palette.paper,Modifier.size(12.dp)) }
                    }
                }
            }
            FindTextAction("Cancel",palette.ink,Modifier.width(if (narrow) 46.dp else 60.dp),onBack)
            FindIconButton(FindGlyph.PROFILE, "Account & Settings", palette.muted, onSettings, 34)
        }
        HorizontalDivider(thickness=0.75.dp,color=palette.stroke)
        val filters: @Composable (Dp) -> Unit = { inset ->
        Column(Modifier.fillMaxWidth().background(palette.paper).padding(top = 10.dp,bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = inset),
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                FindChip(calendarId?.let(bucketById::get)?.name ?: "All Calendars", palette,
                    { focus.clearFocus(); keyboard?.hide(); menu = "calendar" }, active = calendarId != null, menu = true)
                FindChip("Date: ${date.label}", palette, { focus.clearFocus(); keyboard?.hide(); menu = "date" },
                    active = date != FindDate.ANY, menu = true, shaded = true)
                listOf(EventCategory.WORK, EventCategory.PERSONAL, EventCategory.FOCUS, EventCategory.GENERAL)
                    .forEach { value ->
                        FindChip(value.label, palette, { category = if (category == value) null else value },
                            active = category == value, dot = categoryInk(value), toggle = true)
                    }
            }
            Box(Modifier.padding(horizontal = inset)) {
                FindChip("Has Location",palette,{locationOnly = !locationOnly},active=locationOnly,toggle=true)
            }
        }
        }
        if (!compact) {
            filters(findInset)
            HorizontalDivider(thickness = 0.75.dp,color = palette.stroke)
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(palette.wash)) {
            LazyColumn(Modifier.fillMaxSize().testTag("calendar.search.results"),
                contentPadding=PaddingValues(start=findInset,end=findInset,top=if (compact) 0.dp else 19.dp,
                    bottom=if (veryShort) 12.dp else 62.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                if (compact) item(key="filters") { filters(0.dp) }
                item(key="search-coverage") {
                    Text("Includes occurrences within one year either side of today, distant series starts and the next later occurrence.",
                        color=palette.muted,fontSize=11.sp,lineHeight=15.sp)
                }
                if (upcoming.isNotEmpty()) {
                    item { FindSectionLabel("UPCOMING MATCHES (${upcoming.size})",palette,Modifier.padding(top=2.dp)) }
                    items(upcoming, key={it.occurrenceKey}) { event ->
                        FindResult(event,bucketById[event.bucketId],palette,false) {onOpen(event)}
                    }
                }
                if (past.isNotEmpty()) {
                    item { FindSectionLabel("PAST MATCHES (${past.size})",palette,Modifier.padding(top=10.dp,bottom=2.dp)) }
                    items(past, key={it.occurrenceKey}) { event ->
                        FindResult(event,bucketById[event.bucketId],palette,true) {onOpen(event)}
                    }
                }
                if (matches.isEmpty()) item {
                    Text("No matching events", color=palette.ink, fontSize=14.sp, fontWeight=FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text("Try a different search or clear the filters.",color=palette.muted,fontSize=12.sp)
                }
            }
            if (!veryShort) Box(Modifier.align(Alignment.BottomEnd).padding(end=findInset,bottom=14.dp)) {
                FindFab("New event",add)
            }
        }
        if (!compact) FindFooter(if (query.isBlank()) "Add event…" else "Add event for ${query.trim()}…",palette,add)
        }
    }
    if (menu == "calendar") {
        TactileModal(onDismissRequest = { menu = null }, modifier = Modifier.testTag("search-calendar-sheet"), maxWidth = 318.dp) {
            TactileHeader("Calendars", "Filter search results")
            Spacer(Modifier.height(9.dp))
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TactileOption("All Calendars", glyph = TactileGlyph.CalendarCheck, cue = TactileCue.Check,
                    selected = calendarId == null, modifier = Modifier.testTag("search-calendar-all")) {
                    calendarId = null; menu = null
                }
                calendars.forEach { bucket ->
                    TactileOption(bucket.name, glyph = categorySheetGlyph(bucket.category), cue = TactileCue.Check,
                        selected = calendarId == bucket.id, modifier = Modifier.testTag("search-calendar-${bucket.id}")) {
                        calendarId = bucket.id; menu = null
                    }
                }
            }
            TactileFooter(dismiss = { TactileAction("Cancel", { menu = null }) })
        }
    } else if (menu == "date") {
        TactileModal(onDismissRequest = { menu = null }, modifier = Modifier.testTag("search-date-sheet"), maxWidth = 318.dp) {
            TactileHeader("Date", "Filter search results")
            Spacer(Modifier.height(9.dp))
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FindDate.entries.forEach { value ->
                    TactileOption(value.label, glyph = value.sheetGlyph(), cue = TactileCue.Check,
                        selected = date == value, modifier = Modifier.testTag("search-date-${value.name}")) {
                        date = value; menu = null
                    }
                }
            }
            TactileFooter(dismiss = { TactileAction("Cancel", { menu = null }) })
        }
    }
}

@Composable private fun FindResult(
    event: Entry, bucket: CalendarBucket?, palette: FindPalette, past: Boolean, action: () -> Unit,
) {
    val category = bucket?.category ?: event.category
    val fields = listOf(bucket?.name ?: category.label,event.location,event.notes.lineSequence().firstOrNull().orEmpty())
        .filter { it.isNotBlank() }.joinToString(" • ")
    val date = event.day.format(DateTimeFormatter.ofPattern("EEEE, MMM d, uuuu"))
    val clock24 = LocalCalendarWorkspace.current.clock24
    Column(Modifier.fillMaxWidth().shadow(1.dp,findShape).clip(findShape).background(palette.card)
        .border(1.dp,palette.stroke,findShape).clickable(role=Role.Button,onClick=action)
        .testTag("search-result-${event.id}").heightIn(min=79.dp).padding(horizontal=11.dp,vertical=10.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.Top) {
            Text("$date • ${clockRange(event, clock24)}",Modifier.weight(1f),color=palette.ink,
                fontSize=11.5.sp,lineHeight=15.sp,fontWeight=FontWeight.Medium)
            span(event)?.let {
                Text(it,Modifier.padding(start=7.dp),color=palette.muted,fontSize=10.5.sp,lineHeight=15.sp,maxLines=1)
            }
        }
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            Spacer(Modifier.width(3.5.dp).fillMaxHeight().background(categoryInk(category),CircleShape))
            Column(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(event.title,color=if(past) palette.muted else palette.ink,fontSize=13.sp,lineHeight=17.sp,fontWeight=FontWeight.Medium)
                Text(fields,color=palette.muted,fontSize=11.sp,lineHeight=16.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun CalendarSetsScreen(
    events: List<Entry>, state: CalendarWorkspace, onChange: (CalendarWorkspace) -> Unit,
    onBack: () -> Unit, onSettings: () -> Unit,
) {
    val palette = findPalette()
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var manage by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(EventCategory.GENERAL) }
    var categoryMenu by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val active = state.focusSets.firstOrNull { it.id == state.activeFocus }
    val allIds = state.calendars.mapTo(linkedSetOf()) { it.id }
    val countById = remember(events) { events.groupingBy { it.bucketId }.eachCount() }
    val selectedIds = (active?.calendarIds?.intersect(allIds) ?: allIds) - state.hidden
    fun openCalendar(bucket: CalendarBucket? = null) {
        editingId=bucket?.id; name=bucket?.name.orEmpty(); category=bucket?.category ?: EventCategory.GENERAL
        categoryMenu=false
        dialog="calendar"
    }
    fun openFocus(set: CalendarFocus? = null) {
        editingId=set?.id; name=set?.name.orEmpty()
        picked=ArrayList(set?.calendarIds ?: selectedIds)
        dialog="focus"
    }
    fun flip(id: String) {
        // Manual visibility changes do not rewrite the saved membership of a Focus Set.
        val shown = if (id in selectedIds) selectedIds - id else selectedIds + id
        onChange(state.copy(hidden=allIds - shown,activeFocus=null))
    }
    val chooseAdd = { dialog="add" }
    BackHandler(onBack=onBack)
    BoxWithConstraints(Modifier.fillMaxSize().background(palette.paper).windowInsetsPadding(WindowInsets.safeDrawing)
        .testTag("calendar.sets.screen")) {
        val compact = maxHeight < 340.dp
        val narrow = maxWidth < 350.dp
        Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start=4.dp,end=6.dp,top=findHeaderLead(compact)),
            verticalAlignment=Alignment.CenterVertically) {
            FindIconButton(FindGlyph.BACK,"Back to calendar",palette.ink,onBack,if(narrow) 34 else 38,tag="calendars-back")
            Text("Calendars & Focus Sets",Modifier.weight(1f),color=palette.ink,fontSize=17.sp,lineHeight=21.sp,
                fontWeight=FontWeight.SemiBold)
            Row(Modifier.width(if(narrow) 45.dp else 54.dp).heightIn(min=44.dp)
                .clickable(role=Role.Button,onClick=chooseAdd),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.Center) {
                FindIcon(FindGlyph.PLUS,palette.blue,Modifier.size(15.dp)); Spacer(Modifier.width(3.dp))
                Text("Add",color=palette.blue,fontSize=12.sp,lineHeight=16.sp)
            }
            FindIconButton(FindGlyph.PROFILE,"Account & Settings",palette.muted,onSettings,34)
        }
        HorizontalDivider(thickness=0.75.dp,color=palette.stroke)
        Box(Modifier.weight(1f).fillMaxWidth().background(palette.wash)) {
            val sortedSets = state.focusSets.sortedBy { set ->
                when(set.id) { "work-mode" -> 0; "personal-only" -> 1; "deep-work" -> 3; else -> 4 }
            }
            val split = sortedSets.indexOfFirst { it.id != "work-mode" && it.id != "personal-only" }
                .let { if (it < 0) sortedSets.size else it }
            LazyColumn(Modifier.fillMaxSize(),
                contentPadding=PaddingValues(start=findInset,end=findInset,top=9.dp,bottom=62.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                item {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.SpaceBetween) {
                        FindSectionLabel("FOCUS SETS",palette)
                        Box(Modifier.heightIn(min=21.dp).clickable(role=Role.Button){manage=!manage},
                            contentAlignment=Alignment.CenterEnd) {
                            Text(if(manage) "Done" else "Manage",color=palette.muted,fontSize=11.sp,lineHeight=14.sp)
                        }
                    }
                }
                items(sortedSets.take(split),key={it.id}) { set ->
                    WorkspaceFocusCard(set,state,active,palette) {
                        if(manage) openFocus(set) else onChange(state.copy(activeFocus=set.id))
                    }
                }
                item {
                    FocusCard("All Calendars","Show enabled calendars • " + findCount((allIds-state.hidden).size,"calendar"),
                        active==null,palette,FindGlyph.GRID,FindGlyph.GLOBE){
                        onChange(state.copy(activeFocus=null))
                    }
                }
                items(sortedSets.drop(split),key={it.id}) { set ->
                    WorkspaceFocusCard(set,state,active,palette) {
                        if(manage) openFocus(set) else onChange(state.copy(activeFocus=set.id))
                    }
                }
                item {
                    FindSectionLabel("LOCAL CALENDARS",palette,Modifier.padding(top=10.dp,bottom=4.dp))
                    Column(Modifier.fillMaxWidth().shadow(1.dp,findShape).clip(findShape)
                        .background(palette.card).border(1.dp,palette.stroke,findShape)) {
                        state.calendars.forEachIndexed { index, bucket ->
                            if(index>0) HorizontalDivider(thickness=0.75.dp,color=palette.stroke)
                            val checked=bucket.id in selectedIds
                            Row(Modifier.fillMaxWidth().heightIn(min=45.dp).toggleable(
                                value=checked,role=Role.Checkbox,onValueChange={flip(bucket.id)})
                                .padding(start=11.dp,end=5.dp,top=4.dp,bottom=4.dp),
                                verticalAlignment=Alignment.CenterVertically) {
                                CheckMark(checked,palette,false)
                                Spacer(Modifier.width(10.dp))
                                Spacer(Modifier.size(12.dp).background(categoryInk(bucket.category),CircleShape))
                                Spacer(Modifier.width(9.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(bucket.name,color=palette.ink,fontSize=13.sp,lineHeight=17.sp,fontWeight=FontWeight.Medium)
                                    Text(bucket.category.label + " • Local",color=palette.muted,fontSize=11.sp,lineHeight=14.sp)
                                }
                                Text(findCount(countById[bucket.id] ?: 0),color=palette.muted,fontSize=11.sp,lineHeight=14.sp,maxLines=1)
                                if(manage) TextButton(onClick={openCalendar(bucket)},contentPadding=PaddingValues(horizontal=4.dp)) {
                                    Text("Edit",color=palette.blue,fontSize=11.sp)
                                } else Spacer(Modifier.width(5.dp))
                            }
                        }
                    }
                }
                item {
                    FindSectionLabel("DEVICE & SYSTEM CALENDARS (READ-ONLY)",palette,Modifier.padding(top=10.dp,bottom=5.dp))
                    Column(Modifier.fillMaxWidth().shadow(1.dp,findShape).clip(findShape)
                        .background(palette.card).border(0.75.dp,palette.stroke,findShape)) {
                        UnconnectedCalendar("Holidays","No device holiday calendar connected",palette)
                        HorizontalDivider(thickness=0.75.dp,color=palette.stroke)
                        UnconnectedCalendar("Birthdays","Contacts are not read by Grapsee",palette)
                    }
                }
                item {
                    Row(Modifier.padding(top=4.dp).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        FindChip("Add Calendar…",palette,{openCalendar()})
                        FindChip("Create New Focus Set…",palette,{openFocus()})
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(end=findInset,bottom=14.dp)) {
                FindFab("Add calendar or focus set",chooseAdd)
            }
        }
        if(!compact) FindFooter("Add new calendar…",palette,{openCalendar()})
        }
    }
    when(dialog) {
        "add" -> TactileModal(
            onDismissRequest = { dialog = null }, modifier = Modifier.testTag("calendar-add-sheet"), maxWidth = 292.dp,
        ) {
            TactileHeader("Add to Calendars", "Choose what you want to create", status = "Local-First")
            Column(Modifier.fillMaxWidth().weight(1f,fill=false).verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                TactileOption("Add Calendar", "Create a local calendar stored on this device",
                    glyph = TactileGlyph.CalendarAdd, cue = TactileCue.Add,
                    modifier = Modifier.testTag("calendar-add-local")) { openCalendar() }
                TactileOption("Create Focus Set", "Group active views and toggle calendars together",
                    glyph = TactileGlyph.FocusSet, cue = TactileCue.Add,
                    modifier = Modifier.testTag("calendar-add-focus")) { openFocus() }
            }
            TactileFooter(dismiss = {
                Box(Modifier.fillMaxWidth().testTag("calendar-add-cancel"), contentAlignment = Alignment.Center) {
                    TactileAction("Cancel", { dialog = null })
                }
            })
        }
        "calendar" -> {
            val legal=(editingId!=null || state.calendars.size<100) && name.trim().isNotEmpty() && state.calendars.none {
                it.id!=editingId && it.name.equals(name.trim(),ignoreCase=true)
            }
            if (categoryMenu) TactileModal(onDismissRequest = { categoryMenu = false },
                modifier = Modifier.testTag("calendar-category-sheet"), maxWidth = 306.dp) {
                TactileHeader("Calendar category")
                Spacer(Modifier.height(7.dp))
                Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    EventCategory.entries.forEach { cat ->
                        TactileOption(cat.label, glyph = categorySheetGlyph(cat), cue = TactileCue.Check,
                            selected = category == cat, modifier = Modifier.testTag("calendar-category-${cat.wire}")) {
                            category = cat
                            categoryMenu = false
                        }
                    }
                }
                TactileFooter(dismiss = { TactileAction("Back", { categoryMenu = false }) })
            } else TactileAlert(onDismissRequest={dialog=null},title={Text(if(editingId==null) "Add Calendar" else "Edit Calendar")},
                modifier = Modifier.testTag("calendar-editor-sheet"),
                text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    LocalCalendarNameField(name, "Calendar name") { name = it.take(60) }
                    if(editingId==null && state.calendars.size>=100) Text("Calendar limit reached.")
                    TactileOption(category.label, "Calendar category", glyph = categorySheetGlyph(category),
                        modifier = Modifier.testTag("calendar-show-categories")) { categoryMenu = true }
                }},
                confirmButton={TactileAction("Save", primary = true, enabled = legal, onClick={
                    val previous=state.calendars.firstOrNull {it.id==editingId}
                    val updated=previous?.copy(name=name.trim(),category=category) ?: CalendarBucket(
                        UUID.randomUUID().toString(),name.trim(),category
                    )
                    onChange(state.copy(calendars=if(previous==null) state.calendars+updated
                        else state.calendars.map {if(it.id==previous.id) updated else it}))
                    dialog=null
                })},
                dismissButton={TactileAction("Cancel", { dialog = null })})
        }
        "focus" -> {
            val legal=(editingId!=null || state.focusSets.size<100) && name.trim().isNotEmpty() && !name.trim().equals("All Calendars",ignoreCase=true)
                && picked.isNotEmpty() && state.focusSets.none {it.id!=editingId && it.name.equals(name.trim(),ignoreCase=true)}
            TactileAlert(onDismissRequest={dialog=null},title={Text(if(editingId==null) "Create Focus Set" else "Edit Focus Set")},
                modifier = Modifier.testTag("calendar-focus-editor-sheet"),
                text={Column(Modifier.heightIn(max=330.dp).verticalScroll(rememberScrollState())) {
                    LocalCalendarNameField(name, "Focus set name") { name = it.take(60) }
                    if(editingId==null && state.focusSets.size>=100) Text("Focus set limit reached.")
                    state.calendars.forEach { bucket ->
                        val checked=bucket.id in picked
                        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(checked,role=Role.Checkbox,
                            onValueChange={ picked=ArrayList(if(it) picked+bucket.id else picked-bucket.id) }),
                            verticalAlignment=Alignment.CenterVertically) {
                            CheckMark(checked,palette,false); Spacer(Modifier.width(8.dp)); Text(bucket.name, color = TactileInk)
                        }
                    }
                    if(editingId!=null) TactileAction("Remove focus set", { dialog = "remove" }, dangerous = true)
                }},
                confirmButton={TactileAction("Save", primary = true, enabled = legal, onClick={
                    val previous=state.focusSets.firstOrNull {it.id==editingId}
                    val update=CalendarFocus(previous?.id ?: UUID.randomUUID().toString(),name.trim(),picked.intersect(allIds))
                    onChange(state.copy(focusSets=if(previous==null) state.focusSets+update
                        else state.focusSets.map {if(it.id==previous.id) update else it}))
                    dialog=null
                })},
                dismissButton={TactileAction("Cancel", { dialog = null })})
        }
        "remove" -> TactileAlert(onDismissRequest={dialog="focus"},title={Text("Remove focus set?")},
            text={Text("Events and calendars will stay exactly where they are.")},
            confirmButton={TactileAction("Remove", dangerous = true, onClick = {
                onChange(state.copy(focusSets=state.focusSets.filterNot { it.id==editingId },
                    activeFocus=state.activeFocus.takeUnless {it==editingId}))
                dialog=null
            })},
            dismissButton={TactileAction("Keep", { dialog = "focus" })})
    }
}

@Composable private fun UnconnectedCalendar(title: String, detail: String, palette: FindPalette) {
    Row(Modifier.fillMaxWidth().heightIn(min=45.dp).padding(horizontal=11.dp,vertical=5.dp),
        verticalAlignment=Alignment.CenterVertically) {
        FindIcon(FindGlyph.GRID,palette.muted,Modifier.size(16.dp))
        Spacer(Modifier.width(10.dp))
        Spacer(Modifier.size(12.dp).background(palette.stroke,CircleShape))
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(title,color=palette.ink,fontSize=13.sp,lineHeight=17.sp,fontWeight=FontWeight.Medium)
            Text(detail,color=palette.muted,fontSize=11.sp,lineHeight=14.sp)
        }
        Spacer(Modifier.width(7.dp))
        FindIcon(FindGlyph.LOCK,palette.muted,Modifier.size(16.dp))
    }
}

@Composable private fun CheckMark(checked: Boolean,palette: FindPalette,circle: Boolean) {
    val shape=if(circle) CircleShape else RoundedCornerShape(4.dp)
    Box(Modifier.size(16.dp).clip(shape).background(if(checked) findButtonBlue else Color.Transparent)
        .border(1.dp,if(checked) findButtonBlue else palette.muted,shape),contentAlignment=Alignment.Center) {
        if(checked) FindIcon(FindGlyph.CHECK,calendarSurfaceColors().onPrimary,Modifier.size(13.dp))
    }
}
@Composable private fun WorkspaceFocusCard(
    set: CalendarFocus,state: CalendarWorkspace,active: CalendarFocus?,palette: FindPalette,action: () -> Unit,
) {
    val members=state.calendars.filter { it.id in set.calendarIds }
    val names=members.joinToString(", ") {it.name}
    val icons=when(set.id) {
        "work-mode" -> FindGlyph.CASE to FindGlyph.EYE
        "personal-only" -> FindGlyph.HOUSE to FindGlyph.LEAF
        "deep-work" -> FindGlyph.TARGET to FindGlyph.WATCH
        else -> FindGlyph.STACK to FindGlyph.EYE
    }
    FocusCard(set.name,(if(names.isBlank()) "" else "$names • ") + findCount(members.size,"calendar"),
        active?.id==set.id,palette,icons.first,icons.second,action)
}
@Composable private fun FocusCard(
    name: String,description: String,selected: Boolean,palette: FindPalette,icon: FindGlyph,secondaryIcon: FindGlyph,action: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min=49.dp).shadow(1.dp,findShape).clip(findShape)
        .background(if(selected) palette.selection else palette.card)
        .border(1.dp,if(selected) palette.selectionLine else palette.stroke,findShape)
        .selectable(selected=selected,role=Role.Button,onClick=action)
        .padding(horizontal=11.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
        FindIcon(icon,palette.muted,Modifier.size(17.dp))
        Spacer(Modifier.width(5.dp))
        FindIcon(secondaryIcon,palette.muted,Modifier.size(17.dp))
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(name,color=palette.ink,fontSize=13.sp,lineHeight=17.sp,fontWeight=FontWeight.Medium)
            Text(description,color=palette.muted,fontSize=11.sp,lineHeight=14.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
        }
        if(selected) CheckMark(true,palette,true)
    }
}
