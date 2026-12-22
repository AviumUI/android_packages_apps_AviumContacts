/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.avium.contacts.R
import org.avium.contacts.data.AccountFilter
import org.avium.contacts.data.ContactDetail
import org.avium.contacts.data.ContactSummary
import org.avium.contacts.data.PickMode
import org.avium.contacts.ui.ContactsUiState
import org.avium.contacts.ui.components.ContactActions
import org.avium.contacts.ui.components.ContactAvatar
import org.avium.contacts.ui.components.FastAlphabetScroller
import org.avium.contacts.ui.components.emailTypeLabel
import org.avium.contacts.ui.components.phoneTypeLabel

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactsHomeScreen(
    state: ContactsUiState,
    onSearchQueryChange: (String) -> Unit,
    onContactClick: (ContactSummary) -> Unit,
    onContactLongClick: (ContactSummary) -> Unit,
    onCreateContactClick: () -> Unit,
    onOpenToolsSheet: () -> Unit,
    onClearFilter: () -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onDeleteSelected: () -> Unit,
    onExportSelected: () -> Unit,
    onPickBack: () -> Unit,
    onPickDisambiguationSelect: (Long) -> Unit,
    onDismissPickDisambiguation: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }

    val filtered = state.filteredContacts
    val favorites = state.favorites
    val showFavorites = !state.isSelectionMode &&
        state.searchQuery.isBlank() &&
        favorites.isNotEmpty()

    // Group contacts into A-Z then # sections
    val groupedSections = remember(filtered) {
        val grouped = filtered.groupBy { it.sectionLetter }
        val sortedKeys = grouped.keys.sortedWith(
            compareBy<String> { if (it == "#") 1 else 0 }.thenBy { it },
        )
        sortedKeys.map { letter -> letter to grouped[letter].orEmpty() }
    }

    // Build index lookup for FastAlphabetScroller
    val sectionIndexMap = remember(showFavorites, groupedSections) {
        val map = LinkedHashMap<String, Int>()
        var cursor = 0
        if (showFavorites) {
            map["★"] = cursor
            cursor += 1
        }
        groupedSections.forEach { (letter, list) ->
            map[letter] = cursor
            cursor += 1 + list.size
        }
        map
    }
    val scrollerLetters = remember(sectionIndexMap) { sectionIndexMap.keys.toList() }

    val activeLetter by remember(sectionIndexMap, scrollerLetters) {
        derivedStateOf {
            val firstVisible = listState.firstVisibleItemIndex
            var current: String? = scrollerLetters.firstOrNull()
            for ((letter, idx) in sectionIndexMap) {
                if (idx <= firstVisible) {
                    current = letter
                } else {
                    break
                }
            }
            current
        }
    }

    val fabExpanded by remember {
        derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 64 }
    }

    Scaffold(
        containerColor = cs.surface,
        floatingActionButton = {
            if (!state.isSelectionMode && state.pickMode == PickMode.NONE) {
                ExtendedFloatingActionButton(
                    onClick = onCreateContactClick,
                    expanded = fabExpanded,
                    shape = RoundedCornerShape(20.dp),
                    containerColor = cs.primaryContainer,
                    contentColor = cs.onPrimaryContainer,
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.new_contact)) },
                    modifier = Modifier.navigationBarsPadding(),
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
            // Top bar: Selection mode / Pick mode / Floating MD3E Pill Search Bar
            when {
                state.isSelectionMode -> {
                    SelectionTopBar(
                        selectedCount = state.selectedContactIds.size,
                        onClose = onClearSelection,
                        onSelectAll = onSelectAll,
                        onExportSelected = onExportSelected,
                        onDeleteSelected = { showBatchDeleteConfirm = true },
                    )
                }

                state.pickMode != PickMode.NONE -> {
                    PickModeTopHeader(
                        pickMode = state.pickMode,
                        searchQuery = state.searchQuery,
                        onSearchQueryChange = onSearchQueryChange,
                        onBack = onPickBack,
                    )
                }

                else -> {
                    FloatingSearchPillBar(
                        query = state.searchQuery,
                        hasActiveFilter = state.accountFilter != AccountFilter.All,
                        onQueryChange = onSearchQueryChange,
                        onMenuClick = onOpenToolsSheet,
                        onFilterClick = onOpenToolsSheet,
                    )
                }
            }

            // Busy vCard progress indicator
            AnimatedVisibility(visible = state.isBusyVCard) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 2.dp),
                )
            }

            // Active account/label filter chip & summary count
            if (!state.isSelectionMode) {
                FilterAndCountStrip(
                    filter = state.accountFilter,
                    totalCount = filtered.size,
                    onClearFilter = onClearFilter,
                )
            }

            // Main content area
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state.isLoading && state.contacts.isEmpty() -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    filtered.isEmpty() -> {
                        EmptyContactsView(
                            isSearching = state.searchQuery.isNotBlank() ||
                                state.accountFilter != AccountFilter.All,
                            canCreate = state.pickMode == PickMode.NONE,
                            onCreateClick = onCreateContactClick,
                            onClearFilter = {
                                onSearchQueryChange("")
                                onClearFilter()
                            },
                        )
                    }

                    else -> {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = if (scrollerLetters.size > 1) 36.dp else 16.dp,
                                top = 4.dp,
                                bottom = 96.dp,
                            ),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            if (showFavorites) {
                                item(key = "favorites_strip") {
                                    FavoritesShowcaseStrip(
                                        favorites = favorites,
                                        onContactClick = onContactClick,
                                        onQuickDial = { summary ->
                                            val phone = summary.primaryPhone
                                            if (!phone.isNullOrBlank()) {
                                                ContactActions.dial(context, phone, onShowMessage)
                                            } else {
                                                onContactClick(summary)
                                            }
                                        },
                                    )
                                }
                            }

                            groupedSections.forEach { (letter, sectionContacts) ->
                                item(key = "header_$letter") {
                                    Text(
                                        text = letter,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = cs.primary,
                                        modifier = Modifier.padding(
                                            start = 12.dp,
                                            top = 14.dp,
                                            bottom = 6.dp,
                                        ),
                                    )
                                }

                                itemsIndexed(
                                    items = sectionContacts,
                                    key = { _, item -> "contact_${item.id}" },
                                ) { index, contact ->
                                    val shape = segmentedItemShape(index, sectionContacts.size)
                                    val selected = contact.id in state.selectedContactIds
                                    val bottomGap = if (index < sectionContacts.lastIndex) 2.dp else 0.dp
                                    ContactListRow(
                                        contact = contact,
                                        shape = shape,
                                        selected = selected,
                                        showEmailSubtitle = state.pickMode == PickMode.EMAIL,
                                        onClick = { onContactClick(contact) },
                                        onLongClick = { onContactLongClick(contact) },
                                        modifier = Modifier.padding(bottom = bottomGap),
                                    )
                                }
                            }
                        }

                        if (scrollerLetters.size > 1) {
                            FastAlphabetScroller(
                                letters = scrollerLetters,
                                activeLetter = activeLetter,
                                onSelectLetter = { letter ->
                                    sectionIndexMap[letter]?.let { idx ->
                                        coroutineScope.launch {
                                            listState.scrollToItem(idx)
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 6.dp, bottom = 36.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showBatchDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = {
                Text(stringResource(R.string.delete_contacts_title, state.selectedContactIds.size))
            },
            text = { Text(stringResource(R.string.delete_contacts_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showBatchDeleteConfirm = false
                        onDeleteSelected()
                    },
                ) {
                    Text(stringResource(R.string.delete), color = cs.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    state.pickDisambiguationContact?.let { detail ->
        PickDisambiguationDialog(
            detail = detail,
            pickMode = state.pickMode,
            onSelectDataId = onPickDisambiguationSelect,
            onDismiss = onDismissPickDisambiguation,
        )
    }
}

@Composable
private fun FloatingSearchPillBar(
    query: String,
    hasActiveFilter: Boolean,
    onQueryChange: (String) -> Unit,
    onMenuClick: () -> Unit,
    onFilterClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = cs.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .height(54.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 6.dp),
        ) {
            IconButton(onClick = onMenuClick) {
                Box {
                    Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = stringResource(R.string.sheet_title),
                        tint = cs.onSurfaceVariant,
                    )
                    if (hasActiveFilter) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .align(Alignment.TopEnd)
                                .background(cs.primary, CircleShape),
                        )
                    }
                }
            }

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.search_contacts_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.clear),
                        tint = cs.onSurfaceVariant,
                    )
                }
            } else {
                IconButton(onClick = onFilterClick) {
                    Icon(
                        imageVector = Icons.Rounded.FilterList,
                        contentDescription = stringResource(R.string.sheet_title),
                        tint = if (hasActiveFilter) cs.primary else cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PickModeTopHeader(
    pickMode: PickMode,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onBack: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val title = when (pickMode) {
        PickMode.PHONE -> stringResource(R.string.select_phone_number)
        PickMode.EMAIL -> stringResource(R.string.select_email)
        else -> stringResource(R.string.select_contact)
    }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(bottom = 8.dp),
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
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = cs.onSurface,
                modifier = Modifier.weight(1f),
            )
        }

        Surface(
            shape = RoundedCornerShape(28.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = stringResource(R.string.search_contacts_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = cs.onSurface),
                        cursorBrush = SolidColor(cs.primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }, modifier = Modifier.size(32.dp)) {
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
    }
}

@Composable
private fun SelectionTopBar(
    selectedCount: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onExportSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = cs.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .height(54.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 6.dp),
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cancel),
                    tint = cs.onSecondaryContainer,
                )
            }
            Text(
                text = stringResource(R.string.selected_count, selectedCount),
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onSelectAll) {
                Text(stringResource(R.string.select_all), color = cs.onSecondaryContainer)
            }
            IconButton(onClick = onExportSelected) {
                Icon(
                    imageVector = Icons.Rounded.FileDownload,
                    contentDescription = stringResource(R.string.export_selected_vcf),
                    tint = cs.onSecondaryContainer,
                )
            }
            IconButton(onClick = onDeleteSelected) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = stringResource(R.string.delete),
                    tint = cs.error,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterAndCountStrip(
    filter: AccountFilter,
    totalCount: Int,
    onClearFilter: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 2.dp),
    ) {
        if (filter != AccountFilter.All) {
            val label = when (filter) {
                AccountFilter.LocalDevice -> stringResource(R.string.device_account)
                is AccountFilter.Account -> filter.name
                is AccountFilter.Group -> filter.title
                AccountFilter.All -> ""
            }
            InputChip(
                selected = true,
                onClick = onClearFilter,
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.clear),
                        modifier = Modifier.size(16.dp),
                    )
                },
                colors = InputChipDefaults.inputChipColors(
                    selectedContainerColor = cs.primaryContainer,
                    selectedLabelColor = cs.onPrimaryContainer,
                    selectedTrailingIconColor = cs.onPrimaryContainer,
                ),
            )
        } else {
            Spacer(modifier = Modifier.width(1.dp))
        }

        Text(
            text = stringResource(R.string.contacts_count, totalCount),
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavoritesShowcaseStrip(
    favorites: List<ContactSummary>,
    onContactClick: (ContactSummary) -> Unit,
    onQuickDial: (ContactSummary) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(start = 12.dp, bottom = 10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(R.string.favorites),
                style = MaterialTheme.typography.labelLarge,
                color = cs.primary,
            )
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 4.dp),
        ) {
            items(favorites, key = { "fav_${it.id}" }) { contact ->
                val display = contact.displayName.ifBlank {
                    contact.primaryPhone ?: stringResource(R.string.unnamed_contact)
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(74.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .combinedClickable(
                            onClick = { onContactClick(contact) },
                            onLongClick = { onQuickDial(contact) },
                        )
                        .padding(vertical = 4.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = cs.surfaceContainerLow,
                        border = BorderStroke(2.dp, cs.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.size(66.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(3.dp)) {
                            ContactAvatar(
                                contactId = contact.id,
                                displayName = display,
                                photoUri = contact.photoThumbUri ?: contact.photoUri,
                                size = 58.dp,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = display,
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContactListRow(
    contact: ContactSummary,
    shape: RoundedCornerShape,
    selected: Boolean,
    showEmailSubtitle: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val display = contact.displayName.ifBlank {
        contact.primaryPhone ?: contact.primaryEmail ?: stringResource(R.string.unnamed_contact)
    }
    val subtitle = if (showEmailSubtitle) {
        contact.primaryEmail ?: contact.company
    } else {
        contact.primaryPhone ?: contact.primaryEmail ?: contact.company
    }

    Surface(
        shape = shape,
        color = if (selected) cs.secondaryContainer else cs.surfaceContainerLow,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                ContactAvatar(
                    contactId = contact.id,
                    displayName = display,
                    photoUri = contact.photoThumbUri ?: contact.photoUri,
                    size = 44.dp,
                )
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .background(cs.primary.copy(alpha = 0.88f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = cs.onPrimary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = display,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (selected) cs.onSecondaryContainer else cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank() && subtitle != display) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) {
                            cs.onSecondaryContainer.copy(alpha = 0.78f)
                        } else {
                            cs.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (contact.starred && !selected) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = stringResource(R.string.favorites),
                    tint = cs.primary.copy(alpha = 0.8f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun EmptyContactsView(
    isSearching: Boolean,
    canCreate: Boolean,
    onCreateClick: () -> Unit,
    onClearFilter: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 36.dp, vertical = 48.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = cs.primaryContainer.copy(alpha = 0.55f),
            modifier = Modifier.size(84.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isSearching) Icons.Rounded.Search else Icons.Rounded.Person,
                    contentDescription = null,
                    tint = cs.onPrimaryContainer,
                    modifier = Modifier.size(40.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = stringResource(
                if (isSearching) R.string.empty_search_title else R.string.empty_contacts_title,
            ),
            style = MaterialTheme.typography.titleLarge,
            color = cs.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(
                if (isSearching) R.string.empty_search_subtitle else R.string.empty_contacts_subtitle,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(24.dp))
        if (isSearching) {
            FilledTonalButton(onClick = onClearFilter, shape = RoundedCornerShape(20.dp)) {
                Text(stringResource(R.string.clear))
            }
        } else if (canCreate) {
            FilledTonalButton(onClick = onCreateClick, shape = RoundedCornerShape(20.dp)) {
                Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.new_contact))
            }
        }
    }
}

@Composable
private fun PickDisambiguationDialog(
    detail: ContactDetail,
    pickMode: PickMode,
    onSelectDataId: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val display = detail.displayName.ifBlank { stringResource(R.string.unnamed_contact) }
    val title = if (pickMode == PickMode.EMAIL) {
        stringResource(R.string.choose_email_for, display)
    } else {
        stringResource(R.string.choose_number_for, display)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (pickMode == PickMode.EMAIL) {
                    detail.emails.filter { it.dataId != null }.forEachIndexed { idx, email ->
                        if (idx > 0) HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSelectDataId(email.dataId!!) }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                        ) {
                            Text(email.address, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                emailTypeLabel(email.type, email.customLabel),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    detail.phones.filter { it.dataId != null }.forEachIndexed { idx, phone ->
                        if (idx > 0) HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSelectDataId(phone.dataId!!) }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                        ) {
                            Text(phone.number, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                phoneTypeLabel(phone.type, phone.customLabel),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

private fun segmentedItemShape(index: Int, count: Int): RoundedCornerShape {
    val outer = 22.dp
    val inner = 6.dp
    return when {
        count <= 1 -> RoundedCornerShape(outer)
        index == 0 -> RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner)
        index == count - 1 -> RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
}
