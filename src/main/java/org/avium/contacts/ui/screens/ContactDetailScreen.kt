/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.Message
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.avium.contacts.R
import org.avium.contacts.data.ContactDetail
import org.avium.contacts.ui.components.ContactActions
import org.avium.contacts.ui.components.ContactAvatar
import org.avium.contacts.ui.components.addressTypeLabel
import org.avium.contacts.ui.components.emailTypeLabel
import org.avium.contacts.ui.components.phoneTypeLabel

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ContactDetailScreen(
    detail: ContactDetail?,
    isLoading: Boolean,
    onBack: () -> Unit,
    onEdit: (ContactDetail) -> Unit,
    onToggleStarred: (Long, Boolean) -> Unit,
    onShareVCard: (ContactDetail) -> Unit,
    onExportVCard: (ContactDetail) -> Unit,
    onDelete: (Long) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var menuExpanded by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    Surface(
        color = cs.surface,
        modifier = Modifier.fillMaxSize(),
    ) {
        if (detail == null) {
            Box(
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
                contentAlignment = Alignment.Center,
            ) {
                if (isLoading) {
                    CircularProgressIndicator()
                }
            }
            return@Surface
        }

        val displayName = detail.displayName.ifBlank {
            detail.primaryPhone?.number ?: detail.primaryEmail?.address ?: stringResource(R.string.unnamed_contact)
        }
        val primaryPhone = detail.primaryPhone?.number
        val primaryEmail = detail.primaryEmail?.address

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
        ) {
            // Expressive clean top bar matching MD3E preview
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = cs.surfaceContainerHigh,
                    modifier = Modifier.size(40.dp),
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = cs.onSurface,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        onClick = { onEdit(detail) },
                        shape = RoundedCornerShape(20.dp),
                        color = cs.secondaryContainer,
                        modifier = Modifier.height(40.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 16.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                tint = cs.onSecondaryContainer,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.edit),
                                style = MaterialTheme.typography.labelLarge,
                                color = cs.onSecondaryContainer,
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = if (detail.starred) cs.primaryContainer else cs.surfaceContainerHigh,
                        modifier = Modifier.size(40.dp),
                    ) {
                        IconButton(onClick = { onToggleStarred(detail.id, detail.starred) }) {
                            Icon(
                                imageVector = if (detail.starred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = stringResource(
                                    if (detail.starred) R.string.action_unfavorite else R.string.action_favorite,
                                ),
                                tint = if (detail.starred) cs.onPrimaryContainer else cs.onSurface,
                            )
                        }
                    }

                    Box {
                        Surface(
                            shape = CircleShape,
                            color = cs.surfaceContainerHigh,
                            modifier = Modifier.size(40.dp),
                        ) {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = stringResource(R.string.more_options),
                                    tint = cs.onSurface,
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_share_vcard)) },
                                leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onShareVCard(detail)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_export_vcard)) },
                                leadingIcon = { Icon(Icons.Rounded.FileDownload, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onExportVCard(detail)
                                },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.delete), color = cs.error) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Delete, contentDescription = null, tint = cs.error)
                                },
                                onClick = {
                                    menuExpanded = false
                                    showDeleteDialog = true
                                },
                            )
                        }
                    }
                }
            }

            // Expressive Hero Header
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = cs.surfaceContainerLow,
                    border = BorderStroke(3.dp, cs.primaryContainer.copy(alpha = 0.65f)),
                    modifier = Modifier.size(122.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(4.dp)) {
                        ContactAvatar(
                            contactId = detail.id,
                            displayName = displayName,
                            photoUri = detail.photoUri,
                            photoBytes = detail.photoBytes,
                            size = 114.dp,
                            preferHighRes = true,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = displayName,
                    style = MaterialTheme.typography.headlineMedium,
                    color = cs.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                if (detail.organizationSubtitle.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = detail.organizationSubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 4 Circular MD3E Quick-Action Buttons
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                QuickActionCircle(
                    icon = Icons.Rounded.Call,
                    label = stringResource(R.string.action_call),
                    enabled = !primaryPhone.isNullOrBlank(),
                    emphasized = true,
                    onClick = {
                        primaryPhone?.let { ContactActions.dial(context, it, onShowMessage) }
                    },
                )
                QuickActionCircle(
                    icon = Icons.AutoMirrored.Rounded.Message,
                    label = stringResource(R.string.action_message),
                    enabled = !primaryPhone.isNullOrBlank(),
                    onClick = {
                        primaryPhone?.let { ContactActions.sendSms(context, it, onShowMessage) }
                    },
                )
                QuickActionCircle(
                    icon = Icons.Rounded.Videocam,
                    label = stringResource(R.string.action_video),
                    enabled = !primaryPhone.isNullOrBlank(),
                    onClick = {
                        primaryPhone?.let { ContactActions.startVideoCall(context, it, onShowMessage) }
                    },
                )
                QuickActionCircle(
                    icon = Icons.Rounded.Email,
                    label = stringResource(R.string.action_email),
                    enabled = !primaryEmail.isNullOrBlank(),
                    onClick = {
                        primaryEmail?.let { ContactActions.sendEmail(context, it, onShowMessage) }
                    },
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // 24dp Rounded Tonal Info Cards
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                val hasContactInfo = detail.phones.isNotEmpty() ||
                    detail.emails.isNotEmpty() ||
                    detail.addresses.isNotEmpty() ||
                    detail.website.isNotBlank() ||
                    detail.birthday.isNotBlank()

                if (hasContactInfo) {
                    ExpressiveInfoCard(title = stringResource(R.string.section_contact_info)) {
                        var rowCount = 0

                        detail.phones.forEach { phone ->
                            if (rowCount++ > 0) InfoDivider()
                            val typeText = phoneTypeLabel(phone.type, phone.customLabel)
                            val sub = if (phone.isSuperPrimary) {
                                "$typeText · ${stringResource(R.string.label_default)}"
                            } else {
                                typeText
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .combinedClickable(
                                        onClick = { ContactActions.dial(context, phone.number, onShowMessage) },
                                        onLongClick = {
                                            ContactActions.copyToClipboard(
                                                context,
                                                typeText,
                                                phone.number,
                                                onShowMessage,
                                            )
                                        },
                                    )
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Call,
                                    contentDescription = null,
                                    tint = cs.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = phone.number,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = cs.secondaryContainer.copy(alpha = 0.7f),
                                    modifier = Modifier.size(38.dp),
                                ) {
                                    IconButton(
                                        onClick = {
                                            ContactActions.sendSms(context, phone.number, onShowMessage)
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Message,
                                            contentDescription = stringResource(R.string.action_message),
                                            tint = cs.onSecondaryContainer,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }

                        detail.emails.forEach { email ->
                            if (rowCount++ > 0) InfoDivider()
                            val typeText = emailTypeLabel(email.type, email.customLabel)
                            InfoActionRow(
                                icon = Icons.Rounded.Email,
                                primary = email.address,
                                secondary = typeText,
                                onClick = { ContactActions.sendEmail(context, email.address, onShowMessage) },
                                onLongClick = {
                                    ContactActions.copyToClipboard(context, typeText, email.address, onShowMessage)
                                },
                            )
                        }

                        detail.addresses.forEach { addr ->
                            if (rowCount++ > 0) InfoDivider()
                            val typeText = addressTypeLabel(addr.type, addr.customLabel)
                            InfoActionRow(
                                icon = Icons.Rounded.LocationOn,
                                primary = addr.formattedAddress,
                                secondary = typeText,
                                onClick = {
                                    ContactActions.openAddress(context, addr.formattedAddress, onShowMessage)
                                },
                                onLongClick = {
                                    ContactActions.copyToClipboard(
                                        context,
                                        typeText,
                                        addr.formattedAddress,
                                        onShowMessage,
                                    )
                                },
                            )
                        }

                        if (detail.website.isNotBlank()) {
                            if (rowCount++ > 0) InfoDivider()
                            val webLabel = stringResource(R.string.label_website)
                            InfoActionRow(
                                icon = Icons.Rounded.Language,
                                primary = detail.website,
                                secondary = webLabel,
                                onClick = { ContactActions.openWebsite(context, detail.website, onShowMessage) },
                                onLongClick = {
                                    ContactActions.copyToClipboard(context, webLabel, detail.website, onShowMessage)
                                },
                            )
                        }

                        if (detail.birthday.isNotBlank()) {
                            if (rowCount++ > 0) InfoDivider()
                            val bdayLabel = stringResource(R.string.label_birthday)
                            InfoActionRow(
                                icon = Icons.Rounded.Cake,
                                primary = detail.birthday,
                                secondary = bdayLabel,
                                onClick = {},
                                onLongClick = {
                                    ContactActions.copyToClipboard(context, bdayLabel, detail.birthday, onShowMessage)
                                },
                            )
                        }
                    }
                }

                // About & Notes Card
                if (detail.company.isNotBlank() || detail.title.isNotBlank() || detail.notes.isNotBlank()) {
                    ExpressiveInfoCard(title = stringResource(R.string.section_about_notes)) {
                        var hasAbove = false
                        if (detail.company.isNotBlank() || detail.title.isNotBlank()) {
                            hasAbove = true
                            val workLabel = stringResource(R.string.label_organization)
                            InfoActionRow(
                                icon = Icons.Rounded.Business,
                                primary = detail.company.ifBlank { detail.title },
                                secondary = if (detail.company.isNotBlank() && detail.title.isNotBlank()) {
                                    detail.title
                                } else {
                                    workLabel
                                },
                                onClick = {},
                                onLongClick = {
                                    ContactActions.copyToClipboard(
                                        context,
                                        workLabel,
                                        detail.organizationSubtitle,
                                        onShowMessage,
                                    )
                                },
                            )
                        }

                        if (detail.notes.isNotBlank()) {
                            if (hasAbove) InfoDivider()
                            val notesLabel = stringResource(R.string.label_notes)
                            InfoActionRow(
                                icon = Icons.Rounded.Notes,
                                primary = detail.notes,
                                secondary = notesLabel,
                                maxLines = 12,
                                onClick = {},
                                onLongClick = {
                                    ContactActions.copyToClipboard(context, notesLabel, detail.notes, onShowMessage)
                                },
                            )
                        }
                    }
                }

                // Account & Labels Card
                ExpressiveInfoCard(title = stringResource(R.string.section_account_labels)) {
                    val accountLabel = detail.accountName?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.device_account)
                    InfoActionRow(
                        icon = Icons.Rounded.AccountCircle,
                        primary = accountLabel,
                        secondary = stringResource(R.string.label_saved_in),
                        onClick = {},
                        onLongClick = {},
                    )

                    if (detail.groupTitles.isNotEmpty()) {
                        InfoDivider()
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp, start = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Label,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.padding(top = 4.dp).size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                detail.groupTitles.forEach { groupTitle ->
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = cs.secondaryContainer,
                                    ) {
                                        Text(
                                            text = groupTitle,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = cs.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))
        }

        if (showDeleteDialog) {
            AlertDialog(
                onDismissRequest = { showDeleteDialog = false },
                title = { Text(stringResource(R.string.delete_contact_title)) },
                text = { Text(stringResource(R.string.delete_contact_message, displayName)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showDeleteDialog = false
                            onDelete(detail.id)
                        },
                    ) {
                        Text(stringResource(R.string.delete), color = cs.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteDialog = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
    }
}

@Composable
private fun QuickActionCircle(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    emphasized: Boolean = false,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val bgColor = when {
        !enabled -> cs.surfaceContainerHighest.copy(alpha = 0.45f)
        emphasized -> cs.primaryContainer
        else -> cs.secondaryContainer
    }
    val fgColor = when {
        !enabled -> cs.onSurfaceVariant.copy(alpha = 0.38f)
        emphasized -> cs.onPrimaryContainer
        else -> cs.onSecondaryContainer
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.width(72.dp),
    ) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            shape = CircleShape,
            color = bgColor,
            modifier = Modifier.size(54.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = fgColor,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) cs.onSurfaceVariant else cs.onSurfaceVariant.copy(alpha = 0.4f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ExpressiveInfoCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = cs.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(PaddingValues(horizontal = 18.dp, vertical = 16.dp))) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = cs.primary,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            content()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InfoActionRow(
    icon: ImageVector,
    primary: String,
    secondary: String,
    maxLines: Int = 3,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = cs.primary,
            modifier = Modifier.padding(top = 2.dp).size(20.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = primary,
                style = MaterialTheme.typography.bodyLarge,
                color = cs.onSurface,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
            if (secondary.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = secondary,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun InfoDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        modifier = Modifier.padding(vertical = 4.dp),
    )
}
