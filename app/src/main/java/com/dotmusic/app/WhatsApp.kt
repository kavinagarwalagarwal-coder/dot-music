package com.dotmusic.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.widget.Toast

/**
 * WhatsApp keeps a hidden row in the address book for each of its call types, and opening that row
 * is the only supported way to start a video call from another app. If the row is missing (WhatsApp
 * not installed, or the number is not one of its contacts) this opens the chat instead and says so.
 */
object WhatsApp {
    private const val VIDEO_CALL = "vnd.android.cursor.item/vnd.com.whatsapp.video.call"
    private const val PACKAGE = "com.whatsapp"

    fun videoCall(activity: Activity, number: String) {
        val digits = number.filter { it.isDigit() }
        if (digits.length < 6) {
            Toast.makeText(activity, R.string.no_video_for_number, Toast.LENGTH_SHORT).show()
            return
        }
        val last = digits.takeLast(9)
        // The address book needs READ_CONTACTS, so it is read off the main thread.
        Thread {
            val rowId = dataRowFor(activity, last)
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (rowId != null && openVideoCall(activity, rowId)) return@runOnUiThread
                openChat(activity, digits)
            }
        }.start()
    }

    private fun dataRowFor(activity: Activity, last: String): Long? {
        val projection = arrayOf(
            ContactsContract.Data._ID,
            ContactsContract.Data.DATA1,
            ContactsContract.Data.DATA3
        )
        val rows = runCatching {
            activity.contentResolver.query(
                ContactsContract.Data.CONTENT_URI, projection,
                "${ContactsContract.Data.MIMETYPE} = ?", arrayOf(VIDEO_CALL), null
            )?.use { cursor ->
                val idAt = cursor.getColumnIndex(ContactsContract.Data._ID)
                val oneAt = cursor.getColumnIndex(ContactsContract.Data.DATA1)
                val threeAt = cursor.getColumnIndex(ContactsContract.Data.DATA3)
                val found = ArrayList<Long>()
                while (cursor.moveToNext()) {
                    val one = if (oneAt >= 0) cursor.getString(oneAt).orEmpty().filter { it.isDigit() } else ""
                    val three = if (threeAt >= 0) cursor.getString(threeAt).orEmpty().filter { it.isDigit() } else ""
                    val hit = (one.length >= 9 && one.endsWith(last)) || (three.length >= 9 && three.endsWith(last))
                    if (hit) found += cursor.getLong(idAt)
                }
                found
            }
        }.getOrNull()
        return rows?.firstOrNull()
    }

    private fun openVideoCall(activity: Activity, rowId: Long): Boolean {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse("content://com.android.contacts/data/$rowId"), VIDEO_CALL)
            setPackage(PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(activity.packageManager) == null) return false
        return runCatching { activity.startActivity(intent) }.isSuccess
    }

    private fun openChat(activity: Activity, digits: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits")).apply {
            setPackage(PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching { activity.startActivity(intent) }.isSuccess
        Toast.makeText(
            activity,
            if (opened) R.string.whatsapp_video_hint else R.string.no_whatsapp,
            Toast.LENGTH_LONG
        ).show()
    }
}
