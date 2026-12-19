package com.messageredirect.app.logic

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

/**
 * Matches notification sender titles (saved contact names) and Person URIs against the
 * user's configured phone number.
 *
 * - Always checks `tel:` Person URIs even when READ_CONTACTS is not granted.
 * - When READ_CONTACTS is granted, resolves contact lookup URIs and PhoneLookup display names
 *   locally on-device so messages from saved contacts never bypass the rule.
 */
object ContactMatcher {

    fun hasReadContactsPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Returns a non-null canonical sender string if the notification matches [configuredSender],
     * or null if it does not match.
     *
     * Returning [configuredSender] (or the matched phone number from a `tel:` / contact URI)
     * ensures deduplication matches SmsRedirectReceiver even when the notification shows a name.
     */
    fun matchAndResolveSender(
        context: Context,
        notificationSender: String,
        personUri: String?,
        configuredSender: String
    ): String? {
        // 1. Direct match (phone number, DLT sender ID, or exact name typed by user).
        if (PhoneNumberMatcher.matches(notificationSender, configuredSender)) {
            return notificationSender
        }

        // 2. Direct tel: URI attached to MessagingStyle Person (works without READ_CONTACTS).
        if (!personUri.isNullOrBlank() && personUri.startsWith("tel:", ignoreCase = true)) {
            val telNumber = Uri.decode(personUri.substring(4))
            if (PhoneNumberMatcher.matches(telNumber, configuredSender)) {
                return telNumber
            }
        }

        // Only perform Contacts lookups for numeric phone rules when READ_CONTACTS is granted.
        if (PhoneNumberMatcher.isAlphanumericSender(configuredSender)) return null
        if (!hasReadContactsPermission(context)) return null

        // 3. Exact contact URI match (distinguishes two contacts with the same display name).
        if (!personUri.isNullOrBlank() && personUri.startsWith("content://", ignoreCase = true)) {
            val contactNumbers = lookupPhoneNumbersForContactUri(context, personUri)
            val matchedNumber = contactNumbers.firstOrNull {
                PhoneNumberMatcher.matches(it, configuredSender)
            }
            if (matchedNumber != null) {
                return matchedNumber
            }
        }

        // 4. Saved contact display name match via PhoneLookup (handles notifications without Person URI).
        val cleanTitle = notificationSender.trim()
        if (cleanTitle.isNotEmpty()) {
            val savedNames = lookupContactNamesForPhone(context, configuredSender)
            if (savedNames.any { it.equals(cleanTitle, ignoreCase = true) }) {
                return configuredSender
            }
        }

        return null
    }

    /**
     * Resolves distinct saved contact display names for [phoneNumber] when READ_CONTACTS is granted.
     */
    fun lookupContactNamesForPhone(context: Context, phoneNumber: String): List<String> {
        if (!hasReadContactsPermission(context)) return emptyList()
        if (phoneNumber.isBlank() || PhoneNumberMatcher.isAlphanumericSender(phoneNumber)) {
            return emptyList()
        }

        val normalized = PhoneNumberMatcher.normalizePhoneNumber(phoneNumber)
        if (normalized.count { it.isDigit() } < 3) return emptyList()

        return runCatching {
            val lookupUri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(normalized)
            )
            val names = linkedSetOf<String>()
            context.contentResolver.query(
                lookupUri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val nameCol = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                if (nameCol >= 0) {
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(nameCol)?.trim()
                        if (!name.isNullOrEmpty()) {
                            names.add(name)
                        }
                    }
                }
            }
            names.toList()
        }.getOrDefault(emptyList())
    }

    private fun lookupPhoneNumbersForContactUri(
        context: Context,
        rawContactUri: String
    ): List<String> {
        return runCatching {
            val resolver = context.contentResolver
            val parsed = Uri.parse(rawContactUri)
            val resolvedUri = ContactsContract.Contacts.lookupContact(resolver, parsed) ?: return emptyList()

            val contactId = resolver.query(
                resolvedUri,
                arrayOf(ContactsContract.Contacts._ID),
                null,
                null,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(ContactsContract.Contacts._ID)
                if (idCol >= 0 && cursor.moveToFirst()) cursor.getLong(idCol) else null
            } ?: return emptyList()

            val numbers = mutableListOf<String>()
            resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                arrayOf(contactId.toString()),
                null
            )?.use { cursor ->
                val numCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (numCol >= 0) {
                    while (cursor.moveToNext()) {
                        val num = cursor.getString(numCol)?.trim()
                        if (!num.isNullOrEmpty()) {
                            numbers.add(num)
                        }
                    }
                }
            }
            numbers
        }.getOrDefault(emptyList())
    }
}
