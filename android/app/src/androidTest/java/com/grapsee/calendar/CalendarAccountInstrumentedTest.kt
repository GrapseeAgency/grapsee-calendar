package com.grapsee.calendar

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalendarAccountInstrumentedTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun guestProfileUsesRealRoutesAndNavigationCannotReplaceAnOpenDraft() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val filename="test-account-${UUID.randomUUID()}.json"
        val store=Store(context,filename)
        val originalProvider=MainActivity.storeProvider
        val originalDay=MainActivity.todayProvider
        val now=LocalDate.of(2027,1,12)
        val launched=AtomicReference<Intent?>()
        val browser=object:Instrumentation.ActivityMonitor(){
            override fun onStartActivity(intent:Intent):Instrumentation.ActivityResult? {
                if(intent.action!=Intent.ACTION_VIEW || intent.data?.host!="grapsee.com")return null
                launched.set(Intent(intent))
                // Assert the actual handoff without connecting to the web or using an account.
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED,null)
            }
        }
        instrumentation.addMonitor(browser)
        try {
            store.save(emptyList())
            MainActivity.storeProvider={Store(it,filename)}
            MainActivity.todayProvider={now}
            ActivityScenario.launch(MainActivity::class.java).use {
                account()
                press("account-open-grapmail")
                compose.waitUntil(5_000){launched.get()!=null}
                assertEquals("https://grapsee.com/account-signin?next=%2Fmail",launched.get()?.dataString)
                assertNull(launched.get()?.extras)
                launched.set(null)
                press("account-grapmail-create")
                compose.waitUntil(5_000){launched.get()!=null}
                assertEquals("https://grapsee.com/account-signin?mode=signup",launched.get()?.dataString)
                assertNull(launched.get()?.extras)
                compose.onNodeWithText("Calendar is not linked.",substring=true).assertExists()

                press("account-appearance")
                compose.onNodeWithTag("calendar-settings").assertIsDisplayed()
                compose.onNodeWithText("Event Typography Size",substring=false).performScrollTo().performClick()
                compose.onNodeWithText("Large",substring=false).performClick()
                compose.waitUntil(10_000){store.workspace.load(CalendarWorkspace()).eventTypography=="large"}
                back()
                compose.onNodeWithTag("calendar-account-panel").assertIsDisplayed()
                press("account-calendars")
                compose.onNodeWithTag("calendar.sets.screen").assertIsDisplayed()
                back()
                press("account-data")
                compose.onNodeWithTag("calendar-data-management").assertIsDisplayed()
                compose.onNodeWithTag("calendar-data-back").performClick()
                back()

                compose.onNodeWithContentDescription("New event").performClick()
                compose.onNodeWithTag("event-title").performTextInput("Fictional guest draft")
                account()
                press("account-general")
                compose.onNodeWithContentDescription("New event").performClick()
                compose.onNodeWithText("An event draft is already open.",substring=true).assertExists()
                compose.onNodeWithText("OK",substring=false).performClick()
                assertEquals(emptyList<Entry>(),store.load())
                back()
                compose.onNodeWithTag("calendar-account-panel").assertIsDisplayed()
                back()
                compose.onNodeWithTag("event-title").assertTextContains("Fictional guest draft")
            }
        } finally {
            instrumentation.removeMonitor(browser)
            MainActivity.storeProvider=originalProvider
            MainActivity.todayProvider=originalDay
            AtomicFile(File(context.noBackupFilesDir,filename)).delete()
            AtomicFile(File(context.noBackupFilesDir,"$filename.workspace.json")).delete()
        }
    }

    private fun account() {
        compose.onNodeWithContentDescription("Account & Settings",substring=false).performClick()
        compose.onNodeWithTag("calendar-account-panel").assertIsDisplayed()
    }
    private fun press(tag:String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }
    private fun back() {
        compose.onNodeWithContentDescription("Back",substring=false).performClick()
    }
}
