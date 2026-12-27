/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.ui.screens

import androidx.compose.foundation.shape.CircleShape
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.Message
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.avium.contacts.R
import org.avium.contacts.data.AddressEntry
import org.avium.contacts.data.ContactDetail
import org.avium.contacts.data.EmailEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.avium.contacts.data.PhoneEntry
import org.avium.contacts.data.VCardHelper
import org.avium.contacts.data.computeBirthdayDisplayInfo
import org.avium.contacts.ui.components.ContactActions
import org.avium.contacts.ui.components.ContactAvatar
import org.avium.contacts.ui.components.ContactsResponsiveSpec
import org.avium.contacts.ui.components.ExpressiveCircleIconButton
import org.avium.contacts.ui.components.ExpressiveSegmentedItemSurface
import org.avium.contacts.ui.components.addressTypeLabel
import org.avium.contacts.ui.components.emailTypeLabel
import org.avium.contacts.ui.components.phoneTypeLabel
import org.avium.contacts.ui.components.rememberContactsResponsiveSpec

private enum class DetailQuickAction {
    CALL,
    MESSAGE,
    VIDEO,
    EMAIL,
}

private sealed interface DetailInfoItem {
    data class PhoneItem(val phone: PhoneEntry) : DetailInfoItem
    data class EmailItem(val email: EmailEntry) : DetailInfoItem
    data class AddressItem(val address: AddressEntry) : DetailInfoItem
    data class WebsiteItem(val url: String) : DetailInfoItem
    data class BirthdayItem(val date: String) : DetailInfoItem
    data class AnniversaryItem(val date: String) : DetailInfoItem
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ContactDetailScreen(
    detail: ContactDetail?,
    isLoading: Boolean,
    isBlocked: Boolean?,
    isBusyVCard: Boolean = false,
    onBack: () -> Unit,
    onEdit: (ContactDetail) -> Unit,
    onToggleStarred: (Long, Boolean) -> Unit,
    onShareVCard: (ContactDetail) -> Unit,
    onExportVCard: (ContactDetail) -> Unit,
    onPickRingtone: (ContactDetail) -> Unit,
    onToggleBlock: (ContactDetail) -> Unit,
    onShareQrBitmap: (Bitmap, String) -> Unit,
    onDelete: (Long) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val spec = rememberContactsResponsiveSpec()
    val haptic = LocalHapticFeedback.current
    var menuExpanded by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showQrCardDialog by remember { mutableStateOf(false) }
    var pendingQuickAction by remember { mutableStateOf<DetailQuickAction?>(null) }

    if (detail == null) {
        Surface(
            color = cs.surfaceContainer,
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .displayCutoutPadding(),
                contentAlignment = Alignment.Center,
            ) {
                if (isLoading) {
                    ContainedLoadingIndicator()
                }
            }
        }
        return
    }

        val displayName = detail.displayName.ifBlank {
            detail.primaryPhone?.number ?: detail.primaryEmail?.address ?: stringResource(R.string.unnamed_contact)
        }
        val primaryPhone = detail.primaryPhone?.number
        val primaryEmail = detail.primaryEmail?.address

        val starContainerColor by animateColorAsState(
            targetValue = if (detail.starred) cs.primaryContainer else cs.surfaceContainerHighest,
            animationSpec = tween(200),
            label = "detail_star_bg",
        )
        val starContentColor by animateColorAsState(
            targetValue = if (detail.starred) cs.onPrimaryContainer else cs.onSurface,
            animationSpec = tween(200),
            label = "detail_star_fg",
        )
        val starPopScale by animateFloatAsState(
            targetValue = if (detail.starred) 1.08f else 1f,
            animationSpec = spring(dampingRatio = 0.52f, stiffness = 500f),
            label = "detail_star_pop",
        )

        val contactInfoItems = remember(detail) {
            buildList<DetailInfoItem> {
                detail.phones.forEach { add(DetailInfoItem.PhoneItem(it)) }
                detail.emails.forEach { add(DetailInfoItem.EmailItem(it)) }
                detail.addresses.forEach { add(DetailInfoItem.AddressItem(it)) }
                if (detail.website.isNotBlank()) add(DetailInfoItem.WebsiteItem(detail.website))
                if (detail.birthday.isNotBlank()) add(DetailInfoItem.BirthdayItem(detail.birthday))
                if (detail.anniversary.isNotBlank()) add(DetailInfoItem.AnniversaryItem(detail.anniversary))
            }
        }

        val topBtnSize = 40.dp
        val topActionGap = if (spec.isNarrow) 6.dp else 8.dp
        val heroRingSize = when {
            spec.isCompactHeight -> 86.dp
            spec.isNarrow -> 106.dp
            else -> 122.dp
        }
        val heroAvatarSize = when {
            spec.isCompactHeight -> 78.dp
            spec.isNarrow -> 98.dp
            else -> 114.dp
        }
        val scrollState = rememberScrollState()
        val showCollapsedTitle by remember(scrollState) {
            derivedStateOf { scrollState.value > 220 }
        }
        val collapsedTitleAlpha by animateFloatAsState(
            targetValue = if (showCollapsedTitle) 1f else 0f,
            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
            label = "detail_collapsed_title_alpha",
        )

        Scaffold(
            containerColor = cs.surfaceContainer,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = cs.surfaceContainer,
                        scrolledContainerColor = cs.surfaceContainer,
                    ),
                    navigationIcon = {
                        ExpressiveCircleIconButton(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            onClick = onBack,
                            size = topBtnSize,
                            iconSize = 21.dp,
                            containerColor = cs.surfaceContainerHighest,
                            contentColor = cs.onSurface,
                            modifier = Modifier.padding(start = 12.dp, end = 4.dp),
                        )
                    },
                    title = {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.titleLargeEmphasized,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.graphicsLayer { alpha = collapsedTitleAlpha },
                        )
                    },
                    actions = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(topActionGap),
                            modifier = Modifier.padding(end = 12.dp),
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onEdit(detail)
                                },
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(
                                    horizontal = if (spec.isNarrow) 12.dp else 16.dp,
                                    vertical = 0.dp,
                                ),
                                modifier = Modifier.height(topBtnSize),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = stringResource(R.string.edit),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            ExpressiveCircleIconButton(
                                icon = if (detail.starred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = stringResource(
                                    if (detail.starred) R.string.action_unfavorite else R.string.action_favorite,
                                ),
                                onClick = { onToggleStarred(detail.id, detail.starred) },
                                size = topBtnSize,
                                iconSize = 20.dp,
                                containerColor = starContainerColor,
                                contentColor = starContentColor,
                                modifier = Modifier.graphicsLayer {
                                    scaleX = starPopScale
                                    scaleY = starPopScale
                                    clip = false
                                },
                            )

                            ExpressiveCircleIconButton(
                                icon = Icons.Rounded.Share,
                                contentDescription = stringResource(R.string.action_share_vcard),
                                onClick = { onShareVCard(detail) },
                                size = topBtnSize,
                                iconSize = 19.dp,
                                containerColor = cs.surfaceContainerHighest,
                                contentColor = cs.onSurface,
                            )

                            Box {
                                ExpressiveCircleIconButton(
                                    icon = Icons.Rounded.MoreVert,
                                    contentDescription = stringResource(R.string.more_options),
                                    onClick = { menuExpanded = true },
                                    size = topBtnSize,
                                    iconSize = 20.dp,
                                    containerColor = cs.surfaceContainerHighest,
                                    contentColor = cs.onSurface,
                                )

                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_qr_card)) },
                                        leadingIcon = { Icon(Icons.Rounded.QrCode2, contentDescription = null) },
                                        onClick = {
                                            menuExpanded = false
                                            showQrCardDialog = true
                                        },
                                    )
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
                    .verticalScroll(scrollState),
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxWidth()
                        .padding(bottom = innerPadding.calculateBottomPadding()),
                ) {

                AnimatedVisibility(visible = isBusyVCard) {
                    LinearWavyProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spec.horizontalPadding, vertical = 4.dp),
                    )
                }

                // Expressive Hero Header (adapts gracefully on short/landscape screens)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = spec.horizontalPadding + 8.dp,
                            vertical = if (spec.isCompactHeight) 6.dp else 12.dp,
                        ),
                ) {
                    val heroShape = CircleShape
                    Surface(
                        shape = heroShape,
                        color = cs.surfaceBright,
                        border = BorderStroke(3.dp, cs.primaryContainer.copy(alpha = 0.65f)),
                        modifier = Modifier.size(heroRingSize),
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(4.dp)) {
                            ContactAvatar(
                                contactId = detail.id,
                                displayName = displayName,
                                photoUri = detail.photoUri,
                                photoBytes = detail.photoBytes,
                                size = heroAvatarSize,
                                shape = heroShape,
                                isHero = true,
                                preferHighRes = true,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(if (spec.isCompactHeight) 8.dp else 14.dp))

                    Text(
                        text = displayName,
                        style = if (spec.isCompactHeight || spec.isNarrow) {
                            MaterialTheme.typography.headlineSmall
                        } else {
                            MaterialTheme.typography.headlineMedium
                        },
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

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showQrCardDialog = true
                            },
                            shapes = ButtonDefaults.shapes(),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = cs.surfaceContainerHighest,
                                contentColor = cs.onSurface,
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QrCode2,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_qr_card),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        if (isBlocked == true) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = cs.errorContainer,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Block,
                                        contentDescription = null,
                                        tint = cs.onErrorContainer,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.contact_blocked_badge),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = cs.onErrorContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }

                // 4 Circular MD3E Quick-Action Buttons: weight(1f) slots + adaptive exact circles
                Row(
                    horizontalArrangement = Arrangement.spacedBy(if (spec.isNarrow) 6.dp else 10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = spec.horizontalPadding,
                            vertical = if (spec.isCompactHeight) 8.dp else 12.dp,
                        ),
                ) {
                    QuickActionCircle(
                        spec = spec,
                        icon = Icons.Rounded.Call,
                        label = stringResource(R.string.action_call),
                        enabled = !primaryPhone.isNullOrBlank(),
                        emphasized = true,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (detail.phones.size > 1) {
                                pendingQuickAction = DetailQuickAction.CALL
                            } else {
                                primaryPhone?.let { ContactActions.dial(context, it, onShowMessage) }
                            }
                        },
                    )
                    QuickActionCircle(
                        spec = spec,
                        icon = Icons.AutoMirrored.Rounded.Message,
                        label = stringResource(R.string.action_message),
                        enabled = !primaryPhone.isNullOrBlank(),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (detail.phones.size > 1) {
                                pendingQuickAction = DetailQuickAction.MESSAGE
                            } else {
                                primaryPhone?.let { ContactActions.sendSms(context, it, onShowMessage) }
                            }
                        },
                    )
                    QuickActionCircle(
                        spec = spec,
                        icon = Icons.Rounded.Videocam,
                        label = stringResource(R.string.action_video),
                        enabled = !primaryPhone.isNullOrBlank(),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (detail.phones.size > 1) {
                                pendingQuickAction = DetailQuickAction.VIDEO
                            } else {
                                primaryPhone?.let { ContactActions.startVideoCall(context, it, onShowMessage) }
                            }
                        },
                    )
                    QuickActionCircle(
                        spec = spec,
                        icon = Icons.Rounded.Email,
                        label = stringResource(R.string.action_email),
                        enabled = !primaryEmail.isNullOrBlank(),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (detail.emails.size > 1) {
                                pendingQuickAction = DetailQuickAction.EMAIL
                            } else {
                                primaryEmail?.let { ContactActions.sendEmail(context, it, onShowMessage) }
                            }
                        },
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                // MD3E Segmented Info & Action Groups (24dp outer / 6dp inner / 2dp gap)
                Column(
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spec.horizontalPadding, vertical = 4.dp),
                ) {
                    // Contact Info Segmented Group
                    if (contactInfoItems.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            DetailSectionTitle(stringResource(R.string.section_contact_info))
                            contactInfoItems.forEachIndexed { idx, item ->
                                when (item) {
                                    is DetailInfoItem.PhoneItem -> {
                                        val phone = item.phone
                                        val typeText = phoneTypeLabel(phone.type, phone.customLabel)
                                        val sub = if (phone.isSuperPrimary) {
                                            "$typeText · ${stringResource(R.string.label_default)}"
                                        } else {
                                            typeText
                                        }
                                        ExpressiveSegmentedItemSurface(
                                            index = idx,
                                            count = contactInfoItems.size,
                                            onClick = { ContactActions.dial(context, phone.number, onShowMessage) },
                                            onLongClick = {
                                                ContactActions.copyToClipboard(
                                                    context,
                                                    typeText,
                                                    phone.number,
                                                    onShowMessage,
                                                )
                                            },
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(
                                                        horizontal = if (spec.isNarrow) 14.dp else 16.dp,
                                                        vertical = 13.dp,
                                                    ),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Call,
                                                    contentDescription = null,
                                                    tint = cs.primary,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                                Spacer(modifier = Modifier.width(if (spec.isNarrow) 12.dp else 14.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = phone.number,
                                                        style = MaterialTheme.typography.bodyLarge,
                                                        fontWeight = FontWeight.Medium,
                                                        color = cs.onSurface,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        text = sub,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = cs.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(8.dp))
                                                ExpressiveCircleIconButton(
                                                    icon = Icons.AutoMirrored.Rounded.Message,
                                                    contentDescription = stringResource(R.string.action_message),
                                                    onClick = {
                                                        ContactActions.sendSms(context, phone.number, onShowMessage)
                                                    },
                                                    size = if (spec.isNarrow) 36.dp else 38.dp,
                                                    iconSize = 18.dp,
                                                    containerColor = cs.secondaryContainer.copy(alpha = 0.78f),
                                                    contentColor = cs.onSecondaryContainer,
                                                )
                                            }
                                        }
                                    }

                                    is DetailInfoItem.EmailItem -> {
                                        val email = item.email
                                        val typeText = emailTypeLabel(email.type, email.customLabel)
                                        SegmentedInfoActionRow(
                                            spec = spec,
                                            index = idx,
                                            count = contactInfoItems.size,
                                            icon = Icons.Rounded.Email,
                                            primary = email.address,
                                            secondary = typeText,
                                            onClick = { ContactActions.sendEmail(context, email.address, onShowMessage) },
                                            onLongClick = {
                                                ContactActions.copyToClipboard(context, typeText, email.address, onShowMessage)
                                            },
                                        )
                                    }

                                    is DetailInfoItem.AddressItem -> {
                                        val addr = item.address
                                        val typeText = addressTypeLabel(addr.type, addr.customLabel)
                                        SegmentedInfoActionRow(
                                            spec = spec,
                                            index = idx,
                                            count = contactInfoItems.size,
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

                                    is DetailInfoItem.WebsiteItem -> {
                                        val webLabel = stringResource(R.string.label_website)
                                        SegmentedInfoActionRow(
                                            spec = spec,
                                            index = idx,
                                            count = contactInfoItems.size,
                                            icon = Icons.Rounded.Language,
                                            primary = item.url,
                                            secondary = webLabel,
                                            onClick = { ContactActions.openWebsite(context, item.url, onShowMessage) },
                                            onLongClick = {
                                                ContactActions.copyToClipboard(context, webLabel, item.url, onShowMessage)
                                            },
                                        )
                                    }

                                    is DetailInfoItem.BirthdayItem -> {
                                        val bdayLabel = stringResource(R.string.label_birthday)
                                        val bdayInfo = remember(item.date) { computeBirthdayDisplayInfo(item.date) }
                                        val shownDate = bdayInfo?.formattedSolarDate ?: item.date.removePrefix("--")
                                        val primaryText = if (!bdayInfo?.lunarLabel.isNullOrBlank()) {
                                            "$shownDate · ${bdayInfo?.lunarLabel}"
                                        } else {
                                            shownDate
                                        }
                                        val countdownText = bdayInfo?.daysUntilNextBirthday?.let { days ->
                                            if (days == 0) {
                                                stringResource(R.string.birthday_today)
                                            } else {
                                                stringResource(R.string.birthday_countdown_days, days)
                                            }
                                        }
                                        ExpressiveSegmentedItemSurface(
                                            index = idx,
                                            count = contactInfoItems.size,
                                            onClick = {
                                                ContactActions.copyToClipboard(context, bdayLabel, primaryText, onShowMessage)
                                            },
                                            onLongClick = {
                                                ContactActions.copyToClipboard(context, bdayLabel, primaryText, onShowMessage)
                                            },
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.Top,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(
                                                        horizontal = if (spec.isNarrow) 14.dp else 16.dp,
                                                        vertical = 14.dp,
                                                    ),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Cake,
                                                    contentDescription = null,
                                                    tint = cs.primary,
                                                    modifier = Modifier.padding(top = 2.dp).size(20.dp),
                                                )
                                                Spacer(modifier = Modifier.width(if (spec.isNarrow) 12.dp else 14.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = primaryText,
                                                        style = MaterialTheme.typography.bodyLarge,
                                                        color = cs.onSurface,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                    FlowRow(
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                                    ) {
                                                        Text(
                                                            text = bdayLabel,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = cs.onSurfaceVariant,
                                                            modifier = Modifier.align(Alignment.CenterVertically),
                                                        )
                                                        if (!countdownText.isNullOrBlank()) {
                                                            Surface(
                                                                shape = RoundedCornerShape(10.dp),
                                                                color = cs.tertiaryContainer,
                                                            ) {
                                                                Text(
                                                                    text = countdownText,
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = cs.onTertiaryContainer,
                                                                    maxLines = 1,
                                                                    softWrap = false,
                                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    is DetailInfoItem.AnniversaryItem -> {
                                        val annivLabel = stringResource(R.string.label_anniversary)
                                        val shownDate = item.date.removePrefix("--")
                                        SegmentedInfoActionRow(
                                            spec = spec,
                                            index = idx,
                                            count = contactInfoItems.size,
                                            icon = Icons.Rounded.Event,
                                            primary = shownDate,
                                            secondary = annivLabel,
                                            onClick = {
                                                ContactActions.copyToClipboard(context, annivLabel, shownDate, onShowMessage)
                                            },
                                            onLongClick = {
                                                ContactActions.copyToClipboard(context, annivLabel, shownDate, onShowMessage)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // About & Notes Segmented Group
                    val hasOrg = detail.company.isNotBlank() || detail.title.isNotBlank()
                    val hasNotes = detail.notes.isNotBlank()
                    if (hasOrg || hasNotes) {
                        val aboutCount = (if (hasOrg) 1 else 0) + (if (hasNotes) 1 else 0)
                        var aboutIdx = 0
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            DetailSectionTitle(stringResource(R.string.section_about_notes))
                            if (hasOrg) {
                                val workLabel = stringResource(R.string.label_organization)
                                SegmentedInfoActionRow(
                                    spec = spec,
                                    index = aboutIdx++,
                                    count = aboutCount,
                                    icon = Icons.Rounded.Business,
                                    primary = detail.company.ifBlank { detail.title },
                                    secondary = if (detail.company.isNotBlank() && detail.title.isNotBlank()) {
                                        detail.title
                                    } else {
                                        workLabel
                                    },
                                    onClick = {
                                        ContactActions.copyToClipboard(
                                            context,
                                            workLabel,
                                            detail.organizationSubtitle,
                                            onShowMessage,
                                        )
                                    },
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
                            if (hasNotes) {
                                val notesLabel = stringResource(R.string.label_notes)
                                SegmentedInfoActionRow(
                                    spec = spec,
                                    index = aboutIdx,
                                    count = aboutCount,
                                    icon = Icons.Rounded.Notes,
                                    primary = detail.notes,
                                    secondary = notesLabel,
                                    maxLines = 12,
                                    onClick = {
                                        ContactActions.copyToClipboard(context, notesLabel, detail.notes, onShowMessage)
                                    },
                                    onLongClick = {
                                        ContactActions.copyToClipboard(context, notesLabel, detail.notes, onShowMessage)
                                    },
                                )
                            }
                        }
                    }

                    // Account & Labels Segmented Group
                    val accountGroupCount = 1 + if (detail.groupTitles.isNotEmpty()) 1 else 0
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        DetailSectionTitle(stringResource(R.string.section_account_labels))
                        val accountLabel = detail.accountName?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.device_account)
                        ExpressiveSegmentedItemSurface(
                            index = 0,
                            count = accountGroupCount,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = if (spec.isNarrow) 14.dp else 16.dp,
                                        vertical = 14.dp,
                                    ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AccountCircle,
                                    contentDescription = null,
                                    tint = cs.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(if (spec.isNarrow) 12.dp else 14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = accountLabel,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = cs.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = stringResource(R.string.label_saved_in),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        if (detail.groupTitles.isNotEmpty()) {
                            ExpressiveSegmentedItemSurface(
                                index = 1,
                                count = accountGroupCount,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            horizontal = if (spec.isNarrow) 14.dp else 16.dp,
                                            vertical = 14.dp,
                                        ),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Label,
                                        contentDescription = null,
                                        tint = cs.primary,
                                        modifier = Modifier.padding(top = 4.dp).size(20.dp),
                                    )
                                    Spacer(modifier = Modifier.width(if (spec.isNarrow) 12.dp else 14.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f),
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
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Management Actions Segmented Group (QR Card, Custom Ringtone, Share/Export vCard, Block, Delete)
                    val canBlockContact = detail.phones.any { it.number.isNotBlank() }
                    val mgmtCount = 5 + if (canBlockContact) 1 else 0
                    var mgmtIdx = 0
                    val ringtoneSubtitle = detail.customRingtoneTitle?.takeIf { it.isNotBlank() }
                        ?: if (!detail.customRingtone.isNullOrBlank()) {
                            stringResource(R.string.ringtone_custom)
                        } else {
                            stringResource(R.string.ringtone_default)
                        }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        DetailSectionTitle(stringResource(R.string.more_options))
                        DetailManagementActionRow(
                            spec = spec,
                            index = mgmtIdx++,
                            count = mgmtCount,
                            icon = Icons.Rounded.QrCode2,
                            title = stringResource(R.string.action_qr_card),
                            tint = cs.primary,
                            textColor = cs.onSurface,
                            onClick = { showQrCardDialog = true },
                        )
                        DetailManagementActionRow(
                            spec = spec,
                            index = mgmtIdx++,
                            count = mgmtCount,
                            icon = Icons.Rounded.NotificationsActive,
                            title = stringResource(R.string.action_custom_ringtone),
                            subtitle = ringtoneSubtitle,
                            tint = cs.primary,
                            textColor = cs.onSurface,
                            onClick = { onPickRingtone(detail) },
                        )
                        DetailManagementActionRow(
                            spec = spec,
                            index = mgmtIdx++,
                            count = mgmtCount,
                            icon = Icons.Rounded.Share,
                            title = stringResource(R.string.action_share_vcard),
                            tint = cs.primary,
                            textColor = cs.onSurface,
                            onClick = { onShareVCard(detail) },
                        )
                        DetailManagementActionRow(
                            spec = spec,
                            index = mgmtIdx++,
                            count = mgmtCount,
                            icon = Icons.Rounded.FileDownload,
                            title = stringResource(R.string.action_export_vcard),
                            tint = cs.primary,
                            textColor = cs.onSurface,
                            onClick = { onExportVCard(detail) },
                        )
                        if (canBlockContact) {
                            val blockedNow = isBlocked == true
                            DetailManagementActionRow(
                                spec = spec,
                                index = mgmtIdx++,
                                count = mgmtCount,
                                icon = Icons.Rounded.Block,
                                title = stringResource(
                                    if (blockedNow) R.string.action_unblock_contact else R.string.action_block_contact,
                                ),
                                tint = if (blockedNow) cs.primary else cs.error,
                                textColor = if (blockedNow) cs.onSurface else cs.error,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleBlock(detail)
                                },
                            )
                        }
                        DetailManagementActionRow(
                            spec = spec,
                            index = mgmtIdx,
                            count = mgmtCount,
                            icon = Icons.Rounded.Delete,
                            title = stringResource(R.string.delete),
                            tint = cs.error,
                            textColor = cs.error,
                            onClick = { showDeleteDialog = true },
                        )
                    }
                }

                    Spacer(modifier = Modifier.height(28.dp))
                }
            }
        }

        if (showQrCardDialog) {
            val qrPayload = remember(detail) { VCardHelper.toCompactVCard(detail) }
            val qrSubtitle = listOfNotNull(
                detail.primaryPhone?.number?.takeIf { it.isNotBlank() },
                detail.primaryEmail?.address?.takeIf { it.isNotBlank() },
                detail.company.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            ContactQrBusinessCardDialog(
                title = displayName,
                subtitle = qrSubtitle,
                vCardPayload = qrPayload,
                onShareImage = { bmp ->
                    showQrCardDialog = false
                    onShareQrBitmap(bmp, displayName)
                },
                onDismiss = { showQrCardDialog = false },
            )
        }

        if (showDeleteDialog) {
            AlertDialog(
                onDismissRequest = { showDeleteDialog = false },
                containerColor = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(28.dp),
                title = { Text(stringResource(R.string.delete_contact_title)) },
                text = { Text(stringResource(R.string.delete_contact_message, displayName)) },
                confirmButton = {
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showDeleteDialog = false
                            onDelete(detail.id)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = cs.error,
                            contentColor = cs.onError,
                        ),
                    ) {
                        Text(stringResource(R.string.delete))
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { showDeleteDialog = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }

        pendingQuickAction?.let { action ->
            val isEmail = action == DetailQuickAction.EMAIL
            AlertDialog(
                onDismissRequest = { pendingQuickAction = null },
                containerColor = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(28.dp),
                title = {
                    Text(
                        stringResource(
                            if (isEmail) R.string.choose_email_for else R.string.choose_number_for,
                            displayName,
                        ),
                    )
                },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    ) {
                        if (isEmail) {
                            detail.emails.forEachIndexed { idx, email ->
                                ExpressiveSegmentedItemSurface(
                                    index = idx,
                                    count = detail.emails.size,
                                    outerRadius = 20.dp,
                                    innerRadius = 4.dp,
                                    containerColor = cs.surfaceBright,
                                    onClick = {
                                        pendingQuickAction = null
                                        ContactActions.sendEmail(context, email.address, onShowMessage)
                                    },
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 11.dp),
                                    ) {
                                        Text(
                                            text = email.address,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Text(
                                            text = emailTypeLabel(email.type, email.customLabel),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        } else {
                            detail.phones.forEachIndexed { idx, phone ->
                                ExpressiveSegmentedItemSurface(
                                    index = idx,
                                    count = detail.phones.size,
                                    outerRadius = 20.dp,
                                    innerRadius = 4.dp,
                                    containerColor = cs.surfaceBright,
                                    onClick = {
                                        pendingQuickAction = null
                                        when (action) {
                                            DetailQuickAction.CALL -> ContactActions.dial(context, phone.number, onShowMessage)
                                            DetailQuickAction.MESSAGE -> ContactActions.sendSms(context, phone.number, onShowMessage)
                                            DetailQuickAction.VIDEO -> ContactActions.startVideoCall(context, phone.number, onShowMessage)
                                            DetailQuickAction.EMAIL -> Unit
                                        }
                                    },
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 11.dp),
                                    ) {
                                        Text(
                                            text = phone.number,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        val typeLabel = phoneTypeLabel(phone.type, phone.customLabel)
                                        Text(
                                            text = if (phone.isSuperPrimary) {
                                                "$typeLabel · ${stringResource(R.string.label_default)}"
                                            } else {
                                                typeLabel
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    OutlinedButton(onClick = { pendingQuickAction = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DetailSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLargeEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 8.dp),
    )
}

@Composable
private fun QuickActionCircle(
    spec: ContactsResponsiveSpec,
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    emphasized: Boolean = false,
    modifier: Modifier = Modifier,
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
    val circleSize = when {
        spec.isNarrow -> 48.dp
        spec.isCompactHeight -> 50.dp
        else -> 54.dp
    }
    val iconSize = if (spec.isNarrow) 21.dp else 24.dp
    val pressedCorner = if (spec.isNarrow) 14.dp else 16.dp

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier,
    ) {
        ExpressiveCircleIconButton(
            icon = icon,
            contentDescription = label,
            onClick = onClick,
            enabled = enabled,
            size = circleSize,
            iconSize = iconSize,
            containerColor = bgColor,
            contentColor = fgColor,
            pressedScale = 0.88f,
            pressedCorner = pressedCorner,
        )
        Text(
            text = label,
            style = if (spec.isNarrow) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            color = if (enabled) cs.onSurfaceVariant else cs.onSurfaceVariant.copy(alpha = 0.4f),
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SegmentedInfoActionRow(
    spec: ContactsResponsiveSpec,
    index: Int,
    count: Int,
    icon: ImageVector,
    primary: String,
    secondary: String,
    maxLines: Int = 3,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    SegmentedListItem(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        onLongClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onLongClick()
        },
        modifier = Modifier.heightIn(min = 72.dp),
        shapes = ListItemDefaults.segmentedShapes(
            index = index.coerceIn(0, (count - 1).coerceAtLeast(0)),
            count = count.coerceAtLeast(1),
        ),
        colors = ListItemDefaults.segmentedColors(
            containerColor = cs.surfaceBright,
            contentColor = cs.onSurface,
            leadingContentColor = cs.primary,
            supportingContentColor = cs.onSurfaceVariant,
        ),
        contentPadding = PaddingValues(
            horizontal = if (spec.isNarrow) 14.dp else 16.dp,
            vertical = 12.dp,
        ),
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(20.dp),
            )
        },
        supportingContent = if (secondary.isNotBlank()) {
            {
                Text(
                    text = secondary,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            null
        },
    ) {
        Text(
            text = primary,
            style = MaterialTheme.typography.bodyLarge,
            color = cs.onSurface,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DetailManagementActionRow(
    spec: ContactsResponsiveSpec,
    index: Int,
    count: Int,
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    tint: Color,
    textColor: Color,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    SegmentedListItem(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        modifier = Modifier.heightIn(min = 72.dp),
        shapes = ListItemDefaults.segmentedShapes(
            index = index.coerceIn(0, (count - 1).coerceAtLeast(0)),
            count = count.coerceAtLeast(1),
        ),
        colors = ListItemDefaults.segmentedColors(
            containerColor = cs.surfaceBright,
            contentColor = textColor,
            leadingContentColor = tint,
            supportingContentColor = cs.onSurfaceVariant,
        ),
        contentPadding = PaddingValues(
            horizontal = if (spec.isNarrow) 14.dp else 16.dp,
            vertical = 12.dp,
        ),
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        },
        supportingContent = if (!subtitle.isNullOrBlank()) {
            {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            null
        },
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ContactQrBusinessCardDialog(
    title: String,
    subtitle: String,
    vCardPayload: String,
    onShareImage: (Bitmap) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var qrBitmap by remember(vCardPayload) { mutableStateOf<Bitmap?>(null) }
    var isGenerating by remember(vCardPayload) { mutableStateOf(true) }

    LaunchedEffect(vCardPayload) {
        isGenerating = true
        qrBitmap = withContext(Dispatchers.Default) {
            VCardHelper.generateQrBitmap(vCardPayload, targetSizePx = 640)
        }
        isGenerating = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(28.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.action_qr_card),
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.primary,
                )
            }
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color.White,
                    tonalElevation = 0.dp,
                    shadowElevation = 2.dp,
                    border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(236.dp)
                            .padding(10.dp),
                    ) {
                        val bmp = qrBitmap
                        when {
                            isGenerating -> LoadingIndicator(modifier = Modifier.size(36.dp))
                            bmp != null -> Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = stringResource(R.string.action_qr_card),
                                filterQuality = FilterQuality.None,
                                modifier = Modifier.fillMaxSize(),
                            )
                            else -> Text(
                                text = stringResource(R.string.qr_generate_failed),
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.error,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = stringResource(R.string.qr_card_scan_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        },
        confirmButton = {
            Button(
                enabled = qrBitmap != null,
                onClick = {
                    qrBitmap?.let { onShareImage(it) }
                },
            ) {
                Text(stringResource(R.string.action_share_image))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}
