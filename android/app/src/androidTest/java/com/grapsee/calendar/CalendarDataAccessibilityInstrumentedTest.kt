package com.grapsee.calendar

import android.util.AtomicFile
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The real account/settings route, with only synthetic saved calendar data. */
@RunWith(AndroidJUnit4::class)
class CalendarDataAccessibilityInstrumentedTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun modalRolesStayStableAndDestructiveControlsRemainExplicit() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test-data-a11y-${UUID.randomUUID()}.json"
        val dir = context.noBackupFilesDir
        val store = Store(context,name)
        val original = MainActivity.storeProvider
        val event = Entry.create("Synthetic accessibility check",LocalDate.of(2027,1,12),600,660,
            "Synthetic note",category=EventCategory.WORK)
        val calendarSummary = "${defaultCalendarBuckets.size} selected (${defaultCalendarBuckets.joinToString(", ") { it.name }})"
        try {
            store.save(listOf(event))
            val backup = store.backups.save(emptyList())
            MainActivity.storeProvider = { Store(it,name) }
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.onNodeWithContentDescription("Account & Settings").performClick()
                compose.onNodeWithTag("account-general").performScrollTo().performClick()
                compose.onNodeWithText("Backup & Restore",substring=false).performScrollTo().performClick()
                compose.onNodeWithTag("calendar-data-management").assertIsDisplayed()
                compose.onNodeWithTag("calendar-data-calendars").performScrollTo()
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription,calendarSummary))
                compose.onAllNodes(hasClickAction() and hasText(calendarSummary)).assertCountEquals(0)
                open("calendar-data-calendars")
                val bucket = compose.onNodeWithTag("calendar-data-bucket-work").performScrollTo()
                bucket.assert(role(Role.Checkbox)).assertIsOn().performClick()
                bucket.assert(role(Role.Checkbox)).assertIsOff()
                compose.onNodeWithText("Cancel").performClick()
                open("calendar-data-privacy")
                val notes = compose.onNodeWithTag("calendar-export-include-notes")
                notes.assert(role(Role.Switch)).assertIsOff().performClick()
                notes.assert(role(Role.Switch)).assertIsOn()
                compose.onNodeWithText("Cancel").performClick()

                open("calendar-data-format")
                compose.onNodeWithTag("calendar-data-format-ics").assert(role(Role.RadioButton)).assertIsSelected()
                compose.onNodeWithTag("calendar-data-format-json").assert(role(Role.RadioButton)).assertIsNotSelected()
                compose.onNodeWithText("Cancel").performClick()

                open("calendar-data-restore")
                compose.onNodeWithTag("calendar-data-backup-point-${backup.key}").performScrollTo().performClick()
                compose.onNodeWithText("Restore this backup?").assertIsDisplayed()
                compose.onNodeWithText("Restore",substring=false).assert(role(Role.Button)).assertIsEnabled()
                compose.onNodeWithText("Cancel").performClick()
                assertEquals(listOf(event),store.load())

                open("calendar-data-clear")
                val clear = compose.onNodeWithText("Clear local data",substring=false)
                clear.assert(role(Role.Button)).assertIsNotEnabled()
                compose.onNodeWithTag("calendar-data-clear-text").performTextInput("CLEAR")
                clear.assert(role(Role.Button)).assertIsEnabled()
                compose.onNodeWithText("Cancel").performClick()
                assertEquals(listOf(event),store.load())
            }
        } finally {
            MainActivity.storeProvider=original
            AtomicFile(File(dir,name)).delete()
            AtomicFile(File(dir,"$name.workspace.json")).delete()
            File(dir,"$name.backups").deleteRecursively()
        }
    }

    private fun role(value: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role,value)
    private fun open(tag:String) { compose.onNodeWithTag(tag).performScrollTo().performClick() }
}
