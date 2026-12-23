package com.grapsee.calendar

import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

// All application-owned modal colors resolve from the same stored theme as
// the Home calendar. No independent modal palette or non-composable fallback.
internal val TactileCream:Color @Composable get()=calendarSurfaceColors().card
internal val TactileIvory:Color @Composable get()=calendarSurfaceColors().agenda
internal val TactileField:Color @Composable get()=calendarSurfaceColors().addField
internal val TactileBorder:Color @Composable get()=calendarSurfaceColors().border
internal val TactileInk:Color @Composable get()=calendarSurfaceColors().ink
internal val TactileMuted:Color @Composable get()=calendarSurfaceColors().secondary
internal val TactileQuiet:Color @Composable get()=calendarSurfaceColors().quiet
internal val TactileTint:Color @Composable get()=calendarSurfaceColors().todaySurface
internal val TactileCobalt:Color @Composable get()=calendarSurfaceColors().accent
internal val TactilePrimary:Color @Composable get()=calendarSurfaceColors().primary
internal val TactileOnPrimary:Color @Composable get()=calendarSurfaceColors().onPrimary
internal val TactileError:Color @Composable get()=calendarSurfaceColors().error
internal val TactileCorners = RoundedCornerShape(21.dp)
private val TactileRowCorners = RoundedCornerShape(13.dp)

private class TactileStack { val active = mutableStateListOf<Any>() }
private val LocalTactileStack = staticCompositionLocalOf<TactileStack?> { null }

/** Keep nested date/time or category prompts to a single shared-theme scrim per calendar window. */
@Composable
internal fun CalendarTactileHost(content: @Composable () -> Unit) {
    val stack = remember { TactileStack() }
    CompositionLocalProvider(LocalTactileStack provides stack,content=content)
}

/** Native dialog window supplies focus isolation and Back; all visible chrome belongs to Calendar. */
@Composable
internal fun TactileLayer(
    onDismissRequest: () -> Unit,
    bottom: Boolean = false,
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    val stack = LocalTactileStack.current
    val entry = remember { Any() }
    DisposableEffect(stack,entry) {
        stack?.active?.add(entry)
        onDispose { stack?.active?.remove(entry) }
    }
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(
        dismissOnBackPress = true, dismissOnClickOutside = false, usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false,
    )) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.apply {
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setDimAmount(0f)
                setBackgroundDrawableResource(android.R.color.transparent)
            }
        }
        // Resolve again inside the dialog composition; local content and nested
        // Material components observe System/Light/Dark just like foreground Home.
        val p = calendarSurfaceColors()
        val theme = calendarMaterialScheme(p)
        MaterialTheme(colorScheme=theme) {
            Box(Modifier.fillMaxSize()) {
                val hits = remember { MutableInteractionSource() }
                val top = stack?.active?.lastOrNull().let { it == null || it === entry }
                Box(Modifier.matchParentSize().background(if (top) p.scrim else Color.Transparent)
                    .clickable(interactionSource=hits,indication=null,onClick=onDismissRequest)
                    .clearAndSetSemantics { })
                BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                    .imePadding().padding(vertical=10.dp).onPreviewKeyEvent { keyEvent ->
                        if (keyEvent.type==KeyEventType.KeyDown && keyEvent.key==Key.Escape) {
                            onDismissRequest()
                            true
                        } else false
                    },
                    contentAlignment=if(bottom) Alignment.BottomCenter else Alignment.Center,
                    content=content)
            }
        }
    }
}

/** Consume hits on the sheet itself without blocking taps or scrolling on its children. */
@Composable
internal fun Modifier.tactileCard(shape: RoundedCornerShape = TactileCorners): Modifier {
    val p=calendarSurfaceColors()
    return shadow(15.dp,shape,ambientColor=p.shadow,spotColor=p.shadow)
        .clip(shape).background(p.agenda).border(.85.dp,p.border,shape)
        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
}

@Composable
internal fun TactileModal(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 360.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    TactileLayer(onDismissRequest) {
        val height = maxHeight
        val layout = calendarSheetLayout(height.value,LocalDensity.current.fontScale)
        val frame = modifier.padding(horizontal=16.dp).widthIn(max=maxWidth).fillMaxWidth().heightIn(max=height)
            .tactileCard().testTag("tactile-modal")
        if (layout.scrollWholeSheet) {
            // An IME, landscape window, or very large type can leave too
            // little room for even the fixed header and footer. Preserve the
            // inner weighted/scrolling bodies with a finite content constraint,
            // while making the entire card reachable by scrolling.
            Column(frame.verticalScroll(rememberScrollState())
                .heightIn(max=layout.contentHeightDp.dp).padding(horizontal=17.dp,vertical=16.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
        } else {
            Column(frame.padding(horizontal=17.dp,vertical=16.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
        }
    }
}

@Composable
internal fun TactileAlert(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    TactileModal(onDismissRequest,modifier) {
        if (title != null) Box(Modifier.semantics { heading() }) {
            ProvideTextStyle(MaterialTheme.typography.titleLarge.copy(
                color=TactileInk,fontSize=20.sp,lineHeight=24.sp,letterSpacing=(-.2).sp,fontWeight=FontWeight.SemiBold),
                content=title)
        }
        if (text != null) Column(Modifier.weight(1f,fill=false).fillMaxWidth().verticalScroll(rememberScrollState())) {
            CompositionLocalProvider(LocalContentColor provides TactileMuted) {
                ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(
                    color=TactileMuted,fontSize=14.sp,lineHeight=19.sp),content=text)
            }
        }
        TactileFooter(dismissButton,confirmButton)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TactileHeader(title: String, subtitle: String? = null, status: String? = null) {
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(title,Modifier.align(Alignment.CenterVertically).semantics{heading()},color=TactileInk,
                fontSize=20.sp,lineHeight=24.sp,letterSpacing=(-.2).sp,fontWeight=FontWeight.SemiBold)
            if (status != null) Row(Modifier.align(Alignment.CenterVertically).clip(RoundedCornerShape(9.dp))
                .background(TactileField).border(.65.dp,TactileBorder,RoundedCornerShape(9.dp)).padding(horizontal=7.dp,vertical=3.dp),
                verticalAlignment=Alignment.CenterVertically) {
                TactileIcon(TactileGlyph.Shield,TactileMuted,12.dp)
                Spacer(Modifier.width(3.dp))
                Text(status,color=TactileMuted,fontSize=11.sp,lineHeight=14.sp)
            }
        }
        if (subtitle != null) Text(subtitle,color=TactileMuted,fontSize=13.sp,lineHeight=18.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TactileFooter(dismiss: (@Composable () -> Unit)? = null,confirm: (@Composable () -> Unit)? = null) {
    if (dismiss == null && confirm == null) return
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        HorizontalDivider(color=TactileBorder,thickness=.7.dp)
        if (dismiss != null && confirm != null) {
            FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp,Alignment.End),
                verticalArrangement=Arrangement.spacedBy(4.dp)) {
                dismiss()
                confirm()
            }
        } else Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
            if (dismiss != null) dismiss() else confirm?.invoke()
        }
    }
}

@Composable
internal fun TactileAction(label: String,onClick: () -> Unit,primary: Boolean = false,
    enabled: Boolean = true,dangerous: Boolean = false,accessibilityLabel: String? = null,
    selectedChoice: Boolean? = null) {
    val p=calendarSurfaceColors()
    val shape=RoundedCornerShape(10.dp)
    val fill=if(primary) {
        if(!enabled) p.addField else if(dangerous) p.error else p.primary
    } else Color.Transparent
    val ink=if(!enabled) p.muted else if(primary&&dangerous) p.onError else if(primary) p.onPrimary else if(dangerous) p.error else p.ink
    val interaction = if (selectedChoice != null) Modifier.selectable(
        selected=selectedChoice,enabled=enabled,role=Role.RadioButton,onClick=onClick
    ) else Modifier.clickable(enabled=enabled,role=Role.Button,onClick=onClick)
    Box(Modifier.heightIn(min=44.dp).clip(shape).background(fill)
        .then(interaction)
        .semantics { if(accessibilityLabel!=null)contentDescription=accessibilityLabel }.padding(horizontal=13.dp,vertical=8.dp),
        contentAlignment=Alignment.Center) {
        Text(label,color=ink,fontSize=14.sp,lineHeight=18.sp,letterSpacing=0.sp,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)
    }
}

@Composable
internal fun TactileOption(title: String,subtitle: String? = null,glyph: TactileGlyph = TactileGlyph.Info,
    cue: TactileCue = TactileCue.Arrow,selected: Boolean = false,enabled: Boolean = true,
    modifier: Modifier = Modifier,toggleRole: Role? = null,
    radioChoice: Boolean = cue == TactileCue.Check,onClick: () -> Unit) {
    val p=calendarSurfaceColors()
    val violet=glyph in setOf(TactileGlyph.Layers,TactileGlyph.FocusSet,TactileGlyph.Edit,TactileGlyph.Theme,
        TactileGlyph.Repeat,TactileGlyph.Json,TactileGlyph.Target)
    val slate=glyph in setOf(TactileGlyph.Lock,TactileGlyph.Clock,TactileGlyph.Info,TactileGlyph.Search,
        TactileGlyph.Globe,TactileGlyph.TimeFormat,TactileGlyph.DayStart,TactileGlyph.Offline)
    val badge=when {violet->p.violetSurface;slate->p.slateSurface;else->p.todaySurface}
    val accent=when {violet->p.violetInk;slate->p.slateInk;else->p.todayInk}
    val shape=RoundedCornerShape(10.dp)
    // Visual cues do not define a toggle's accessibility role. Radio choices
    // retain selected semantics; checkboxes and switches expose on/off state.
    val interaction = when {
        toggleRole != null -> Modifier.toggleable(value=selected,enabled=enabled,role=toggleRole,
            onValueChange={onClick()})
        radioChoice -> Modifier.selectable(selected=selected,enabled=enabled,
            role=Role.RadioButton,onClick=onClick)
        else -> Modifier.clickable(enabled=enabled,role=Role.Button,onClick=onClick)
    }
    Row(modifier.fillMaxWidth().heightIn(min=if(subtitle==null)50.dp else 54.dp)
        .shadow(if(calendarDarkTheme())1.dp else 1.4.dp,TactileRowCorners,ambientColor=p.shadow,spotColor=p.shadow).clip(TactileRowCorners)
        .background(if(selected)p.todaySurface else p.card)
        .border(if(selected)1.dp else .72.dp,if(selected)p.selectedLine else p.border,TactileRowCorners)
        .then(interaction)
        .padding(horizontal=10.dp,vertical=7.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(34.dp).clip(shape).background(if(enabled)badge else p.addField)
            .border(.66.dp,if(enabled)accent.copy(alpha=.25f)else p.border,shape),contentAlignment=Alignment.Center) {
            TactileIcon(glyph,if(enabled)accent else p.muted,19.dp)
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(title,color=if(!enabled)p.muted else if(selected)p.todayInk else p.ink,fontSize=14.sp,lineHeight=18.sp,letterSpacing=0.sp,fontWeight=FontWeight.SemiBold)
            if(subtitle!=null) Text(subtitle,color=if(enabled)p.secondary else p.muted,fontSize=12.sp,lineHeight=16.sp,letterSpacing=0.sp)
        }
        when(cue) {
            TactileCue.Arrow -> TactileIcon(TactileGlyph.Arrow,if(enabled)p.secondary else p.muted,14.dp)
            TactileCue.Add -> TactileIcon(TactileGlyph.Add,if(enabled)p.accent else p.muted,15.dp)
            TactileCue.Check -> if(selected) Box(Modifier.size(18.dp).testTag("tactile-selected-cue")) {
                TactileIcon(TactileGlyph.SelectionSeal,p.accent,18.dp)
            } else Spacer(Modifier.width(18.dp))
            TactileCue.None -> Unit
        }
    }
}

@Composable
internal fun TactileDatePicker(initial:LocalDate,first:LocalDate,last:LocalDate,
    onDismissRequest:()->Unit,onConfirm:(LocalDate)->Unit,title:String="Choose a date") {
    val start=initial.coerceIn(first,last)
    var y by rememberSaveable { mutableStateOf(start.year.toString()) }
    var m by rememberSaveable { mutableStateOf(start.monthValue.toString()) }
    var d by rememberSaveable { mutableStateOf(start.dayOfMonth.toString()) }
    var monthKey by rememberSaveable { mutableStateOf(YearMonth.from(start).toString()) }
    val month=YearMonth.parse(monthKey)
    val sunday=LocalCalendarWorkspace.current.startOnSunday
    val orderedWeekdays=DayOfWeek.values().toList()
    val weekdays=if(sunday) listOf(DayOfWeek.SUNDAY)+orderedWeekdays.dropLast(1) else orderedWeekdays
    val selectedDate=runCatching { LocalDate.of(y.toInt(),m.toInt(),d.toInt()) }.getOrNull()?.takeIf{it in first..last}
    fun choose(date:LocalDate){y=date.year.toString();m=date.monthValue.toString();d=date.dayOfMonth.toString();monthKey=YearMonth.from(date).toString()}
    fun go(offset:Long){
        val target=month.plusMonths(offset)
        if(target in YearMonth.from(first)..YearMonth.from(last)) monthKey=target.toString()
    }
    TactileModal(onDismissRequest) {
        TactileHeader(title,"Choose from the calendar or enter a date.")
        Column(Modifier.fillMaxWidth().weight(1f,fill=false).verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if(maxWidth<300.dp || LocalDensity.current.fontScale>1.35f) {
                    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        TactileNumber("Year",y,4,Modifier.fillMaxWidth()){y=it}
                        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            TactileNumber("Month",m,2,Modifier.weight(1f)){m=it}
                            TactileNumber("Day",d,2,Modifier.weight(1f)){d=it}
                        }
                    }
                }else Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    TactileNumber("Year",y,4,Modifier.weight(1.3f)){y=it}
                    TactileNumber("Month",m,2,Modifier.weight(1f)){m=it}
                    TactileNumber("Day",d,2,Modifier.weight(1f)){d=it}
                }
            }
            if(selectedDate!=null && YearMonth.from(selectedDate)!=month) {
                TactileAction("Show entered date",onClick={choose(selectedDate)})
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                TactileIconAction("Previous month",TactileGlyph.ArrowLeft,month>YearMonth.from(first)){go(-1)}
                Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy",Locale.getDefault())),
                    Modifier.weight(1f),color=TactileInk,fontSize=14.sp,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)
                TactileIconAction("Next month",TactileGlyph.ArrowRight,month<YearMonth.from(last)){go(1)}
            }
            Row(Modifier.fillMaxWidth()) {
                for (dow in weekdays) Text(dow.getDisplayName(TextStyle.NARROW,Locale.getDefault()),
                    Modifier.weight(1f),color=TactileMuted,fontSize=10.sp, textAlign=TextAlign.Center)
            }
            val startWeekday=month.atDay(1).dayOfWeek.value
            val offset=if(sunday)startWeekday%7 else startWeekday-1
            for(row in 0 until (offset+month.lengthOfMonth()+6)/7) Row(Modifier.fillMaxWidth()) {
                for(column in 0..6) {
                    val n=row*7+column-offset+1
                    if(n !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f).height(36.dp))
                    else {
                        val date=month.atDay(n)
                        val selected=date==selectedDate
                        val allowed=date in first..last
                        Box(Modifier.weight(1f).heightIn(min=39.dp).clip(RoundedCornerShape(8.dp))
                            .background(if(selected)TactilePrimary else Color.Transparent)
                            .clickable(enabled=allowed,role=Role.Button){choose(date)}
                            .semantics { this.selected=selected
                                contentDescription=date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)) },
                            contentAlignment=Alignment.Center) {
                            Text(n.toString(),color=if(selected)TactileOnPrimary else if(allowed)TactileInk else TactileQuiet,
                                fontSize=12.sp,lineHeight=15.sp)
                        }
                    }
                }
            }
            if(selectedDate==null) Text("Enter a date inside the allowed range.",color=TactileError,fontSize=12.sp)
        }
        TactileFooter(dismiss={TactileAction("Cancel",onDismissRequest)},
            confirm={TactileAction("Choose date",{ selectedDate?.let(onConfirm) },primary=true,enabled=selectedDate!=null)})
    }
}

@Composable
internal fun TactileTimePicker(initial:Int,clock24:Boolean,onDismissRequest:()->Unit,
    onConfirm:(Int)->Unit,title:String="Choose a time") {
    val safe=initial.coerceIn(0,1439)
    val initialH=safe/60
    var hour by rememberSaveable { mutableStateOf((if(clock24)initialH else ((initialH+11)%12)+1).toString()) }
    var minute by rememberSaveable { mutableStateOf((safe%60).toString().padStart(2,'0')) }
    var pm by rememberSaveable { mutableStateOf(initialH>=12) }
    val h=hour.toIntOrNull()?.takeIf { it in (if(clock24) 0..23 else 1..12) }
    val m=minute.toIntOrNull()?.takeIf { it in 0..59 }
    TactileModal(onDismissRequest,maxWidth=320.dp) {
        TactileHeader(title,if(clock24)"Enter a time from 00:00 to 23:59." else "Enter a time and select AM or PM.")
        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                TactileNumber("Hour",hour,2,Modifier.weight(1f)){hour=it}
                TactileNumber("Minute",minute,2,Modifier.weight(1f)){minute=it}
            }
            if(!clock24) Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                TactileAction("AM",{pm=false},primary=!pm,selectedChoice=!pm)
                TactileAction("PM",{pm=true},primary=pm,selectedChoice=pm)
            }
        }
        TactileFooter(dismiss={TactileAction("Cancel",onDismissRequest)},confirm={
            TactileAction("Choose time",{
                if(h!=null&&m!=null) onConfirm((if(clock24)h else (h%12)+(if(pm)12 else 0))*60+m)
            },primary=true,enabled=h!=null&&m!=null)
        })
    }
}

@Composable
private fun TactileIconAction(label:String,glyph:TactileGlyph,enabled:Boolean,onClick:()->Unit) {
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled=enabled,role=Role.Button,onClick=onClick)
        .semantics { contentDescription=label },contentAlignment=Alignment.Center) {
        TactileIcon(glyph,if(enabled)TactileCobalt else TactileQuiet,17.dp)
    }
}

@Composable
private fun TactileNumber(label:String,value:String,digits:Int,modifier:Modifier,onUpdate:(String)->Unit) {
    OutlinedTextField(value,{onUpdate(it.filter(Char::isDigit).take(digits))},modifier,singleLine=true,
        label={Text(label)},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),
        textStyle=MaterialTheme.typography.bodyMedium.copy(fontSize=14.sp),shape=RoundedCornerShape(12.dp),
        colors=OutlinedTextFieldDefaults.colors(
            focusedTextColor=TactileInk,unfocusedTextColor=TactileInk,
            focusedContainerColor=TactileField,unfocusedContainerColor=TactileField,
            cursorColor=TactileCobalt,focusedBorderColor=TactileCobalt,unfocusedBorderColor=TactileBorder,
            focusedLabelColor=TactileCobalt,unfocusedLabelColor=TactileMuted,
            errorTextColor=TactileError,errorCursorColor=TactileError,errorBorderColor=TactileError,errorLabelColor=TactileError,
        ))
}


// Completion messages are app-owned and non-modal. Announce them without stealing focus.
@Composable
internal fun TactileStatus(message:String,onClose:()->Unit,modifier:Modifier=Modifier) {
    Row(modifier.padding(horizontal=16.dp).widthIn(max=420.dp).fillMaxWidth()
        .tactileCard(RoundedCornerShape(15.dp)).semantics { liveRegion=LiveRegionMode.Polite }
        .testTag("calendar-tactile-status").padding(start=12.dp,end=4.dp,top=4.dp,bottom=4.dp),
        horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
        TactileIcon(TactileGlyph.Info,TactileCobalt,18.dp)
        Text(message,Modifier.weight(1f),color=TactileInk,fontSize=13.sp,lineHeight=18.sp)
        TactileAction("Close",onClose)
    }
}
