package com.grapsee.calendar

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal data class NoticePreferences(
    val firstLead: Int? = 15,
    val secondLead: Int? = null,
    val allDayMinute: Int = 540,
    val localEnabled: Boolean = false,
    val snoozeMinutes: Int = 5,
    val conflictWarning: Boolean = true,
    val quietStart: Int? = null,
    val quietEnd: Int? = null,
    val mutedCalendarIds: Set<String> = emptySet(),
    val travelLead: Int? = null,
    val digestMinute: Int? = null,
)

private val noticeDraftSaver = listSaver<NoticePreferences,Any>(
    save={ p -> listOf(p.firstLead?:-1,p.secondLead?:-1,p.allDayMinute,p.localEnabled,
        p.snoozeMinutes,p.conflictWarning,p.quietStart?:-1,p.quietEnd?:-1,
        p.mutedCalendarIds.sorted().joinToString(","),p.travelLead?:-1,p.digestMinute?:-1) },
    restore={ fields ->
        fun number(index:Int)=(fields[index] as Int).takeIf { it>=0 }
        NoticePreferences(number(0),number(1),fields[2] as Int,fields[3] as Boolean,
            fields[4] as Int,fields[5] as Boolean,number(6),number(7),
            (fields[8] as String).split(',').filter(String::isNotBlank).toSet(),number(9),number(10))
    }
)

private data class AlertPalette(val bg:Color,val header:Color,val card:Color,val border:Color,val text:Color,val secondary:Color,val accent:Color,val switchOff:Color,val field:Color)
@Composable private fun alertPalette():AlertPalette {
    val c=calendarSurfaceColors()
    return AlertPalette(c.page,c.agenda,c.card,c.border,c.ink,c.secondary,c.accent,c.switchOff,c.addField)
}
private val alertShape=RoundedCornerShape(10.dp)
@Composable private fun categoryNoticeColor(category: EventCategory) = calendarCategoryAccent(category,when(category){
    EventCategory.WORK->Color(0xff3468cc);EventCategory.PERSONAL->Color(0xff4aa76d)
    EventCategory.FOCUS->Color(0xff914ab9);else->Color(0xff92928d)
})

@Composable private fun AlertIcon(kind:String,color:Color,modifier:Modifier=Modifier.size(16.dp)){
    Canvas(modifier){
        val x=size.width;val y=size.height;val w=1.6.dp.toPx()
        fun line(a:Float,b:Float,c:Float,d:Float)=drawLine(color,Offset(a*x,b*y),Offset(c*x,d*y),w,StrokeCap.Round)
        when(kind){
            "back"->{line(.65f,.1f,.24f,.5f);line(.24f,.5f,.65f,.9f)}
            "chevron"->{line(.3f,.16f,.67f,.5f);line(.67f,.5f,.3f,.84f)}
            "avatar"->{drawCircle(color,.15f*x,Offset(.5f*x,.32f*y),style=Stroke(w));drawArc(color,180f,180f,false,Offset(.18f*x,.49f*y),androidx.compose.ui.geometry.Size(.64f*x,.49f*y),style=Stroke(w))}
            else->{line(.5f,.1f,.5f,.9f);line(.1f,.5f,.9f,.5f)}
        }
    }
}
@Composable private fun AlertSwitch(checked:Boolean,p:AlertPalette){
    Box(Modifier.width(37.dp).height(22.dp).clip(CircleShape)
        .background(if(checked) calendarSurfaceColors().primary else p.switchOff),
        contentAlignment=if(checked)Alignment.CenterEnd else Alignment.CenterStart){
        Box(Modifier.padding(2.dp).size(18.dp).background(if(checked)calendarSurfaceColors().onPrimary else calendarSurfaceColors().card,CircleShape))
    }
}
@Composable private fun AlertRow(label:String,p:AlertPalette,value:String?=null,caption:String?=null,check:Boolean?=null,
    toggle:((Boolean)->Unit)?=null,action:(()->Unit)?=null,last:Boolean=false,marker:Color?=null,
    tag:String?=null,adjust:(()->Unit)?=null,adjustLabel:String?=null){
    BoxWithConstraints(Modifier.fillMaxWidth().then(if(tag!=null)Modifier.testTag(tag) else Modifier).then(when{
        check!=null && toggle!=null -> Modifier.toggleable(check,role=Role.Switch,onValueChange=toggle)
        action!=null -> Modifier.clickable(role=Role.Button,onClick=action)
        check!=null -> Modifier.toggleable(check,enabled=false,role=Role.Switch,onValueChange={})
        else -> Modifier
    })){
        val valueCap=maxWidth*.51f
        Row(Modifier.fillMaxWidth().heightIn(min=if(caption==null)32.6.dp else 46.dp).padding(horizontal=11.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
            if(marker!=null){Box(Modifier.size(9.dp).background(marker,CircleShape));Spacer(Modifier.width(7.dp))}
            Column(Modifier.weight(1f)){
                Text(label, fontSize=13.sp,lineHeight=17.sp,fontWeight=FontWeight.Medium,color=p.text)
                if(caption!=null)Text(caption,
                    modifier=if(adjust==null)Modifier else Modifier.testTag("${tag.orEmpty()}-adjust")
                        .clickable(role=Role.Button,onClickLabel=adjustLabel ?: "Change $label",onClick=adjust),
                    fontSize=11.sp,lineHeight=15.sp,color=if(adjust==null)p.secondary else p.accent)
            }
            Spacer(Modifier.width(8.dp))
            if(check!=null)AlertSwitch(check,p)
            else if(value!=null){
                Text(value,Modifier.widthIn(max=valueCap),fontSize=12.sp,lineHeight=16.sp,color=p.secondary,textAlign=TextAlign.End)
                if(action!=null){Spacer(Modifier.width(7.dp));AlertIcon("chevron",p.border,Modifier.size(12.dp))}
                else Spacer(Modifier.width(19.dp))
            }
        }
    }
    if(!last)HorizontalDivider(Modifier.padding(start=11.dp),thickness=.55.dp,color=p.border)
}
@Composable private fun AlertGroup(title:String,p:AlertPalette,body:@Composable ColumnScope.()->Unit){
    Column{
        Text(title,Modifier.padding(start=10.dp,bottom=5.dp),fontSize=11.sp,lineHeight=15.sp,color=p.secondary)
        Column(Modifier.fillMaxWidth().shadow(1.dp,alertShape).clip(alertShape).background(p.card).border(.7.dp,p.border,alertShape),content=body)
    }
}
private fun leadLabel(value:Int?)=when(value){null->"None";0->"At time of event";60->"1 hour before";120->"2 hours before";1440->"1 day before";else->"${value} minutes before"}

@Composable
internal fun CalendarAlertSettingsScreen(workspace:CalendarWorkspace,onSave:(NoticePreferences)->Unit,onBack:()->Unit,onQuickAdd:()->Unit,allowDelivery:Boolean=true){
    val p=alertPalette()
    val context=LocalContext.current
    var draft by rememberSaveable(stateSaver=noticeDraftSaver) { mutableStateOf(workspace.notice) }
    var option by rememberSaveable { mutableStateOf("") }
    var discard by rememberSaveable { mutableStateOf<String?>(null) }
    val openAccount=LocalCalendarAccountNavigation.current
    var status by rememberSaveable { mutableStateOf("") }
    var canDeliver by remember { mutableStateOf(allowDelivery && noticePermissionGranted(context)) }
    DisposableEffect(context,allowDelivery) {
        val lifecycle=(context as? LifecycleOwner)?.lifecycle
        val observer=LifecycleEventObserver { _,event ->
            if(event==Lifecycle.Event.ON_RESUME) canDeliver=allowDelivery && noticePermissionGranted(context)
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){
        granted->canDeliver=granted&&noticePermissionGranted(context)
        draft=draft.copy(localEnabled=granted)
        if(!canDeliver)status="Android is blocking Calendar notifications. Review system notification settings."
    }
    fun back(){if(draft==workspace.notice)onBack() else discard="back"}
    var pendingTime by remember { mutableStateOf<Triple<Int,String,(Int)->Unit>?>(null) }
    fun timePicker(initial:Int,title:String="Choose a time",updated:(Int)->Unit){
        pendingTime=Triple(initial,title,updated)
    }
    fun time(minutes:Int)=calendarTime(minutes,workspace.clock24)
    fun setLocal(enabled:Boolean){
        if(!allowDelivery) return
        if(!enabled){draft=draft.copy(localEnabled=false);return}
        ensureCalendarNoticeChannel(context)
        if(noticePermissionGranted(context)) {
            canDeliver=true
            draft=draft.copy(localEnabled=true)
        } else if(Build.VERSION.SDK_INT>=33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else {
            // Preserve an explicit app opt-in even if Android has muted the app or channel.
            draft=draft.copy(localEnabled=true)
            status="Android is blocking Calendar notifications. Review system notification settings."
        }
    }
    val deliveryUi=calendarNoticeUiState(draft.localEnabled,allowDelivery,canDeliver)
    val activeDelivery=deliveryUi.deliveryActive
    fun openDeviceNotificationSettings() {
        if(!allowDelivery) return
        runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName)) }
            .onFailure { status="System notification settings could not be opened." }
    }
    fun setDigestTime()=timePicker(draft.digestMinute?:480,"Daily digest time"){draft=draft.copy(digestMinute=it)}
    BackHandler{back()}
    Column(Modifier.fillMaxSize().background(p.header).windowInsetsPadding(WindowInsets.safeDrawing).testTag("calendar-alert-settings")){
        val safeTop=WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
        Spacer(Modifier.height((41.5.dp-safeTop).coerceIn(0.dp,24.dp)))
        Row(Modifier.fillMaxWidth().heightIn(min=46.5.dp).padding(start=8.dp,end=13.dp),verticalAlignment=Alignment.CenterVertically){
            Box(Modifier.size(30.dp,44.dp).clickable{back()}.semantics{contentDescription="Back"},contentAlignment=Alignment.Center){AlertIcon("back",p.secondary)}
            Text("Alerts & Notifications",Modifier.weight(1f),fontSize=17.sp,lineHeight=21.sp,fontWeight=FontWeight.SemiBold,color=p.text,maxLines=2,overflow=TextOverflow.Ellipsis)
            Text("Done",Modifier.clickable(role=Role.Button){onSave(draft)}.padding(horizontal=10.dp,vertical=11.dp),fontSize=13.sp,fontWeight=FontWeight.Medium,color=p.accent)
            Box(Modifier.size(44.dp).clickable(role=Role.Button) {
                    if(draft==workspace.notice)openAccount() else discard="account"
                }.semantics{contentDescription="Account & Settings"},contentAlignment=Alignment.Center) {
                Box(Modifier.size(24.dp).background(p.border,CircleShape),contentAlignment=Alignment.Center){AlertIcon("avatar",p.secondary)}
            }
        }
        HorizontalDivider(thickness=.65.dp,color=p.border)
        Box(Modifier.weight(1f).background(p.bg)){
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=14.dp).padding(top=14.dp,bottom=58.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                AlertGroup("DEFAULT EVENT ALERTS",p){
                    AlertRow("First Alert",p,leadLabel(draft.firstLead),action={option="first"})
                    AlertRow("Second Alert",p,leadLabel(draft.secondLead),action={option="second"})
                    AlertRow("All-Day Events",p,time(draft.allDayMinute)+" on day of event",action={timePicker(draft.allDayMinute,"All-day alert time"){draft=draft.copy(allDayMinute=it)}})
                    AlertRow("Time to Leave Alerts",p,
                        caption=draft.travelLead?.let{"$it min manual buffer"+if(activeDelivery)"" else " • delivery off"}
                            ?: "Choose your travel buffer; no live traffic",
                        check=draft.travelLead!=null,toggle={ if(it)option="travel" else draft=draft.copy(travelLead=null) },
                        last=true,tag="alerts-travel-switch",adjust=if(draft.travelLead!=null)({option="travel"})else null)
                }
                AlertGroup("NOTIFICATION CHANNELS",p){
                    AlertRow("Device Notifications",p,caption=when {
                        !allowDelivery -> "Delivery disabled in the isolated preview"
                        deliveryUi.blockedByDevice -> "Delivery blocked by Android settings • tap to review"
                        else -> null
                    },check=deliveryUi.preferenceChecked,toggle=if(allowDelivery) ::setLocal else null,
                        action=if(allowDelivery)null else ({status="This isolated preview never posts notifications or requests permission. Open Grapsee Calendar to enable delivery."}),
                        tag="alerts-device-switch",
                        adjust=if(deliveryUi.blockedByDevice) ::openDeviceNotificationSettings else null,
                        adjustLabel="Review Android notification settings")
                    AlertRow("Critical Alerts",p,caption="Do Not Disturb override unavailable",check=false,
                        action={status="Calendar uses regular Android notifications. It cannot override Do Not Disturb and does not request that access."},
                        tag="alerts-critical-information")
                    AlertRow("Email Summaries",p,"Unavailable",
                        action={status="Calendar does not send email or connect to a mail service. Upcoming Event Digest is a local notification, not an email."},
                        tag="alerts-email-information")
                    AlertRow("Sound & Haptics",p,"Android settings",action={
                        if(!allowDelivery)status="Notification channels aren’t changed by the isolated preview."
                        else {
                            ensureCalendarNoticeChannel(context)
                            runCatching{context.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName).putExtra(Settings.EXTRA_CHANNEL_ID,CALENDAR_NOTICE_CHANNEL))}
                                .onFailure{status="System notification settings could not be opened."}
                        }
                    },last=true)
                }
                AlertGroup("SMART ALERTS & SNOOZE",p){
                    AlertRow("Snooze Duration",p,"${draft.snoozeMinutes} minutes",action={option="snooze"})
                    AlertRow("Upcoming Event Digest",p,
                        caption=draft.digestMinute?.let{"Daily on-device summary at "+time(it)+if(activeDelivery)"" else " • delivery off"}
                            ?: "Choose a time for a daily on-device summary",
                        check=draft.digestMinute!=null,toggle={if(it)setDigestTime() else draft=draft.copy(digestMinute=null)},
                        tag="alerts-digest-switch",adjust=if(draft.digestMinute!=null)({setDigestTime()})else null)
                    AlertRow("Conflict Warning",p,caption="Alert when adding overlapping events",check=draft.conflictWarning,
                        toggle={draft=draft.copy(conflictWarning=it)},tag="alerts-conflict-switch")
                    AlertRow("Quiet Hours",p,if(draft.quietStart!=null && draft.quietEnd!=null)time(draft.quietStart!!)+" – "+time(draft.quietEnd!!) else "Off",action={option="quiet"},last=true)
                }
                AlertGroup("CALENDAR-SPECIFIC NOTIFICATIONS",p){
                    workspace.calendars.forEachIndexed{index,bucket->
                        val muted=bucket.id in draft.mutedCalendarIds
                        AlertRow(bucket.name,p,if(muted)"Muted" else if(activeDelivery)"All alerts active" else "Allowed (local off)",action={
                            draft=draft.copy(mutedCalendarIds=if(muted)draft.mutedCalendarIds-bucket.id else draft.mutedCalendarIds+bucket.id)
                        },last=index==workspace.calendars.lastIndex,marker=categoryNoticeColor(bucket.category))
                    }
                }
                Text("Local notifications only. Android may delay delivery. Calendar prepares the next 120 event reminders within a year, plus your daily digest if enabled. Reopen after a restart.",fontSize=11.sp,lineHeight=15.sp,color=p.secondary)
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(horizontal=14.dp,vertical=12.dp).size(40.dp).shadow(4.dp,CircleShape).clip(CircleShape).background(calendarSurfaceColors().primary)
                .clickable { if(draft==workspace.notice)onQuickAdd() else option="quick" }.semantics{contentDescription="New event"},contentAlignment=Alignment.Center){AlertIcon("plus",calendarSurfaceColors().onPrimary,Modifier.size(19.dp))}
        }
        HorizontalDivider(thickness=.65.dp,color=p.border)
        Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=7.dp).shadow(1.dp,alertShape).clip(alertShape).background(p.field).border(.65.dp,p.border,alertShape)
            .clickable{if(draft==workspace.notice)onQuickAdd() else option="quick"}.heightIn(min=29.dp).padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically){
            AlertIcon("plus",p.secondary,Modifier.size(13.dp));Spacer(Modifier.width(9.dp));Text("Quick add event...",fontSize=12.sp,color=p.secondary)
        }
        val safeBottom=WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
        Spacer(Modifier.height((20.dp-safeBottom).coerceIn(0.dp,20.dp)))
    }
    val leadOptions=listOf(null,0,5,10,15,30,60,120,1440)
    if(option in listOf("first","second","snooze")){
        TactileModal(onDismissRequest={option=""}){
            TactileHeader(when(option){"first"->"First Alert";"second"->"Second Alert";else->"Snooze Duration"})
            Column(Modifier.weight(1f,fill=false).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)){
                if(option=="snooze")listOf(1,5,10,15,30,60,MAX_SNOOZE_MINUTES).forEach{v->
                    TactileOption("${v} minutes",glyph=durationTactileGlyph(v),cue=TactileCue.Check,selected=draft.snoozeMinutes==v,onClick={draft=draft.copy(snoozeMinutes=v);option=""})
                } else leadOptions.forEach{v->
                    TactileOption(leadLabel(v),glyph=durationTactileGlyph(v),cue=TactileCue.Check,
                        selected=(if(option=="first")draft.firstLead else draft.secondLead)==v,onClick={
                            draft=if(option=="first")draft.copy(firstLead=v) else draft.copy(secondLead=v);option=""
                        })
                }
            }
            TactileFooter(dismiss={TactileAction("Cancel",{option=""})})
        }
    }
    if(option=="travel"){
        TactileModal(onDismissRequest={option=""}){
            TactileHeader("Manual travel buffer","Choose how early to leave for timed events. No location access or live traffic.")
            Column(Modifier.weight(1f,fill=false).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)){
                listOf(5,10,15,20,30,45,60,90,120).forEach{lead->
                    TactileOption("$lead minutes before",glyph=durationTactileGlyph(lead),cue=TactileCue.Check,selected=draft.travelLead==lead,
                        modifier=Modifier.testTag("alerts-travel-lead-$lead"),onClick={draft=draft.copy(travelLead=lead);option=""})
                }
            }
            TactileFooter(dismiss={TactileAction("Cancel",{option=""})})
        }
    }
    if(option=="quiet"){
        TactileModal(onDismissRequest={option=""}){
            TactileHeader("Quiet Hours","Notifications are skipped during these hours, including snoozes.")
            TactileOption("Set hours",glyph=TactileGlyph.TimeFormat,onClick={option="";timePicker(draft.quietStart?:1320,"Quiet hours start"){start->
                timePicker(draft.quietEnd?:420,"Quiet hours end"){end->
                    if(start==end)status="Choose different start and end times." else draft=draft.copy(quietStart=start,quietEnd=end)
                }
            }})
            TactileOption("Turn off",glyph=TactileGlyph.Cross,cue=TactileCue.None,onClick={draft=draft.copy(quietStart=null,quietEnd=null);option=""})
            TactileFooter(dismiss={TactileAction("Cancel",{option=""})})
        }
    }
    if(option=="quick"){
        TactileAlert(onDismissRequest={option=""},title={Text("Unsaved alert preferences")},text={Text("Discard these changes and create an event?")},
            confirmButton={TactileAction("Discard and continue",{option="";onQuickAdd()},dangerous=true)},dismissButton={TactileAction("Keep editing",{option=""})})
    }
    discard?.let { target ->
        TactileAlert(onDismissRequest={discard=null},title={Text("Discard changes?")},text={Text("Your alert preferences have not been saved.")},
            confirmButton={TactileAction("Discard",{
                discard=null
                if(target=="account")openAccount() else onBack()
            },dangerous=true)},dismissButton={TactileAction("Keep editing",{discard=null})})
    }
    if(status.isNotEmpty())TactileAlert(onDismissRequest={status=""},title={Text("Calendar alerts")},text={Text(status)},confirmButton={TactileAction("OK",{status=""},primary=true)})
    pendingTime?.let{(initial,title,commit)->
        TactileTimePicker(initial=initial,clock24=workspace.clock24,onDismissRequest={pendingTime=null},onConfirm={value->
            pendingTime=null;commit(value)
        },title=title)
    }
}
