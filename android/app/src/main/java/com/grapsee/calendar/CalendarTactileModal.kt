package com.grapsee.calendar

import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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

internal val TactileCream = Color(0xfffaf8f4)
internal val TactileIvory = Color(0xfffffdf9)
internal val TactileBorder = Color(0xffe4dacf)
internal val TactileInk = Color(0xff201e25)
internal val TactileMuted = Color(0xff595563)
internal val TactileCobalt = Color(0xff1d5bd6)
private val TactileScrim = Color(0x66201c18)
private val TactileDanger = Color(0xffa02835)
internal val TactileCorners = RoundedCornerShape(21.dp)
private val TactileRowCorners = RoundedCornerShape(13.dp)

internal enum class TactileGlyph { Arrow, Add, Calendar, Layers, Clock, Search, Edit, Trash, Lock, Check, Info }
internal enum class TactileCue { Arrow, Add, Check, None }

private class TactileStack { val active = mutableStateListOf<Any>() }
private val LocalTactileStack = staticCompositionLocalOf<TactileStack?> { null }

/** Keep nested date/time or category prompts to a single warm scrim per calendar window. */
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
        MaterialTheme(colorScheme = lightColorScheme(
            primary = TactileCobalt, onPrimary = Color.White, background = TactileCream,
            surface = TactileIvory, onBackground = TactileInk, onSurface = TactileInk,
            onSurfaceVariant = TactileMuted, outline = TactileBorder, error = TactileDanger,
        )) {
            Box(Modifier.fillMaxSize()) {
                val hits = remember { MutableInteractionSource() }
                val top = stack?.active?.lastOrNull().let { it == null || it === entry }
                Box(Modifier.matchParentSize().background(if (top) TactileScrim else Color.Transparent)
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
internal fun Modifier.tactileCard(shape: RoundedCornerShape = TactileCorners): Modifier = this
    .shadow(15.dp,shape,ambientColor=Color(0x503b3022),spotColor=Color(0x65463726))
    .clip(shape).background(TactileIvory).border(.75.dp,TactileBorder,shape)
    .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }

@Composable
internal fun TactileModal(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 360.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    TactileLayer(onDismissRequest) {
        val height = maxHeight
        Column(modifier.padding(horizontal=16.dp).widthIn(max=maxWidth).fillMaxWidth().heightIn(max=height)
            .tactileCard().testTag("tactile-modal").padding(horizontal=17.dp,vertical=16.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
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
                color=TactileInk,fontSize=20.sp,lineHeight=24.sp,fontWeight=FontWeight.SemiBold),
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
                fontSize=20.sp,lineHeight=24.sp,fontWeight=FontWeight.SemiBold)
            if (status != null) Row(Modifier.align(Alignment.CenterVertically).clip(RoundedCornerShape(9.dp))
                .background(Color(0xfff2ede3)).padding(horizontal=7.dp,vertical=3.dp),
                verticalAlignment=Alignment.CenterVertically) {
                TactileIcon(TactileGlyph.Lock,TactileMuted,12.dp)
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
    enabled: Boolean = true,dangerous: Boolean = false,accessibilityLabel: String? = null) {
    val shape=RoundedCornerShape(10.dp)
    val fill=if(primary) {
        if(!enabled) Color(0xffded9d4) else if(dangerous) TactileDanger else TactileCobalt
    } else Color.Transparent
    val ink=if(!enabled) Color(0xff68636c) else if(primary) Color.White else if(dangerous) TactileDanger else TactileInk
    Box(Modifier.heightIn(min=44.dp).clip(shape).background(fill)
        .clickable(enabled=enabled,role=Role.Button,onClick=onClick)
        .semantics { if(accessibilityLabel!=null)contentDescription=accessibilityLabel }.padding(horizontal=13.dp,vertical=8.dp),
        contentAlignment=Alignment.Center) {
        Text(label,color=ink,fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)
    }
}

@Composable
internal fun TactileOption(title: String,subtitle: String? = null,glyph: TactileGlyph = TactileGlyph.Arrow,
    cue: TactileCue = TactileCue.Arrow,selected: Boolean = false,enabled: Boolean = true,
    modifier: Modifier = Modifier,onClick: () -> Unit) {
    val violet=glyph==TactileGlyph.Layers || glyph==TactileGlyph.Edit
    val slate=glyph in listOf(TactileGlyph.Lock,TactileGlyph.Clock,TactileGlyph.Info,TactileGlyph.Search)
    val badge=if(violet) Color(0xfff0e6f8) else if(slate) Color(0xffe9ecf0) else Color(0xffeaf0ff)
    val accent=if(violet) Color(0xff674294) else if(slate) Color(0xff4c566b) else TactileCobalt
    val shape=RoundedCornerShape(9.dp)
    Row(modifier.fillMaxWidth().heightIn(min=if(subtitle==null)52.dp else 62.dp)
        .shadow(1.5.dp,TactileRowCorners).clip(TactileRowCorners)
        .background(if(selected)Color(0xffedf2ff)else TactileCream)
        .border(.75.dp,if(selected)Color(0xffadc0ed)else TactileBorder,TactileRowCorners)
        .clickable(enabled=enabled,role=Role.Button,onClick=onClick).semantics { if(selected) this.selected=true }
        .padding(horizontal=11.dp,vertical=8.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(34.dp).clip(shape).background(badge)
            .border(.65.dp,accent.copy(alpha=.18f),shape),contentAlignment=Alignment.Center) {
            TactileIcon(glyph,if(enabled)accent else TactileMuted,17.dp)
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(title,color=TactileInk,fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold)
            if(subtitle!=null) Text(subtitle,color=TactileMuted,fontSize=12.sp,lineHeight=16.sp)
        }
        val end=when(cue) {TactileCue.Arrow->TactileGlyph.Arrow;TactileCue.Add->TactileGlyph.Add
            TactileCue.Check->TactileGlyph.Check;TactileCue.None->null}
        if(end!=null)TactileIcon(end,if(selected)accent else TactileMuted,14.dp)
    }
}

@Composable
private fun TactileIcon(glyph:TactileGlyph,color:Color,measure:Dp) {
    Canvas(Modifier.size(measure)) {
        val d = size.minDimension
        fun p(x:Float,y:Float)=Offset(x*d,y*d)
        fun line(x:Float,y:Float,a:Float,b:Float)=drawLine(color,p(x,y),p(a,b),1.5.dp.toPx(),StrokeCap.Round)
        fun outline(points:List<Pair<Float,Float>>,closed:Boolean=false){
            val path=Path().apply{
                moveTo(points.first().first*d,points.first().second*d)
                points.drop(1).forEach{lineTo(it.first*d,it.second*d)}
                if(closed)close()
            }
            drawPath(path,color,style=Stroke(1.3.dp.toPx(),cap=StrokeCap.Round))
        }
        fun square(x:Float,y:Float,w:Float,h:Float) = drawRoundRect(color,p(x,y),Size(w*d,h*d),
            CornerRadius(2.dp.toPx()),style=Stroke(1.35.dp.toPx()))
        when(glyph) {
            TactileGlyph.Arrow->{line(.36f,.19f,.67f,.50f);line(.67f,.50f,.36f,.81f)}
            TactileGlyph.Add->{line(.5f,.10f,.5f,.90f);line(.10f,.5f,.90f,.5f)}
            TactileGlyph.Check->{line(.12f,.51f,.42f,.79f);line(.42f,.79f,.88f,.22f)}
            TactileGlyph.Calendar->{
                square(.09f,.21f,.79f,.68f);line(.09f,.40f,.88f,.40f);line(.29f,.14f,.29f,.31f);line(.69f,.14f,.69f,.31f)
                drawCircle(color,.04f*d,p(.34f,.57f));drawCircle(color,.04f*d,p(.62f,.57f))
            }
            TactileGlyph.Layers->{outline(listOf(.07f to .33f,.50f to .12f,.93f to .33f,.50f to .54f),true)
                outline(listOf(.09f to .53f,.50f to .74f,.93f to .53f));outline(listOf(.09f to .71f,.50f to .92f,.93f to .71f))}
            TactileGlyph.Clock->{drawCircle(color,.39f*d,p(.50f,.50f),style=Stroke(1.4.dp.toPx()))
                line(.5f,.26f,.5f,.50f);line(.5f,.50f,.70f,.61f)}
            TactileGlyph.Search->{drawCircle(color,.29f*d,p(.42f,.42f),style=Stroke(1.4.dp.toPx()))
                line(.63f,.63f,.86f,.86f)}
            TactileGlyph.Edit->{outline(listOf(.15f to .68f,.70f to .13f,.89f to .32f,.33f to .86f,.12f to .89f),true)
                line(.58f,.25f,.77f,.44f)}
            TactileGlyph.Trash->{square(.25f,.33f,.50f,.55f);line(.16f,.27f,.84f,.27f);line(.40f,.16f,.60f,.16f);
                line(.40f,.45f,.40f,.75f);line(.60f,.45f,.60f,.75f)}
            TactileGlyph.Lock->{square(.23f,.44f,.54f,.43f)
                drawArc(color,180f,180f,false,p(.34f,.15f),Size(.32f*d,.51f*d),style=Stroke(1.4.dp.toPx()))
                line(.50f,.62f,.50f,.71f)}
            TactileGlyph.Info->{drawCircle(color,.41f*d,p(.50f,.50f),style=Stroke(1.35.dp.toPx()))
                drawCircle(color,.037f*d,p(.50f,.31f));line(.50f,.43f,.50f,.71f)}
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
                TactileAction("‹",onClick={go(-1)},enabled=month>YearMonth.from(first),accessibilityLabel="Previous month")
                Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy",Locale.getDefault())),
                    Modifier.weight(1f),color=TactileInk,fontSize=14.sp,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)
                TactileAction("›",onClick={go(1)},enabled=month<YearMonth.from(last),accessibilityLabel="Next month")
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
                            .background(if(selected)TactileCobalt else Color.Transparent)
                            .clickable(enabled=allowed,role=Role.Button){choose(date)}
                            .semantics { this.selected=selected
                                contentDescription=date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)) },
                            contentAlignment=Alignment.Center) {
                            Text(n.toString(),color=if(selected)Color.White else if(allowed)TactileInk else TactileMuted.copy(alpha=.6f),
                                fontSize=12.sp,lineHeight=15.sp)
                        }
                    }
                }
            }
            if(selectedDate==null) Text("Enter a date inside the allowed range.",color=TactileDanger,fontSize=12.sp)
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
                TactileAction("AM",{pm=false},primary=!pm)
                TactileAction("PM",{pm=true},primary=pm)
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
private fun TactileNumber(label:String,value:String,digits:Int,modifier:Modifier,onUpdate:(String)->Unit) {
    OutlinedTextField(value,{onUpdate(it.filter(Char::isDigit).take(digits))},modifier,singleLine=true,
        label={Text(label)},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),
        textStyle=MaterialTheme.typography.bodyMedium.copy(fontSize=14.sp),shape=RoundedCornerShape(12.dp))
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
