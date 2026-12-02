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
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class ScreenshotCaptureTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val tag = "ScreenshotCapture"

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
            Log.e(tag, "no dimensions: $w x $h")
            return null
        }
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        view.draw(canvas)
        return bitmap
    }

    private fun save(bitmap: Bitmap, name: String): Boolean {
        return try {
            val dir = context.getExternalFilesDir(null) ?: context.cacheDir
            dir.mkdirs()
            val file = File(dir, name)
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            Log.i(tag, "saved $name -> ${file.absolutePath} (${file.length()} bytes)")
            true
        } catch (t: Throwable) {
            Log.e(tag, "save failed $name", t)
            false
        }
    }

    @Test
    fun captureScreens() {
        try {
            Store.setOnboarded(context, true)
            Log.i(tag, "launching DialerActivity")
            val scenario = ActivityScenario.launch(DialerActivity::class.java)
            SystemClock.sleep(3000)
            scenario.onActivity { activity ->
                val root = activity.window.decorView
                // Default page is Recents.
                capture(activity)?.let { save(it, "screenshot_recents.png") }
                val tabs = listOf("Keypad" to "screenshot_keypad.png", "People" to "screenshot_people.png", "Stars" to "screenshot_stars.png")
                tabs.forEach { (name, file) ->
                    val item = findView(root, name)
                    if (item == null) Log.w(tag, "tab not found: $name")
                    item?.performClick()
                    SystemClock.sleep(800)
                    capture(activity)?.let { save(it, file) }
                }
            }
            scenario.close()
            SystemClock.sleep(500)

            // Practice call screen (best effort)
            try {
                val intent = Intent(context, FakeCallActivity::class.java).apply {
                    putExtra("com.dotmusic.app.FAKE_NAME", "MAYA CHEN")
                    putExtra("com.dotmusic.app.FAKE_DELAY", 0L)
                    putExtra("com.dotmusic.app.FAKE_REMINDER", "")
                }
                val callScenario = ActivityScenario.launch<FakeCallActivity>(intent)
                SystemClock.sleep(3000)
                callScenario.onActivity { activity ->
                    capture(activity)?.let { save(it, "screenshot_call.png") }
                }
                callScenario.close()
            } catch (t: Throwable) {
                Log.e(tag, "call capture failed", t)
            }
        } catch (t: Throwable) {
            Log.e(tag, "capture failed", t)
        }
    }
}
