package com.grapsee.calendar

import android.content.pm.ActivityInfo
import android.util.AtomicFile
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalendarSheetAccessibilityInstrumentedTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun viewSelectionRemainsAccessibleInShallowLandscape() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name="test-sheet-accessibility-${UUID.randomUUID()}.json"
        val original=MainActivity.storeProvider
        try {
            Store(context,name).save(emptyList())
            MainActivity.storeProvider={Store(it,name)}
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { it.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                compose.waitForIdle()
                compose.onNodeWithTag("calendar-view-menu-trigger").performClick()
                compose.onNodeWithTag("calendar-menu-MONTH").performScrollTo().assertIsSelected()
                val year=compose.onNodeWithTag("calendar-menu-YEAR").performScrollTo()
                year.assertIsNotSelected().performClick()
                compose.onNodeWithTag("calendar-view-menu-trigger").performClick()
                compose.onNodeWithTag("calendar-menu-YEAR").performScrollTo().assertIsSelected()
                compose.onNodeWithText("Cancel",substring=false).performScrollTo().performClick()
                compose.onNodeWithTag("calendar-view-menu").assertDoesNotExist()
            }
        } finally {
            MainActivity.storeProvider=original
            AtomicFile(File(context.noBackupFilesDir,name)).delete()
            AtomicFile(File(context.noBackupFilesDir,"${name}.workspace.json")).delete()
        }
    }
}
