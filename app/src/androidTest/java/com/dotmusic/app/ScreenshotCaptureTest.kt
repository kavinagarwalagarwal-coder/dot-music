package com.dotmusic.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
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

    private fun capture(activity: Activity): Bitmap {
        val view = activity.window.decorView
        // Make sure layout has happened.
        var tries = 0
        while ((view.width <= 0 || view.height <= 0) && tries < 20) {
            SystemClock.sleep(100)
            tries++
        }
        val w = if (view.width > 0) view.width else view.measuredWidth
        val h = if (view.height > 0) view.height else view.measuredHeight
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        view.draw(canvas)
        return bitmap
    }

    private fun save(bitmap: Bitmap, name: String) {
        val dir = context.getExternalFilesDir(null) ?: context.cacheDir
        val file = File(dir, name)
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun waitMs(ms: Long) = SystemClock.sleep(ms)

    @Test
    fun captureScreens() {
        try {
        Store.setOnboarded(context, true)
        // DialerActivity tabs
        val scenario = ActivityScenario.launch(DialerActivity::class.java)
        waitMs(2500)
        scenario.onActivity { activity ->
            val root = activity.window.decorView
            // Default page is Recents.
            save(capture(activity), "screenshot_recents.png")
            val tabs = listOf("Keypad" to "screenshot_keypad.png", "People" to "screenshot_people.png", "Stars" to "screenshot_stars.png")
            tabs.forEach { (name, file) ->
                val item = findView(root, name)
                item?.performClick()
                save(capture(activity), file)
            }
        }
        scenario.close()
        waitMs(500)

        // Practice call screen
        val intent = Intent(context, FakeCallActivity::class.java).apply {
            putExtra("com.dotmusic.app.FAKE_NAME", "MAYA CHEN")
            putExtra("com.dotmusic.app.FAKE_DELAY", 0L)
            putExtra("com.dotmusic.app.FAKE_REMINDER", "")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val callScenario = ActivityScenario.launch<FakeCallActivity>(intent)
        waitMs(2500)
        callScenario.onActivity { activity ->
            save(capture(activity), "screenshot_call.png")
        }
        callScenario.close()
        } catch (t: Throwable) {
            android.util.Log.e("ScreenshotCapture", "capture failed", t)
        }
    }
}
