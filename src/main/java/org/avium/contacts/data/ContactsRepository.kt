/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.data

import android.accounts.AccountManager
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.icu.text.Transliterator
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.BlockedNumberContract
import android.provider.ContactsContract
import android.util.Log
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

        val indexedUri = Contacts.CONTENT_URI.buildUpon()
            .appendQueryParameter(Contacts.EXTRA_ADDRESS_BOOK_INDEX, "true")
            .build()

        runCatching {
            resolver.query(
                indexedUri,
                projection,
                null,
                null,
                "${Contacts.SORT_KEY_PRIMARY} ASC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(Contacts._ID)
                val lookupIdx = cursor.getColumnIndexOrThrow(Contacts.LOOKUP_KEY)
                val nameIdx = cursor.getColumnIndexOrThrow(Contacts.DISPLAY_NAME_PRIMARY)
                val thumbIdx = cursor.getColumnIndexOrThrow(Contacts.PHOTO_THUMBNAIL_URI)
                val photoIdx = cursor.getColumnIndexOrThrow(Contacts.PHOTO_URI)
                val starredIdx = cursor.getColumnIndexOrThrow(Contacts.STARRED)
                val hasPhoneIdx = cursor.getColumnIndexOrThrow(Contacts.HAS_PHONE_NUMBER)
                val sortIdx = cursor.getColumnIndexOrThrow(Contacts.SORT_KEY_PRIMARY)

                val bucketLabels = buildProviderBucketLabels(cursor.extras, cursor.count)
                var rowIndex = 0

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIdx)
                    val lookup = cursor.getString(lookupIdx) ?: ""
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val sortKey = cursor.getString(sortIdx)?.trim().orEmpty().ifEmpty { name }
                    val providerLabel = bucketLabels?.getOrNull(rowIndex)
                    rowIndex++
                    val indexInfo = computePinyinIndexInfo(
                        displayName = name,
                        sortKey = sortKey,
                        providerLabel = providerLabel,
                    )
                    contactsMap[id] = ContactSummary(
                        id = id,
                        lookupKey = lookup,
                        displayName = name,
                        photoThumbUri = cursor.getString(thumbIdx),
                        photoUri = cursor.getString(photoIdx),
                        starred = cursor.getInt(starredIdx) == 1,
                        hasPhoneNumber = cursor.getInt(hasPhoneIdx) > 0,
                        sortKey = sortKey,
                        sectionLetter = indexInfo.sectionLetter,
                        latinSortKey = indexInfo.latinSortKey,
                        searchPinyin = indexInfo.searchPinyin,
                        searchInitials = indexInfo.searchInitials,
                        searchPinyinTokens = indexInfo.searchPinyinTokens,
                    )
                }
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to query contacts", err)
        }

        if (contactsMap.isEmpty()) return@withContext emptyList()

        // Batch-enrich phones, emails, companies, groups, notes, and addresses in one Data query
        val phonesByContact = HashMap<Long, MutableList<Pair<String, Boolean>>>()
        val emailsByContact = HashMap<Long, MutableList<Pair<String, Boolean>>>()
        val companyByContact = HashMap<Long, String>()
        val groupsByContact = HashMap<Long, MutableSet<Long>>()
        val noteByContact = HashMap<Long, String>()
        val addressesByContact = HashMap<Long, MutableList<String>>()

        val dataSelection = "${Data.MIMETYPE} IN (?, ?, ?, ?, ?, ?)"
        val dataArgs = arrayOf(
            Phone.CONTENT_ITEM_TYPE,
            Email.CONTENT_ITEM_TYPE,
            Organization.CONTENT_ITEM_TYPE,
            GroupMembership.CONTENT_ITEM_TYPE,
            Note.CONTENT_ITEM_TYPE,
            StructuredPostal.CONTENT_ITEM_TYPE,
        )
        runCatching {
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
                        Note.CONTENT_ITEM_TYPE -> {
                            if (!noteByContact.containsKey(cid)) {
                                noteByContact[cid] = data1.take(240)
                            }
                        }
                        StructuredPostal.CONTENT_ITEM_TYPE -> {
                            addressesByContact.getOrPut(cid) { mutableListOf() }.add(data1)
                        }
                    }
                }
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to enrich contact data rows", err)
        }

        // Batch-enrich accounts per contact (strict ContactsProvider2 projection: never reference RAW_CONTACT_IS_READ_ONLY)
        val accountByContact = HashMap<Long, Pair<String?, String?>>()
        val allAccountsByContact = HashMap<Long, MutableSet<Pair<String?, String?>>>()
        runCatching {
            resolver.query(
                RawContacts.CONTENT_URI,
                arrayOf(RawContacts.CONTACT_ID, RawContacts.ACCOUNT_NAME, RawContacts.ACCOUNT_TYPE),
                "${RawContacts.DELETED} = 0",
                null,
                "${RawContacts._ID} ASC",
            )?.use { cursor ->
                val cidIdx = cursor.getColumnIndexOrThrow(RawContacts.CONTACT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(RawContacts.ACCOUNT_NAME)
                val typeIdx = cursor.getColumnIndexOrThrow(RawContacts.ACCOUNT_TYPE)
                while (cursor.moveToNext()) {
                    val cid = cursor.getLong(cidIdx)
                    if (!contactsMap.containsKey(cid)) continue
                    val normalizedPair = normalizeAccountPair(
                        cursor.getString(nameIdx),
                        cursor.getString(typeIdx),
                    )
                    allAccountsByContact.getOrPut(cid) { LinkedHashSet() }.add(normalizedPair)
                    if (!accountByContact.containsKey(cid)) {
                        accountByContact[cid] = normalizedPair
                    }
                }
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to enrich contact accounts", err)
        }

        contactsMap.values.map { summary ->
            val phones = phonesByContact[summary.id].orEmpty()
            val emails = emailsByContact[summary.id].orEmpty()
            val acc = accountByContact[summary.id]
            val comp = companyByContact[summary.id]
            val compTokens = if (!comp.isNullOrBlank()) {
                transliterateGeneralToLatin(comp)
                    .lowercase()
                    .split(Regex("[^a-z0-9]+"))
                    .filter { it.isNotEmpty() }
            } else {
                emptyList()
            }
            summary.copy(
                primaryPhone = phones.firstOrNull { it.second }?.first ?: phones.firstOrNull()?.first,
                primaryEmail = emails.firstOrNull { it.second }?.first ?: emails.firstOrNull()?.first,
                allPhones = phones.map { it.first }.distinct(),
                allEmails = emails.map { it.first }.distinct(),
                allAddresses = addressesByContact[summary.id].orEmpty().distinct(),
                company = comp,
                companyPinyin = compTokens.joinToString(""),
                companyInitials = compTokens.mapNotNull { it.firstOrNull() }.joinToString(""),
                noteSnippet = noteByContact[summary.id],
                accountName = acc?.first,
                accountType = acc?.second,
                allAccounts = allAccountsByContact[summary.id]?.toSet() ?: emptySet(),
                groupIds = groupsByContact[summary.id]?.toSet() ?: emptySet(),
            )
        }.sortedWith(
            compareBy<ContactSummary> { if (it.sectionLetter == "#") 1 else 0 }
                .thenBy { it.sectionLetter }
                .thenBy { it.latinSortKey }
                .thenBy { it.displayName.lowercase() }
                .thenBy { it.id },
        )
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
        includeRingtoneTitle: Boolean = true,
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
        var customRingtone: String? = null
        var exists = false

        resolver.query(
            ContentUris.withAppendedId(Contacts.CONTENT_URI, resolvedId),
            arrayOf(
                Contacts.LOOKUP_KEY,
                Contacts.DISPLAY_NAME_PRIMARY,
                Contacts.PHOTO_URI,
                Contacts.STARRED,
                Contacts.CUSTOM_RINGTONE,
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
                customRingtone = cursor.getString(4)?.takeIf { it.isNotBlank() }
            }
        }
        if (!exists) return@withContext null

        // Pick primary raw contact (strict ContactsProvider2 projection: never query RAW_CONTACT_IS_READ_ONLY)
        var rawContactId = -1L
        val allRawContactIds = mutableListOf<Long>()
        var accountName: String? = null
        var accountType: String? = null
        runCatching {
            val candidates = mutableListOf<Triple<Long, String?, String?>>()
            resolver.query(
                RawContacts.CONTENT_URI,
                arrayOf(
                    RawContacts._ID,
                    RawContacts.ACCOUNT_NAME,
                    RawContacts.ACCOUNT_TYPE,
                ),
                "${RawContacts.CONTACT_ID} = ? AND ${RawContacts.DELETED} = 0",
                arrayOf(resolvedId.toString()),
                "${RawContacts._ID} ASC",
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val rid = cursor.getLong(0)
                    val (normName, normType) = normalizeAccountPair(cursor.getString(1), cursor.getString(2))
                    candidates.add(Triple(rid, normName, normType))
                    allRawContactIds.add(rid)
                }
            }
            val chosen = candidates.firstOrNull { (_, n, t) -> n == null && t == null }
                ?: candidates.firstOrNull()
            if (chosen != null) {
                rawContactId = chosen.first
                accountName = chosen.second
                accountType = chosen.third
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to query raw contacts for contact $resolvedId", err)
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
        var anniversary = ""
        var notes = ""
        var hasEditableName = false
        var hasEditableOrg = false
        var hasEditableWebsite = false
        var hasEditableBirthday = false
        var hasEditableAnniversary = false
        var hasEditableNotes = false
        val phones = mutableListOf<PhoneEntry>()
        val emails = mutableListOf<EmailEntry>()
        val addresses = mutableListOf<AddressEntry>()
        val groupIds = linkedSetOf<Long>()
        val allGroupIds = linkedSetOf<Long>()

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
                            val foreignDuplicate = phones.any {
                                it.rawContactId != rowRawId && if (normalized.isNotEmpty()) {
                                    it.number.filter { c -> c.isDigit() || c == '+' } == normalized
                                } else {
                                    it.number == d1
                                }
                            }
                            if (!foreignDuplicate || isEditableRow) {
                                if (foreignDuplicate && isEditableRow) {
                                    phones.removeAll {
                                        it.rawContactId != rowRawId && if (normalized.isNotEmpty()) {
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
                            val foreignDuplicate = emails.any {
                                it.rawContactId != rowRawId && it.address.equals(d1, ignoreCase = true)
                            }
                            if (!foreignDuplicate || isEditableRow) {
                                if (foreignDuplicate && isEditableRow) {
                                    emails.removeAll {
                                        it.rawContactId != rowRawId && it.address.equals(d1, ignoreCase = true)
                                    }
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
                            val foreignDuplicate = addresses.any {
                                it.rawContactId != rowRawId && it.formattedAddress.equals(d1, ignoreCase = true)
                            }
                            if (!foreignDuplicate || isEditableRow) {
                                if (foreignDuplicate && isEditableRow) {
                                    addresses.removeAll {
                                        it.rawContactId != rowRawId && it.formattedAddress.equals(d1, ignoreCase = true)
                                    }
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
                        } else if (eventType == Event.TYPE_ANNIVERSARY && d1.isNotEmpty() &&
                            (isEditableRow || (!hasEditableAnniversary && anniversary.isEmpty()))
                        ) {
                            anniversary = d1
                            if (isEditableRow) hasEditableAnniversary = true
                        }
                    }
                    Note.CONTENT_ITEM_TYPE -> {
                        if (d1.isNotEmpty() && (isEditableRow || (!hasEditableNotes && notes.isEmpty()))) {
                            notes = d1
                            if (isEditableRow) hasEditableNotes = true
                        }
                    }
                    GroupMembership.CONTENT_ITEM_TYPE -> {
                        d1.toLongOrNull()?.let { gid ->
                            allGroupIds.add(gid)
                            if (isEditableRow) {
                                groupIds.add(gid)
                            }
                        }
                    }
                }
            }
        }

        // Load high-res photo bytes if available
        val photoBytes = runCatching {
            val contactUri = ContentUris.withAppendedId(Contacts.CONTENT_URI, resolvedId)
            Contacts.openContactPhotoInputStream(resolver, contactUri, true)?.use { it.readBytes() }
        }.getOrNull()

        // Resolve group titles across all RawContacts while keeping editable groupIds scoped to primary RawContact
        val groupTitles = if (allGroupIds.isNotEmpty()) {
            val allGroups = cachedGroups ?: loadGroups()
            allGroups.filter { it.id in allGroupIds }.map { it.title }.distinct()
        } else {
            emptyList()
        }

        ContactDetail(
            id = resolvedId,
            lookupKey = actualLookup,
            rawContactId = rawContactId,
            allRawContactIds = allRawContactIds.toList(),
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
            anniversary = anniversary,
            notes = notes,
            groupIds = groupIds,
            groupTitles = groupTitles,
            customRingtone = customRingtone,
            customRingtoneTitle = if (includeRingtoneTitle) resolveRingtoneTitle(customRingtone) else null,
        )
    }

    suspend fun saveContact(draft: ContactDraft): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            if (draft.isEditing) {
                val contactId = draft.contactId!!
                val rawId = draft.rawContactId!!
                updateExistingContact(contactId, rawId, draft)
                PhotoCache.invalidate(contactId)
                contactId
            } else {
                createNewContact(draft)
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to save contact (editing=${draft.isEditing})", err)
        }
    }

    private fun createNewContact(draft: ContactDraft): Long {
        val normAccName = draft.accountName?.takeIf { it.isNotBlank() }
        val normAccType = draft.accountType?.takeIf { it.isNotBlank() }
        val hasSyncedAccount = normAccName != null && normAccType != null

        val ops = buildCreateOps(
            draft = draft,
            explicitAccount = if (hasSyncedAccount) (normAccName to normAccType) else localAccountPair(),
            omitAccountColumns = false,
        )

        val results = try {
            resolver.applyBatch(ContactsContract.AUTHORITY, ops)
        } catch (err: IllegalArgumentException) {
            if (!hasSyncedAccount) {
                // On AOSP 17 when system default account is cloud-restricted, retry letting ContactsProvider apply default account
                Log.w(TAG, "Local account insert rejected, retrying with provider default account", err)
                val fallbackOps = buildCreateOps(
                    draft = draft,
                    explicitAccount = null,
                    omitAccountColumns = true,
                )
                resolver.applyBatch(ContactsContract.AUTHORITY, fallbackOps)
            } else {
                throw err
            }
        }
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

    private fun buildCreateOps(
        draft: ContactDraft,
        explicitAccount: Pair<String?, String?>?,
        omitAccountColumns: Boolean,
    ): ArrayList<ContentProviderOperation> {
        val ops = ArrayList<ContentProviderOperation>()

        // 0: Insert RawContact
        val rawInsert = ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
        if (!omitAccountColumns) {
            rawInsert
                .withValue(RawContacts.ACCOUNT_NAME, explicitAccount?.first)
                .withValue(RawContacts.ACCOUNT_TYPE, explicitAccount?.second)
        }
        ops.add(rawInsert.build())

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

        // Phones (respect explicit default phone selection)
        val createPhones = draft.phones.filter { it.number.isNotBlank() }
        val superPrimaryPhoneIdx = createPhones.indexOfFirst { it.isSuperPrimary }.takeIf { it >= 0 } ?: 0
        createPhones.forEachIndexed { idx, phone ->
            val isPrimary = if (idx == superPrimaryPhoneIdx) 1 else 0
            ops.add(
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                    .withValue(Phone.NUMBER, phone.number.trim())
                    .withValue(Phone.TYPE, phone.type)
                    .withValue(Phone.LABEL, if (phone.type == Phone.TYPE_CUSTOM) phone.customLabel?.trim() else null)
                    .withValue(Data.IS_PRIMARY, isPrimary)
                    .withValue(Data.IS_SUPER_PRIMARY, isPrimary)
                    .build(),
            )
        }

        // Emails
        val createEmails = draft.emails.filter { it.address.isNotBlank() }
        val superPrimaryEmailIdx = createEmails.indexOfFirst { it.isSuperPrimary }.takeIf { it >= 0 } ?: 0
        createEmails.forEachIndexed { idx, email ->
            val isPrimary = if (idx == superPrimaryEmailIdx) 1 else 0
            ops.add(
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Email.CONTENT_ITEM_TYPE)
                    .withValue(Email.ADDRESS, email.address.trim())
                    .withValue(Email.TYPE, email.type)
                    .withValue(Email.LABEL, if (email.type == Email.TYPE_CUSTOM) email.customLabel?.trim() else null)
                    .withValue(Data.IS_PRIMARY, isPrimary)
                    .withValue(Data.IS_SUPER_PRIMARY, isPrimary)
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

        // Anniversary
        if (draft.anniversary.isNotBlank()) {
            ops.add(
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Event.CONTENT_ITEM_TYPE)
                    .withValue(Event.START_DATE, draft.anniversary.trim())
                    .withValue(Event.TYPE, Event.TYPE_ANNIVERSARY)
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

        // Photo (ensure safe Binder IPC size and mark primary so aggregator displays it)
        draft.photoBytes?.takeIf { it.isNotEmpty() }
            ?.let { PhotoCache.ensureBinderSafePhotoBytes(it) }
            ?.let { safeBytes ->
                ops.add(
                    ContentProviderOperation.newInsert(Data.CONTENT_URI)
                        .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                        .withValue(Data.MIMETYPE, Photo.CONTENT_ITEM_TYPE)
                        .withValue(Photo.PHOTO, safeBytes)
                        .withValue(Data.IS_PRIMARY, 1)
                        .withValue(Data.IS_SUPER_PRIMARY, 1)
                        .build(),
                )
            }

        return ops
    }

    private fun updateExistingContact(contactId: Long, rawContactId: Long, draft: ContactDraft) {
        val ops = ArrayList<ContentProviderOperation>()

        // 1. StructuredName (update primary or existing contact row; clear across all raw contacts if emptied)
        val nameDisplay = draft.buildDisplayName()
        val hasName = nameDisplay.isNotBlank() || draft.givenName.isNotBlank() || draft.familyName.isNotBlank()
        val existingNameId = findSingleDataRowId(rawContactId, StructuredName.CONTENT_ITEM_TYPE)
            ?: findSingleDataRowIdForContact(contactId, StructuredName.CONTENT_ITEM_TYPE)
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
        } else {
            findDataRowIdsForContact(contactId, StructuredName.CONTENT_ITEM_TYPE)
                .forEach { ops.add(deleteDataRowOp(it)) }
        }

        // 2. Phones (multi-RawContact safe diff: update in place by dataId across all RawContacts,
        //    delete removed rows across all RawContacts so secondary-account numbers never resurrect)
        val existingPhoneRows = findDataValuesForContact(contactId, Phone.CONTENT_ITEM_TYPE)
        val validPhones = draft.phones.filter { it.number.isNotBlank() }
        val superPrimaryPhoneIdx = validPhones.indexOfFirst { it.isSuperPrimary }.takeIf { it >= 0 } ?: 0
        val keptPhoneIds = mutableSetOf<Long>()
        val keptNormalizedPhones = validPhones.map { p ->
            p.number.filter { it.isDigit() || it == '+' }.ifEmpty { p.number.trim() }
        }.toSet()

        validPhones.forEachIndexed { idx, phone ->
            val isPrimary = if (idx == superPrimaryPhoneIdx) 1 else 0
            val dataId = phone.dataId
            if (dataId != null && dataId in existingPhoneRows) {
                keptPhoneIds.add(dataId)
                ops.add(
                    ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                        .withSelection("${Data._ID} = ?", arrayOf(dataId.toString()))
                        .withValue(Phone.NUMBER, phone.number.trim())
                        .withValue(Phone.TYPE, phone.type)
                        .withValue(Phone.LABEL, if (phone.type == Phone.TYPE_CUSTOM) phone.customLabel?.trim() else null)
                        .withValue(Data.IS_PRIMARY, isPrimary)
                        .withValue(Data.IS_SUPER_PRIMARY, isPrimary)
                        .build(),
                )
            } else {
                ops.add(
                    ContentProviderOperation.newInsert(Data.CONTENT_URI)
                        .withValue(Data.RAW_CONTACT_ID, rawContactId)
                        .withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                        .withValue(Phone.NUMBER, phone.number.trim())
                        .withValue(Phone.TYPE, phone.type)
                        .withValue(Phone.LABEL, if (phone.type == Phone.TYPE_CUSTOM) phone.customLabel?.trim() else null)
                        .withValue(Data.IS_PRIMARY, isPrimary)
                        .withValue(Data.IS_SUPER_PRIMARY, isPrimary)
                        .build(),
                )
            }
        }
        existingPhoneRows.forEach { (dataId, rowPair) ->
            if (dataId !in keptPhoneIds) {
                val (rowRawId, existingVal) = rowPair
                val normVal = existingVal.filter { it.isDigit() || it == '+' }.ifEmpty { existingVal.trim() }
                // Preserve hidden deduplicated foreign copy only if that exact number is still kept by user
                val isHiddenForeignCopyStillKept = rowRawId != rawContactId && normVal in keptNormalizedPhones
                if (!isHiddenForeignCopyStillKept) {
                    ops.add(deleteDataRowOp(dataId))
                }
            }
        }

        // 3. Emails (multi-RawContact safe diff)
        val existingEmailRows = findDataValuesForContact(contactId, Email.CONTENT_ITEM_TYPE)
        val validEmails = draft.emails.filter { it.address.isNotBlank() }
        val superPrimaryEmailIdx = validEmails.indexOfFirst { it.isSuperPrimary }.takeIf { it >= 0 } ?: 0
        val keptEmailIds = mutableSetOf<Long>()
        val keptNormalizedEmails = validEmails.map { it.address.trim().lowercase() }.toSet()

        validEmails.forEachIndexed { idx, email ->
            val isPrimary = if (idx == superPrimaryEmailIdx) 1 else 0
            val dataId = email.dataId
            if (dataId != null && dataId in existingEmailRows) {
                keptEmailIds.add(dataId)
                ops.add(
                    ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                        .withSelection("${Data._ID} = ?", arrayOf(dataId.toString()))
                        .withValue(Email.ADDRESS, email.address.trim())
                        .withValue(Email.TYPE, email.type)
                        .withValue(Email.LABEL, if (email.type == Email.TYPE_CUSTOM) email.customLabel?.trim() else null)
                        .withValue(Data.IS_PRIMARY, isPrimary)
                        .withValue(Data.IS_SUPER_PRIMARY, isPrimary)
                        .build(),
                )
            } else {
                ops.add(
                    ContentProviderOperation.newInsert(Data.CONTENT_URI)
                        .withValue(Data.RAW_CONTACT_ID, rawContactId)
                        .withValue(Data.MIMETYPE, Email.CONTENT_ITEM_TYPE)
                        .withValue(Email.ADDRESS, email.address.trim())
                        .withValue(Email.TYPE, email.type)
                        .withValue(Email.LABEL, if (email.type == Email.TYPE_CUSTOM) email.customLabel?.trim() else null)
                        .withValue(Data.IS_PRIMARY, isPrimary)
                        .withValue(Data.IS_SUPER_PRIMARY, isPrimary)
                        .build(),
                )
            }
        }
        existingEmailRows.forEach { (dataId, rowPair) ->
            if (dataId !in keptEmailIds) {
                val (rowRawId, existingVal) = rowPair
                val isHiddenForeignCopyStillKept =
                    rowRawId != rawContactId && existingVal.trim().lowercase() in keptNormalizedEmails
                if (!isHiddenForeignCopyStillKept) {
                    ops.add(deleteDataRowOp(dataId))
                }
            }
        }

        // 4. Organization (single row, multi-RawContact safe)
        val existingOrgId = findSingleDataRowId(rawContactId, Organization.CONTENT_ITEM_TYPE)
            ?: findSingleDataRowIdForContact(contactId, Organization.CONTENT_ITEM_TYPE)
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
        } else {
            findDataRowIdsForContact(contactId, Organization.CONTENT_ITEM_TYPE)
                .forEach { ops.add(deleteDataRowOp(it)) }
        }

        // 5. Addresses (multi-RawContact safe diff)
        val existingAddrRows = findDataValuesForContact(contactId, StructuredPostal.CONTENT_ITEM_TYPE)
        val validAddresses = draft.addresses.filter { it.formattedAddress.isNotBlank() }
        val keptAddrIds = mutableSetOf<Long>()
        val keptNormalizedAddrs = validAddresses.map { it.formattedAddress.trim().lowercase() }.toSet()

        validAddresses.forEach { addr ->
            val dataId = addr.dataId
            if (dataId != null && dataId in existingAddrRows) {
                keptAddrIds.add(dataId)
                ops.add(
                    ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                        .withSelection("${Data._ID} = ?", arrayOf(dataId.toString()))
                        .withValue(StructuredPostal.FORMATTED_ADDRESS, addr.formattedAddress.trim())
                        .withValue(StructuredPostal.TYPE, addr.type)
                        .withValue(
                            StructuredPostal.LABEL,
                            if (addr.type == StructuredPostal.TYPE_CUSTOM) addr.customLabel?.trim() else null,
                        )
                        .build(),
                )
            } else {
                ops.add(
                    ContentProviderOperation.newInsert(Data.CONTENT_URI)
                        .withValue(Data.RAW_CONTACT_ID, rawContactId)
                        .withValue(Data.MIMETYPE, StructuredPostal.CONTENT_ITEM_TYPE)
                        .withValue(StructuredPostal.FORMATTED_ADDRESS, addr.formattedAddress.trim())
                        .withValue(StructuredPostal.TYPE, addr.type)
                        .withValue(
                            StructuredPostal.LABEL,
                            if (addr.type == StructuredPostal.TYPE_CUSTOM) addr.customLabel?.trim() else null,
                        )
                        .build(),
                )
            }
        }
        existingAddrRows.forEach { (dataId, rowPair) ->
            if (dataId !in keptAddrIds) {
                val (rowRawId, existingVal) = rowPair
                val isHiddenForeignCopyStillKept =
                    rowRawId != rawContactId && existingVal.trim().lowercase() in keptNormalizedAddrs
                if (!isHiddenForeignCopyStillKept) {
                    ops.add(deleteDataRowOp(dataId))
                }
            }
        }

        // 6. Website (single row, multi-RawContact safe)
        val existingWebId = findSingleDataRowId(rawContactId, Website.CONTENT_ITEM_TYPE)
            ?: findSingleDataRowIdForContact(contactId, Website.CONTENT_ITEM_TYPE)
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
        } else {
            findDataRowIdsForContact(contactId, Website.CONTENT_ITEM_TYPE)
                .forEach { ops.add(deleteDataRowOp(it)) }
        }

        // 7a. Birthday Event (TYPE_BIRTHDAY)
        val existingBdayId = findEventDataRowId(rawContactId, Event.TYPE_BIRTHDAY)
            ?: findEventDataRowIdsForContact(contactId, Event.TYPE_BIRTHDAY).firstOrNull()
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
        } else {
            findEventDataRowIdsForContact(contactId, Event.TYPE_BIRTHDAY)
                .forEach { ops.add(deleteDataRowOp(it)) }
        }

        // 7b. Anniversary Event (TYPE_ANNIVERSARY)
        val existingAnnivId = findEventDataRowId(rawContactId, Event.TYPE_ANNIVERSARY)
            ?: findEventDataRowIdsForContact(contactId, Event.TYPE_ANNIVERSARY).firstOrNull()
        if (draft.anniversary.isNotBlank()) {
            val builder = if (existingAnnivId != null) {
                ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                    .withSelection("${Data._ID} = ?", arrayOf(existingAnnivId.toString()))
            } else {
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValue(Data.RAW_CONTACT_ID, rawContactId)
                    .withValue(Data.MIMETYPE, Event.CONTENT_ITEM_TYPE)
            }
            ops.add(
                builder
                    .withValue(Event.START_DATE, draft.anniversary.trim())
                    .withValue(Event.TYPE, Event.TYPE_ANNIVERSARY)
                    .build(),
            )
        } else {
            findEventDataRowIdsForContact(contactId, Event.TYPE_ANNIVERSARY)
                .forEach { ops.add(deleteDataRowOp(it)) }
        }

        // 8. Notes (single row, multi-RawContact safe)
        val existingNoteId = findSingleDataRowId(rawContactId, Note.CONTENT_ITEM_TYPE)
            ?: findSingleDataRowIdForContact(contactId, Note.CONTENT_ITEM_TYPE)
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
        } else {
            findDataRowIdsForContact(contactId, Note.CONTENT_ITEM_TYPE)
                .forEach { ops.add(deleteDataRowOp(it)) }
        }

        // 9. Group Memberships (scoped strictly to primary rawContactId's own account)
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

        // 10. Photo (only touched when explicitly modified by user; delete across all RawContacts on remove)
        if (draft.photoChanged) {
            val existingPhotoIds = findDataRowIds(rawContactId, Photo.CONTENT_ITEM_TYPE)
            val safeBytes = draft.photoBytes
                ?.takeIf { it.isNotEmpty() }
                ?.let { PhotoCache.ensureBinderSafePhotoBytes(it) }
            if (safeBytes != null) {
                val primaryPhotoId = existingPhotoIds.firstOrNull()
                val builder = if (primaryPhotoId != null) {
                    ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                        .withSelection("${Data._ID} = ?", arrayOf(primaryPhotoId.toString()))
                } else {
                    ContentProviderOperation.newInsert(Data.CONTENT_URI)
                        .withValue(Data.RAW_CONTACT_ID, rawContactId)
                        .withValue(Data.MIMETYPE, Photo.CONTENT_ITEM_TYPE)
                }
                ops.add(
                    builder
                        .withValue(Photo.PHOTO, safeBytes)
                        .withValue(Data.IS_PRIMARY, 1)
                        .withValue(Data.IS_SUPER_PRIMARY, 1)
                        .build(),
                )
                existingPhotoIds.drop(1).forEach { ops.add(deleteDataRowOp(it)) }
            } else {
                findDataRowIdsForContact(contactId, Photo.CONTENT_ITEM_TYPE)
                    .forEach { ops.add(deleteDataRowOp(it)) }
            }
        }

        if (ops.isNotEmpty()) {
            resolver.applyBatch(ContactsContract.AUTHORITY, ops)
        }
    }

    suspend fun joinRawContacts(
        primaryRawContactId: Long,
        secondaryRawContactIds: List<Long>,
    ): Boolean = withContext(Dispatchers.IO) {
        if (primaryRawContactId <= 0L || secondaryRawContactIds.isEmpty()) return@withContext false
        runCatching {
            val ops = ArrayList<ContentProviderOperation>()
            secondaryRawContactIds.distinct().forEach { otherRawId ->
                if (otherRawId > 0L && otherRawId != primaryRawContactId) {
                    ops.add(
                        ContentProviderOperation.newUpdate(ContactsContract.AggregationExceptions.CONTENT_URI)
                            .withValue(
                                ContactsContract.AggregationExceptions.TYPE,
                                ContactsContract.AggregationExceptions.TYPE_KEEP_TOGETHER,
                            )
                            .withValue(
                                ContactsContract.AggregationExceptions.RAW_CONTACT_ID1,
                                primaryRawContactId,
                            )
                            .withValue(
                                ContactsContract.AggregationExceptions.RAW_CONTACT_ID2,
                                otherRawId,
                            )
                            .build(),
                    )
                }
            }
            if (ops.isEmpty()) return@runCatching false
            resolver.applyBatch(ContactsContract.AUTHORITY, ops)
            true
        }.onFailure { err ->
            Log.e(TAG, "Failed to join raw contacts onto $primaryRawContactId", err)
        }.getOrDefault(false)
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

    suspend fun setCustomRingtone(contactId: Long, ringtoneUri: String?): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val values = ContentValues().apply {
                if (ringtoneUri.isNullOrBlank()) {
                    putNull(Contacts.CUSTOM_RINGTONE)
                } else {
                    put(Contacts.CUSTOM_RINGTONE, ringtoneUri)
                }
            }
            val updated = resolver.update(
                ContentUris.withAppendedId(Contacts.CONTENT_URI, contactId),
                values,
                null,
                null,
            )
            updated > 0
        }.onFailure { err ->
            Log.e(TAG, "Failed to update custom ringtone for contact $contactId", err)
        }.getOrDefault(false)
    }

    fun resolveRingtoneTitle(ringtoneUri: String?): String? {
        val clean = ringtoneUri?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            val ringtone = RingtoneManager.getRingtone(context, Uri.parse(clean)) ?: return@runCatching null
            try {
                ringtone.getTitle(context)?.takeIf { it.isNotBlank() }
            } finally {
                runCatching { ringtone.stop() }
            }
        }.getOrNull()
    }

    suspend fun checkContactBlockedState(phoneNumbers: List<String>): Boolean? = withContext(Dispatchers.IO) {
        val cleaned = phoneNumbers.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return@withContext false
        runCatching {
            if (!BlockedNumberContract.canCurrentUserBlockNumbers(context)) return@runCatching null
            cleaned.any { number -> BlockedNumberContract.isBlocked(context, number) }
        }.getOrNull()
    }

    suspend fun setContactBlocked(phoneNumbers: List<String>, block: Boolean): BlockToggleResult =
        withContext(Dispatchers.IO) {
            val cleaned = phoneNumbers.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (cleaned.isEmpty()) return@withContext BlockToggleResult.Failed
            try {
                if (!BlockedNumberContract.canCurrentUserBlockNumbers(context)) {
                    return@withContext BlockToggleResult.NeedsSystemManager
                }
                if (block) {
                    for (number in cleaned) {
                        if (!BlockedNumberContract.isBlocked(context, number)) {
                            val cv = ContentValues().apply {
                                put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number)
                            }
                            resolver.insert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, cv)
                        }
                    }
                    BlockToggleResult.Success(blocked = true)
                } else {
                    for (number in cleaned) {
                        BlockedNumberContract.unblock(context, number)
                    }
                    BlockToggleResult.Success(blocked = false)
                }
            } catch (sec: SecurityException) {
                Log.w(TAG, "Lacks privilege to modify BlockedNumberContract", sec)
                BlockToggleResult.NeedsSystemManager
            } catch (err: Exception) {
                Log.e(TAG, "Failed to toggle blocked state", err)
                BlockToggleResult.Failed
            }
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
                            .withSelection(
                                "${RawContacts.CONTACT_ID} = ? AND ${RawContacts.DELETED} = 0",
                                arrayOf(cid.toString()),
                            )
                            .withYieldAllowed(true)
                            .build(),
                    )
                }
                val results = resolver.applyBatch(ContactsContract.AUTHORITY, ops)
                totalDeleted += results.count { (it.count ?: 0) > 0 }
                chunk.forEach { PhotoCache.invalidate(it) }
            }
            totalDeleted
        }.onFailure { err ->
            Log.e(TAG, "Failed to delete contacts: $contactIds", err)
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

        // Discover accounts from existing RawContacts
        runCatching {
            resolver.query(
                RawContacts.CONTENT_URI,
                arrayOf(RawContacts.ACCOUNT_NAME, RawContacts.ACCOUNT_TYPE),
                "${RawContacts.DELETED} = 0",
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val (normName, normType) = normalizeAccountPair(cursor.getString(0), cursor.getString(1))
                    if (normName != null && normType != null && seen.add(normName to normType)) {
                        result.add(
                            ContactAccount(
                                name = normName,
                                type = normType,
                                displayName = normName,
                                isLocal = false,
                            ),
                        )
                    }
                }
            }
        }

        // Only include AccountManager accounts that actually support Contacts sync
        runCatching {
            val manager = AccountManager.get(context)
            manager.accounts.forEach { acc ->
                val isContactsSyncable = runCatching {
                    ContentResolver.getIsSyncable(acc, ContactsContract.AUTHORITY) > 0
                }.getOrDefault(false)
                if (isContactsSyncable &&
                    acc.name.isNotBlank() &&
                    acc.type.isNotBlank() &&
                    seen.add(acc.name to acc.type)
                ) {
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
                    val (normAccName, normAccType) = normalizeAccountPair(
                        cursor.getString(accNameIdx),
                        cursor.getString(accTypeIdx),
                    )
                    groups.add(
                        ContactGroup(
                            id = cursor.getLong(idIdx),
                            title = title,
                            accountName = normAccName,
                            accountType = normAccType,
                            memberCount = if (countIdx >= 0) cursor.getInt(countIdx) else 0,
                            readOnly = roIdx >= 0 && cursor.getInt(roIdx) == 1,
                        ),
                    )
                }
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to load groups", err)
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
            val (normAccName, normAccType) = normalizeAccountPair(accountName, accountType)
            // Reuse existing non-deleted group with same title in the same account if present
            val existing = loadGroups().firstOrNull {
                it.title.equals(trimmed, ignoreCase = true) &&
                    it.accountName == normAccName &&
                    it.accountType == normAccType
            }
            if (existing != null) return@runCatching existing.id

            val localPair = localAccountPair()
            val values = ContentValues().apply {
                put(Groups.TITLE, trimmed)
                put(Groups.GROUP_VISIBLE, 1)
                if (normAccName != null && normAccType != null) {
                    put(Groups.ACCOUNT_NAME, normAccName)
                    put(Groups.ACCOUNT_TYPE, normAccType)
                } else if (localPair.first != null && localPair.second != null) {
                    put(Groups.ACCOUNT_NAME, localPair.first)
                    put(Groups.ACCOUNT_TYPE, localPair.second)
                }
            }
            val uri = resolver.insert(Groups.CONTENT_URI, values) ?: return@runCatching null
            ContentUris.parseId(uri)
        }.onFailure { err ->
            Log.e(TAG, "Failed to create group '$trimmed'", err)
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

    fun buildPostalUri(dataId: Long): Uri = ContentUris.withAppendedId(StructuredPostal.CONTENT_URI, dataId)

    fun buildDataUri(dataId: Long): Uri = ContentUris.withAppendedId(Data.CONTENT_URI, dataId)

    suspend fun findContactIdByPhone(phoneNumber: String): Long? = withContext(Dispatchers.IO) {
        val clean = phoneNumber.trim()
        if (clean.isEmpty()) return@withContext null
        runCatching {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(clean))
            resolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.CONTACT_ID),
                null,
                null,
                null,
            )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        }.getOrNull()
    }

    suspend fun findContactIdByEmail(emailAddress: String): Long? = withContext(Dispatchers.IO) {
        val clean = emailAddress.trim()
        if (clean.isEmpty()) return@withContext null
        runCatching {
            val uri = Uri.withAppendedPath(Email.CONTENT_LOOKUP_URI, Uri.encode(clean))
            resolver.query(
                uri,
                arrayOf(Email.CONTACT_ID),
                null,
                null,
                null,
            )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        }.getOrNull()
    }

    suspend fun loadMyProfile(): MyProfileInfo? = withContext(Dispatchers.IO) {
        runCatching {
            var name: String? = null
            var photoThumb: String? = null
            var photoFull: String? = null
            resolver.query(
                ContactsContract.Profile.CONTENT_URI,
                arrayOf(
                    ContactsContract.Profile.DISPLAY_NAME_PRIMARY,
                    ContactsContract.Profile.PHOTO_THUMBNAIL_URI,
                    ContactsContract.Profile.PHOTO_URI,
                ),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    name = c.getString(0)?.trim()?.takeIf { it.isNotEmpty() }
                    photoThumb = c.getString(1)?.takeIf { it.isNotBlank() }
                    photoFull = c.getString(2)?.takeIf { it.isNotBlank() }
                }
            }

            var phone: String? = null
            var email: String? = null
            val dataUri = Uri.withAppendedPath(
                ContactsContract.Profile.CONTENT_URI,
                ContactsContract.Contacts.Data.CONTENT_DIRECTORY,
            )
            resolver.query(
                dataUri,
                arrayOf(Data.MIMETYPE, Data.DATA1),
                "${Data.MIMETYPE} IN (?, ?)",
                arrayOf(Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE),
                "${Data.IS_SUPER_PRIMARY} DESC, ${Data.IS_PRIMARY} DESC, ${Data._ID} ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val mime = c.getString(0)
                    val value = c.getString(1)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    if (mime == Phone.CONTENT_ITEM_TYPE && phone == null) phone = value
                    if (mime == Email.CONTENT_ITEM_TYPE && email == null) email = value
                }
            }

            val resolvedPhoto = photoThumb ?: photoFull
            if (name == null && phone == null && email == null && resolvedPhoto == null) {
                null
            } else {
                MyProfileInfo(
                    displayName = name ?: phone ?: email.orEmpty(),
                    phone = phone,
                    email = email,
                    photoThumbUri = resolvedPhoto,
                )
            }
        }.getOrNull()
    }

    suspend fun saveMyProfile(displayName: String, phone: String, email: String): Boolean =
        withContext(Dispatchers.IO) {
            val cleanName = displayName.trim()
            val cleanPhone = phone.trim()
            val cleanEmail = email.trim()
            if (cleanName.isEmpty() && cleanPhone.isEmpty() && cleanEmail.isEmpty()) {
                return@withContext false
            }
            runCatching {
                val rawProfileUri = ContactsContract.Profile.CONTENT_RAW_CONTACTS_URI
                var rawId: Long? = resolver.query(
                    rawProfileUri,
                    arrayOf(RawContacts._ID),
                    null,
                    null,
                    "${RawContacts._ID} ASC",
                )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }

                if (rawId == null) {
                    val inserted = resolver.insert(rawProfileUri, ContentValues())
                    rawId = inserted?.let { ContentUris.parseId(it) }
                }
                val targetRawId = rawId ?: return@runCatching false

                val profileDataUri = Uri.withAppendedPath(
                    ContactsContract.Profile.CONTENT_URI,
                    ContactsContract.Contacts.Data.CONTENT_DIRECTORY,
                )
                var existingNameId: Long? = null
                var existingPrimaryPhoneId: Long? = null
                var existingPrimaryEmailId: Long? = null
                resolver.query(
                    profileDataUri,
                    arrayOf(Data._ID, Data.MIMETYPE),
                    "${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} IN (?, ?, ?)",
                    arrayOf(
                        targetRawId.toString(),
                        StructuredName.CONTENT_ITEM_TYPE,
                        Phone.CONTENT_ITEM_TYPE,
                        Email.CONTENT_ITEM_TYPE,
                    ),
                    "${Data.IS_SUPER_PRIMARY} DESC, ${Data.IS_PRIMARY} DESC, ${Data._ID} ASC",
                )?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        when (c.getString(1)) {
                            StructuredName.CONTENT_ITEM_TYPE -> if (existingNameId == null) existingNameId = id
                            Phone.CONTENT_ITEM_TYPE -> if (existingPrimaryPhoneId == null) existingPrimaryPhoneId = id
                            Email.CONTENT_ITEM_TYPE -> if (existingPrimaryEmailId == null) existingPrimaryEmailId = id
                        }
                    }
                }

                // Update primary Name / Phone / Email IN PLACE so any extra phones/emails/photo stay intact
                if (cleanName.isNotEmpty()) {
                    val cv = ContentValues().apply {
                        put(StructuredName.DISPLAY_NAME, cleanName)
                    }
                    if (existingNameId != null) {
                        resolver.update(Data.CONTENT_URI, cv, "${Data._ID} = ?", arrayOf(existingNameId.toString()))
                    } else {
                        cv.put(Data.RAW_CONTACT_ID, targetRawId)
                        cv.put(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                        resolver.insert(Data.CONTENT_URI, cv)
                    }
                } else if (existingNameId != null) {
                    resolver.delete(profileDataUri, "${Data._ID} = ?", arrayOf(existingNameId.toString()))
                }

                if (cleanPhone.isNotEmpty()) {
                    if (existingPrimaryPhoneId != null) {
                        val cv = ContentValues().apply {
                            put(Phone.NUMBER, cleanPhone)
                        }
                        resolver.update(Data.CONTENT_URI, cv, "${Data._ID} = ?", arrayOf(existingPrimaryPhoneId.toString()))
                    } else {
                        val cv = ContentValues().apply {
                            put(Data.RAW_CONTACT_ID, targetRawId)
                            put(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                            put(Phone.NUMBER, cleanPhone)
                            put(Phone.TYPE, Phone.TYPE_MOBILE)
                            put(Data.IS_PRIMARY, 1)
                            put(Data.IS_SUPER_PRIMARY, 1)
                        }
                        resolver.insert(Data.CONTENT_URI, cv)
                    }
                } else if (existingPrimaryPhoneId != null) {
                    resolver.delete(profileDataUri, "${Data._ID} = ?", arrayOf(existingPrimaryPhoneId.toString()))
                }

                if (cleanEmail.isNotEmpty()) {
                    if (existingPrimaryEmailId != null) {
                        val cv = ContentValues().apply {
                            put(Email.ADDRESS, cleanEmail)
                        }
                        resolver.update(Data.CONTENT_URI, cv, "${Data._ID} = ?", arrayOf(existingPrimaryEmailId.toString()))
                    } else {
                        val cv = ContentValues().apply {
                            put(Data.RAW_CONTACT_ID, targetRawId)
                            put(Data.MIMETYPE, Email.CONTENT_ITEM_TYPE)
                            put(Email.ADDRESS, cleanEmail)
                            put(Email.TYPE, Email.TYPE_HOME)
                            put(Data.IS_PRIMARY, 1)
                            put(Data.IS_SUPER_PRIMARY, 1)
                        }
                        resolver.insert(Data.CONTENT_URI, cv)
                    }
                } else if (existingPrimaryEmailId != null) {
                    resolver.delete(profileDataUri, "${Data._ID} = ?", arrayOf(existingPrimaryEmailId.toString()))
                }

                true
            }.getOrDefault(false)
        }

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

    private fun findSingleDataRowIdForContact(contactId: Long, mimeType: String): Long? {
        return resolver.query(
            Data.CONTENT_URI,
            arrayOf(Data._ID),
            "${Data.CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?",
            arrayOf(contactId.toString(), mimeType),
            "${Data._ID} ASC",
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }

    private fun findDataRowIdsForContact(contactId: Long, mimeType: String): Set<Long> {
        val ids = mutableSetOf<Long>()
        resolver.query(
            Data.CONTENT_URI,
            arrayOf(Data._ID),
            "${Data.CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?",
            arrayOf(contactId.toString(), mimeType),
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                ids.add(cursor.getLong(0))
            }
        }
        return ids
    }

    private fun findDataValuesForContact(contactId: Long, mimeType: String): Map<Long, Pair<Long, String>> {
        val result = LinkedHashMap<Long, Pair<Long, String>>()
        resolver.query(
            Data.CONTENT_URI,
            arrayOf(Data._ID, Data.RAW_CONTACT_ID, Data.DATA1),
            "${Data.CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?",
            arrayOf(contactId.toString(), mimeType),
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val dataId = cursor.getLong(0)
                val rawId = cursor.getLong(1)
                val value = cursor.getString(2).orEmpty()
                result[dataId] = rawId to value
            }
        }
        return result
    }

    private fun findEventDataRowId(rawContactId: Long, eventType: Int): Long? {
        return resolver.query(
            Data.CONTENT_URI,
            arrayOf(Data._ID),
            "${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ? AND ${Event.TYPE} = ?",
            arrayOf(rawContactId.toString(), Event.CONTENT_ITEM_TYPE, eventType.toString()),
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }

    private fun findEventDataRowIdsForContact(contactId: Long, eventType: Int): List<Long> {
        val ids = mutableListOf<Long>()
        resolver.query(
            Data.CONTENT_URI,
            arrayOf(Data._ID),
            "${Data.CONTACT_ID} = ? AND ${Data.MIMETYPE} = ? AND ${Event.TYPE} = ?",
            arrayOf(contactId.toString(), Event.CONTENT_ITEM_TYPE, eventType.toString()),
            "${Data._ID} ASC",
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                ids.add(cursor.getLong(0))
            }
        }
        return ids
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

    private fun localAccountPair(): Pair<String?, String?> {
        if (Build.VERSION.SDK_INT >= 35) {
            val name = runCatching { RawContacts.getLocalAccountName(context) }.getOrNull()
            val type = runCatching { RawContacts.getLocalAccountType(context) }.getOrNull()
            if (!name.isNullOrBlank() && !type.isNullOrBlank()) {
                return name to type
            }
        }
        return null to null
    }

    private fun normalizeAccountPair(name: String?, type: String?): Pair<String?, String?> {
        val n = name?.takeIf { it.isNotBlank() }
        val t = type?.takeIf { it.isNotBlank() }
        if (n == null || t == null) return null to null
        val local = localAccountPair()
        if (local.first != null && local.second != null && n == local.first && t == local.second) {
            return null to null
        }
        return n to t
    }

    private fun deleteDataRowOp(dataId: Long): ContentProviderOperation {
        return ContentProviderOperation.newDelete(Data.CONTENT_URI)
            .withSelection("${Data._ID} = ?", arrayOf(dataId.toString()))
            .build()
    }

    private data class PinyinIndexInfo(
        val sectionLetter: String,
        val latinSortKey: String,
        val searchPinyin: String,
        val searchInitials: String,
        val searchPinyinTokens: List<String>,
    )

    companion object {
        private const val TAG = "ContactsRepository"
        private const val BATCH_CHUNK_SIZE = 100

        // Common Chinese polyphone surnames whose name reading differs from general dictionary reading
        private val POLYPHONE_COMPOUND_SURNAMES = mapOf(
            "尉迟" to "yu chi",
            "万俟" to "mo qi",
            "单于" to "chan yu",
        )
        private val POLYPHONE_SINGLE_SURNAMES = mapOf(
            '曾' to "zeng", // Zeng
            '单' to "shan", // Shan
            '解' to "xie",  // Xie
            '区' to "ou",   // Ou
            '仇' to "qiu",  // Qiu
            '查' to "zha",  // Zha
            '朴' to "piao", // Piao
            '盖' to "ge",   // Ge
            '缪' to "miao", // Miao
            '冼' to "xian", // Xian
            '种' to "chong",// Chong
            '乜' to "nie",  // Nie
            '繁' to "po",   // Po
            '秘' to "bi",   // Bi
            '折' to "she",  // She
            '覃' to "qin",  // Qin
            '乐' to "yue",  // Yue
        )

        private val hanNamesTransliterator: Transliterator? by lazy {
            runCatching { Transliterator.getInstance("Han-Latin/Names; Latin-ASCII; Lower") }
                .recoverCatching { Transliterator.getInstance("Han-Latin/Names; NFD; [:Nonspacing Mark:] Remove; NFC; Lower") }
                .recoverCatching { Transliterator.getInstance("Han-Latin; Latin-ASCII; Lower") }
                .recoverCatching { Transliterator.getInstance("Han-Latin; NFD; [:Nonspacing Mark:] Remove; NFC") }
                .getOrNull()
        }

        private val hanGeneralTransliterator: Transliterator? by lazy {
            runCatching { Transliterator.getInstance("Han-Latin; Latin-ASCII; Lower") }
                .recoverCatching { Transliterator.getInstance("Han-Latin; NFD; [:Nonspacing Mark:] Remove; NFC") }
                .getOrNull()
        }

        private fun buildProviderBucketLabels(extras: android.os.Bundle?, rowCount: Int): List<String>? {
            if (extras == null || rowCount <= 0) return null
            val titles = extras.getStringArray(Contacts.EXTRA_ADDRESS_BOOK_INDEX_TITLES) ?: return null
            val counts = extras.getIntArray(Contacts.EXTRA_ADDRESS_BOOK_INDEX_COUNTS) ?: return null
            if (titles.isEmpty() || titles.size != counts.size) return null
            val result = ArrayList<String>(rowCount)
            for (i in titles.indices) {
                val label = titles[i].orEmpty().trim()
                val count = counts[i]
                repeat(count.coerceAtLeast(0)) {
                    result.add(label)
                }
            }
            return result
        }

        private fun computePinyinIndexInfo(
            displayName: String,
            sortKey: String,
            providerLabel: String?,
        ): PinyinIndexInfo {
            val nameSource = displayName.ifBlank { sortKey }.trim()
            val latinized = transliterateNameToLatin(nameSource)
            val tokens = latinized
                .lowercase()
                .split(Regex("[^a-z0-9]+"))
                .filter { it.isNotEmpty() }

            val searchPinyin = tokens.joinToString("")
            val searchInitials = tokens.mapNotNull { it.firstOrNull() }.joinToString("")
            val latinSortKey = searchPinyin.ifEmpty {
                transliterateNameToLatin(sortKey.ifBlank { nameSource }).lowercase()
            }

            val startsWithHan = nameSource.firstOrNull()?.let {
                Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN
            } == true
            val latinFirst = latinSortKey.firstOrNull()?.uppercaseChar()

            // For Han-starting names, trust Han-Latin/Names Pinyin initial so polyphone surnames
            // (Zeng/Shan/Xie/Ou/Qiu/Zha) always match their sorted section letter cleanly.
            if (startsWithHan && latinFirst != null && latinFirst in 'A'..'Z') {
                return PinyinIndexInfo(
                    sectionLetter = latinFirst.toString(),
                    latinSortKey = latinSortKey,
                    searchPinyin = searchPinyin,
                    searchInitials = searchInitials,
                    searchPinyinTokens = tokens,
                )
            }

            // Prefer native ContactsProvider bucket label when it's an A-Z letter
            val providerChar = providerLabel?.trim()?.firstOrNull()?.uppercaseChar()
            if (providerChar != null && providerChar in 'A'..'Z') {
                return PinyinIndexInfo(
                    sectionLetter = providerChar.toString(),
                    latinSortKey = latinSortKey,
                    searchPinyin = searchPinyin,
                    searchInitials = searchInitials,
                    searchPinyinTokens = tokens,
                )
            }

            val section = if (latinFirst != null && latinFirst in 'A'..'Z') {
                latinFirst.toString()
            } else {
                computeSectionLetter(sortKey, displayName)
            }

            return PinyinIndexInfo(
                sectionLetter = section,
                latinSortKey = latinSortKey,
                searchPinyin = searchPinyin,
                searchInitials = searchInitials,
                searchPinyinTokens = tokens,
            )
        }

        private fun transliterateNameToLatin(input: String): String {
            if (input.isEmpty()) return ""
            val hasHan = input.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
            if (!hasHan) return input

            // Guarantee accurate Chinese polyphone surname readings even if an ICU data build varies
            if (input.length >= 2) {
                val compound = input.substring(0, 2)
                POLYPHONE_COMPOUND_SURNAMES[compound]?.let { reading ->
                    val rest = input.substring(2)
                    val restLatin = if (rest.isNotEmpty()) transliterateWith(hanNamesTransliterator, rest) else ""
                    return "$reading $restLatin".trim()
                }
            }
            val firstChar = input.first()
            POLYPHONE_SINGLE_SURNAMES[firstChar]?.let { reading ->
                val rest = input.substring(1)
                val restLatin = if (rest.isNotEmpty()) transliterateWith(hanGeneralTransliterator, rest) else ""
                return "$reading $restLatin".trim()
            }
            return transliterateWith(hanNamesTransliterator, input)
        }

        private fun transliterateGeneralToLatin(input: String): String {
            if (input.isEmpty()) return ""
            val hasHan = input.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
            if (!hasHan) return input
            return transliterateWith(hanGeneralTransliterator, input)
        }

        private fun transliterateWith(transliterator: Transliterator?, input: String): String {
            if (transliterator == null || input.isEmpty()) return input
            return runCatching {
                synchronized(transliterator) {
                    transliterator.transliterate(input)
                }
            }.getOrDefault(input)
        }

        fun computeSectionLetter(sortKey: String, fallbackName: String): String {
            val source = sortKey.ifBlank { fallbackName }.trim()
            if (source.isEmpty()) return "#"
            val first = source.first().uppercaseChar()
            return if (first in 'A'..'Z') first.toString() else "#"
        }
    }
}
