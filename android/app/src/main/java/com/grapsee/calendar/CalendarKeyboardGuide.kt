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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class CommandRow(val id:String,val name:String,val keys:List<String>,val hint:String?=null)
private val shortcutGroups=listOf(
    "NAVIGATION" to listOf(
        CommandRow("today","Go to Today",listOf("T"),"Jump instantly to current day"),
        CommandRow("next","Next Day / Period",listOf("→","J")),
        CommandRow("previous","Previous Day / Period",listOf("←","K")),
        CommandRow("search","Search Events",listOf("/","⌘F")),
        CommandRow("jump","Jump to Date Dialog",listOf("G"),"Go to a custom date"),
    ),
    "SWITCH VIEWS" to listOf("Month View","Agenda View","Day Timeline","3-Day View","Week View","Year Overview").mapIndexed { i,s ->
        CommandRow("view-${i+1}",s,listOf("${i+1}","⌘${i+1}"))
    },
    "EVENT ACTIONS" to listOf(
        CommandRow("new","Create New Event",listOf("C","⌘N")),
        CommandRow("edit","Edit Selected Event",listOf("E")),
        CommandRow("delete","Delete Selected Event",listOf("⌫","Delete")),
        CommandRow("duplicate","Duplicate Event",listOf("⌘D")),
        CommandRow("all-day","Toggle All-Day",listOf("A")),
    ),
    "POWER SHORTCUTS" to listOf(
        CommandRow("calendars","Toggle Calendar Sidebar",listOf("⌥C")),
        CommandRow("focus","Toggle Focus Sets",listOf("⌥F")),
        CommandRow("quick","Quick Add Natural Language",listOf("Space","⌥Space")),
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

private data class ShortcutPalette(
    val header: Color, val page: Color, val card: Color, val key: Color, val line: Color,
    val ink: Color, val muted: Color, val fill: Color, val action: Color, val avatar: Color,
)
private val shortcutLight = ShortcutPalette(
    Color(0xfffbfaf5), Color(0xfffaf7f0), Color(0xfffaf9f4), Color(0xfff1ece5), Color(0xffdcd7cd),
    Color(0xff161613), Color(0xff56524b), Color(0xfffefefb), Color(0xff2d60d6), Color(0xffe7e2d8),
)
private val shortcutDark = ShortcutPalette(
    Color(0xff202223), Color(0xff1b1d1e), Color(0xff242627), Color(0xff303333), Color(0xff4b4d4d),
    Color(0xfff4f1ea), Color(0xffc0bcb2), Color(0xff262829), Color(0xffaac5ff), Color(0xff393b39),
)

@Composable
internal fun CalendarKeyboardGuide(onBack:()->Unit,onSettings:()->Unit,onCommand:(String)->Unit,onQuickAdd:()->Unit) {
    val palette = if (calendarDarkTheme()) shortcutDark else shortcutLight
    val cardShape = RoundedCornerShape(10.dp)
    val fontScale = LocalDensity.current.fontScale
    val top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    val focus = remember { FocusRequester() }
    androidx.activity.compose.BackHandler(onBack = onBack)
    BoxWithConstraints(Modifier.fillMaxSize().background(palette.header).windowInsetsPadding(WindowInsets.safeDrawing)
        .testTag("calendar-shortcuts").focusRequester(focus).onPreviewKeyEvent {
            if(it.type==KeyEventType.KeyDown && it.key==Key.Escape){onBack();true}
            else it.calendarShortcut()?.let { cmd -> if(cmd!="guide")onCommand(cmd);true } ?: false
        }.focusable()) {
        val narrow = maxWidth < 350.dp
        val short = maxHeight < 410.dp
        val stack = maxWidth < 336.dp || fontScale > 1.30f
        val inset = if (narrow) 12.dp else 13.5.dp
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(if (short) 0.dp else (42.dp-top).coerceAtLeast(0.dp)))
            Row(Modifier.fillMaxWidth().heightIn(min=46.dp).padding(end=10.5.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.width(37.dp).heightIn(min=46.dp).testTag("shortcuts-back")
                    .clickable(role=Role.Button,onClick=onBack).semantics{contentDescription="Back"},
                    contentAlignment=Alignment.Center) { ShortcutGlyph("back",palette.muted,14.dp) }
                Text("Keyboard & Power Shortcuts",Modifier.weight(1f).semantics{heading()},
                    fontWeight=FontWeight.SemiBold,fontSize=17.sp,lineHeight=21.sp,color=palette.ink)
                Box(Modifier.heightIn(min=46.dp).clickable(role=Role.Button,onClick=onBack)
                    .padding(horizontal=8.dp),contentAlignment=Alignment.Center) {
                    Text("Done",fontSize=13.sp,lineHeight=16.sp,fontWeight=FontWeight.Medium,color=palette.action)
                }
                Box(Modifier.size(30.dp,46.dp).clickable(role=Role.Button,onClick=onSettings)
                    .semantics{contentDescription="Account & Settings"},contentAlignment=Alignment.Center) {
                    Box(Modifier.size(24.dp).clip(CircleShape).background(palette.avatar),contentAlignment=Alignment.Center) {
                        ShortcutGlyph("avatar",palette.muted,15.dp)
                    }
                }
            }
            HorizontalDivider(thickness=.65.dp,color=palette.line)
            Box(Modifier.weight(1f).fillMaxWidth().background(palette.page)) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=inset)
                    .padding(top=13.2.dp,bottom=58.dp),verticalArrangement=Arrangement.spacedBy(13.8.dp)) {
                    shortcutGroups.forEach { (sectionTitle,rows) ->
                        Column {
                            Text(sectionTitle,Modifier.padding(start=11.dp,bottom=6.3.dp).semantics { heading() },
                                color=palette.muted,fontSize=10.7.sp,lineHeight=13.5.sp)
                            Column(Modifier.fillMaxWidth().shadow(1.dp,cardShape).clip(cardShape)
                                .background(palette.card).border(.72.dp,palette.line,cardShape)) {
                                rows.forEachIndexed { i,row ->
                                    val item = Modifier.fillMaxWidth().heightIn(min=29.1.dp)
                                        .testTag("shortcut-${row.id}").clickable(role=Role.Button) { onCommand(row.id) }
                                        .padding(horizontal=11.dp,vertical=if(stack) 5.dp else 3.5.dp)
                                    if (stack) {
                                        Column(item,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                            ShortcutName(row,palette,Modifier.fillMaxWidth())
                                            ShortcutKeys(row,palette,Modifier.align(Alignment.End))
                                        }
                                    } else {
                                        Row(item,verticalAlignment=Alignment.CenterVertically,
                                            horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                                            ShortcutName(row,palette,Modifier.weight(1f))
                                            ShortcutKeys(row,palette,Modifier.widthIn(max=if(narrow) 155.dp else 185.dp))
                                        }
                                    }
                                    if(i<rows.lastIndex) HorizontalDivider(Modifier.padding(start=11.dp),thickness=.55.dp,color=palette.line)
                                }
                            }
                        }
                    }
                }
                val floating = if(short) 12.dp else 21.dp
                Box(Modifier.align(Alignment.BottomEnd).padding(end=inset,bottom=floating).size(40.dp)
                    .shadow(4.dp,CircleShape).clip(CircleShape).background(Color(0xff2e64ec))
                    .testTag("shortcuts-quick-fab").clickable(role=Role.Button,onClick=onQuickAdd)
                    .semantics { contentDescription="Quick add event" },contentAlignment=Alignment.Center) {
                    ShortcutGlyph("plus",Color.White,16.dp,1.8.dp)
                }
            }
            val footer = RoundedCornerShape(8.dp)
            HorizontalDivider(thickness=.65.dp,color=palette.line)
            Row(Modifier.fillMaxWidth().padding(horizontal=inset).heightIn(min=29.dp)
                .clip(footer).background(palette.fill).border(.7.dp,palette.line,footer)
                .testTag("shortcuts-quick-footer").clickable(role=Role.Button,onClick=onQuickAdd)
                .padding(horizontal=9.5.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
                ShortcutGlyph("plus",palette.muted,13.dp,1.2.dp)
                Spacer(Modifier.width(7.dp))
                Text("Quick add event…",color=palette.muted,fontSize=12.4.sp,lineHeight=16.sp)
            }
            Spacer(Modifier.height(if(short) 0.dp else (27.dp-bottom).coerceAtLeast(0.dp)))
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
private fun ShortcutName(row: CommandRow,palette: ShortcutPalette,modifier: Modifier) {
    Text(row.name,modifier,color=palette.ink,fontSize=13.2.sp,lineHeight=16.6.sp)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShortcutKeys(row: CommandRow,palette: ShortcutPalette,modifier: Modifier) {
    FlowRow(modifier,horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.End),
        verticalArrangement=Arrangement.spacedBy(3.dp)) {
        row.keys.forEachIndexed { index,key ->
            if(index>0) Text("or",Modifier.align(Alignment.CenterVertically),color=palette.muted,fontSize=10.3.sp,lineHeight=14.sp)
            val shape = RoundedCornerShape(4.dp)
            val spoken = when {
                key.startsWith("⌘") -> "Control or Command plus " + key.drop(1)
                key.startsWith("⌥") -> "Alt plus " + key.drop(1)
                key == "→" -> "Right arrow"
                key == "←" -> "Left arrow"
                key == "⌫" -> "Backspace"
                else -> key
            }
            Box(Modifier.align(Alignment.CenterVertically).heightIn(min=18.4.dp).widthIn(min=18.4.dp)
                .clip(shape).background(palette.key).border(.68.dp,palette.line,shape)
                .semantics(mergeDescendants=true) { contentDescription=spoken }
                .padding(horizontal=4.5.dp,vertical=1.3.dp),contentAlignment=Alignment.Center) {
                if (key in listOf("→","←","⌫")) ShortcutGlyph(key,palette.ink,10.5.dp,1.15.dp)
                else Text(key,color=palette.ink,fontSize=10.6.sp,lineHeight=14.sp)
            }
        }
        row.hint?.let {
            Text("• $it",Modifier.align(Alignment.CenterVertically),color=palette.muted,fontSize=10.3.sp,lineHeight=14.sp)
        }
    }
}

@Composable
private fun ShortcutGlyph(type:String,color:Color,measure: Dp,stroke:Dp=1.55.dp) {
    Canvas(Modifier.size(measure)) {
        val x = size.width
        val y = size.height
        fun l(a:Float,b:Float,c:Float,d:Float) =
            drawLine(color,Offset(a*x,b*y),Offset(c*x,d*y),stroke.toPx(),StrokeCap.Round)
        when(type){
            "back" -> { l(.68f,.09f,.28f,.50f); l(.28f,.50f,.68f,.91f) }
            "avatar" -> {
                drawCircle(color,.15f*x,Offset(.50f*x,.32f*y),style=Stroke(stroke.toPx()))
                drawArc(color,180f,180f,false,Offset(.16f*x,.53f*y),Size(.68f*x,.55f*y),
                    style=Stroke(stroke.toPx(),cap=StrokeCap.Round))
            }
            "→" -> { l(.08f,.50f,.88f,.50f); l(.88f,.50f,.60f,.22f); l(.88f,.50f,.60f,.78f) }
            "←" -> { l(.12f,.50f,.92f,.50f); l(.12f,.50f,.40f,.22f); l(.12f,.50f,.40f,.78f) }
            "⌫" -> {
                drawPath(Path().apply {
                    moveTo(.06f*x,.50f*y);lineTo(.34f*x,.17f*y);lineTo(.94f*x,.17f*y)
                    lineTo(.94f*x,.83f*y);lineTo(.34f*x,.83f*y);close()
                },color,style=Stroke(stroke.toPx()))
                l(.50f,.35f,.76f,.65f);l(.76f,.35f,.50f,.65f)
            }
            else -> { l(.50f,.08f,.50f,.92f); l(.08f,.50f,.92f,.50f) }
        }
    }
}
