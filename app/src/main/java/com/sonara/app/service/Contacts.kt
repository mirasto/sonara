package com.sonara.app.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup

/**
 * Look up one number at a time in the phone's contacts.
 * Android sends calls from contacts to the filter only when this permission is granted.
 */
object Contacts {
    fun granted(context: Context) =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Return the contact name, or null if the number is not a contact. Throw if the lookup fails. */
    fun name(context: Context, number: String): String? {
        if (number.none { it.isDigit() } || !granted(context)) return null
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return requireNotNull(context.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null))
            .use { if (it.moveToFirst()) it.getString(0) ?: number else null }
    }

    /** Let the call through when contacts cannot be read. A missed call is worse than an unwanted one. */
    fun containsOrUnknown(context: Context, number: String): Boolean =
        runCatching { name(context, number) != null }.getOrDefault(true)
}
