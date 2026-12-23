package com.grapsee.calendar

import android.content.Intent
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private data class LibraryColors(val bg:Color,val card:Color,val outline:Color,val ink:Color,val secondary:Color,val blue:Color,val chip:Color,val field:Color,val toolbar:Color)
@Composable private fun libraryColors():LibraryColors {
    val p=calendarSurfaceColors()
    return LibraryColors(p.page,p.card,p.border,p.ink,p.secondary,p.accent,p.todaySurface,p.addField,p.agenda)
}
private val libraryShape = RoundedCornerShape(10.dp)
@Composable private fun templateColor(c:EventCategory)= calendarCategoryAccent(c,when(c) {
    EventCategory.WORK -> Color(0xff3569d7)
    EventCategory.PERSONAL -> Color(0xff279f64)
    EventCategory.FOCUS -> Color(0xff8951cc)
    else -> Color(0xff92928f)
})
private fun clockLabel(m:Int):String = String.format(Locale.ROOT,"%02d:%02d", m / 60,m % 60)
private fun lengthLabel(start:Int?,end:Int?):String {
    if (start==null || end==null) return "All day"
    val d=end-start
    return listOfNotNull(if(d/60>0) "${d/60}h" else null,if(d%60>0) "${d%60}m" else null).joinToString(" ")
}
internal fun durationTactileGlyph(minutes:Int?):TactileGlyph=when(minutes){
    null->TactileGlyph.Cross
    0->TactileGlyph.DayStart
    15->TactileGlyph.Duration15
    30->TactileGlyph.Duration30
    45->TactileGlyph.Duration45
    60->TactileGlyph.Duration60
    90->TactileGlyph.Duration90
    120->TactileGlyph.Duration120
    180->TactileGlyph.Duration180
    240->TactileGlyph.Duration240
    1440->TactileGlyph.Day
    else->TactileGlyph.Clock
}
private data class SettingsModalChoice(
    val label:String,val glyph:TactileGlyph,val selected:Boolean,val choose:()->Unit,
    val tag:String?=null,val subtitle:String?=null,
)
@Composable private fun templateTactileFieldColors()=OutlinedTextFieldDefaults.colors(
    focusedTextColor=TactileInk,unfocusedTextColor=TactileInk,
    focusedContainerColor=TactileField,unfocusedContainerColor=TactileField,
    cursorColor=TactileCobalt,focusedBorderColor=TactileCobalt,unfocusedBorderColor=TactileBorder,
    focusedLabelColor=TactileCobalt,unfocusedLabelColor=TactileMuted,
    errorTextColor=TactileError,errorCursorColor=TactileError,errorBorderColor=TactileError,
    errorLabelColor=TactileError,
)
@Composable private fun LibraryGlyph(kind:String, color:Color, modifier:Modifier=Modifier.size(18.dp)) {
    Canvas(modifier) {
        val x=size.width; val y=size.height; val w=1.4.dp.toPx()
        fun line(a:Float,b:Float,c:Float,d:Float)=drawLine(color,Offset(a*x,b*y),Offset(c*x,d*y),w,StrokeCap.Round)
        when(kind) {
            "back" -> { line(.62f,.13f,.28f,.5f);line(.28f,.5f,.62f,.87f) }
            "next" -> { line(.35f,.20f,.68f,.5f);line(.68f,.5f,.35f,.80f) }
            "search" -> { drawCircle(color,.29f*x,Offset(.40f*x,.40f*y),style=Stroke(w));line(.60f,.60f,.88f,.88f) }
            "profile" -> { drawCircle(color,.15f*x,Offset(.5f*x,.32f*y),style=Stroke(w));drawArc(color,180f,180f,false,Offset(.17f*x,.48f*y),androidx.compose.ui.geometry.Size(.66f*x,.50f*y),style=Stroke(w)) }
            "menu" -> { listOf(.18f,.5f,.82f).forEach{drawCircle(color,1.15.dp.toPx(),Offset(.5f*x,it*y))} }
            "note" -> {
                drawRect(color,Offset(.09f*x,.04f*y),androidx.compose.ui.geometry.Size(.81f*x,.9f*y),style=Stroke(w*.55f))
                listOf(.27f,.46f,.65f).forEach { line(.24f,it,.75f,it) }
            }
            else -> {line(.5f,.1f,.5f,.9f);line(.1f,.5f,.9f,.5f)}
        }
    }
}
@Composable private fun LibraryHeader(title:String, colors:LibraryColors,onBack:()->Unit,action:String?=null,onAction:()->Unit={},onSettings:(()->Unit)?=null,profileDescription:String="Account & Settings",showProfile:Boolean=true) {
    Row(Modifier.fillMaxWidth().background(colors.toolbar).heightIn(min=46.5.dp).padding(start=8.dp,end=10.5.dp),verticalAlignment=Alignment.CenterVertically){
        Box(Modifier.size(width=33.dp,height=44.dp).clickable(onClick=onBack).semantics{ contentDescription="Back" },contentAlignment=Alignment.Center){LibraryGlyph("back",colors.secondary)}
        Text(title,Modifier.weight(1f),fontWeight=FontWeight.SemiBold,fontSize=17.sp,lineHeight=21.sp,color=colors.ink,letterSpacing=(-.3).sp,maxLines=2,overflow=TextOverflow.Ellipsis)
        if(action!=null){ Row(Modifier.clickable(onClick=onAction).padding(horizontal=6.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically){
            LibraryGlyph("plus",colors.blue,Modifier.size(14.dp)); Spacer(Modifier.width(6.dp));Text(action,fontSize=12.sp,color=colors.blue)
        }}
        if(showProfile)Box(Modifier.size(30.dp).then(if(onSettings!=null)Modifier.clickable(onClick=onSettings).semantics{contentDescription=profileDescription} else Modifier),contentAlignment=Alignment.Center){
            Box(Modifier.size(24.dp).background(colors.chip,CircleShape),contentAlignment=Alignment.Center){LibraryGlyph("profile",colors.blue,Modifier.size(17.dp))}
        }
    }
    HorizontalDivider(color=colors.outline,thickness=.65.dp)
}
@Composable private fun LibraryTopOffset() {
    val safeTop=WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    Spacer(Modifier.height((41.5.dp-safeTop).coerceIn(0.dp,24.dp)))
}
@Composable private fun LibraryFooter(label:String,colors:LibraryColors,onClick:()->Unit){
    HorizontalDivider(color=colors.outline,thickness=.65.dp)
    Row(Modifier.fillMaxWidth().background(colors.toolbar).padding(horizontal=14.dp,vertical=10.dp).shadow(1.dp,libraryShape).clip(libraryShape)
        .background(colors.field).border(.65.dp,colors.outline,libraryShape).clickable(onClick=onClick)
        .heightIn(min=34.5.dp).padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically){
        LibraryGlyph("plus",colors.secondary,Modifier.size(14.dp)); Spacer(Modifier.width(9.dp));Text(label,color=colors.secondary,fontSize=12.sp,lineHeight=16.sp)
    }
    val safeBottom=WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    Spacer(Modifier.height((20.dp-safeBottom).coerceIn(0.dp,20.dp)).background(colors.toolbar))
}
@Composable private fun LibraryFab(label:String,onClick:()->Unit){
    Box(Modifier.size(42.dp).shadow(5.dp,CircleShape).clip(CircleShape).background(calendarSurfaceColors().primary).clickable(onClick=onClick)
        .semantics{contentDescription=label},contentAlignment=Alignment.Center){ LibraryGlyph("plus",calendarSurfaceColors().onPrimary,Modifier.size(19.dp)) }
}
@Composable private fun LibrarySection(s:String,colors:LibraryColors){
    Text(s,Modifier.fillMaxWidth(),fontSize=11.sp,lineHeight=14.sp,color=colors.secondary)
}
@Composable private fun LibraryChip(s:String,selected:Boolean,c:LibraryColors,onClick:()->Unit){
    val shape=RoundedCornerShape(18.dp)
    val minWidth=when(s){"All"->33.dp;"Work"->47.dp;"Personal"->66.dp;"Focus"->53.dp;else->57.dp}
    Box(Modifier.widthIn(min=minWidth).heightIn(min=24.dp).clip(shape).background(if(selected)c.chip else c.toolbar)
        .then(if(selected)Modifier else Modifier.border(.65.dp,c.outline,shape)).clickable(onClick=onClick).padding(horizontal=8.dp,vertical=3.dp),
        contentAlignment=Alignment.Center){
        Text(s,fontSize=11.sp,lineHeight=15.sp,color=if(selected)c.blue else c.ink,maxLines=1)
    }
}

@Composable
internal fun CalendarTemplatesScreen(state:CalendarWorkspace,onChange:(CalendarWorkspace)->Unit,onBack:()->Unit,onUse:(CalendarTemplate)->Unit,onSettings:()->Unit){
    val c=libraryColors()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }
    var editing by remember { mutableStateOf<CalendarTemplate?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<CalendarTemplate?>(null) }
    val found=state.templates.filter { t ->
        (filter=="All" || filter=="Recent" && t.uses>0 || t.category.label==filter) &&
        (query.isBlank() || listOf(t.title,t.location,t.notes,t.category.label).any { it.contains(query.trim(),ignoreCase=true) })
    }
    val frequent=found.filter { it.uses>0 }.sortedByDescending { it.uses }.take(4)
    val remaining=found.filter { t -> frequent.none { it.id==t.id } }
    val create={ editing=null;showEditor=true }
    BackHandler(onBack=onBack)
    Column(Modifier.fillMaxSize().background(c.toolbar).windowInsetsPadding(WindowInsets.safeDrawing).testTag("event-templates")){
        LibraryTopOffset()
        LibraryHeader("Event Templates",c,onBack,"Create",create,onSettings)
        Column(Modifier.fillMaxWidth().background(c.toolbar).padding(horizontal=14.dp).padding(top=13.5.dp,bottom=13.dp)){
            Row(Modifier.fillMaxWidth().heightIn(min=34.dp).shadow(1.dp,libraryShape).clip(libraryShape).background(c.field).border(.7.dp,c.outline,libraryShape).padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically){
                LibraryGlyph("search",c.secondary,Modifier.size(15.dp))
                Spacer(Modifier.width(7.dp))
                BasicTextField(query,{query=it},Modifier.weight(1f).padding(vertical=7.dp).semantics{contentDescription="Search templates"},singleLine=true,textStyle=TextStyle(fontSize=12.sp,lineHeight=16.sp,color=c.ink),
                    decorationBox={inner -> Box{if(query.isEmpty())Text("Search templates...",fontSize=12.sp,lineHeight=16.sp,color=c.secondary);inner()}})
            }
            Row(Modifier.padding(top=10.5.dp).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)){
                listOf("All","Work","Personal","Focus","Recent").forEach { v -> LibraryChip(v,v==filter,c){filter=v} }
            }
        }
        HorizontalDivider(color=c.outline,thickness=.7.dp)
        Box(Modifier.weight(1f).background(c.bg)){
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=14.dp).padding(top=16.dp,bottom=8.dp)){
                if(frequent.isNotEmpty()){
                    LibrarySection("FREQUENTLY USED (${frequent.size})",c)
                    Spacer(Modifier.height(6.dp))
                    frequent.forEachIndexed { i,t ->
                        if(i>0)Spacer(Modifier.height(9.dp))
                        TemplateCard(t,c,true,{onUse(t)},{editing=t;showEditor=true},{onChange(state.copy(templates=state.templates+t.copy(id=UUID.randomUUID().toString(),title=(t.title+" copy").take(160),uses=0)))},{deleteTarget=t})
                    }
                    Spacer(Modifier.height(16.dp))
                }
                LibrarySection("ALL RECIPES & TEMPLATES (${remaining.size})",c)
                Spacer(Modifier.height(6.dp))
                remaining.forEachIndexed { i,t ->
                    if(i>0)Spacer(Modifier.height(9.dp))
                    TemplateCard(t,c,false,{onUse(t)},{editing=t;showEditor=true},{onChange(state.copy(templates=state.templates+t.copy(id=UUID.randomUUID().toString(),title=(t.title+" copy").take(160),uses=0)))},{deleteTarget=t})
                }
                if(found.isEmpty()) Text(if(state.templates.isEmpty())"Create a reusable template for an event you plan often." else "No matching templates.",fontSize=13.sp,color=c.secondary,modifier=Modifier.padding(9.dp))
                Spacer(Modifier.height(48.dp))
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(14.dp)){LibraryFab("Create template",create)}
        }
        LibraryFooter("Add new event template...",c,create)
    }
    if(showEditor) TemplateEditor(editing,state,c,{showEditor=false}) { t ->
        onChange(state.copy(templates=if(editing==null)state.templates+t else state.templates.map{if(it.id==t.id)t else it}))
        showEditor=false
    }
    deleteTarget?.let { t -> TactileAlert(onDismissRequest={deleteTarget=null},title={Text("Delete template?")},text={Text(t.title)},confirmButton={TactileAction("Delete",{onChange(state.copy(templates=state.templates.filterNot{it.id==t.id}));deleteTarget=null},dangerous=true)},dismissButton={TactileAction("Cancel",{deleteTarget=null})}) }
}

@Composable private fun TemplateCard(t:CalendarTemplate,c:LibraryColors,emphasized:Boolean,onUse:()->Unit,onEdit:()->Unit,onCopy:()->Unit,onDelete:()->Unit){
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().shadow(1.dp,libraryShape).clip(libraryShape).background(c.card).border(.75.dp,c.outline,libraryShape)
        .heightIn(min=57.dp).height(IntrinsicSize.Min).padding(horizontal=7.dp,vertical=10.dp),verticalAlignment=Alignment.Top){
        if(emphasized) Box(Modifier.padding(top=2.dp,bottom=1.dp,end=7.dp).width(3.5.dp).fillMaxHeight().background(templateColor(t.category),RoundedCornerShape(2.dp)))
        Column(Modifier.weight(1f).padding(start=if(emphasized)0.dp else 5.dp)){
            Row(verticalAlignment=Alignment.Top){
                Column(Modifier.weight(1f).clickable(onClick=onEdit).padding(top=1.dp,end=4.dp)){
                    Text(buildAnnotatedString{withStyle(SpanStyle(color=c.ink,fontWeight=FontWeight.SemiBold)){append(t.title)};withStyle(SpanStyle(color=c.secondary)){append(" • "+lengthLabel(t.start,t.end))}},fontSize=13.sp,lineHeight=17.sp)
                    Text(listOfNotNull(t.category.label,t.start?.let { st -> t.end?.let { en -> clockLabel(st)+" – "+clockLabel(en) } },t.location.takeIf{it.isNotBlank()}).joinToString(" • "),fontSize=11.sp,lineHeight=15.sp,color=c.secondary,modifier=Modifier.padding(top=2.dp))
                }
                Box(Modifier.widthIn(min=33.dp).heightIn(min=21.dp).clip(RoundedCornerShape(6.dp)).background(c.chip).clickable(onClick=onUse).padding(horizontal=6.dp,vertical=3.dp),contentAlignment=Alignment.Center){
                    Text("Use",fontSize=11.sp,lineHeight=15.sp,color=c.blue,fontWeight=FontWeight.Medium)
                }
                Box(Modifier.size(width=29.dp,height=23.dp).clickable{menu=true}.semantics{contentDescription="Template options"},contentAlignment=Alignment.Center){
                    LibraryGlyph("menu",c.secondary,Modifier.size(13.dp))

                }
            }
            if(t.notes.isNotBlank() || t.url.isNotBlank()){
                Row(Modifier.padding(top=5.dp,end=4.dp).clickable(onClick=onEdit),verticalAlignment=Alignment.Top){
                    LibraryGlyph("note",c.secondary.copy(alpha=.7f),Modifier.padding(top=2.dp).size(10.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Includes: "+listOf(t.notes,t.url).filter{it.isNotBlank()}.joinToString(" • "),fontSize=11.sp,color=c.secondary,lineHeight=15.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                }
            }
        }
    }
    if(menu)TactileModal(onDismissRequest={menu=false}){
        TactileHeader("Template options",t.title)
        TactileOption("Edit",glyph=TactileGlyph.Edit,onClick={menu=false;onEdit()})
        TactileOption("Duplicate",glyph=TactileGlyph.Add,cue=TactileCue.Add,onClick={menu=false;onCopy()})
        TactileOption("Delete",glyph=TactileGlyph.Trash,onClick={menu=false;onDelete()})
        TactileFooter(dismiss={TactileAction("Cancel",{menu=false})})
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun TemplateEditor(existing:CalendarTemplate?,state:CalendarWorkspace,c:LibraryColors,onClose:()->Unit,onSave:(CalendarTemplate)->Unit){
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var selected by remember { mutableStateOf(existing?.calendarId ?: state.defaultCalendarId) }
    var allDay by remember { mutableStateOf(existing!=null && existing.start==null) }
    var start by remember { mutableIntStateOf(existing?.start?:540) }
    var end by remember { mutableIntStateOf(existing?.end?: (540+state.defaultDuration).coerceAtMost(1439)) }
    var location by remember { mutableStateOf(existing?.location.orEmpty()) }
    var notes by remember { mutableStateOf(existing?.notes.orEmpty()) }
    var url by remember { mutableStateOf(existing?.url.orEmpty()) }
    var drop by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val bucket=state.calendars.firstOrNull{it.id==selected}
    var timeField by remember { mutableStateOf("") }
    TactileModal(onDismissRequest=onClose){
        TactileHeader(if(existing==null)"New Template" else "Edit Template","Reusable event details","Local-First")
        Column(Modifier.weight(1f,fill=false).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(title,{title=it.take(160)},label={Text("Title")},modifier=Modifier.fillMaxWidth(),singleLine=true,colors=templateTactileFieldColors())
            TactileOption("Calendar",bucket?.name ?: existing?.category?.label ?: "Calendar",glyph=TactileGlyph.Calendar,onClick={drop=true})
            Row(verticalAlignment=Alignment.CenterVertically){Text("All day",Modifier.weight(1f),color=TactileInk);Switch(allDay,{allDay=it},colors=SwitchDefaults.colors(checkedThumbColor=TactileOnPrimary,checkedTrackColor=TactilePrimary,uncheckedThumbColor=TactileMuted,uncheckedTrackColor=TactileQuiet,uncheckedBorderColor=TactileBorder))}
            if(!allDay){
                TactileOption("Start",clockLabel(start),glyph=TactileGlyph.Clock,onClick={timeField="start"})
                TactileOption("End",clockLabel(end),glyph=TactileGlyph.Clock,onClick={timeField="end"})
            }
            OutlinedTextField(location,{location=it.take(500)},label={Text("Location")},modifier=Modifier.fillMaxWidth(),colors=templateTactileFieldColors())
            OutlinedTextField(url,{url=it.take(1000)},label={Text("URL")},modifier=Modifier.fillMaxWidth(),colors=templateTactileFieldColors())
            OutlinedTextField(notes,{notes=it.take(4000)},label={Text("Notes")},modifier=Modifier.fillMaxWidth(),minLines=2,colors=templateTactileFieldColors())
            if(error.isNotEmpty())Text(error,color=TactileError,fontSize=12.sp)
        }
        TactileFooter(dismiss={TactileAction("Cancel",onClose)},confirm={
            TactileAction("Save",{
                if(title.trim().isEmpty())error="Enter a title."
                else if(!allDay && end<=start)error="End time must be later than start."
                else onSave(CalendarTemplate(id=existing?.id?:UUID.randomUUID().toString(),title=title.trim(),category=bucket?.category?:existing?.category?:EventCategory.GENERAL,start=if(allDay)null else start,end=if(allDay)null else end,location=location.trim(),notes=notes.trim(),url=url.trim(),calendarId=bucket?.id,uses=existing?.uses?:0))
            },primary=true)
        })
    }
    if(drop)TactileModal(onDismissRequest={drop=false}){
        TactileHeader("Choose calendar")
        Column(Modifier.weight(1f,fill=false).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)){
            state.calendars.forEach{b->TactileOption(b.name,glyph=TactileGlyph.Calendar,cue=TactileCue.Check,selected=selected==b.id,onClick={selected=b.id;drop=false})}
        }
        TactileFooter(dismiss={TactileAction("Cancel",{drop=false})})
    }
    if(timeField.isNotEmpty())TactileTimePicker(initial=if(timeField=="start")start else end,clock24=state.clock24,
        onDismissRequest={timeField=""},onConfirm={value->if(timeField=="start")start=value else end=value;timeField=""},title=if(timeField=="start")"Start time" else "End time")

}
@Composable
internal fun CalendarSettingsScreen(state:CalendarWorkspace,eventCount:Int,storageBytes:Long,onChange:(CalendarWorkspace)->Unit,onBack:()->Unit,onExportAll:()->Unit,onQuickAdd:()->Unit,onAlerts:()->Unit,onLinks:()->Unit,onShortcuts:()->Unit,onData:()->Unit,onOffline:()->Unit,appearanceOnly:Boolean=false){
    val c=libraryColors()
    var choose by remember { mutableStateOf("") }
    val context=LocalContext.current
    val openAccount=LocalCalendarAccountNavigation.current
    var status by remember { mutableStateOf("") }
    val current=state.calendars.firstOrNull{it.id==state.defaultCalendarId}
    val deviceZone=LocalCalendarDisplayZone.current
    val localZone=ZonedDateTime.now(deviceZone).format(DateTimeFormatter.ofPattern("z, O",Locale.getDefault()))
    val zoneLabel=state.defaultTimeZoneId?.replace('_',' ') ?: "Device local ($localZone)"
    val capacity=if(storageBytes>=1048576)String.format(Locale.US,"%.1f MB",storageBytes/1048576.0) else String.format(Locale.US,"%.1f KB",storageBytes/1024.0)
    val version=remember(context) { runCatching{context.packageManager.getPackageInfo(context.packageName,0).versionName}.getOrNull() }
    val versionLabel=version?.let{"v$it"} ?: "Version unavailable"
    val typographyLabel=when(state.eventTypography){"compact"->"Compact";"large"->"Large";else->"Standard"}
    val gridLabel=if(state.monthGridStyle=="labels")"Event labels" else "Minimal dots"
    val paletteLabel=when(state.colorPalette){"earth"->"Earth tones";"monochrome"->"Monochrome";else->"Cobalt & Soft Tones"}
    val recentCount=state.links.recentVenues.size
    BackHandler(onBack=onBack)
    Column(Modifier.fillMaxSize().background(c.toolbar).windowInsetsPadding(WindowInsets.safeDrawing).testTag("calendar-settings")){
        LibraryTopOffset()
        LibraryHeader(if(appearanceOnly)"Appearance" else "Settings",c,onBack,onSettings=openAccount,profileDescription="Account & Settings",showProfile=!appearanceOnly)
        Box(Modifier.weight(1f).background(c.bg)){
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=14.dp).padding(top=14.dp,bottom=8.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                SettingsGroup("GENERAL",c){
                    SettingsItem("Start Week On",if(state.startOnSunday)"Sunday" else "Monday",c,action={choose="week"})
                    if(!appearanceOnly){
                    SettingsItem("Time Format",if(state.clock24)"24-hour (13:00)" else "12-hour (1:00 PM)",c,action={choose="time"})
                    SettingsItem("Default Event Duration",if(state.defaultDuration==60)"1 hour" else lengthLabel(0,state.defaultDuration),c,action={choose="duration"})
                    SettingsItem("Time Zone Lock",zoneLabel,c,action={choose="zone"})
                    }
                    SettingsItem("Show Week Numbers",if(state.showWeekNumbers)"On" else "Off",c,
                        checked=state.showWeekNumbers,onToggle={onChange(state.copy(showWeekNumbers=it))},last=true)
                }
                SettingsGroup("APPEARANCE",c){
                    SettingsItem("Theme",when(state.theme){"light"->"Light (Cream)";"dark"->"Dark";else->"System"},c,action={choose="theme"})
                    SettingsItem("Event Typography Size",typographyLabel,c,action={choose="typography"})
                    SettingsItem("Month Grid Style",gridLabel,c,action={choose="grid"})
                    SettingsItem("Color Palette",paletteLabel,c,action={choose="palette"},last=true)
                }
                if(!appearanceOnly){
                SettingsGroup("DEFAULTS & NOTIFICATIONS",c){
                    SettingsItem("Default Calendar",current?.name ?: "General",c,action={choose="calendar"},marker=current?.category?.let{templateColor(it)})
                    SettingsItem("Default Alert Time",state.notice.firstLead?.let { "$it min before" } ?: "None",c,onAlerts)
                    SettingsItem("Second Alert",state.notice.secondLead?.let {"$it min before"} ?: "None",c,onAlerts)
                    SettingsItem("Device Notifications",if(state.notice.localEnabled)"Enabled (device permission applies)" else "Off",c,onAlerts,last=true,badge=true)
                }
                SettingsGroup("MORE TOOLS",c){
                    SettingsItem("Location & Video Calls","Preferences",c,onLinks)
                    SettingsItem("Keyboard & Power Shortcuts","Cheat sheet",c,onShortcuts,last=true)
                }
                SettingsGroup("LOCAL DATA & PRIVACY",c){
                    SettingsItem("Local Storage","On device ($capacity)",c,onData)
                    SettingsItem("Export All Data (.ics)","$eventCount events",c,onExportAll)
                    SettingsItem("Backup & Restore",if(state.autoBackup)"Automatic local" else "Manual local",c,onData)
                    SettingsItem("Clear Local Cache",if(recentCount>0)"$recentCount recent venues" else "No recent venues",c,action={choose="cache"})
                    SettingsItem("Local-First & Offline Status","On device",c,onOffline,last=true)
                }
                SettingsGroup("ABOUT",c){
                    SettingsItem("Grapsee Calendar",versionLabel,c,action={choose="about"})
                    SettingsItem("Local-First Architecture","On device",c,onOffline,last=true)
                }
                Spacer(Modifier.height(50.dp))
                }
            }
            if(!appearanceOnly)Box(Modifier.align(Alignment.BottomEnd).padding(14.dp)){LibraryFab("New event",onQuickAdd)}
        }
        if(!appearanceOnly)LibraryFooter("Quick add event...",c,onQuickAdd)
    }
    if(choose in setOf("week","time","duration","theme","calendar","typography","grid","palette")) {
        val options:List<SettingsModalChoice> = when(choose){
            "week"->listOf(
                SettingsModalChoice("Sunday",TactileGlyph.DayStart,state.startOnSunday,{onChange(state.copy(startOnSunday=true))}),
                SettingsModalChoice("Monday",TactileGlyph.Week,!state.startOnSunday,{onChange(state.copy(startOnSunday=false))}),
            )
            "time"->listOf(
                SettingsModalChoice("12-hour (1:00 PM)",TactileGlyph.Clock,!state.clock24,{onChange(state.copy(clock24=false))}),
                SettingsModalChoice("24-hour (13:00)",TactileGlyph.TimeFormat,state.clock24,{onChange(state.copy(clock24=true))}),
            )
            "duration"->listOf(15,30,45,60,90,120,180,240).map{minutes->
                SettingsModalChoice(lengthLabel(0,minutes),durationTactileGlyph(minutes),state.defaultDuration==minutes,
                    {onChange(state.copy(defaultDuration=minutes))},tag="default-duration-$minutes")
            }
            "theme"->listOf(
                SettingsModalChoice("System",TactileGlyph.Theme,state.theme=="system",{onChange(state.copy(theme="system"))}),
                SettingsModalChoice("Light (Cream)",TactileGlyph.Day,state.theme=="light",{onChange(state.copy(theme="light"))}),
                SettingsModalChoice("Dark",TactileGlyph.Clock,state.theme=="dark",{onChange(state.copy(theme="dark"))}),
            )
            "typography"->listOf(
                SettingsModalChoice("Compact",TactileGlyph.File,state.eventTypography=="compact",{onChange(state.copy(eventTypography="compact"))},tag="event-typography-compact",subtitle="Smaller event text"),
                SettingsModalChoice("Standard",TactileGlyph.File,state.eventTypography=="standard",{onChange(state.copy(eventTypography="standard"))},tag="event-typography-standard",subtitle="Current calendar sizing"),
                SettingsModalChoice("Large",TactileGlyph.File,state.eventTypography=="large",{onChange(state.copy(eventTypography="large"))},tag="event-typography-large",subtitle="Larger event text"),
            )
            "grid"->listOf(
                SettingsModalChoice("Minimal dots",TactileGlyph.Month,state.monthGridStyle=="dots",{onChange(state.copy(monthGridStyle="dots"))},tag="month-grid-dots",subtitle="Colored dots mark event days"),
                SettingsModalChoice("Event labels",TactileGlyph.Agenda,state.monthGridStyle=="labels",{onChange(state.copy(monthGridStyle="labels"))},tag="month-grid-labels",subtitle="Show event information in date cells"),
            )
            "palette"->listOf(
                SettingsModalChoice("Cobalt & Soft Tones",TactileGlyph.Layers,state.colorPalette=="classic",{onChange(state.copy(colorPalette="classic"))},tag="color-palette-classic",subtitle="Original event category colors"),
                SettingsModalChoice("Earth tones",TactileGlyph.Leaf,state.colorPalette=="earth",{onChange(state.copy(colorPalette="earth"))},tag="color-palette-earth",subtitle="Warm natural event colors"),
                SettingsModalChoice("Monochrome",TactileGlyph.Theme,state.colorPalette=="monochrome",{onChange(state.copy(colorPalette="monochrome"))},tag="color-palette-monochrome",subtitle="Neutral event colors"),
            )
            "calendar"->state.calendars.map{b->
                SettingsModalChoice(b.name,TactileGlyph.Calendar,state.defaultCalendarId==b.id,{onChange(state.copy(defaultCalendarId=b.id))},subtitle=b.category.label)
            }
            else->emptyList()
        }
        TactileModal(onDismissRequest={choose=""}){
            TactileHeader(when(choose){"week"->"Start Week On";"time"->"Time Format";"duration"->"Default Event Duration";"theme"->"Theme";"typography"->"Event Typography Size";"grid"->"Month Grid Style";"palette"->"Color Palette";else->"Default Calendar"},
                subtitle=when(choose){"duration"->"Choose the length of a new timed event.";"typography"->"Adjust event text. Device text scaling still applies.";"grid"->"Choose how the main month calendar displays events.";"palette"->"Adjust event category colors in calendar views." ;else->null})
            // The height available inside the current safe viewport is shared
            // with the header and footer. Do not cap long choices to 320dp.
            Column(Modifier.weight(1f,fill=false).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(if(choose=="duration")5.dp else 7.dp)){
                options.forEach{choice->
                    TactileOption(choice.label,subtitle=choice.subtitle,glyph=choice.glyph,
                        cue=TactileCue.Check,selected=choice.selected,
                        modifier=if(choice.tag!=null)Modifier.testTag(choice.tag) else Modifier,
                        onClick={choice.choose();choose=""})
                }
            }
            TactileFooter(dismiss={TactileAction("Cancel",{choose=""})})
        }
    }
    if(choose=="zone")TactileModal(onDismissRequest={choose=""}){
        TactileHeader("Time Zone Lock",zoneLabel)
        Text("Choose a default for new timed events typed in the editor or Quick Add. Existing events, duplicates, templates, calendar-grid time slots and all-day events keep their own time rules. You can override the default in each event.",color=TactileMuted,fontSize=13.sp,lineHeight=18.sp)
        TactileOption("Choose default time zone","Device local or a fixed IANA time zone",glyph=TactileGlyph.Clock,
            modifier=Modifier.testTag("settings-default-zone"),onClick={choose="default-zone"})
        TactileOption("Android date & time settings","Open system settings",glyph=TactileGlyph.Globe,onClick={
            choose=""
            runCatching{context.startActivity(Intent(Settings.ACTION_DATE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
                .onFailure{status="Android date and time settings could not be opened."}
        })
        TactileFooter(dismiss={TactileAction("Close",{choose=""})})
    }
    if(choose=="default-zone")CalendarTimeZonePanel(state.defaultTimeZoneId,onClose={choose=""},onDone={zone->
        onChange(state.copy(defaultTimeZoneId=zone));choose=""
    },defaultPreference=true)
    if(choose=="cache")TactileAlert(onDismissRequest={choose=""},title={Text("Clear Local Cache")},
        text={Text(if(recentCount==0)"There is no recent venue history to clear. Saved event locations, events, templates, backups and preferences are not deleted."
            else "Clear this device’s $recentCount recent venue suggestions? Saved event locations, events, templates and backups will not be deleted. Locations from saved events remain available as suggestions.")},
        confirmButton={if(recentCount>0)TactileAction("Clear recent venues",{onChange(state.copy(links=state.links.copy(recentVenues=emptyList())));choose=""},dangerous=true)
            else TactileAction("Done",{choose=""},primary=true)},
        dismissButton=if(recentCount>0){{TactileAction("Cancel",{choose=""})}} else null)
    if(choose=="about")TactileModal(onDismissRequest={choose=""}){
        TactileHeader("Grapsee Calendar",versionLabel,"Local-First")
        Text("A native calendar for planning and organizing events. Calendar stores events and preferences on this device. No cloud or event synchronization. Optional verified Grapsee identity linking requires your choice and a configured service; it never moves your calendar data.",color=TactileMuted,fontSize=13.sp,lineHeight=18.sp)
        TactileOption("Local-First & Offline Status","Inspect device storage and local data verification",glyph=TactileGlyph.Offline,onClick={choose="";onOffline()})
        TactileFooter(dismiss={TactileAction("Close",{choose=""})})
    }
    if(status.isNotEmpty())TactileAlert(onDismissRequest={status=""},title={Text("Calendar settings")},text={Text(status)},confirmButton={TactileAction("OK",{status=""},primary=true)})

}
@Composable private fun SettingsGroup(title:String,c:LibraryColors,content:@Composable ColumnScope.()->Unit){
    Column{
        LibrarySection(title,c)
        Spacer(Modifier.height(5.dp))
        Column(Modifier.fillMaxWidth().shadow(1.dp,libraryShape).clip(libraryShape).background(c.card).border(.7.dp,c.outline,libraryShape),content=content)
    }
}
@Composable private fun SettingsItem(label:String,value:String,c:LibraryColors,action:(()->Unit)?=null,last:Boolean=false,marker:Color?=null,badge:Boolean=false,checked:Boolean?=null,onToggle:((Boolean)->Unit)?=null){
    BoxWithConstraints(Modifier.fillMaxWidth().then(when{
        checked!=null && onToggle!=null -> Modifier.toggleable(checked,role=Role.Switch,onValueChange=onToggle)
        action!=null -> Modifier.clickable(onClick=action)
        else -> Modifier
    })){
        val valueCap=maxWidth*.54f
        Row(Modifier.fillMaxWidth().heightIn(min=28.3.dp).padding(horizontal=11.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
            Text(label,Modifier.weight(1f),fontSize=12.sp,lineHeight=15.sp,color=c.ink)
            Spacer(Modifier.width(8.dp))
            if(marker!=null) {
                Box(Modifier.size(9.dp).background(marker,CircleShape));Spacer(Modifier.width(5.dp))
            }
            if(checked!=null){
                Box(Modifier.size(29.dp,17.dp).clip(CircleShape).background(if(checked)calendarSurfaceColors().primary else calendarSurfaceColors().switchOff),
                    contentAlignment=if(checked)Alignment.CenterEnd else Alignment.CenterStart){
                    Box(Modifier.padding(2.dp).size(13.dp).background(if(checked)calendarSurfaceColors().onPrimary else calendarSurfaceColors().card,CircleShape))
                }
            } else {
                Text(value,modifier=Modifier.widthIn(max=valueCap).then(if(badge)Modifier.clip(RoundedCornerShape(4.dp)).background(c.bg).padding(horizontal=5.dp,vertical=2.dp) else Modifier),
                    fontSize=12.sp,color=c.secondary,lineHeight=15.sp,textAlign=TextAlign.End)
                Spacer(Modifier.width(7.dp))
                if(action!=null)LibraryGlyph("next",c.secondary.copy(alpha=.68f),Modifier.size(11.dp))
                else Spacer(Modifier.width(11.dp))
            }
        }
    }
    if(!last)HorizontalDivider(Modifier.padding(start=11.dp),thickness=.55.dp,color=c.outline)
}
