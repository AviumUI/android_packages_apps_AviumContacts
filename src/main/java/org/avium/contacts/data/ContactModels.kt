/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.data

import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal

data class ContactSummary(
    val id: Long,
    val lookupKey: String,
    val displayName: String,
    val photoThumbUri: String?,
    val photoUri: String?,
    val starred: Boolean,
    val hasPhoneNumber: Boolean,
    val sortKey: String,
    val sectionLetter: String,
    val latinSortKey: String = "",
    val searchPinyin: String = "",
    val searchInitials: String = "",
    val primaryPhone: String? = null,
    val primaryEmail: String? = null,
    val allPhones: List<String> = emptyList(),
    val allEmails: List<String> = emptyList(),
    val company: String? = null,
    val accountName: String? = null,
    val accountType: String? = null,
    val allAccounts: Set<Pair<String?, String?>> = emptySet(),
    val groupIds: Set<Long> = emptySet(),
) {
    val avatarSeed: String
        get() = displayName.ifBlank { primaryPhone ?: primaryEmail ?: id.toString() }

    val monogram: String
        get() {
            val trimmed = displayName.trim()
            if (trimmed.isEmpty()) return "#"
            val first = trimmed.first()
            return if (first.isLetterOrDigit()) first.uppercaseChar().toString() else first.toString()
        }
}

data class PhoneEntry(
    val dataId: Long? = null,
    val rawContactId: Long? = null,
    val number: String,
    val type: Int = Phone.TYPE_MOBILE,
    val customLabel: String? = null,
    val isSuperPrimary: Boolean = false,
)

data class EmailEntry(
    val dataId: Long? = null,
    val rawContactId: Long? = null,
    val address: String,
    val type: Int = Email.TYPE_HOME,
    val customLabel: String? = null,
    val isSuperPrimary: Boolean = false,
)

data class AddressEntry(
    val dataId: Long? = null,
    val rawContactId: Long? = null,
    val formattedAddress: String,
    val type: Int = StructuredPostal.TYPE_HOME,
    val customLabel: String? = null,
)

data class ContactDetail(
    val id: Long,
    val lookupKey: String,
    val rawContactId: Long,
    val displayName: String,
    val structuredDisplayName: String = "",
    val prefix: String = "",
    val givenName: String = "",
    val middleName: String = "",
    val familyName: String = "",
    val suffix: String = "",
    val photoUri: String? = null,
    val photoBytes: ByteArray? = null,
    val starred: Boolean = false,
    val accountName: String? = null,
    val accountType: String? = null,
    val phones: List<PhoneEntry> = emptyList(),
    val emails: List<EmailEntry> = emptyList(),
    val addresses: List<AddressEntry> = emptyList(),
    val company: String = "",
    val title: String = "",
    val website: String = "",
    val birthday: String = "",
    val notes: String = "",
    val groupIds: Set<Long> = emptySet(),
    val groupTitles: List<String> = emptyList(),
) {
    val primaryPhone: PhoneEntry?
        get() = phones.firstOrNull { it.isSuperPrimary } ?: phones.firstOrNull()

    val primaryEmail: EmailEntry?
        get() = emails.firstOrNull { it.isSuperPrimary } ?: emails.firstOrNull()

    val organizationSubtitle: String
        get() = listOf(title, company).filter { it.isNotBlank() }.joinToString(" · ")

    fun toDraft(): ContactDraft = ContactDraft(
        contactId = id,
        rawContactId = rawContactId,
        prefix = prefix,
        givenName = givenName.ifBlank {
            if (familyName.isBlank() && middleName.isBlank()) structuredDisplayName else ""
        },
        middleName = middleName,
        familyName = familyName,
        suffix = suffix,
        phones = if (phones.isNotEmpty()) phones else listOf(PhoneEntry(number = "")),
        emails = if (emails.isNotEmpty()) emails else listOf(EmailEntry(address = "")),
        addresses = addresses,
        company = company,
        title = title,
        website = website,
        birthday = birthday,
        notes = notes,
        photoBytes = photoBytes,
        photoChanged = false,
        accountName = accountName,
        accountType = accountType,
        selectedGroupIds = groupIds,
    )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ContactDetail) return false
        return id == other.id &&
            lookupKey == other.lookupKey &&
            rawContactId == other.rawContactId &&
            displayName == other.displayName &&
            structuredDisplayName == other.structuredDisplayName &&
            prefix == other.prefix &&
            givenName == other.givenName &&
            middleName == other.middleName &&
            familyName == other.familyName &&
            suffix == other.suffix &&
            photoUri == other.photoUri &&
            photoBytes.contentEquals(other.photoBytes) &&
            starred == other.starred &&
            accountName == other.accountName &&
            accountType == other.accountType &&
            phones == other.phones &&
            emails == other.emails &&
            addresses == other.addresses &&
            company == other.company &&
            title == other.title &&
            website == other.website &&
            birthday == other.birthday &&
            notes == other.notes &&
            groupIds == other.groupIds &&
            groupTitles == other.groupTitles
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + lookupKey.hashCode()
        result = 31 * result + rawContactId.hashCode()
        result = 31 * result + displayName.hashCode()
        result = 31 * result + (photoBytes?.contentHashCode() ?: 0)
        result = 31 * result + starred.hashCode()
        result = 31 * result + phones.hashCode()
        result = 31 * result + emails.hashCode()
        result = 31 * result + addresses.hashCode()
        result = 31 * result + groupIds.hashCode()
        return result
    }
}

data class ContactDraft(
    val contactId: Long? = null,
    val rawContactId: Long? = null,
    val prefix: String = "",
    val givenName: String = "",
    val middleName: String = "",
    val familyName: String = "",
    val suffix: String = "",
    val phones: List<PhoneEntry> = listOf(PhoneEntry(number = "")),
    val emails: List<EmailEntry> = listOf(EmailEntry(address = "")),
    val addresses: List<AddressEntry> = emptyList(),
    val company: String = "",
    val title: String = "",
    val website: String = "",
    val birthday: String = "",
    val notes: String = "",
    val photoBytes: ByteArray? = null,
    val photoChanged: Boolean = false,
    val accountName: String? = null,
    val accountType: String? = null,
    val selectedGroupIds: Set<Long> = emptySet(),
) {
    val isEditing: Boolean
        get() = contactId != null && rawContactId != null && rawContactId > 0L

    val hasContent: Boolean
        get() = prefix.isNotBlank() ||
            givenName.isNotBlank() ||
            middleName.isNotBlank() ||
            familyName.isNotBlank() ||
            suffix.isNotBlank() ||
            company.isNotBlank() ||
            title.isNotBlank() ||
            website.isNotBlank() ||
            birthday.isNotBlank() ||
            notes.isNotBlank() ||
            phones.any { it.number.isNotBlank() } ||
            emails.any { it.address.isNotBlank() } ||
            addresses.any { it.formattedAddress.isNotBlank() }

    fun buildDisplayName(): String {
        val p = prefix.trim()
        val g = givenName.trim()
        val m = middleName.trim()
        val f = familyName.trim()
        val s = suffix.trim()
        val parts = listOf(p, g, m, f, s).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return ""

        val hasCjkCore = listOf(f, m, g).any { part -> part.any { isCjkChar(it) } }
        return if (hasCjkCore) {
            val core = buildString {
                for (segment in listOf(f, m, g).filter { it.isNotEmpty() }) {
                    if (isNotEmpty()) {
                        val prevChar = last()
                        val nextChar = segment.first()
                        if (!isCjkChar(prevChar) && !isCjkChar(nextChar)) {
                            append(' ')
                        }
                    }
                    append(segment)
                }
            }
            listOf(p, core, s).filter { it.isNotEmpty() }.joinToString(" ")
        } else {
            parts.joinToString(" ")
        }
    }

    private fun isCjkChar(c: Char): Boolean {
        val script = Character.UnicodeScript.of(c.code)
        return script == Character.UnicodeScript.HAN ||
            script == Character.UnicodeScript.HIRAGANA ||
            script == Character.UnicodeScript.KATAKANA ||
            script == Character.UnicodeScript.HANGUL
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ContactDraft) return false
        return contactId == other.contactId &&
            rawContactId == other.rawContactId &&
            prefix == other.prefix &&
            givenName == other.givenName &&
            middleName == other.middleName &&
            familyName == other.familyName &&
            suffix == other.suffix &&
            phones == other.phones &&
            emails == other.emails &&
            addresses == other.addresses &&
            company == other.company &&
            title == other.title &&
            website == other.website &&
            birthday == other.birthday &&
            notes == other.notes &&
            photoBytes.contentEquals(other.photoBytes) &&
            photoChanged == other.photoChanged &&
            accountName == other.accountName &&
            accountType == other.accountType &&
            selectedGroupIds == other.selectedGroupIds
    }

    override fun hashCode(): Int {
        var result = (contactId ?: 0L).hashCode()
        result = 31 * result + givenName.hashCode()
        result = 31 * result + familyName.hashCode()
        result = 31 * result + phones.hashCode()
        result = 31 * result + emails.hashCode()
        result = 31 * result + (photoBytes?.contentHashCode() ?: 0)
        result = 31 * result + photoChanged.hashCode()
        result = 31 * result + selectedGroupIds.hashCode()
        return result
    }
}

data class ContactAccount(
    val name: String?,
    val type: String?,
    val displayName: String,
    val isLocal: Boolean = (name == null && type == null),
)

data class ContactGroup(
    val id: Long,
    val title: String,
    val accountName: String?,
    val accountType: String?,
    val memberCount: Int = 0,
    val readOnly: Boolean = false,
)

data class MyProfileInfo(
    val displayName: String,
    val phone: String? = null,
    val email: String? = null,
    val photoThumbUri: String? = null,
)

data class DuplicateContactCluster(
    val reason: String,
    val contacts: List<ContactSummary>,
)

enum class PickMode {
    NONE,
    CONTACT,
    PHONE,
    EMAIL,
    POSTAL,
    ATTACH_PHOTO,
    SHORTCUT,
}

sealed interface AccountFilter {
    data object All : AccountFilter
    data object LocalDevice : AccountFilter
    data class Account(val name: String, val type: String) : AccountFilter
    data class Group(val groupId: Long, val title: String) : AccountFilter
}
