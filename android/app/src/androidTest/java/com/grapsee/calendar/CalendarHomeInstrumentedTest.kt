package com.grapsee.calendar

import android.graphics.Bitmap
import android.os.Environment
import android.util.AtomicFile
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import java.util.UUID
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
                compose.onNodeWithText("Done").performClick()
                compose.onNodeWithText(standup).assertDoesNotExist()
                compose.onNodeWithText("2 events • 2h 30m").assertIsDisplayed()
                compose.onNodeWithContentDescription("Filter calendars").performClick()
                compose.onNodeWithText("Work", substring = false).performClick()
                compose.onNodeWithText("Done").performClick()
                compose.onNodeWithContentDescription("Wednesday, January 13, 2027", substring = true).performClick()
                compose.onNodeWithText("Wednesday, January 13").assertIsDisplayed()
                compose.onNodeWithText("Today", substring = false).performClick()
                compose.onNodeWithText(headline).assertIsDisplayed()

                compose.onNodeWithContentDescription("Search events").performClick()
                compose.onNode(hasText("Title") and hasSetTextAction()).performTextInput("Morning Review")
                compose.onNode(hasText(standup) and hasAnyAncestor(isDialog())).performClick()
                compose.onNodeWithText("Edit event").assertIsDisplayed()
                compose.onNodeWithText("Cancel").performClick()

                compose.onNodeWithText("Day", substring = false).performClick()
                compose.onNodeWithText("Day", substring = false).assertIsSelected()
                compose.onNodeWithContentDescription("New event").performClick()
                compose.onNode(hasText("Title") and hasSetTextAction()).performTextInput("Instrumentation event")
                compose.onNodeWithText("Save event").performClick()
                compose.waitUntil(10_000) { store.load().any { it.title == "Instrumentation event" && it.day == day } }
            }
        } finally {
            MainActivity.todayProvider = originalClock
            MainActivity.storeProvider = originalStoreProvider
            AtomicFile(fixtureFile).delete()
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
                compose.onNodeWithText("Edit event").assertIsDisplayed()
                compose.onNodeWithText("Cancel").performClick()
                compose.onNodeWithTag("agenda-add-event").performClick()
                compose.onNodeWithText("New event", substring = false).assertIsDisplayed()
                compose.onNode(hasText("Title") and hasSetTextAction()).performTextInput("Agenda test addition")
                compose.onNodeWithText("Save event").performClick()
                compose.waitUntil(10_000) { store.load().any { it.title == "Agenda test addition" && it.day == day } }
                compose.onNodeWithTag("agenda-tab").assertIsSelected()
            }
        } finally {
            MainActivity.todayProvider = originalClock
            MainActivity.storeProvider = originalStoreProvider
            AtomicFile(fixtureFile).delete()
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
                compose.onNodeWithText("Edit event").assertIsDisplayed()
                compose.onNodeWithText("Cancel").performClick()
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
                compose.onNodeWithText("New event").assertIsDisplayed()
                compose.onNodeWithText("Starts:", substring = true).assertIsDisplayed()
                compose.onNode(hasText("Title") and hasSetTextAction()).performTextInput("Sample timed addition")
                compose.onNodeWithText("Save event").performClick()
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
        }
    }

    private fun event(id: String, name: String, date: LocalDate, start: Int, end: Int, notes: String,
        category: EventCategory) = Entry.create(name, date, start, end, notes, id, category)
}
