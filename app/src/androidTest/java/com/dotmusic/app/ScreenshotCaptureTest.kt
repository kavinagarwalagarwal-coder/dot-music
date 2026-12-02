package com.dotmusic.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.util.Log
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class ScreenshotCaptureTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val tag = "ScreenshotCapture"
    private val debug = StringBuilder()

    private fun findView(root: View, desc: String): View? {
        if (root.contentDescription == desc) return root
        if (root is android.view.ViewGroup) {
            for (i in 0 until root.childCount) {
                val r = findView(root.getChildAt(i), desc)
                if (r != null) return r
            }
        }
        return null
    }

    private fun capture(activity: Activity): Bitmap? {
        val view = activity.window.decorView
        var tries = 0
        while ((view.width <= 0 || view.height <= 0) && tries < 50) {
            SystemClock.sleep(100)
            tries++
        }
        val w = if (view.width > 0) view.width else view.measuredWidth
        val h = if (view.height > 0) view.height else view.measuredHeight
        if (w <= 0 || h <= 0) {
            debug.append("no dimensions $w x $h\n")
            return null
        }
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        view.draw(canvas)
        return bitmap
    }

    private fun trySave(bitmap: Bitmap, name: String, dir: File): Boolean {
        return try {
            dir.mkdirs()
            val file = File(dir, name)
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val ok = file.exists() && file.length() > 0
            debug.append("$name in ${dir.absolutePath}: ${if (ok) "OK " + file.length() + " bytes" else "FAIL"}\n")
            ok
        } catch (t: Throwable) {
            debug.append("$name in ${dir.absolutePath}: EXC ${t}\n")
            false
        }
    }

    private fun save(bitmap: Bitmap, name: String): Boolean {
        val candidates = listOf(
            File("/data/local/tmp"),
            File("/sdcard"),
            context.cacheDir,
            context.getExternalFilesDir(null)
        )
        for (dir in candidates) {
            if (dir == null) continue
            if (trySave(bitmap, name, dir)) return true
        }
        bitmap.recycle()
        return false
    }

    private fun flushDebug() {
        try {
            File("/data/local/tmp/debug.txt").writeText(debug.toString())
        } catch (t: Throwable) {
            Log.e(tag, "flush debug failed", t)
        }
    }

    @Test
    fun captureScreens() {
        var savedAny = false
        try {
            Store.setOnboarded(context, true)
            val scenario = ActivityScenario.launch(DialerActivity::class.java)
            SystemClock.sleep(3000)
            scenario.onActivity { activity ->
                capture(activity)?.let { if (save(it, "screenshot_recents.png")) savedAny = true }
                val tabs = listOf("Keypad" to "screenshot_keypad.png", "People" to "screenshot_people.png", "Stars" to "screenshot_stars.png")
                tabs.forEach { (name, file) ->
                    val item = findView(activity.window.decorView, name)
                    item?.performClick()
                    SystemClock.sleep(800)
                    capture(activity)?.let { if (save(it, file)) savedAny = true }
                }
            }
            scenario.close()
            SystemClock.sleep(500)

            try {
                val intent = Intent(context, FakeCallActivity::class.java).apply {
                    putExtra("com.dotmusic.app.FAKE_NAME", "MAYA CHEN")
                    putExtra("com.dotmusic.app.FAKE_DELAY", 0L)
                    putExtra("com.dotmusic.app.FAKE_REMINDER", "")
                }
                val callScenario = ActivityScenario.launch<FakeCallActivity>(intent)
                SystemClock.sleep(3000)
                callScenario.onActivity { activity ->
                    capture(activity)?.let { if (save(it, "screenshot_call.png")) savedAny = true }
                }
                callScenario.close()
            } catch (t: Throwable) {
                debug.append("call exc: $t\n")
            }
        } catch (t: Throwable) {
            debug.append("top exc: $t\n")
        }
        flushDebug()
        assertTrue("no screenshots saved; debug:\n$debug", savedAny)
    }
}
