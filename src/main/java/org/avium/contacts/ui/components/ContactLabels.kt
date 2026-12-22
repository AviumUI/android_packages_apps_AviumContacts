/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.ui.components

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import org.avium.contacts.R

@Composable
fun phoneTypeLabel(type: Int, customLabel: String? = null): String {
    if (type == Phone.TYPE_CUSTOM && !customLabel.isNullOrBlank()) return customLabel
    return when (type) {
        Phone.TYPE_MOBILE -> stringResource(R.string.type_mobile)
        Phone.TYPE_HOME -> stringResource(R.string.type_home)
        Phone.TYPE_WORK -> stringResource(R.string.type_work)
        Phone.TYPE_MAIN -> stringResource(R.string.type_main)
        Phone.TYPE_FAX_WORK -> stringResource(R.string.type_work_fax)
        Phone.TYPE_FAX_HOME -> stringResource(R.string.type_home_fax)
        Phone.TYPE_PAGER -> stringResource(R.string.type_pager)
        else -> stringResource(R.string.type_other)
    }
}

@Composable
fun emailTypeLabel(type: Int, customLabel: String? = null): String {
    if (type == Email.TYPE_CUSTOM && !customLabel.isNullOrBlank()) return customLabel
    return when (type) {
        Email.TYPE_HOME -> stringResource(R.string.type_home)
        Email.TYPE_WORK -> stringResource(R.string.type_work)
        Email.TYPE_MOBILE -> stringResource(R.string.type_mobile)
        else -> stringResource(R.string.type_other)
    }
}

@Composable
fun addressTypeLabel(type: Int, customLabel: String? = null): String {
    if (type == StructuredPostal.TYPE_CUSTOM && !customLabel.isNullOrBlank()) return customLabel
    return when (type) {
        StructuredPostal.TYPE_HOME -> stringResource(R.string.type_home)
        StructuredPostal.TYPE_WORK -> stringResource(R.string.type_work)
        else -> stringResource(R.string.type_other)
    }
}

object ContactActions {

    fun dial(context: Context, number: String, onError: (String) -> Unit) {
        val cleaned = number.trim()
        if (cleaned.isEmpty()) return
        val canCallDirectly = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE,
        ) == PackageManager.PERMISSION_GRANTED
        if (canCallDirectly) {
            val callIntent = Intent(Intent.ACTION_CALL, Uri.fromParts("tel", cleaned, null))
            if (tryLaunch(context, callIntent)) return
        }
        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", cleaned, null))
        launchSafely(context, dialIntent, onError)
    }

    fun sendSms(context: Context, number: String, onError: (String) -> Unit) {
        val cleaned = number.trim()
        if (cleaned.isEmpty()) return
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", cleaned, null))
        launchSafely(context, intent, onError)
    }

    fun startVideoCall(context: Context, number: String, onError: (String) -> Unit) {
        val cleaned = number.trim()
        if (cleaned.isEmpty()) return
        val canCallDirectly = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE,
        ) == PackageManager.PERMISSION_GRANTED
        if (canCallDirectly) {
            val callIntent = Intent(Intent.ACTION_CALL, Uri.fromParts("tel", cleaned, null)).apply {
                putExtra(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_BIDIRECTIONAL)
            }
            if (tryLaunch(context, callIntent)) return
        }
        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", cleaned, null)).apply {
            putExtra(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_BIDIRECTIONAL)
        }
        launchSafely(context, dialIntent, onError)
    }

    fun sendEmail(context: Context, email: String, onError: (String) -> Unit) {
        val cleaned = email.trim()
        if (cleaned.isEmpty()) return
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", cleaned, null))
        launchSafely(context, intent, onError)
    }

    fun openAddress(context: Context, address: String, onError: (String) -> Unit) {
        val cleaned = address.trim()
        if (cleaned.isEmpty()) return
        val uri = Uri.parse("geo:0,0?q=${Uri.encode(cleaned)}")
        val intent = Intent(Intent.ACTION_VIEW, uri)
        launchSafely(context, intent, onError)
    }

    fun openWebsite(context: Context, rawUrl: String, onError: (String) -> Unit) {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return
        val normalized = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized))
        launchSafely(context, intent, onError)
    }

    fun copyToClipboard(context: Context, label: String, value: String, onCopied: (String) -> Unit) {
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, value))
            onCopied(context.getString(R.string.copied_to_clipboard, value))
        }
    }

    private fun tryLaunch(context: Context, intent: Intent): Boolean {
        if (context !is Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
        }.isSuccess
    }

    private fun launchSafely(context: Context, intent: Intent, onError: (String) -> Unit) {
        if (!tryLaunch(context, intent)) {
            onError(context.getString(R.string.no_app_available))
        }
    }
}
