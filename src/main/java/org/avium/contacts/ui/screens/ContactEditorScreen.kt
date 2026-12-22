/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.ui.screens

import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.avium.contacts.R
import org.avium.contacts.data.AddressEntry
import org.avium.contacts.data.ContactAccount
import org.avium.contacts.data.ContactDraft
import org.avium.contacts.data.ContactGroup
import org.avium.contacts.data.EmailEntry
import org.avium.contacts.data.PhoneEntry
import org.avium.contacts.ui.components.ContactAvatar
import org.avium.contacts.ui.components.addressTypeLabel
import org.avium.contacts.ui.components.emailTypeLabel
import org.avium.contacts.ui.components.phoneTypeLabel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ContactEditorScreen(
    initialDraft: ContactDraft,
    accounts: List<ContactAccount>,
    groups: List<ContactGroup>,
    isSaving: Boolean,
    onSave: (ContactDraft) -> Unit,
    onCancel: () -> Unit,
    onCreateGroup: (String, (Long) -> Unit) -> Unit,
    onCompressPhoto: suspend (Uri) -> ByteArray?,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val coroutineScope = rememberCoroutineScope()

    var draft by remember(initialDraft) { mutableStateOf(initialDraft) }
    var showMoreNameFields by remember(initialDraft) {
        mutableStateOf(
            initialDraft.prefix.isNotBlank() ||
                initialDraft.middleName.isNotBlank() ||
                initialDraft.suffix.isNotBlank(),
        )
    }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showBirthdayPicker by remember { mutableStateOf(false) }
    var showNewLabelDialog by remember { mutableStateOf(false) }
    var accountMenuExpanded by remember { mutableStateOf(false) }

    val isDirty = draft != initialDraft

    fun requestExit() {
        if (isDirty && !isSaving) {
            showDiscardDialog = true
        } else {
            onCancel()
        }
    }

    BackHandler(enabled = true) {
        if (!isSaving) requestExit()
    }

    fun handlePickedPhoto(uri: Uri?) {
        if (uri == null) return
        coroutineScope.launch {
            val compressed = onCompressPhoto(uri)
            if (compressed != null) {
                draft = draft.copy(photoBytes = compressed, photoChanged = true)
            }
        }
    }

    val pickVisualMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = ::handlePickedPhoto,
    )
    val getContentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = ::handlePickedPhoto,
    )

    fun launchPhotoPicker() {
        val launched = if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context)) {
            runCatching {
                pickVisualMediaLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            }.isSuccess
        } else {
            false
        }
        if (!launched) {
            runCatching { getContentLauncher.launch("image/*") }
        }
    }

    Surface(
        color = cs.surface,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // Expressive Editor Top Bar with 24dp pill Save button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier.size(40.dp),
                    ) {
                        IconButton(onClick = { requestExit() }, enabled = !isSaving) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cancel),
                                tint = cs.onSurface,
                            )
                        }
                    }
                    Text(
                        text = stringResource(
                            if (draft.isEditing) R.string.edit_contact else R.string.create_contact,
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Button(
                    onClick = { onSave(draft) },
                    enabled = !isSaving,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.height(40.dp),
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            color = cs.onPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Text(stringResource(R.string.save))
                    }
                }
            }

            // Scrollable form body
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                // Avatar Picker Section
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(112.dp)
                            .clip(CircleShape)
                            .clickable(onClick = ::launchPhotoPicker),
                        contentAlignment = Alignment.Center,
                    ) {
                        ContactAvatar(
                            contactId = if (draft.photoChanged) null else draft.contactId,
                            displayName = draft.buildDisplayName(),
                            photoBytes = draft.photoBytes,
                            size = 104.dp,
                            preferHighRes = true,
                        )
                        Surface(
                            shape = CircleShape,
                            color = cs.primaryContainer,
                            border = BorderStroke(2.dp, cs.surface),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .size(34.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.CameraAlt,
                                    contentDescription = stringResource(R.string.editor_change_photo),
                                    tint = cs.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(
                            onClick = ::launchPhotoPicker,
                            shape = RoundedCornerShape(20.dp),
                        ) {
                            Text(
                                stringResource(
                                    if (draft.photoBytes != null) {
                                        R.string.editor_change_photo
                                    } else {
                                        R.string.editor_add_photo
                                    },
                                ),
                            )
                        }
                        if (draft.photoBytes != null) {
                            TextButton(
                                onClick = { draft = draft.copy(photoBytes = null, photoChanged = true) },
                            ) {
                                Text(stringResource(R.string.editor_remove_photo), color = cs.error)
                            }
                        }
                    }
                }

                // Account Selector (only for new contacts when accounts exist)
                if (!draft.isEditing && accounts.isNotEmpty()) {
                    val selectedAcc = accounts.firstOrNull {
                        it.name == draft.accountName && it.type == draft.accountType
                    } ?: accounts.first()
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = cs.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { accountMenuExpanded = true }
                                    .padding(horizontal = 18.dp, vertical = 14.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AccountCircle,
                                    contentDescription = null,
                                    tint = cs.primary,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.editor_save_to_account),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = cs.onSurfaceVariant,
                                    )
                                    Text(
                                        text = selectedAcc.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = cs.onSurface,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                )
                            }
                            DropdownMenu(
                                expanded = accountMenuExpanded,
                                onDismissRequest = { accountMenuExpanded = false },
                            ) {
                                accounts.forEach { acc ->
                                    DropdownMenuItem(
                                        text = { Text(acc.displayName) },
                                        onClick = {
                                            accountMenuExpanded = false
                                            draft = draft.copy(
                                                accountName = acc.name,
                                                accountType = acc.type,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // Name Card
                EditorSectionCard(
                    title = stringResource(R.string.editor_section_name),
                    icon = Icons.Rounded.Person,
                ) {
                    AnimatedVisibility(visible = showMoreNameFields) {
                        OutlinedTextField(
                            value = draft.prefix,
                            onValueChange = { draft = draft.copy(prefix = it) },
                            label = { Text(stringResource(R.string.editor_prefix)) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        )
                    }

                    OutlinedTextField(
                        value = draft.givenName,
                        onValueChange = { draft = draft.copy(givenName = it) },
                        label = { Text(stringResource(R.string.editor_first_name)) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    AnimatedVisibility(visible = showMoreNameFields) {
                        OutlinedTextField(
                            value = draft.middleName,
                            onValueChange = { draft = draft.copy(middleName = it) },
                            label = { Text(stringResource(R.string.editor_middle_name)) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        )
                    }

                    OutlinedTextField(
                        value = draft.familyName,
                        onValueChange = { draft = draft.copy(familyName = it) },
                        label = { Text(stringResource(R.string.editor_last_name)) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    AnimatedVisibility(visible = showMoreNameFields) {
                        OutlinedTextField(
                            value = draft.suffix,
                            onValueChange = { draft = draft.copy(suffix = it) },
                            label = { Text(stringResource(R.string.editor_suffix)) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                        )
                    }

                    TextButton(
                        onClick = { showMoreNameFields = !showMoreNameFields },
                        modifier = Modifier.align(Alignment.End),
                    ) {
                        Icon(
                            imageVector = if (showMoreNameFields) {
                                Icons.Rounded.ExpandLess
                            } else {
                                Icons.Rounded.ExpandMore
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            stringResource(
                                if (showMoreNameFields) {
                                    R.string.editor_fewer_name_fields
                                } else {
                                    R.string.editor_more_name_fields
                                },
                            ),
                        )
                    }
                }

                // Phones Card
                EditorSectionCard(
                    title = stringResource(R.string.editor_phone_number),
                    icon = Icons.Rounded.Phone,
                ) {
                    val phoneTypes = listOf(
                        Phone.TYPE_MOBILE,
                        Phone.TYPE_HOME,
                        Phone.TYPE_WORK,
                        Phone.TYPE_MAIN,
                        Phone.TYPE_OTHER,
                    )
                    draft.phones.forEachIndexed { index, entry ->
                        if (index > 0) Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedTextField(
                                value = entry.number,
                                onValueChange = { newValue ->
                                    val updated = draft.phones.toMutableList()
                                    val isForeignRow = entry.rawContactId != null && entry.rawContactId != draft.rawContactId
                                    updated[index] = entry.copy(
                                        dataId = if (isForeignRow) null else entry.dataId,
                                        rawContactId = if (isForeignRow) null else entry.rawContactId,
                                        number = newValue,
                                    )
                                    draft = draft.copy(phones = updated)
                                },
                                label = { Text(stringResource(R.string.editor_phone_number)) },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                modifier = Modifier.weight(1f),
                            )

                            TypeDropdownChip(
                                label = phoneTypeLabel(entry.type, entry.customLabel),
                                options = phoneTypes.map { t -> t to phoneTypeLabel(t) },
                                onSelect = { newType ->
                                    val updated = draft.phones.toMutableList()
                                    val isForeignRow = entry.rawContactId != null && entry.rawContactId != draft.rawContactId
                                    updated[index] = entry.copy(
                                        dataId = if (isForeignRow) null else entry.dataId,
                                        rawContactId = if (isForeignRow) null else entry.rawContactId,
                                        type = newType,
                                        customLabel = null,
                                    )
                                    draft = draft.copy(phones = updated)
                                },
                            )

                            if (draft.phones.size > 1 || entry.number.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        val updated = draft.phones.toMutableList()
                                        if (updated.size > 1) {
                                            updated.removeAt(index)
                                        } else {
                                            updated[0] = entry.copy(number = "")
                                        }
                                        draft = draft.copy(phones = updated)
                                    },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.RemoveCircleOutline,
                                        contentDescription = stringResource(R.string.delete),
                                        tint = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    FilledTonalButton(
                        onClick = {
                            draft = draft.copy(phones = draft.phones + PhoneEntry(number = ""))
                        },
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.editor_add_phone))
                    }
                }

                // Emails Card
                EditorSectionCard(
                    title = stringResource(R.string.editor_email_address),
                    icon = Icons.Rounded.Email,
                ) {
                    val emailTypes = listOf(Email.TYPE_HOME, Email.TYPE_WORK, Email.TYPE_OTHER)
                    draft.emails.forEachIndexed { index, entry ->
                        if (index > 0) Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedTextField(
                                value = entry.address,
                                onValueChange = { newValue ->
                                    val updated = draft.emails.toMutableList()
                                    val isForeignRow = entry.rawContactId != null && entry.rawContactId != draft.rawContactId
                                    updated[index] = entry.copy(
                                        dataId = if (isForeignRow) null else entry.dataId,
                                        rawContactId = if (isForeignRow) null else entry.rawContactId,
                                        address = newValue,
                                    )
                                    draft = draft.copy(emails = updated)
                                },
                                label = { Text(stringResource(R.string.editor_email_address)) },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                modifier = Modifier.weight(1f),
                            )

                            TypeDropdownChip(
                                label = emailTypeLabel(entry.type, entry.customLabel),
                                options = emailTypes.map { t -> t to emailTypeLabel(t) },
                                onSelect = { newType ->
                                    val updated = draft.emails.toMutableList()
                                    val isForeignRow = entry.rawContactId != null && entry.rawContactId != draft.rawContactId
                                    updated[index] = entry.copy(
                                        dataId = if (isForeignRow) null else entry.dataId,
                                        rawContactId = if (isForeignRow) null else entry.rawContactId,
                                        type = newType,
                                        customLabel = null,
                                    )
                                    draft = draft.copy(emails = updated)
                                },
                            )

                            if (draft.emails.size > 1 || entry.address.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        val updated = draft.emails.toMutableList()
                                        if (updated.size > 1) {
                                            updated.removeAt(index)
                                        } else {
                                            updated[0] = entry.copy(address = "")
                                        }
                                        draft = draft.copy(emails = updated)
                                    },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.RemoveCircleOutline,
                                        contentDescription = stringResource(R.string.delete),
                                        tint = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    FilledTonalButton(
                        onClick = {
                            draft = draft.copy(emails = draft.emails + EmailEntry(address = ""))
                        },
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.editor_add_email))
                    }
                }

                // Work Card
                EditorSectionCard(
                    title = stringResource(R.string.label_organization),
                    icon = Icons.Rounded.Business,
                ) {
                    OutlinedTextField(
                        value = draft.company,
                        onValueChange = { draft = draft.copy(company = it) },
                        label = { Text(stringResource(R.string.editor_company)) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = draft.title,
                        onValueChange = { draft = draft.copy(title = it) },
                        label = { Text(stringResource(R.string.editor_job_title)) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Address & Website Card
                EditorSectionCard(
                    title = stringResource(R.string.editor_address),
                    icon = Icons.Rounded.LocationOn,
                ) {
                    val addressTypes = listOf(
                        StructuredPostal.TYPE_HOME,
                        StructuredPostal.TYPE_WORK,
                        StructuredPostal.TYPE_OTHER,
                    )
                    draft.addresses.forEachIndexed { index, entry ->
                        if (index > 0) Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedTextField(
                                value = entry.formattedAddress,
                                onValueChange = { newValue ->
                                    val updated = draft.addresses.toMutableList()
                                    val isForeignRow = entry.rawContactId != null && entry.rawContactId != draft.rawContactId
                                    updated[index] = entry.copy(
                                        dataId = if (isForeignRow) null else entry.dataId,
                                        rawContactId = if (isForeignRow) null else entry.rawContactId,
                                        formattedAddress = newValue,
                                    )
                                    draft = draft.copy(addresses = updated)
                                },
                                label = { Text(stringResource(R.string.editor_address)) },
                                maxLines = 3,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.weight(1f),
                            )
                            TypeDropdownChip(
                                label = addressTypeLabel(entry.type, entry.customLabel),
                                options = addressTypes.map { t -> t to addressTypeLabel(t) },
                                onSelect = { newType ->
                                    val updated = draft.addresses.toMutableList()
                                    val isForeignRow = entry.rawContactId != null && entry.rawContactId != draft.rawContactId
                                    updated[index] = entry.copy(
                                        dataId = if (isForeignRow) null else entry.dataId,
                                        rawContactId = if (isForeignRow) null else entry.rawContactId,
                                        type = newType,
                                        customLabel = null,
                                    )
                                    draft = draft.copy(addresses = updated)
                                },
                            )
                            IconButton(
                                onClick = {
                                    val updated = draft.addresses.toMutableList()
                                    updated.removeAt(index)
                                    draft = draft.copy(addresses = updated)
                                },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RemoveCircleOutline,
                                    contentDescription = stringResource(R.string.delete),
                                    tint = cs.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (draft.addresses.isNotEmpty()) Spacer(modifier = Modifier.height(8.dp))
                    FilledTonalButton(
                        onClick = {
                            draft = draft.copy(
                                addresses = draft.addresses + AddressEntry(formattedAddress = ""),
                            )
                        },
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.editor_add_address))
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = draft.website,
                        onValueChange = { draft = draft.copy(website = it) },
                        label = { Text(stringResource(R.string.editor_website)) },
                        leadingIcon = { Icon(Icons.Rounded.Language, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Birthday & Notes Card
                EditorSectionCard(
                    title = stringResource(R.string.section_about_notes),
                    icon = Icons.Rounded.Notes,
                ) {
                    Surface(
                        onClick = { showBirthdayPicker = true },
                        shape = RoundedCornerShape(16.dp),
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Cake,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.editor_birthday),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cs.onSurfaceVariant,
                                )
                                Text(
                                    text = draft.birthday.ifBlank { stringResource(R.string.editor_pick_birthday) },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (draft.birthday.isNotBlank()) cs.onSurface else cs.onSurfaceVariant,
                                )
                            }
                            if (draft.birthday.isNotBlank()) {
                                IconButton(
                                    onClick = { draft = draft.copy(birthday = "") },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.clear),
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = draft.notes,
                        onValueChange = { draft = draft.copy(notes = it) },
                        label = { Text(stringResource(R.string.editor_notes)) },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Labels Card
                EditorSectionCard(
                    title = stringResource(R.string.label_groups),
                    icon = Icons.AutoMirrored.Rounded.Label,
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        groups.forEach { group ->
                            val selected = group.id in draft.selectedGroupIds
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val next = if (selected) {
                                        draft.selectedGroupIds - group.id
                                    } else {
                                        draft.selectedGroupIds + group.id
                                    }
                                    draft = draft.copy(selectedGroupIds = next)
                                },
                                label = { Text(group.title) },
                                leadingIcon = if (selected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                            )
                        }

                        FilterChip(
                            selected = false,
                            onClick = { showNewLabelDialog = true },
                            label = { Text(stringResource(R.string.new_label)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.editor_discard_title)) },
            text = { Text(stringResource(R.string.editor_discard_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onCancel()
                    },
                ) {
                    Text(stringResource(R.string.discard), color = cs.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(stringResource(R.string.keep_editing))
                }
            },
        )
    }

    if (showBirthdayPicker) {
        val initialMillis = remember(draft.birthday) {
            runCatching {
                LocalDate.parse(draft.birthday, DateTimeFormatter.ISO_LOCAL_DATE)
                    .atStartOfDay(ZoneOffset.UTC)
                    .toInstant()
                    .toEpochMilli()
            }.getOrNull()
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showBirthdayPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            val formatted = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                                .format(DateTimeFormatter.ISO_LOCAL_DATE)
                            draft = draft.copy(birthday = formatted)
                        }
                        showBirthdayPicker = false
                    },
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showBirthdayPicker = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showNewLabelDialog) {
        CreateLabelDialog(
            onDismiss = { showNewLabelDialog = false },
            onCreate = { title ->
                showNewLabelDialog = false
                onCreateGroup(title) { newGroupId ->
                    draft = draft.copy(selectedGroupIds = draft.selectedGroupIds + newGroupId)
                }
            },
        )
    }
}

@Composable
private fun EditorSectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = cs.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 12.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.primary,
                )
            }
            content()
        }
    }
}

@Composable
private fun TypeDropdownChip(
    label: String,
    options: List<Pair<Int, String>>,
    onSelect: (Int) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }

    Box {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(14.dp),
            color = cs.secondaryContainer,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSecondaryContainer,
                    maxLines = 1,
                )
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = cs.onSecondaryContainer,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            options.forEach { (typeId, optionLabel) ->
                DropdownMenuItem(
                    text = { Text(optionLabel) },
                    onClick = {
                        expanded = false
                        onSelect(typeId)
                    },
                )
            }
        }
    }
}

@Composable
fun CreateLabelDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.new_label)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.label_name_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = text.trim()
                    if (trimmed.isNotEmpty()) onCreate(trimmed)
                },
                enabled = text.isNotBlank(),
            ) {
                Text(stringResource(R.string.create_label))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
