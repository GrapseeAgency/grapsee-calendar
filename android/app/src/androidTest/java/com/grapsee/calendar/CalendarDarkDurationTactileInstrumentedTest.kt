package com.grapsee.calendar

import android.content.res.Configuration
import android.util.AtomicFile
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Reproduces the report through the actual app's Settings route. */
@RunWith(AndroidJUnit4::class)
class CalendarDarkDurationTactileInstrumentedTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun appDarkThemeColorsDurationDialogAndOnlySavedDurationIsSelected() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "test-dark-duration-${UUID.randomUUID()}.json"
        val dir = context.noBackupFilesDir
        val store = Store(context,file)
        val previous = MainActivity.storeProvider
        val systemNight = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        fun read() = store.workspace.load(CalendarWorkspace())
        try {
            store.save(emptyList())
            store.workspace.save(CalendarWorkspace(theme="light",defaultDuration=60))
            MainActivity.storeProvider={Store(it,file)}
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                settings()
                compose.onNodeWithText("Theme",substring=false).performScrollTo().performClick()
                compose.onNodeWithText("Dark",substring=false).performClick()
                compose.waitUntil(8_000) { read().theme=="dark" }
                assertEquals(systemNight,context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)

                duration()
                assertDarkDialog()
                assertDistinctDurationGlyphs()
                assertOnlyDuration(60)
                durationOption(45).performScrollTo().performClick()
                compose.waitUntil(8_000) { read().defaultDuration==45 }

                duration()
                assertOnlyDuration(45)
                compose.onNodeWithText("Cancel",substring=false).performClick()
                assertEquals(45,read().defaultDuration)

                scenario.recreate()
                compose.waitForIdle()
                if(compose.onAllNodesWithTag("calendar-settings").fetchSemanticsNodes().isEmpty()) settings()
                duration()
                assertOnlyDuration(45)
                assertDarkDialog()
                compose.onNodeWithText("Cancel",substring=false).performClick()
                assertEquals("dark",read().theme)
                assertEquals(systemNight,context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
            }
        } finally {
            MainActivity.storeProvider=previous
            AtomicFile(File(dir,file)).delete()
            AtomicFile(File(dir,"$file.workspace.json")).delete()
        }
    }

    private fun settings() {
        compose.onNodeWithContentDescription("Account & Settings").performClick()
        compose.onNodeWithTag("account-general").performScrollTo().performClick()
        compose.onNodeWithTag("calendar-settings").assertIsDisplayed()
    }

    private fun duration() {
        compose.onNodeWithText("Default Event Duration",substring=false).performScrollTo().performClick()
    }

    private val lengths = listOf(15,30,45,60,90,120,180,240)
    private fun durationOption(minutes: Int) = compose.onNodeWithTag("default-duration-$minutes")

    private fun assertOnlyDuration(minutes: Int) {
        lengths.forEach { option ->
            val node=durationOption(option).performScrollTo()
            if(option==minutes) node.assertIsSelected()
            else node.assert(!isSelected())
        }
        durationOption(minutes).performScrollTo()
        val mark = hasTestTag("tactile-selected-cue")
        compose.onAllNodes(mark,useUnmergedTree=true).assertCountEquals(1)
        compose.onNode(mark and hasAnyAncestor(hasTestTag("default-duration-$minutes")),useUnmergedTree=true)
            .assertIsDisplayed()
    }

    /** Two equally styled unselected rows must not use the same painted clock. */
    private fun assertDistinctDurationGlyphs() {
        val quarter = durationOption(15).performScrollTo().captureToImage().toPixelMap()
        val half = durationOption(30).performScrollTo().captureToImage().toPixelMap()
        val height = minOf(quarter.height,half.height)
        val end = minOf(quarter.width,half.width,height*7/8)
        var distinct = 0
        for (x in height/4 until end) for (y in height/4 until height*3/4) {
            if(abs(quarter[x,y].luminance()-half[x,y].luminance())>0.08f) distinct++
        }
        assertTrue("The 15-minute and 30-minute glyphs are visually identical.",distinct>=3)
    }

    /** Checks actual native dialog pixels when this test is run, without saving an image. */
    private fun assertDarkDialog() {
        val pixels = compose.onNodeWithTag("tactile-modal").captureToImage().toPixelMap()
        val levels=(1..9).flatMap { x ->
            (1..9).map { y -> pixels[pixels.width*x/10,pixels.height*y/10].luminance() }
        }.sorted()
        assertTrue("A dark app preference left the duration sheet light (median ${levels[levels.size/2]}).",
            levels[levels.size/2] < 0.24f)
    }
}
