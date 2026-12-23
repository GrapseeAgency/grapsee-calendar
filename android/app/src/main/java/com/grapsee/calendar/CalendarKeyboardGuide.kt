package com.grapsee.calendar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class CommandRow(val id:String,val name:String,val keys:List<String>,val hint:String?=null)
private val shortcutGroups=listOf(
    "NAVIGATION" to listOf(
        CommandRow("today","Go to Today",listOf("T"),"Jump to the current day"),
        CommandRow("next","Next Day / Period",listOf("→","J")),
        CommandRow("previous","Previous Day / Period",listOf("←","K")),
        CommandRow("search","Search Events",listOf("/","Ctrl+F")),
        CommandRow("jump","Jump to Date Dialog",listOf("G"),"Go to a custom date"),
    ),
    "SWITCH VIEWS" to listOf("Month View","Agenda View","Day Timeline","3-Day View","Week View","Year Overview").mapIndexed { i,s ->
        CommandRow("view-${i+1}",s,listOf("${i+1}","Ctrl+${i+1}"))
    },
    "EVENT ACTIONS" to listOf(
        CommandRow("new","Create New Event",listOf("C","Ctrl+N")),
        CommandRow("edit","Edit Selected Event",listOf("E")),
        CommandRow("delete","Delete Selected Event",listOf("⌫","Delete")),
        CommandRow("duplicate","Duplicate Event",listOf("Ctrl+D")),
        CommandRow("all-day","Toggle All-Day",listOf("A")),
    ),
    "POWER SHORTCUTS" to listOf(
        CommandRow("calendars","Toggle Calendar Sidebar",listOf("Alt+C")),
        CommandRow("focus","Toggle Focus Sets",listOf("Alt+F")),
        CommandRow("quick","Quick Add Natural Language",listOf("Space","Alt+Space")),
        CommandRow("guide","Show Shortcut Cheat Sheet",listOf("?")),
    ),
)

/** Used on Home, where no text field is present. Never intercept typing in an editor. */
internal fun KeyEvent.calendarShortcut():String? {
    if(type!=KeyEventType.KeyDown)return null
    val ctrl=isCtrlPressed||isMetaPressed
    if(isAltPressed)return when(key){Key.C->"calendars";Key.F->"focus";Key.Spacebar->"quick";else->null}
    val number=listOf(Key.One,Key.Two,Key.Three,Key.Four,Key.Five,Key.Six).indexOf(key)
    if(number>=0 && !isShiftPressed)return "view-${number+1}"
    if(ctrl)return when(key){Key.F->"search";Key.N->"new";Key.D->"duplicate";else->null}
    if(isShiftPressed && key==Key.Slash)return "guide"
    return when(key){
        Key.T->"today";Key.DirectionRight,Key.J->"next";Key.DirectionLeft,Key.K->"previous"
        Key.Slash->"search";Key.G->"jump";Key.C->"new";Key.E->"edit";Key.Backspace,Key.Delete->"delete"
        Key.A->"all-day";Key.Spacebar->"quick";else->null
    }
}

@Composable
internal fun CalendarKeyboardGuide(onBack:()->Unit,onSettings:()->Unit,onCommand:(String)->Unit,onQuickAdd:()->Unit) {
    val dark=calendarDarkTheme()
    val paper=if(dark)Color(0xff23262c)else Color(0xfffaf8f2)
    val background=if(dark)Color(0xff1a1c21)else Color(0xfff8f5ef)
    val card=if(dark)Color(0xff282b31)else Color(0xfffcfbf7)
    val ink=if(dark)Color(0xfff2f0eb)else Color(0xff141512)
    val muted=if(dark)Color(0xffc4c0b7)else Color(0xff56534c)
    val border=if(dark)Color(0xff484951)else Color(0xffddd8cf)
    val accent=if(dark)Color(0xffb6ceff)else Color(0xff2c5fbf)
    val shape=RoundedCornerShape(10.dp)
    val scale=LocalDensity.current.fontScale
    val top=WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val bottom=WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    val focus=remember{FocusRequester()}
    androidx.activity.compose.BackHandler(onBack=onBack)
    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)
        .testTag("calendar-shortcuts").focusRequester(focus)
        .onPreviewKeyEvent {
            if(it.type==KeyEventType.KeyDown && it.key==Key.Escape){onBack();true}
            else it.calendarShortcut()?.let{ cmd -> if(cmd!="guide")onCommand(cmd);true }?:false
        }.focusable()) {
        Spacer(Modifier.height((41.5.dp-top).coerceIn(0.dp,24.dp)))
        Row(Modifier.fillMaxWidth().heightIn(min=46.dp).padding(start=8.dp,end=12.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(31.dp,44.dp).clickable(role=Role.Button,onClick=onBack)
                .semantics{contentDescription="Back"},contentAlignment=Alignment.Center){ ShortcutGlyph("back",muted) }
            Text("Keyboard & Power Shortcuts",Modifier.weight(1f).semantics{heading()},
                fontWeight=FontWeight.SemiBold,fontSize=17.sp,lineHeight=21.sp,color=ink)
            Text("Done",Modifier.clickable(role=Role.Button,onClick=onBack).padding(horizontal=8.dp,vertical=10.dp),
                fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.Medium,color=accent)
            Box(Modifier.size(30.dp,44.dp).clickable(role=Role.Button,onClick=onSettings)
                .semantics{contentDescription="Calendar settings"},contentAlignment=Alignment.Center) {
                Box(Modifier.size(24.dp).background(border,CircleShape),contentAlignment=Alignment.Center){ShortcutGlyph("avatar",muted)}
            }
        }
        HorizontalDivider(thickness=.7.dp,color=border)
        Box(Modifier.weight(1f).fillMaxWidth().background(background)){
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=14.dp)
                .padding(top=14.dp,bottom=55.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                shortcutGroups.forEach { (sectionTitle,rows) ->
                    Column {
                        Text(sectionTitle,Modifier.padding(start=10.dp,bottom=5.dp).semantics {heading()},
                            color=muted,fontSize=10.5.sp,lineHeight=14.sp)
                        Column(Modifier.fillMaxWidth().shadow(1.dp,shape).clip(shape).background(card).border(.7.dp,border,shape)){
                            rows.forEachIndexed { i,row ->
                                val click={onCommand(row.id)}
                                BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min=29.dp)
                                    .testTag("shortcut-${row.id}").clickable(role=Role.Button,onClick=click)
                                    .padding(horizontal=11.dp,vertical=4.dp)){
                                    val availableWidth = maxWidth
                                    if(availableWidth < 290.dp || scale>1.3f) {
                                        Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                                            Text(row.name,color=ink,fontSize=12.sp,lineHeight=16.sp)
                                            ShortcutKeys(row,ink,muted,border,paper)
                                        }
                                    } else {
                                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                                            horizontalArrangement=Arrangement.spacedBy(7.dp)){
                                            Text(row.name, Modifier.weight(1f),color=ink,fontSize=12.sp,lineHeight=16.sp)
                                            ShortcutKeys(row,ink,muted,border,paper,availableWidth*.56f)
                                        }
                                    }
                                }
                                if(i<rows.lastIndex)HorizontalDivider(Modifier.padding(start=11.dp),thickness=.55.dp,color=border)
                            }
                        }
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(horizontal=14.dp,vertical=13.dp).size(41.dp)
                .shadow(3.dp,CircleShape).clip(CircleShape).background(Color(0xff3269df))
                .clickable(role=Role.Button,onClick=onQuickAdd).semantics{contentDescription="Quick add event"},
                contentAlignment=Alignment.Center){ ShortcutGlyph("plus",Color.White) }
        }
        HorizontalDivider(thickness=.7.dp,color=border)
        Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=6.dp).heightIn(min=32.dp)
            .clip(shape).border(.65.dp,border,shape).background(card).clickable(role=Role.Button,onClick=onQuickAdd)
            .padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically) {
            ShortcutGlyph("plus",muted);Spacer(Modifier.width(7.dp));Text("Quick add event…",color=muted,fontSize=12.sp)
        }
        Spacer(Modifier.height((20.dp-bottom).coerceIn(0.dp,20.dp)))
    }
    LaunchedEffect(Unit){focus.requestFocus()}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun ShortcutKeys(row:CommandRow,ink:Color,muted:Color,border:Color,paper:Color,
                                   width:androidx.compose.ui.unit.Dp=androidx.compose.ui.unit.Dp.Unspecified){
    val w=if(width==androidx.compose.ui.unit.Dp.Unspecified)Modifier else Modifier.widthIn(max=width)
    FlowRow(w,horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
        row.keys.forEachIndexed { index,key ->
            if(index>0)Text("or",color=muted,fontSize=10.sp,lineHeight=13.sp)
            Text(key,Modifier.heightIn(min=19.dp).border(.65.dp,border,RoundedCornerShape(4.dp))
                .background(paper,RoundedCornerShape(4.dp)).padding(horizontal=5.dp,vertical=2.dp),
                color=ink,fontSize=10.sp,lineHeight=13.sp)
        }
        row.hint?.let{Text("• $it",color=muted,fontSize=9.5.sp,lineHeight=13.sp)}
    }
}
@Composable private fun ShortcutGlyph(type:String,color:Color) {
    Canvas(Modifier.size(15.dp)){
        val x=size.width;val y=size.height
        fun l(a:Float,b:Float,c:Float,d:Float)=drawLine(color,Offset(a*x,b*y),Offset(c*x,d*y),1.5.dp.toPx(),StrokeCap.Round)
        when(type){
            "back"->{l(.63f,.1f,.27f,.5f);l(.27f,.5f,.63f,.9f)}
            "avatar"->{ drawCircle(color,.14f*x,Offset(.5f*x,.32f*y),style=Stroke(1.4.dp.toPx()))
                drawArc(color,180f,180f,false,Offset(.17f*x,.46f*y),androidx.compose.ui.geometry.Size(.66f*x,.5f*y),style=Stroke(1.4.dp.toPx()))}
            else->{l(.5f,.09f,.5f,.91f);l(.09f,.5f,.91f,.5f)}
        }
    }
}
