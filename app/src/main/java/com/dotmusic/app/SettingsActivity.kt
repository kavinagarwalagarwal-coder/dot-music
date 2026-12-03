package com.dotmusic.app

import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.Intent
import android.graphics.Color
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The few things worth choosing in a phone app: what makes the calls, how the dots look, updates. */
class SettingsActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var aura: AuraBackdrop
    private lateinit var column: LinearLayout
    private lateinit var recordingsRow: LinearLayout
    private lateinit var fakeRow: LinearLayout
    private lateinit var videoRow: LinearLayout
    private lateinit var blockedRow: LinearLayout
    private lateinit var fontRow: LinearLayout
    private lateinit var faceRow: LinearLayout
    private lateinit var announceRow: LinearLayout
    private var player: MediaPlayer? = null
    private lateinit var phoneRow: LinearLayout
    private lateinit var dotsRow: LinearLayout
    private lateinit var speedDialRow: LinearLayout
    private lateinit var voicemailRow: LinearLayout
    private lateinit var practiceRow: LinearLayout
    private lateinit var hapticsRow: LinearLayout
    private lateinit var vibrationRow: LinearLayout
    private lateinit var missedNotificationsRow: LinearLayout
    private lateinit var badgeRow: LinearLayout
    private lateinit var missedSoundRow: LinearLayout
    private val notes = HashMap<LinearLayout, TextView>()
    private var pendingApk: File? = null

    private fun dp(v: Float) = Glass.px(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Glass.BG
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        setContentView(buildUi())
    }

    override fun onResume() {
        super.onResume()
        Glass.tapListener = { view -> if (::aura.isInitialized) aura.matrix.rippleFrom(view) }
        if (::phoneRow.isInitialized) refreshRows()
        resumeUpdate()
    }

    override fun onPause() {
        super.onPause()
        Glass.tapListener = null
    }

    /** The dot grid answers a finger here too, not only on the dialer. */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (::aura.isInitialized) aura.matrix.track(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onDestroy() {
        stopPlayer()
        super.onDestroy()
    }

    private fun buildUi(): View {
        root = FrameLayout(this)
        aura = AuraBackdrop(this)
        root.addView(aura, FrameLayout.LayoutParams(-1, -1))
        column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, insets ->
            column.setPadding(
                dp(18f),
                ScreenEdges.top(insets) + dp(10f),
                dp(18f),
                ScreenEdges.bottom(insets) + dp(16f)
            )
            insets
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        header.addView(Glass.display(this, getString(R.string.settings_title), 32f),
            LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(this).apply {
            text = "✕"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Glass.MUTED)
            background = Glass.panel(this@SettingsActivity, 999f)
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.close)
            Motion.press(this, 0.94f)
            setOnClickListener { Glass.tap(this); finish() }
        }, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { bottomMargin = dp(4f) })
        column.addView(header, LinearLayout.LayoutParams(-1, -2))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list, FrameLayout.LayoutParams(-1, -2))
        column.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12f) })

        val rows = ArrayList<View>()
        list.addView(section(getString(R.string.section_phone)))
        phoneRow = setting(getString(R.string.default_phone), "", "PH") { requestDialerRole() }
        speedDialRow = setting(getString(R.string.speed_dial_desc), speedDialNote(), "1") { pickSpeedDial() }
        voicemailRow = setting(getString(R.string.voicemail), voicemailNote(), "VM") { pickVoicemail() }
        recordingsRow = setting(getString(R.string.call_recordings), recordingsNote(), "RC") { showRecordings() }
        fakeRow = setting(getString(R.string.fake_call), getString(R.string.fake_call_note), "FC") { pickFakeCall() }
        practiceRow = setting(getString(R.string.practice_pending), practiceNote(), "PC") { showPracticeCalls() }
        videoRow = setting(getString(R.string.video_calls), videoNote(), "VC") { pickVideoUrl() }
        blockedRow = setting(getString(R.string.blocked_numbers), blockedNote(), "BL") { showBlocked() }
        list.addView(
            group(
                phoneRow, speedDialRow, voicemailRow, recordingsRow, fakeRow, practiceRow,
                videoRow, blockedRow, infoLine(getString(R.string.voicemail_longpress))
            )
        )
        rows += phoneRow
        rows += speedDialRow
        rows += voicemailRow
        rows += recordingsRow
        rows += fakeRow
        rows += practiceRow
        rows += videoRow
        rows += blockedRow

        list.addView(section(getString(R.string.section_look)))
        dotsRow = setting(getString(R.string.white_dots), "", "DO") {
            chooseYesNo(getString(R.string.white_dots), Store.whiteDots(this)) { v ->
                Store.setWhiteDots(this, v)
                refreshRows()
            }
        }
        hapticsRow = setting(getString(R.string.haptics), hapticsNote(), "HA") {
            chooseYesNo(getString(R.string.haptics), Store.hapticsEnabled(this)) { v ->
                Store.setHapticsEnabled(this, v)
                refreshRows()
            }
        }
        vibrationRow = setting(getString(R.string.vibration), vibrationNote(), "VI") {
            chooseYesNo(getString(R.string.vibration), Store.vibrationEnabled(this)) { v ->
                Store.setVibrationEnabled(this, v)
                refreshRows()
            }
        }
        fontRow = setting(getString(R.string.font_size), fontNote(), "AA") {
            val current = when {
                Store.fontScale(this) < 0.95f -> 0
                Store.fontScale(this) > 1.05f -> 2
                else -> 1
            }
            chooseOption(getString(R.string.font_size), arrayOf(getString(R.string.font_small), getString(R.string.font_default), getString(R.string.font_large)), current) { which ->
                val scale = when (which) { 0 -> 0.9f; 2 -> 1.12f; else -> 1f }
                Store.setFontScale(this, scale)
                refreshRows()
            }
        }
        faceRow = setting(getString(R.string.face_shape), faceNote(), "FS") {
            chooseOption(getString(R.string.face_shape), arrayOf(getString(R.string.faces_round), getString(R.string.faces_square)), if (Store.facesRound(this)) 0 else 1) { which ->
                Store.setFacesRound(this, which == 0)
                refreshRows()
            }
        }
        announceRow = setting(getString(R.string.call_announcements), announceNote(), "AN") {
            chooseYesNo(getString(R.string.call_announcements), Store.announceCaller(this)) { v ->
                Store.setAnnounceCaller(this, v)
                refreshRows()
            }
        }
        list.addView(group(dotsRow, hapticsRow, vibrationRow, fontRow, faceRow, announceRow))
        rows += dotsRow
        rows += hapticsRow
        rows += vibrationRow
        rows += fontRow
        rows += faceRow
        rows += announceRow

        list.addView(section(getString(R.string.section_missed)))
        missedNotificationsRow = setting(getString(R.string.missed_notifications), missedNotificationsNote(), "MI") {
            chooseYesNo(getString(R.string.missed_notifications), Store.missedNotifications(this)) { v ->
                Store.setMissedNotifications(this, v)
                if (!v) MissedCalls.clear(this)
                refreshRows()
            }
        }
        badgeRow = setting(getString(R.string.badge), badgeNote(), "BA") {
            chooseYesNo(getString(R.string.badge), Store.badgeEnabled(this)) { v ->
                Store.setBadgeEnabled(this, v)
                refreshRows()
            }
        }
        missedSoundRow = setting(getString(R.string.missed_sound_desc), missedSoundNote(), "SO") { pickMissedSound() }
        list.addView(group(missedNotificationsRow, badgeRow, missedSoundRow))
        rows += missedNotificationsRow
        rows += badgeRow
        rows += missedSoundRow

        list.addView(section(getString(R.string.section_contacts)))
        val photos = setting(getString(R.string.custom_photos), getString(R.string.custom_photos_note), "IM") {
            AlertDialog.Builder(this)
                .setTitle(R.string.custom_photos)
                .setMessage(R.string.clear_photos_note)
                .setPositiveButton(R.string.clear_photos) { _, _ ->
                    ContactPhotos.clearAll(this)
                    DotToast.show(this, getString(R.string.photos_cleared))
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        val tour = setting(getString(R.string.replay_tour), "", "TO") {
            startActivity(Intent(this, OnboardingActivity::class.java).putExtra(OnboardingActivity.EXTRA_REPLAY, true))
        }
        val export = setting(getString(R.string.export_log), getString(R.string.export_log_note), "EX") { pickExport() }
        list.addView(group(photos, tour, export))
        rows += photos
        rows += tour
        rows += export

        list.addView(section(getString(R.string.section_updates)))
        // What is running, and what it is, in one row instead of only inside the update check.
        val about = setting(
            getString(R.string.app_name),
            getString(R.string.version, Updates.installedName(this)),
            "AB"
        ) { checkForUpdates() }
        val updates = setting(
            getString(R.string.check_updates),
            getString(R.string.update_check_note),
            "UP"
        ) { checkForUpdates() }
        list.addView(group(about, updates, infoLine(getString(R.string.about_note))))
        rows += about
        rows += updates
        Motion.enterAll(rows, 26, 12f)

        list.addView(Glass.text(this, getString(R.string.privacy_note), 12f, Glass.DIM).apply {
            setLineSpacing(dp(3f).toFloat(), 1f)
            setPadding(dp(4f), dp(18f), dp(4f), dp(8f))
        })
        return root
    }

    private fun section(label: String): View = Glass.section(this, label).apply {
        setPadding(dp(6f), dp(22f), dp(6f), dp(10f))
    }

    /** Rows stacked in one card, a hairline between them, inset past the leading glyph. */
    private fun group(vararg rows: View): View {
        val card = Glass.group(this)
        rows.forEachIndexed { i, row ->
            if (i > 0) card.addView(Glass.divider(this, dp(58f)))
            card.addView(row)
        }
        return card
    }

    private fun setting(title: String, note: String, glyph: String, onClick: () -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Glass.row(this@SettingsActivity)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            minimumHeight = dp(60f)
            isClickable = true
            isFocusable = true
            setOnClickListener { Glass.tap(this); onClick() }
        }
        row.addView(TextView(this).apply {
            text = glyph
            typeface = Glass.doto(this@SettingsActivity)
            textSize = 11f
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setTextColor(Glass.RED)
            background = Glass.chip(this@SettingsActivity, Glass.RED, 11f)
        }, LinearLayout.LayoutParams(dp(32f), dp(32f)).apply { rightMargin = dp(12f) })

        val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        stack.addView(Glass.text(this@SettingsActivity, title, 16f, Glass.INK))
        val noteView = Glass.text(this@SettingsActivity, note, 12.5f, Glass.MUTED).apply {
            setPadding(0, dp(2f), 0, 0)
        }
        stack.addView(noteView)
        notes[row] = noteView
        row.addView(stack, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Glass.text(this@SettingsActivity, "\u203A", 20f, Glass.DIM))
        return row
    }

    private fun refreshRows() {
        notes[phoneRow]?.text = if (isDefaultDialer()) getString(R.string.is_default_phone) else getString(R.string.make_default)
        notes[dotsRow]?.text = if (Store.whiteDots(this)) getString(R.string.on) else getString(R.string.off)
        notes[speedDialRow]?.text = speedDialNote()
        notes[voicemailRow]?.text = voicemailNote()
        notes[practiceRow]?.text = practiceNote()
        notes[hapticsRow]?.text = hapticsNote()
        notes[vibrationRow]?.text = vibrationNote()
        notes[missedNotificationsRow]?.text = missedNotificationsNote()
        notes[badgeRow]?.text = badgeNote()
        notes[missedSoundRow]?.text = missedSoundNote()
        notes[recordingsRow]?.text = recordingsNote()
        notes[fakeRow]?.text = getString(R.string.fake_call_note)
        notes[videoRow]?.text = videoNote()
        notes[blockedRow]?.text = blockedNote()
        notes[fontRow]?.text = fontNote()
        notes[faceRow]?.text = faceNote()
        notes[announceRow]?.text = announceNote()
    }

    /**
     * Shows a chooser instead of applying a change on the tap: the app's own sheet rather than the
     * system one, so the serif title, the card and the dot label all carry through.
     */
    private fun chooseOption(title: String, options: Array<String>, checked: Int, onPick: (Int) -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(20f), dp(20f), dp(8f))
        }
        card.addView(Glass.display(this, title, 24f).apply {
            setPadding(0, 0, 0, dp(14f))
        })
        val dialog = AlertDialog.Builder(this).setView(card).create()
        options.forEachIndexed { i, label ->
            val selected = i == checked
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = if (selected) Glass.panel(this@SettingsActivity, 14f) else Glass.row(this@SettingsActivity)
                setPadding(dp(14f), 0, dp(14f), 0)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    Glass.tap(this)
                    dialog.dismiss()
                    onPick(i)
                }
            }
            row.addView(DotRadio(this@SettingsActivity).apply { on = selected },
                LinearLayout.LayoutParams(dp(20f), dp(20f)).apply { rightMargin = dp(14f) })
            row.addView(Glass.text(this@SettingsActivity, label, 16f, if (selected) Glass.INK else Glass.MUTED),
                LinearLayout.LayoutParams(0, dp(54f), 1f).apply { gravity = Gravity.CENTER_VERTICAL })
            card.addView(row, LinearLayout.LayoutParams(-1, dp(54f)).apply { bottomMargin = dp(4f) })
        }
        card.addView(Glass.label(this, getString(android.R.string.cancel), Glass.MUTED).apply {
            gravity = Gravity.END
            setPadding(dp(14f), dp(12f), dp(14f), dp(10f))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                Glass.tap(this)
                dialog.dismiss()
            }
        }, LinearLayout.LayoutParams(-1, -2))
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(Glass.card(this@SettingsActivity, 26f))
            setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt(), -2)
            setDimAmount(0.72f)
        }
    }

    private fun chooseYesNo(title: String, current: Boolean, onPick: (Boolean) -> Unit) {
        chooseOption(title, arrayOf(getString(R.string.setting_on), getString(R.string.setting_off)), if (current) 0 else 1) { which ->
            onPick(which == 0)
        }
    }

    // ---------------------------------------------------------------- pretend calls and blocking

    /** Who to ring as, and how soon: now, or fifteen seconds from now. */
    private fun pickFakeCall() {
        val edit = EditText(this).apply {
            hint = getString(R.string.fake_call_who)
            setText(Store.fakeName(this@SettingsActivity))
            setSingleLine()
            textSize = 18f
            setTextColor(Glass.INK)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.fake_call)
            .setMessage(R.string.fake_call_body)
            .setView(edit)
            .setPositiveButton(R.string.fake_now) { _, _ -> ringFake(edit.text.toString(), 0L) }
            .setNeutralButton(R.string.fake_in_15) { _, _ -> ringFake(edit.text.toString(), 15_000L) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** The wait itself happens on the practice-call screen, so the timer is always in sight. */
    private fun ringFake(name: String, delay: Long) {
        val who = name.trim().ifEmpty { getString(R.string.fake_default_caller) }
        Store.setFakeName(this, who)
        startActivity(FakeCallActivity.intent(this, who, delay))
    }

    private fun videoNote(): String {
        val url = Store.callUrl(this)
        return if (url.isBlank()) getString(R.string.video_uses_whatsapp) else url
    }

    /** Where the Video button goes: a Call instance's address, or one meeting link. */
    private fun pickVideoUrl() {
        val edit = EditText(this).apply {
            hint = getString(R.string.video_address_hint)
            setText(Store.callUrl(this@SettingsActivity))
            setSingleLine()
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            textSize = 16f
            setTextColor(Glass.INK)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.video_calls)
            .setMessage(R.string.video_address_note)
            .setView(edit)
            .setPositiveButton(R.string.video_save) { _, _ -> saveVideoUrl(edit.text.toString()) }
            .setNeutralButton(R.string.video_use_whatsapp) { _, _ -> saveVideoUrl("") }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun saveVideoUrl(raw: String) {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isNotEmpty() && !trimmed.startsWith("https://") && !trimmed.startsWith("http://")) {
            Toast.makeText(this, R.string.video_address_bad, Toast.LENGTH_SHORT).show()
            return
        }
        Store.setCallUrl(this, trimmed)
        refreshRows()
        DotToast.show(
            this,
            getString(if (trimmed.isEmpty()) R.string.video_uses_whatsapp else R.string.video_saved)
        )
    }

    private fun faceNote(): String =
        if (Store.facesRound(this)) getString(R.string.faces_round) else getString(R.string.faces_square)

    private fun blockedNote(): String {
        val count = Store.blocked(this).size
        return if (count == 0) getString(R.string.no_blocked) else getString(R.string.blocked_count, count)
    }

    private fun showBlocked() {
        val keys = Store.blocked(this).sorted()
        if (keys.isEmpty()) {
            Toast.makeText(this, R.string.no_blocked, Toast.LENGTH_SHORT).show()
            return
        }
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
        }
        val scroll = ScrollView(this).apply { addView(list) }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.blocked_numbers)
            .setView(scroll)
            .setNegativeButton(R.string.close, null)
            .create()
        keys.forEach { key ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8f), dp(8f), dp(4f), dp(8f))
            }
            row.addView(Glass.text(this, key, 14f, Glass.INK), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(recordingAction(getString(R.string.unblock)) {
                Store.toggleBlocked(this, key)
                dialog.dismiss()
                refreshRows()
                DotToast.show(this, getString(R.string.unblocked_toast))
            })
            list.addView(row)
            list.addView(Glass.divider(this))
        }
        dialog.show()
    }

    private fun fontNote(): String = when {
        Store.fontScale(this) < 0.95f -> getString(R.string.font_small)
        Store.fontScale(this) > 1.05f -> getString(R.string.font_large)
        else -> getString(R.string.font_default)
    }

    private fun cycleFont() {
        val next = when {
            Store.fontScale(this) < 0.95f -> 1f
            Store.fontScale(this) > 1.05f -> 0.9f
            else -> 1.12f
        }
        Store.setFontScale(this, next)
        refreshRows()
    }

    private fun announceNote(): String =
        if (Store.announceCaller(this)) getString(R.string.setting_on) else getString(R.string.setting_off)

    private fun toggleAnnounce() {
        Store.setAnnounceCaller(this, !Store.announceCaller(this))
        refreshRows()
    }

    private fun recordingsNote(): String {
        val count = CallRecorder.list(this).size
        return if (count == 0) getString(R.string.speed_dial_none)
        else getString(R.string.recordings_count, count)
    }

    // ---------------------------------------------------------------- recordings

    private fun showRecordings() {
        val files = CallRecorder.list(this)
        if (files.isEmpty()) {
            Toast.makeText(this, R.string.no_recordings, Toast.LENGTH_SHORT).show()
            return
        }
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
        }
        val scroll = ScrollView(this).apply { addView(list) }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.call_recordings)
            .setView(scroll)
            .setNegativeButton(R.string.close, null)
            .create()
        files.forEach { file ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8f), dp(8f), dp(4f), dp(8f))
            }
            row.addView(Glass.text(this, CallRecorder.title(file), 14f, Glass.INK),
                LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(recordingAction(getString(R.string.play)) { play(file) })
            row.addView(recordingAction(getString(R.string.delete), Glass.RED) {
                stopPlayer()
                CallRecorder.delete(this, file)
                dialog.dismiss()
                refreshRows()
                showRecordings()
            })
            list.addView(row)
            list.addView(Glass.divider(this))
        }
        dialog.setOnDismissListener { stopPlayer() }
        dialog.show()
    }

    private fun recordingAction(label: String, tint: Int = Glass.INK, action: () -> Unit) =
        TextView(this).apply {
            text = label
            typeface = Glass.medium(this@SettingsActivity)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(tint)
            background = Glass.panel(this@SettingsActivity, 14f)
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                Glass.tap(this)
                action()
            }
        }

    private fun play(file: File) {
        stopPlayer()
        player = runCatching {
            MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener { stopPlayer() }
                prepare()
                start()
            }
        }.getOrNull()
        if (player == null) Toast.makeText(this, R.string.recording_failed, Toast.LENGTH_SHORT).show()
    }

    private fun stopPlayer() {
        val p = player ?: return
        player = null
        runCatching { p.stop() }
        runCatching { p.release() }
    }

    private fun infoLine(text: String): View = Glass.text(this, text, 12.5f, Glass.MUTED).apply {
        setPadding(dp(58f), dp(2f), dp(16f), dp(14f))
        setLineSpacing(dp(3f).toFloat(), 1f)
    }

    private fun speedDialNote(): String {
        val sd = Store.speedDial(this)
        return if (sd.isNullOrEmpty()) getString(R.string.speed_dial_none) else getString(R.string.speed_dial_desc) + ": " + sd
    }

    private fun hapticsNote(): String = if (Store.hapticsEnabled(this)) getString(R.string.setting_on) else getString(R.string.setting_off)

    private fun vibrationNote(): String = if (Store.vibrationEnabled(this)) getString(R.string.setting_on) else getString(R.string.setting_off)

    private fun missedNotificationsNote(): String = if (Store.missedNotifications(this)) getString(R.string.setting_on) else getString(R.string.setting_off)

    private fun badgeNote(): String = if (Store.badgeEnabled(this)) getString(R.string.setting_on) else getString(R.string.setting_off)

    private fun missedSoundNote(): String =
        if (Store.missedSoundUri(this) != null) getString(R.string.missed_sound_set) else getString(R.string.speed_dial_none)

    private fun toggleMissedNotifications() {
        Store.setMissedNotifications(this, !Store.missedNotifications(this))
        if (!Store.missedNotifications(this)) MissedCalls.clear(this)
        refreshRows()
    }

    private fun toggleBadge() {
        Store.setBadgeEnabled(this, !Store.badgeEnabled(this))
        refreshRows()
    }

    private fun toggleHaptics() {
        Store.setHapticsEnabled(this, !Store.hapticsEnabled(this))
        refreshRows()
    }

    private fun toggleVibration() {
        Store.setVibrationEnabled(this, !Store.vibrationEnabled(this))
        refreshRows()
    }

    private fun cycleTheme() {
        val next = if (Store.theme(this) == "dark") "system" else "dark"
        Store.setTheme(this, next)
        refreshRows()
    }

    private fun pickSpeedDial() {
        numberPicker(getString(R.string.speed_dial_desc), Store.speedDial(this), { number ->
            Store.setSpeedDial(this, number.ifEmpty { null })
            refreshRows()
            if (number.isNotEmpty()) DotToast.show(this, getString(R.string.speed_dial_desc))
        })
    }

    /** What long-pressing 1 reaches, so it is not a hidden "1" nobody can change. */
    private fun voicemailNote(): String =
        Store.voicemail(this) ?: getString(R.string.speed_dial_none)

    private fun pickVoicemail() {
        numberPicker(getString(R.string.voicemail), Store.voicemail(this), { number ->
            Store.setVoicemail(this, number.ifEmpty { null })
            refreshRows()
        })
    }

    private fun practiceNote(): String {
        val count = FakeAlarm.pending(this).size
        return if (count == 0) getString(R.string.practice_none)
        else getString(R.string.practice_waiting, count)
    }

    /** The practice calls that are still ahead, with a way to cancel each of them in place. */
    private fun showPracticeCalls() {
        val plans = FakeAlarm.pending(this)
        if (plans.isEmpty()) {
            DotToast.show(this, getString(R.string.practice_none))
            return
        }
        val stamp = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault())
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
        }
        val scroll = ScrollView(this).apply { addView(list) }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.practice_pending)
            .setView(scroll)
            .setNegativeButton(R.string.close, null)
            .create()
        plans.forEach { plan ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            }
            val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            stack.addView(Glass.text(this@SettingsActivity, stamp.format(Date(plan.at)), 14f, Glass.INK))
            stack.addView(Glass.text(this, plan.caller, 12f, Glass.MUTED).apply { maxLines = 1 })
            row.addView(stack, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(recordingAction(getString(R.string.fake_cancel)) {
                FakeAlarm.cancel(this, plan.at)
                dialog.dismiss()
                refreshRows()
                DotToast.show(this, getString(R.string.practice_cancelled))
            })
            list.addView(row)
            list.addView(Glass.divider(this))
        }
        dialog.show()
    }

    private fun pickMissedSound() {
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            type = "audio/ringtone"
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, getString(R.string.missed_sound_desc))
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(Store.missedSoundUri(this@SettingsActivity) ?: ""))
        }
        startActivityForResult(intent, REQ_SOUND)
    }

    private fun numberPicker(title: String, initial: String?, onPick: (String) -> Unit) {
        val edit = EditText(this).apply {
            hint = getString(R.string.enter_number)
            setText(initial)
            textSize = 18f
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            setTextColor(Glass.INK)
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(edit)
            .setPositiveButton(R.string.save) { _, _ ->
                val v = edit.text?.toString()?.trim().orEmpty()
                onPick(v)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** The whole call log as a text file, written where the system picker sends it. */
    private fun pickExport() {
        val name = "dot-phone-calls-" +
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) + ".txt"
        val create = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, name)
        }
        runCatching { startActivityForResult(create, REQ_EXPORT) }
            .onFailure { Toast.makeText(this, R.string.export_failed, Toast.LENGTH_SHORT).show() }
    }

    private fun exportLog(uri: Uri) {
        Toast.makeText(this, R.string.exporting, Toast.LENGTH_SHORT).show()
        // The log is read and written on a worker; only the toast comes back to this thread.
        Thread {
            val rows = Contacts.recents(this, 5000)
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            val text = StringBuilder(getString(R.string.export_header)).append('\n')
            rows.forEach { row ->
                text.append(stamp.format(Date(row.date))).append('\t')
                    .append(logType(row.type)).append('\t')
                    .append(row.name.ifBlank { row.number }).append('\t')
                    .append(row.number).append('\t')
                    .append(row.duration).append("s\n")
            }
            val ok = runCatching {
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(text.toString().toByteArray())
                } != null
            }.getOrDefault(false)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                DotToast.show(this, getString(if (ok) R.string.export_done else R.string.export_failed))
            }
        }.start()
    }

    private fun logType(type: Int): String = when (type) {
        android.provider.CallLog.Calls.MISSED_TYPE -> getString(R.string.log_missed)
        android.provider.CallLog.Calls.OUTGOING_TYPE -> getString(R.string.log_outgoing)
        android.provider.CallLog.Calls.REJECTED_TYPE -> getString(R.string.log_declined)
        android.provider.CallLog.Calls.BLOCKED_TYPE -> getString(R.string.log_blocked)
        android.provider.CallLog.Calls.VOICEMAIL_TYPE -> getString(R.string.log_voicemail)
        else -> getString(R.string.log_incoming)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_EXPORT && resultCode == RESULT_OK) {
            data?.data?.let { exportLog(it) }
            return
        }
        if (requestCode == REQ_SOUND && resultCode == RESULT_OK) {
            val uri = data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            Store.setMissedSoundUri(this, uri?.toString())
            refreshRows()
        }
    }

    // ---------------------------------------------------------------- updates

    private fun checkForUpdates() {
        Toast.makeText(this, R.string.update_checking, Toast.LENGTH_SHORT).show()
        Updates.background {
            val latest = Updates.latest()
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (latest == null) {
                    Toast.makeText(this, R.string.update_check_failed, Toast.LENGTH_LONG).show()
                } else if (latest.versionCode <= Updates.installedCode(this)) {
                    Toast.makeText(this, getString(R.string.update_up_to_date, Updates.installedName(this)), Toast.LENGTH_LONG).show()
                } else {
                    AlertDialog.Builder(this)
                        .setTitle(getString(R.string.update_available, latest.versionName))
                        .setMessage(R.string.update_note)
                        .setPositiveButton(R.string.update_download) { _, _ -> download(latest) }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            }
        }
    }

    private fun download(release: Updates.Release) {
        Toast.makeText(this, R.string.update_downloading, Toast.LENGTH_SHORT).show()
        Updates.background {
            val apk = runCatching { Updates.download(this, release) }.getOrNull()
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (apk == null) {
                    Toast.makeText(this, R.string.update_download_failed, Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                if (Updates.canInstall(this)) {
                    installApk(apk)
                } else {
                    // Remembered so allowing installs continues the update instead of
                    // downloading the whole APK again.
                    pendingApk = apk
                    AlertDialog.Builder(this)
                        .setTitle(R.string.update_allow)
                        .setMessage(R.string.update_allow_note)
                        .setPositiveButton(R.string.open_settings) { _, _ ->
                            runCatching {
                                startActivity(
                                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
                                )
                            }
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            }
        }
    }

    /** After "allow installs from this source" the update carries on by itself. */
    private fun resumeUpdate() {
        val apk = pendingApk ?: return
        if (!Updates.canInstall(this)) return
        pendingApk = null
        if (apk.isFile) installApk(apk)
    }

    /** Copying the APK into the installer's session belongs off the main thread. */
    private fun installApk(apk: File) {
        Updates.background {
            val failed = runCatching { Updates.install(this, apk) }.exceptionOrNull()
            if (failed != null) runOnUiThread {
                if (isFinishing) return@runOnUiThread
                Toast.makeText(
                    this,
                    getString(R.string.update_install_failed, failed.message.orEmpty()),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun isDefaultDialer(): Boolean =
        getSystemService(android.telecom.TelecomManager::class.java)?.defaultDialerPackage == packageName

    private fun requestDialerRole() {
        runCatching {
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
        }.onFailure { Toast.makeText(this, R.string.role_failed, Toast.LENGTH_LONG).show() }
    }

    private companion object {
        const val REQ_ROLE = 51
        const val REQ_SOUND = 52
        const val REQ_EXPORT = 53
    }
}
