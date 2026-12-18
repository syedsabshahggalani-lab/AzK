package com.example.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

data class ContactEntry(
    val name: String,
    val phoneNumber: String
)

object ContactLookupHelper {

    fun hasReadContactsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED

    /**
     * Resolves a contact URI returned by the system Contact Picker (`PickVisualMedia`-style
     * zero-permission `ACTION_PICK` on `Phone.CONTENT_TYPE` or `PickContact`).
     */
    fun readPickedPhoneContact(context: Context, contactUri: Uri): ContactEntry? {
        return try {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            context.contentResolver.query(contactUri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val num = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                    if (num.isNotBlank() || name.isNotBlank()) {
                        ContactEntry(name = name.ifBlank { num }, phoneNumber = num)
                    } else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Searches contacts by name ONLY when READ_CONTACTS runtime permission is explicitly granted.
     */
    fun findContactsByName(context: Context, query: String): List<ContactEntry> {
        if (!hasReadContactsPermission(context) || query.isBlank()) return emptyList()
        val results = mutableListOf<ContactEntry>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("%${query.trim()}%")
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext() && results.size < 8) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val number = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                    if (number.isNotBlank()) {
                        results += ContactEntry(name = name.ifBlank { number }, phoneNumber = number)
                    }
                }
            }
        } catch (_: Exception) {
            // Gracefully return empty list if contacts provider is unavailable
        }
        return results.distinctBy { it.phoneNumber }
    }
}
