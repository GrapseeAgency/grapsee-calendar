package com.grapsee.calendar

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Environment
import android.os.Parcel
import android.util.AtomicFile
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalendarHomeInstrumentedTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun homeReferenceAndRealUserJourneys() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val isolatedName = "instrumentation-${UUID.randomUUID()}.json"
        val fixtureFile = File(context.noBackupFilesDir, isolatedName)
        check(!fixtureFile.exists())
        val store = Store(context, isolatedName)
        val originalClock = MainActivity.todayProvider
        val originalStoreProvider = MainActivity.storeProvider
        val day = LocalDate.of(2027, 1, 12)
        val standup = "Morning Review & Plan"
        val focus = "Reading Hour: Color and Typography"
        try {
            store.save(listOf(
                event("standup", standup, day, 510, 555, "Sample desk / Outline A", EventCategory.WORK),
                event("review", "Prototype Walkthrough: Button States", day, 600, 690,
                    "Compare draft states for a sample task", EventCategory.WORK),
                event("lunch", "Midday music break", day, 750, 810, "Practice a new rhythm", EventCategory.PERSONAL),
                event("focus", focus, day, 900, 990, "Read one sample chapter", EventCategory.FOCUS),
            ) + listOf(1, 5, 6, 7, 8, 13, 15, 18, 19, 21, 25, 26, 27, 28).flatMap { date ->
                val categories = listOf(EventCategory.WORK, EventCategory.PERSONAL, EventCategory.FOCUS)
                    .filterNot { date == 18 && it == EventCategory.PERSONAL }
                categories.map { category ->
                    Entry.create("Fixture ${category.label}", day.withDayOfMonth(date),
                        null, null, "", "marker-$date-${category.wire}", category)
                }
            })
            store.workspace.save(CalendarWorkspace(templates = listOf(
                CalendarTemplate("sample-edit-template", "Sample template for edits", EventCategory.WORK,
                    660, 720, "", "Template notes", "", "work"),
            )))
            MainActivity.storeProvider = { Store(it, isolatedName) }
            MainActivity.todayProvider = { day }
            ActivityScenario.launch(MainActivity::class.java).use {
                val headline = "Tuesday, January 12 • Today"
                compose.waitUntil(10_000) { compose.onAllNodesWithText(standup).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("January 2027").assertIsDisplayed()
                compose.onNodeWithText(headline).assertIsDisplayed()
                compose.onNodeWithText("4 events • 4h 45m").assertIsDisplayed()
                compose.onNodeWithText("Month").assertIsSelected()
                compose.onNodeWithText(focus).assertIsDisplayed()
                compose.waitForIdle()
                val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
                val pictures = requireNotNull(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES))
                val image = File(pictures, "calendar-home-android.png")
                image.outputStream().use { output ->
                    assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, output))
                }
                screenshot.recycle()
                assertTrue(image.length() > 0)

                compose.onNodeWithContentDescription("Filter calendars").performClick()
                compose.onNodeWithText("Work", substring = false).performClick()
                compose.onNodeWithTag("calendars-back").performClick()
                compose.onNodeWithText(standup).assertDoesNotExist()
                compose.onNodeWithText("2 events • 2h 30m").assertIsDisplayed()
                compose.onNodeWithContentDescription("Filter calendars").performClick()
                compose.onNodeWithText("Work", substring = false).performClick()
                compose.onNodeWithTag("calendars-back").performClick()
                compose.onNodeWithContentDescription("Wednesday, January 13, 2027", substring = true).performClick()
                compose.onNodeWithText("Wednesday, January 13").assertIsDisplayed()
                compose.onNodeWithText("Today", substring = false).performClick()
                compose.onNodeWithText(headline).assertIsDisplayed()

                compose.onNodeWithContentDescription("Search events").performClick()
                compose.onNodeWithTag("search-query").performTextInput("Morning Review")
                compose.onNodeWithTag("search-result-standup").performClick()
                compose.onNodeWithTag("event-detail").assertIsDisplayed()
                compose.onNodeWithTag("event-edit").performClick()
                compose.onNodeWithTag("event-form").assertIsDisplayed()
                compose.onNodeWithTag("event-title").performTextReplacement("Unsaved draft title")
                fun openTemplate() {
                    compose.onNodeWithTag("event-more-options").performScrollTo().performClick()
                    compose.onNodeWithText("Templates", substring = false).performScrollTo().performClick()
                    compose.onNodeWithText("Use", substring = false).performClick()
                    compose.onNodeWithText("Replace draft fields?").assertIsDisplayed()
                }
                openTemplate()
                compose.onNodeWithText("Keep draft").performClick()
                compose.onNodeWithContentDescription("Back", substring = false).performClick()
                compose.onNodeWithTag("event-title").assertTextContains("Unsaved draft title")
                // The preserved draft already has its More options section expanded.
                compose.onNodeWithText("Templates", substring = false).performScrollTo().performClick()
                compose.onNodeWithText("Use", substring = false).performClick()
                compose.onNodeWithText("Replace fields").performClick()
                compose.onNodeWithText("Edit Event").assertIsDisplayed()
                compose.onNodeWithTag("event-title").assertTextContains("Sample template for edits")
                check(store.load().first { it.id == "standup" }.title == standup)
                compose.onNodeWithTag("event-save-top").performClick()
                compose.waitUntil(10_000) {
                    val matches = store.load().filter { it.title == "Sample template for edits" }
                    matches.size == 1 && matches.single().id == "standup" && matches.single().day == day
                }
                compose.onNodeWithContentDescription("Back", substring = false).performClick()
                compose.onNodeWithContentDescription("Back to calendar", substring = false).performClick()

                compose.onNodeWithText("Day", substring = false).performClick()
                compose.onNodeWithText("Day", substring = false).assertIsSelected()
                compose.onNodeWithContentDescription("New event").performClick()
                compose.onNodeWithTag("event-title").performTextInput("Instrumentation event")
                compose.onNodeWithTag("event-save").performClick()
                compose.waitUntil(10_000) { store.load().any { it.title == "Instrumentation event" && it.day == day } }
                compose.onNodeWithContentDescription("Account & Settings").performClick()
                compose.onNodeWithTag("account-general").performScrollTo().performClick()
                compose.onNodeWithTag("calendar-settings").assertIsDisplayed()
                compose.onNodeWithContentDescription("Back", substring = false).performClick()
                compose.onNodeWithTag("calendar-account-panel").assertIsDisplayed()
                compose.onNodeWithContentDescription("Back", substring = false).performClick()
                compose.onNodeWithContentDescription("New event").performClick()
                compose.onNodeWithTag("event-more-options").performScrollTo().performClick()
                compose.onNodeWithText("Templates", substring = false).performScrollTo().performClick()
                compose.onNodeWithTag("event-templates").assertIsDisplayed()
            }
        } finally {
            MainActivity.todayProvider = originalClock
            MainActivity.storeProvider = originalStoreProvider
            AtomicFile(fixtureFile).delete()
            AtomicFile(File(context.noBackupFilesDir, "$isolatedName.workspace.json")).delete()
        }
    }

    @Test
    fun bulkExportSavesOnlyAHandleInRealActivityStateAndCancelsCleanly() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val ctx = instrumentation.targetContext
        val filename = "bulk-export-state-${UUID.randomUUID()}.json"
        val store = Store(ctx, filename)
        val originalStore = MainActivity.storeProvider
        val stage = File(ctx.cacheDir, "calendar-export-staging")
        val existing = stage.list().orEmpty().toSet()
        val activity = AtomicReference<MainActivity>()
        val savedState = AtomicReference<Result<Pair<Int, Long>>>()
        val interceptor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_CREATE_DOCUMENT || intent.type != "application/json") return null
                // Capture the actual calendar Activity's bundle with the CreateDocument
                // result pending, then return a cancellation without using a real provider.
                savedState.set(runCatching {
                    val state = Bundle()
                    instrumentation.callActivityOnSaveInstanceState(requireNotNull(activity.get()), state)
                    val parcel = Parcel.obtain()
                    try {
                        state.writeToParcel(parcel, 0)
                        val payload = stage.listFiles().orEmpty().single {
                            it.name !in existing && it.name.endsWith(".ready")
                        }
                        parcel.dataSize() to payload.length()
                    } finally {
                        parcel.recycle()
                    }
                })
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        instrumentation.addMonitor(interceptor)
        try {
            val start = LocalDate.of(2020, 1, 1)
            store.save((1..4800).map { index ->
                Entry.create(("Fictional meeting $index " + "planning draft ".repeat(12)).take(155),
                    start.plusDays(index.toLong()), 600, 630, "Excluded synthetic notes",
                    UUID(0, index.toLong()).toString(), EventCategory.WORK)
            })
            MainActivity.storeProvider = { Store(it, filename) }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity.set(it) }
                compose.onNodeWithContentDescription("Account & Settings").performClick()
                compose.onNodeWithTag("account-general").performScrollTo().performClick()
                compose.onNodeWithText("Export All Data (.ics)", substring = false).performScrollTo().performClick()
                compose.onNodeWithTag("calendar-data-format").performScrollTo().performClick()
                compose.onNodeWithText("Calendar JSON (.json)", substring = false).performClick()
                compose.onNodeWithTag("calendar-data-generate").performScrollTo().assertIsEnabled().performClick()
                compose.waitUntil(15_000) { savedState.get() != null }
                val (parcelBytes, stagedBytes) = savedState.get().getOrThrow()
                assertTrue("Exercise a real export above Binder's shared buffer", stagedBytes > 1_048_576L)
                assertTrue("Complete Activity state should stay below 50 KiB: $parcelBytes", parcelBytes < 50 * 1024)
                compose.waitUntil(10_000) { stage.list().orEmpty().all { it in existing } }
            }
        } finally {
            instrumentation.removeMonitor(interceptor)
            MainActivity.storeProvider = originalStore
            AtomicFile(File(ctx.noBackupFilesDir, filename)).delete()
            AtomicFile(File(ctx.noBackupFilesDir, "$filename.workspace.json")).delete()
        }
    }

    @Test
    fun newCalendarToolsReachRealSettingsAndAnUnsavedEditor() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val filename="tools-navigation-${UUID.randomUUID()}.json"
        val store=Store(ctx,filename)
        val original=MainActivity.storeProvider
        try {
            store.save(emptyList())
            MainActivity.storeProvider={Store(it,filename)}
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.onNodeWithContentDescription("Filter calendars").performClick()
                fun showAddSheet() {
                    compose.onNodeWithText("Add",substring=false).performClick()
                    compose.onNodeWithText("Add to Calendars",substring=false).assertIsDisplayed()
                    compose.onNodeWithText("Local-First",substring=false).assertIsDisplayed()
                    compose.onNodeWithTag("calendar-add-local").assertHasClickAction()
                    compose.onNodeWithTag("calendar-add-focus").assertHasClickAction()
                }
                showAddSheet()
                compose.onNodeWithTag("calendar-add-local").performClick()
                compose.onNodeWithText("Calendar name",substring=false).assertIsDisplayed()
                compose.onNodeWithText("Cancel",substring=false).performClick()
                showAddSheet()
                compose.onNodeWithTag("calendar-add-focus").performClick()
                compose.onNodeWithTag("calendar-focus-editor-sheet").assertIsDisplayed()
                compose.onNodeWithText("Cancel",substring=false).performClick()
                showAddSheet()
                compose.onNodeWithText("Cancel",substring=false).performClick()
                compose.onNodeWithTag("calendars-back").performClick()
                check(store.workspace.load(CalendarWorkspace()).calendars == CalendarWorkspace().calendars)
                compose.onNodeWithContentDescription("Account & Settings").performClick()
                compose.onNodeWithTag("account-general").performScrollTo().performClick()
                compose.onNodeWithText("Location & Video Calls",substring=false).performScrollTo().performClick()
                compose.onNodeWithTag("calendar-links-settings").assertIsDisplayed()
                compose.onNodeWithText("Done",substring=false).performClick()
                compose.onNodeWithText("Keyboard & Power Shortcuts",substring=false).performScrollTo().performClick()
                compose.onNodeWithTag("calendar-shortcuts").assertIsDisplayed()
                for (command in listOf("today", "next", "previous", "search", "jump", "view-1", "view-6",
                    "new", "edit", "delete", "duplicate", "all-day", "calendars", "focus", "quick", "guide")) {
                    compose.onNodeWithTag("shortcut-$command").assertHasClickAction()
                }
                compose.onNodeWithTag("shortcuts-quick-fab").assertHasClickAction()
                compose.onNodeWithTag("shortcuts-quick-footer").performClick()
                compose.onNodeWithTag("calendar-quick-add").assertIsDisplayed()
                compose.onNodeWithTag("quick-add-input").performTextInput("Sample review tomorrow at 1pm")
                compose.onNodeWithTag("quick-add-preview").performScrollTo().assertIsDisplayed()
                compose.onNodeWithTag("quick-add-create").performClick()
                compose.onNodeWithTag("event-form").assertIsDisplayed()
                compose.onNodeWithTag("event-title").assertTextContains("Sample review")
                check(store.load().isEmpty())
                compose.onNodeWithText("Cancel",substring=false).performClick()
                compose.onNodeWithContentDescription("Account & Settings").performClick()
                compose.onNodeWithTag("account-general").performScrollTo().performClick()
                compose.onNodeWithText("Export All Data (.ics)",substring=false).performScrollTo().performClick()
                compose.onNodeWithTag("calendar-data-management").assertIsDisplayed()
                compose.onNodeWithTag("calendar-data-back").performClick()
                compose.onNodeWithText("Local-First & Offline Status",substring=false).performScrollTo().performClick()
                compose.onNodeWithTag("calendar-offline-status").assertIsDisplayed()
            }
        } finally {
            MainActivity.storeProvider=original
            AtomicFile(File(ctx.noBackupFilesDir,filename)).delete()
            AtomicFile(File(ctx.noBackupFilesDir,"$filename.workspace.json")).delete()
        }
    }

    @Test
    fun restoredAlertAndWeekControlsKeepTheirRealRoutes() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val filename="visible-controls-${UUID.randomUUID()}.json"
        val store=Store(ctx,filename)
        val originalStore=MainActivity.storeProvider
        try {
            store.save(emptyList())
            MainActivity.storeProvider={Store(it,filename)}
            ActivityScenario.launch(MainActivity::class.java).use {
                // Both the reference chevron and the current view's pill can display every view option.
                compose.onNodeWithTag("month-tab").performClick()
                compose.onNodeWithTag("calendar-view-menu").assertIsDisplayed()
                compose.onNodeWithTag("calendar-menu-MONTH").performClick()
                compose.onNodeWithContentDescription("Account & Settings").performClick()
                compose.onNodeWithTag("account-general").performScrollTo().performClick()
                compose.onNodeWithText("Show Week Numbers",substring=false).performScrollTo().performClick()
                compose.waitUntil(10_000){store.workspace.load(CalendarWorkspace()).showWeekNumbers}
                compose.onNodeWithText("Device Notifications",substring=false).performScrollTo().performClick()
                compose.onNodeWithTag("calendar-alert-settings").assertIsDisplayed()
                compose.onNodeWithTag("alerts-travel-switch").performScrollTo().assertIsOff().performClick()
                compose.onNodeWithTag("alerts-travel-lead-20").performScrollTo().performClick()
                compose.onNodeWithTag("alerts-travel-switch").assertIsOn()
                compose.onNodeWithTag("alerts-device-switch").performScrollTo().assertIsOff()
                compose.onNodeWithTag("alerts-critical-information").performScrollTo().performClick()
                compose.onNodeWithText("does not request that access",substring=true).assertIsDisplayed()
                compose.onNodeWithText("OK",substring=false).performClick()
                compose.onNodeWithTag("alerts-digest-switch").performScrollTo().assertIsOff()
                compose.onNodeWithTag("alerts-conflict-switch").performScrollTo().assertIsOn().performClick().assertIsOff()
                compose.onNodeWithText("Done",substring=false).performClick()
                compose.waitUntil(10_000) {
                    val prefs=store.workspace.load(CalendarWorkspace()).notice
                    prefs.travelLead==20 && !prefs.localEnabled && !prefs.conflictWarning
                }
            }
        } finally {
            MainActivity.storeProvider=originalStore
            AtomicFile(File(ctx.noBackupFilesDir,filename)).delete()
            AtomicFile(File(ctx.noBackupFilesDir,"$filename.workspace.json")).delete()
        }
    }

    @Test
    fun viewMenuAndEditorSchedulingUseRealEntryPoints() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val filename="workspace-schedule-${UUID.randomUUID()}.json"
        val store=Store(ctx,filename)
        val originalDay=MainActivity.todayProvider
        val originalStore=MainActivity.storeProvider
        val day=LocalDate.of(2027,1,12)
        try {
            store.save(emptyList())
            MainActivity.todayProvider={day}
            MainActivity.storeProvider={Store(it,filename)}
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.onNodeWithTag("calendar-view-menu-trigger").performClick()
                compose.onNodeWithTag("calendar-menu-DAY").performClick()
                compose.onNodeWithTag("day-tab").assertIsSelected()
                compose.onNodeWithContentDescription("Choose calendar date").performClick()
                compose.onNodeWithTag("calendar-jump-panel").assertIsDisplayed()
                compose.onNodeWithText("Tomorrow",substring=true).performClick()
                compose.onNodeWithTag("jump-go").performClick()
                compose.onNodeWithContentDescription("New event").performClick()
                compose.onNodeWithTag("event-title").performTextInput("Sample schedule")
                compose.onNodeWithTag("event-date").performScrollTo().performClick()
                compose.onNodeWithTag("calendar-date-time-panel").assertIsDisplayed()
                compose.onNodeWithTag("date-time-done").performClick()
                compose.onNodeWithTag("event-repeat-rules").performScrollTo().performClick()
                compose.onNodeWithTag("repeat-preset-weeks").performScrollTo().performClick()
                compose.onNodeWithTag("calendar-repeat-rules-done").performClick()
                compose.onNodeWithTag("event-save-top").performClick()
                compose.waitUntil(10_000) {
                    store.load().any { it.title=="Sample schedule" && it.day==day.plusDays(1) && it.repeat?.unit==RepeatUnit.WEEKS }
                }
            }
        } finally {
            MainActivity.todayProvider=originalDay
            MainActivity.storeProvider=originalStore
            AtomicFile(File(ctx.noBackupFilesDir,filename)).delete()
            AtomicFile(File(ctx.noBackupFilesDir,"$filename.workspace.json")).delete()
        }
    }

    @Test
    fun agendaReferenceAndRealEntryPoints() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val isolatedName = "agenda-test-${UUID.randomUUID()}.json"
        val fixtureFile = File(context.noBackupFilesDir, isolatedName)
        check(!fixtureFile.exists())
        val store = Store(context, isolatedName)
        val originalClock = MainActivity.todayProvider
        val originalStoreProvider = MainActivity.storeProvider
        val day = LocalDate.of(2027, 1, 12)
        try {
            store.save(agendaPreviewEvents())
            MainActivity.storeProvider = { Store(it, isolatedName) }
            MainActivity.todayProvider = { day }
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText("Morning Review & Plan").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("agenda-tab").performClick().assertIsSelected()
                compose.onNodeWithTag("agenda-list").assertIsDisplayed()
                compose.onNodeWithTag("agenda-heading-2027-01-12").assertIsDisplayed()
                compose.onNodeWithTag("agenda-heading-2027-01-13").assertIsDisplayed()
                compose.onNodeWithText("4 events", substring = false).assertIsDisplayed()
                compose.onNodeWithText("4 events • 4h 45m", substring = false).assertDoesNotExist()
                compose.onNodeWithText("Weekly Build Review").assertIsDisplayed()
                compose.onNodeWithText("Project Welcome Session").assertIsDisplayed()
                compose.onNodeWithTag("agenda-add-event").assertIsDisplayed()
                compose.waitForIdle()
                val screen = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
                val pictures = requireNotNull(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES))
                val image = File(pictures, "calendar-agenda-android.png")
                image.outputStream().use { assertTrue(screen.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                screen.recycle()
                assertTrue(image.length() > 0)

                compose.onNodeWithText("Weekly Build Review").performClick()
                compose.onNodeWithTag("event-detail").assertIsDisplayed()
                compose.onNodeWithTag("event-edit").performClick()
                compose.onNodeWithTag("event-form").assertIsDisplayed()
                compose.onNodeWithText("Cancel").performClick()
                compose.onNodeWithContentDescription("Back", substring = false).performClick()
                compose.onNodeWithTag("agenda-add-event").performClick()
                compose.onNodeWithTag("event-form").assertIsDisplayed()
                compose.onNodeWithTag("event-title").performTextInput("Agenda test addition")
                compose.onNodeWithTag("event-save").performClick()
                compose.waitUntil(10_000) { store.load().any { it.title == "Agenda test addition" && it.day == day } }
                compose.onNodeWithTag("agenda-tab").assertIsSelected()
            }
        } finally {
            MainActivity.todayProvider = originalClock
            MainActivity.storeProvider = originalStoreProvider
            AtomicFile(fixtureFile).delete()
            AtomicFile(File(context.noBackupFilesDir, "$isolatedName.workspace.json")).delete()
        }
    }

    @Test
    fun scheduleViewsFromCalendarSwitcher() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "timeline-test-${UUID.randomUUID()}.json"
        val isolated = File(context.noBackupFilesDir, name)
        check(!isolated.exists())
        val store = Store(context, name)
        val originalClock = MainActivity.todayProvider
        val originalMinute = MainActivity.minuteProvider
        val originalStore = MainActivity.storeProvider
        fun capture(screen: String) {
            compose.waitForIdle()
            val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
            try {
                val pictures = requireNotNull(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES))
                val image = File(pictures, "calendar-$screen-android.png")
                image.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                assertTrue(image.length() > 0)
            } finally { bitmap.recycle() }
        }

        try {
            store.save(schedulePreviewEntries())
            MainActivity.todayProvider = { schedulePreviewDate }
            MainActivity.minuteProvider = { 624 }
            MainActivity.storeProvider = { Store(it, name) }
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText("Morning Review & Plan").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("day-tab").performClick().assertIsSelected()
                compose.onNodeWithTag("calendar-timeline-day").assertIsDisplayed()
                compose.onNodeWithTag("timeline-all-day-timelines-all-day").assertIsDisplayed()
                compose.onNodeWithTag("timeline-event-sample-morning").assertIsDisplayed()
                capture("day")

                compose.onNodeWithTag("timeline-event-sample-morning").performClick()
                compose.onNodeWithTag("event-detail").assertIsDisplayed()
                compose.onNodeWithTag("event-edit").performClick()
                compose.onNodeWithTag("event-form").assertIsDisplayed()
                compose.onNodeWithText("Cancel").performClick()
                compose.onNodeWithContentDescription("Back", substring = false).performClick()
                compose.onNodeWithTag("three-day-tab").performClick().assertIsSelected()
                compose.onNodeWithTag("calendar-timeline-three-day").assertIsDisplayed()
                compose.onNodeWithTag("timeline-all-day-timelines-iteration").assertIsDisplayed()
                compose.onNodeWithTag("timeline-event-sample-weekly-build").assertIsDisplayed()
                capture("three-day")

                compose.onNodeWithTag("week-tab").performClick().assertIsSelected()
                compose.onNodeWithTag("calendar-timeline-week").assertIsDisplayed()
                compose.onNodeWithTag("timeline-event-timelines-planning").assertIsDisplayed()
                capture("week")

                compose.onNodeWithTag("year-tab").performClick().assertIsSelected()
                compose.onNodeWithTag("calendar-year").assertIsDisplayed()
                compose.onNodeWithTag("year-month-4").assertIsDisplayed()
                capture("year")
                compose.onNodeWithTag("year-month-1").performClick()
                compose.onNodeWithText("January 2027").assertIsDisplayed()
                compose.onNodeWithText("Month").assertIsSelected()
                compose.onNodeWithTag("day-tab").performClick().assertIsSelected()
                compose.onNodeWithTag("timeline-gap-slot-2027-01-12-810").performClick()
                compose.onNodeWithTag("event-form").assertIsDisplayed()
                compose.onNodeWithTag("event-start").assertIsDisplayed()
                compose.onNodeWithTag("event-title").performTextInput("Sample timed addition")
                compose.onNodeWithTag("event-save").performClick()
                compose.waitUntil(10_000) {
                    store.load().any { event ->
                        event.title == "Sample timed addition" && event.day == schedulePreviewDate && event.start == 810
                    }
                }
            }
        } finally {
            MainActivity.todayProvider = originalClock
            MainActivity.minuteProvider = originalMinute
            MainActivity.storeProvider = originalStore
            AtomicFile(isolated).delete()
            AtomicFile(File(context.noBackupFilesDir, "$name.workspace.json")).delete()
        }
    }

    private fun event(id: String, name: String, date: LocalDate, start: Int, end: Int, notes: String,
        category: EventCategory) = Entry.create(name, date, start, end, notes, id, category)
}
