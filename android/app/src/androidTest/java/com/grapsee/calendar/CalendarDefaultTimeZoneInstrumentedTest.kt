package com.grapsee.calendar

import android.util.AtomicFile
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalendarDefaultTimeZoneInstrumentedTest {
    @get:Rule val compose=createEmptyComposeRule()
    @Test fun settingPersistsAndCanBeCleared() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val file="test-default-zone-${UUID.randomUUID()}.json"
        val store=Store(context,file)
        val previous=MainActivity.storeProvider
        fun read()=store.workspace.load(CalendarWorkspace())
        fun settings(){
            compose.onNodeWithContentDescription("Account & Settings").performClick()
            compose.onNodeWithTag("account-general").performScrollTo().performClick()
        }
        fun picker(){
            compose.onNodeWithText("Time Zone Lock",substring=false).performScrollTo().performClick()
            compose.onNodeWithTag("settings-default-zone").performClick()
        }
        try {
            store.save(emptyList());store.workspace.save(CalendarWorkspace())
            MainActivity.storeProvider={Store(it,file)}
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                settings();picker()
                compose.onNodeWithTag("time-zone-search").performTextInput("Asia/Dhaka")
                compose.onNodeWithTag("time-zone-Asia/Dhaka").performScrollTo().performClick()
                compose.onNodeWithTag("calendar-time-zone-done").performClick()
                compose.waitUntil(8_000){read().defaultTimeZoneId=="Asia/Dhaka"}
                scenario.recreate()
                compose.waitForIdle()
                if(compose.onAllNodesWithTag("calendar-settings").fetchSemanticsNodes().isEmpty()) settings()
                picker()
                compose.onNodeWithTag("time-zone-lock").assertIsOn().performClick()
                compose.onNodeWithTag("calendar-time-zone-done").performClick()
                compose.waitUntil(8_000){read().defaultTimeZoneId==null}
            }
        } finally {
            MainActivity.storeProvider=previous
            AtomicFile(File(context.noBackupFilesDir,file)).delete()
            AtomicFile(File(context.noBackupFilesDir,"$file.workspace.json")).delete()
        }
    }
}
