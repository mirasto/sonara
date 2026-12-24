package com.sonara.app.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.CallLog.Calls
import android.provider.ContactsContract.CommonDataKinds.Phone

data class RecentCall(val number: String, val name: String, val time: Long, val type: Int)

/** Numbers the user picks for the call lists. Read only on request; nothing here is stored. */
object CallHistory {
    private const val MAX_NUMBERS = 100
    internal val columns = arrayOf(Calls.NUMBER, Calls.CACHED_NAME, Calls.DATE, Calls.TYPE, Calls.NUMBER_PRESENTATION)

    fun granted(context: Context) =
        context.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED

    /** Return the latest call for each number, newest first. */
    fun recent(context: Context): List<RecentCall> =
        requireNotNull(context.contentResolver.query(Calls.CONTENT_URI, columns, null, null, "${Calls.DATE} DESC")).use(::read)

    internal fun read(cursor: Cursor): List<RecentCall> {
        val calls = LinkedHashMap<String, RecentCall>()
        while (calls.size < MAX_NUMBERS && cursor.moveToNext()) {
            val number = cursor.getString(0).orEmpty()
            val digits = number.filter { it.isDigit() }
            // Hidden and unknown callers have no usable number.
            if (cursor.getInt(4) != Calls.PRESENTATION_ALLOWED || digits.length < 3) continue
            calls.putIfAbsent(digits.takeLast(9),
                RecentCall(number, cursor.getString(1).orEmpty(), cursor.getLong(2), cursor.getInt(3)))
        }
        return calls.values.toList()
    }

    /** Read the number chosen in the system contact picker, which grants access to that entry only. */
    fun pickedContact(context: Context, uri: Uri): Pair<String, String>? =
        context.contentResolver.query(uri, arrayOf(Phone.NUMBER, Phone.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0).orEmpty() to it.getString(1).orEmpty() else null
        }
}
