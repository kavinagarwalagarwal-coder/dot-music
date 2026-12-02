package com.dotmusic.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Dot Phone: keypad, recents, contacts and stars, in the app's liquid-glass and dot-matrix look.
 * Every contact can be given a photo of your own, which becomes the spinning dot record on the
 * call screen.
 */
class DialerActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var content: LinearLayout
    private lateinit var pages: FrameLayout
    private lateinit var keypadPage: View
    private lateinit var recentsPage: View
    private lateinit var contactsPage: View
    private lateinit var starsPage: View
    private lateinit var display: TextView
    private lateinit var matched: TextView
    private lateinit var avatar: ImageView
    private lateinit var callButton: TextView
    private lateinit var defaultBanner: LinearLayout
    private lateinit var recentsList: LinearLayout
    private lateinit var contactsList: LinearLayout
    private lateinit var starsGrid: LinearLayout
    private lateinit var search: EditText
    private lateinit var badge: TextView
    private lateinit var pageTitle: TextView
    private lateinit var aura: AuraBackdrop
    private lateinit var dock: LinearLayout
    private lateinit var dockHolder: FrameLayout
    private val dockItems = ArrayList<LinearLayout>()
    private val dockIcons = ArrayList<ImageView>()
    private val dockLabels = ArrayList<TextView>()

    private val number = StringBuilder()
    private var page = PAGE_NONE
    private var lastBadge = -1
    private var groups: List<ContactGroup>? = null
    private var recents: List<Contacts.Recent>? = null
    private var nameToken = 0
    private var pendingCall: String? = null
    private var sheet: View? = null
    private var noteField: EditText? = null
    private var noteKey: String? = null
    private var noteTask: Runnable? = null
    private var pickingFor: ContactGroup? = null
    private var activeMatch: ContactGroup? = null
    private var searchToken = 0
    private var bottomInset = 0
    private var logFilter = 0
    private var peopleGrid = false
    private val filterViews = ArrayList<TextView>()
    private lateinit var saveContact: TextView
    private lateinit var clearMissed: TextView
    private lateinit var letterRail: LinearLayout
    private lateinit var contactsScroll: ScrollView
    private lateinit var dupeChip: TextView
    private val letterAnchors = LinkedHashMap<Char, View>()
    private val numberHistory = ArrayList<Pair<TextView, String>>()
    private var lookingUp = false
    private var dupesOnly = false
    private val systemPhotos = android.util.LruCache<String, Bitmap>(48)

    private val density get() = resources.displayMetrics.density
    private fun dp(v: Float) = Glass.px(this, v)
    private fun enabled(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        logFilter = Store.logFilter(this)
        peopleGrid = Store.peopleGrid(this)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Glass.BG
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        setContentView(buildUi())
        readIntent(intent)
        showPage(if (number.isEmpty()) PAGE_RECENTS else PAGE_KEYPAD)
        if (!Store.onboarded(this)) {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }
        if (Store.missedNotifications(this)) MissedCalls.start(this)
        updateBadge()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        Glass.tapListener = { view -> if (::aura.isInitialized) aura.matrix.rippleFrom(view) }
        MissedCalls.appVisible = true
        if (::defaultBanner.isInitialized) {
            updateDefaultBanner()
            refreshCurrentPage()
        }
        updateBadge()
        if (MissedCalls.countNow > 0) MissedCalls.opened(this)
    }

    override fun onPause() {
        super.onPause()
        Glass.tapListener = null
        persistNote()
    }

    override fun onStop() {
        super.onStop()
        MissedCalls.appVisible = false
    }

    /**
     * Every touch is handed to the dot grid before the views see it, so the dots follow the finger
     * across keys, rows and the dock alike.
     */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (::aura.isInitialized) aura.matrix.track(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onDestroy() {
        super.onDestroy()
        MissedCalls.stop(this)
    }

    override fun onBackPressed() {
        when {
            sheet != null -> closeSheet()
            page != PAGE_RECENTS -> showPage(PAGE_RECENTS)
            else -> super.onBackPressed()
        }
    }

    private fun readIntent(intent: Intent?) {
        val raw = intent?.data?.schemeSpecificPart ?: return
        if (raw.isBlank()) return
        number.setLength(0)
        number.append(raw)
        refreshNumber()
        // A dial link opens straight on the number, whatever page the app was left on.
        if (::pages.isInitialized && page != PAGE_KEYPAD) showPage(PAGE_KEYPAD)
    }

    // ---------------------------------------------------------------- scaffolding

    private fun buildUi(): View {
        root = FrameLayout(this)
        aura = AuraBackdrop(this)
        root.addView(aura, FrameLayout.LayoutParams(-1, -1))
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(content, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, insets ->
            // The window is edge to edge, so the page starts under the status bar unless its
            // height is taken from the bars themselves.
            val top = ScreenEdges.top(insets)
            val bottom = ScreenEdges.bottom(insets)
            bottomInset = bottom
            content.setPadding(dp(18f), top + dp(12f), dp(18f), bottom + dp(4f))
            if (::dockHolder.isInitialized) dockHolder.setPadding(0, 0, 0, bottom + dp(12f))
            clearDock()
            insets
        }

        content.addView(header(), LinearLayout.LayoutParams(-1, -2))

        keypadPage = buildKeypad()
        recentsPage = buildRecentsPage()
        contactsPage = buildContactsPage()
        starsPage = buildListPage { starsGrid = it }
        pages = FrameLayout(this)
        pages.addView(keypadPage, FrameLayout.LayoutParams(-1, -1))
        pages.addView(recentsPage, FrameLayout.LayoutParams(-1, -1))
        pages.addView(contactsPage, FrameLayout.LayoutParams(-1, -1))
        pages.addView(starsPage, FrameLayout.LayoutParams(-1, -1))
        content.addView(pages, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12f) })
        buildRail()
        buildDock()
        clearDock()
        return root
    }

    /**
     * The dock floats over the page instead of eating into it, so nothing above it is shortened. The
     * keypad keeps every pixel the page has minus the bar's own footprint — the flexible spacer that
     * used to sit above the sheet is gone, which is where the keys' extra height comes from.
     */
    private fun clearDock() {
        if (!::keypadPage.isInitialized) return
        // The dock floats over the page, so the lists stop clear of it instead of running under it.
        val gap = bottomInset + dp(76f)
        keypadPage.setPadding(0, 0, 0, gap)
        recentsPage.setPadding(0, 0, 0, gap)
        contactsPage.setPadding(0, 0, 0, gap)
        starsPage.setPadding(0, 0, 0, gap)
    }

    /**
     * Navigation lives at the bottom, the way the reference does it: one filled pill naming the
     * page you are on, a quiet circle for each of the others, floating over the list. Nothing sits
     * between the title and the content.
     */
    /**
     * The bar is one capsule of glass: the backdrop behind it goes through a lens shader, so the
     * grid bends and splits into colour at the rim and moves as the page behind it animates, with
     * the shader's own edge lighting sitting on top.
     */
    private fun buildDock() {
        dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(6f), 0, dp(6f), 0)
        }
        dock.addView(dockItem(PAGE_KEYPAD, R.drawable.ic_dialpad, getString(R.string.tab_keypad)), dockSlot())
        dock.addView(dockItem(PAGE_RECENTS, R.drawable.ic_call_line, getString(R.string.tab_recents)), dockSlot())
        dock.addView(dockItem(PAGE_CONTACTS, R.drawable.ic_people, getString(R.string.tab_people)), dockSlot())
        dock.addView(dockItem(PAGE_STARS, R.drawable.ic_star_outline, getString(R.string.tab_stars)), dockSlot())
        dock.addView(dockLink(R.drawable.ic_settings, getString(R.string.settings_title)) {
            startActivity(Intent(this@DialerActivity, SettingsActivity::class.java))
        }, dockSlot())
        // The bar is glass: the backdrop is refracted behind it, and a lit surface sits on top of
        // the refraction so the capsule is visible even over the near-black page
        // (see LiquidGlassView.kt).
        val backdrop = GlassBackdropView(this).apply {
            source = aura
            reachDp = 20f
            bendDp = 22f
            rimDp = 2f
            dispersion = 0.09f
            gain = 2.4f
            softnessDp = 0f
        }
        val sheen = GlassSheen(this)
        val shell = FrameLayout(this).apply {
            addView(backdrop, FrameLayout.LayoutParams(-1, -1))
            addView(sheen, FrameLayout.LayoutParams(-1, -1))
            addView(dock, FrameLayout.LayoutParams(-2, -1, Gravity.CENTER))
            // Before Android 13 there is no shader to refract with, so the bar keeps the plain
            // capsule it always had instead of losing its surface entirely.
            if (!backdrop.live) {
                background = Glass.card(this@DialerActivity, 999f, Color.argb(200, 14, 14, 16))
            }
        }
        dockHolder = FrameLayout(this).apply {
            setPadding(0, 0, 0, bottomInset + dp(12f))
            addView(shell, FrameLayout.LayoutParams(-2, dp(52f), Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM))
        }
        root.addView(dockHolder, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        updateDock(PAGE_RECENTS, false)
        Motion.enter(dockHolder, 160, 20f)
    }

    private fun dockSlot() = LinearLayout.LayoutParams(-2, dp(46f)).apply {
        setMargins(dp(2f), 0, dp(2f), 0)
    }

    /** A dock item that leaves for another screen instead of switching page, so the page indexes
     * stay as they are and nothing else has to change. */
    private fun dockLink(icon: Int, name: String, onClick: () -> Unit): LinearLayout {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = name
            background = Glass.row(this@DialerActivity)
            setPadding(dp(13f), 0, dp(13f), 0)
            Motion.press(this, 0.94f)
            setOnClickListener { Glass.tap(this); onClick() }
        }
        item.addView(ImageView(this).apply {
            setImageResource(icon)
            setColorFilter(Glass.MUTED)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(dp(22f), dp(22f)))
        return item
    }

    private fun dockItem(index: Int, icon: Int, name: String): LinearLayout {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = name
            Motion.press(this, 0.94f)
            setOnClickListener {
                Glass.tap(this)
                if (page != index) showPage(index)
            }
        }
        val glyph = ImageView(this).apply {
            setImageResource(icon)
            setColorFilter(Glass.MUTED)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        item.addView(glyph, LinearLayout.LayoutParams(dp(22f), dp(22f)))
        val text = TextView(this).apply {
            text = name
            textSize = 13f
            typeface = Glass.medium(this@DialerActivity)
            setTextColor(Glass.INK)
            maxLines = 1
            setPadding(dp(8f), 0, 0, 0)
            visibility = View.GONE
        }
        item.addView(text)
        dockItems += item
        dockIcons += glyph
        dockLabels += text
        return item
    }

    /** The page you are on grows into a named pill; the rest fall back to a plain circle. */
    private fun updateDock(index: Int, animate: Boolean = true) {
        if (!::dock.isInitialized) return
        dockItems.forEachIndexed { i, item ->
            val on = i == index
            // The tab you are on is its own drop of glass, raised a touch above the bar: a hairline
            // bubble with nothing painted inside it, so the refraction shows through. The rest are
            // quiet circles sitting inside the bar's capsule.
            item.background = if (on) Glass.bubble(this) else Glass.row(this)
            val side = dp(if (on) 18f else 13f)
            item.setPadding(side, 0, side, 0)
            dockIcons[i].setColorFilter(if (on) Glass.INK else Glass.MUTED)
            val text = dockLabels[i]
            text.visibility = if (on) View.VISIBLE else View.GONE
            item.animate().cancel()
            val raised = if (on) -dp(2f).toFloat() else 0f
            if (!animate) {
                text.alpha = 1f
                item.scaleX = 1f
                item.scaleY = 1f
                item.translationY = raised
                return@forEachIndexed
            }
            if (on) {
                text.alpha = 0f
                text.animate().alpha(1f).setDuration(200).start()
                item.scaleX = 0.94f
                item.scaleY = 0.94f
                item.animate().scaleX(1f).scaleY(1f).translationY(raised)
                    .setDuration(240).setInterpolator(Motion.spring).start()
            } else {
                item.animate().translationY(0f).setDuration(220).setInterpolator(Motion.out).start()
            }
        }
    }

    private fun header(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        val title = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        title.addView(Glass.text(this, "DOT", 9f, Glass.RED, dot = true, spacing = 0.22f).apply {
            setPadding(dp(2f), 0, 0, dp(4f))
        })
        pageTitle = Glass.display(this, getString(R.string.tab_recents), 32f)
        // Holding the title says what is running, and keeps the update check one hold away.
        pageTitle.setOnLongClickListener { showAbout(); true }
        title.addView(pageTitle)
        row.addView(title, LinearLayout.LayoutParams(0, -2, 1f))

        val right = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        badge = TextView(this).apply {
            text = ""
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Glass.ON_RED)
            background = Glass.fill(this@DialerActivity, Glass.RED, 999f)
            minWidth = dp(22f)
            setPadding(dp(5f), 0, dp(5f), 0)
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.missed_title)
            Motion.press(this, 0.88f)
            setOnClickListener { Glass.tap(this); missedAction() }
        }
        // A count grows sideways instead of being squeezed into a fixed circle, and the container
        // wraps it — a zero-width slot used to clip the badge out of the header entirely.
        right.addView(badge, LinearLayout.LayoutParams(-2, dp(22f)).apply {
            setMargins(dp(6f), 0, 0, dp(10f))
        })
        // The count sits a little clear of the top of the header as well, so the status bar,
        // a cutout or the row's own edge can never clip the red pill.
        row.addView(right, LinearLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.BOTTOM
            topMargin = dp(6f)
        })
        return row
    }

    private fun showPage(index: Int) {
        val changed = page != index
        page = index
        val titles = arrayOf(
            R.string.tab_keypad, R.string.tab_recents, R.string.tab_people, R.string.tab_stars
        )
        if (::pageTitle.isInitialized) {
            val next = getString(titles[index])
            if (pageTitle.text.toString() != next) {
                pageTitle.animate().cancel()
                pageTitle.animate().alpha(0f).setDuration(80).withEndAction {
                    pageTitle.text = next
                    pageTitle.alpha = 0f
                    pageTitle.translationY = dp(6f).toFloat()
                    pageTitle.animate().alpha(1f).translationY(0f)
                        .setDuration(220).setInterpolator(Motion.out).start()
                }.start()
            }
        }
        val all = listOf(keypadPage, recentsPage, contactsPage, starsPage)
        all.forEachIndexed { i, view -> view.visibility = if (i == index) View.VISIBLE else View.GONE }
        updateDock(index)
        if (::letterRail.isInitialized) {
            val typing = ::search.isInitialized && !search.text.isNullOrEmpty()
            letterRail.visibility =
                if (index == PAGE_CONTACTS && !peopleGrid && !typing) View.VISIBLE else View.GONE
        }
        val target = all[index]
        target.animate().cancel()
        if (changed) {
            target.alpha = 0f
            target.translationY = dp(10f).toFloat()
            target.animate().alpha(1f).translationY(0f)
                .setDuration(220).setInterpolator(Motion.out).start()
        } else {
            target.alpha = 1f
            target.translationY = 0f
        }
        refreshCurrentPage()
    }

    private fun refreshCurrentPage() = when (page) {
        PAGE_RECENTS -> fillRecents()
        PAGE_CONTACTS -> fillPeople(search.text.toString())
        PAGE_STARS -> fillStars()
        else -> Unit
    }

    // ---------------------------------------------------------------- keypad

    private fun buildKeypad(): View {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Glass.card(this@DialerActivity, 20f)
            setPadding(dp(14f), dp(6f), dp(8f), dp(6f))
        }
        avatar = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
        }
        card.addView(avatar, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { rightMargin = dp(12f) })

        val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
        display = Glass.text(this, getString(R.string.enter_number), 30f, Glass.DIM)
        display.typeface = Glass.light(this)
        display.maxLines = 1
        display.ellipsize = TextUtils.TruncateAt.START
        display.contentDescription = getString(R.string.phone_number)
        // Holding the number is how a copied number gets onto the keypad.
        display.setOnLongClickListener { pasteNumber() }
        matched = Glass.text(this, "", 10f, Glass.RED, dot = true, spacing = 0.12f)
        matched.maxLines = 1
        matched.ellipsize = TextUtils.TruncateAt.END
        stack.addView(display)
        stack.addView(matched, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2f) })
        card.addView(stack, LinearLayout.LayoutParams(0, -2, 1f))

        val erase = TextView(this).apply {
            text = "⌫"
            textSize = 21f
            gravity = Gravity.CENTER
            setTextColor(Glass.MUTED)
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.delete_digit)
            Motion.press(this, 0.9f)
            setOnClickListener {
                if (number.isNotEmpty()) {
                    Glass.tap(this)
                    Glass.buzz(this)
                    number.deleteCharAt(number.lastIndex)
                    refreshNumber()
                }
            }
            setOnLongClickListener {
                number.setLength(0)
                refreshNumber()
                true
            }
        }
        card.addView(erase, LinearLayout.LayoutParams(dp(48f), dp(48f)))
        page.addView(card, LinearLayout.LayoutParams(-1, dp(78f)))

        saveContact = Glass.text(this, getString(R.string.save_contact), 13f, Glass.MUTED, medium = true).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            background = Glass.panel(this@DialerActivity, 999f)
            setPadding(dp(16f), 0, dp(16f), 0)
            Motion.press(this, 0.96f)
            setOnClickListener {
                Glass.tap(this)
                val typed = number.toString()
                if (typed.isNotEmpty()) saveAsContact(typed)
            }
        }
        page.addView(saveContact, LinearLayout.LayoutParams(-2, dp(34f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(8f)
        })

        defaultBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Glass.card(this@DialerActivity, 16f)
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.make_default)
            Motion.press(this, 0.97f)
            setOnClickListener { Glass.tap(this); requestDialerRole() }
            setPadding(dp(12f), 0, dp(12f), 0)
        }
        defaultBanner.addView(Glass.section(this, getString(R.string.make_default), Glass.RED))
        page.addView(defaultBanner, LinearLayout.LayoutParams(-1, dp(40f)).apply { topMargin = dp(12f) })

        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Glass.sheet(this@DialerActivity, 28f)
            setPadding(dp(10f), dp(8f), dp(10f), dp(12f))
        }
        sheet.addView(Glass.grabber(this), LinearLayout.LayoutParams(dp(36f), dp(4f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(10f)
        })

        val keypad = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val keys = listOf(
            listOf("1" to "", "2" to "ABC", "3" to "DEF"),
            listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
            listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
            listOf("*" to "", "0" to "+", "#" to "")
        )
        keys.forEach { rowKeys ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowKeys.forEach { (digit, letters) ->
                row.addView(key(digit, letters),
                    LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(3f), dp(3f), dp(3f), dp(3f)) })
            }
            keypad.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        sheet.addView(keypad, LinearLayout.LayoutParams(-1, 0, 1f))

        callButton = TextView(this).apply {
            text = getString(R.string.call)
            typeface = Glass.medium(this@DialerActivity)
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Glass.ON_RED)
            background = Glass.fill(this@DialerActivity, Glass.RED, 27f)
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.call)
            Motion.press(this, 0.97f)
            setOnClickListener { Glass.tap(this); dial(number.toString()) }
        }
        sheet.addView(callButton, LinearLayout.LayoutParams(-1, dp(54f)).apply { topMargin = dp(8f) })
        page.addView(sheet, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12f) })
        return page
    }

    private fun key(digit: String, letters: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = Glass.key(this@DialerActivity, 22f)
        isClickable = true
        isFocusable = true
        Motion.press(this, 0.94f)
        // Every number in the app is set in the dot face, so a key reads as part of the same grid
        // of dots the screen sits on.
        addView(Glass.text(this@DialerActivity, digit, 30f, Glass.INK, dot = true, spacing = 0.02f).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
        })
        if (letters.isNotEmpty()) addView(Glass.text(this@DialerActivity, letters, 9.5f, Glass.MUTED, dot = true, spacing = 0.1f).apply {
            gravity = Gravity.CENTER
        })
        if (digit == "1") addView(Glass.text(this@DialerActivity, "VM", 9.5f, Glass.MUTED, dot = true, spacing = 0.1f).apply {
            gravity = Gravity.CENTER
        })
        setOnClickListener {
            tap(this, digit)
        }
        if (digit == "1") setOnLongClickListener {
            Glass.tap(this)
            val sd = Store.speedDial(this@DialerActivity)
            val voicemail = Store.voicemail(this@DialerActivity)
            when {
                sd != null -> {
                    DotToast.show(this@DialerActivity, getString(R.string.speed_dial))
                    dialTarget(sd)
                }
                voicemail != null -> dialTarget(voicemail)
                else -> dialTarget("1")
            }
            true
        }
        if (digit == "0") setOnLongClickListener { tap(this, "+"); true }
        // 2–9 are quiet quick-dial slots: holding one calls what is pinned there, and asks for a
        // number when nothing is. A tap stays an ordinary digit.
        if (digit.length == 1 && digit[0] in '2'..'9') {
            setOnLongClickListener {
                Glass.tap(this)
                quickDial(digit)
                true
            }
        }
    }

    /** A keypad key: the press ripple, and the buzz the vibration setting is for. */
    private fun tap(key: View, digit: String) {
        Glass.tap(key)
        Glass.buzz(key)
        number.append(digit)
        refreshNumber()
    }

    private fun refreshNumber() {
        val text = number.toString()
        display.text = if (text.isEmpty()) getString(R.string.enter_number) else text
        display.setTextColor(if (text.isEmpty()) Glass.DIM else Glass.INK)
        display.typeface = if (text.isEmpty()) Glass.light(this) else Glass.doto(this)
        callButton.alpha = if (text.isEmpty()) 0.5f else 1f
        activeMatch = null
        showMatched("")
        avatar.visibility = View.GONE
        // The save row waits for the lookup to settle, so it never flashes past a match.
        lookingUp = text.filter { it.isDigit() }.length >= 3
        syncNewContact()
        if (text.isNotEmpty()) lookupName(text)
    }

    /** Offers a new contact only once a lookup has finished and nothing matched. */
    private fun syncNewContact() {
        if (!::saveContact.isInitialized) return
        val digits = number.filter { it.isDigit() }
        val show = !lookingUp && activeMatch == null && digits.length >= 3 && sheet == null
        saveContact.visibility = if (show) View.VISIBLE else View.GONE
    }

    /** Hands the typed number to the address book, instead of asking for it to be typed again. */
    private fun saveAsContact(typed: String) {
        val insert = Intent(ContactsContract.Intents.Insert.ACTION).apply {
            type = ContactsContract.RawContacts.CONTENT_TYPE
            putExtra(ContactsContract.Intents.Insert.PHONE, typed)
        }
        runCatching { startActivity(insert) }
            .onFailure { DotToast.show(this, getString(R.string.save_contact_failed)) }
    }

    /** Long-pressing the number puts whatever was copied onto the keypad. */
    private fun pasteNumber(): Boolean {
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return false
        val clip = clipboard.primaryClip ?: return false
        if (clip.itemCount <= 0) return false
        val copied = clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
        val cleaned = copied.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (cleaned.isEmpty()) return false
        number.setLength(0)
        number.append(cleaned)
        refreshNumber()
        showPage(PAGE_KEYPAD)
        Glass.tap(display)
        return true
    }

    /** The matched name eases in under the number instead of blinking into place. */
    private fun showMatched(label: String) {
        if (matched.text.toString() == label) return
        matched.text = label
        if (label.isEmpty()) return
        matched.animate().cancel()
        matched.alpha = 0f
        matched.translationY = dp(4f).toFloat()
        matched.animate().alpha(1f).translationY(0f)
            .setDuration(200).setInterpolator(Motion.out).start()
    }

    private fun lookupName(text: String) {
        val token = ++searchToken
        val digitsOnly = text.filter { it.isDigit() }
        if (digitsOnly.length >= 2 && digitsOnly.length <= 10 && digitsOnly == text) {
            t9Search(text, token)
        } else if (digitsOnly.isNotEmpty()) {
            fallbackNumberLookup(text, token)
        } else {
            lookingUp = false
            syncNewContact()
        }
    }

    private fun showTypedAvatar(key: String) {
        val bitmap = ContactPhotos.avatar(this, key, dp(44f), Store.whiteDots(this)) ?: return
        avatar.setImageBitmap(bitmap)
        avatar.visibility = View.VISIBLE
    }

    private fun t9Of(name: String): String {
        val map = mapOf(
            'A' to '2', 'B' to '2', 'C' to '2',
            'D' to '3', 'E' to '3', 'F' to '3',
            'G' to '4', 'H' to '4', 'I' to '4',
            'J' to '5', 'K' to '5', 'L' to '5',
            'M' to '6', 'N' to '6', 'O' to '6',
            'P' to '7', 'Q' to '7', 'R' to '7', 'S' to '7',
            'T' to '8', 'U' to '8', 'V' to '8',
            'W' to '9', 'X' to '9', 'Y' to '9', 'Z' to '9'
        )
        return name.uppercase().map { c -> map[c] ?: "" }.joinToString("")
    }

    private fun t9Search(text: String, token: Int) {
        if (groups != null) { t9Match(text, token); return }
        Thread {
            val found = Contacts.contacts(this)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (searchToken != token) return@runOnUiThread
                groups = found
                t9Match(text, token)
            }
        }.start()
    }

    private fun t9Match(text: String, token: Int) {
        if (searchToken != token || isFinishing) return
        val match = groups?.asSequence()
            ?.map { group -> group to t9Of(group.name) }
            ?.firstOrNull { (_, nameT9) -> nameT9.startsWith(text) }
        if (match != null) {
            activeMatch = match.first
            showMatched(match.first.name.uppercase())
            showTypedAvatar(match.first.key)
        } else {
            activeMatch = null
            showMatched("")
            avatar.visibility = View.GONE
        }
        lookingUp = false
        syncNewContact()
    }

    private fun fallbackNumberLookup(text: String, token: Int) {
        val ftoken = token
        Thread {
            val found = Contacts.nameFor(this, text)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (searchToken != ftoken) return@runOnUiThread
                if (found != null) {
                    showMatched(found.uppercase())
                    showTypedAvatar(Store.key(text))
                }
                lookingUp = false
                syncNewContact()
            }
        }.start()
    }

    // ---------------------------------------------------------------- lists

    private fun buildListPage(assign: (LinearLayout) -> Unit): View {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        assign(list)
        scroll.addView(list, FrameLayout.LayoutParams(-1, -2))
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return page
    }

    /**
     * Recents with a quiet filter row above them: everything, or just the calls you missed, took or
     * made. The choice is remembered, so the list opens the way you left it.
     */
    private fun buildRecentsPage(): View {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val labels = listOf(
            R.string.filter_all, R.string.filter_missed, R.string.filter_incoming, R.string.filter_outgoing
        )
        labels.forEachIndexed { i, res ->
            val chip = TextView(this).apply {
                text = getString(res)
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(14f), 0, dp(14f), 0)
                isClickable = true
                isFocusable = true
                Motion.press(this, 0.95f)
                setOnClickListener {
                    if (logFilter == i) return@setOnClickListener
                    Glass.tap(this)
                    logFilter = i
                    Store.setLogFilter(this@DialerActivity, i)
                    paintFilters()
                    fillRecents()
                }
            }
            filterViews += chip
            bar.addView(chip, LinearLayout.LayoutParams(-2, dp(34f)).apply {
                setMargins(if (i == 0) 0 else dp(6f), 0, 0, 0)
            })
        }
        // Clearing the missed calls belongs where they are listed, not only in the notification.
        clearMissed = Glass.text(this, getString(R.string.clear_missed), 12f, Glass.MUTED, medium = true).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
            background = Glass.panel(this@DialerActivity, 999f)
            setPadding(dp(14f), 0, dp(14f), 0)
            isClickable = true
            isFocusable = true
            Motion.press(this, 0.95f)
            setOnClickListener {
                Glass.tap(this)
                MissedCalls.clear(this@DialerActivity)
                updateBadge()
                paintFilters()
                fillRecents()
            }
        }
        bar.addView(clearMissed, LinearLayout.LayoutParams(-2, dp(34f)).apply { leftMargin = dp(10f) })
        paintFilters()
        page.addView(bar, LinearLayout.LayoutParams(-1, -2))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
        }
        recentsList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(recentsList, FrameLayout.LayoutParams(-1, -2))
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12f) })
        return page
    }

    private fun paintFilters() {
        filterViews.forEachIndexed { i, chip ->
            val on = i == logFilter
            chip.background = if (on) Glass.fill(this, Glass.blend(Glass.CARD, Color.WHITE, 0.2f), 999f)
            else Glass.panel(this, 999f)
            chip.setTextColor(if (on) Glass.INK else Glass.MUTED)
        }
        if (::clearMissed.isInitialized) {
            clearMissed.visibility = if (logFilter == 1 && MissedCalls.countNow > 0) View.VISIBLE else View.GONE
        }
    }

    private fun buildContactsPage(): View {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        search = EditText(this).apply {
            hint = getString(R.string.search_contacts)
            setHintTextColor(Glass.DIM)
            setTextColor(Glass.INK)
            textSize = 14f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            background = Glass.panel(this@DialerActivity, 24f)
            setPadding(dp(18f), 0, dp(18f), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = renderPeople(s?.toString().orEmpty())
            })
        }
        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        searchRow.addView(search, LinearLayout.LayoutParams(0, dp(48f), 1f))
        val layoutToggle = TextView(this).apply {
            text = if (peopleGrid) "☰" else "▦"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Glass.INK)
            background = Glass.panel(this@DialerActivity, 999f)
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.layout_toggle)
            Motion.press(this, 0.94f)
            setOnClickListener {
                Glass.tap(this)
                peopleGrid = !peopleGrid
                Store.setPeopleGrid(this@DialerActivity, peopleGrid)
                text = if (peopleGrid) "☰" else "▦"
                renderPeople(search.text.toString())
            }
        }
        searchRow.addView(layoutToggle, LinearLayout.LayoutParams(dp(48f), dp(48f)).apply { leftMargin = dp(8f) })
        page.addView(searchRow, LinearLayout.LayoutParams(-1, -2))

        // Names saved twice are called out, because two cards for one person is the mistake that
        // hides a number you thought you had.
        dupeChip = Glass.text(this, "", 12f, Glass.MUTED, medium = true).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
            background = Glass.panel(this@DialerActivity, 999f)
            setPadding(dp(14f), 0, dp(14f), 0)
            isClickable = true
            isFocusable = true
            Motion.press(this, 0.95f)
            setOnClickListener {
                Glass.tap(this)
                dupesOnly = !dupesOnly
                renderPeople(search.text?.toString().orEmpty())
            }
        }
        page.addView(dupeChip, LinearLayout.LayoutParams(-2, dp(32f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(8f)
        })

        contactsScroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
        }
        contactsList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contactsScroll.addView(contactsList, FrameLayout.LayoutParams(-1, -2))
        page.addView(contactsScroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12f) })
        return page
    }

    /** A slim A–Z rail over the list, so a long address book is one tap from any letter. */
    private fun buildRail() {
        letterRail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        ('A'..'Z').forEach { letter ->
            val glyph = Glass.text(this, letter.toString(), 9f, Glass.DIM, dot = true).apply {
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                contentDescription = letter.toString()
                setOnClickListener {
                    val anchor = letterAnchors[letter] ?: return@setOnClickListener
                    Glass.tap(this)
                    contactsScroll.smoothScrollTo(0, anchor.top)
                }
            }
            letterRail.addView(glyph, LinearLayout.LayoutParams(dp(18f), 0, 1f))
        }
        pages.addView(letterRail, FrameLayout.LayoutParams(dp(18f), -1, Gravity.END).apply {
            topMargin = dp(140f)
            bottomMargin = dp(110f)
        })
    }

    /** The keys of people whose name is saved more than once in the address book. */
    private fun duplicates(all: List<ContactGroup>): Set<String> {
        val byName = LinkedHashMap<String, MutableList<String>>()
        all.forEach { group ->
            val name = group.name.lowercase().filter { it.isLetterOrDigit() || it == ' ' }.trim()
            if (name.isEmpty()) return@forEach
            byName.getOrPut(name) { ArrayList() } += group.key
        }
        val out = HashSet<String>()
        byName.values.filter { it.size > 1 }.forEach { out += it }
        return out
    }

    /** Fills each number's second line with that number's own calls, off the UI thread. */
    private fun loadHistory() {
        val wanted = ArrayList<Pair<String, TextView>>()
        numberHistory.forEach { (view, raw) -> wanted += Store.key(raw) to view }
        if (wanted.isEmpty()) return
        Thread {
            val rows = Contacts.recents(this, 600)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                wanted.forEach { (key, view) ->
                    val text = historyText(rows.filter { Store.key(it.number) == key })
                    view.text = text
                    view.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
                }
            }
        }.start()
    }

    /** How often a number was called and when last; empty for a number with no calls yet. */
    private fun historyText(rows: List<Contacts.Recent>): String {
        if (rows.isEmpty()) return ""
        val last = rows.maxByOrNull { it.date } ?: rows.first()
        val whenText = DateUtils.getRelativeTimeSpanString(
            last.date, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS
        ).toString()
        return resources.getQuantityString(R.plurals.number_calls, rows.size, rows.size, whenText)
    }

    private fun fillRecents() {
        recentsList.removeAllViews()
        if (!enabled(Manifest.permission.READ_CALL_LOG)) {
            recentsList.addView(prompt(getString(R.string.allow_history), getString(R.string.permission_note)) {
                requestPermissions(arrayOf(Manifest.permission.READ_CALL_LOG), REQ_RECENTS)
            })
            return
        }
        val cached = recents
        if (cached != null) { renderRecents(cached); return }
        Thread {
            val rows = Contacts.recents(this)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                recents = rows
                renderRecents(rows)
                if (rows.isEmpty()) recentsList.addView(empty(getString(R.string.no_calls)))
            }
        }.start()
    }

    private fun renderRecents(rows: List<Contacts.Recent>) {
        recentsList.removeAllViews()
        if (rows.isEmpty()) { recentsList.addView(empty(getString(R.string.no_calls))); return }
        val shown = when (logFilter) {
            1 -> rows.filter { missedType(it.type) }
            2 -> rows.filter { it.type == android.provider.CallLog.Calls.INCOMING_TYPE }
            3 -> rows.filter { it.type == android.provider.CallLog.Calls.OUTGOING_TYPE }
            else -> rows
        }
        if (shown.isEmpty()) {
            recentsList.addView(empty(getString(R.string.no_calls)))
            return
        }
        val merged = shown.groupBy { it.key }.mapValues { it.value.first() }.toList()
            .sortedByDescending { it.second.date }
        val now = System.currentTimeMillis()
        val week = 7L * 24 * 60 * 60 * 1000
        val entered = ArrayList<View>()
        recentHalf(getString(R.string.section_recent), merged.filter { now - it.second.date < week }, shown, entered)
        recentHalf(getString(R.string.section_older), merged.filter { now - it.second.date >= week }, shown, entered)
        Motion.enterAll(entered.take(16))
    }

    /** One quiet label and its card, so the list reads in halves instead of one long pile. */
    private fun recentHalf(
        label: String,
        items: List<Pair<String, Contacts.Recent>>,
        rows: List<Contacts.Recent>,
        entered: ArrayList<View>
    ) {
        if (items.isEmpty()) return
        // A SIM name only earns its place when the phone has more than one SIM to name.
        val sims = rows.mapNotNull { it.sim }.distinct()
        val heading = Glass.section(this, label).apply {
            setPadding(dp(6f), dp(4f), 0, dp(10f))
        }
        recentsList.addView(heading, LinearLayout.LayoutParams(-1, -2))
        entered += heading
        val cards = ArrayList<View>()
        items.forEach { (_, recent) ->
            val count = rows.count { it.key == recent.key }
            val missed = recent.type == android.provider.CallLog.Calls.MISSED_TYPE ||
                recent.type == android.provider.CallLog.Calls.REJECTED_TYPE
            val name = recent.name.ifBlank { recent.number }
            val parts = ArrayList<String>()
            parts += typeLabel(recent.type)
            if (count > 1) parts += count.toString()
            if (!missed && recent.duration > 0) parts += durationText(recent.duration)
            if (sims.size > 1) recent.sim?.let { parts += it }
            parts += DateUtils.getRelativeTimeSpanString(
                recent.date, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS
            ).toString()
            // A note written about this number rides on the row, so it is there before the call.
            val note = Store.note(this, recent.key)
            if (note.isNotBlank()) parts += note.replace('\n', ' ')
            cards += row(
                avatarFor(recent.key, name, recent.photoUri, dp(44f)),
                name, parts.joinToString(" · "),
                if (missed) Glass.RED else Glass.INK,
                onClick = { dial(recent.number) },
                // Holding a call opens everything that number is good for, in one place.
                onLong = { showRecentsActions(recent) }
            )
        }
        grouped(cards, recentsList)
        entered += cards
    }

    private fun fillPeople(query: String) {        contactsList.removeAllViews()
        if (!enabled(Manifest.permission.READ_CONTACTS)) {
            contactsList.addView(prompt(getString(R.string.allow_contacts), getString(R.string.permission_note)) {
                requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), REQ_CONTACTS)
            })
            return
        }
        val cached = groups
        if (cached != null) { renderPeople(query); return }
        Thread {
            val found = Contacts.contacts(this)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                groups = found
                renderPeople(query)
            }
        }.start()
    }

    private fun renderPeople(query: String) {
        contactsList.removeAllViews()
        val all = groups ?: return
        val needle = query.trim()
        val digits = needle.filter { it.isDigit() }
        val shown = all.filter {
            needle.isEmpty() || it.name.contains(needle, true) ||
                (digits.isNotEmpty() && it.numbers.any { num -> num.filter { c -> c.isDigit() }.contains(digits) })
        }
        if (shown.isEmpty()) { contactsList.addView(empty(getString(R.string.no_contacts))); return }
        if (peopleGrid) {
            if (::letterRail.isInitialized) letterRail.visibility = View.GONE
            if (::dupeChip.isInitialized) dupeChip.visibility = View.GONE
            renderPeopleGrid(shown)
            return
        }
        val dupes = duplicates(shown)
        if (::dupeChip.isInitialized) {
            if (dupes.isEmpty()) {
                dupesOnly = false
                dupeChip.visibility = View.GONE
            } else {
                dupeChip.text = getString(R.string.possible_duplicates, dupes.size)
                dupeChip.setTextColor(if (dupesOnly) Glass.INK else Glass.MUTED)
                dupeChip.background = if (dupesOnly) {
                    Glass.fill(this, Glass.blend(Glass.CARD, Color.WHITE, 0.2f), 999f)
                } else {
                    Glass.panel(this, 999f)
                }
                dupeChip.visibility = View.VISIBLE
            }
        }
        // The rail is only useful on a long list that no query has narrowed down.
        if (::letterRail.isInitialized) {
            letterRail.visibility = if (search.text.isNullOrEmpty()) View.VISIBLE else View.GONE
        }
        letterAnchors.clear()
        val sections = LinkedHashMap<Char, MutableList<View>>()
        val cards = ArrayList<View>()
        shown.take(80).filter { !dupesOnly || it.key in dupes }.forEach { group ->
            val numbersText = group.numbers.distinct().joinToString(", ") { it }
            val initial = group.name.trim().firstOrNull()?.uppercaseChar() ?: '#'
            val letter = if (initial in 'A'..'Z') initial else '#'
            val line = row(
                avatarFor(group.key, group.name, group.photoUri, dp(44f)),
                group.name, numbersText, Glass.INK,
                onClick = { openGroup(group) },
                onLong = { dialTarget(group.mainNumber) }
            )
            sections.getOrPut(letter) { ArrayList() } += line
            cards += line
        }
        sections.forEach { (letter, rows) ->
            val header = Glass.section(this, letter.toString()).apply {
                setPadding(dp(8f), dp(14f), 0, dp(6f))
            }
            contactsList.addView(header, LinearLayout.LayoutParams(-1, -2))
            letterAnchors[letter] = header
            grouped(rows, contactsList)
        }
        Motion.enterAll(cards.take(12))
    }

    /** People as a grid of faces, four to a line, for when names are easier to recognise as faces. */
    private fun renderPeopleGrid(shown: List<ContactGroup>) {
        val lines = ArrayList<View>()
        shown.take(80).chunked(4).forEach { chunk ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { group ->
                line.addView(starCell(group), LinearLayout.LayoutParams(0, dp(104f), 1f).apply {
                    setMargins(dp(3f), dp(3f), dp(3f), dp(3f))
                })
            }
            repeat(4 - chunk.size) {
                line.addView(View(this), LinearLayout.LayoutParams(0, dp(104f), 1f).apply {
                    setMargins(dp(3f), dp(3f), dp(3f), dp(3f))
                })
            }
            lines += line
            contactsList.addView(line, LinearLayout.LayoutParams(-1, -2))
        }
        Motion.enterAll(lines, 26, 12f)
    }

    /** How long a call lasted, the way a phone shows it: 42s, 3m 05s, 1h 12m. */
    private fun durationText(seconds: Long): String {
        val s = seconds.coerceAtLeast(0L)
        return when {
            s < 60 -> "${s}s"
            s < 3600 -> "${s / 60}m ${(s % 60).toString().padStart(2, '0')}s"
            else -> "${s / 3600}h ${((s % 3600) / 60).toString().padStart(2, '0')}m"
        }
    }

    private fun missedType(type: Int) = type == android.provider.CallLog.Calls.MISSED_TYPE ||
        type == android.provider.CallLog.Calls.REJECTED_TYPE ||
        type == android.provider.CallLog.Calls.BLOCKED_TYPE

    private fun fillStars() {
        starsGrid.removeAllViews()
        if (!enabled(Manifest.permission.READ_CONTACTS)) {
            starsGrid.addView(prompt(getString(R.string.allow_contacts), getString(R.string.permission_note)) {
                requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), REQ_CONTACTS)
            })
            return
        }
        val cached = groups
        if (cached == null) {
            Thread {
                val found = Contacts.contacts(this)
                runOnUiThread { if (!isFinishing) { groups = found; fillStars() } }
            }.start()
            return
        }
        val starred = Store.starred(this)
        val rank = HashMap<String, Int>()
        starOrderNow().forEachIndexed { i, key -> rank[key] = i }
        val favourites = cached.filter { starred.contains(it.key) }
            .sortedWith(compareBy<ContactGroup>({ rank[it.key] ?: Int.MAX_VALUE }, { it.name.lowercase() }))
        if (favourites.isEmpty()) {
            // A dead end is not a hint: tapping it puts you where you can star someone.
            starsGrid.addView(emptyAction(getString(R.string.no_stars)) { showPage(PAGE_CONTACTS) })
            return
        }
        val lines = ArrayList<View>()
        favourites.chunked(4).forEach { chunk ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { group ->
                line.addView(starCell(group), LinearLayout.LayoutParams(0, dp(104f), 1f).apply {
                    setMargins(dp(3f), dp(3f), dp(3f), dp(3f))
                })
            }
            repeat(4 - chunk.size) {
                line.addView(View(this), LinearLayout.LayoutParams(0, dp(104f), 1f).apply {
                    setMargins(dp(3f), dp(3f), dp(3f), dp(3f))
                })
            }
            lines += line
            starsGrid.addView(line, LinearLayout.LayoutParams(-1, -2))
        }
        Motion.enterAll(lines, 34, 12f)
    }

    /** The stars in the order they were put in, with anyone new added at the end. */
    private fun starOrderNow(): MutableList<String> {
        val starred = Store.starred(this)
        val known = groups.orEmpty().filter { starred.contains(it.key) }.map { it.key }
        val stored = Store.starOrder(this).filter { starred.contains(it) }
        return (stored + known.filter { it !in stored }).toMutableList()
    }

    /** Holds on a star to move it one place earlier or later, so the order is yours. */
    private fun reorderStar(group: ContactGroup) {
        val order = starOrderNow()
        val index = order.indexOf(group.key)
        if (index < 0) return
        val labels = ArrayList<String>()
        val moves = ArrayList<Int>()
        if (index > 0) {
            labels += getString(R.string.move_earlier)
            moves += -1
        }
        if (index < order.size - 1) {
            labels += getString(R.string.move_later)
            moves += 1
        }
        if (labels.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle(group.name)
            .setItems(labels.toTypedArray()) { _, which ->
                val to = index + moves[which]
                val next = order.toMutableList()
                val held = next.removeAt(index)
                next.add(to, held)
                Store.setStarOrder(this, next)
                fillStars()
            }
            .show()
    }

    private fun starCell(group: ContactGroup) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = Glass.panel(this@DialerActivity, 18f)
        isClickable = true
        isFocusable = true
        Motion.press(this, 0.95f)
        addView(ImageView(this@DialerActivity).apply {
            setImageBitmap(avatarFor(group.key, group.name, group.photoUri, dp(56f)))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(dp(56f), dp(56f)))
        addView(Glass.text(this@DialerActivity, group.name.substringBefore(' '), 12f, Glass.MUTED).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6f) })
        setOnClickListener { openGroup(group) }
        // Holding a star is how the favourites are put in order, instead of the address book's.
        setOnLongClickListener {
            Glass.tap(this)
            reorderStar(group)
            true
        }
    }

    private fun row(
        leading: Bitmap,
        title: String,
        detail: String,
        titleColor: Int,
        onClick: () -> Unit,
        onLong: () -> Unit
    ): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Glass.row(this@DialerActivity)
            // One row rhythm app-wide: 12dp above and below, 14dp at the leading edge.
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            minimumHeight = dp(66f)
            isClickable = true
            isFocusable = true
            setOnClickListener { Glass.tap(this); onClick() }
            setOnLongClickListener { Glass.tap(this); onLong(); true }
        }
        box.addView(ImageView(this).apply {
            setImageBitmap(leading)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { rightMargin = dp(12f) })
        val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        stack.addView(Glass.text(this@DialerActivity, title, 16f, titleColor).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        stack.addView(Glass.text(this@DialerActivity, detail, 12.5f, Glass.MUTED).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2f), 0, 0)
        })
        box.addView(stack, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_call_line)
            setColorFilter(Glass.MUTED)
            contentDescription = getString(R.string.call)
        }, LinearLayout.LayoutParams(dp(22f), dp(22f)).apply { leftMargin = dp(8f) })
        return box
    }

    /** Rows in one card, each with its own ripple and a hairline between them. */
    private fun grouped(rows: List<View>, list: LinearLayout) {
        val card = Glass.group(this)
        rows.forEachIndexed { i, view ->
            if (i > 0) card.addView(Glass.divider(this, dp(70f)))
            card.addView(view)
        }
        list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) })
    }

    private fun avatarFor(key: String, name: String, photoUri: String?, sizePx: Int): Bitmap {
        val mono = Store.whiteDots(this)
        ContactPhotos.avatar(this, key, sizePx, mono)?.let { return it }
        if (!photoUri.isNullOrBlank()) {
            val round = Store.facesRound(this)
            val cacheKey = "$photoUri|$sizePx|$mono|$round"
            systemPhotos.get(cacheKey)?.let { return it }
            ContactPhotos.decode(this, Uri.parse(photoUri))?.let { source ->
                val dots = ContactPhotos.dotsOf(source, sizePx, mono, round)
                systemPhotos.put(cacheKey, dots)
                return dots
            }
        }
        // The same initial the call screen's record draws, from the same source.
        return ContactPhotos.initial(this, key, name, sizePx, mono)
    }

    private fun prompt(title: String, note: String, onAsk: () -> Unit): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(TextView(this).apply {
            text = title
            typeface = Glass.medium(this@DialerActivity)
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Glass.INK)
            background = Glass.panel(this@DialerActivity, 18f)
            isClickable = true
            isFocusable = true
            setOnClickListener { onAsk() }
        }, LinearLayout.LayoutParams(-1, dp(52f)))
        box.addView(Glass.text(this, note, 12.5f, Glass.MUTED).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(2f).toFloat(), 1f)
            setPadding(dp(10f), dp(12f), dp(10f), 0)
        })
        return box
    }

    private fun empty(text: String) = Glass.label(this, text, Glass.DIM).apply {
        gravity = Gravity.CENTER
        setPadding(0, dp(28f), 0, dp(28f))
    }

    /** An empty state that is a way out rather than a dead end. */
    private fun emptyAction(text: String, action: () -> Unit): View {
        val label = empty(text)
        label.isClickable = true
        label.isFocusable = true
        Motion.press(label, 0.97f)
        label.setOnClickListener {
            Glass.tap(label)
            action()
        }
        return label
    }

    private fun typeLabel(type: Int): String = when (type) {
        android.provider.CallLog.Calls.MISSED_TYPE -> getString(R.string.log_missed)
        android.provider.CallLog.Calls.OUTGOING_TYPE -> getString(R.string.log_outgoing)
        android.provider.CallLog.Calls.REJECTED_TYPE -> getString(R.string.log_declined)
        android.provider.CallLog.Calls.BLOCKED_TYPE -> getString(R.string.log_blocked)
        android.provider.CallLog.Calls.VOICEMAIL_TYPE -> getString(R.string.log_voicemail)
        else -> getString(R.string.log_incoming)
    }

    private fun putNumber(value: String) {
        number.setLength(0)
        number.append(value)
        refreshNumber()
        showPage(PAGE_KEYPAD)
    }

    /** Holding a call in the log opens its own short menu instead of a hidden gesture. */
    private fun showRecentsActions(recent: Contacts.Recent) {
        val key = recent.key
        val blockedNow = Store.blocked(this).contains(key)
        val items = ArrayList<Pair<String, () -> Unit>>()
        items += getString(R.string.copy) to { copyNumber(recent.number) }
        items += getString(R.string.message) to { message(recent.number) }
        items += getString(R.string.rehearse_call) to { startActivity(FakeCallPlanActivity.intent(this, recent.number)) }
        items += (if (Store.note(this, key).isBlank()) getString(R.string.add_note) else getString(R.string.edit_note)) to { editNumberNote(recent) }
        items += (if (blockedNow) getString(R.string.unblock) else getString(R.string.block)) to {
            val on = Store.toggleBlocked(this, key)
            DotToast.show(this, getString(if (on) R.string.blocked_toast else R.string.unblocked_toast))
            recents = null
            fillRecents()
        }
        items += getString(R.string.delete_from_log) to { deleteLogEntry(recent) }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(20f), dp(20f), dp(8f))
        }
        card.addView(Glass.display(this, recent.name.ifBlank { recent.number }, 22f).apply {
            setPadding(0, 0, 0, dp(14f))
        })
        val dialog = AlertDialog.Builder(this).setView(card).create()
        items.forEach { (label, action) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = Glass.row(this@DialerActivity)
                setPadding(dp(14f), 0, dp(14f), 0)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    Glass.tap(this)
                    dialog.dismiss()
                    action()
                }
            }
            row.addView(Glass.text(this@DialerActivity, label, 16f, Glass.INK),
                LinearLayout.LayoutParams(0, dp(54f), 1f).apply { gravity = Gravity.CENTER_VERTICAL })
            card.addView(row, LinearLayout.LayoutParams(-1, dp(54f)).apply { bottomMargin = dp(4f) })
        }
        card.addView(Glass.label(this, getString(android.R.string.cancel), Glass.MUTED).apply {
            gravity = Gravity.END
            setPadding(dp(14f), dp(12f), dp(14f), dp(10f))
            isClickable = true
            isFocusable = true
            setOnClickListener { Glass.tap(this); dialog.dismiss() }
        }, LinearLayout.LayoutParams(-1, -2))
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(Glass.card(this@DialerActivity, 26f))
            setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt(), -2)
            setDimAmount(0.72f)
        }
    }

    private fun copyNumber(value: String) {
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.phone_number), value))
        DotToast.show(this, getString(R.string.copied))
    }

    /** A note about a number, kept by [Store.key] so it follows the number across the app. */
    private fun editNumberNote(recent: Contacts.Recent) {
        val key = recent.key
        val field = EditText(this).apply {
            setText(Store.note(this@DialerActivity, key))
            hint = getString(R.string.note_hint)
            setTextColor(Glass.INK)
            setHintTextColor(Glass.DIM)
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2
            background = Glass.sheet(this@DialerActivity, 14f)
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(20f), dp(20f), dp(8f))
        }
        card.addView(Glass.display(this, recent.name.ifBlank { recent.number }, 22f).apply {
            setPadding(0, 0, 0, dp(14f))
        })
        card.addView(field, LinearLayout.LayoutParams(-1, -2))
        val dialog = AlertDialog.Builder(this).setView(card).create()
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(14f), 0, 0)
        }
        val delete = Glass.label(this, getString(R.string.delete_note), Glass.RED).apply {
            isClickable = true
            isFocusable = true
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            setOnClickListener {
                Glass.tap(this)
                Store.setNote(this@DialerActivity, key, "")
                recents = null
                fillRecents()
                dialog.dismiss()
            }
        }
        actions.addView(delete)
        val cancel = Glass.label(this, getString(android.R.string.cancel), Glass.MUTED).apply {
            isClickable = true
            isFocusable = true
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            setOnClickListener { Glass.tap(this); dialog.dismiss() }
        }
        actions.addView(cancel)
        val save = TextView(this).apply {
            text = getString(R.string.save)
            typeface = Glass.medium(this@DialerActivity)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Glass.ON_RED)
            background = Glass.fill(this@DialerActivity, Glass.RED, 18f)
            setPadding(dp(18f), dp(10f), dp(18f), dp(10f))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                Glass.tap(this)
                Store.setNote(this@DialerActivity, key, field.text.toString())
                recents = null
                fillRecents()
                dialog.dismiss()
            }
        }
        actions.addView(save)
        card.addView(actions)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(Glass.card(this@DialerActivity, 26f))
            setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt(), -2)
            setDimAmount(0.72f)
        }
    }

    /** Removes one call from the phone's log, on the row's own date and number. */
    private fun deleteLogEntry(recent: Contacts.Recent) {
        recentsList.removeAllViews()
        recentsList.addView(empty(getString(R.string.deleting)))
        Thread {
            val deleted = runCatching {
                contentResolver.delete(
                    android.provider.CallLog.Calls.CONTENT_URI,
                    "${android.provider.CallLog.Calls.NUMBER} = ? AND ${android.provider.CallLog.Calls.DATE} = ?",
                    arrayOf(recent.number, recent.date.toString())
                )
            }.getOrDefault(0)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                recents = null
                fillRecents()
                DotToast.show(
                    this,
                    getString(if (deleted > 0) R.string.log_deleted else R.string.log_delete_failed)
                )
            }
        }.start()
    }

    /** Holding a keypad key with a number pinned to it asks before calling, so it can be changed. */
    private fun quickDial(digit: String) {
        val pinned = Store.quickDial(this, digit)
        if (pinned != null) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20f), dp(20f), dp(20f), dp(8f))
            }
            card.addView(Glass.display(this, getString(R.string.quick_dial_title, digit), 22f).apply {
                setPadding(0, 0, 0, dp(8f))
            })
            card.addView(Glass.text(this, pinned, 18f, Glass.INK).apply {
                setPadding(0, 0, 0, dp(16f))
            })
            val dialog = AlertDialog.Builder(this).setView(card).create()
            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(4f), 0, 0)
            }
            val remove = Glass.label(this, getString(R.string.remove), Glass.RED).apply {
                isClickable = true
                isFocusable = true
                setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                setOnClickListener {
                    Glass.tap(this)
                    Store.setQuickDial(this@DialerActivity, digit, null)
                    DotToast.show(this@DialerActivity, getString(R.string.quick_dial_cleared))
                    dialog.dismiss()
                }
            }
            actions.addView(remove)
            val cancel = Glass.label(this, getString(android.R.string.cancel), Glass.MUTED).apply {
                isClickable = true
                isFocusable = true
                setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                setOnClickListener { Glass.tap(this); dialog.dismiss() }
            }
            actions.addView(cancel)
            val call = TextView(this).apply {
                text = getString(R.string.call)
                typeface = Glass.medium(this@DialerActivity)
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(Glass.ON_RED)
                background = Glass.fill(this@DialerActivity, Glass.RED, 18f)
                setPadding(dp(18f), dp(10f), dp(18f), dp(10f))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    Glass.tap(this)
                    dialog.dismiss()
                    dialTarget(pinned)
                }
            }
            actions.addView(call)
            card.addView(actions)
            dialog.show()
            dialog.window?.apply {
                setBackgroundDrawable(Glass.card(this@DialerActivity, 26f))
                setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt(), -2)
                setDimAmount(0.72f)
            }
            return
        }
        val field = EditText(this).apply {
            hint = getString(R.string.enter_number)
            inputType = InputType.TYPE_CLASS_PHONE
            setSingleLine()
            setTextColor(Glass.INK)
            setHintTextColor(Glass.DIM)
            background = Glass.sheet(this@DialerActivity, 14f)
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(20f), dp(20f), dp(8f))
        }
        card.addView(Glass.display(this, getString(R.string.quick_dial_title, digit), 22f).apply {
            setPadding(0, 0, 0, dp(8f))
        })
        card.addView(Glass.text(this, getString(R.string.quick_dial_note), 13f, Glass.MUTED).apply {
            setPadding(0, 0, 0, dp(14f))
            setLineSpacing(dp(3f).toFloat(), 1f)
        })
        card.addView(field, LinearLayout.LayoutParams(-1, -2))
        val dialog = AlertDialog.Builder(this).setView(card).create()
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(14f), 0, 0)
        }
        val cancel = Glass.label(this, getString(android.R.string.cancel), Glass.MUTED).apply {
            isClickable = true
            isFocusable = true
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            setOnClickListener { Glass.tap(this); dialog.dismiss() }
        }
        actions.addView(cancel)
        val save = TextView(this).apply {
            text = getString(R.string.save)
            typeface = Glass.medium(this@DialerActivity)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Glass.ON_RED)
            background = Glass.fill(this@DialerActivity, Glass.RED, 18f)
            setPadding(dp(18f), dp(10f), dp(18f), dp(10f))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                Glass.tap(this)
                val number = field.text.toString().trim()
                if (number.isNotEmpty()) {
                    Store.setQuickDial(this@DialerActivity, digit, number)
                    DotToast.show(this@DialerActivity, getString(R.string.quick_dial_set, number))
                }
                dialog.dismiss()
            }
        }
        actions.addView(save)
        card.addView(actions)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(Glass.card(this@DialerActivity, 26f))
            setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt(), -2)
            setDimAmount(0.72f)
        }
    }

    /** What is running, with the update check one tap from the keypad. */
    private fun showAbout() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.app_name))
            .setMessage(getString(R.string.version, Updates.installedName(this)))
            .setPositiveButton(R.string.check_updates) { _, _ ->
                startActivity(Intent(this, SettingsActivity::class.java))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---------------------------------------------------------------- the contact card

    private fun openGroup(group: ContactGroup) {
        closeSheet()
        activeMatch = null
        numberHistory.clear()
        val overlay = FrameLayout(this).apply {
            background = android.graphics.drawable.ColorDrawable(Glass.BG)
            isClickable = true
        }
        overlay.addView(AuraBackdrop(this), FrameLayout.LayoutParams(-1, -1))

        // A whole page now: its own header, its own scroll, and the actions pinned at the foot.
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(48f), 0, dp(16f)) // safe fallback until the insets listener runs
        }
        overlay.addView(page, FrameLayout.LayoutParams(-1, -1))
        overlay.setOnApplyWindowInsetsListener { _, insets ->
            page.setPadding(
                0,
                ScreenEdges.top(insets) + dp(6f),
                0,
                ScreenEdges.bottom(insets) + dp(8f)
            )
            insets
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // Same gutter as every other screen, so the card's title starts on the page's own line.
            setPadding(dp(18f), 0, dp(18f), dp(4f))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(Glass.text(this, "DOT", 9f, Glass.RED, dot = true, spacing = 0.22f).apply {
            setPadding(dp(2f), 0, 0, dp(4f))
        })
        titles.addView(Glass.display(this, getString(R.string.contact_title), 26f))
        header.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(this).apply {
            text = "✕"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Glass.MUTED)
            background = Glass.panel(this@DialerActivity, 999f)
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.close)
            Motion.press(this, 0.94f)
            setOnClickListener { Glass.tap(this); closeSheet() }
        }, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        page.addView(header, LinearLayout.LayoutParams(-1, -2))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(4f), dp(18f), dp(18f))
        }
        page.addView(ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(card, FrameLayout.LayoutParams(-1, -2))
        }, LinearLayout.LayoutParams(-1, 0, 1f))

        val record = DotRecord(this).apply {
            showInfo = false
            showTitle = false
            mono = Store.whiteDots(this@DialerActivity)
            accent = Glass.RED
            setTitle(group.name)
        }
        record.setArt(ContactPhotos.load(this, group.key), animate = false)
        card.addView(record, LinearLayout.LayoutParams(-1, dp(210f)))

        card.addView(Glass.display(this, group.name, 25f).apply {
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4f) })
        val numbers = group.numbers.distinct()
        card.addView(Glass.text(this, numbers.joinToString(", "), 13f, Glass.MUTED).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4f) })

        // Every number gets its own line, so a second or third number is one tap away.
        if (numbers.size > 1) {
            val options = Glass.group(this, 16f)
            numbers.forEachIndexed { i, raw ->
                if (i > 0) options.addView(Glass.divider(this, dp(14f)))
                options.addView(numberRow(raw, raw == group.mainNumber), LinearLayout.LayoutParams(-1, -2))
            }
            card.addView(options, LinearLayout.LayoutParams(-1, -2).apply {
                setMargins(dp(2f), dp(12f), dp(2f), 0)
            })
        }

        card.addView(notesCard(group), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16f) })
        card.addView(Glass.text(this, getString(R.string.contact_note_local), 12f, Glass.DIM).apply {
            setPadding(dp(4f), dp(8f), dp(4f), 0)
        }, LinearLayout.LayoutParams(-1, -2))

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        actions.addView(pill(getString(R.string.call), Glass.RED, Glass.ON_RED, filled = true) {
            dialTarget(group.mainNumber)
        }, LinearLayout.LayoutParams(0, dp(48f), 1f).apply { setMargins(dp(4f), 0, dp(4f), 0) })
        actions.addView(pill(getString(R.string.message), Color.WHITE, Glass.INK) {
            message(group.mainNumber)
        }, LinearLayout.LayoutParams(0, dp(48f), 1f).apply { setMargins(dp(4f), 0, dp(4f), 0) })
        actions.addView(pill(getString(R.string.video_call), Color.WHITE, Glass.INK) {
            // A configured Call address keeps the call in Dot; without one it goes to WhatsApp.
            val address = Store.callUrl(this@DialerActivity)
            if (address.isBlank()) {
                WhatsApp.videoCall(this@DialerActivity, group.mainNumber)
            } else {
                startActivity(
                    VideoCallActivity.intent(this@DialerActivity, address, group.name, group.mainNumber)
                )
            }
        }, LinearLayout.LayoutParams(0, dp(48f), 1f).apply { setMargins(dp(4f), 0, dp(4f), 0) })
        actions.setPadding(dp(16f), dp(10f), dp(16f), 0)
        page.addView(actions, LinearLayout.LayoutParams(-1, -2))

        val tools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val starred = Store.starred(this).contains(group.key)
        tools.addView(tool(if (starred) getString(R.string.unstar) else getString(R.string.star)) {
            Store.toggleStar(this@DialerActivity, group.key)
            openGroup(group)
        }, LinearLayout.LayoutParams(0, dp(46f), 1f).apply { setMargins(dp(4f), dp(8f), dp(4f), 0) })
        tools.addView(tool(getString(R.string.choose_photo)) {
            pickingFor = group
            val pick = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            runCatching { startActivityForResult(Intent.createChooser(pick, getString(R.string.choose_photo)), REQ_PHOTO) }
        }, LinearLayout.LayoutParams(0, dp(46f), 1f).apply { setMargins(dp(4f), dp(8f), dp(4f), 0) })
        tools.addView(tool(getString(R.string.copy)) {
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText(getString(R.string.phone_number), group.mainNumber))
            DotToast.show(this, getString(R.string.copied))
        }, LinearLayout.LayoutParams(0, dp(46f), 1f).apply { setMargins(dp(4f), dp(8f), dp(4f), 0) })
        card.addView(tools, LinearLayout.LayoutParams(-1, -2))

        // Two to a line, so a long label on a narrow phone is never cut to "Remove ph…".
        val extraActions = ArrayList<Triple<String, Int, () -> Unit>>()
        extraActions += Triple(getString(R.string.fake_call), Glass.INK, {
            startActivity(FakeCallActivity.intent(this@DialerActivity, group.name))
        })
        val blockedNow = Store.blocked(this).contains(group.mainKey)
        extraActions += Triple(
            if (blockedNow) getString(R.string.unblock) else getString(R.string.block),
            if (blockedNow) Glass.INK else Glass.RED,
            {
                val on = Store.toggleBlocked(this@DialerActivity, group.mainKey)
                DotToast.show(this, getString(if (on) R.string.blocked_toast else R.string.unblocked_toast))
                openGroup(group)
            }
        )
        if (ContactPhotos.has(this, group.key)) {
            extraActions += Triple(getString(R.string.remove_photo), Glass.RED, {
                ContactPhotos.clear(this@DialerActivity, group.key)
                openGroup(group)
            })
        }
        val extras = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        extraActions.chunked(2).forEach { pair ->
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            pair.forEach { act ->
                line.addView(
                    tool(act.first, act.second, act.third),
                    LinearLayout.LayoutParams(0, dp(46f), 1f).apply { setMargins(dp(4f), dp(8f), dp(4f), 0) }
                )
            }
            if (pair.size == 1) {
                line.addView(View(this), LinearLayout.LayoutParams(0, dp(46f), 1f).apply {
                    setMargins(dp(4f), dp(8f), dp(4f), 0)
                })
            }
            extras.addView(line, LinearLayout.LayoutParams(-1, -2))
        }
        card.addView(extras, LinearLayout.LayoutParams(-1, -2))

        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        overlay.requestApplyInsets()
        // The keypad never resizes, but a note needs to stay above the keyboard.
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        page.alpha = 0f
        page.translationY = dp(26f).toFloat()
        page.animate().alpha(1f).translationY(0f)
            .setDuration(280).setInterpolator(Motion.out).start()
        sheet = overlay
        loadHistory()

        // The address-book photo is turned into dots off the main thread, then fades in.
        val photoUri = group.photoUri
        if (!ContactPhotos.has(this, group.key) && !photoUri.isNullOrBlank()) {
            Thread {
                val source = ContactPhotos.decode(this, Uri.parse(photoUri))
                runOnUiThread {
                    if (sheet === overlay && source != null) record.setArt(source)
                }
            }.start()
        }
    }

    /** One line of a contact's numbers: tap to call it, hold to put it on the keypad. */
    private fun numberRow(raw: String, primary: Boolean): View {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Glass.row(this@DialerActivity)
            setPadding(dp(14f), dp(11f), dp(12f), dp(11f))
            isClickable = true
            isFocusable = true
            setOnClickListener { Glass.tap(this); dialTarget(raw) }
            setOnLongClickListener { Glass.tap(this); putNumber(raw); true }
        }
        // Every number keeps its own second line, filled with that number's calls once they load.
        val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        stack.addView(Glass.text(this, raw, 15f, Glass.INK).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        val history = Glass.text(this, "", 11.5f, Glass.DIM).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(3f), 0, 0)
            visibility = View.GONE
        }
        stack.addView(history)
        numberHistory += history to raw
        line.addView(stack, LinearLayout.LayoutParams(0, -2, 1f))
        if (primary) {
            line.addView(Glass.label(this, getString(R.string.primary)), LinearLayout.LayoutParams(-2, -2).apply {
                rightMargin = dp(10f)
            })
        }
        line.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_call_line)
            setColorFilter(Glass.MUTED)
            contentDescription = getString(R.string.call)
        }, LinearLayout.LayoutParams(dp(22f), dp(22f)))
        return line
    }

    private fun pill(label: String, fill: Int, ink: Int, filled: Boolean = false, action: () -> Unit) =
        TextView(this).apply {
            text = label
            typeface = Glass.medium(this@DialerActivity)
            textSize = 15f
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            setTextColor(ink)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            background = if (filled) Glass.fill(this@DialerActivity, fill, 26f)
            else Glass.panel(this@DialerActivity, 26f)
            isClickable = true
            isFocusable = true
            Motion.press(this, 0.97f)
            setOnClickListener { Glass.tap(this); action() }
        }

    private fun tool(label: String, tint: Int = Glass.INK, action: () -> Unit) =
        TextView(this).apply {
            text = label
            typeface = Glass.medium(this@DialerActivity)
            textSize = 12.5f
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(6f), 0, dp(6f), 0)
            gravity = Gravity.CENTER
            setTextColor(tint)
            background = Glass.panel(this@DialerActivity, 16f)
            isClickable = true
            isFocusable = true
            Motion.press(this, 0.96f)
            setOnClickListener { Glass.tap(this); action() }
        }

    /**
     * The note under a contact: a plain field on the card, saved shortly after the last keystroke
     * and kept in [Store] by the contact's key, so it comes back the next time the card opens.
     */
    private fun notesCard(group: ContactGroup): View {
        val card = Glass.group(this, 18f)
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(12f), dp(16f), 0)
        }
        head.addView(Glass.label(this, getString(R.string.contact_notes)), LinearLayout.LayoutParams(0, -2, 1f))
        val status = Glass.text(this, "", 11f, Glass.DIM)
        head.addView(status)
        card.addView(head, LinearLayout.LayoutParams(-1, -2))

        val field = EditText(this).apply {
            hint = getString(R.string.contact_note_hint)
            setText(Store.note(this@DialerActivity, group.key))
            textSize = 15f
            setTextColor(Glass.INK)
            setHintTextColor(Glass.DIM)
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
            gravity = Gravity.TOP or Gravity.START
            minLines = 3
            maxLines = 6
            background = null
            setPadding(dp(16f), dp(6f), dp(16f), dp(12f))
            setLineSpacing(dp(3f).toFloat(), 1f)
        }
        card.addView(field, LinearLayout.LayoutParams(-1, -2))
        noteField = field
        noteKey = group.key

        val save = Runnable {
            Store.setNote(this, group.key, field.text.toString())
            status.text = getString(R.string.contact_note_saved)
            status.animate().cancel()
            status.alpha = 1f
            status.postDelayed({ status.animate().alpha(0f).setDuration(500).start() }, 1400)
        }
        noteTask = save
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                field.removeCallbacks(save)
                status.text = ""
            }
            override fun afterTextChanged(s: Editable?) {
                field.removeCallbacks(save)
                field.postDelayed(save, 550)
            }
        })
        return card
    }

    /** Writes whatever the note field holds now, so closing the page never loses it. */
    private fun persistNote() {
        val field = noteField ?: return
        val key = noteKey ?: return
        noteTask?.let { field.removeCallbacks(it) }
        Store.setNote(this, key, field.text.toString())
        getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(field.windowToken, 0)
        noteField = null
        noteKey = null
        noteTask = null
    }

    private fun closeSheet() {
        persistNote()
        val open = sheet ?: return
        sheet = null
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        open.animate().alpha(0f).setDuration(160).withEndAction { root.removeView(open) }.start()
        // A number left on the keypad gets its save row back once the card is gone.
        syncNewContact()
    }

    private fun updateBadge() {
        if (!::badge.isInitialized) return
        val n = MissedCalls.countNow
        val show = n > 0 && Store.missedNotifications(this) && Store.badgeEnabled(this)
        badge.visibility = if (show) View.VISIBLE else View.GONE
        badge.text = if (show) n.toString() else ""
        if (show && n != lastBadge) Motion.pop(badge)
        lastBadge = if (show) n else -1
    }

    private fun missedAction() {
        val number = MissedCalls.numberNow ?: return
        try {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (_: Exception) {}
        MissedCalls.clear(this)
        updateBadge()
    }

    private fun message(number: String) {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
        runCatching { startActivity(intent) }
            .onFailure { Toast.makeText(this, R.string.no_messaging, Toast.LENGTH_SHORT).show() }
    }

    @Deprecated("Platform result callback is enough for one photo picker.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PHOTO || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val group = pickingFor ?: return
        val bitmap = ContactPhotos.decode(this, uri)
        if (bitmap == null) {
            DotToast.show(this, getString(R.string.photo_failed))
            return
        }
        Thread {
            val saved = ContactPhotos.save(this, group.key, bitmap)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (!saved) DotToast.show(this, getString(R.string.photo_failed))
                refreshCurrentPage()
                openGroup(group)
            }
        }.start()
    }

    // ---------------------------------------------------------------- calling

    private fun isDefaultDialer(): Boolean =
        getSystemService(android.telecom.TelecomManager::class.java)?.defaultDialerPackage == packageName

    private fun updateDefaultBanner() {
        defaultBanner.visibility = if (isDefaultDialer()) View.GONE else View.VISIBLE
    }

    private fun requestDialerRole() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roles = getSystemService(RoleManager::class.java)
                if (roles?.isRoleAvailable(RoleManager.ROLE_DIALER) == true) {
                    startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_DIALER), REQ_ROLE)
                }
            } else {
                startActivityForResult(
                    Intent(android.telecom.TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                        .putExtra(android.telecom.TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, packageName),
                    REQ_ROLE
                )
            }
        } catch (_: Exception) {
            Toast.makeText(this, R.string.role_failed, Toast.LENGTH_LONG).show()
        }
    }

    private fun dialTarget(target: String) {
        val t = target.trim()
        if (t.isEmpty()) {
            DotToast.show(this, getString(R.string.need_number))
            return
        }
        // *#number#* is the practice-call code: it opens the planner instead of placing a call.
        val plan = PLAN_CODE.find(t)
        if (plan != null && activeMatch == null) {
            closeSheet()
            number.setLength(0)
            refreshNumber()
            val delay = plan.groupValues[2].toIntOrNull() ?: 0
            startActivity(FakeCallPlanActivity.intent(this, plan.groupValues[1], delay))
            return
        }
        if (!enabled(Manifest.permission.CALL_PHONE)) {
            pendingCall = t
            requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), REQ_CALL)
            return
        }
        closeSheet()
        val uri = Uri.fromParts("tel", t, null)
        try {
            if (isDefaultDialer()) {
                val telecom = getSystemService(android.telecom.TelecomManager::class.java) ?: error("No telecom")
                telecom.placeCall(uri, Bundle())
            } else {
                startActivity(Intent(Intent.ACTION_CALL, uri))
            }
        } catch (_: Exception) {
            DotToast.show(this, getString(R.string.call_failed))
        }
    }

    private fun dial(digits: String) = dialTarget(activeMatch?.mainNumber ?: digits.trim())


    @Deprecated("Platform permission result callback is sufficient here.")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val allowed = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        when (requestCode) {
            REQ_CALL -> {
                val next = pendingCall
                pendingCall = null
                if (allowed && next != null) dial(next)
            }
            REQ_RECENTS -> if (allowed) { recents = null; fillRecents(); if (Store.missedNotifications(this)) MissedCalls.start(this) }
            REQ_CONTACTS -> if (allowed) { groups = null; refreshCurrentPage() }
        }
    }

    private companion object {
        const val PAGE_NONE = -1
        const val PAGE_KEYPAD = 0
        const val PAGE_RECENTS = 1
        const val PAGE_CONTACTS = 2
        const val PAGE_STARS = 3
        const val REQ_ROLE = 31
        const val REQ_CALL = 32
        const val REQ_CONTACTS = 33
        const val REQ_RECENTS = 34
        const val REQ_PHOTO = 35

        /**
         * The practice-call code: *# followed by the number and #*, with an optional number of
         * seconds after it, so *#5551234#*15 calls back in fifteen seconds.
         */
        val PLAN_CODE = Regex("^\\*#(\\d{3,})#\\*(\\d{0,4})$")
    }
}
