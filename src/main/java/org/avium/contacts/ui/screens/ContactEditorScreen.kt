/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch
import org.avium.contacts.R
import org.avium.contacts.data.AddressEntry
import org.avium.contacts.data.ContactAccount
import org.avium.contacts.data.ContactDraft
import org.avium.contacts.data.ContactGroup
import org.avium.contacts.data.EmailEntry
import org.avium.contacts.data.PhoneEntry
import org.avium.contacts.data.computeBirthdayDisplayInfo
import org.avium.contacts.ui.components.ContactAvatar
import org.avium.contacts.ui.components.ExpressiveCircleIconButton
import org.avium.contacts.ui.components.ExpressivePressSurface
import org.avium.contacts.ui.components.ExpressiveSegmentedItemSurface
import org.avium.contacts.ui.components.addressTypeLabel
import org.avium.contacts.ui.components.emailTypeLabel
import org.avium.contacts.ui.components.phoneTypeLabel
import org.avium.contacts.ui.components.rememberContactsResponsiveSpec

private enum class NameFieldSlot {
    PREFIX,
    FAMILY,
    MIDDLE,
    GIVEN,
    SUFFIX,
}

private enum class DateEventTarget {
    BIRTHDAY,
    ANNIVERSARY,
}

private enum class CustomLabelKind {
    PHONE,
    EMAIL,
    ADDRESS,
}

private data class CustomLabelRequest(
    val kind: CustomLabelKind,
    val index: Int,
    val initialLabel: String,
)

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalLayoutApi::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun ContactEditorScreen(
    initialDraft: ContactDraft,
    draft: ContactDraft,
    onDraftChange: (ContactDraft) -> Unit,
    accounts: List<ContactAccount>,
    groups: List<ContactGroup>,
    isSaving: Boolean,
    onSave: (ContactDraft) -> Unit,
    onCancel: () -> Unit,
    onCreateGroup: (String, String?, String?, (Long) -> Unit) -> Unit,
    onCompressPhoto: suspend (Uri) -> ByteArray?,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val spec = rememberContactsResponsiveSpec()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val latestDraft by rememberUpdatedState(draft)
    val latestOnDraftChange by rememberUpdatedState(onDraftChange)

    val stackFieldControls = spec.isNarrow || density.fontScale >= 1.25f
    val fieldInnerHPad = if (spec.isNarrow) 12.dp else 16.dp
    val avatarOuterSize = if (spec.isCompactHeight) 88.dp else 112.dp
    val avatarInnerSize = if (spec.isCompactHeight) 80.dp else 104.dp

    val isCjkLocale = remember {
        Locale.getDefault().language in setOf("zh", "ja", "ko")
    }
    var showMoreNameFields by remember(initialDraft) {
        mutableStateOf(
            initialDraft.prefix.isNotBlank() ||
                initialDraft.middleName.isNotBlank() ||
                initialDraft.suffix.isNotBlank(),
        )
    }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var activeDatePickerTarget by remember { mutableStateOf<DateEventTarget?>(null) }
    var showPhotoSourceDialog by remember { mutableStateOf(false) }
    var customLabelRequest by remember { mutableStateOf<CustomLabelRequest?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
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
                latestOnDraftChange(latestDraft.copy(photoBytes = compressed, photoChanged = true))
            } else {
                onShowMessage(context.getString(R.string.photo_load_failed))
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
    val galleryPickLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            handlePickedPhoto(result.data?.data)
        }
    }
    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        if (success) {
            handlePickedPhoto(pendingCameraUri)
        }
    }

    fun launchCameraCapture() {
        runCatching {
            val dir = File(context.cacheDir, "camera").apply { mkdirs() }
            val cutoff = System.currentTimeMillis() - 3_600_000L
            dir.listFiles()?.forEach { f -> if (f.lastModified() < cutoff) f.delete() }
            val photoFile = File(dir, "capture_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "org.avium.contacts.fileprovider", photoFile)
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        }.onFailure {
            onShowMessage(context.getString(R.string.no_app_available))
        }
    }

    fun launchPhotoPicker() {
        val canUseSystemPhotoPicker = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context) &&
            Intent(MediaStore.ACTION_PICK_IMAGES).resolveActivity(context.packageManager) != null

        val launched = if (canUseSystemPhotoPicker) {
            runCatching {
                pickVisualMediaLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            }.isSuccess
        } else {
            false
        }
        if (!launched) {
            val getContentOk = runCatching { getContentLauncher.launch("image/*") }.isSuccess
            if (!getContentOk) {
                val pickIntent = Intent(
                    Intent.ACTION_PICK,
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                ).apply {
                    type = "image/*"
                }
                runCatching { galleryPickLauncher.launch(pickIntent) }.onFailure {
                    onShowMessage(context.getString(R.string.no_app_available))
                }
            }
        }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        containerColor = cs.surfaceContainer,
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumFlexibleTopAppBar(
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = cs.surfaceContainer,
                    scrolledContainerColor = cs.surfaceContainer,
                ),
                navigationIcon = {
                    ExpressiveCircleIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cancel),
                        onClick = { requestExit() },
                        enabled = !isSaving,
                        size = 40.dp,
                        iconSize = 21.dp,
                        containerColor = cs.surfaceContainerHighest,
                        contentColor = cs.onSurface,
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp),
                    )
                },
                title = {
                    Text(
                        text = stringResource(
                            if (draft.isEditing) R.string.edit_contact else R.string.create_contact,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSave(draft)
                        },
                        shapes = ButtonDefaults.shapes(),
                        enabled = !isSaving,
                        contentPadding = PaddingValues(
                            horizontal = if (spec.isNarrow) 16.dp else 20.dp,
                            vertical = 0.dp,
                        ),
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .height(40.dp),
                    ) {
                        if (isSaving) {
                            LoadingIndicator(
                                color = cs.onPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.save),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .displayCutoutPadding()
                .imePadding(),
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize(),
            ) {
                // Scrollable form body with MD3E segmented field groups
                Column(
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(
                            start = spec.horizontalPadding,
                            end = spec.horizontalPadding,
                            top = 8.dp,
                            bottom = innerPadding.calculateBottomPadding(),
                        ),
                ) {
                    // Avatar Picker Section
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = if (spec.isCompactHeight) 4.dp else 8.dp),
                    ) {
                        val avatarInteraction = remember { MutableInteractionSource() }
                        val avatarPressed by avatarInteraction.collectIsPressedAsState()
                        val avatarScale by animateFloatAsState(
                            targetValue = if (avatarPressed) 0.93f else 1f,
                            animationSpec = spring(dampingRatio = 0.56f, stiffness = 540f),
                            label = "editor_avatar_scale",
                        )
                        val editorHeroShape = CircleShape
                        Box(
                            modifier = Modifier
                                .size(avatarOuterSize)
                                .graphicsLayer {
                                    scaleX = avatarScale
                                    scaleY = avatarScale
                                }
                                .clip(editorHeroShape)
                                .clickable(
                                    interactionSource = avatarInteraction,
                                    indication = ripple(bounded = true),
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        showPhotoSourceDialog = true
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            ContactAvatar(
                                contactId = if (draft.photoChanged) null else draft.contactId,
                                displayName = draft.buildDisplayName(),
                                photoBytes = draft.photoBytes,
                                size = avatarInnerSize,
                                shape = editorHeroShape,
                                isHero = true,
                                preferHighRes = true,
                            )
                            Surface(
                                shape = CircleShape,
                                color = cs.primaryContainer,
                                border = BorderStroke(2.dp, cs.surfaceContainer),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp)
                                    .size(32.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.CameraAlt,
                                        contentDescription = stringResource(R.string.editor_change_photo),
                                        tint = cs.onPrimaryContainer,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showPhotoSourceDialog = true
                                },
                                shapes = ButtonDefaults.shapes(),
                            ) {
                                Text(
                                    text = stringResource(
                                        if (draft.photoBytes != null) {
                                            R.string.editor_change_photo
                                        } else {
                                            R.string.editor_add_photo
                                        },
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            if (draft.photoBytes != null) {
                                TextButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onDraftChange(draft.copy(photoBytes = null, photoChanged = true))
                                    },
                                ) {
                                    Text(
                                        text = stringResource(R.string.editor_remove_photo),
                                        color = cs.error,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }

                    // Account Selector (only for new contacts when accounts exist)
                    if (!draft.isEditing && accounts.isNotEmpty()) {
                        val selectedAcc = accounts.firstOrNull {
                            it.name == draft.accountName && it.type == draft.accountType
                        } ?: accounts.first()
                        Box {
                            ExpressiveSegmentedItemSurface(
                                index = 0,
                                count = 1,
                                onClick = { accountMenuExpanded = true },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = fieldInnerHPad, vertical = 14.dp),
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
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        tint = cs.onSurfaceVariant,
                                    )
                                }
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
                                            val compatibleGroupIds = groups
                                                .filter { it.accountName == acc.name && it.accountType == acc.type }
                                                .map { it.id }
                                                .toSet()
                                            onDraftChange(
                                                draft.copy(
                                                    accountName = acc.name,
                                                    accountType = acc.type,
                                                    selectedGroupIds = draft.selectedGroupIds.intersect(compatibleGroupIds),
                                                ),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // Name Segmented Group (CJK locales show Family name before Given name)
                    val visibleNameSlots = remember(showMoreNameFields, isCjkLocale) {
                        buildList {
                            if (showMoreNameFields) add(NameFieldSlot.PREFIX)
                            if (isCjkLocale) {
                                add(NameFieldSlot.FAMILY)
                                if (showMoreNameFields) add(NameFieldSlot.MIDDLE)
                                add(NameFieldSlot.GIVEN)
                            } else {
                                add(NameFieldSlot.GIVEN)
                                if (showMoreNameFields) add(NameFieldSlot.MIDDLE)
                                add(NameFieldSlot.FAMILY)
                            }
                            if (showMoreNameFields) add(NameFieldSlot.SUFFIX)
                        }
                    }
                    val nameSegmentCount = visibleNameSlots.size + 1
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        EditorSectionHeader(
                            title = stringResource(R.string.editor_section_name),
                            icon = Icons.Rounded.Person,
                        )
                        visibleNameSlots.forEachIndexed { idx, slot ->
                            ExpressiveSegmentedItemSurface(
                                index = idx,
                                count = nameSegmentCount,
                            ) {
                                Box(modifier = Modifier.padding(horizontal = fieldInnerHPad, vertical = 10.dp)) {
                                    when (slot) {
                                        NameFieldSlot.PREFIX -> OutlinedTextField(
                                            value = draft.prefix,
                                            onValueChange = { onDraftChange(draft.copy(prefix = it)) },
                                            label = { Text(stringResource(R.string.editor_prefix)) },
                                            singleLine = true,
                                            shape = RoundedCornerShape(16.dp),
                                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        NameFieldSlot.FAMILY -> OutlinedTextField(
                                            value = draft.familyName,
                                            onValueChange = { onDraftChange(draft.copy(familyName = it)) },
                                            label = { Text(stringResource(R.string.editor_last_name)) },
                                            singleLine = true,
                                            shape = RoundedCornerShape(16.dp),
                                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        NameFieldSlot.MIDDLE -> OutlinedTextField(
                                            value = draft.middleName,
                                            onValueChange = { onDraftChange(draft.copy(middleName = it)) },
                                            label = { Text(stringResource(R.string.editor_middle_name)) },
                                            singleLine = true,
                                            shape = RoundedCornerShape(16.dp),
                                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        NameFieldSlot.GIVEN -> OutlinedTextField(
                                            value = draft.givenName,
                                            onValueChange = { onDraftChange(draft.copy(givenName = it)) },
                                            label = { Text(stringResource(R.string.editor_first_name)) },
                                            singleLine = true,
                                            shape = RoundedCornerShape(16.dp),
                                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        NameFieldSlot.SUFFIX -> OutlinedTextField(
                                            value = draft.suffix,
                                            onValueChange = { onDraftChange(draft.copy(suffix = it)) },
                                            label = { Text(stringResource(R.string.editor_suffix)) },
                                            singleLine = true,
                                            shape = RoundedCornerShape(16.dp),
                                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }
                        ExpressiveSegmentedItemSurface(
                            index = visibleNameSlots.size,
                            count = nameSegmentCount,
                            onClick = { showMoreNameFields = !showMoreNameFields },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = fieldInnerHPad, vertical = 13.dp),
                            ) {
                                Icon(
                                    imageVector = if (showMoreNameFields) {
                                        Icons.Rounded.ExpandLess
                                    } else {
                                        Icons.Rounded.ExpandMore
                                    },
                                    contentDescription = null,
                                    tint = cs.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(
                                        if (showMoreNameFields) {
                                            R.string.editor_fewer_name_fields
                                        } else {
                                            R.string.editor_more_name_fields
                                        },
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = cs.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // Phones Segmented Group (multi-RawContact safe, custom label, default phone toggle)
                    val phoneTypes = listOf(
                        Phone.TYPE_MOBILE,
                        Phone.TYPE_HOME,
                        Phone.TYPE_WORK,
                        Phone.TYPE_MAIN,
                        Phone.TYPE_OTHER,
                    )
                    val phoneSegmentCount = draft.phones.size + 1
                    val showDefaultPhoneToggle = draft.phones.size > 1
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        EditorSectionHeader(
                            title = stringResource(R.string.editor_phone_number),
                            icon = Icons.Rounded.Phone,
                        )
                        draft.phones.forEachIndexed { index, entry ->
                            val showRemove = draft.phones.size > 1 || entry.number.isNotEmpty()
                            ExpressiveSegmentedItemSurface(
                                index = index,
                                count = phoneSegmentCount,
                            ) {
                                AdaptiveTypedFieldRow(
                                    stacked = stackFieldControls,
                                    horizontalPadding = fieldInnerHPad,
                                    field = { fieldModifier ->
                                        OutlinedTextField(
                                            value = entry.number,
                                            onValueChange = { newValue ->
                                                val updated = draft.phones.toMutableList()
                                                updated[index] = entry.copy(number = newValue)
                                                onDraftChange(draft.copy(phones = updated))
                                            },
                                            label = { Text(stringResource(R.string.editor_phone_number)) },
                                            singleLine = true,
                                            shape = RoundedCornerShape(16.dp),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                            modifier = fieldModifier,
                                        )
                                    },
                                    typeChip = {
                                        TypeDropdownChip(
                                            label = phoneTypeLabel(entry.type, entry.customLabel),
                                            options = phoneTypes.map { t -> t to phoneTypeLabel(t) },
                                            onSelect = { newType ->
                                                val updated = draft.phones.toMutableList()
                                                updated[index] = entry.copy(
                                                    type = newType,
                                                    customLabel = null,
                                                )
                                                onDraftChange(draft.copy(phones = updated))
                                            },
                                            onSelectCustom = {
                                                customLabelRequest = CustomLabelRequest(
                                                    kind = CustomLabelKind.PHONE,
                                                    index = index,
                                                    initialLabel = entry.customLabel.orEmpty(),
                                                )
                                            },
                                        )
                                    },
                                    defaultButton = if (showDefaultPhoneToggle) {
                                        {
                                            ExpressiveCircleIconButton(
                                                icon = if (entry.isSuperPrimary) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                                contentDescription = stringResource(R.string.set_as_default),
                                                onClick = {
                                                    val updated = draft.phones.mapIndexed { i, p ->
                                                        p.copy(isSuperPrimary = (i == index))
                                                    }
                                                    onDraftChange(draft.copy(phones = updated))
                                                },
                                                size = 36.dp,
                                                iconSize = 20.dp,
                                                containerColor = if (entry.isSuperPrimary) cs.primaryContainer else Color.Transparent,
                                                contentColor = if (entry.isSuperPrimary) cs.primary else cs.onSurfaceVariant,
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    removeButton = if (showRemove) {
                                        {
                                            ExpressiveCircleIconButton(
                                                icon = Icons.Rounded.RemoveCircleOutline,
                                                contentDescription = stringResource(R.string.delete),
                                                onClick = {
                                                    val updated = draft.phones.toMutableList()
                                                    if (updated.size > 1) {
                                                        updated.removeAt(index)
                                                    } else {
                                                        updated[0] = entry.copy(number = "")
                                                    }
                                                    onDraftChange(draft.copy(phones = updated))
                                                },
                                                size = 36.dp,
                                                iconSize = 20.dp,
                                                containerColor = Color.Transparent,
                                                contentColor = cs.onSurfaceVariant,
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }

                        SegmentedAddRow(
                            index = draft.phones.size,
                            count = phoneSegmentCount,
                            label = stringResource(R.string.editor_add_phone),
                            onClick = {
                                onDraftChange(draft.copy(phones = draft.phones + PhoneEntry(number = "")))
                            },
                        )
                    }

                    // Emails Segmented Group
                    val emailTypes = listOf(Email.TYPE_HOME, Email.TYPE_WORK, Email.TYPE_OTHER)
                    val emailSegmentCount = draft.emails.size + 1
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        EditorSectionHeader(
                            title = stringResource(R.string.editor_email_address),
                            icon = Icons.Rounded.Email,
                        )
                        draft.emails.forEachIndexed { index, entry ->
                            val showRemove = draft.emails.size > 1 || entry.address.isNotEmpty()
                            ExpressiveSegmentedItemSurface(
                                index = index,
                                count = emailSegmentCount,
                            ) {
                                AdaptiveTypedFieldRow(
                                    stacked = stackFieldControls,
                                    horizontalPadding = fieldInnerHPad,
                                    field = { fieldModifier ->
                                        OutlinedTextField(
                                            value = entry.address,
                                            onValueChange = { newValue ->
                                                val updated = draft.emails.toMutableList()
                                                updated[index] = entry.copy(address = newValue)
                                                onDraftChange(draft.copy(emails = updated))
                                            },
                                            label = { Text(stringResource(R.string.editor_email_address)) },
                                            singleLine = true,
                                            shape = RoundedCornerShape(16.dp),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                            modifier = fieldModifier,
                                        )
                                    },
                                    typeChip = {
                                        TypeDropdownChip(
                                            label = emailTypeLabel(entry.type, entry.customLabel),
                                            options = emailTypes.map { t -> t to emailTypeLabel(t) },
                                            onSelect = { newType ->
                                                val updated = draft.emails.toMutableList()
                                                updated[index] = entry.copy(
                                                    type = newType,
                                                    customLabel = null,
                                                )
                                                onDraftChange(draft.copy(emails = updated))
                                            },
                                            onSelectCustom = {
                                                customLabelRequest = CustomLabelRequest(
                                                    kind = CustomLabelKind.EMAIL,
                                                    index = index,
                                                    initialLabel = entry.customLabel.orEmpty(),
                                                )
                                            },
                                        )
                                    },
                                    removeButton = if (showRemove) {
                                        {
                                            ExpressiveCircleIconButton(
                                                icon = Icons.Rounded.RemoveCircleOutline,
                                                contentDescription = stringResource(R.string.delete),
                                                onClick = {
                                                    val updated = draft.emails.toMutableList()
                                                    if (updated.size > 1) {
                                                        updated.removeAt(index)
                                                    } else {
                                                        updated[0] = entry.copy(address = "")
                                                    }
                                                    onDraftChange(draft.copy(emails = updated))
                                                },
                                                size = 36.dp,
                                                iconSize = 20.dp,
                                                containerColor = Color.Transparent,
                                                contentColor = cs.onSurfaceVariant,
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }

                        SegmentedAddRow(
                            index = draft.emails.size,
                            count = emailSegmentCount,
                            label = stringResource(R.string.editor_add_email),
                            onClick = {
                                onDraftChange(draft.copy(emails = draft.emails + EmailEntry(address = "")))
                            },
                        )
                    }

                    // Work Segmented Group
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        EditorSectionHeader(
                            title = stringResource(R.string.label_organization),
                            icon = Icons.Rounded.Business,
                        )
                        ExpressiveSegmentedItemSurface(index = 0, count = 2) {
                            Box(modifier = Modifier.padding(horizontal = fieldInnerHPad, vertical = 10.dp)) {
                                OutlinedTextField(
                                    value = draft.company,
                                    onValueChange = { onDraftChange(draft.copy(company = it)) },
                                    label = { Text(stringResource(R.string.editor_company)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        ExpressiveSegmentedItemSurface(index = 1, count = 2) {
                            Box(modifier = Modifier.padding(horizontal = fieldInnerHPad, vertical = 10.dp)) {
                                OutlinedTextField(
                                    value = draft.title,
                                    onValueChange = { onDraftChange(draft.copy(title = it)) },
                                    label = { Text(stringResource(R.string.editor_job_title)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    // Address & Website Segmented Group
                    val addressTypes = listOf(
                        StructuredPostal.TYPE_HOME,
                        StructuredPostal.TYPE_WORK,
                        StructuredPostal.TYPE_OTHER,
                    )
                    val addressSegmentCount = draft.addresses.size + 2
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        EditorSectionHeader(
                            title = stringResource(R.string.editor_address),
                            icon = Icons.Rounded.LocationOn,
                        )
                        draft.addresses.forEachIndexed { index, entry ->
                            ExpressiveSegmentedItemSurface(
                                index = index,
                                count = addressSegmentCount,
                            ) {
                                AdaptiveTypedFieldRow(
                                    stacked = stackFieldControls,
                                    horizontalPadding = fieldInnerHPad,
                                    field = { fieldModifier ->
                                        OutlinedTextField(
                                            value = entry.formattedAddress,
                                            onValueChange = { newValue ->
                                                val updated = draft.addresses.toMutableList()
                                                updated[index] = entry.copy(formattedAddress = newValue)
                                                onDraftChange(draft.copy(addresses = updated))
                                            },
                                            label = { Text(stringResource(R.string.editor_address)) },
                                            maxLines = 3,
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = fieldModifier,
                                        )
                                    },
                                    typeChip = {
                                        TypeDropdownChip(
                                            label = addressTypeLabel(entry.type, entry.customLabel),
                                            options = addressTypes.map { t -> t to addressTypeLabel(t) },
                                            onSelect = { newType ->
                                                val updated = draft.addresses.toMutableList()
                                                updated[index] = entry.copy(
                                                    type = newType,
                                                    customLabel = null,
                                                )
                                                onDraftChange(draft.copy(addresses = updated))
                                            },
                                            onSelectCustom = {
                                                customLabelRequest = CustomLabelRequest(
                                                    kind = CustomLabelKind.ADDRESS,
                                                    index = index,
                                                    initialLabel = entry.customLabel.orEmpty(),
                                                )
                                            },
                                        )
                                    },
                                    removeButton = {
                                        ExpressiveCircleIconButton(
                                            icon = Icons.Rounded.RemoveCircleOutline,
                                            contentDescription = stringResource(R.string.delete),
                                            onClick = {
                                                val updated = draft.addresses.toMutableList()
                                                updated.removeAt(index)
                                                onDraftChange(draft.copy(addresses = updated))
                                            },
                                            size = 36.dp,
                                            iconSize = 20.dp,
                                            containerColor = Color.Transparent,
                                            contentColor = cs.onSurfaceVariant,
                                        )
                                    },
                                )
                            }
                        }

                        SegmentedAddRow(
                            index = draft.addresses.size,
                            count = addressSegmentCount,
                            label = stringResource(R.string.editor_add_address),
                            onClick = {
                                onDraftChange(
                                    draft.copy(
                                        addresses = draft.addresses + AddressEntry(formattedAddress = ""),
                                    ),
                                )
                            },
                        )

                        ExpressiveSegmentedItemSurface(
                            index = draft.addresses.size + 1,
                            count = addressSegmentCount,
                        ) {
                            Box(modifier = Modifier.padding(horizontal = fieldInnerHPad, vertical = 10.dp)) {
                                OutlinedTextField(
                                    value = draft.website,
                                    onValueChange = { onDraftChange(draft.copy(website = it)) },
                                    label = { Text(stringResource(R.string.editor_website)) },
                                    leadingIcon = { Icon(Icons.Rounded.Language, contentDescription = null) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    // Birthday, Anniversary & Notes Segmented Group
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        EditorSectionHeader(
                            title = stringResource(R.string.section_about_notes),
                            icon = Icons.Rounded.Notes,
                        )
                        ExpressiveSegmentedItemSurface(
                            index = 0,
                            count = 3,
                            onClick = { activeDatePickerTarget = DateEventTarget.BIRTHDAY },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = fieldInnerHPad, vertical = 14.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Cake,
                                    contentDescription = null,
                                    tint = cs.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                val bdayInfo = remember(draft.birthday) {
                                    if (draft.birthday.isNotBlank()) computeBirthdayDisplayInfo(draft.birthday) else null
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.editor_birthday),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = cs.onSurfaceVariant,
                                    )
                                    Text(
                                        text = draft.birthday.removePrefix("--").ifBlank {
                                            stringResource(R.string.editor_pick_birthday)
                                        },
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (draft.birthday.isNotBlank()) cs.onSurface else cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!bdayInfo?.lunarLabel.isNullOrBlank()) {
                                        Text(
                                            text = bdayInfo?.lunarLabel.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (draft.birthday.isNotBlank()) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    ExpressiveCircleIconButton(
                                        icon = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.clear),
                                        onClick = { onDraftChange(draft.copy(birthday = "")) },
                                        size = 32.dp,
                                        iconSize = 18.dp,
                                        containerColor = cs.surfaceContainerHighest,
                                        contentColor = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        ExpressiveSegmentedItemSurface(
                            index = 1,
                            count = 3,
                            onClick = { activeDatePickerTarget = DateEventTarget.ANNIVERSARY },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = fieldInnerHPad, vertical = 14.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Event,
                                    contentDescription = null,
                                    tint = cs.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.editor_anniversary),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = cs.onSurfaceVariant,
                                    )
                                    Text(
                                        text = draft.anniversary.removePrefix("--").ifBlank {
                                            stringResource(R.string.editor_pick_anniversary)
                                        },
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (draft.anniversary.isNotBlank()) cs.onSurface else cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (draft.anniversary.isNotBlank()) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    ExpressiveCircleIconButton(
                                        icon = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.clear),
                                        onClick = { onDraftChange(draft.copy(anniversary = "")) },
                                        size = 32.dp,
                                        iconSize = 18.dp,
                                        containerColor = cs.surfaceContainerHighest,
                                        contentColor = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        ExpressiveSegmentedItemSurface(index = 2, count = 3) {
                            Box(modifier = Modifier.padding(horizontal = fieldInnerHPad, vertical = 10.dp)) {
                                OutlinedTextField(
                                    value = draft.notes,
                                    onValueChange = { onDraftChange(draft.copy(notes = it)) },
                                    label = { Text(stringResource(R.string.editor_notes)) },
                                    minLines = 3,
                                    maxLines = 6,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    // Labels Segmented Group (scoped to contact's account)
                    val accountGroups = remember(groups, draft.accountName, draft.accountType, draft.selectedGroupIds) {
                        groups.filter { group ->
                            val sameAccount = group.accountName == draft.accountName && group.accountType == draft.accountType
                            sameAccount && (!group.readOnly || group.id in draft.selectedGroupIds)
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        EditorSectionHeader(
                            title = stringResource(R.string.label_groups),
                            icon = Icons.AutoMirrored.Rounded.Label,
                        )
                        ExpressiveSegmentedItemSurface(index = 0, count = 1) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = fieldInnerHPad, vertical = 14.dp),
                            ) {
                                accountGroups.forEach { group ->
                                    val selected = group.id in draft.selectedGroupIds
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            val next = if (selected) {
                                                draft.selectedGroupIds - group.id
                                            } else {
                                                draft.selectedGroupIds + group.id
                                            }
                                            onDraftChange(draft.copy(selectedGroupIds = next))
                                        },
                                        label = {
                                            Text(
                                                text = group.title,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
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
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        showNewLabelDialog = true
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(R.string.new_label),
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    },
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
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            containerColor = cs.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.editor_discard_title)) },
            text = { Text(stringResource(R.string.editor_discard_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showDiscardDialog = false
                        onCancel()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cs.error,
                        contentColor = cs.onError,
                    ),
                ) {
                    Text(stringResource(R.string.discard))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showDiscardDialog = false }) {
                    Text(stringResource(R.string.keep_editing))
                }
            },
        )
    }

    activeDatePickerTarget?.let { target ->
        val currentDateStr = if (target == DateEventTarget.BIRTHDAY) draft.birthday else draft.anniversary
        val initialMillis = remember(target, currentDateStr) {
            runCatching {
                val raw = currentDateStr.trim()
                val normalized = if (raw.startsWith("--") && raw.length == 7) {
                    "${LocalDate.now().year}-${raw.substring(2)}"
                } else {
                    raw
                }
                LocalDate.parse(normalized, DateTimeFormatter.ISO_LOCAL_DATE)
                    .atStartOfDay(ZoneOffset.UTC)
                    .toInstant()
                    .toEpochMilli()
            }.getOrNull()
        }
        var omitYear by remember(target, currentDateStr) {
            mutableStateOf(currentDateStr.trim().startsWith("--"))
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { activeDatePickerTarget = null },
            confirmButton = {
                Button(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            val localDate = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                            val formatted = if (omitYear) {
                                String.format(Locale.US, "--%02d-%02d", localDate.monthValue, localDate.dayOfMonth)
                            } else {
                                localDate.format(DateTimeFormatter.ISO_LOCAL_DATE)
                            }
                            if (target == DateEventTarget.BIRTHDAY) {
                                onDraftChange(draft.copy(birthday = formatted))
                            } else {
                                onDraftChange(draft.copy(anniversary = formatted))
                            }
                        }
                        activeDatePickerTarget = null
                    },
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { activeDatePickerTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { omitYear = !omitYear }
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                ) {
                    Checkbox(
                        checked = omitYear,
                        onCheckedChange = { omitYear = it },
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.editor_omit_year),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurface,
                    )
                }
                DatePicker(state = datePickerState)
            }
        }
    }

    if (showPhotoSourceDialog) {
        AlertDialog(
            onDismissRequest = { showPhotoSourceDialog = false },
            containerColor = cs.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.photo_picker_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    ExpressiveSegmentedItemSurface(
                        index = 0,
                        count = 2,
                        outerRadius = 20.dp,
                        innerRadius = 4.dp,
                        containerColor = cs.surfaceBright,
                        onClick = {
                            showPhotoSourceDialog = false
                            launchCameraCapture()
                        },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = null, tint = cs.primary)
                            Text(
                                text = stringResource(R.string.photo_take_camera),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                    ExpressiveSegmentedItemSurface(
                        index = 1,
                        count = 2,
                        outerRadius = 20.dp,
                        innerRadius = 4.dp,
                        containerColor = cs.surfaceBright,
                        onClick = {
                            showPhotoSourceDialog = false
                            launchPhotoPicker()
                        },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = cs.primary)
                            Text(
                                text = stringResource(R.string.photo_choose_gallery),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                OutlinedButton(onClick = { showPhotoSourceDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    customLabelRequest?.let { req ->
        var labelText by remember(req) { mutableStateOf(req.initialLabel) }
        AlertDialog(
            onDismissRequest = { customLabelRequest = null },
            containerColor = cs.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.custom_label_title)) },
            text = {
                OutlinedTextField(
                    value = labelText,
                    onValueChange = { labelText = it },
                    label = { Text(stringResource(R.string.custom_label_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    enabled = labelText.isNotBlank(),
                    onClick = {
                        val trimmed = labelText.trim()
                        if (trimmed.isNotEmpty()) {
                            when (req.kind) {
                                CustomLabelKind.PHONE -> {
                                    if (req.index in draft.phones.indices) {
                                        val updated = draft.phones.toMutableList()
                                        updated[req.index] = updated[req.index].copy(
                                            type = Phone.TYPE_CUSTOM,
                                            customLabel = trimmed,
                                        )
                                        onDraftChange(draft.copy(phones = updated))
                                    }
                                }
                                CustomLabelKind.EMAIL -> {
                                    if (req.index in draft.emails.indices) {
                                        val updated = draft.emails.toMutableList()
                                        updated[req.index] = updated[req.index].copy(
                                            type = Email.TYPE_CUSTOM,
                                            customLabel = trimmed,
                                        )
                                        onDraftChange(draft.copy(emails = updated))
                                    }
                                }
                                CustomLabelKind.ADDRESS -> {
                                    if (req.index in draft.addresses.indices) {
                                        val updated = draft.addresses.toMutableList()
                                        updated[req.index] = updated[req.index].copy(
                                            type = StructuredPostal.TYPE_CUSTOM,
                                            customLabel = trimmed,
                                        )
                                        onDraftChange(draft.copy(addresses = updated))
                                    }
                                }
                            }
                        }
                        customLabelRequest = null
                    },
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { customLabelRequest = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showNewLabelDialog) {
        CreateLabelDialog(
            onDismiss = { showNewLabelDialog = false },
            onCreate = { title ->
                showNewLabelDialog = false
                onCreateGroup(title, latestDraft.accountName, latestDraft.accountType) { newGroupId ->
                    latestOnDraftChange(
                        latestDraft.copy(selectedGroupIds = latestDraft.selectedGroupIds + newGroupId),
                    )
                }
            },
        )
    }
}

/**
 * Adaptive field + type chip + remove button layout:
 * stacks controls cleanly below the text field on narrow (<360dp) screens or large font scales
 * so the OutlinedTextField is never crushed.
 */
@Composable
private fun AdaptiveTypedFieldRow(
    stacked: Boolean,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    field: @Composable (Modifier) -> Unit,
    typeChip: @Composable () -> Unit,
    defaultButton: (@Composable () -> Unit)? = null,
    removeButton: (@Composable () -> Unit)?,
) {
    if (stacked) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = 10.dp),
        ) {
            field(Modifier.fillMaxWidth())
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                typeChip()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (defaultButton != null) defaultButton()
                    if (removeButton != null) removeButton()
                }
            }
        }
    } else {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = 10.dp),
        ) {
            field(Modifier.weight(1f))
            typeChip()
            if (defaultButton != null) {
                defaultButton()
            }
            if (removeButton != null) {
                removeButton()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EditorSectionHeader(
    title: String,
    icon: ImageVector,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(start = 12.dp, bottom = 6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = cs.primary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelLargeEmphasized,
            color = cs.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SegmentedAddRow(
    index: Int,
    count: Int,
    label: String,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ExpressiveSegmentedItemSurface(
        index = index,
        count = count,
        onClick = onClick,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(19.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = cs.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TypeDropdownChip(
    label: String,
    options: List<Pair<Int, String>>,
    onSelect: (Int) -> Unit,
    onSelectCustom: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }

    Box {
        ExpressivePressSurface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(14.dp),
            color = cs.secondaryContainer,
            contentColor = cs.onSecondaryContainer,
            pressedScale = 0.93f,
            modifier = Modifier.widthIn(max = 120.dp),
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
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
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
            if (onSelectCustom != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.type_custom)) },
                    onClick = {
                        expanded = false
                        onSelectCustom()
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
    val cs = MaterialTheme.colorScheme
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(28.dp),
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
            Button(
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
            OutlinedButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
