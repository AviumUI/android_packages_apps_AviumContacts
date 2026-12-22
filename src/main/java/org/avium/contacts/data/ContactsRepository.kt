/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.data

import android.accounts.AccountManager
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.Groups
import android.provider.ContactsContract.RawContacts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import org.avium.contacts.R

class ContactsRepository(private val context: Context) {

    private val resolver = context.contentResolver

    fun observeContactsChanges(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        runCatching {
            resolver.registerContentObserver(Contacts.CONTENT_URI, true, observer)
            resolver.registerContentObserver(Groups.CONTENT_URI, true, observer)
        }
        awaitClose {
            runCatching { resolver.unregisterContentObserver(observer) }
        }
    }

    suspend fun loadContacts(): List<ContactSummary> = withContext(Dispatchers.IO) {
        val contactsMap = LinkedHashMap<Long, ContactSummary>()

        val projection = arrayOf(
            Contacts._ID,
            Contacts.LOOKUP_KEY,
            Contacts.DISPLAY_NAME_PRIMARY,
            Contacts.PHOTO_THUMBNAIL_URI,
            Contacts.PHOTO_URI,
            Contacts.STARRED,
            Contacts.HAS_PHONE_NUMBER,
            Contacts.SORT_KEY_PRIMARY,
        )

        resolver.query(
            Contacts.CONTENT_URI,
            projection,
            null,
            null,
            "${Contacts.SORT_KEY_PRIMARY} COLLATE LOCALIZED ASC",
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(Contacts._ID)
            val lookupIdx = cursor.getColumnIndexOrThrow(Contacts.LOOKUP_KEY)
            val nameIdx = cursor.getColumnIndexOrThrow(Contacts.DISPLAY_NAME_PRIMARY)
            val thumbIdx = cursor.getColumnIndexOrThrow(Contacts.PHOTO_THUMBNAIL_URI)
            val photoIdx = cursor.getColumnIndexOrThrow(Contacts.PHOTO_URI)
            val starredIdx = cursor.getColumnIndexOrThrow(Contacts.STARRED)
            val hasPhoneIdx = cursor.getColumnIndexOrThrow(Contacts.HAS_PHONE_NUMBER)
            val sortIdx = cursor.getColumnIndexOrThrow(Contacts.SORT_KEY_PRIMARY)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                val lookup = cursor.getString(lookupIdx) ?: ""
                val name = cursor.getString(nameIdx)?.trim().orEmpty()
                val sortKey = cursor.getString(sortIdx)?.trim().orEmpty().ifEmpty { name }
                contactsMap[id] = ContactSummary(
                    id = id,
                    lookupKey = lookup,
                    displayName = name,
                    photoThumbUri = cursor.getString(thumbIdx),
                    photoUri = cursor.getString(photoIdx),
                    starred = cursor.getInt(starredIdx) == 1,
                    hasPhoneNumber = cursor.getInt(hasPhoneIdx) > 0,
                    sortKey = sortKey,
                    sectionLetter = computeSectionLetter(sortKey, name),
                )
            }
        }

        if (contactsMap.isEmpty()) return@withContext emptyList()

        // Batch-enrich phones, emails, companies, and group memberships in one Data query
        val phonesByContact = HashMap<Long, MutableList<Pair<String, Boolean>>>()
        val emailsByContact = HashMap<Long, MutableList<Pair<String, Boolean>>>()
        val companyByContact = HashMap<Long, String>()
        val groupsByContact = HashMap<Long, MutableSet<Long>>()

        val dataSelection = "${Data.MIMETYPE} IN (?, ?, ?, ?)"
        val dataArgs = arrayOf(
            Phone.CONTENT_ITEM_TYPE,
            Email.CONTENT_ITEM_TYPE,
            Organization.CONTENT_ITEM_TYPE,
            GroupMembership.CONTENT_ITEM_TYPE,
        )
        resolver.query(
            Data.CONTENT_URI,
            arrayOf(
                Data.CONTACT_ID,
                Data.MIMETYPE,
                Data.DATA1,
                Data.IS_SUPER_PRIMARY,
                Data.IS_PRIMARY,
            ),
            dataSelection,
            dataArgs,
            null,
        )?.use { cursor ->
            val cidIdx = cursor.getColumnIndexOrThrow(Data.CONTACT_ID)
            val mimeIdx = cursor.getColumnIndexOrThrow(Data.MIMETYPE)
            val data1Idx = cursor.getColumnIndexOrThrow(Data.DATA1)
            val superPriIdx = cursor.getColumnIndexOrThrow(Data.IS_SUPER_PRIMARY)
            val priIdx = cursor.getColumnIndexOrThrow(Data.IS_PRIMARY)

            while (cursor.moveToNext()) {
                val cid = cursor.getLong(cidIdx)
                if (!contactsMap.containsKey(cid)) continue
                val mime = cursor.getString(mimeIdx) ?: continue
                val data1 = cursor.getString(data1Idx)?.trim().orEmpty()
                if (data1.isEmpty()) continue
                val isPrimary = cursor.getInt(superPriIdx) == 1 || cursor.getInt(priIdx) == 1

                when (mime) {
                    Phone.CONTENT_ITEM_TYPE -> {
                        phonesByContact.getOrPut(cid) { mutableListOf() }.add(data1 to isPrimary)
                    }
                    Email.CONTENT_ITEM_TYPE -> {
                        emailsByContact.getOrPut(cid) { mutableListOf() }.add(data1 to isPrimary)
                    }
                    Organization.CONTENT_ITEM_TYPE -> {
                        if (!companyByContact.containsKey(cid)) {
                            companyByContact[cid] = data1
                        }
                    }
                    GroupMembership.CONTENT_ITEM_TYPE -> {
                        data1.toLongOrNull()?.let { gid ->
                            groupsByContact.getOrPut(cid) { mutableSetOf() }.add(gid)
                        }
                    }
                }
            }
        }

        // Batch-enrich accounts per contact (ordered so editable raw contacts take precedence)
        val accountByContact = HashMap<Long, Pair<String?, String?>>()
        val allAccountsByContact = HashMap<Long, MutableSet<Pair<String?, String?>>>()
        resolver.query(
            RawContacts.CONTENT_URI,
            arrayOf(RawContacts.CONTACT_ID, RawContacts.ACCOUNT_NAME, RawContacts.ACCOUNT_TYPE),
            "${RawContacts.DELETED} = 0",
            null,
            "${RawContacts.RAW_CONTACT_IS_READ_ONLY} ASC, ${RawContacts._ID} ASC",
        )?.use { cursor ->
            val cidIdx = cursor.getColumnIndexOrThrow(RawContacts.CONTACT_ID)
            val nameIdx = cursor.getColumnIndexOrThrow(RawContacts.ACCOUNT_NAME)
            val typeIdx = cursor.getColumnIndexOrThrow(RawContacts.ACCOUNT_TYPE)
            while (cursor.moveToNext()) {
                val cid = cursor.getLong(cidIdx)
                if (!contactsMap.containsKey(cid)) continue
                val pair = cursor.getString(nameIdx) to cursor.getString(typeIdx)
                allAccountsByContact.getOrPut(cid) { LinkedHashSet() }.add(pair)
                if (!accountByContact.containsKey(cid)) {
                    accountByContact[cid] = pair
                }
            }
        }

        contactsMap.values.map { summary ->
            val phones = phonesByContact[summary.id].orEmpty()
            val emails = emailsByContact[summary.id].orEmpty()
            val acc = accountByContact[summary.id]
            summary.copy(
                primaryPhone = phones.firstOrNull { it.second }?.first ?: phones.firstOrNull()?.first,
                primaryEmail = emails.firstOrNull { it.second }?.first ?: emails.firstOrNull()?.first,
                allPhones = phones.map { it.first }.distinct(),
                allEmails = emails.map { it.first }.distinct(),
                company = companyByContact[summary.id],
                accountName = acc?.first,
                accountType = acc?.second,
                allAccounts = allAccountsByContact[summary.id]?.toSet() ?: emptySet(),
                groupIds = groupsByContact[summary.id]?.toSet() ?: emptySet(),
            )
        }
    }

    suspend fun resolveContactIdFromUri(uri: Uri): Long? = withContext(Dispatchers.IO) {
        runCatching {
            val lookupUri = Contacts.lookupContact(resolver, uri)
            if (lookupUri != null) {
                return@runCatching ContentUris.parseId(lookupUri)
            }
            val segments = uri.pathSegments
            when {
                segments.contains("raw_contacts") -> {
                    val rawId = ContentUris.parseId(uri)
                    resolver.query(
                        RawContacts.CONTENT_URI,
                        arrayOf(RawContacts.CONTACT_ID),
                        "${RawContacts._ID} = ?",
                        arrayOf(rawId.toString()),
                        null,
                    )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                }
                segments.contains("data") -> {
                    val dataId = ContentUris.parseId(uri)
                    resolver.query(
                        Data.CONTENT_URI,
                        arrayOf(Data.CONTACT_ID),
                        "${Data._ID} = ?",
                        arrayOf(dataId.toString()),
                        null,
                    )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                }
                else -> {
                    resolver.query(
                        uri,
                        arrayOf(Contacts._ID),
                        null,
                        null,
                        null,
                    )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                }
            }
        }.getOrNull()
    }

    suspend fun loadContactDetail(
        contactId: Long,
        lookupKey: String? = null,
        cachedGroups: List<ContactGroup>? = null,
    ): ContactDetail? = withContext(Dispatchers.IO) {
        val resolvedId = if (!lookupKey.isNullOrBlank()) {
            runCatching {
                val uri = Contacts.getLookupUri(contactId, lookupKey)
                Contacts.lookupContact(resolver, uri)?.let { ContentUris.parseId(it) }
            }.getOrNull() ?: contactId
        } else {
            contactId
        }

        var displayName = ""
        var actualLookup = lookupKey.orEmpty()
        var photoUri: String? = null
        var starred = false
        var exists = false

        resolver.query(
            ContentUris.withAppendedId(Contacts.CONTENT_URI, resolvedId),
            arrayOf(
                Contacts.LOOKUP_KEY,
                Contacts.DISPLAY_NAME_PRIMARY,
                Contacts.PHOTO_URI,
                Contacts.STARRED,
            ),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                exists = true
                actualLookup = cursor.getString(0).orEmpty()
                displayName = cursor.getString(1)?.trim().orEmpty()
                photoUri = cursor.getString(2)
                starred = cursor.getInt(3) == 1
            }
        }
        if (!exists) return@withContext null

        // Pick primary editable raw contact
        var rawContactId = -1L
        var accountName: String? = null
        var accountType: String? = null
        resolver.query(
            RawContacts.CONTENT_URI,
            arrayOf(
                RawContacts._ID,
                RawContacts.ACCOUNT_NAME,
                RawContacts.ACCOUNT_TYPE,
                RawContacts.RAW_CONTACT_IS_READ_ONLY,
            ),
            "${RawContacts.CONTACT_ID} = ? AND ${RawContacts.DELETED} = 0",
            arrayOf(resolvedId.toString()),
            "${RawContacts.RAW_CONTACT_IS_READ_ONLY} ASC, ${RawContacts._ID} ASC",
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                rawContactId = cursor.getLong(0)
                accountName = cursor.getString(1)
                accountType = cursor.getString(2)
            }
        }

        var structuredDisplayName = ""
        var prefix = ""
        var givenName = ""
        var middleName = ""
        var familyName = ""
        var suffix = ""
        var company = ""
        var title = ""
        var website = ""
        var birthday = ""
        var notes = ""
        var hasEditableName = false
        var hasEditableOrg = false
        var hasEditableWebsite = false
        var hasEditableBirthday = false
        var hasEditableNotes = false
        val phones = mutableListOf<PhoneEntry>()
        val emails = mutableListOf<EmailEntry>()
        val addresses = mutableListOf<AddressEntry>()
        val groupIds = linkedSetOf<Long>()

        resolver.query(
            Data.CONTENT_URI,
            arrayOf(
                Data._ID,
                Data.RAW_CONTACT_ID,
                Data.MIMETYPE,
                Data.DATA1,
                Data.DATA2,
                Data.DATA3,
                Data.DATA4,
                Data.DATA5,
                Data.DATA6,
                Data.IS_SUPER_PRIMARY,
                Data.IS_PRIMARY,
            ),
            "${Data.CONTACT_ID} = ?",
            arrayOf(resolvedId.toString()),
            "${Data.IS_SUPER_PRIMARY} DESC, ${Data.IS_PRIMARY} DESC, ${Data._ID} ASC",
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(Data._ID)
            val rawIdIdx = cursor.getColumnIndexOrThrow(Data.RAW_CONTACT_ID)
            val mimeIdx = cursor.getColumnIndexOrThrow(Data.MIMETYPE)
            val d1Idx = cursor.getColumnIndexOrThrow(Data.DATA1)
            val d2Idx = cursor.getColumnIndexOrThrow(Data.DATA2)
            val d3Idx = cursor.getColumnIndexOrThrow(Data.DATA3)
            val d4Idx = cursor.getColumnIndexOrThrow(Data.DATA4)
            val d5Idx = cursor.getColumnIndexOrThrow(Data.DATA5)
            val d6Idx = cursor.getColumnIndexOrThrow(Data.DATA6)
            val spIdx = cursor.getColumnIndexOrThrow(Data.IS_SUPER_PRIMARY)

            while (cursor.moveToNext()) {
                val dataId = cursor.getLong(idIdx)
                val rowRawId = cursor.getLong(rawIdIdx)
                val isEditableRow = (rawContactId <= 0L || rowRawId == rawContactId)
                val mime = cursor.getString(mimeIdx) ?: continue
                val d1 = cursor.getString(d1Idx)?.trim().orEmpty()
                val d2 = cursor.getString(d2Idx)?.trim().orEmpty()
                val d3 = cursor.getString(d3Idx)?.trim().orEmpty()
                val d4 = cursor.getString(d4Idx)?.trim().orEmpty()
                val d5 = cursor.getString(d5Idx)?.trim().orEmpty()
                val d6 = cursor.getString(d6Idx)?.trim().orEmpty()
                val isSuperPrimary = cursor.getInt(spIdx) == 1

                when (mime) {
                    StructuredName.CONTENT_ITEM_TYPE -> {
                        val hasAnyPart = d1.isNotEmpty() || d2.isNotEmpty() || d3.isNotEmpty() ||
                            d4.isNotEmpty() || d5.isNotEmpty() || d6.isNotEmpty()
                        if (hasAnyPart && (isEditableRow || (!hasEditableName && structuredDisplayName.isEmpty() && givenName.isEmpty() && familyName.isEmpty()))) {
                            structuredDisplayName = d1
                            givenName = d2
                            familyName = d3
                            prefix = d4
                            middleName = d5
                            suffix = d6
                            if (isEditableRow) hasEditableName = true
                        }
                    }
                    Phone.CONTENT_ITEM_TYPE -> {
                        if (d1.isNotEmpty()) {
                            val type = cursor.getInt(d2Idx)
                            val label = d3.ifEmpty { null }
                            val normalized = d1.filter { it.isDigit() || it == '+' }
                            val duplicate = phones.any {
                                if (normalized.isNotEmpty()) {
                                    it.number.filter { c -> c.isDigit() || c == '+' } == normalized
                                } else {
                                    it.number == d1
                                }
                            }
                            if (!duplicate || isEditableRow) {
                                if (duplicate && isEditableRow) {
                                    phones.removeAll {
                                        if (normalized.isNotEmpty()) {
                                            it.number.filter { c -> c.isDigit() || c == '+' } == normalized
                                        } else {
                                            it.number == d1
                                        }
                                    }
                                }
                                phones.add(
                                    PhoneEntry(
                                        dataId = dataId,
                                        rawContactId = rowRawId,
                                        number = d1,
                                        type = if (type == 0) Phone.TYPE_MOBILE else type,
                                        customLabel = label,
                                        isSuperPrimary = isSuperPrimary,
                                    ),
                                )
                            }
                        }
                    }
                    Email.CONTENT_ITEM_TYPE -> {
                        if (d1.isNotEmpty()) {
                            val type = cursor.getInt(d2Idx)
                            val label = d3.ifEmpty { null }
                            val duplicate = emails.any { it.address.equals(d1, ignoreCase = true) }
                            if (!duplicate || isEditableRow) {
                                if (duplicate && isEditableRow) {
                                    emails.removeAll { it.address.equals(d1, ignoreCase = true) }
                                }
                                emails.add(
                                    EmailEntry(
                                        dataId = dataId,
                                        rawContactId = rowRawId,
                                        address = d1,
                                        type = if (type == 0) Email.TYPE_HOME else type,
                                        customLabel = label,
                                        isSuperPrimary = isSuperPrimary,
                                    ),
                                )
                            }
                        }
                    }
                    Organization.CONTENT_ITEM_TYPE -> {
                        if ((d1.isNotEmpty() || d4.isNotEmpty()) && (isEditableRow || (!hasEditableOrg && company.isEmpty() && title.isEmpty()))) {
                            company = d1
                            title = d4
                            if (isEditableRow) hasEditableOrg = true
                        }
                    }
                    StructuredPostal.CONTENT_ITEM_TYPE -> {
                        if (d1.isNotEmpty()) {
                            val type = cursor.getInt(d2Idx)
                            val label = d3.ifEmpty { null }
                            val duplicate = addresses.any { it.formattedAddress.equals(d1, ignoreCase = true) }
                            if (!duplicate || isEditableRow) {
                                if (duplicate && isEditableRow) {
                                    addresses.removeAll { it.formattedAddress.equals(d1, ignoreCase = true) }
                                }
                                addresses.add(
                                    AddressEntry(
                                        dataId = dataId,
                                        rawContactId = rowRawId,
                                        formattedAddress = d1,
                                        type = if (type == 0) StructuredPostal.TYPE_HOME else type,
                                        customLabel = label,
                                    ),
                                )
                            }
                        }
                    }
                    Website.CONTENT_ITEM_TYPE -> {
                        if (d1.isNotEmpty() && (isEditableRow || (!hasEditableWebsite && website.isEmpty()))) {
                            website = d1
                            if (isEditableRow) hasEditableWebsite = true
                        }
                    }
                    Event.CONTENT_ITEM_TYPE -> {
                        val eventType = cursor.getInt(d2Idx)
                        if (eventType == Event.TYPE_BIRTHDAY && d1.isNotEmpty() &&
                            (isEditableRow || (!hasEditableBirthday && birthday.isEmpty()))
                        ) {
                            birthday = d1
                            if (isEditableRow) hasEditableBirthday = true
                        }
                    }
                    Note.CONTENT_ITEM_TYPE -> {
                        if (d1.isNotEmpty() && (isEditableRow || (!hasEditableNotes && notes.isEmpty()))) {
                            notes = d1
                            if (isEditableRow) hasEditableNotes = true
                        }
                    }
                    GroupMembership.CONTENT_ITEM_TYPE -> {
                        d1.toLongOrNull()?.let { groupIds.add(it) }
                    }
                }
            }
        }

        // Load high-res photo bytes if available
        val photoBytes = runCatching {
            val contactUri = ContentUris.withAppendedId(Contacts.CONTENT_URI, resolvedId)
            Contacts.openContactPhotoInputStream(resolver, contactUri, true)?.use { it.readBytes() }
        }.getOrNull()

        // Resolve group titles
        val groupTitles = if (groupIds.isNotEmpty()) {
            val allGroups = cachedGroups ?: loadGroups()
            allGroups.filter { it.id in groupIds }.map { it.title }
        } else {
            emptyList()
        }

        ContactDetail(
            id = resolvedId,
            lookupKey = actualLookup,
            rawContactId = rawContactId,
            displayName = displayName,
            structuredDisplayName = structuredDisplayName,
            prefix = prefix,
            givenName = givenName,
            middleName = middleName,
            familyName = familyName,
            suffix = suffix,
            photoUri = photoUri,
            photoBytes = photoBytes,
            starred = starred,
            accountName = accountName,
            accountType = accountType,
            phones = phones,
            emails = emails,
            addresses = addresses,
            company = company,
            title = title,
            website = website,
            birthday = birthday,
            notes = notes,
            groupIds = groupIds,
            groupTitles = groupTitles,
        )
    }

    suspend fun saveContact(draft: ContactDraft): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            if (draft.isEditing) {
                val contactId = draft.contactId!!
                val rawId = draft.rawContactId!!
                updateExistingContact(rawId, draft)
                PhotoCache.invalidate(contactId)
                contactId
            } else {
                createNewContact(draft)
            }
        }
    }

    private fun createNewContact(draft: ContactDraft): Long {
        val ops = ArrayList<ContentProviderOperation>()

        // 0: Insert RawContact (null/null = Local Device account; both must be non-blank or both null)
        val normAccName = draft.accountName?.takeIf { it.isNotBlank() }
        val normAccType = draft.accountType?.takeIf { it.isNotBlank() }
        val hasSyncedAccount = normAccName != null && normAccType != null
        ops.add(
            ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                .withValue(RawContacts.ACCOUNT_NAME, if (hasSyncedAccount) normAccName else null)
                .withValue(RawContacts.ACCOUNT_TYPE, if (hasSyncedAccount) normAccType else null)
                .build(),
        )

        // StructuredName
        val displayName = draft.buildDisplayName()
        if (displayName.isNotBlank() || draft.givenName.isNotBlank() || draft.familyName.isNotBlank()) {
            ops.add(
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(StructuredName.DISPLAY_NAME, displayName)
                    .withValue(StructuredName.PREFIX, draft.prefix.trim().ifEmpty { null })
                    .withValue(StructuredName.GIVEN_NAME, draft.givenName.trim().ifEmpty { null })
                    .withValue(StructuredName.MIDDLE_NAME, draft.middleName.trim().ifEmpty { null })
                    .withValue(StructuredName.FAMILY_NAME, draft.familyName.trim().ifEmpty { null })
                    .withValue(StructuredName.SUFFIX, draft.suffix.trim().ifEmpty { null })
                    .build(),
            )
        }

        // Phones
        draft.phones.filter { it.number.isNotBlank() }.forEachIndexed { idx, phone ->
            ops.add(
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                    .withValue(Phone.NUMBER, phone.number.trim())
                    .withValue(Phone.TYPE, phone.type)
                    .withValue(Phone.LABEL, if (phone.type == Phone.TYPE_CUSTOM) phone.customLabel else null)
                    .withValue(Data.IS_PRIMARY, if (idx == 0) 1 else 0)
                    .withValue(Data.IS_SUPER_PRIMARY, if (idx == 0) 1 else 0)
                    .build(),
            )
        }

        // Emails
        draft.emails.filter { it.address.isNotBlank() }.forEachIndexed { idx, email ->
            ops.add(
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Email.CONTENT_ITEM_TYPE)
                    .withValue(Email.ADDRESS, email.address.trim())
                    .withValue(Email.TYPE, email.type)
                    .withValue(Email.LABEL, if (email.type == Email.TYPE_CUSTOM) email.customLabel else null)
                    .withValue(Data.IS_PRIMARY, if (idx == 0) 1 else 0)
                    .withValue(Data.IS_SUPER_PRIMARY, if (idx == 0) 1 else 0)
                    .build(),
            )
        }

        // Organization
        if (draft.company.isNotBlank() || draft.title.isNotBlank()) {
            ops.add(
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Organization.CONTENT_ITEM_TYPE)
                    .withValue(Organization.COMPANY, draft.company.trim().ifEmpty { null })
                    .withValue(Organization.TITLE, draft.title.trim().ifEmpty { null })
                    .withValue(Organization.TYPE, Organization.TYPE_WORK)
                    .build(),
            )
        }

        // Addresses
        draft.addresses.filter { it.formattedAddress.isNotBlank() }.forEach { addr ->
            ops.add(
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, StructuredPostal.CONTENT_ITEM_TYPE)
                    .withValue(StructuredPostal.FORMATTED_ADDRESS, addr.formattedAddress.trim())
                    .withValue(StructuredPostal.TYPE, addr.type)
                    .withValue(
                        StructuredPostal.LABEL,
                        if (addr.type == StructuredPostal.TYPE_CUSTOM) addr.customLabel else null,
                    )
                    .build(),
            )
        }

        // Website
        if (draft.website.isNotBlank()) {
            ops.add(
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Website.CONTENT_ITEM_TYPE)
                    .withValue(Website.URL, draft.website.trim())
                    .withValue(Website.TYPE, Website.TYPE_OTHER)
                    .build(),
            )
        }

        // Birthday
        if (draft.birthday.isNotBlank()) {
            ops.add(
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Event.CONTENT_ITEM_TYPE)
                    .withValue(Event.START_DATE, draft.birthday.trim())
                    .withValue(Event.TYPE, Event.TYPE_BIRTHDAY)
                    .build(),
            )
        }

        // Notes
        if (draft.notes.isNotBlank()) {
            ops.add(
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Note.CONTENT_ITEM_TYPE)
                    .withValue(Note.NOTE, draft.notes.trim())
                    .build(),
            )
        }

        // Groups
        draft.selectedGroupIds.forEach { groupId ->
            ops.add(
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, GroupMembership.CONTENT_ITEM_TYPE)
                    .withValue(GroupMembership.GROUP_ROW_ID, groupId)
                    .build(),
            )
        }

        // Photo
        draft.photoBytes?.takeIf { it.isNotEmpty() }?.let { bytes ->
            ops.add(
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Photo.CONTENT_ITEM_TYPE)
                    .withValue(Photo.PHOTO, bytes)
                    .build(),
            )
        }

        val results = resolver.applyBatch(ContactsContract.AUTHORITY, ops)
        val rawUri = results.firstOrNull()?.uri ?: error("RawContact insert returned null uri")
        val rawId = ContentUris.parseId(rawUri)
        return resolver.query(
            RawContacts.CONTENT_URI,
            arrayOf(RawContacts.CONTACT_ID),
            "${RawContacts._ID} = ?",
            arrayOf(rawId.toString()),
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else -1L
        } ?: -1L
    }

    private fun updateExistingContact(rawContactId: Long, draft: ContactDraft) {
        val ops = ArrayList<ContentProviderOperation>()

        // 1. StructuredName (single row)
        val nameDisplay = draft.buildDisplayName()
        val hasName = nameDisplay.isNotBlank() || draft.givenName.isNotBlank() || draft.familyName.isNotBlank()
        val existingNameId = findSingleDataRowId(rawContactId, StructuredName.CONTENT_ITEM_TYPE)
        if (hasName) {
            val builder = if (existingNameId != null) {
                ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                    .withSelection("${Data._ID} = ?", arrayOf(existingNameId.toString()))
            } else {
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValue(Data.RAW_CONTACT_ID, rawContactId)
                    .withValue(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
            }
            ops.add(
                builder
                    .withValue(StructuredName.DISPLAY_NAME, nameDisplay)
                    .withValue(StructuredName.PREFIX, draft.prefix.trim().ifEmpty { null })
                    .withValue(StructuredName.GIVEN_NAME, draft.givenName.trim().ifEmpty { null })
                    .withValue(StructuredName.MIDDLE_NAME, draft.middleName.trim().ifEmpty { null })
                    .withValue(StructuredName.FAMILY_NAME, draft.familyName.trim().ifEmpty { null })
                    .withValue(StructuredName.SUFFIX, draft.suffix.trim().ifEmpty { null })
                    .build(),
            )
        } else if (existingNameId != null) {
            ops.add(deleteDataRowOp(existingNameId))
        }

        // 2. Phones (multi-row diff; leave untouched rows from other RawContacts alone)
        val existingPhoneIds = findDataRowIds(rawContactId, Phone.CONTENT_ITEM_TYPE)
        val validPhones = draft.phones.filter { it.number.isNotBlank() }
        val keptPhoneIds = mutableSetOf<Long>()
        var editablePhoneIdx = 0
        validPhones.forEach { phone ->
            val dataId = phone.dataId
            if (dataId != null && dataId in existingPhoneIds) {
                val idx = editablePhoneIdx++
                keptPhoneIds.add(dataId)
                ops.add(
                    ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                        .withSelection("${Data._ID} = ?", arrayOf(dataId.toString()))
                        .withValue(Phone.NUMBER, phone.number.trim())
                        .withValue(Phone.TYPE, phone.type)
                        .withValue(Phone.LABEL, if (phone.type == Phone.TYPE_CUSTOM) phone.customLabel else null)
                        .withValue(Data.IS_PRIMARY, if (idx == 0) 1 else 0)
                        .withValue(Data.IS_SUPER_PRIMARY, if (idx == 0) 1 else 0)
                        .build(),
                )
            } else if (phone.rawContactId != null && phone.rawContactId != rawContactId) {
                // Belongs to another aggregated RawContact and was not modified; do not duplicate
            } else {
                val idx = editablePhoneIdx++
                ops.add(
                    ContentProviderOperation.newInsert(Data.CONTENT_URI)
                        .withValue(Data.RAW_CONTACT_ID, rawContactId)
                        .withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                        .withValue(Phone.NUMBER, phone.number.trim())
                        .withValue(Phone.TYPE, phone.type)
                        .withValue(Phone.LABEL, if (phone.type == Phone.TYPE_CUSTOM) phone.customLabel else null)
                        .withValue(Data.IS_PRIMARY, if (idx == 0) 1 else 0)
                        .withValue(Data.IS_SUPER_PRIMARY, if (idx == 0) 1 else 0)
                        .build(),
                )
            }
        }
        existingPhoneIds.filterNot { it in keptPhoneIds }.forEach { ops.add(deleteDataRowOp(it)) }

        // 3. Emails (multi-row diff; leave untouched rows from other RawContacts alone)
        val existingEmailIds = findDataRowIds(rawContactId, Email.CONTENT_ITEM_TYPE)
        val validEmails = draft.emails.filter { it.address.isNotBlank() }
        val keptEmailIds = mutableSetOf<Long>()
        var editableEmailIdx = 0
        validEmails.forEach { email ->
            val dataId = email.dataId
            if (dataId != null && dataId in existingEmailIds) {
                val idx = editableEmailIdx++
                keptEmailIds.add(dataId)
                ops.add(
                    ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                        .withSelection("${Data._ID} = ?", arrayOf(dataId.toString()))
                        .withValue(Email.ADDRESS, email.address.trim())
                        .withValue(Email.TYPE, email.type)
                        .withValue(Email.LABEL, if (email.type == Email.TYPE_CUSTOM) email.customLabel else null)
                        .withValue(Data.IS_PRIMARY, if (idx == 0) 1 else 0)
                        .withValue(Data.IS_SUPER_PRIMARY, if (idx == 0) 1 else 0)
                        .build(),
                )
            } else if (email.rawContactId != null && email.rawContactId != rawContactId) {
                // Belongs to another aggregated RawContact and was not modified; do not duplicate
            } else {
                val idx = editableEmailIdx++
                ops.add(
                    ContentProviderOperation.newInsert(Data.CONTENT_URI)
                        .withValue(Data.RAW_CONTACT_ID, rawContactId)
                        .withValue(Data.MIMETYPE, Email.CONTENT_ITEM_TYPE)
                        .withValue(Email.ADDRESS, email.address.trim())
                        .withValue(Email.TYPE, email.type)
                        .withValue(Email.LABEL, if (email.type == Email.TYPE_CUSTOM) email.customLabel else null)
                        .withValue(Data.IS_PRIMARY, if (idx == 0) 1 else 0)
                        .withValue(Data.IS_SUPER_PRIMARY, if (idx == 0) 1 else 0)
                        .build(),
                )
            }
        }
        existingEmailIds.filterNot { it in keptEmailIds }.forEach { ops.add(deleteDataRowOp(it)) }

        // 4. Organization (single row)
        val existingOrgId = findSingleDataRowId(rawContactId, Organization.CONTENT_ITEM_TYPE)
        if (draft.company.isNotBlank() || draft.title.isNotBlank()) {
            val builder = if (existingOrgId != null) {
                ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                    .withSelection("${Data._ID} = ?", arrayOf(existingOrgId.toString()))
            } else {
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValue(Data.RAW_CONTACT_ID, rawContactId)
                    .withValue(Data.MIMETYPE, Organization.CONTENT_ITEM_TYPE)
            }
            ops.add(
                builder
                    .withValue(Organization.COMPANY, draft.company.trim().ifEmpty { null })
                    .withValue(Organization.TITLE, draft.title.trim().ifEmpty { null })
                    .withValue(Organization.TYPE, Organization.TYPE_WORK)
                    .build(),
            )
        } else if (existingOrgId != null) {
            ops.add(deleteDataRowOp(existingOrgId))
        }

        // 5. Addresses (multi-row diff; leave untouched rows from other RawContacts alone)
        val existingAddrIds = findDataRowIds(rawContactId, StructuredPostal.CONTENT_ITEM_TYPE)
        val validAddresses = draft.addresses.filter { it.formattedAddress.isNotBlank() }
        val keptAddrIds = mutableSetOf<Long>()
        validAddresses.forEach { addr ->
            val dataId = addr.dataId
            if (dataId != null && dataId in existingAddrIds) {
                keptAddrIds.add(dataId)
                ops.add(
                    ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                        .withSelection("${Data._ID} = ?", arrayOf(dataId.toString()))
                        .withValue(StructuredPostal.FORMATTED_ADDRESS, addr.formattedAddress.trim())
                        .withValue(StructuredPostal.TYPE, addr.type)
                        .withValue(
                            StructuredPostal.LABEL,
                            if (addr.type == StructuredPostal.TYPE_CUSTOM) addr.customLabel else null,
                        )
                        .build(),
                )
            } else if (addr.rawContactId != null && addr.rawContactId != rawContactId) {
                // Belongs to another aggregated RawContact and was not modified; do not duplicate
            } else {
                ops.add(
                    ContentProviderOperation.newInsert(Data.CONTENT_URI)
                        .withValue(Data.RAW_CONTACT_ID, rawContactId)
                        .withValue(Data.MIMETYPE, StructuredPostal.CONTENT_ITEM_TYPE)
                        .withValue(StructuredPostal.FORMATTED_ADDRESS, addr.formattedAddress.trim())
                        .withValue(StructuredPostal.TYPE, addr.type)
                        .withValue(
                            StructuredPostal.LABEL,
                            if (addr.type == StructuredPostal.TYPE_CUSTOM) addr.customLabel else null,
                        )
                        .build(),
                )
            }
        }
        existingAddrIds.filterNot { it in keptAddrIds }.forEach { ops.add(deleteDataRowOp(it)) }

        // 6. Website (single row)
        val existingWebId = findSingleDataRowId(rawContactId, Website.CONTENT_ITEM_TYPE)
        if (draft.website.isNotBlank()) {
            val builder = if (existingWebId != null) {
                ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                    .withSelection("${Data._ID} = ?", arrayOf(existingWebId.toString()))
            } else {
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValue(Data.RAW_CONTACT_ID, rawContactId)
                    .withValue(Data.MIMETYPE, Website.CONTENT_ITEM_TYPE)
            }
            ops.add(
                builder
                    .withValue(Website.URL, draft.website.trim())
                    .withValue(Website.TYPE, Website.TYPE_OTHER)
                    .build(),
            )
        } else if (existingWebId != null) {
            ops.add(deleteDataRowOp(existingWebId))
        }

        // 7. Birthday Event (single row for TYPE_BIRTHDAY)
        val existingBdayId = findBirthdayDataRowId(rawContactId)
        if (draft.birthday.isNotBlank()) {
            val builder = if (existingBdayId != null) {
                ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                    .withSelection("${Data._ID} = ?", arrayOf(existingBdayId.toString()))
            } else {
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValue(Data.RAW_CONTACT_ID, rawContactId)
                    .withValue(Data.MIMETYPE, Event.CONTENT_ITEM_TYPE)
            }
            ops.add(
                builder
                    .withValue(Event.START_DATE, draft.birthday.trim())
                    .withValue(Event.TYPE, Event.TYPE_BIRTHDAY)
                    .build(),
            )
        } else if (existingBdayId != null) {
            ops.add(deleteDataRowOp(existingBdayId))
        }

        // 8. Notes (single row)
        val existingNoteId = findSingleDataRowId(rawContactId, Note.CONTENT_ITEM_TYPE)
        if (draft.notes.isNotBlank()) {
            val builder = if (existingNoteId != null) {
                ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                    .withSelection("${Data._ID} = ?", arrayOf(existingNoteId.toString()))
            } else {
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValue(Data.RAW_CONTACT_ID, rawContactId)
                    .withValue(Data.MIMETYPE, Note.CONTENT_ITEM_TYPE)
            }
            ops.add(builder.withValue(Note.NOTE, draft.notes.trim()).build())
        } else if (existingNoteId != null) {
            ops.add(deleteDataRowOp(existingNoteId))
        }

        // 9. Group Memberships (diff)
        val existingMemberships = findGroupMembershipRows(rawContactId)
        val existingGroupIds = existingMemberships.values.toSet()
        existingMemberships.forEach { (dataId, gid) ->
            if (gid !in draft.selectedGroupIds) {
                ops.add(deleteDataRowOp(dataId))
            }
        }
        draft.selectedGroupIds.forEach { gid ->
            if (gid !in existingGroupIds) {
                ops.add(
                    ContentProviderOperation.newInsert(Data.CONTENT_URI)
                        .withValue(Data.RAW_CONTACT_ID, rawContactId)
                        .withValue(Data.MIMETYPE, GroupMembership.CONTENT_ITEM_TYPE)
                        .withValue(GroupMembership.GROUP_ROW_ID, gid)
                        .build(),
                )
            }
        }

        // 10. Photo (only touched when explicitly modified by user)
        if (draft.photoChanged) {
            val existingPhotoIds = findDataRowIds(rawContactId, Photo.CONTENT_ITEM_TYPE)
            val bytes = draft.photoBytes?.takeIf { it.isNotEmpty() }
            if (bytes != null) {
                val primaryPhotoId = existingPhotoIds.firstOrNull()
                val builder = if (primaryPhotoId != null) {
                    ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                        .withSelection("${Data._ID} = ?", arrayOf(primaryPhotoId.toString()))
                } else {
                    ContentProviderOperation.newInsert(Data.CONTENT_URI)
                        .withValue(Data.RAW_CONTACT_ID, rawContactId)
                        .withValue(Data.MIMETYPE, Photo.CONTENT_ITEM_TYPE)
                }
                ops.add(builder.withValue(Photo.PHOTO, bytes).build())
                existingPhotoIds.drop(1).forEach { ops.add(deleteDataRowOp(it)) }
            } else {
                existingPhotoIds.forEach { ops.add(deleteDataRowOp(it)) }
            }
        }

        if (ops.isNotEmpty()) {
            resolver.applyBatch(ContactsContract.AUTHORITY, ops)
        }
    }

    suspend fun setStarred(contactId: Long, starred: Boolean): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val values = ContentValues().apply {
                put(Contacts.STARRED, if (starred) 1 else 0)
            }
            val updated = resolver.update(
                ContentUris.withAppendedId(Contacts.CONTENT_URI, contactId),
                values,
                null,
                null,
            )
            updated > 0
        }.getOrDefault(false)
    }

    suspend fun deleteContacts(contactIds: Set<Long>): Int = withContext(Dispatchers.IO) {
        if (contactIds.isEmpty()) return@withContext 0
        runCatching {
            var totalDeleted = 0
            // Chunk well below ContactsProvider's 500-op yield limit and SQLite's 999 bind limit
            contactIds.chunked(BATCH_CHUNK_SIZE).forEach { chunk ->
                val ops = ArrayList<ContentProviderOperation>(chunk.size)
                chunk.forEach { cid ->
                    ops.add(
                        ContentProviderOperation.newDelete(RawContacts.CONTENT_URI)
                            .withSelection("${RawContacts.CONTACT_ID} = ?", arrayOf(cid.toString()))
                            .withYieldAllowed(true)
                            .build(),
                    )
                }
                val results = resolver.applyBatch(ContactsContract.AUTHORITY, ops)
                totalDeleted += results.count { (it.count ?: 0) > 0 }
                chunk.forEach { PhotoCache.invalidate(it) }
            }
            totalDeleted
        }.getOrDefault(0)
    }

    suspend fun loadAccounts(): List<ContactAccount> = withContext(Dispatchers.IO) {
        val seen = LinkedHashSet<Pair<String?, String?>>()
        val result = mutableListOf<ContactAccount>()

        // Always include local Device account
        seen.add(null to null)
        result.add(
            ContactAccount(
                name = null,
                type = null,
                displayName = context.getString(R.string.device_account),
                isLocal = true,
            ),
        )

        // Discover accounts from RawContacts
        runCatching {
            resolver.query(
                RawContacts.CONTENT_URI,
                arrayOf(RawContacts.ACCOUNT_NAME, RawContacts.ACCOUNT_TYPE),
                "${RawContacts.DELETED} = 0",
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0)
                    val type = cursor.getString(1)
                    if (!name.isNullOrBlank() && !type.isNullOrBlank() && seen.add(name to type)) {
                        result.add(
                            ContactAccount(
                                name = name,
                                type = type,
                                displayName = name,
                                isLocal = false,
                            ),
                        )
                    }
                }
            }
        }

        // Also include AccountManager accounts if available
        runCatching {
            val manager = AccountManager.get(context)
            manager.accounts.forEach { acc ->
                if (acc.name.isNotBlank() && acc.type.isNotBlank() && seen.add(acc.name to acc.type)) {
                    result.add(
                        ContactAccount(
                            name = acc.name,
                            type = acc.type,
                            displayName = acc.name,
                            isLocal = false,
                        ),
                    )
                }
            }
        }

        result
    }

    suspend fun loadGroups(): List<ContactGroup> = withContext(Dispatchers.IO) {
        val groups = mutableListOf<ContactGroup>()
        runCatching {
            resolver.query(
                Groups.CONTENT_SUMMARY_URI,
                arrayOf(
                    Groups._ID,
                    Groups.TITLE,
                    Groups.ACCOUNT_NAME,
                    Groups.ACCOUNT_TYPE,
                    Groups.SUMMARY_COUNT,
                    Groups.GROUP_IS_READ_ONLY,
                    Groups.DELETED,
                    Groups.AUTO_ADD,
                    Groups.FAVORITES,
                ),
                "${Groups.DELETED} = 0",
                null,
                "${Groups.TITLE} COLLATE LOCALIZED ASC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(Groups._ID)
                val titleIdx = cursor.getColumnIndexOrThrow(Groups.TITLE)
                val accNameIdx = cursor.getColumnIndexOrThrow(Groups.ACCOUNT_NAME)
                val accTypeIdx = cursor.getColumnIndexOrThrow(Groups.ACCOUNT_TYPE)
                val countIdx = cursor.getColumnIndex(Groups.SUMMARY_COUNT)
                val roIdx = cursor.getColumnIndex(Groups.GROUP_IS_READ_ONLY)
                val autoIdx = cursor.getColumnIndex(Groups.AUTO_ADD)
                val favIdx = cursor.getColumnIndex(Groups.FAVORITES)

                while (cursor.moveToNext()) {
                    val title = cursor.getString(titleIdx)?.trim().orEmpty()
                    if (title.isEmpty()) continue
                    val isAuto = autoIdx >= 0 && cursor.getInt(autoIdx) == 1
                    val isFav = favIdx >= 0 && cursor.getInt(favIdx) == 1
                    if (isAuto || isFav) continue
                    groups.add(
                        ContactGroup(
                            id = cursor.getLong(idIdx),
                            title = title,
                            accountName = cursor.getString(accNameIdx),
                            accountType = cursor.getString(accTypeIdx),
                            memberCount = if (countIdx >= 0) cursor.getInt(countIdx) else 0,
                            readOnly = roIdx >= 0 && cursor.getInt(roIdx) == 1,
                        ),
                    )
                }
            }
        }
        groups
    }

    suspend fun createGroup(
        title: String,
        accountName: String? = null,
        accountType: String? = null,
    ): Long? = withContext(Dispatchers.IO) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return@withContext null
        runCatching {
            val normAccName = accountName?.takeIf { it.isNotBlank() }
            val normAccType = accountType?.takeIf { it.isNotBlank() }
            val values = ContentValues().apply {
                put(Groups.TITLE, trimmed)
                put(Groups.GROUP_VISIBLE, 1)
                if (normAccName != null && normAccType != null) {
                    put(Groups.ACCOUNT_NAME, normAccName)
                    put(Groups.ACCOUNT_TYPE, normAccType)
                }
            }
            val uri = resolver.insert(Groups.CONTENT_URI, values) ?: return@runCatching null
            ContentUris.parseId(uri)
        }.getOrNull()
    }

    suspend fun deleteGroup(groupId: Long): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val uri = ContentUris.withAppendedId(Groups.CONTENT_URI, groupId)
            resolver.delete(uri, null, null) > 0
        }.getOrDefault(false)
    }

    fun buildContactUri(contactId: Long, lookupKey: String): Uri {
        return if (lookupKey.isNotBlank()) {
            Contacts.getLookupUri(contactId, lookupKey)
        } else {
            ContentUris.withAppendedId(Contacts.CONTENT_URI, contactId)
        }
    }

    fun buildPhoneUri(dataId: Long): Uri = ContentUris.withAppendedId(Phone.CONTENT_URI, dataId)

    fun buildEmailUri(dataId: Long): Uri = ContentUris.withAppendedId(Email.CONTENT_URI, dataId)

    fun buildDataUri(dataId: Long): Uri = ContentUris.withAppendedId(Data.CONTENT_URI, dataId)

    private fun findSingleDataRowId(rawContactId: Long, mimeType: String): Long? {
        return resolver.query(
            Data.CONTENT_URI,
            arrayOf(Data._ID),
            "${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?",
            arrayOf(rawContactId.toString(), mimeType),
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }

    private fun findBirthdayDataRowId(rawContactId: Long): Long? {
        return resolver.query(
            Data.CONTENT_URI,
            arrayOf(Data._ID),
            "${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ? AND ${Event.TYPE} = ?",
            arrayOf(rawContactId.toString(), Event.CONTENT_ITEM_TYPE, Event.TYPE_BIRTHDAY.toString()),
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }

    private fun findDataRowIds(rawContactId: Long, mimeType: String): Set<Long> {
        val ids = mutableSetOf<Long>()
        resolver.query(
            Data.CONTENT_URI,
            arrayOf(Data._ID),
            "${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?",
            arrayOf(rawContactId.toString(), mimeType),
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                ids.add(cursor.getLong(0))
            }
        }
        return ids
    }

    private fun findGroupMembershipRows(rawContactId: Long): Map<Long, Long> {
        val result = HashMap<Long, Long>()
        resolver.query(
            Data.CONTENT_URI,
            arrayOf(Data._ID, GroupMembership.GROUP_ROW_ID),
            "${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?",
            arrayOf(rawContactId.toString(), GroupMembership.CONTENT_ITEM_TYPE),
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val dataId = cursor.getLong(0)
                val gid = cursor.getLong(1)
                result[dataId] = gid
            }
        }
        return result
    }

    private fun deleteDataRowOp(dataId: Long): ContentProviderOperation {
        return ContentProviderOperation.newDelete(Data.CONTENT_URI)
            .withSelection("${Data._ID} = ?", arrayOf(dataId.toString()))
            .build()
    }

    companion object {
        private const val BATCH_CHUNK_SIZE = 100

        fun computeSectionLetter(sortKey: String, fallbackName: String): String {
            val source = sortKey.ifBlank { fallbackName }.trim()
            if (source.isEmpty()) return "#"
            val first = source.first().uppercaseChar()
            return if (first in 'A'..'Z') first.toString() else "#"
        }
    }
}
