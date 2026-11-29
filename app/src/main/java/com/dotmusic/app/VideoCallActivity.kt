package com.dotmusic.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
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
    private var pendingMask = 0L

    private fun dp(v: Float) = Glass.px(this, v)
    private fun granted(permission: String) =
        checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private val address: String get() = intent?.getStringExtra(EXTRA_URL).orEmpty()
    private val who: String get() = intent?.getStringExtra(EXTRA_NAME).orEmpty()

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
                    val media = request.resources and MEDIA
                    if (media == 0L) {
                        request.deny()
                        return
                    }
                    pending?.deny()
                    pending = request
                    pendingMask = media
                    val missing = ArrayList<String>()
                    if (media and PermissionRequest.RESOURCE_VIDEO_CAPTURE != 0L &&
                        !granted(Manifest.permission.CAMERA)
                    ) {
                        missing += Manifest.permission.CAMERA
                    }
                    if (media and PermissionRequest.RESOURCE_AUDIO_CAPTURE != 0L &&
                        !granted(Manifest.permission.RECORD_AUDIO)
                    ) {
                        missing += Manifest.permission.RECORD_AUDIO
                    }
                    if (missing.isEmpty()) allow(request, media) else requestPermissions(missing.toTypedArray(), REQ_MEDIA)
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
        bar.addView(Glass.text(this, who.ifBlank { getString(R.string.video_call_title) }, 13f, Glass.INK).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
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
        root.addView(bar, FrameLayout.LayoutParams(-2, dp(40f), Gravity.TOP or Gravity.END))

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
    private fun allow(request: PermissionRequest, mask: Long) {
        var allowed = 0L
        if (mask and PermissionRequest.RESOURCE_VIDEO_CAPTURE != 0L && granted(Manifest.permission.CAMERA)) {
            allowed = allowed or PermissionRequest.RESOURCE_VIDEO_CAPTURE
        }
        if (mask and PermissionRequest.RESOURCE_AUDIO_CAPTURE != 0L && granted(Manifest.permission.RECORD_AUDIO)) {
            allowed = allowed or PermissionRequest.RESOURCE_AUDIO_CAPTURE
        }
        if (allowed == 0L) {
            request.deny()
            Toast.makeText(this, R.string.video_need_permissions, Toast.LENGTH_LONG).show()
        } else {
            request.grant(allowed)
        }
        pending = null
    }

    @Deprecated("Platform permission result callback is sufficient here.")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_MEDIA) return
        val request = pending ?: return
        allow(request, pendingMask)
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
        private const val REQ_MEDIA = 47

        private val MEDIA =
            PermissionRequest.RESOURCE_VIDEO_CAPTURE or PermissionRequest.RESOURCE_AUDIO_CAPTURE

        fun intent(context: Context, url: String, name: String) =
            Intent(context, VideoCallActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_NAME, name)
            }
    }
}
