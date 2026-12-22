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
import java.nio.charset.Charset

object VCardHelper {

    private const val FILE_PROVIDER_AUTHORITY = "org.avium.contacts.fileprovider"

    fun toVCard(detail: ContactDetail): String {
        val sb = StringBuilder()
        sb.append("BEGIN:VCARD\r\n")
        sb.append("VERSION:3.0\r\n")

        val family = escapeVCard(detail.familyName)
        val given = escapeVCard(detail.givenName.ifBlank {
            if (detail.familyName.isBlank() && detail.middleName.isBlank()) detail.structuredDisplayName else ""
        })
        val middle = escapeVCard(detail.middleName)
        val prefix = escapeVCard(detail.prefix)
        val suffix = escapeVCard(detail.suffix)
        sb.append("N:$family;$given;$middle;$prefix;$suffix\r\n")

        val fn = detail.displayName.ifBlank {
            listOf(detail.prefix, detail.givenName, detail.middleName, detail.familyName, detail.suffix)
                .filter { it.isNotBlank() }
                .joinToString(" ")
        }
        sb.append("FN:${escapeVCard(fn)}\r\n")

        detail.phones.filter { it.number.isNotBlank() }.forEach { phone ->
            val typeTag = when (phone.type) {
                Phone.TYPE_MOBILE -> "CELL"
                Phone.TYPE_HOME -> "HOME,VOICE"
                Phone.TYPE_WORK -> "WORK,VOICE"
                Phone.TYPE_MAIN -> "PREF"
                Phone.TYPE_FAX_WORK -> "WORK,FAX"
                Phone.TYPE_FAX_HOME -> "HOME,FAX"
                Phone.TYPE_PAGER -> "PAGER"
                else -> "VOICE"
            }
            sb.append("TEL;TYPE=$typeTag:${sanitizeSingleLine(phone.number)}\r\n")
        }

        detail.emails.filter { it.address.isNotBlank() }.forEach { email ->
            val typeTag = when (email.type) {
                Email.TYPE_HOME -> "HOME,INTERNET"
                Email.TYPE_WORK -> "WORK,INTERNET"
                else -> "INTERNET"
            }
            sb.append("EMAIL;TYPE=$typeTag:${sanitizeSingleLine(email.address)}\r\n")
        }

        if (detail.company.isNotBlank()) {
            sb.append("ORG:${escapeVCard(detail.company)}\r\n")
        }
        if (detail.title.isNotBlank()) {
            sb.append("TITLE:${escapeVCard(detail.title)}\r\n")
        }

        detail.addresses.filter { it.formattedAddress.isNotBlank() }.forEach { addr ->
            val typeTag = when (addr.type) {
                StructuredPostal.TYPE_HOME -> "HOME"
                StructuredPostal.TYPE_WORK -> "WORK"
                else -> "OTHER"
            }
            // Place formatted address in street component for universal compatibility
            sb.append("ADR;TYPE=$typeTag:;;${escapeVCard(addr.formattedAddress)};;;;\r\n")
        }

        if (detail.website.isNotBlank()) {
            sb.append("URL:${sanitizeSingleLine(detail.website)}\r\n")
        }

        if (detail.birthday.isNotBlank()) {
            sb.append("BDAY:${sanitizeSingleLine(detail.birthday)}\r\n")
        }

        if (detail.notes.isNotBlank()) {
            sb.append("NOTE:${escapeVCard(detail.notes)}\r\n")
        }

        detail.photoBytes?.takeIf { it.isNotEmpty() }?.let { bytes ->
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            appendFoldedLine(sb, "PHOTO;ENCODING=b;TYPE=JPEG:$b64")
        }

        sb.append("END:VCARD\r\n")
        return sb.toString()
    }

    fun toVCardList(details: List<ContactDetail>): String {
        return buildString {
            details.forEach { append(toVCard(it)) }
        }
    }

    fun writeVCardToCacheUri(context: Context, baseName: String, vCardContent: String): Uri {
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
        val file = File(dir, "$safeName.vcf")
        file.writeText(vCardContent, Charsets.UTF_8)
        return FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, file)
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
        var company = ""
        var title = ""
        var website = ""
        var birthday = ""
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
            company = ""
            title = ""
            website = ""
            birthday = ""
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
                    val resolvedGiven = if (givenName.isBlank() && familyName.isBlank() && fn.isNotBlank()) {
                        fn
                    } else {
                        givenName
                    }
                    val draft = ContactDraft(
                        prefix = prefix,
                        givenName = resolvedGiven,
                        middleName = middleName,
                        familyName = familyName,
                        suffix = suffix,
                        phones = phones.toList(),
                        emails = emails.toList(),
                        addresses = addresses.toList(),
                        company = company,
                        title = title,
                        website = website,
                        birthday = birthday,
                        notes = notes,
                        photoBytes = photoBytes,
                        photoChanged = photoBytes != null,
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
            // Strip optional vCard group prefix like "item1.TEL"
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
            val charset = runCatching { Charset.forName(charsetName) }.getOrDefault(Charsets.UTF_8)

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
                            "MAIN" in typeTokens || "PREF" in typeTokens -> Phone.TYPE_MAIN
                            "PAGER" in typeTokens -> Phone.TYPE_PAGER
                            else -> Phone.TYPE_MOBILE
                        }
                        phones.add(PhoneEntry(number = number, type = phoneType))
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
                        emails.add(EmailEntry(address = address, type = emailType))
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
                        addresses.add(
                            AddressEntry(
                                formattedAddress = adrParts.joinToString(", "),
                                type = adrType,
                            ),
                        )
                    }
                }
                "URL" -> {
                    val url = decodeText(rawValue)
                    if (url.isNotBlank() && website.isBlank()) website = url
                }
                "BDAY" -> {
                    val bday = decodeText(rawValue)
                    if (bday.isNotBlank()) birthday = normalizeBirthday(bday)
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

    private fun decodeVCardBytes(bytes: ByteArray): String {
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
        return String(bytes, Charsets.UTF_8)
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

    private fun normalizeBirthday(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (digits.length == 8 && !raw.contains('-')) {
            "${digits.substring(0, 4)}-${digits.substring(4, 6)}-${digits.substring(6, 8)}"
        } else {
            raw.substringBefore('T')
        }
    }

    private fun appendFoldedLine(sb: StringBuilder, line: String) {
        val maxLen = 74
        var idx = 0
        while (idx < line.length) {
            val end = minOf(idx + maxLen, line.length)
            if (idx > 0) sb.append(' ')
            sb.append(line, idx, end).append("\r\n")
            idx = end
        }
    }
}
