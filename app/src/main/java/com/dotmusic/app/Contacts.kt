package com.dotmusic.app

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract

/** One number of one person. Lists show each number separately, the way a dialer should. */
data class Person(
    val key: String,
    val name: String,
    val number: String,
    val photoUri: String?
)

/** One person, with all of their numbers. The People tab shows this instead of one row per number. */
data class ContactGroup(
    val key: String,
    val name: String,
    val numbers: List<String>,
    val photoUri: String?
) {
    val mainNumber: String get() = numbers.firstOrNull() ?: ""
    val mainKey: String get() = Store.key(mainNumber)
}

/** Reading the address book, plus the name behind a number. Both block, so call them off the UI. */
object Contacts {
    fun load(context: Context, limit: Int = 800): List<Person> {
        val out = ArrayList<Person>()
        runCatching {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.PHOTO_URI
            )
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection, null, null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC"
            )?.use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                // A photo is nice to have: a provider that has no photo column still lists the number.
                val photoIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.PHOTO_URI)
                val seen = HashSet<String>()
                while (cursor.moveToNext() && out.size < limit) {
                    val number = cursor.getString(numberIndex).orEmpty().trim()
                    if (number.isBlank()) continue
                    if (!seen.add(number.filter { it.isDigit() })) continue
                    out += Person(
                        key = Store.key(number),
                        name = cursor.getString(nameIndex).orEmpty().trim().ifBlank { number },
                        number = number,
                        photoUri = if (photoIndex >= 0) cursor.getString(photoIndex) else null
                    )
                }
            }
        }
        return out
    }

    fun nameFor(context: Context, number: String): String? {
        if (number.isBlank()) return null
        return runCatching {
            context.contentResolver.query(
                Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()
    }

    fun personFor(context: Context, number: String): Person? {
        if (number.isBlank()) return null
        return runCatching {
            context.contentResolver.query(
                Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
                arrayOf(
                    ContactsContract.PhoneLookup.DISPLAY_NAME,
                    ContactsContract.PhoneLookup.PHOTO_URI
                ),
                null, null, null
            )?.use { cursor ->
                if (!cursor.moveToFirst()) null
                else Person(
                    key = Store.key(number),
                    name = cursor.getString(0).orEmpty().ifBlank { number },
                    number = number,
                    photoUri = cursor.getString(1)
                )
            }
        }.getOrNull()
    }

    /** Reading the address book once, grouped by contact id. Both block, so call them off the UI. */
    fun contacts(context: Context, limit: Int = 400): List<ContactGroup> {
        val out = ArrayList<ContactGroup>()
        runCatching {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.PHOTO_URI
            )
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection, null, null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC"
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val photoIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.PHOTO_URI)
                val idToNumbers = linkedMapOf<Long, MutableList<String>>()
                val idToName = mutableMapOf<Long, String>()
                val idToPhoto = mutableMapOf<Long, String?>()
                while (cursor.moveToNext() && idToNumbers.size < limit) {
                    val id = cursor.getLong(idIndex)
                    val name = cursor.getString(nameIndex).orEmpty().trim().ifBlank { " " }
                    val number = cursor.getString(numberIndex).orEmpty().trim()
                    if (number.isBlank()) continue
                    if (Store.key(number).isEmpty()) continue
                    val photo = if (photoIndex >= 0) cursor.getString(photoIndex) else null
                    idToNumbers.getOrPut(id) { mutableListOf() }.add(number)
                    idToName.putIfAbsent(id, name)
                    idToPhoto.putIfAbsent(id, photo?.takeUnless { it.isBlank() })
                }
                idToNumbers.forEach { (id, nums) ->
                    val mainNumber = nums.first()
                    out.add(
                        ContactGroup(
                            Store.key(mainNumber),
                            idToName[id] ?: "",
                            nums.toList(),
                            idToPhoto[id]
                        )
                    )
                }
            }
        }
        return out
    }

    /** A recently called person, as the call log knows them, with how long the call lasted. */
    data class Recent(
        val name: String,
        val number: String,
        val type: Int,
        val date: Long,
        val photoUri: String?,
        val duration: Long = 0L,
        val sim: String? = null
    ) {
        val key: String get() = Store.key(number)
    }

    /**
     * The call log, newest first. The SIM label is not a column on every phone, and asking a
     * provider for a column it does not have throws, so the wider query is tried first and the
     * plain one used when it is refused: a label is never worth an empty call list.
     */
    fun recents(context: Context, limit: Int = 80): List<Recent> {
        val plain = arrayOf(
            android.provider.CallLog.Calls.NUMBER,
            android.provider.CallLog.Calls.CACHED_NAME,
            android.provider.CallLog.Calls.TYPE,
            android.provider.CallLog.Calls.DATE,
            android.provider.CallLog.Calls.CACHED_PHOTO_URI,
            android.provider.CallLog.Calls.DURATION
        )
        return read(context, plain + "phone_account_label", limit)
            ?: read(context, plain, limit)
            ?: emptyList()
    }

    /** One pass over the call log, or null when the phone refused the query outright. */
    private fun read(context: Context, columns: Array<String>, limit: Int): List<Recent>? = runCatching {
        val out = ArrayList<Recent>()
        context.contentResolver.query(
            android.provider.CallLog.Calls.CONTENT_URI,
            columns,
            null, null, "${android.provider.CallLog.Calls.DATE} DESC"
        )?.use { cursor ->
            val numberIndex = cursor.getColumnIndexOrThrow(android.provider.CallLog.Calls.NUMBER)
            val nameIndex = cursor.getColumnIndexOrThrow(android.provider.CallLog.Calls.CACHED_NAME)
            val typeIndex = cursor.getColumnIndexOrThrow(android.provider.CallLog.Calls.TYPE)
            val dateIndex = cursor.getColumnIndexOrThrow(android.provider.CallLog.Calls.DATE)
            // The cached photo is not on every phone's log provider, so a missing column leaves
            // the row without a photo instead of emptying the whole recents list.
            val photoIndex = cursor.getColumnIndex(android.provider.CallLog.Calls.CACHED_PHOTO_URI)
            val durationIndex = cursor.getColumnIndex(android.provider.CallLog.Calls.DURATION)
            val simIndex = cursor.getColumnIndex("phone_account_label")
            while (cursor.moveToNext() && out.size < limit) {
                val number = cursor.getString(numberIndex).orEmpty()
                if (number.isBlank()) continue
                out += Recent(
                    name = cursor.getString(nameIndex).orEmpty(),
                    number = number,
                    type = cursor.getInt(typeIndex),
                    date = cursor.getLong(dateIndex),
                    photoUri = if (photoIndex >= 0) cursor.getString(photoIndex) else null,
                    duration = if (durationIndex >= 0) cursor.getLong(durationIndex) else 0L,
                    sim = if (simIndex >= 0) cursor.getString(simIndex)?.takeUnless { it.isBlank() } else null
                )
            }
        }
        out
    }.getOrNull()
}
