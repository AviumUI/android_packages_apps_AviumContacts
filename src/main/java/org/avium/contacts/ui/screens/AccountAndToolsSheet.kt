/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CallMerge
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.avium.contacts.R
import org.avium.contacts.data.AccountFilter
import org.avium.contacts.data.ContactAccount
import org.avium.contacts.data.ContactGroup
import org.avium.contacts.data.DuplicateContactCluster
import org.avium.contacts.ui.components.ExpressiveCircleIconButton
import org.avium.contacts.ui.components.ExpressiveSegmentedItemSurface
import org.avium.contacts.ui.components.rememberContactsResponsiveSpec

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AccountAndToolsSheet(
    accounts: List<ContactAccount>,
    groups: List<ContactGroup>,
    activeFilter: AccountFilter,
    totalContactsCount: Int,
    duplicateClusters: List<DuplicateContactCluster>,
    isBusy: Boolean = false,
    onSelectFilter: (AccountFilter) -> Unit,
    onCreateGroup: (String) -> Unit,
    onDeleteGroup: (Long) -> Unit,
    onMergeDuplicateCluster: (DuplicateContactCluster) -> Unit,
    onImportVCard: () -> Unit,
    onExportAllVCard: () -> Unit,
    onShareAllVCard: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val spec = rememberContactsResponsiveSpec()
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showNewLabelDialog by remember { mutableStateOf(false) }
    var showDuplicatesDialog by remember { mutableStateOf(false) }
    var clusterPendingMerge by remember { mutableStateOf<DuplicateContactCluster?>(null) }
    var groupPendingDelete by remember { mutableStateOf<ContactGroup?>(null) }
    val sheetPadding = if (spec.isNarrow) 14.dp else 20.dp

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = cs.surfaceContainer,
    ) {
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = sheetPadding)
                    .padding(bottom = 24.dp),
            ) {
                Text(
                    text = stringResource(R.string.sheet_title),
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 10.dp),
                )

                AnimatedVisibility(visible = isBusy) {
                    LinearWavyProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                    )
                }

                // Accounts MD3E Segmented Group
                SheetSectionTitle(stringResource(R.string.sheet_accounts))
                val accountRowCount = 1 + accounts.size
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SheetSelectRow(
                        index = 0,
                        count = accountRowCount,
                        icon = Icons.Rounded.Person,
                        title = stringResource(R.string.all_contacts),
                        trailingCount = totalContactsCount,
                        selected = activeFilter == AccountFilter.All,
                        onClick = {
                            onSelectFilter(AccountFilter.All)
                            onDismiss()
                        },
                    )
                    accounts.forEachIndexed { idx, acc ->
                        val filter = if (acc.isLocal) {
                            AccountFilter.LocalDevice
                        } else {
                            AccountFilter.Account(acc.name.orEmpty(), acc.type.orEmpty())
                        }
                        SheetSelectRow(
                            index = idx + 1,
                            count = accountRowCount,
                            icon = Icons.Rounded.AccountCircle,
                            title = acc.displayName,
                            selected = activeFilter == filter,
                            onClick = {
                                onSelectFilter(filter)
                                onDismiss()
                            },
                        )
                    }
                }

                // Labels / Groups MD3E Segmented Group
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 20.dp, bottom = 8.dp),
                ) {
                    SheetSectionTitle(
                        text = stringResource(R.string.sheet_labels),
                        topPadding = 0.dp,
                        bottomPadding = 0.dp,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showNewLabelDialog = true
                        },
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.new_label),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (groups.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        groups.forEachIndexed { idx, group ->
                            val filter = AccountFilter.Group(group.id, group.title)
                            val selected = activeFilter == filter
                            val rowBg by animateColorAsState(
                                targetValue = if (selected) cs.secondaryContainer else cs.surfaceBright,
                                animationSpec = tween(160),
                                label = "sheet_group_bg",
                            )
                            ExpressiveSegmentedItemSurface(
                                index = idx,
                                count = groups.size,
                                containerColor = rowBg,
                                contentColor = if (selected) cs.onSecondaryContainer else cs.onSurface,
                                onClick = {
                                    onSelectFilter(filter)
                                    onDismiss()
                                },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 72.dp)
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Label,
                                        contentDescription = null,
                                        tint = if (selected) cs.primary else cs.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = group.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (selected) cs.onSecondaryContainer else cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = group.memberCount.toString(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) {
                                            cs.onSecondaryContainer.copy(alpha = 0.8f)
                                        } else {
                                            cs.onSurfaceVariant
                                        },
                                    )
                                    if (selected) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = cs.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    if (!group.readOnly) {
                                        Spacer(modifier = Modifier.width(4.dp))
                                        ExpressiveCircleIconButton(
                                            icon = Icons.Rounded.Delete,
                                            contentDescription = stringResource(R.string.delete_label),
                                            onClick = { groupPendingDelete = group },
                                            size = 32.dp,
                                            iconSize = 17.dp,
                                            containerColor = Color.Transparent,
                                            contentColor = cs.onSurfaceVariant.copy(alpha = 0.78f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // vCard Import / Export / Merge Tools MD3E Segmented Group
                SheetSectionTitle(stringResource(R.string.sheet_vcard_tools))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SheetActionRow(
                        index = 0,
                        count = 4,
                        icon = Icons.Rounded.FileUpload,
                        title = stringResource(R.string.import_vcf),
                        onClick = {
                            onDismiss()
                            onImportVCard()
                        },
                    )
                    SheetActionRow(
                        index = 1,
                        count = 4,
                        icon = Icons.Rounded.FileDownload,
                        title = stringResource(R.string.export_all_vcf),
                        onClick = {
                            onDismiss()
                            onExportAllVCard()
                        },
                    )
                    SheetActionRow(
                        index = 2,
                        count = 4,
                        icon = Icons.Rounded.Share,
                        title = stringResource(R.string.share_all_vcf),
                        onClick = {
                            onDismiss()
                            onShareAllVCard()
                        },
                    )
                    SheetActionRow(
                        index = 3,
                        count = 4,
                        icon = Icons.Rounded.CallMerge,
                        title = if (duplicateClusters.isNotEmpty()) {
                            stringResource(R.string.merge_duplicates_count, duplicateClusters.size)
                        } else {
                            stringResource(R.string.merge_duplicates)
                        },
                        onClick = {
                            showDuplicatesDialog = true
                        },
                    )
                }
            }
        }
    }

    if (showDuplicatesDialog) {
        val deviceAccountLabel = stringResource(R.string.device_account)
        val unnamedLabel = stringResource(R.string.unnamed_contact)
        AlertDialog(
            onDismissRequest = { showDuplicatesDialog = false },
            containerColor = cs.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.merge_duplicates)) },
            text = {
                if (duplicateClusters.isEmpty()) {
                    Text(stringResource(R.string.no_duplicates_found))
                } else {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    ) {
                        AnimatedVisibility(visible = isBusy) {
                            LinearWavyProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp),
                            )
                        }
                        duplicateClusters.forEachIndexed { idx, cluster ->
                            ExpressiveSegmentedItemSurface(
                                index = idx,
                                count = duplicateClusters.size,
                                outerRadius = 20.dp,
                                innerRadius = 4.dp,
                                containerColor = cs.surfaceBright,
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = "${cluster.contacts.size} · ${cluster.reason}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = cs.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        FilledTonalButton(
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                clusterPendingMerge = cluster
                                            },
                                            shapes = ButtonDefaults.shapes(),
                                            enabled = !isBusy,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.height(34.dp),
                                        ) {
                                            Text(stringResource(R.string.merge_action), maxLines = 1, softWrap = false)
                                        }
                                    }
                                    cluster.contacts.forEach { contact ->
                                        val name = contact.displayName.ifBlank { unnamedLabel }
                                        val accText = contact.accountName?.takeIf { it.isNotBlank() } ?: deviceAccountLabel
                                        val phonesText = contact.allPhones.joinToString(", ")
                                            .ifBlank { contact.primaryEmail.orEmpty() }
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            Text(
                                                text = "$name ($accText)",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = cs.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (phonesText.isNotBlank()) {
                                                Text(
                                                    text = phonesText,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = cs.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                OutlinedButton(onClick = { showDuplicatesDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    clusterPendingMerge?.let { cluster ->
        val deviceAccountLabel = stringResource(R.string.device_account)
        val unnamedLabel = stringResource(R.string.unnamed_contact)
        AlertDialog(
            onDismissRequest = { clusterPendingMerge = null },
            containerColor = cs.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.merge_confirm_title, cluster.contacts.size)) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = stringResource(R.string.merge_confirm_message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    cluster.contacts.forEachIndexed { idx, contact ->
                        val name = contact.displayName.ifBlank { unnamedLabel }
                        val accText = contact.accountName?.takeIf { it.isNotBlank() } ?: deviceAccountLabel
                        val info = contact.allPhones.joinToString(", ")
                            .ifBlank { contact.primaryEmail.orEmpty() }
                        ExpressiveSegmentedItemSurface(
                            index = idx,
                            count = cluster.contacts.size,
                            outerRadius = 20.dp,
                            innerRadius = 4.dp,
                            containerColor = cs.surfaceBright,
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = "$name · $accText",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (info.isNotBlank()) {
                                    Text(
                                        text = info,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        val target = cluster
                        clusterPendingMerge = null
                        onMergeDuplicateCluster(target)
                        if (duplicateClusters.size <= 1) {
                            showDuplicatesDialog = false
                        }
                    },
                ) {
                    Text(stringResource(R.string.merge_confirm_action))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { clusterPendingMerge = null }) {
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
                onCreateGroup(title)
            },
        )
    }

    groupPendingDelete?.let { group ->
        AlertDialog(
            onDismissRequest = { groupPendingDelete = null },
            containerColor = cs.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.delete_label_title)) },
            text = { Text(stringResource(R.string.delete_label_message, group.title)) },
            confirmButton = {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        groupPendingDelete = null
                        onDeleteGroup(group.id)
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
                OutlinedButton(onClick = { groupPendingDelete = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SheetSectionTitle(
    text: String,
    topPadding: Dp = 20.dp,
    bottomPadding: Dp = 8.dp,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLargeEmphasized,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(start = 8.dp, top = topPadding, bottom = bottomPadding),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SheetSelectRow(
    index: Int,
    count: Int,
    icon: ImageVector,
    title: String,
    trailingCount: Int? = null,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    SegmentedListItem(
        selected = selected,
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
            contentColor = cs.onSurface,
            leadingContentColor = cs.onSurfaceVariant,
            selectedContainerColor = cs.secondaryContainer,
            selectedContentColor = cs.onSecondaryContainer,
            selectedLeadingContentColor = cs.primary,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) cs.primary else cs.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        },
        trailingContent = if (trailingCount != null || selected) {
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (trailingCount != null) {
                        Text(
                            text = trailingCount.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) {
                                cs.onSecondaryContainer.copy(alpha = 0.8f)
                            } else {
                                cs.onSurfaceVariant
                            },
                        )
                        if (selected) {
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                    }
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        } else {
            null
        },
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) cs.onSecondaryContainer else cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SheetActionRow(
    index: Int,
    count: Int,
    icon: ImageVector,
    title: String,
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
            contentColor = cs.onSurface,
            leadingContentColor = cs.primary,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(20.dp),
            )
        },
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = cs.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
