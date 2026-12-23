package com.grapsee.calendar

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

internal val LocalCalendarAccountNavigation = staticCompositionLocalOf<() -> Unit> { {} }

/** Web navigation only. No callback, account token, event payload or identity is sent by Calendar. */
internal enum class CalendarAccountWebPage(val url: String) {
    SignIn("https://grapsee.com/account-signin?next=%2Fmail"),
    Create("https://grapsee.com/account-signin?mode=signup"),
    Help("https://grapsee.com/help/products/grapmail"),
}

internal fun openCalendarAccountWebsite(context: Context, page: CalendarAccountWebPage): Boolean {
    val browser = Intent(Intent.ACTION_VIEW, Uri.parse(page.url))
        .addCategory(Intent.CATEGORY_BROWSABLE)
    return try {
        context.startActivity(browser)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

private enum class CalendarAccountTopic(val title: String, val explanation: String) {
    Guest("Using Calendar without an account", "Create, search and organize your calendar without signing in. Your events, templates and settings are stored in this app. Opening GrapMail in your browser does not link or synchronize Calendar."),
    Sync("Sync Calendar Data", "Calendar does not have a connected sync service. Its events, templates and focus sets stay in this app; use Export & Backup to move a copy you choose."),
    Invitations("Auto-Accept Invitations", "Calendar does not read your GrapMail inbox or automatically accept invitations. Use Export & Backup to choose an .ics file and review the events before importing."),
    Frequency("Sync Frequency", "There is no cloud sync schedule for this calendar. Local edits are saved when you confirm them."),
    WiFi("Sync Over Wi-Fi Only", "Calendar is not transferring data in the background. There is no Wi-Fi sync preference to set."),
    Preview("Isolated Calendar preview", "This sample has its own saved settings and events. Open the normal Grapsee Calendar app for real notification permission and account operations. No account was opened from this preview."),
    NoBrowser("Could not open GrapMail", "No available browser opened this page. Your calendar is unchanged and works without GrapMail."),
}

private val accountShape = RoundedCornerShape(12.dp)

@Composable
internal fun CalendarAccountPanel(
    workspace: CalendarWorkspace,
    onBack: () -> Unit,
    onGeneral: () -> Unit,
    onCalendars: () -> Unit,
    onAppearance: () -> Unit,
    onTemplates: () -> Unit,
    onAlerts: () -> Unit,
    onLocations: () -> Unit,
    onPrivacy: () -> Unit,
    onData: () -> Unit,
    onOpenWebsite: ((CalendarAccountWebPage) -> Boolean)? = null,
    native: CalendarNativeAccountUi = CalendarNativeAccountUi(),
    onPanelOpened: () -> Unit = {},
    onNativeLink: () -> Unit = {},
    onNativeUnlink: () -> Unit = {},
    previewMode: Boolean = false,
) {
    val context = LocalContext.current
    var topicKey by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmUnlink by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { onPanelOpened() }
    fun explain(topic: CalendarAccountTopic) { topicKey = topic.name }
    fun open(page: CalendarAccountWebPage) {
        if (previewMode) { explain(CalendarAccountTopic.Preview); return }
        if (!(onOpenWebsite?.invoke(page) ?: openCalendarAccountWebsite(context,page))) {
            explain(CalendarAccountTopic.NoBrowser)
        }
    }
    val profile = native.profile
    val canRemove = !previewMode && (profile != null || native.localRemovalPending)
    LaunchedEffect(canRemove) { if (!canRemove) confirmUnlink = false }
    BackHandler(topicKey==null && !(confirmUnlink && canRemove),onBack)
    var deliveryAllowed by remember { mutableStateOf(!previewMode && noticePermissionGranted(context)) }
    DisposableEffect(context,previewMode) {
        val lifecycle = (context as? LifecycleOwner)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) deliveryAllowed=!previewMode && noticePermissionGranted(context)
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    val palette = calendarSurfaceColors()
    val isDark = palette.dark
    val clock = if (workspace.clock24) "24-hour" else "12-hour"
    val visibleIds=workspace.calendars.filter { calendar ->
        calendar.id !in workspace.hidden &&
            (workspace.activeFocus==null || workspace.focusSets.firstOrNull { it.id==workspace.activeFocus }
                ?.calendarIds?.contains(calendar.id)!=false)
    }
    val localAlert=when {
        previewMode -> "Preview only"
        !workspace.notice.localEnabled -> "Alerts off"
        !deliveryAllowed -> "Device blocked"
        workspace.notice.firstLead==null -> "No first alert"
        workspace.notice.firstLead==0 -> "At event time"
        else -> "${workspace.notice.firstLead} min before"
    }
    val video=when(workspace.links.videoProvider) {
        "google"->"Google Meet";"zoom"->"Zoom";"teams"->"Teams";else->"Manual links"
    }
    val map=when(workspace.links.mapProvider) {
        "google"->"Google Maps";"osm"->"OpenStreetMap";else->"Device maps"
    }
    val week=if(workspace.startOnSunday) "Sunday start" else "Monday start"
    Column(Modifier.fillMaxSize().background(palette.page).windowInsetsPadding(WindowInsets.safeDrawing)
        .testTag("calendar-account-panel")) {
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp).padding(horizontal=5.dp),
            verticalAlignment=Alignment.CenterVertically) {
            AccountIconAction("Back",TactileGlyph.ArrowLeft,onBack)
            Text("Account & Settings",Modifier.weight(1f).semantics{heading()},
                color=TactileInk,fontSize=19.sp,lineHeight=24.sp,fontWeight=FontWeight.SemiBold)
            AccountIconAction("About accounts and local Calendar",TactileGlyph.Info,{explain(CalendarAccountTopic.Guest)})
        }
        HorizontalDivider(thickness=.7.dp,color=TactileBorder)
        Box(Modifier.fillMaxWidth().weight(1f).background(palette.agenda),contentAlignment=Alignment.TopCenter) {
            Column(Modifier.widthIn(max=560.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal=12.dp,vertical=13.dp),
                verticalArrangement=Arrangement.spacedBy(15.dp)) {
                AccountCard {
                    Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(11.dp)) {
                        Row(verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(TactileTint),
                                contentAlignment=Alignment.Center) { AccountMailGlyph(TactileCobalt) }
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                Text("GrapMail account",color=TactileInk,fontSize=15.sp,lineHeight=19.sp,fontWeight=FontWeight.SemiBold)
                                if(previewMode) Text("Isolated preview · No account or device alerts",color=TactileCobalt,
                                    fontSize=11.sp,lineHeight=15.sp,fontWeight=FontWeight.Medium)
                                Text(
                                    if (profile != null) listOfNotNull(profile.displayName, profile.email)
                                        .distinct().joinToString(" · ").ifBlank { "Account linked" }
                                    else if (native.localRemovalPending) "Account removal could not be confirmed. Use Calendar offline and try removing the saved link again."
                                    else if (previewMode) "Sample data and settings stay here. Use the normal Calendar launcher for real alerts and account access."
                                    else if (native.available) "Calendar is not linked. Link your Grapsee identity, or keep using Calendar offline."
                                    else "Calendar is not linked. Keep using it offline, or open GrapMail to use your mailbox in your browser.",
                                    color=TactileMuted,fontSize=12.sp,lineHeight=17.sp)
                                if (profile != null) Text("Identity linked only. Events remain local.",
                                    color=TactileMuted,fontSize=12.sp,lineHeight=17.sp)
                            }
                        }
                        native.message?.let {
                            Text(it, modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                                color = TactileMuted, fontSize = 12.sp, lineHeight = 17.sp)
                        }
                        if (!previewMode && native.available && profile == null && !native.localRemovalPending) {
                            Box(Modifier.fillMaxWidth().heightIn(min=47.dp).clip(RoundedCornerShape(9.dp))
                                .background(TactilePrimary).testTag("account-link-native")
                                .clickable(enabled=!native.busy, role=Role.Button, onClick=onNativeLink)
                                .padding(horizontal=10.dp,vertical=8.dp),contentAlignment=Alignment.Center) {
                                Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                    Text(if (native.busy) "Waiting for account linking…" else "Link Grapsee identity",
                                        color=TactileOnPrimary,fontSize=13.5.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold)
                                    Text("Identity only. Calendar events stay on this device.",color=TactileOnPrimary,
                                        fontSize=11.sp,lineHeight=15.sp,textAlign=TextAlign.Center)
                                }
                            }
                        }
                        if (canRemove) {
                            Box(Modifier.fillMaxWidth().heightIn(min=44.dp).clip(RoundedCornerShape(9.dp))
                                .border(.7.dp,TactileBorder,RoundedCornerShape(9.dp)).testTag("account-unlink-native")
                                .clickable(enabled=!native.busy, role=Role.Button) { confirmUnlink = true }
                                .padding(horizontal=10.dp,vertical=8.dp),contentAlignment=Alignment.Center) {
                                Text(if (native.busy) "Removing account…" else if(native.localRemovalPending) "Retry account removal" else "Unlink account",
                                    color=TactileCobalt,fontSize=13.5.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold)
                            }
                        }
                        Box(Modifier.fillMaxWidth().heightIn(min=47.dp).clip(RoundedCornerShape(9.dp))
                            .background(TactilePrimary).testTag("account-open-grapmail")
                            .clickable(role=Role.Button) { open(CalendarAccountWebPage.SignIn) }
                            .padding(horizontal=10.dp,vertical=7.dp),contentAlignment=Alignment.Center) {
                            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    TactileIcon(TactileGlyph.Link,TactileOnPrimary,15.dp)
                                    Text("Sign in to GrapMail in browser",color=TactileOnPrimary,fontSize=13.5.sp,lineHeight=18.sp,
                                        fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)
                                }
                                Text(if(previewMode) "Unavailable in preview" else if(profile==null) "Browser access • Calendar stays unlinked" else "Browser access • Calendar link unchanged",
                                    color=TactileOnPrimary,fontSize=11.sp,
                                    lineHeight=14.sp,textAlign=TextAlign.Center)
                            }
                        }
                        Box(Modifier.fillMaxWidth().heightIn(min=40.dp).clickable(role=Role.Button) {
                            open(CalendarAccountWebPage.Create)
                        }.testTag("account-grapmail-create").padding(horizontal=6.dp,vertical=7.dp),
                            contentAlignment=Alignment.Center) {
                            Text("Create a GrapMail account in browser",color=TactileCobalt,fontSize=12.sp,lineHeight=16.sp,
                                fontWeight=FontWeight.Medium,textAlign=TextAlign.Center)
                        }
                    }
                }
                AccountSection("CALENDAR SETTINGS") {
                    AccountRow("Calendar General Settings","Preferences",TactileGlyph.TimeFormat,
                        "Time format, default duration, alerts and notification controls","account-general",onGeneral)
                    AccountRow("Manage Calendars & Focus Sets","${visibleIds.size} visible",TactileGlyph.Calendar,
                        "Local calendars and saved viewing groups","account-calendars",onCalendars)
                    AccountRow("Appearance & Views",if(isDark)"Dark · $week" else "Light · $week",TactileGlyph.Theme,
                        "Theme, event text size, month grid and color palette","account-appearance",onAppearance)
                    AccountRow("Event Templates & Defaults","${workspace.templates.size} templates",TactileGlyph.Layers,
                        "Create, edit and reuse local presets","account-templates",onTemplates)
                    AccountRow("Alerts & Notification Preferences",localAlert,TactileGlyph.Clock,
                        "Local reminders, quiet hours and snoozing","account-alerts",onAlerts)
                    AccountRow("Location & Video Integrations","$video · $map",TactileGlyph.Pin,
                        "Select a map and manage saved meeting links","account-locations",onLocations,last=true)
                }
                AccountSection("CLOUD SYNC PREFERENCES") {
                    AccountRow("Sync Calendar Data","Unavailable",TactileGlyph.Offline,
                        "Events are stored locally, not backed up to a cloud service","account-sync",{explain(CalendarAccountTopic.Sync)})
                    AccountRow("Auto-Accept Invitations","Unavailable",TactileGlyph.Offline,
                        "Calendar does not access your inbox","account-invitations",{explain(CalendarAccountTopic.Invitations)})
                    AccountRow("Sync Frequency","Not applicable",TactileGlyph.Clock,
                        null,"account-sync-frequency",{explain(CalendarAccountTopic.Frequency)})
                    AccountRow("Sync Over Wi-Fi Only","Not applicable",TactileGlyph.Shield,
                        null,"account-sync-wifi",{explain(CalendarAccountTopic.WiFi)},last=true)
                }
                AccountSection("DATA & PRIVACY") {
                    AccountRow("Local-First Policy","On this device",TactileGlyph.Shield,
                        "Works without an account or connection","account-privacy",onPrivacy)
                    AccountRow("Export & Backup (.ics)","Manage local data",TactileGlyph.Backup,
                        "Choose which events to export, or manage local snapshots","account-data",onData,last=true)
                }
                Row(Modifier.fillMaxWidth().clip(accountShape).border(.7.dp,TactileBorder,accountShape)
                    .background(TactileField).padding(horizontal=10.dp,vertical=9.dp),
                    horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.Top) {
                    TactileIcon(TactileGlyph.Shield,TactileCobalt,15.dp)
                    Text("Local-first privacy. Sign-in is optional. Linking shares identity only, never your events or settings.",
                        color=TactileMuted,fontSize=11.sp,lineHeight=15.sp)
                }
            }
        }
    }
    if (confirmUnlink && canRemove) {
        TactileAlert(onDismissRequest = { confirmUnlink = false }, title = { Text("Remove Grapsee identity?") },
            text = { Text("Removes this account from Calendar and asks Grapsee to revoke the link when online. Your events, settings and browser sign-in stay unchanged.") },
            dismissButton = { TactileAction("Cancel", { confirmUnlink = false }) },
            confirmButton = { TactileAction("Unlink", { confirmUnlink = false; onNativeUnlink() }, primary = true) })
    }
    CalendarAccountTopic.entries.firstOrNull { it.name==topicKey }?.let { topic ->
        TactileAlert(onDismissRequest={topicKey=null},title={Text(topic.title)},text={Text(topic.explanation)},
            confirmButton={TactileAction("Done",{topicKey=null},primary=true)},
            dismissButton=when(topic) {
                CalendarAccountTopic.Sync, CalendarAccountTopic.Invitations -> {
                    { TactileAction("Export & Backup",{topicKey=null;onData()}) }
                }
                CalendarAccountTopic.Guest -> {
                    { TactileAction("GrapMail Help",{topicKey=null;open(CalendarAccountWebPage.Help)}) }
                }
                else -> null
            })
    }
}

@Composable
private fun AccountIconAction(title:String, icon:TactileGlyph, onClick:()->Unit) {
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(9.dp)).clickable(role=Role.Button,onClick=onClick)
        .semantics { contentDescription=title },contentAlignment=Alignment.Center) {
        TactileIcon(icon,TactileMuted,19.dp)
    }
}

@Composable
private fun AccountCard(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().shadow(1.dp,accountShape).clip(accountShape)
        .background(calendarSurfaceColors().card).border(.7.dp,TactileBorder,accountShape),content=content)
}

@Composable
private fun AccountSection(title:String,content:@Composable ColumnScope.()->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(title,Modifier.padding(start=1.dp).semantics{heading()},color=TactileMuted,fontSize=10.5.sp,lineHeight=14.sp)
        AccountCard(content)
    }
}

@Composable
private fun AccountRow(title:String,value:String,glyph:TactileGlyph,subtitle:String?,tag:String,onClick:()->Unit,last:Boolean=false) {
    BoxWithConstraints(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=onClick).testTag(tag)
        .heightIn(min=48.dp).padding(horizontal=10.dp,vertical=6.dp)) {
        val wide=maxWidth>=305.dp && LocalDensity.current.fontScale<=1.15f
        val trail=maxWidth*.37f
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            TactileIcon(glyph,TactileMuted,16.dp)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                Text(title,color=TactileInk,fontSize=12.8.sp,lineHeight=17.sp,fontWeight=FontWeight.SemiBold)
                if(subtitle!=null)Text(subtitle,color=TactileMuted,fontSize=11.sp,lineHeight=15.sp)
                if(!wide)Text(value,color=TactileCobalt,fontSize=11.sp,lineHeight=15.sp)
            }
            if(wide)Text(value,Modifier.widthIn(max=trail),color=TactileMuted,
                fontSize=11.5.sp,lineHeight=15.sp,textAlign=TextAlign.End)
            TactileIcon(TactileGlyph.Arrow,TactileQuiet,12.dp)
        }
    }
    if(!last)HorizontalDivider(Modifier.padding(start=10.dp),thickness=.55.dp,color=TactileBorder)
}

@Composable
private fun AccountMailGlyph(color: Color) {
    Canvas(Modifier.size(23.dp)) {
        val u=size.minDimension/24f
        val path=Path().apply {
            moveTo(2f*u,10.4f*u);lineTo(21.2f*u,3.5f*u);lineTo(15.2f*u,21.2f*u)
            lineTo(11.3f*u,13.7f*u);close()
        }
        drawPath(path,color,style=Stroke(1.6f*u,cap=StrokeCap.Round,join=StrokeJoin.Round))
        drawLine(color,Offset(11.3f*u,13.7f*u),Offset(20.6f*u,4.2f*u),1.6f*u,StrokeCap.Round)
    }
}
