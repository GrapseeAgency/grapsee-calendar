package com.grapsee.calendar

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal data class CalendarLinkPreferences(
    val videoProvider: String = "google",
    val mapProvider: String = "system",
    val locationSuggestions: Boolean = true,
    val showLocationLink: Boolean = true,
    val recentVenues: List<String> = emptyList(),
)

/** Explicit event-detail tap only; no location permission, background navigation, network probe, or automatic redirect. */
internal fun openCalendarLocation(context:Context,prefs:CalendarLinkPreferences,location:String):Boolean{
    val venue=location.trim()
    if(!prefs.showLocationLink || venue.isEmpty())return false
    val encoded=Uri.encode(venue)
    val uri=when(prefs.mapProvider){
        "google"->Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded")
        "osm"->Uri.parse("https://www.openstreetmap.org/search?query=$encoded")
        else->Uri.parse("geo:0,0?q=$encoded")
    }
    val intent=Intent(Intent.ACTION_VIEW,uri)
    if(context !is Activity)intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching{context.startActivity(intent);true}.getOrDefault(false)
}

private data class ConnectivityPalette(val page:Color,val paper:Color,val card:Color,val line:Color,val ink:Color,val secondary:Color,val blue:Color,val tint:Color,val field:Color,val good:Color,val green:Color,val warm:Color,val warmLine:Color)
@Composable private fun connectivityPalette()=if(calendarDarkTheme())
    ConnectivityPalette(Color(0xff17191d),Color(0xff22252b),Color(0xff25282e),Color(0xff44474d),Color(0xfff4f2ec),Color(0xffc7c4bb),Color(0xffa5c2ff),Color(0xff293e61),Color(0xff272a30),Color(0xff284638),Color(0xff97caa2),Color(0xff39352c),Color(0xff6a6046))
else ConnectivityPalette(Color(0xfffaf7f2),Color(0xfffcfbf7),Color(0xfffcfbf7),Color(0xffd8d4cb),Color(0xff10120f),Color(0xff595750),Color(0xff285acc),Color(0xffe3e9f9),Color.White,Color(0xffe1eee4),Color(0xff4e9e71),Color(0xfffff7ea),Color(0xffdacaa5))
private val connectShape=RoundedCornerShape(10.dp)
/** Opens only the explicitly selected provider page, without event metadata or account access. */
private fun openVideoProvider(context:Context,provider:String):Boolean {
    val destination=when(provider) {
        "google"->"https://meet.google.com/"
        "zoom"->"https://www.zoom.com/"
        "teams"->"https://www.microsoft.com/en-us/microsoft-teams/group-chat-software"
        else->return false
    }
    val intent=Intent(Intent.ACTION_VIEW,Uri.parse(destination)).addCategory(Intent.CATEGORY_BROWSABLE)
    return runCatching {context.startActivity(intent);true}.getOrDefault(false)
}
private val videoOptions=listOf("google" to "Google Meet","zoom" to "Zoom Meetings","teams" to "Microsoft Teams","manual" to "Custom link")
private val mapOptions=listOf("system" to "System Maps","google" to "Google Maps","osm" to "OpenStreetMap")
private fun labelOf(options:List<Pair<String,String>>,value:String)=options.firstOrNull{it.first==value}?.second ?: options.first().second
private fun storageLabel(bytes:Long):String=when {
    bytes<1024 -> "${bytes.coerceAtLeast(0)} B"
    bytes<1048576 -> String.format(Locale.US,"%.1f KB",bytes/1024.0)
    else ->String.format(Locale.US,"%.1f MB",bytes/1048576.0)
}
private fun venuesFrom(events:List<Entry>,prefs:CalendarLinkPreferences)=
    (prefs.recentVenues+events.map{it.location}).map{it.trim()}.filter{it.isNotEmpty()}.distinctBy{it.lowercase(Locale.ROOT)}.take(100)

@Composable private fun ConnectivityGlyph(kind:String,color:Color,modifier:Modifier=Modifier.size(16.dp)){
    Canvas(modifier){
        val x=size.width; val y=size.height; val w=1.5.dp.toPx()
        fun line(a:Float,b:Float,c:Float,d:Float)=drawLine(color,Offset(a*x,b*y),Offset(c*x,d*y),w,StrokeCap.Round)
        when(kind){
            "back"->{line(.66f,.1f,.28f,.5f);line(.28f,.5f,.66f,.9f)}
            "next"->{line(.34f,.18f,.67f,.5f);line(.67f,.5f,.34f,.82f)}
            "person"->{drawCircle(color,.15f*x,Offset(.5f*x,.32f*y),style=Stroke(w)); drawArc(color,180f,180f,false,Offset(.18f*x,.48f*y),Size(.64f*x,.50f*y),style=Stroke(w))}
            "check"->{line(.22f,.5f,.42f,.70f);line(.42f,.70f,.79f,.22f)}
            "selected"->{
                val path=Path().apply{
                    repeat(16){i->
                        val angle=(i*Math.PI/8.0-Math.PI/2.0)
                        val r=if(i%2==0).47f else .36f
                        val px=x*(.5f+r*cos(angle).toFloat());val py=y*(.5f+r*sin(angle).toFloat())
                        if(i==0)moveTo(px,py) else lineTo(px,py)
                    };close()
                }
                drawPath(path,color)
                drawLine(Color.White,Offset(.26f*x,.51f*y),Offset(.43f*x,.67f*y),w*.76f,StrokeCap.Round)
                drawLine(Color.White,Offset(.43f*x,.67f*y),Offset(.73f*x,.32f*y),w*.76f,StrokeCap.Round)
            }
            "refresh"->{
                drawArc(color,35f,292f,false,Offset(.17f*x,.17f*y),Size(.66f*x,.66f*y),style=Stroke(w*.8f))
                line(.65f,.09f,.83f,.31f);line(.83f,.31f,.59f,.34f)
            }
            "shield"->{
                val path=Path().apply{moveTo(.5f*x,.06f*y);lineTo(.86f*x,.23f*y);lineTo(.82f*x,.65f*y);quadraticBezierTo(.76f*x,.83f*y,.5f*x,.95f*y);quadraticBezierTo(.24f*x,.83f*y,.18f*x,.65f*y);lineTo(.14f*x,.23f*y);close()}
                drawPath(path,color,style=Stroke(w));line(.31f,.49f,.46f,.64f);line(.46f,.64f,.70f,.36f)
            }
            "offline"->{
                val cloud=Path().apply{moveTo(.21f*x,.71f*y);cubicTo(.02f*x,.61f*y,.02f*x,.44f*y,.22f*x,.38f*y);cubicTo(.22f*x,.12f*y,.55f*x,.04f*y,.68f*x,.31f*y);cubicTo(.97f*x,.29f*y,1.04f*x,.70f*y,.76f*x,.71f*y);lineTo(.21f*x,.71f*y)}
                drawPath(cloud,color,style=Stroke(w));line(.12f,.09f,.84f,.86f)
                drawCircle(color,.22f*x,Offset(.80f*x,.78f*y));drawLine(Color.White,Offset(.70f*x,.78f*y),Offset(.78f*x,.86f*y),w,StrokeCap.Round)
                drawLine(Color.White,Offset(.78f*x,.86f*y),Offset(.91f*x,.69f*y),w,StrokeCap.Round)
            }
            else->{line(.5f,.1f,.5f,.9f);line(.1f,.5f,.9f,.5f)}
        }
    }
}
@Composable private fun ConnectivityHeader(title:String,p:ConnectivityPalette,onBack:()->Unit,onDone:(()->Unit)?=null,onAccount:()->Unit){
    val safeTop=WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    Spacer(Modifier.height((41.5.dp-safeTop).coerceIn(0.dp,24.dp)))
    Row(Modifier.fillMaxWidth().heightIn(min=46.5.dp).padding(start=8.dp,end=13.dp),verticalAlignment=Alignment.CenterVertically){
        Box(Modifier.size(30.dp,44.dp).clickable(onClick=onBack).semantics{contentDescription="Back"},contentAlignment=Alignment.Center){ConnectivityGlyph("back",p.secondary)}
        Text(title,Modifier.weight(1f),fontSize=17.sp,lineHeight=21.sp,fontWeight=FontWeight.SemiBold,color=p.ink)
        if(onDone!=null)Text("Done",Modifier.clickable(role=Role.Button,onClick=onDone).padding(horizontal=10.dp,vertical=10.dp),fontSize=13.sp,fontWeight=FontWeight.Medium,color=p.blue)
        Box(Modifier.size(44.dp).clickable(role=Role.Button,onClick=onAccount).semantics{contentDescription="Account & Settings"},
            contentAlignment=Alignment.Center) {
            Box(Modifier.size(24.dp).background(p.line,CircleShape),contentAlignment=Alignment.Center){ConnectivityGlyph("person",p.secondary)}
        }
    }
    HorizontalDivider(thickness=.65.dp,color=p.line)
}
@Composable private fun ConnectivitySwitch(checked:Boolean,p:ConnectivityPalette,enabled:Boolean){
    val on = checked && enabled
    val track = if (on) p.blue else if (enabled) p.line else p.line.copy(alpha=.52f)
    val thumb = if (enabled) Color.White else p.paper
    Box(Modifier.size(37.dp,22.dp).clip(CircleShape).background(track),
        contentAlignment=if(on)Alignment.CenterEnd else Alignment.CenterStart){
        Box(Modifier.padding(2.dp).size(18.dp).background(thumb,CircleShape))
    }
}
@Composable private fun ConnectivityRow(label:String,p:ConnectivityPalette,value:String?=null,subtitle:String?=null,checked:Boolean?=null,
    toggle:((Boolean)->Unit)?=null,action:(()->Unit)?=null,last:Boolean=false,badge:Boolean=false,good:Boolean=false,compact:Boolean=false,emphasis:Boolean=true,
    targetHeight:Float?=null,selectedProvider:Boolean=false,valueIcon:String?=null){
    BoxWithConstraints(Modifier.fillMaxWidth().then(when{
        checked!=null&&toggle!=null->Modifier.toggleable(checked,role=Role.Switch,onValueChange=toggle)
        action!=null&&checked!=null->Modifier.clickable(role=Role.Button,onClickLabel="Why unavailable",onClick=action)
            .semantics { stateDescription="Unavailable" }
        action!=null->Modifier.clickable(role=Role.Button,onClick=action)
        checked!=null->Modifier.toggleable(checked,enabled=false,role=Role.Switch,onValueChange={})
        else->Modifier
    })){
        // The dimensions derive from the 390dp phone-face target. Text may
        // grow or wrap at narrow widths or enlarged font scales.
        val valueCap=(maxWidth-22.dp)*.56f
        val measured=targetHeight?:if(compact){if(subtitle==null)28.5f else 46.5f}else{if(subtitle==null)34f else 49f}
        val minRow=(measured-if(last)0f else .55f).dp
        val labelWeight=if(emphasis)FontWeight.Medium else FontWeight.Normal
        if(checked!=null){
            Row(Modifier.fillMaxWidth().heightIn(min=minRow).padding(horizontal=11.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Text(label,fontSize=13.sp,lineHeight=17.sp,fontWeight=labelWeight,color=p.ink)
                    if(subtitle!=null)Text(subtitle,fontSize=11.sp,lineHeight=15.sp,color=p.secondary,modifier=Modifier.padding(top=1.dp))
                }
                Spacer(Modifier.width(9.dp))
                ConnectivitySwitch(checked,p,enabled=toggle!=null)
            }
        }else{
            Column(Modifier.fillMaxWidth().heightIn(min=minRow).padding(horizontal=11.dp,vertical=4.dp),verticalArrangement=Arrangement.Center){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Text(label,Modifier.weight(1f),fontSize=13.sp,lineHeight=17.sp,fontWeight=labelWeight,color=p.ink)
                    if(value!=null){
                        Spacer(Modifier.width(5.dp))
                        Row(Modifier.widthIn(max=valueCap).then(if(badge)Modifier.clip(RoundedCornerShape(5.dp)).background(if(good)p.good else p.page).padding(horizontal=6.dp,vertical=2.dp) else Modifier),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.End){
                            if(good){Box(Modifier.size(7.dp).background(p.green,CircleShape));Spacer(Modifier.width(4.dp))}
                            if(valueIcon!=null){ConnectivityGlyph(valueIcon,p.secondary,Modifier.size(12.dp));Spacer(Modifier.width(5.dp))}
                            Text(value,Modifier.weight(1f,fill=false),fontSize=if(badge)10.5.sp else 12.sp,lineHeight=16.sp,color=p.secondary,textAlign=TextAlign.End)
                            if(selectedProvider){Spacer(Modifier.width(4.dp));ConnectivityGlyph("selected",p.blue,Modifier.size(14.dp).semantics{contentDescription="Selected provider, not connected"})}
                        }
                        if(action!=null){Spacer(Modifier.width(6.dp));ConnectivityGlyph("next",p.secondary.copy(alpha=.48f),Modifier.size(11.dp))}
                    }
                }
                // For the diagnostic and sync status rows, the subline spans
                // the whole card, rather than being squeezed beneath the label.
                if(subtitle!=null)Text(subtitle,fontSize=11.sp,lineHeight=15.sp,color=p.secondary,modifier=Modifier.padding(top=2.dp))
            }
        }
    }
    if(!last)HorizontalDivider(Modifier.padding(start=11.dp),thickness=.55.dp,color=p.line)
}
@Composable private fun ConnectivityGroup(title:String,p:ConnectivityPalette,indent:Boolean=false,body:@Composable ColumnScope.()->Unit){
    Column{
        Text(title,Modifier.padding(start=if(indent)10.dp else 0.dp,bottom=5.dp),fontSize=11.sp,lineHeight=15.sp,color=p.secondary)
        Column(Modifier.fillMaxWidth().shadow(1.dp,connectShape).clip(connectShape).background(p.card).border(.7.dp,p.line,connectShape),content=body)
    }
}
@Composable private fun ConnectivityQuick(p:ConnectivityPalette,onQuick:()->Unit){
    HorizontalDivider(thickness=.65.dp,color=p.line)
    Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=7.dp).shadow(1.dp,connectShape).clip(connectShape).background(p.field).border(.65.dp,p.line,connectShape)
        .heightIn(min=29.dp).clickable(onClick=onQuick).padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically){
        ConnectivityGlyph("plus",p.secondary,Modifier.size(13.dp));Spacer(Modifier.width(9.dp));Text("Quick add event...",fontSize=12.sp,color=p.secondary)
    }
    val safeBottom=WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    Spacer(Modifier.height((20.dp-safeBottom).coerceIn(0.dp,20.dp)))
}
@Composable private fun ConnectivityFab(p:ConnectivityPalette,onQuick:()->Unit){
    Box(Modifier.size(40.dp).shadow(4.dp,CircleShape).clip(CircleShape).background(Color(0xff326add)).clickable(onClick=onQuick)
        .semantics{contentDescription="New event"},contentAlignment=Alignment.Center){ConnectivityGlyph("plus",Color.White,Modifier.size(19.dp))}
}

@Composable
internal fun CalendarLinksScreen(prefs:CalendarLinkPreferences,events:List<Entry>,onSave:(CalendarLinkPreferences)->Unit,onBack:()->Unit,onQuickAdd:()->Unit,onAlerts:()->Unit){
    val p=connectivityPalette()
    val context=LocalContext.current
    var draft by remember { mutableStateOf(prefs) }
    var chooser by remember { mutableStateOf("") }
    var explanation by remember { mutableStateOf<Pair<String,String>?>(null) }
    var discard by remember { mutableStateOf("") }
    val openAccount=LocalCalendarAccountNavigation.current
    val venues=venuesFrom(events,draft)
    fun back(){if(draft==prefs)onBack() else discard="back"}
    fun quick(){if(draft==prefs)onQuickAdd() else discard="quick"}
    fun detail(title:String,message:String){explanation=title to message}
    BackHandler{back()}
    Column(Modifier.fillMaxSize().background(p.paper).windowInsetsPadding(WindowInsets.safeDrawing).testTag("calendar-links-settings")){
        ConnectivityHeader("Location & Video Calls",p,{back()},{onSave(draft)},
            {if(draft==prefs)openAccount() else discard="account"})
        Box(Modifier.weight(1f).background(p.page)){
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=14.dp).padding(top=14.dp,bottom=58.dp),verticalArrangement=Arrangement.spacedBy(13.dp)){
                ConnectivityGroup("DEFAULT VIDEO CONFERENCING",p,indent=true){
                    ConnectivityRow("Default Video Provider",p,labelOf(videoOptions,draft.videoProvider),action={chooser="video"},targetHeight=33.1f,selectedProvider=true)
                    ConnectivityRow("Auto-add Video Link",p,subtitle="Add a meeting URL manually; no account access",checked=false,action={detail("Auto-add Video Link","Calendar currently stores video meeting URLs you add. It does not create meetings, invite people or access conferencing accounts.")},targetHeight=48.6f)
                    listOf("google","zoom","teams").forEachIndexed { index,key->
                        val name=labelOf(videoOptions,key)
                        ConnectivityRow(name,p,"Not connected",action={detail(name,"You can choose this provider and paste a meeting URL from it. Account linking and automatic meeting creation are not supported.")},last=index==2,badge=key==draft.videoProvider,targetHeight=when(index){0->38.7f;1->33.8f;else->34.5f})
                    }
                }
                ConnectivityGroup("LOCATION SERVICES & MAPS",p,indent=true){
                    ConnectivityRow("Default Map Provider",p,labelOf(mapOptions,draft.mapProvider),action={chooser="map"},targetHeight=35.2f)
                    ConnectivityRow("Travel Time Estimates",p,subtitle="Live traffic and route calculations unavailable",checked=false,action={detail("Travel Time Estimates","Calendar does not request location permission or calculate routes. You can open a saved venue in your selected map provider and set a reminder manually.")},targetHeight=48.6f)
                    ConnectivityRow("Location Suggestions",p,subtitle="Autocomplete saved addresses, meeting rooms, and local venues",checked=draft.locationSuggestions,toggle={draft=draft.copy(locationSuggestions=it)},targetHeight=63.4f)
                    ConnectivityRow("Conference Room Autocomplete",p,if(venues.isEmpty())"No saved venues" else "${venues.size} saved venues",action={chooser="venues"},last=true,targetHeight=39.4f)
                }
                ConnectivityGroup("SMART INTEGRATIONS",p,indent=true){
                    ConnectivityRow("Calendar Location Link",p,subtitle="One-tap navigation from event view",checked=draft.showLocationLink,toggle={draft=draft.copy(showLocationLink=it)},targetHeight=49.3f)
                    ConnectivityRow("Automatic Time Zone Update",p,subtitle="Set event time zones manually",checked=false,action={detail("Automatic Time Zone Update","Timed events may use a selected time zone, but Calendar does not infer a destination or change your events automatically.")},targetHeight=49.3f)
                    ConnectivityRow("Offline Venues Cache",p,"${venues.size} saved locations",action={chooser="venues"},last=true,targetHeight=34.5f)
                }
                ConnectivityGroup("CONNECTED ACCOUNTS",p,indent=true){
                    ConnectivityRow("Google Account",p,"Not linked",badge=true,action={detail("Google Account","This local-first app is not connected to a Google account. No sign-in or access to your account is requested.")},targetHeight=36.6f)
                    ConnectivityRow("Work Exchange Account",p,"Not linked",badge=true,action={detail("Work Exchange Account","No Exchange or Microsoft account is linked. Meeting links can be saved manually.")},last=true,targetHeight=33.5f)
                }
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(14.dp)){ConnectivityFab(p){quick()}}
        }
        ConnectivityQuick(p){quick()}
    }
    if(chooser=="video"||chooser=="map"){
        val options=if(chooser=="video")videoOptions else mapOptions
        val current=if(chooser=="video")draft.videoProvider else draft.mapProvider
        TactileModal(onDismissRequest={chooser=""}){
            TactileHeader(if(chooser=="video")"Default Video Provider" else "Default Map Provider","Choose your preferred provider. No account is linked.")
            Column(Modifier.weight(1f,fill=false).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)){
                options.forEach{(key,label)->
                    TactileOption(label,glyph=if(chooser=="video"){if(key=="manual")TactileGlyph.Link else TactileGlyph.Video}else{if(key=="system")TactileGlyph.Pin else TactileGlyph.Globe},cue=TactileCue.Check,selected=key==current,onClick={
                        draft=if(chooser=="video")draft.copy(videoProvider=key) else draft.copy(mapProvider=key)
                        chooser=""
                    })
                }
            }
            TactileFooter(dismiss={TactileAction("Cancel",{chooser=""})},
                confirm=if(chooser=="video" && current!="manual") {
                    { TactileAction("Open selected provider",{
                        chooser=""
                        if(!openVideoProvider(context,current)) detail("Could not open the provider",
                            "No browser opened this page. You can still paste a meeting link into an event.")
                    },primary=true) }
                } else null)

        }
    }
    if(chooser=="venues"){
        TactileModal(onDismissRequest={chooser=""}){
            TactileHeader("Saved venues on this device","No online address search, map tiles or traffic data are stored here.","Local-First")
            Column(Modifier.weight(1f,fill=false).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)){
                if(venues.isEmpty())Text("Locations you save in events appear here.",color=TactileMuted)
                else venues.forEach{Text(it,Modifier.fillMaxWidth().padding(vertical=7.dp),color=TactileInk);HorizontalDivider(color=TactileBorder)}
            }
            TactileFooter(dismiss=if(draft.recentVenues.isNotEmpty()){{TactileAction("Clear recent",{chooser="clear"},dangerous=true)}} else null,
                confirm={TactileAction("Done",{chooser=""},primary=true)})
        }
    }
    if(chooser=="clear"){
        TactileAlert(onDismissRequest={chooser=""},title={Text("Clear recent venues?")},text={Text("Saved event locations remain in your events and can still appear in suggestions. This removes only the recent venue history.")},
            confirmButton={TactileAction("Clear recent",{draft=draft.copy(recentVenues=emptyList());chooser=""},dangerous=true)},dismissButton={TactileAction("Cancel",{chooser=""})})
    }
    explanation?.let{(title,message)->TactileAlert(onDismissRequest={explanation=null},title={Text(title)},text={Text(message)},
        confirmButton={TactileAction("OK",{explanation=null},primary=true)},
        dismissButton=if(title=="Travel Time Estimates"){{TactileAction("Alert settings",{explanation=null;if(draft==prefs)onAlerts() else discard="alerts"})}} else null)}
    if(discard.isNotEmpty())TactileAlert(onDismissRequest={discard=""},title={Text("Discard changes?")},text={Text("Your location and video preferences have not been saved.")},confirmButton={TactileAction("Discard",{
        val route=discard;discard="";when(route){"quick"->onQuickAdd();"alerts"->onAlerts();"account"->openAccount();else->onBack()}
    },dangerous=true)},dismissButton={TactileAction("Keep editing",{discard=""})})

}

@Composable
internal fun CalendarOfflineScreen(workspace:CalendarWorkspace,events:List<Entry>,storageBytes:Long,verify:suspend ()->String,onManage:()->Unit,onBack:()->Unit){
    val p=connectivityPalette()
    var verification by remember { mutableStateOf<String?>(null) }
    var verifying by remember { mutableStateOf(false) }
    val verifierScope=rememberCoroutineScope()
    val openAccount=LocalCalendarAccountNavigation.current
    var explanation by remember { mutableStateOf<Pair<String,String>?>(null) }
    val storedLocations=venuesFrom(events,workspace.links).size
    val storedLinks=events.count{it.url.isNotBlank()}
    fun detail(t:String,m:String){explanation=t to m}
    BackHandler(onBack=onBack)
    Column(Modifier.fillMaxSize().background(p.paper).windowInsetsPadding(WindowInsets.safeDrawing).testTag("calendar-offline-status")){
        ConnectivityHeader("Local-First & Offline Status",p,onBack,onAccount=openAccount)
        Column(Modifier.weight(1f).background(p.page).verticalScroll(rememberScrollState()).padding(horizontal=14.dp).padding(top=13.5.dp,bottom=12.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
            Row(Modifier.fillMaxWidth().heightIn(min=70.dp).shadow(1.dp,connectShape).clip(connectShape).background(p.warm).border(.7.dp,p.warmLine,connectShape)
                .padding(horizontal=12.dp,vertical=10.dp),verticalAlignment=Alignment.Top){
                ConnectivityGlyph("offline",p.green,Modifier.size(27.dp))
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)){
                    Text("Local-First Mode • On this device",fontSize=13.sp,lineHeight=17.sp,fontWeight=FontWeight.SemiBold,color=p.ink)
                    Text("Calendar data is stored locally on device. No cloud sync is configured.",fontSize=11.sp,lineHeight=15.sp,color=p.secondary,modifier=Modifier.padding(top=3.dp))
                }
            }
            ConnectivityGroup("LOCAL DATABASE STATUS",p){
                ConnectivityRow("Storage Engine",p,"App-private JSON",compact=true,emphasis=false,action={detail("Storage Engine","Calendar uses local JSON files written with atomic file handling. It does not use SQL database encryption.")},targetHeight=28.9f)
                ConnectivityRow("On-Device Storage",p,storageLabel(storageBytes)+" (${events.size} events, ${workspace.templates.size} templates)",compact=true,emphasis=false,targetHeight=28.9f)
                ConnectivityRow("Offline Capability",p,"Local editing",subtitle="Create, edit, search, and view saved events offline",badge=true,good=true,compact=true,emphasis=false,targetHeight=47.2f)
                ConnectivityRow("Last Sync",p,"Not configured",compact=true,emphasis=false,targetHeight=28.2f)
                ConnectivityRow("Pending Local Changes",p,"No sync queue",badge=true,compact=true,emphasis=false,last=true,targetHeight=32.4f)
            }
            ConnectivityGroup("SYNC & CLOUD REPLICATION",p){
                ConnectivityRow("Cloud Sync Connection",p,"Not configured",subtitle="Calendar stores changes on this device",badge=true,compact=true,emphasis=false,targetHeight=46.5f)
                ConnectivityRow("Peer-to-Peer Sync (Local Wi-Fi)",p,subtitle="Nearby device replication unavailable",checked=false,action={detail("Peer-to-Peer Sync","Calendar does not connect to nearby devices or replicate event data. Use the explicit export feature to move events.")},compact=true,emphasis=false,targetHeight=46.5f)
                ConnectivityRow("Sync Conflict Policy",p,"Not applicable",action={detail("Sync Conflict Policy","No remote replica or sync conflicts exist. Local saved data is the source for Calendar.")},compact=true,emphasis=false)
                ConnectivityRow("Bandwidth Savings",p,"No sync traffic",action={detail("Bandwidth Savings","Calendar has no background sync service. Opening a map or meeting link can use the network in the external app you choose.")},compact=true,emphasis=false,last=true)
            }
            ConnectivityGroup("OFFLINE CACHE & ASSETS",p){
                ConnectivityRow("Offline Map Cache",p,"${storedLocations} saved locations",action={detail("Offline Map Cache","Calendar stores venue text, not map images or directions. Map availability depends on your map app.")},compact=true,emphasis=false)
                ConnectivityRow("Video Call Details",p,"${storedLinks} saved event links",action={detail("Video Call Details","Saved URLs are readable offline. Joining a call requires a supported external app and may require internet access.")},compact=true,emphasis=false)
                ConnectivityRow("Attachments Offline",p,"Not supported",action={detail("Attachments Offline","Calendar stores event notes and URLs, not downloaded file attachments.")},compact=true,emphasis=false,last=true)
            }
            ConnectivityGroup("DIAGNOSTICS & TOOLS",p){
                ConnectivityRow("Verify Database Integrity",p,when {
                    verifying -> "Checking local files"
                    verification?.startsWith("Pass ·")==true -> "Pass (local files)"
                    verification!=null -> "Verification failed"
                    else -> "Run verification"
                },valueIcon=if(verification?.startsWith("Pass ·")==true)"check" else null,
                    action=if(verifying)null else ({
                        verifying=true
                        verifierScope.launch {
                            try {
                                val result=verify()
                                verification=result
                                detail("Local Data Verification",result)
                            } catch(cancelled:CancellationException) {
                                throw cancelled
                            } catch(_:Exception) {
                                verification="Verification failed. Your local files were not changed."
                                detail("Local Data Verification",verification.orEmpty())
                            } finally {
                                verifying=false
                            }
                        }
                    }),compact=true,emphasis=false)
                ConnectivityRow("Force Sync Check",p,"Check status",badge=true,action={detail("Sync Status","There is no sync service or remote account configured. Calendar continues to operate on its local files.")},compact=true,emphasis=false,last=true,targetHeight=32.4f,valueIcon="refresh")
            }
        }
        HorizontalDivider(thickness=.65.dp,color=p.line)
        Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=10.dp).clip(connectShape).background(p.tint).heightIn(min=34.dp).clickable(role=Role.Button,onClick=onManage)
            .padding(horizontal=8.dp,vertical=6.dp),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
            ConnectivityGlyph("shield",p.blue,Modifier.size(15.dp));Spacer(Modifier.width(7.dp))
            Text("Work Offline Policy & Settings",fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.Medium,color=p.blue,textAlign=TextAlign.Center)
        }
        val safeBottom=WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
        Spacer(Modifier.height((20.dp-safeBottom).coerceIn(0.dp,20.dp)))
    }
    explanation?.let{(title,message)->TactileAlert(onDismissRequest={explanation=null},title={Text(title)},text={Text(message)},confirmButton={TactileAction("Done",{explanation=null},primary=true)})}
}
