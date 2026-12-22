/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.data

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.util.Base64
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.StringWriter
import java.io.Writer
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

object VCardHelper {

    private const val FILE_PROVIDER_AUTHORITY = "org.avium.contacts.fileprovider"

    fun toVCard(detail: ContactDetail): String {
        val sw = StringWriter(1024)
        writeVCard(sw, detail)
        return sw.toString()
    }

    fun writeVCard(writer: Writer, detail: ContactDetail) {
        var customItemIndex = 1
        writer.write("BEGIN:VCARD\r\n")
        writer.write("VERSION:3.0\r\n")

        val family = escapeVCard(detail.familyName)
        val given = escapeVCard(detail.givenName.ifBlank {
            if (detail.familyName.isBlank() && detail.middleName.isBlank()) detail.structuredDisplayName else ""
        })
        val middle = escapeVCard(detail.middleName)
        val prefix = escapeVCard(detail.prefix)
        val suffix = escapeVCard(detail.suffix)
        writer.write("N:$family;$given;$middle;$prefix;$suffix\r\n")

        val fn = detail.displayName.ifBlank {
            listOf(detail.prefix, detail.givenName, detail.middleName, detail.familyName, detail.suffix)
                .filter { it.isNotBlank() }
                .joinToString(" ")
        }
        writer.write("FN:${escapeVCard(fn)}\r\n")

        detail.phones.filter { it.number.isNotBlank() }.forEach { phone ->
            val sanitized = sanitizeSingleLine(phone.number)
            if (phone.type == Phone.TYPE_CUSTOM && !phone.customLabel.isNullOrBlank()) {
                val itemTag = "item${customItemIndex++}"
                val prefSuffix = if (phone.isSuperPrimary) ";TYPE=PREF" else ""
                writer.write("$itemTag.TEL$prefSuffix:$sanitized\r\n")
                writer.write("$itemTag.X-ABLabel:${escapeVCard(phone.customLabel)}\r\n")
            } else {
                val baseType = when (phone.type) {
                    Phone.TYPE_MOBILE -> "CELL"
                    Phone.TYPE_HOME -> "HOME,VOICE"
                    Phone.TYPE_WORK -> "WORK,VOICE"
                    Phone.TYPE_MAIN -> "MAIN"
                    Phone.TYPE_FAX_WORK -> "WORK,FAX"
                    Phone.TYPE_FAX_HOME -> "HOME,FAX"
                    Phone.TYPE_PAGER -> "PAGER"
                    else -> "VOICE"
                }
                val typeTag = if (phone.isSuperPrimary) "$baseType,PREF" else baseType
                writer.write("TEL;TYPE=$typeTag:$sanitized\r\n")
            }
        }

        detail.emails.filter { it.address.isNotBlank() }.forEach { email ->
            val sanitized = sanitizeSingleLine(email.address)
            if (email.type == Email.TYPE_CUSTOM && !email.customLabel.isNullOrBlank()) {
                val itemTag = "item${customItemIndex++}"
                writer.write("$itemTag.EMAIL;TYPE=INTERNET:$sanitized\r\n")
                writer.write("$itemTag.X-ABLabel:${escapeVCard(email.customLabel)}\r\n")
            } else {
                val typeTag = when (email.type) {
                    Email.TYPE_HOME -> "HOME,INTERNET"
                    Email.TYPE_WORK -> "WORK,INTERNET"
                    else -> "INTERNET"
                }
                writer.write("EMAIL;TYPE=$typeTag:$sanitized\r\n")
            }
        }

        if (detail.company.isNotBlank()) {
            writer.write("ORG:${escapeVCard(detail.company)}\r\n")
        }
        if (detail.title.isNotBlank()) {
            writer.write("TITLE:${escapeVCard(detail.title)}\r\n")
        }

        detail.addresses.filter { it.formattedAddress.isNotBlank() }.forEach { addr ->
            val escaped = escapeVCard(addr.formattedAddress)
            if (addr.type == StructuredPostal.TYPE_CUSTOM && !addr.customLabel.isNullOrBlank()) {
                val itemTag = "item${customItemIndex++}"
                writer.write("$itemTag.ADR:;;$escaped;;;;\r\n")
                writer.write("$itemTag.X-ABLabel:${escapeVCard(addr.customLabel)}\r\n")
            } else {
                val typeTag = when (addr.type) {
                    StructuredPostal.TYPE_HOME -> "HOME"
                    StructuredPostal.TYPE_WORK -> "WORK"
                    else -> "OTHER"
                }
                writer.write("ADR;TYPE=$typeTag:;;$escaped;;;;\r\n")
            }
        }

        if (detail.website.isNotBlank()) {
            writer.write("URL:${sanitizeSingleLine(detail.website)}\r\n")
        }

        if (detail.birthday.isNotBlank()) {
            writer.write("BDAY:${sanitizeSingleLine(detail.birthday)}\r\n")
        }

        if (detail.anniversary.isNotBlank()) {
            writer.write("X-ANNIVERSARY:${sanitizeSingleLine(detail.anniversary)}\r\n")
        }

        if (detail.notes.isNotBlank()) {
            writer.write("NOTE:${escapeVCard(detail.notes)}\r\n")
        }

        if (detail.groupTitles.isNotEmpty()) {
            val cats = detail.groupTitles
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(",") { escapeVCard(it) }
            if (cats.isNotEmpty()) {
                writer.write("CATEGORIES:$cats\r\n")
            }
        }

        detail.photoBytes?.takeIf { it.isNotEmpty() }?.let { bytes ->
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            writeFoldedLine(writer, "PHOTO;ENCODING=b;TYPE=JPEG:$b64")
        }

        writer.write("END:VCARD\r\n")
    }

    fun toVCardList(details: List<ContactDetail>): String {
        val sw = StringWriter(details.size * 512)
        details.forEach { writeVCard(sw, it) }
        return sw.toString()
    }

    fun createVCardCacheFile(context: Context, baseName: String): File {
        val dir = File(context.cacheDir, "vcards").apply { mkdirs() }
        // Clean stale vcard exports older than 1 hour
        val cutoff = System.currentTimeMillis() - 3_600_000L
        dir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) file.delete()
        }
        val safeName = baseName
            .replace(Regex("[^\\p{L}\\p{N}._-]"), "_")
            .trim('_')
            .ifBlank { "contact" }
            .take(48)
        return File(dir, "$safeName.vcf")
    }

    fun getUriForCacheFile(context: Context, file: File): Uri {
        return FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, file)
    }

    fun writeVCardToCacheUri(context: Context, baseName: String, vCardContent: String): Uri {
        val file = createVCardCacheFile(context, baseName)
        file.writeText(vCardContent, Charsets.UTF_8)
        return getUriForCacheFile(context, file)
    }

    fun parseVCards(inputStream: InputStream): List<ContactDraft> {
        val rawBytes = inputStream.readBytes()
        val rawText = decodeVCardBytes(rawBytes).removePrefix("\uFEFF")
        val unfoldedLines = unfoldLines(rawText)

        val drafts = mutableListOf<ContactDraft>()
        var inCard = false

        var fn = ""
        var familyName = ""
        var givenName = ""
        var middleName = ""
        var prefix = ""
        var suffix = ""
        val phones = mutableListOf<PhoneEntry>()
        val emails = mutableListOf<EmailEntry>()
        val addresses = mutableListOf<AddressEntry>()
        val phoneGroupMap = HashMap<String, Int>()
        val emailGroupMap = HashMap<String, Int>()
        val addressGroupMap = HashMap<String, Int>()
        val abDateGroupMap = HashMap<String, String>()
        val abLabels = HashMap<String, String>()
        val categories = mutableListOf<String>()
        var company = ""
        var title = ""
        var website = ""
        var birthday = ""
        var anniversary = ""
        var notes = ""
        var photoBytes: ByteArray? = null

        fun resetCard() {
            fn = ""
            familyName = ""
            givenName = ""
            middleName = ""
            prefix = ""
            suffix = ""
            phones.clear()
            emails.clear()
            addresses.clear()
            phoneGroupMap.clear()
            emailGroupMap.clear()
            addressGroupMap.clear()
            abDateGroupMap.clear()
            abLabels.clear()
            categories.clear()
            company = ""
            title = ""
            website = ""
            birthday = ""
            anniversary = ""
            notes = ""
            photoBytes = null
        }

        for (line in unfoldedLines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            if (trimmed.equals("BEGIN:VCARD", ignoreCase = true)) {
                inCard = true
                resetCard()
                continue
            }
            if (trimmed.equals("END:VCARD", ignoreCase = true)) {
                if (inCard) {
                    // Apply Apple/vCard X-ABLabel custom labels to matching grouped items
                    for ((grp, rawLabel) in abLabels) {
                        val cleanedLabel = cleanAbLabel(rawLabel)
                        if (cleanedLabel.isEmpty()) continue
                        phoneGroupMap[grp]?.let { idx ->
                            if (idx in phones.indices) {
                                phones[idx] = applyPhoneAbLabel(phones[idx], cleanedLabel)
                            }
                        }
                        emailGroupMap[grp]?.let { idx ->
                            if (idx in emails.indices) {
                                emails[idx] = applyEmailAbLabel(emails[idx], cleanedLabel)
                            }
                        }
                        addressGroupMap[grp]?.let { idx ->
                            if (idx in addresses.indices) {
                                addresses[idx] = applyAddressAbLabel(addresses[idx], cleanedLabel)
                            }
                        }
                        abDateGroupMap[grp]?.let { dateVal ->
                            if (anniversary.isBlank() &&
                                (cleanedLabel.equals("Anniversary", ignoreCase = true) ||
                                    cleanedLabel.contains("纪念") ||
                                    cleanedLabel.contains("紀念"))
                            ) {
                                anniversary = normalizeEventDate(dateVal)
                            }
                        }
                    }

                    val (resolvedFamily, resolvedGiven) = if (givenName.isBlank() && familyName.isBlank() && fn.isNotBlank()) {
                        splitChineseFullName(fn)
                    } else {
                        familyName to givenName
                    }
                    val draft = ContactDraft(
                        prefix = prefix,
                        givenName = resolvedGiven,
                        middleName = middleName,
                        familyName = resolvedFamily,
                        suffix = suffix,
                        phones = phones.toList(),
                        emails = emails.toList(),
                        addresses = addresses.toList(),
                        company = company,
                        title = title,
                        website = website,
                        birthday = birthday,
                        anniversary = anniversary,
                        notes = notes,
                        photoBytes = photoBytes,
                        photoChanged = photoBytes != null,
                        importedGroupTitles = categories.distinct(),
                    )
                    if (draft.hasContent) {
                        drafts.add(draft)
                    }
                }
                inCard = false
                continue
            }
            if (!inCard) continue

            val colonIdx = line.indexOf(':')
            if (colonIdx <= 0) continue

            val headerPart = line.substring(0, colonIdx)
            val rawValue = line.substring(colonIdx + 1)

            val headerSegments = headerPart.split(';')
            val rawPropName = headerSegments.first().trim()
            val groupPrefix = if ('.' in rawPropName) {
                rawPropName.substringBeforeLast('.').trim().lowercase().takeIf { it.isNotEmpty() }
            } else {
                null
            }
            val propName = rawPropName.substringAfterLast('.').uppercase()
            val params = headerSegments.drop(1).map { it.trim() }

            val isQuotedPrintable = params.any {
                it.equals("QUOTED-PRINTABLE", ignoreCase = true) ||
                    it.equals("ENCODING=QUOTED-PRINTABLE", ignoreCase = true)
            }
            val isBase64 = params.any {
                it.equals("BASE64", ignoreCase = true) ||
                    it.equals("ENCODING=BASE64", ignoreCase = true) ||
                    it.equals("ENCODING=B", ignoreCase = true)
            }
            val charsetName = params
                .firstOrNull { it.startsWith("CHARSET=", ignoreCase = true) }
                ?.substringAfter('=')
                ?.trim()
                ?.trim('"')
                ?: "UTF-8"
            val charset = resolveCharset(charsetName)

            val typeTokens = params.flatMap { param ->
                val upper = param.uppercase()
                when {
                    upper.startsWith("TYPE=") -> upper.substringAfter("TYPE=").trim().trim('"').split(',')
                    !upper.contains('=') -> listOf(upper.trim('"'))
                    else -> emptyList()
                }
            }.map { it.trim().trim('"') }.filter { it.isNotEmpty() }.toSet()

            fun decodeText(value: String): String {
                val decoded = if (isQuotedPrintable) {
                    decodeQuotedPrintable(value, charset)
                } else {
                    value
                }
                return unescapeVCard(decoded).trim()
            }

            when (propName) {
                "FN" -> fn = decodeText(rawValue)
                "N" -> {
                    val parts = splitUnescaped(rawValue, ';').map { decodeText(it) }
                    familyName = parts.getOrElse(0) { "" }
                    givenName = parts.getOrElse(1) { "" }
                    middleName = parts.getOrElse(2) { "" }
                    prefix = parts.getOrElse(3) { "" }
                    suffix = parts.getOrElse(4) { "" }
                }
                "TEL" -> {
                    val number = decodeText(rawValue)
                    if (number.isNotBlank()) {
                        val phoneType = when {
                            "CELL" in typeTokens || "MOBILE" in typeTokens -> Phone.TYPE_MOBILE
                            "WORK" in typeTokens && "FAX" in typeTokens -> Phone.TYPE_FAX_WORK
                            "HOME" in typeTokens && "FAX" in typeTokens -> Phone.TYPE_FAX_HOME
                            "WORK" in typeTokens -> Phone.TYPE_WORK
                            "HOME" in typeTokens -> Phone.TYPE_HOME
                            "MAIN" in typeTokens -> Phone.TYPE_MAIN
                            "PAGER" in typeTokens -> Phone.TYPE_PAGER
                            "PREF" in typeTokens -> Phone.TYPE_MOBILE
                            else -> Phone.TYPE_MOBILE
                        }
                        val isPref = "PREF" in typeTokens
                        val idx = phones.size
                        phones.add(PhoneEntry(number = number, type = phoneType, isSuperPrimary = isPref))
                        if (groupPrefix != null) {
                            phoneGroupMap[groupPrefix] = idx
                        }
                    }
                }
                "EMAIL" -> {
                    val address = decodeText(rawValue)
                    if (address.isNotBlank()) {
                        val emailType = when {
                            "WORK" in typeTokens -> Email.TYPE_WORK
                            "HOME" in typeTokens -> Email.TYPE_HOME
                            else -> Email.TYPE_OTHER
                        }
                        val idx = emails.size
                        emails.add(EmailEntry(address = address, type = emailType))
                        if (groupPrefix != null) {
                            emailGroupMap[groupPrefix] = idx
                        }
                    }
                }
                "ORG" -> {
                    val orgParts = splitUnescaped(rawValue, ';').map { decodeText(it) }.filter { it.isNotBlank() }
                    if (orgParts.isNotEmpty()) {
                        company = orgParts.joinToString(" · ")
                    }
                }
                "TITLE" -> title = decodeText(rawValue)
                "ADR" -> {
                    val adrParts = splitUnescaped(rawValue, ';')
                        .map { decodeText(it) }
                        .filter { it.isNotBlank() }
                    if (adrParts.isNotEmpty()) {
                        val adrType = when {
                            "WORK" in typeTokens -> StructuredPostal.TYPE_WORK
                            "HOME" in typeTokens -> StructuredPostal.TYPE_HOME
                            else -> StructuredPostal.TYPE_OTHER
                        }
                        val idx = addresses.size
                        addresses.add(
                            AddressEntry(
                                formattedAddress = adrParts.joinToString(", "),
                                type = adrType,
                            ),
                        )
                        if (groupPrefix != null) {
                            addressGroupMap[groupPrefix] = idx
                        }
                    }
                }
                "URL" -> {
                    val url = decodeText(rawValue)
                    if (url.isNotBlank() && website.isBlank()) website = url
                }
                "BDAY" -> {
                    val bday = decodeText(rawValue)
                    if (bday.isNotBlank()) birthday = normalizeEventDate(bday)
                }
                "ANNIVERSARY", "X-ANNIVERSARY" -> {
                    val anniv = decodeText(rawValue)
                    if (anniv.isNotBlank()) anniversary = normalizeEventDate(anniv)
                }
                "X-ABDATE" -> {
                    val dt = decodeText(rawValue)
                    if (dt.isNotBlank() && groupPrefix != null) {
                        abDateGroupMap[groupPrefix] = dt
                    }
                }
                "X-ABLABEL" -> {
                    val label = decodeText(rawValue)
                    if (label.isNotBlank() && groupPrefix != null) {
                        abLabels[groupPrefix] = label
                    }
                }
                "CATEGORIES" -> {
                    splitUnescaped(rawValue, ',')
                        .map { decodeText(it) }
                        .filter { it.isNotBlank() }
                        .forEach { categories.add(it) }
                }
                "NOTE" -> {
                    val noteText = decodeText(rawValue)
                    if (noteText.isNotBlank()) {
                        notes = if (notes.isBlank()) noteText else "$notes\n$noteText"
                    }
                }
                "PHOTO" -> {
                    val dataUriPayload = if (rawValue.startsWith("data:", ignoreCase = true) &&
                        rawValue.contains(";base64,", ignoreCase = true)
                    ) {
                        rawValue.substringAfter(";base64,", missingDelimiterValue = "")
                    } else {
                        null
                    }
                    if (dataUriPayload != null || isBase64 || !rawValue.startsWith("http", ignoreCase = true)) {
                        val clean = (dataUriPayload ?: rawValue).replace(Regex("\\s+"), "")
                        runCatching { Base64.decode(clean, Base64.DEFAULT) }
                            .getOrNull()
                            ?.takeIf { it.size in 100..(2 * 1024 * 1024) }
                            ?.let { photoBytes = it }
                    }
                }
            }
        }

        return drafts
    }

    private fun cleanAbLabel(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("_\$!<") && trimmed.endsWith(">!\$_") && trimmed.length > 8) {
            trimmed.substring(4, trimmed.length - 4).trim()
        } else {
            trimmed
        }
    }

    private fun applyPhoneAbLabel(entry: PhoneEntry, label: String): PhoneEntry {
        return when (label.lowercase()) {
            "mobile", "cell" -> entry.copy(type = Phone.TYPE_MOBILE, customLabel = null)
            "home" -> entry.copy(type = Phone.TYPE_HOME, customLabel = null)
            "work" -> entry.copy(type = Phone.TYPE_WORK, customLabel = null)
            "main" -> entry.copy(type = Phone.TYPE_MAIN, customLabel = null)
            "other" -> entry.copy(type = Phone.TYPE_OTHER, customLabel = null)
            else -> entry.copy(type = Phone.TYPE_CUSTOM, customLabel = label)
        }
    }

    private fun applyEmailAbLabel(entry: EmailEntry, label: String): EmailEntry {
        return when (label.lowercase()) {
            "home" -> entry.copy(type = Email.TYPE_HOME, customLabel = null)
            "work" -> entry.copy(type = Email.TYPE_WORK, customLabel = null)
            "other" -> entry.copy(type = Email.TYPE_OTHER, customLabel = null)
            else -> entry.copy(type = Email.TYPE_CUSTOM, customLabel = label)
        }
    }

    private fun applyAddressAbLabel(entry: AddressEntry, label: String): AddressEntry {
        return when (label.lowercase()) {
            "home" -> entry.copy(type = StructuredPostal.TYPE_HOME, customLabel = null)
            "work" -> entry.copy(type = StructuredPostal.TYPE_WORK, customLabel = null)
            "other" -> entry.copy(type = StructuredPostal.TYPE_OTHER, customLabel = null)
            else -> entry.copy(type = StructuredPostal.TYPE_CUSTOM, customLabel = label)
        }
    }

    private fun resolveCharset(name: String): Charset {
        val normalized = name.trim().uppercase()
        val mapped = when (normalized) {
            "GB2312", "GBK", "GB18030", "CP936" -> "GB18030"
            else -> normalized
        }
        return runCatching { Charset.forName(mapped) }
            .recoverCatching { Charset.forName(name) }
            .getOrDefault(Charsets.UTF_8)
    }

    private fun decodeVCardBytes(bytes: ByteArray): String {
        if (bytes.size >= 3 &&
            (bytes[0].toInt() and 0xFF) == 0xEF &&
            (bytes[1].toInt() and 0xFF) == 0xBB &&
            (bytes[2].toInt() and 0xFF) == 0xBF
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            }
            if (b0 == 0xFE && b1 == 0xFF) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            }
        }
        // Strict UTF-8 check first; if malformed bytes exist, fall back to GB18030/GBK (common in Chinese .vcf backups)
        val strictUtf8 = runCatching {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        if (strictUtf8 != null) return strictUtf8

        val gbCharset = runCatching { Charset.forName("GB18030") }
            .recoverCatching { Charset.forName("GBK") }
            .getOrDefault(Charsets.UTF_8)
        return String(bytes, gbCharset)
    }

    private fun unfoldLines(raw: String): List<String> {
        val rawLines = raw.replace("\r\n", "\n").replace("\r", "\n").split('\n')
        val unfolded = mutableListOf<String>()
        var continuingQuotedPrintable = false

        for (line in rawLines) {
            if (continuingQuotedPrintable && unfolded.isNotEmpty()) {
                val prev = unfolded.removeAt(unfolded.lastIndex)
                val nextSegment = if (line.startsWith(" ") || line.startsWith("\t")) {
                    line.substring(1)
                } else {
                    line
                }
                val joined = prev.dropLast(1) + nextSegment
                unfolded.add(joined)
                continuingQuotedPrintable = joined.endsWith("=")
                continue
            }

            if ((line.startsWith(" ") || line.startsWith("\t")) && unfolded.isNotEmpty()) {
                val prev = unfolded.removeAt(unfolded.lastIndex)
                val joined = prev + line.substring(1)
                unfolded.add(joined)
                continuingQuotedPrintable = isQpLineContinuing(joined)
            } else {
                unfolded.add(line)
                continuingQuotedPrintable = isQpLineContinuing(line)
            }
        }
        return unfolded
    }

    private fun isQpLineContinuing(line: String): Boolean {
        val colonIdx = line.indexOf(':')
        if (colonIdx <= 0) return false
        val header = line.substring(0, colonIdx)
        return header.contains("QUOTED-PRINTABLE", ignoreCase = true) && line.endsWith("=")
    }

    private fun decodeQuotedPrintable(input: String, charset: Charset): String {
        val out = ByteArrayOutputStream(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '=' && i + 2 < input.length) {
                val hi = input[i + 1].digitToIntOrNull(16)
                val lo = input[i + 2].digitToIntOrNull(16)
                if (hi != null && lo != null) {
                    out.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            if (ch.code < 0x80) {
                out.write(ch.code)
                i++
            } else if (Character.isHighSurrogate(ch) && i + 1 < input.length &&
                Character.isLowSurrogate(input[i + 1])
            ) {
                out.write(input.substring(i, i + 2).toByteArray(charset))
                i += 2
            } else {
                out.write(ch.toString().toByteArray(charset))
                i++
            }
        }
        return String(out.toByteArray(), charset)
    }

    private fun sanitizeSingleLine(value: String): String {
        return value.replace("\r", "").replace("\n", " ").trim()
    }

    private fun escapeVCard(value: String): String {
        return value
            .replace("\\", "\\\\")
            .replace("\r\n", "\\n")
            .replace("\r", "\\n")
            .replace("\n", "\\n")
            .replace(";", "\\;")
            .replace(",", "\\,")
    }

    private fun unescapeVCard(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when (val next = value[i + 1]) {
                    'n', 'N' -> sb.append('\n')
                    '\\', ';', ',' -> sb.append(next)
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    private fun splitUnescaped(input: String, delimiter: Char): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var escaped = false
        for (c in input) {
            if (escaped) {
                current.append('\\').append(c)
                escaped = false
            } else if (c == '\\') {
                escaped = true
            } else if (c == delimiter) {
                parts.add(current.toString())
                current.setLength(0)
            } else {
                current.append(c)
            }
        }
        if (escaped) current.append('\\')
        parts.add(current.toString())
        return parts
    }

    private fun normalizeEventDate(raw: String): String {
        val trimmed = raw.trim().substringBefore('T')
        if (trimmed.startsWith("--")) {
            val digits = trimmed.filter { it.isDigit() }
            if (digits.length == 4) {
                return "--${digits.substring(0, 2)}-${digits.substring(2, 4)}"
            }
            return trimmed
        }
        val digits = trimmed.filter { it.isDigit() }
        return if (digits.length == 8 && !trimmed.contains('-')) {
            "${digits.substring(0, 4)}-${digits.substring(4, 6)}-${digits.substring(6, 8)}"
        } else {
            trimmed
        }
    }

    private fun writeFoldedLine(writer: Writer, line: String) {
        val maxLen = 74
        var idx = 0
        while (idx < line.length) {
            val end = minOf(idx + maxLen, line.length)
            if (idx > 0) writer.write(" ")
            writer.write(line, idx, end - idx)
            writer.write("\r\n")
            idx = end
        }
    }
}
