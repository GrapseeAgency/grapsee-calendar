package com.grapsee.calendar

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.res.Configuration
import android.util.AtomicFile
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalendarSurfaceThemeInstrumentedTest {
    @get:Rule val compose = createEmptyComposeRule()

    // Category palettes affect event markers, not the shared Calendar chrome. Observe
    // the actual Home, account route, and nested info sheet together for all nine pairs.
    @Test fun homeAndAccountAndDialogUseSameSavedSurfaceAcrossAllPresets() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val original = MainActivity.storeProvider
        val originalDate = MainActivity.todayProvider
        val day = LocalDate.of(2027,1,12)
        try {
            MainActivity.todayProvider = { day }
            for (mode in listOf("system","light","dark")) for (style in listOf("classic","earth","monochrome")) {
                val filename = "test-theme-${UUID.randomUUID()}.json"
                try {
                    val store=Store(context,filename)
                    store.save(listOf(Entry(UUID.randomUUID().toString(),"Fictional theme check",day,null,null,"")))
                    store.workspace.save(CalendarWorkspace(theme=mode,colorPalette=style))
                    MainActivity.storeProvider={Store(it,filename)}
                    ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                        var systemDark=false
                        scenario.onActivity {
                            systemDark = (it.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES
                        }
                        val palette=calendarSurfacePalette(calendarAppearanceIsDark(mode,systemDark))
                        compose.waitUntil(10_000){compose.onAllNodesWithText("Fictional theme check").fetchSemanticsNodes().isNotEmpty()}
                        assertContains("Home page",compose.onNodeWithTag("calendar-home-shell").captureToImage(),palette.page)
                        compose.onNodeWithContentDescription("Account & Settings").performClick()
                        val account=compose.onNodeWithTag("calendar-account-panel").captureToImage()
                        assertContains("Account same page",account,palette.page)
                        assertContains("Account same card",account,palette.card)
                        compose.onNodeWithContentDescription("About accounts and local Calendar").performClick()
                        assertContains("Nested dialog same surface",compose.onNodeWithTag("tactile-modal").captureToImage(),palette.agenda)
                        compose.onNodeWithText("Done",substring=false).performClick()
                    }
                } finally {
                    AtomicFile(File(context.noBackupFilesDir,filename)).delete()
                    AtomicFile(File(context.noBackupFilesDir,"$filename.workspace.json")).delete()
                }
            }
        } finally {
            MainActivity.storeProvider=original
            MainActivity.todayProvider=originalDate
        }
    }

    @Test fun previewAccountActionsDoNotOpenLiveSignIn() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val opened=AtomicBoolean(false)
        val blocker=object:Instrumentation.ActivityMonitor(){
            override fun onStartActivity(intent:Intent):Instrumentation.ActivityResult? {
                if(intent.action==Intent.ACTION_VIEW && intent.data?.host=="grapsee.com") {
                    opened.set(true)
                    return Instrumentation.ActivityResult(Activity.RESULT_CANCELED,null)
                }
                return null
            }
        }
        instrumentation.addMonitor(blocker)
        try {
            ActivityScenario.launch(CalendarPreviewActivity::class.java).use {
                compose.onNodeWithContentDescription("Account & Settings").performClick()
                compose.onNodeWithText("Isolated preview",substring=true).assertExists()
                compose.onNodeWithTag("account-open-grapmail").performScrollTo().performClick()
                compose.onNodeWithText("Isolated Calendar preview",substring=false).assertExists()
                assertFalse(opened.get())
                compose.onNodeWithText("Done",substring=false).performClick()
                compose.onNodeWithTag("account-grapmail-create").performScrollTo().performClick()
                compose.onNodeWithText("Isolated Calendar preview",substring=false).assertExists()
                assertFalse(opened.get())
            }
        } finally { instrumentation.removeMonitor(blocker) }
    }

    private fun assertContains(name:String,image:ImageBitmap,expected:Long) {
        val pixels=image.toPixelMap()
        var matches=0
        for(y in 0 until pixels.height step 4) for(x in 0 until pixels.width step 4) {
            if(pixels[x,y].toArgb()==expected.toInt()) matches++
        }
        assertTrue("$name lacks expected shared surface ${expected.toString(16)}", matches>32)
    }
}
