/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.data

import android.icu.util.Calendar
import android.icu.util.ChineseCalendar
import android.icu.util.GregorianCalendar
import android.icu.util.TimeZone
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Locale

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
    val searchPinyinTokens: List<String> = emptyList(),
    val primaryPhone: String? = null,
    val primaryEmail: String? = null,
    val allPhones: List<String> = emptyList(),
    val allEmails: List<String> = emptyList(),
    val allAddresses: List<String> = emptyList(),
    val company: String? = null,
    val companyPinyin: String = "",
    val companyInitials: String = "",
    val noteSnippet: String? = null,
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
    val allRawContactIds: List<Long> = emptyList(),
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
    val anniversary: String = "",
    val notes: String = "",
    val groupIds: Set<Long> = emptySet(),
    val groupTitles: List<String> = emptyList(),
    val customRingtone: String? = null,
    val customRingtoneTitle: String? = null,
) {
    val primaryPhone: PhoneEntry?
        get() = phones.firstOrNull { it.isSuperPrimary } ?: phones.firstOrNull()

    val primaryEmail: EmailEntry?
        get() = emails.firstOrNull { it.isSuperPrimary } ?: emails.firstOrNull()

    val organizationSubtitle: String
        get() = listOf(title, company).filter { it.isNotBlank() }.joinToString(" · ")

    fun toDraft(): ContactDraft {
        val (resolvedFamily, resolvedGiven) = if (familyName.isBlank() && middleName.isBlank()) {
            val candidate = givenName.ifBlank { structuredDisplayName }
            splitChineseFullName(candidate)
        } else {
            familyName to givenName
        }
        return ContactDraft(
            contactId = id,
            rawContactId = rawContactId,
            prefix = prefix,
            givenName = resolvedGiven,
            middleName = middleName,
            familyName = resolvedFamily,
            suffix = suffix,
            phones = if (phones.isNotEmpty()) phones else listOf(PhoneEntry(number = "")),
            emails = if (emails.isNotEmpty()) emails else listOf(EmailEntry(address = "")),
            addresses = addresses,
            company = company,
            title = title,
            website = website,
            birthday = birthday,
            anniversary = anniversary,
            notes = notes,
            photoBytes = photoBytes,
            photoChanged = false,
            accountName = accountName,
            accountType = accountType,
            selectedGroupIds = groupIds,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ContactDetail) return false
        return id == other.id &&
            lookupKey == other.lookupKey &&
            rawContactId == other.rawContactId &&
            allRawContactIds == other.allRawContactIds &&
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
            anniversary == other.anniversary &&
            notes == other.notes &&
            groupIds == other.groupIds &&
            groupTitles == other.groupTitles &&
            customRingtone == other.customRingtone &&
            customRingtoneTitle == other.customRingtoneTitle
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
        result = 31 * result + (customRingtone?.hashCode() ?: 0)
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
    val anniversary: String = "",
    val notes: String = "",
    val photoBytes: ByteArray? = null,
    val photoChanged: Boolean = false,
    val accountName: String? = null,
    val accountType: String? = null,
    val selectedGroupIds: Set<Long> = emptySet(),
    val importedGroupTitles: List<String> = emptyList(),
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
            anniversary.isNotBlank() ||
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
            anniversary == other.anniversary &&
            notes == other.notes &&
            photoBytes.contentEquals(other.photoBytes) &&
            photoChanged == other.photoChanged &&
            accountName == other.accountName &&
            accountType == other.accountType &&
            selectedGroupIds == other.selectedGroupIds &&
            importedGroupTitles == other.importedGroupTitles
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
    ADD_TO_EXISTING,
}

data class PendingVCardImport(
    val drafts: List<ContactDraft>,
    val duplicateCount: Int,
    val selectedAccountName: String? = null,
    val selectedAccountType: String? = null,
    val skipDuplicates: Boolean = true,
)

private val CHINESE_COMPOUND_SURNAMES = setOf(
    "欧阳", "司马", "上官", "诸葛", "东方",
    "端木", "皇甫", "慕容", "公孙", "夏侯",
    "令狐", "司徒", "南宫", "宇文", "长孙",
    "鲜于", "闾丘", "司空", "太叔", "申屠",
    "公冶", "轩辕", "百里", "独孤", "南门",
    "呼延", "尉迟", "万俟", "赫连", "澹台",
)

fun splitChineseFullName(fullName: String): Pair<String, String> {
    val trimmed = fullName.trim()
    if (trimmed.length in 2..4 &&
        trimmed.all { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
    ) {
        if (trimmed.length in 3..4 && trimmed.substring(0, 2) in CHINESE_COMPOUND_SURNAMES) {
            return trimmed.substring(0, 2) to trimmed.substring(2)
        }
        return trimmed.substring(0, 1) to trimmed.substring(1)
    }
    return "" to trimmed
}

fun normalizePhoneMatchKey(rawPhone: String): String? {
    var digits = rawPhone.filter(Char::isDigit)
    if (digits.startsWith("0086") && digits.length >= 15) {
        digits = digits.substring(4)
    } else if (digits.startsWith("86") && digits.length == 13 && digits[2] == '1') {
        digits = digits.substring(2)
    }
    if (digits.length < 7) return null
    return if (digits.length >= 11) digits.takeLast(11) else digits
}

sealed interface AccountFilter {
    data object All : AccountFilter
    data object LocalDevice : AccountFilter
    data class Account(val name: String, val type: String) : AccountFilter
    data class Group(val groupId: Long, val title: String) : AccountFilter
}

sealed interface BlockToggleResult {
    data class Success(val blocked: Boolean) : BlockToggleResult
    data object NeedsSystemManager : BlockToggleResult
    data object Failed : BlockToggleResult
}

data class BirthdayDisplayInfo(
    val formattedSolarDate: String,
    val lunarLabel: String?,
    val daysUntilNextBirthday: Int?,
)

private val LUNAR_MONTHS_SC = arrayOf(
    "正月", "二月", "三月", "四月", "五月", "六月",
    "七月", "八月", "九月", "十月", "冬月", "腊月",
)

private val LUNAR_MONTHS_TC = arrayOf(
    "正月", "二月", "三月", "四月", "五月", "六月",
    "七月", "八月", "九月", "十月", "冬月", "臘月",
)

private val LUNAR_DAYS = arrayOf(
    "",
    "初一", "初二", "初三", "初四", "初五",
    "初六", "初七", "初八", "初九", "初十",
    "十一", "十二", "十三", "十四", "十五",
    "十六", "十七", "十八", "十九", "二十",
    "廿一", "廿二", "廿三", "廿四", "廿五",
    "廿六", "廿七", "廿八", "廿九", "三十",
)

private fun parseBirthdayParts(raw: String): Triple<Int?, Int, Int>? {
    val trimmed = raw.trim().substringBefore('T')
    if (trimmed.isEmpty()) return null
    if (trimmed.startsWith("--")) {
        val rest = trimmed.substring(2)
        val parts = rest.split('-', '/').filter { it.isNotEmpty() }
        if (parts.size == 2) {
            val m = parts[0].toIntOrNull() ?: return null
            val d = parts[1].toIntOrNull() ?: return null
            return if (m in 1..12 && d in 1..31) Triple(null, m, d) else null
        }
        val digits = rest.filter(Char::isDigit)
        if (digits.length == 4) {
            val m = digits.substring(0, 2).toIntOrNull() ?: return null
            val d = digits.substring(2, 4).toIntOrNull() ?: return null
            return if (m in 1..12 && d in 1..31) Triple(null, m, d) else null
        }
        return null
    }
    val parts = trimmed.split('-', '/', '.').filter { it.isNotEmpty() }
    if (parts.size == 3) {
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        return if (y in 1900..2200 && m in 1..12 && d in 1..31) Triple(y, m, d) else null
    }
    if (parts.size == 2) {
        val m = parts[0].toIntOrNull() ?: return null
        val d = parts[1].toIntOrNull() ?: return null
        return if (m in 1..12 && d in 1..31) Triple(null, m, d) else null
    }
    val digits = trimmed.filter(Char::isDigit)
    if (digits.length == 8) {
        val y = digits.substring(0, 4).toIntOrNull() ?: return null
        val m = digits.substring(4, 6).toIntOrNull() ?: return null
        val d = digits.substring(6, 8).toIntOrNull() ?: return null
        return if (y in 1900..2200 && m in 1..12 && d in 1..31) Triple(y, m, d) else null
    }
    return null
}

private fun safeLocalDate(year: Int, month: Int, day: Int): LocalDate {
    val maxDay = YearMonth.of(year, month).lengthOfMonth()
    return LocalDate.of(year, month, day.coerceIn(1, maxDay))
}

fun computeBirthdayDisplayInfo(rawBirthday: String): BirthdayDisplayInfo? {
    val trimmed = rawBirthday.trim()
    if (trimmed.isEmpty()) return null
    val parsed = parseBirthdayParts(trimmed) ?: return BirthdayDisplayInfo(
        formattedSolarDate = trimmed.removePrefix("--"),
        lunarLabel = null,
        daysUntilNextBirthday = null,
    )
    val (birthYear, month, day) = parsed
    val formattedSolar = if (birthYear != null) {
        String.format(Locale.US, "%04d-%02d-%02d", birthYear, month, day)
    } else {
        String.format(Locale.US, "%02d-%02d", month, day)
    }

    val today = LocalDate.now()
    var nextBday = safeLocalDate(today.year, month, day)
    if (nextBday.isBefore(today)) {
        nextBday = safeLocalDate(today.year + 1, month, day)
    }
    val daysUntil = ChronoUnit.DAYS.between(today, nextBday).toInt().coerceAtLeast(0)

    val locale = Locale.getDefault()
    val lunarLabel = if (locale.language == "zh") {
        runCatching {
            val targetYear = birthYear ?: nextBday.year
            val clampedDay = day.coerceIn(1, YearMonth.of(targetYear, month).lengthOfMonth())
            val shanghaiTz = TimeZone.getTimeZone("Asia/Shanghai")
            val greg = GregorianCalendar(shanghaiTz).apply {
                clear()
                set(targetYear, month - 1, clampedDay, 12, 0, 0)
            }
            val lunar = ChineseCalendar(shanghaiTz).apply {
                timeInMillis = greg.timeInMillis
            }
            val lunarMonth = lunar.get(Calendar.MONTH)
            val isLeap = lunar.get(ChineseCalendar.IS_LEAP_MONTH) == 1
            val lunarDay = lunar.get(Calendar.DAY_OF_MONTH)
            val isTraditional = locale.country.equals("TW", ignoreCase = true) ||
                locale.country.equals("HK", ignoreCase = true) ||
                locale.country.equals("MO", ignoreCase = true) ||
                locale.script.equals("Hant", ignoreCase = true)
            val months = if (isTraditional) LUNAR_MONTHS_TC else LUNAR_MONTHS_SC
            val prefix = if (isTraditional) "農曆 " else "农历 "
            val leapStr = if (isLeap) (if (isTraditional) "閏" else "闰") else ""
            if (lunarMonth in months.indices && lunarDay in 1..30) {
                "$prefix$leapStr${months[lunarMonth]}${LUNAR_DAYS[lunarDay]}"
            } else {
                null
            }
        }.getOrNull()
    } else {
        null
    }

    return BirthdayDisplayInfo(
        formattedSolarDate = formattedSolar,
        lunarLabel = lunarLabel,
        daysUntilNextBirthday = daysUntil,
    )
}
