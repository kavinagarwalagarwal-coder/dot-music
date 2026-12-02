package com.dotmusic.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.io.File

/** Everything the phone remembers: the tour, the dot style, stars, and the contact photos. */
object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("dot_phone", Context.MODE_PRIVATE)

    fun onboarded(c: Context) = prefs(c).getBoolean("onboarded", false)
    fun setOnboarded(c: Context, done: Boolean) = prefs(c).edit().putBoolean("onboarded", done).apply()

    /** Draw every contact photo in white dots, Nothing style. */
    fun whiteDots(c: Context) = prefs(c).getBoolean("white_dots", false)
    fun setWhiteDots(c: Context, on: Boolean) = prefs(c).edit().putBoolean("white_dots", on).apply()

    fun starred(c: Context): Set<String> = prefs(c).getStringSet("starred", emptySet()) ?: emptySet()

    /** Returns whether the contact is starred now. */
    fun toggleStar(c: Context, key: String): Boolean {
        val next = starred(c).toMutableSet()
        val on = if (next.contains(key)) { next -= key; false } else { next += key; true }
        prefs(c).edit().putStringSet("starred", next).apply()
        return on
    }

    /**
     * The key a phone number is remembered by: digits only, last ten, so +44 7700 900123 and
     * 07700900123 are the same person. Falls back to the raw text for short codes.
     */
        fun key(number: String): String {
        val digits = number.filter { it.isDigit() }
        return when {
            digits.length >= 10 -> digits.takeLast(10)
            digits.isNotEmpty() -> digits
            else -> number.trim()
        }
    }

    /** Numbers declined before they ring, kept by [key] so a contact's numbers move together. */
    fun blocked(c: Context): Set<String> = prefs(c).getStringSet("blocked", emptySet()) ?: emptySet()

    /** Returns whether the number is blocked now. */
    fun toggleBlocked(c: Context, key: String): Boolean {
        val next = blocked(c).toMutableSet()
        val on = if (next.contains(key)) { next -= key; false } else { next += key; true }
        prefs(c).edit().putStringSet("blocked", next).apply()
        return on
    }

    /** Whatever was written about a person, kept by [key] and only on this phone. */
    fun note(c: Context, key: String): String =
        if (key.isEmpty()) "" else prefs(c).getString("note_$key", "").orEmpty()

    fun setNote(c: Context, key: String, note: String) {
        if (key.isEmpty()) return
        val edit = prefs(c).edit()
        if (note.isBlank()) edit.remove("note_$key") else edit.putString("note_$key", note.trimEnd())
        edit.apply()
    }

    fun missedNotifications(c: Context) = prefs(c).getBoolean("missed", true)
    fun setMissedNotifications(c: Context, on: Boolean) = prefs(c).edit().putBoolean("missed", on).apply()
    fun badgeEnabled(c: Context) = prefs(c).getBoolean("badge", true)
    fun setBadgeEnabled(c: Context, on: Boolean) = prefs(c).edit().putBoolean("badge", on).apply()
    fun missedSoundEnabled(c: Context) = prefs(c).getBoolean("missed_sound", true)
    fun setMissedSoundEnabled(c: Context, on: Boolean) = prefs(c).edit().putBoolean("missed_sound", on).apply()
        fun missedSoundUri(c: Context): String? = prefs(c).getString("missed_sound_uri", null)
    fun setMissedSoundUri(c: Context, uri: String?) = prefs(c).edit().putString("missed_sound_uri", uri).apply()

    /** Where Dot's video calls live: a Call instance's address, or a full meeting link. */
    fun callUrl(c: Context) = prefs(c).getString("call_url", "").orEmpty()
    fun setCallUrl(c: Context, url: String) = prefs(c).edit().putString("call_url", url).apply()
    fun hapticsEnabled(c: Context) = prefs(c).getBoolean("haptics", true)
    fun setHapticsEnabled(c: Context, on: Boolean) = prefs(c).edit().putBoolean("haptics", on).apply()
    fun vibrationEnabled(c: Context) = prefs(c).getBoolean("vibration", true)
    fun setVibrationEnabled(c: Context, on: Boolean) = prefs(c).edit().putBoolean("vibration", on).apply()
    fun theme(c: Context): String = prefs(c).getString("theme", "system") ?: "system"
    fun setTheme(c: Context, t: String) = prefs(c).edit().putString("theme", t).apply()
    fun speedDial(c: Context): String? = prefs(c).getString("speed_dial", null)
    fun setSpeedDial(c: Context, number: String?) = prefs(c).edit().putString("speed_dial", number).apply()

    /** A number pinned to a keypad key, one slot for each of 2–9. */
    fun quickDial(c: Context, digit: String): String? =
        prefs(c).getString("quick_$digit", null)?.takeIf { it.isNotBlank() }

    fun setQuickDial(c: Context, digit: String, number: String?) {
        val edit = prefs(c).edit()
        if (number.isNullOrBlank()) edit.remove("quick_$digit") else edit.putString("quick_$digit", number)
        edit.apply()
    }

    /** The number long-pressing 1 reaches once no speed dial sits on the key. */
    fun voicemail(c: Context): String? = prefs(c).getString("voicemail", null)
    fun setVoicemail(c: Context, number: String?) = prefs(c).edit().putString("voicemail", number).apply()

    /** The order the stars were put in, by contact key, one key per line. */
    fun starOrder(c: Context): List<String> =
        prefs(c).getString("star_order", "").orEmpty().split('\n').filter { it.isNotEmpty() }

    fun setStarOrder(c: Context, keys: List<String>) =
        prefs(c).edit().putString("star_order", keys.joinToString("\n")).apply()

    /** How much larger or smaller every label is drawn than its design size. */
    fun fontScale(c: Context): Float = prefs(c).getFloat("font_scale", 1f).coerceIn(0.8f, 1.25f)
    fun setFontScale(c: Context, scale: Float) = prefs(c).edit().putFloat("font_scale", scale).apply()

    /** People as a list of rows, or as a grid of faces. */
    fun peopleGrid(c: Context) = prefs(c).getBoolean("people_grid", false)
    fun setPeopleGrid(c: Context, grid: Boolean) = prefs(c).edit().putBoolean("people_grid", grid).apply()

    /** Faces drawn as dotted discs, or as squares of dots. */
    fun facesRound(c: Context) = prefs(c).getBoolean("faces_round", true)
    fun setFacesRound(c: Context, round: Boolean) = prefs(c).edit().putBoolean("faces_round", round).apply()

    /** Says who is calling out loud before you reach the phone. */
    fun announceCaller(c: Context) = prefs(c).getBoolean("announce", false)
    fun setAnnounceCaller(c: Context, on: Boolean) = prefs(c).edit().putBoolean("announce", on).apply()

    /** The name the practice call rings with, remembered between times. */
    fun fakeName(c: Context): String = prefs(c).getString("fake_name", "") ?: ""
    fun setFakeName(c: Context, name: String) = prefs(c).edit().putString("fake_name", name).apply()

    /** The 5-second clip spoken as a greeting when a practice call is answered. */
    fun greetingFile(c: Context): File = File(c.filesDir, "greeting.m4a")

    fun hasGreeting(c: Context): Boolean {
        val f = greetingFile(c)
        return f.exists() && f.length() > 0L
    }

    /** The last call-log filter the recents page was left on. */
    fun logFilter(c: Context): Int = prefs(c).getInt("log_filter", 0)
    fun setLogFilter(c: Context, filter: Int) = prefs(c).edit().putInt("log_filter", filter).apply()

}

/**
 * Photos chosen inside Dot for a contact, kept in the app's own storage so they can be turned into
 * the dot record the call screen shows. Keyed by [Store.key], so they follow the number.
 */
object ContactPhotos {
    private const val MAX_EDGE = 512
    private val cache = android.util.LruCache<String, Bitmap>(24)

    private fun dir(c: Context) = File(c.filesDir, "contact_photos").apply { mkdirs() }

    private fun file(c: Context, key: String) =
        File(dir(c), Integer.toHexString(key.hashCode()) + ".jpg")

    fun has(c: Context, key: String) = key.isNotEmpty() && file(c, key).exists()

    fun load(c: Context, key: String): Bitmap? {
        if (key.isEmpty()) return null
        cache.get(key)?.let { return it }
        return runCatching {
            val bitmap = BitmapFactory.decodeFile(file(c, key).absolutePath)
            if (bitmap != null) cache.put(key, bitmap)
            bitmap
        }.getOrNull()
    }

    /** Centre-crops to a square, scales it down and writes it as a JPEG. */
    fun save(c: Context, key: String, source: Bitmap): Boolean = runCatching {
        val side = minOf(source.width, source.height)
        val square = Bitmap.createBitmap(
            source,
            (source.width - side) / 2,
            (source.height - side) / 2,
            side, side
        )
        val edge = minOf(side, MAX_EDGE)
        val scaled = if (edge == side) square else Bitmap.createScaledBitmap(square, edge, edge, true)
        file(c, key).outputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        val kept = runCatching { scaled.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        if (scaled !== source && scaled !== square) scaled.recycle()
        if (square !== source) square.recycle()
        // Avatars of the old photo are stale now, so the whole small cache goes.
        cache.evictAll()
        if (kept != null) cache.put(key, kept)
        true
    }.getOrDefault(false)

    fun clear(c: Context, key: String) {
        cache.evictAll()
        runCatching { file(c, key).delete() }
    }

    fun clearAll(c: Context) {
        cache.evictAll()
        runCatching { dir(c).listFiles()?.forEach { it.delete() } }
    }

    /** A decoded bitmap from a picked image, sampled so a 40MP photo doesn't blow up the heap. */
    fun decode(c: Context, uri: android.net.Uri): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_EDGE && bounds.outHeight / (sample * 2) >= MAX_EDGE) sample *= 2
        c.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }.getOrNull()

    /** The photo as a small dot disc, for lists and cards. */
    fun avatar(c: Context, key: String, sizePx: Int, mono: Boolean = false): Bitmap? {
        val source = load(c, key) ?: return null
        val round = Store.facesRound(c)
        val cacheKey = "avatar|$key|$sizePx|$mono|$round"
        cache.get(cacheKey)?.let { return it }
        val art = DotArt.cover(source, n = 19, size = sizePx, mono = mono, disc = round)
        cache.put(cacheKey, art)
        return art
    }

    /** A dot disc drawn from a bitmap that isn't stored (an address-book photo, say). */
    fun dotsOf(source: Bitmap, sizePx: Int, mono: Boolean = false, disc: Boolean = true): Bitmap =
        DotArt.cover(source, n = 19, size = sizePx, mono = mono, disc = disc)

    /**
     * The face of someone with no photo: their initial in the dot face inside a hairline ring.
     * Every screen starts from this same source, so the person looks the same in a list and on the
     * call screen instead of each screen inventing its own placeholder.
     */
    fun initialSource(c: Context, label: String, sizePx: Int = 256, mono: Boolean = false): Bitmap {
        val letter = label.trim().firstOrNull()?.uppercase().orEmpty().ifEmpty { "#" }
        val cacheKey = "initial-src|$letter|$sizePx|$mono"
        cache.get(cacheKey)?.let { return it }
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = sizePx * 0.012f
            color = Glass.withAlpha(Color.WHITE, 60)
        }
        canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx * 0.44f, ring)
        val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Glass.doto(c)
            textSize = sizePx * 0.5f
            color = if (mono) Color.WHITE else Glass.withAlpha(Glass.BLUE, 235)
            textAlign = Paint.Align.CENTER
        }
        val metrics = glyph.fontMetrics
        canvas.drawText(letter, sizePx / 2f, sizePx / 2f - (metrics.ascent + metrics.descent) / 2f, glyph)
        cache.put(cacheKey, out)
        return out
    }

    /** The initial as the dot disc the lists draw for a face. */
    fun initial(c: Context, key: String, label: String, sizePx: Int, mono: Boolean = false): Bitmap {
        val round = Store.facesRound(c)
        val cacheKey = "initial|$key|$label|$sizePx|$mono|$round"
        cache.get(cacheKey)?.let { return it }
        val art = DotArt.cover(initialSource(c, label, mono = mono), n = 19, size = sizePx, mono = mono, disc = round)
        cache.put(cacheKey, art)
        return art
    }
}
