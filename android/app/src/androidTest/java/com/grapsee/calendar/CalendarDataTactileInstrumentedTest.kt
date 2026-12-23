package com.grapsee.calendar

import android.util.AtomicFile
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

/** Uses the real Settings entry, but never launches an external provider. */
@RunWith(AndroidJUnit4::class)
class CalendarDataTactileInstrumentedTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun dataModalChoicesAndCancellationPreserveTheSavedWorkspace() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test-data-tactile-${UUID.randomUUID()}.json"
        val dir = context.noBackupFilesDir
        val store = Store(context,name)
        val original = MainActivity.storeProvider
        val event = Entry.create("Fictional data-overlay test",LocalDate.of(2027,1,12),600,660,
            "Fictional private note",category=EventCategory.WORK)
        try {
            store.save(listOf(event))
            val backup = store.backups.save(emptyList())
            MainActivity.storeProvider = { Store(it,name) }
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.onNodeWithContentDescription("Account & Settings").performClick()
                compose.onNodeWithTag("account-general").performScrollTo().performClick()
                compose.onNodeWithText("Backup & Restore",substring=false).performScrollTo().performClick()
                compose.onNodeWithTag("calendar-data-management").assertIsDisplayed()

                open("calendar-data-privacy")
                compose.onNodeWithTag("calendar-export-include-notes").assertIsOff().performClick().assertIsOn()
                compose.onNodeWithText("Cancel",substring=false).performClick()
                open("calendar-data-privacy")
                compose.onNodeWithTag("calendar-export-include-notes").assertIsOff().performClick()
                compose.onNodeWithText("Done",substring=false).performClick()
                compose.onNodeWithText("Include notes",substring=false).assertExists()
                open("calendar-data-format")
                compose.onNodeWithTag("calendar-data-format-json").performClick()
                compose.onNodeWithText("Notes & details excluded",substring=false).assertExists()

                open("calendar-data-calendars")
                compose.onNodeWithTag("calendar-data-bucket-work").performScrollTo().assertIsOn().performClick().assertIsOff()
                compose.onNodeWithText("Cancel",substring=false).performClick()
                open("calendar-data-calendars")
                compose.onNodeWithTag("calendar-data-bucket-work").performScrollTo().assertIsOn()
                compose.onNodeWithText("Cancel",substring=false).performClick()

                open("calendar-data-range")
                compose.onNodeWithTag("calendar-data-range-custom").performScrollTo().performClick()
                compose.onNodeWithTag("calendar-data-custom-start").performScrollTo().performClick()
                compose.onNodeWithText("Choose Start Date",substring=false).assertIsDisplayed()
                compose.onNodeWithText("Cancel",substring=false).performClick()
                compose.onNodeWithText("Custom Date Range",substring=false).assertIsDisplayed()
                compose.onNodeWithText("Cancel",substring=false).performClick()

                open("calendar-data-restore")
                compose.onNodeWithTag("calendar-data-backup-point-${backup.key}").performScrollTo().performClick()
                compose.onNodeWithText("Restore this backup?",substring=false).assertIsDisplayed()
                compose.onNodeWithText("Cancel",substring=false).performClick()
                assertEquals(listOf(event),store.load())

                open("calendar-data-clear")
                val destructive = compose.onNodeWithText("Clear local data",substring=false)
                destructive.assertIsNotEnabled()
                compose.onNodeWithTag("calendar-data-clear-text").performTextInput("clear")
                destructive.assertIsNotEnabled()
                compose.onNodeWithTag("calendar-data-clear-text").performTextReplacement("CLEAR")
                destructive.assertIsEnabled()
                compose.onNodeWithText("Cancel",substring=false).performClick()
                assertEquals(listOf(event),store.load())
            }
        } finally {
            MainActivity.storeProvider=original
            AtomicFile(File(dir,name)).delete()
            AtomicFile(File(dir,"$name.workspace.json")).delete()
            File(dir,"$name.backups").deleteRecursively()
        }
    }

    private fun open(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }
}
