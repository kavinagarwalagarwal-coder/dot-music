package com.dotmusic.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Video calls, in the app. The Call project (github.com/joincalldotco/Call) is a web product whose
 * media flows through a mediasoup SFU, so this screen hosts its page in the WebView — the same
 * Chromium WebRTC stack, in a Dot window — and hands the page the camera and the microphone through
 * Android's runtime permissions.
 */
class VideoCallActivity : Activity() {
    private lateinit var web: WebView
    private var pending: PermissionRequest? = null
    private var pendingVideo = false
    private var pendingAudio = false

    private fun dp(v: Float) = Glass.px(this, v)
    private fun granted(permission: String) =
        checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private val address: String get() = intent?.getStringExtra(EXTRA_URL).orEmpty()
    private val who: String get() = intent?.getStringExtra(EXTRA_NAME).orEmpty()
    private val digits: String get() = intent?.getStringExtra(EXTRA_NUMBER).orEmpty()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Glass.BG
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        setContentView(buildUi())
        load(address)
    }

    private fun buildUi(): View {
        val root = FrameLayout(this)
        web = WebView(this).apply {
            setBackgroundColor(Glass.BG)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                javaScriptCanOpenWindowsAutomatically = true
                allowFileAccess = false
                allowContentAccess = false
                loadWithOverviewMode = true
                useWideViewPort = true
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                // Every link of the call stays in this window; a call is not a browser tab.
                override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest) = false
            }
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) {
                    // The page asks with a list of resource names, not a bitmask.
                    val asked = request.resources
                    val video = asked.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                    val audio = asked.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                    if (!video && !audio) {
                        request.deny()
                        return
                    }
                    pending?.deny()
                    pending = request
                    pendingVideo = video
                    pendingAudio = audio
                    val missing = ArrayList<String>()
                    if (video && !granted(Manifest.permission.CAMERA)) {
                        missing += Manifest.permission.CAMERA
                    }
                    if (audio && !granted(Manifest.permission.RECORD_AUDIO)) {
                        missing += Manifest.permission.RECORD_AUDIO
                    }
                    if (missing.isEmpty()) allow(request, video, audio) else requestPermissions(missing.toTypedArray(), REQ_MEDIA)
                }

                override fun onPermissionRequestCanceled(request: PermissionRequest) {
                    if (pending === request) pending = null
                }
            }
        }
        root.addView(web, FrameLayout.LayoutParams(-1, -1))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Glass.panel(this@VideoCallActivity, 999f)
            setPadding(dp(16f), 0, dp(6f), 0)
            isClickable = true
        }
        // Who this call is for, and which meeting it is, so the address is never a blank room
        // and the screen says where it is about to go before the camera comes on.
        val label = listOf(who, digits).filter { it.isNotBlank() }.joinToString(" · ")
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(Glass.text(this, label.ifBlank { getString(R.string.video_call_title) }, 13f, Glass.INK).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val host = runCatching { Uri.parse(address).host }.getOrNull()?.removePrefix("www.")
        if (!host.isNullOrBlank()) titles.addView(Glass.label(this, host))
        bar.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(TextView(this).apply {
            text = "✕"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Glass.INK)
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.video_close)
            Motion.press(this, 0.92f)
            setOnClickListener { Glass.tap(this); finish() }
        }, LinearLayout.LayoutParams(dp(38f), dp(38f)))
        root.addView(bar, FrameLayout.LayoutParams(-2, dp(46f), Gravity.TOP or Gravity.END))

        root.setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION")
            val cutout = if (Build.VERSION.SDK_INT >= 28) insets.displayCutout?.safeInsetTop ?: 0 else 0
            @Suppress("DEPRECATION")
            val top = maxOf(insets.systemWindowInsetTop, cutout)
            (bar.layoutParams as FrameLayout.LayoutParams).apply {
                topMargin = top + dp(10f)
                rightMargin = dp(12f)
            }
            bar.requestLayout()
            insets
        }
        return root
    }

    private fun load(url: String) {
        if (url.isBlank()) {
            Toast.makeText(this, R.string.video_uses_whatsapp, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        web.loadUrl(url)
    }

    /** Grant only what the page asked for and the phone actually allowed. */
    private fun allow(request: PermissionRequest, video: Boolean, audio: Boolean) {
        val allowed = ArrayList<String>()
        if (video && granted(Manifest.permission.CAMERA)) allowed.add(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
        if (audio && granted(Manifest.permission.RECORD_AUDIO)) allowed.add(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
        if (allowed.isEmpty()) {
            request.deny()
            Toast.makeText(this, R.string.video_need_permissions, Toast.LENGTH_LONG).show()
        } else {
            request.grant(allowed.toTypedArray())
        }
        pending = null
    }

    @Deprecated("Platform permission result callback is sufficient here.")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_MEDIA) return
        val request = pending ?: return
        allow(request, pendingVideo, pendingAudio)
    }

    @Deprecated("A video call has somewhere to go back to in the page.")
    override fun onBackPressed() {
        if (this::web.isInitialized && web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        pending?.deny()
        pending = null
        if (this::web.isInitialized) {
            web.loadUrl("about:blank")
            web.destroy()
        }
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_URL = "com.dotmusic.app.VIDEO_URL"
        private const val EXTRA_NAME = "com.dotmusic.app.VIDEO_NAME"
        private const val EXTRA_NUMBER = "com.dotmusic.app.VIDEO_NUMBER"
        private const val REQ_MEDIA = 47

        fun intent(context: Context, url: String, name: String, number: String) =
            Intent(context, VideoCallActivity::class.java).apply {
                putExtra(EXTRA_URL, withContact(url, name, number))
                putExtra(EXTRA_NAME, name)
                putExtra(EXTRA_NUMBER, clean(number))
            }

        private fun clean(number: String) = number.trim().filter { it.isDigit() || it == '+' }

        /**
         * The configured address carrying the contact: `?name=` and `?number=` are appended to it,
         * so every person gets a different address. A Call page only has a room once its server has
         * made one, so these label the call rather than mint room for the other side.
         */
        private fun withContact(url: String, name: String, number: String): String {
            if (!url.startsWith("http://") && !url.startsWith("https://")) return url
            val builder = runCatching { Uri.parse(url).buildUpon() }.getOrNull() ?: return url
            if (name.isNotBlank()) builder.appendQueryParameter("name", name.trim())
            val digits = clean(number)
            if (digits.isNotBlank()) builder.appendQueryParameter("number", digits)
            return builder.build().toString()
        }
    }
}
