package com.grapsee.calendar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

private val modes = listOf(
    Triple(CalendarMode.MONTH,"Month View","Calendar grid with event dots"),
    Triple(CalendarMode.AGENDA,"Agenda View","Chronological list of your events"),
    Triple(CalendarMode.DAY,"Day Timeline","24-hour schedule for one date"),
    Triple(CalendarMode.THREE_DAY,"3-Day View","Three days shown next to each other"),
    Triple(CalendarMode.WEEK,"Week View","Seven-day calendar grid"),
    Triple(CalendarMode.YEAR,"Year Overview","A grid of all twelve months"),
)

@Composable
internal fun CalendarViewMenu(current: CalendarMode, showWeeks: Boolean, onMode: (CalendarMode) -> Unit,
                              onWeeks: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val dark = calendarDarkTheme()
    val paper = if (dark) Color(0xff25282e) else Color(0xfffaf9f4)
    val card = if (dark) Color(0xff25282e) else Color(0xfffcfbf7)
    val border = if (dark) Color(0xff494c53) else Color(0xffded9cf)
    val text = if (dark) Color(0xfff4f2ee) else Color(0xff191a18)
    val muted = if (dark) Color(0xffb9b7b0) else Color(0xff53514b)
    val chip = if (dark) Color(0xff353840) else Color(0xffeeebe5)
    val blue = if (dark) Color(0xffa9c5fc) else Color(0xff2856aa)
    val shape = RoundedCornerShape(10.dp)
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val width = (config.screenWidthDp - 28).coerceIn(180, 289).dp
    val height = (config.screenHeightDp - if (config.screenHeightDp > 560) 153 else 104).coerceIn(140, 410).dp
    val focus = remember { FocusRequester() }
    Popup(alignment = Alignment.TopStart, offset = IntOffset(with(density){14.dp.roundToPx()}, with(density){(-3).dp.roundToPx()}),
        onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Column(Modifier.width(width).heightIn(max=height).shadow(7.dp,shape).clip(shape)
            .background(card).border(.7.dp,border,shape).testTag("calendar-view-menu")
            .focusRequester(focus).onPreviewKeyEvent { key ->
                if (key.type != KeyEventType.KeyDown || !key.isCtrlPressed) return@onPreviewKeyEvent false
                val index = listOf(Key.One,Key.Two,Key.Three,Key.Four,Key.Five,Key.Six).indexOf(key.key)
                if (index < 0) false else { onMode(modes[index].first); true }
            }.focusable().verticalScroll(rememberScrollState())) {
            Text("SWITCH CALENDAR VIEW",Modifier.fillMaxWidth().background(paper).padding(start=13.dp,top=8.dp,bottom=7.dp)
                .semantics { heading() },fontSize=10.5.sp,lineHeight=13.sp,color=muted,fontWeight=FontWeight.Medium)
            HorizontalDivider(thickness=.7.dp,color=border)
            modes.forEachIndexed { i,(mode,label,subtitle) ->
                Row(Modifier.fillMaxWidth().heightIn(min=46.dp).clickable(role=Role.Button){onMode(mode)}
                    .semantics { selected = current==mode }.testTag("calendar-menu-${mode.name}")
                    .padding(start=13.dp,end=13.dp,top=4.dp,bottom=4.dp),
                    verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    MenuMark(if(current==mode) -1 else i,if(current==mode) blue else muted)
                    Column(Modifier.weight(1f)) {
                        Text(label,fontSize=13.sp,lineHeight=17.sp,fontWeight=FontWeight.Medium,color=text)
                        Text(subtitle,fontSize=10.5.sp,lineHeight=14.sp,color=muted)
                    }
                    if(density.fontScale <= 1.2f) Text("Ctrl+${i+1}",Modifier.clip(RoundedCornerShape(4.dp))
                        .background(chip).padding(horizontal=4.dp,vertical=2.dp),fontSize=8.sp,lineHeight=11.sp,color=muted)
                }
                HorizontalDivider(thickness=.7.dp,color=border)
            }
            Row(Modifier.fillMaxWidth().heightIn(min=23.dp).toggleable(showWeeks,role=Role.Checkbox,onValueChange=onWeeks)
                .padding(start=13.dp,end=10.dp,top=3.dp,bottom=2.dp), verticalAlignment=Alignment.CenterVertically) {
                MenuMark(if(showWeeks) -1 else -3,if(showWeeks) blue else muted)
                Spacer(Modifier.width(8.dp));Text("Show week numbers",color=text,fontSize=11.sp,lineHeight=15.sp)
            }
            Row(Modifier.fillMaxWidth().heightIn(min=25.dp).padding(start=13.dp,end=10.dp,top=2.dp,bottom=4.dp),
                verticalAlignment=Alignment.CenterVertically) {
                MenuMark(-2,muted);Spacer(Modifier.width(8.dp))
                Text("Sync across devices unavailable",color=muted,fontSize=11.sp,lineHeight=15.sp)
            }
        }
        LaunchedEffect(Unit){focus.requestFocus()}
    }
}
@Composable private fun MenuMark(index:Int,color:Color) {
    Canvas(Modifier.size(16.dp)) {
        val u=size.width / 24
        fun p(x:Float,y:Float)=Offset(x*u,y*u)
        fun l(a:Float,b:Float,c:Float,d:Float)=drawLine(color,p(a,b),p(c,d),1.5f*u,StrokeCap.Round)
        when(index) {
            -1 -> {l(5f,12f,10f,18f);l(10f,18f,20f,5f)}
            -2 -> {l(7f,11f,17f,11f);l(7f,11f,7f,20f);l(17f,11f,17f,20f);l(7f,20f,17f,20f);drawArc(color,180f,180f,false,p(9f,4f),androidx.compose.ui.geometry.Size(6*u,12*u),style=Stroke(1.5f*u))}
            -3 -> drawRoundRect(color,p(5f,5f),androidx.compose.ui.geometry.Size(14*u,14*u),androidx.compose.ui.geometry.CornerRadius(2*u),style=Stroke(1.5f*u))
            0 -> {drawRoundRect(color,p(3f,5f),androidx.compose.ui.geometry.Size(18*u,15*u),androidx.compose.ui.geometry.CornerRadius(2*u),style=Stroke(1.5f*u));l(3f,10f,21f,10f)}
            1 -> for(y in listOf(6f,12f,18f)){drawCircle(color,1.25f*u,p(4f,y));l(8f,y,21f,y)}
            2 -> {drawCircle(color,9f*u,p(12f,12f),style=Stroke(1.5f*u));l(12f,12f,12f,6f);l(12f,12f,16f,15f)}
            3 -> for(x in listOf(2f,10f,18f)) drawRoundRect(color,p(x,4f),androidx.compose.ui.geometry.Size(4*u,16*u),androidx.compose.ui.geometry.CornerRadius(u),style=Stroke(1.25f*u))
            4 -> for(x in 2..22 step 3)l(x.toFloat(),4f,x.toFloat(),20f)
            else -> for(x in 4..20 step 5) for(y in 4..20 step 5) drawCircle(color,1.55f*u,p(x.toFloat(),y.toFloat()))
        }
    }
}
