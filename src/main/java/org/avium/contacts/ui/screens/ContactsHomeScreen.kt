/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import org.avium.contacts.R
import org.avium.contacts.data.AccountFilter
import org.avium.contacts.data.ContactDetail
import org.avium.contacts.data.ContactSummary
import org.avium.contacts.data.MyProfileInfo
import org.avium.contacts.data.PickMode
import org.avium.contacts.data.VCardHelper
import org.avium.contacts.ui.ContactsUiState
import org.avium.contacts.ui.components.ContactActions
import org.avium.contacts.ui.components.ContactAvatar
import org.avium.contacts.ui.components.ContactsResponsiveSpec
import org.avium.contacts.ui.components.ExpressiveCircleIconButton
import org.avium.contacts.ui.components.ExpressivePressSurface
import org.avium.contacts.ui.components.ExpressiveSegmentedItemSurface
import org.avium.contacts.ui.components.FastAlphabetScroller
import org.avium.contacts.ui.components.addressTypeLabel
import org.avium.contacts.ui.components.expressiveContactAvatarShape
import org.avium.contacts.ui.components.emailTypeLabel
import org.avium.contacts.ui.components.phoneTypeLabel
import org.avium.contacts.ui.components.rememberContactsResponsiveSpec
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager

private data class HomeContentKey(
    val phase: Int, // 0 = loading, 1 = empty, 2 = list
    val filter: AccountFilter,
    val starredOnly: Boolean,
    val phonesOnly: Boolean,
)

private fun filterOrdinal(filter: AccountFilter, starredOnly: Boolean, phonesOnly: Boolean): Int {
    val base = when (filter) {
        AccountFilter.All -> 0
        AccountFilter.LocalDevice -> 1
        is AccountFilter.Account -> 2
        is AccountFilter.Group -> 3
    }
    return base * 4 + (if (starredOnly) 1 else 0) + (if (phonesOnly) 2 else 0)
}

@OptIn(
    ExperimentalFoundationApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun ContactsHomeScreen(
    state: ContactsUiState,
    onSearchQueryChange: (String) -> Unit,
    onContactClick: (ContactSummary) -> Unit,
    onContactLongClick: (ContactSummary) -> Unit,
    onCreateContactClick: () -> Unit,
    onImportVCard: () -> Unit,
    onOpenToolsSheet: () -> Unit,
    onRefresh: () -> Unit,
    onToggleStarredFilter: () -> Unit,
    onClearFilter: () -> Unit,
    onClearStarredFilter: () -> Unit,
    onClearPhonesOnlyFilter: () -> Unit,
    onClearAllFilters: () -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onShareSelected: () -> Unit,
    onToggleStarredSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
    onExportSelected: () -> Unit,
    onPickBack: () -> Unit,
    onPickDisambiguationSelect: (Long) -> Unit,
    onDismissPickDisambiguation: () -> Unit,
    onSaveMyProfile: (String, String, String) -> Unit,
    onShareMyProfile: () -> Unit,
    onShareQrBitmap: (Bitmap, String) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val spec = rememberContactsResponsiveSpec()
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var showProfileQrDialog by remember { mutableStateOf(false) }
    var fabMenuExpanded by remember { mutableStateOf(false) }

    BackHandler(enabled = fabMenuExpanded) {
        fabMenuExpanded = false
    }

    val filtered = state.filteredContacts
    val favorites = state.favorites
    val showFavorites = !state.isSelectionMode &&
        state.searchQuery.isBlank() &&
        favorites.isNotEmpty()
    val showMyProfileCard = state.pickMode == PickMode.NONE &&
        !state.isSelectionMode &&
        state.searchQuery.isBlank() &&
        state.accountFilter == AccountFilter.All &&
        !state.starredOnlyFilter &&
        !state.phonesOnlyFilter

    // Group contacts into A-Z then # sections
    val groupedSections = remember(filtered) {
        val grouped = filtered.groupBy { it.sectionLetter }
        val sortedKeys = grouped.keys.sortedWith(
            compareBy<String> { if (it == "#") 1 else 0 }.thenBy { it },
        )
        sortedKeys.map { letter -> letter to grouped[letter].orEmpty() }
    }

    // Build index lookup for FastAlphabetScroller
    val sectionIndexMap = remember(showMyProfileCard, showFavorites, groupedSections) {
        val map = LinkedHashMap<String, Int>()
        var cursor = if (showMyProfileCard) 1 else 0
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

    val showFab = !state.isSelectionMode && state.pickMode == PickMode.NONE
    val allSelectedStarred = remember(state.contacts, state.selectedContactIds) {
        state.selectedContactIds.isNotEmpty() &&
            state.contacts.filter { it.id in state.selectedContactIds }.all { it.starred }
    }
    LaunchedEffect(showFab) {
        if (!showFab) fabMenuExpanded = false
    }

    val topBarMode = when {
        state.isSelectionMode -> 2
        state.pickMode != PickMode.NONE -> 1
        else -> 0
    }

    val contentPhase = when {
        state.isLoading && state.contacts.isEmpty() -> 0
        filtered.isEmpty() -> 1
        else -> 2
    }

    Scaffold(
        containerColor = cs.surface,
    ) { innerPadding ->
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .displayCutoutPadding()
                .imePadding()
                .padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize(),
            ) {
                // Top bar with directional spring transition between Search / Pick / Selection modes
                AnimatedContent(
                    targetState = topBarMode,
                    transitionSpec = {
                        val direction = if (targetState >= initialState) 1 else -1
                        (slideInHorizontally(
                            animationSpec = spring<IntOffset>(dampingRatio = 0.84f, stiffness = 480f),
                            initialOffsetX = { (it * 0.10f * direction).roundToInt() },
                        ) + fadeIn(tween(180)) + scaleIn(
                            initialScale = 0.97f,
                            animationSpec = spring(dampingRatio = 0.84f, stiffness = 480f),
                        )) togetherWith (slideOutHorizontally(
                            animationSpec = tween(140),
                            targetOffsetX = { (-it * 0.08f * direction).roundToInt() },
                        ) + fadeOut(tween(120))) using SizeTransform(clip = false)
                    },
                    label = "home_top_bar_transition",
                ) { mode ->
                    when (mode) {
                        2 -> {
                            SelectionTopBar(
                                spec = spec,
                                selectedCount = state.selectedContactIds.size,
                                onClose = onClearSelection,
                                onSelectAll = onSelectAll,
                            )
                        }

                        1 -> {
                            PickModeTopHeader(
                                spec = spec,
                                pickMode = state.pickMode,
                                searchQuery = state.searchQuery,
                                onSearchQueryChange = onSearchQueryChange,
                                onBack = onPickBack,
                            )
                        }

                        else -> {
                            FloatingSearchPillBar(
                                spec = spec,
                                query = state.searchQuery,
                                hasActiveAccountFilter = state.accountFilter != AccountFilter.All || state.phonesOnlyFilter,
                                starredOnlyFilter = state.starredOnlyFilter,
                                onQueryChange = onSearchQueryChange,
                                onMenuClick = onOpenToolsSheet,
                                onToggleStarredFilter = onToggleStarredFilter,
                            )
                        }
                    }
                }

                // Busy vCard progress indicator (MD3E LinearWavyProgressIndicator)
                AnimatedVisibility(visible = state.isBusyVCard) {
                    LinearWavyProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spec.horizontalPadding + 4.dp, vertical = 4.dp),
                    )
                }

                // Active account/label/starred/phones filter chips & summary count
                if (!state.isSelectionMode && !(state.isLoading && state.contacts.isEmpty())) {
                    FilterAndCountStrip(
                        spec = spec,
                        filter = state.accountFilter,
                        starredOnly = state.starredOnlyFilter,
                        phonesOnly = state.phonesOnlyFilter,
                        totalCount = filtered.size,
                        onClearFilter = onClearFilter,
                        onClearStarredFilter = onClearStarredFilter,
                        onClearPhonesOnlyFilter = onClearPhonesOnlyFilter,
                    )
                }

                // Main content area with directional spring slide + subtle scale + fade on filter/phase switch
                AnimatedContent(
                    targetState = HomeContentKey(
                        phase = contentPhase,
                        filter = state.accountFilter,
                        starredOnly = state.starredOnlyFilter,
                        phonesOnly = state.phonesOnlyFilter,
                    ),
                    transitionSpec = {
                        val targetOrd = filterOrdinal(targetState.filter, targetState.starredOnly, targetState.phonesOnly)
                        val initialOrd = filterOrdinal(initialState.filter, initialState.starredOnly, initialState.phonesOnly)
                        val direction = if (targetOrd != initialOrd) {
                            if (targetOrd > initialOrd) 1 else -1
                        } else {
                            if (targetState.phase >= initialState.phase) 1 else -1
                        }
                        (slideInHorizontally(
                            animationSpec = spring<IntOffset>(dampingRatio = 0.84f, stiffness = 460f),
                            initialOffsetX = { fullWidth -> (fullWidth * 0.14f * direction).roundToInt() },
                        ) + fadeIn(tween(210)) + scaleIn(
                            initialScale = 0.975f,
                            animationSpec = spring(dampingRatio = 0.84f, stiffness = 460f),
                        )) togetherWith (slideOutHorizontally(
                            animationSpec = tween(160),
                            targetOffsetX = { fullWidth -> (-fullWidth * 0.10f * direction).roundToInt() },
                        ) + fadeOut(tween(130))) using SizeTransform(clip = false)
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "home_filter_content_transition",
                ) { contentKey ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        when (contentKey.phase) {
                            0 -> {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    ContainedLoadingIndicator()
                                }
                            }

                            1 -> {
                                EmptyContactsView(
                                    spec = spec,
                                    isSearching = state.searchQuery.isNotBlank() ||
                                        state.accountFilter != AccountFilter.All ||
                                        state.starredOnlyFilter ||
                                        state.phonesOnlyFilter,
                                    canCreate = state.pickMode == PickMode.NONE,
                                    onCreateClick = onCreateContactClick,
                                    onClearFilter = {
                                        onSearchQueryChange("")
                                        onClearAllFilters()
                                    },
                                )
                            }

                            else -> {
                                val listState = rememberLazyListState()
                                val pullToRefreshState = rememberPullToRefreshState()

                                val activeLetter by remember(sectionIndexMap, scrollerLetters, listState) {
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

                                // Ensure generous end clearance so FastAlphabetScroller never overlaps text or stars
                                val listEndPadding = if (scrollerLetters.size > 1) {
                                    when {
                                        spec.isNarrow -> 38.dp
                                        spec.isExpanded -> 48.dp
                                        else -> 44.dp
                                    }
                                } else {
                                    spec.horizontalPadding
                                }

                                PullToRefreshBox(
                                    isRefreshing = state.isRefreshing,
                                    onRefresh = onRefresh,
                                    state = pullToRefreshState,
                                    indicator = {
                                        PullToRefreshDefaults.LoadingIndicator(
                                            state = pullToRefreshState,
                                            isRefreshing = state.isRefreshing,
                                            modifier = Modifier.align(Alignment.TopCenter),
                                        )
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    LazyColumn(
                                        state = listState,
                                        contentPadding = PaddingValues(
                                            start = spec.horizontalPadding,
                                            end = listEndPadding,
                                            top = 4.dp,
                                            bottom = 112.dp,
                                        ),
                                        modifier = Modifier.fillMaxSize(),
                                    ) {
                                        if (showMyProfileCard) {
                                            item(key = "my_profile_card") {
                                                MyProfileCard(
                                                    spec = spec,
                                                    profile = state.myProfile,
                                                    onEditClick = { showProfileDialog = true },
                                                    onQrClick = { showProfileQrDialog = true },
                                                    onShareClick = onShareMyProfile,
                                                )
                                            }
                                        }

                                        if (showFavorites) {
                                            item(key = "favorites_strip") {
                                                FavoritesShowcaseStrip(
                                                    spec = spec,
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
                                                    style = MaterialTheme.typography.titleMediumEmphasized,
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
                                                val selected = contact.id in state.selectedContactIds
                                                val bottomGap = if (index < sectionContacts.lastIndex) 2.dp else 0.dp
                                                ContactListRow(
                                                    spec = spec,
                                                    contact = contact,
                                                    index = index,
                                                    count = sectionContacts.size,
                                                    selected = selected,
                                                    pickMode = state.pickMode,
                                                    onClick = { onContactClick(contact) },
                                                    onLongClick = { onContactLongClick(contact) },
                                                    modifier = Modifier.padding(bottom = bottomGap),
                                                )
                                            }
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
                                            .padding(
                                                top = 8.dp,
                                                end = if (spec.isNarrow) 4.dp else 6.dp,
                                                bottom = if (showFab) 84.dp else 16.dp,
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Scrim behind expanded MD3E FloatingActionButtonMenu
            AnimatedVisibility(
                visible = showFab && fabMenuExpanded,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(150)),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(cs.scrim.copy(alpha = 0.28f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { fabMenuExpanded = false },
                        ),
                )
            }

            // Official MD3E FloatingActionButtonMenu + ToggleFloatingActionButton
            AnimatedVisibility(
                visible = showFab,
                enter = scaleIn(
                    initialScale = 0.78f,
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                ) + fadeIn(tween(180)),
                exit = scaleOut(
                    targetScale = 0.78f,
                    animationSpec = tween(150),
                ) + fadeOut(tween(140)),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp),
            ) {
                FloatingActionButtonMenu(
                    expanded = fabMenuExpanded,
                    button = {
                        ToggleFloatingActionButton(
                            checked = fabMenuExpanded,
                            onCheckedChange = { expanded ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                fabMenuExpanded = expanded
                            },
                        ) {
                            val iconVector = if (checkedProgress > 0.5f) Icons.Rounded.Close else Icons.Rounded.Add
                            Icon(
                                imageVector = iconVector,
                                contentDescription = stringResource(
                                    if (fabMenuExpanded) R.string.action_close else R.string.new_contact,
                                ),
                                modifier = Modifier.animateIcon(checkedProgress = { checkedProgress }),
                            )
                        }
                    },
                ) {
                    FloatingActionButtonMenuItem(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            fabMenuExpanded = false
                            onCreateContactClick()
                        },
                        text = { Text(stringResource(R.string.new_contact)) },
                        icon = { Icon(Icons.Rounded.PersonAdd, contentDescription = null) },
                    )
                    FloatingActionButtonMenuItem(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            fabMenuExpanded = false
                            onImportVCard()
                        },
                        text = { Text(stringResource(R.string.import_vcf)) },
                        icon = { Icon(Icons.Rounded.FileUpload, contentDescription = null) },
                    )
                    FloatingActionButtonMenuItem(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            fabMenuExpanded = false
                            if (state.myProfile != null) {
                                showProfileQrDialog = true
                            } else {
                                showProfileDialog = true
                            }
                        },
                        text = { Text(stringResource(R.string.action_qr_card)) },
                        icon = { Icon(Icons.Rounded.QrCode2, contentDescription = null) },
                    )
                    FloatingActionButtonMenuItem(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            fabMenuExpanded = false
                            onOpenToolsSheet()
                        },
                        text = { Text(stringResource(R.string.sheet_title)) },
                        icon = { Icon(Icons.Rounded.Menu, contentDescription = null) },
                    )
                }
            }

            // Official MD3E HorizontalFloatingToolbar for multi-select batch actions
            AnimatedVisibility(
                visible = state.isSelectionMode && state.selectedContactIds.isNotEmpty(),
                enter = scaleIn(
                    initialScale = 0.86f,
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                ) + fadeIn(tween(180)),
                exit = scaleOut(
                    targetScale = 0.86f,
                    animationSpec = tween(140),
                ) + fadeOut(tween(120)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            ) {
                HorizontalFloatingToolbar(
                    expanded = true,
                    colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
                ) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onShareSelected()
                        },
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = stringResource(R.string.share),
                        )
                    }
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleStarredSelected()
                        },
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            imageVector = if (allSelectedStarred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = stringResource(
                                if (allSelectedStarred) R.string.action_unfavorite else R.string.action_favorite,
                            ),
                        )
                    }
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onExportSelected()
                        },
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileDownload,
                            contentDescription = stringResource(R.string.export_selected_vcf),
                        )
                    }
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showBatchDeleteConfirm = true
                        },
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = stringResource(R.string.delete),
                        )
                    }
                }
            }
        }
    }

    val currentProfile = state.myProfile
    if (showProfileQrDialog && currentProfile != null) {
        val profileTitle = currentProfile.displayName.ifBlank {
            stringResource(R.string.my_profile_title)
        }
        val profileSubtitle = listOfNotNull(
            currentProfile.phone?.takeIf { it.isNotBlank() },
            currentProfile.email?.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        val profileVCard = remember(currentProfile) {
            VCardHelper.toCompactProfileVCard(currentProfile)
        }
        ContactQrBusinessCardDialog(
            title = profileTitle,
            subtitle = profileSubtitle,
            vCardPayload = profileVCard,
            onShareImage = { bmp ->
                showProfileQrDialog = false
                onShareQrBitmap(bmp, profileTitle)
            },
            onDismiss = { showProfileQrDialog = false },
        )
    }

    if (showProfileDialog) {
        MyProfileEditDialog(
            initial = state.myProfile,
            onDismiss = { showProfileDialog = false },
            onSave = { name, phone, email ->
                showProfileDialog = false
                onSaveMyProfile(name, phone, email)
            },
        )
    }

    if (showBatchDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            shape = RoundedCornerShape(28.dp),
            title = {
                Text(stringResource(R.string.delete_contacts_title, state.selectedContactIds.size))
            },
            text = { Text(stringResource(R.string.delete_contacts_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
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
    spec: ContactsResponsiveSpec,
    query: String,
    hasActiveAccountFilter: Boolean,
    starredOnlyFilter: Boolean,
    onQueryChange: (String) -> Unit,
    onMenuClick: () -> Unit,
    onToggleStarredFilter: () -> Unit,
) {
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val focusManager = LocalFocusManager.current
    var wasImeVisible by remember { mutableStateOf(false) }
    LaunchedEffect(imeVisible) {
        if (wasImeVisible && !imeVisible) {
            focusManager.clearFocus(force = true)
        }
        wasImeVisible = imeVisible
    }
    val cs = MaterialTheme.colorScheme
    val btnSize = if (spec.isNarrow) 38.dp else 40.dp
    val barHeight = if (spec.isCompactHeight) 48.dp else 54.dp
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = cs.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = spec.horizontalPadding,
                vertical = if (spec.isCompactHeight) 6.dp else 10.dp,
            )
            .height(barHeight),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = if (spec.isNarrow) 5.dp else 7.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                ExpressiveCircleIconButton(
                    icon = Icons.Rounded.Menu,
                    contentDescription = stringResource(R.string.sheet_title),
                    onClick = onMenuClick,
                    size = btnSize,
                    iconSize = 21.dp,
                    containerColor = Color.Transparent,
                    contentColor = cs.onSurfaceVariant,
                )
                if (hasActiveAccountFilter) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 7.dp, end = 7.dp)
                            .size(8.dp)
                            .background(cs.primary, CircleShape),
                    )
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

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

            Spacer(modifier = Modifier.width(4.dp))

            AnimatedContent(
                targetState = query.isNotEmpty(),
                transitionSpec = {
                    (fadeIn(tween(140)) + scaleIn(
                        initialScale = 0.8f,
                        animationSpec = spring(dampingRatio = 0.65f, stiffness = 540f),
                    )) togetherWith (fadeOut(tween(100)) + scaleOut(targetScale = 0.8f))
                },
                label = "search_trailing_action",
            ) { hasQuery ->
                if (hasQuery) {
                    ExpressiveCircleIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.clear),
                        onClick = { onQueryChange("") },
                        size = btnSize,
                        iconSize = 20.dp,
                        containerColor = cs.surfaceContainerHighest.copy(alpha = 0.6f),
                        contentColor = cs.onSurfaceVariant,
                    )
                } else {
                    ExpressiveCircleIconButton(
                        icon = if (starredOnlyFilter) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = stringResource(R.string.toggle_starred_filter),
                        onClick = onToggleStarredFilter,
                        size = btnSize,
                        iconSize = 21.dp,
                        containerColor = if (starredOnlyFilter) cs.primaryContainer else Color.Transparent,
                        contentColor = if (starredOnlyFilter) cs.onPrimaryContainer else cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PickModeTopHeader(
    spec: ContactsResponsiveSpec,
    pickMode: PickMode,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onBack: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val title = when (pickMode) {
        PickMode.PHONE -> stringResource(R.string.select_phone_number)
        PickMode.EMAIL -> stringResource(R.string.select_email)
        PickMode.POSTAL -> stringResource(R.string.select_address)
        PickMode.ATTACH_PHOTO -> stringResource(R.string.select_contact_for_photo)
        PickMode.SHORTCUT -> stringResource(R.string.select_contact_for_shortcut)
        PickMode.ADD_TO_EXISTING -> stringResource(R.string.select_contact_to_update)
        else -> stringResource(R.string.select_contact)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spec.horizontalPadding, vertical = if (spec.isCompactHeight) 4.dp else 8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (spec.isNarrow) 8.dp else 12.dp),
            modifier = Modifier.padding(bottom = 8.dp),
        ) {
            ExpressiveCircleIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.back),
                onClick = onBack,
                size = if (spec.isNarrow) 38.dp else 40.dp,
                iconSize = 21.dp,
                containerColor = cs.surfaceContainerHigh,
                contentColor = cs.onSurface,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }

        Surface(
            shape = RoundedCornerShape(28.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().height(46.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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
                AnimatedVisibility(
                    visible = searchQuery.isNotEmpty(),
                    enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.8f),
                    exit = fadeOut(tween(100)) + scaleOut(targetScale = 0.8f),
                ) {
                    ExpressiveCircleIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.clear),
                        onClick = { onSearchQueryChange("") },
                        size = 32.dp,
                        iconSize = 18.dp,
                        containerColor = cs.surfaceContainerHighest.copy(alpha = 0.65f),
                        contentColor = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SelectionTopBar(
    spec: ContactsResponsiveSpec,
    selectedCount: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val btnSize = if (spec.isNarrow) 36.dp else 40.dp
    val barHeight = if (spec.isCompactHeight) 48.dp else 54.dp
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = cs.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = spec.horizontalPadding,
                vertical = if (spec.isCompactHeight) 6.dp else 10.dp,
            )
            .height(barHeight),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (spec.isNarrow) 2.dp else 4.dp),
            modifier = Modifier.padding(horizontal = if (spec.isNarrow) 5.dp else 7.dp),
        ) {
            ExpressiveCircleIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.cancel),
                onClick = onClose,
                size = btnSize,
                iconSize = 20.dp,
                containerColor = Color.Transparent,
                contentColor = cs.onSecondaryContainer,
            )
            Text(
                text = stringResource(R.string.selected_count, selectedCount),
                style = if (spec.isNarrow) {
                    MaterialTheme.typography.titleSmall
                } else {
                    MaterialTheme.typography.titleMediumEmphasized
                },
                color = cs.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelectAll()
                },
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(
                    horizontal = if (spec.isNarrow) 8.dp else 12.dp,
                    vertical = 4.dp,
                ),
            ) {
                Text(
                    text = stringResource(R.string.select_all),
                    color = cs.onSecondaryContainer,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterAndCountStrip(
    spec: ContactsResponsiveSpec,
    filter: AccountFilter,
    starredOnly: Boolean,
    phonesOnly: Boolean,
    totalCount: Int,
    onClearFilter: () -> Unit,
    onClearStarredFilter: () -> Unit,
    onClearPhonesOnlyFilter: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spec.horizontalPadding + 4.dp, vertical = 2.dp),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f),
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
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClearFilter()
                    },
                    label = {
                        Text(
                            text = label,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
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
            }
            if (starredOnly) {
                InputChip(
                    selected = true,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClearStarredFilter()
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.filter_starred_only),
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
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
                        selectedLeadingIconColor = cs.onPrimaryContainer,
                        selectedTrailingIconColor = cs.onPrimaryContainer,
                    ),
                )
            }
            if (phonesOnly) {
                InputChip(
                    selected = true,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClearPhonesOnlyFilter()
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.filter_phones_only),
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.clear),
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    colors = InputChipDefaults.inputChipColors(
                        selectedContainerColor = cs.secondaryContainer,
                        selectedLabelColor = cs.onSecondaryContainer,
                        selectedTrailingIconColor = cs.onSecondaryContainer,
                    ),
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Text(
            text = stringResource(R.string.contacts_count, totalCount),
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FavoritesShowcaseStrip(
    spec: ContactsResponsiveSpec,
    favorites: List<ContactSummary>,
    onContactClick: (ContactSummary) -> Unit,
    onQuickDial: (ContactSummary) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val itemWidth = if (spec.isNarrow) 66.dp else 74.dp
    val ringSize = if (spec.isNarrow) 58.dp else 66.dp
    val avatarSize = if (spec.isNarrow) 50.dp else 58.dp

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
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = cs.primary,
            )
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(if (spec.isNarrow) 8.dp else 12.dp),
            contentPadding = PaddingValues(horizontal = 4.dp),
        ) {
            items(favorites, key = { "fav_${it.id}" }) { contact ->
                val display = contact.displayName.ifBlank {
                    contact.primaryPhone ?: stringResource(R.string.unnamed_contact)
                }
                val itemInteraction = remember { MutableInteractionSource() }
                val isPressed by itemInteraction.collectIsPressedAsState()
                val scale by animateFloatAsState(
                    targetValue = if (isPressed) 0.92f else 1f,
                    animationSpec = spring(dampingRatio = 0.58f, stiffness = 560f),
                    label = "fav_item_scale",
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(itemWidth)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .clip(RoundedCornerShape(18.dp))
                        .combinedClickable(
                            interactionSource = itemInteraction,
                            indication = ripple(bounded = true),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onContactClick(contact)
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onQuickDial(contact)
                            },
                        )
                        .padding(vertical = 4.dp),
                ) {
                    val favShape = MaterialShapes.Cookie9Sided.toShape()
                    Surface(
                        shape = favShape,
                        color = cs.surfaceContainerLow,
                        border = BorderStroke(2.dp, cs.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.size(ringSize),
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(3.dp)) {
                            ContactAvatar(
                                contactId = contact.id,
                                displayName = display,
                                photoUri = contact.photoThumbUri ?: contact.photoUri,
                                size = avatarSize,
                                shape = favShape,
                                isHero = true,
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ContactListRow(
    spec: ContactsResponsiveSpec,
    contact: ContactSummary,
    index: Int,
    count: Int,
    selected: Boolean,
    pickMode: PickMode,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val display = contact.displayName.ifBlank {
        contact.primaryPhone ?: contact.primaryEmail ?: stringResource(R.string.unnamed_contact)
    }
    val subtitle = when (pickMode) {
        PickMode.EMAIL -> contact.primaryEmail ?: contact.company
        PickMode.POSTAL -> contact.allAddresses.firstOrNull() ?: contact.primaryPhone
        else -> contact.primaryPhone ?: contact.primaryEmail ?: contact.company
    }
    val avatarSize = if (spec.isNarrow) 40.dp else 44.dp

    val containerColor by animateColorAsState(
        targetValue = if (selected) cs.secondaryContainer else cs.surfaceContainerLow,
        animationSpec = tween(160),
        label = "contact_row_bg",
    )

    ExpressiveSegmentedItemSurface(
        index = index,
        count = count,
        onClick = onClick,
        onLongClick = onLongClick,
        containerColor = containerColor,
        contentColor = if (selected) cs.onSecondaryContainer else cs.onSurface,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (spec.isNarrow) 12.dp else 14.dp, vertical = 11.dp),
        ) {
            val rowAvatarShape = expressiveContactAvatarShape(
                seed = display.ifBlank { contact.id.toString() },
                hero = contact.starred,
            )
            Box(contentAlignment = Alignment.Center) {
                ContactAvatar(
                    contactId = contact.id,
                    displayName = display,
                    photoUri = contact.photoThumbUri ?: contact.photoUri,
                    size = avatarSize,
                    shape = rowAvatarShape,
                    isHero = contact.starred,
                )
                androidx.compose.animation.AnimatedVisibility(
                    visible = selected,
                    enter = fadeIn(tween(120)) + scaleIn(
                        initialScale = 0.65f,
                        animationSpec = spring(dampingRatio = 0.62f, stiffness = 560f),
                    ),
                    exit = fadeOut(tween(100)) + scaleOut(targetScale = 0.65f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(avatarSize)
                            .background(cs.primary.copy(alpha = 0.88f), rowAvatarShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = cs.onPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(if (spec.isNarrow) 11.dp else 14.dp))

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
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = stringResource(R.string.favorites),
                    tint = cs.primary.copy(alpha = 0.85f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EmptyContactsView(
    spec: ContactsResponsiveSpec,
    isSearching: Boolean,
    canCreate: Boolean,
    onCreateClick: () -> Unit,
    onClearFilter: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val iconBoxSize = if (spec.isCompactHeight) 74.dp else 92.dp
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = if (spec.isNarrow) 24.dp else 36.dp,
                vertical = if (spec.isCompactHeight) 20.dp else 48.dp,
            ),
    ) {
        Surface(
            shape = MaterialShapes.Clover4Leaf.toShape(),
            color = cs.primaryContainer.copy(alpha = 0.72f),
            modifier = Modifier.size(iconBoxSize),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isSearching) Icons.Rounded.Search else Icons.Rounded.Person,
                    contentDescription = null,
                    tint = cs.onPrimaryContainer,
                    modifier = Modifier.size(if (spec.isCompactHeight) 34.dp else 42.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(if (spec.isCompactHeight) 14.dp else 20.dp))
        Text(
            text = stringResource(
                if (isSearching) R.string.empty_search_title else R.string.empty_contacts_title,
            ),
            style = MaterialTheme.typography.headlineSmallEmphasized,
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
        Spacer(modifier = Modifier.height(if (spec.isCompactHeight) 16.dp else 24.dp))
        if (isSearching) {
            FilledTonalButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClearFilter()
                },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(
                    text = stringResource(R.string.clear),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        } else if (canCreate) {
            FilledTonalButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCreateClick()
                },
                shapes = ButtonDefaults.shapes(),
            ) {
                Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.new_contact),
                    style = MaterialTheme.typography.labelLarge,
                )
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
    val title = when (pickMode) {
        PickMode.EMAIL -> stringResource(R.string.choose_email_for, display)
        PickMode.POSTAL -> stringResource(R.string.choose_address_for, display)
        else -> stringResource(R.string.choose_number_for, display)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = { Text(title) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                when (pickMode) {
                    PickMode.EMAIL -> {
                        val items = detail.emails.filter { it.dataId != null }
                        items.forEachIndexed { idx, email ->
                            ExpressiveSegmentedItemSurface(
                                index = idx,
                                count = items.size,
                                outerRadius = 20.dp,
                                innerRadius = 6.dp,
                                containerColor = cs.surfaceContainerHigh,
                                onClick = { onSelectDataId(email.dataId!!) },
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                ) {
                                    Text(email.address, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                    Text(
                                        emailTypeLabel(email.type, email.customLabel),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    PickMode.POSTAL -> {
                        val items = detail.addresses.filter { it.dataId != null }
                        items.forEachIndexed { idx, addr ->
                            ExpressiveSegmentedItemSurface(
                                index = idx,
                                count = items.size,
                                outerRadius = 20.dp,
                                innerRadius = 6.dp,
                                containerColor = cs.surfaceContainerHigh,
                                onClick = { onSelectDataId(addr.dataId!!) },
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                ) {
                                    Text(addr.formattedAddress, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                    Text(
                                        addressTypeLabel(addr.type, addr.customLabel),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        val items = detail.phones.filter { it.dataId != null }
                    items.forEachIndexed { idx, phone ->
                        ExpressiveSegmentedItemSurface(
                            index = idx,
                            count = items.size,
                            outerRadius = 20.dp,
                            innerRadius = 6.dp,
                            containerColor = cs.surfaceContainerHigh,
                            onClick = { onSelectDataId(phone.dataId!!) },
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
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

@Composable
private fun MyProfileCard(
    spec: ContactsResponsiveSpec,
    profile: MyProfileInfo?,
    onEditClick: () -> Unit,
    onQrClick: () -> Unit,
    onShareClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ExpressivePressSurface(
        onClick = onEditClick,
        shape = RoundedCornerShape(24.dp),
        color = cs.primaryContainer.copy(alpha = 0.45f),
        pressedScale = 0.985f,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (spec.isNarrow) 12.dp else 14.dp, vertical = 12.dp),
        ) {
            ContactAvatar(
                contactId = null,
                displayName = profile?.displayName?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.my_profile_title),
                photoUri = profile?.photoThumbUri,
                size = if (spec.isNarrow) 42.dp else 46.dp,
                isHero = true,
            )
            Spacer(modifier = Modifier.width(if (spec.isNarrow) 10.dp else 12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = profile?.displayName?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.my_profile_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = listOfNotNull(
                    profile?.phone?.takeIf { it.isNotBlank() },
                    profile?.email?.takeIf { it.isNotBlank() },
                ).joinToString(" · ").ifBlank {
                    stringResource(R.string.my_profile_setup_subtitle)
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (profile != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExpressiveCircleIconButton(
                        icon = Icons.Rounded.QrCode2,
                        contentDescription = stringResource(R.string.action_qr_card),
                        onClick = onQrClick,
                        size = if (spec.isNarrow) 36.dp else 38.dp,
                        iconSize = 19.dp,
                        containerColor = cs.primaryContainer.copy(alpha = 0.7f),
                        contentColor = cs.primary,
                    )
                    ExpressiveCircleIconButton(
                        icon = Icons.Rounded.Share,
                        contentDescription = stringResource(R.string.share),
                        onClick = onShareClick,
                        size = if (spec.isNarrow) 36.dp else 38.dp,
                        iconSize = 19.dp,
                        containerColor = cs.primaryContainer.copy(alpha = 0.7f),
                        contentColor = cs.primary,
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = stringResource(R.string.my_profile_edit),
                    tint = cs.primary,
                    modifier = Modifier.padding(end = 4.dp).size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun MyProfileEditDialog(
    initial: MyProfileInfo?,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial?.displayName.orEmpty()) }
    var phone by remember(initial) { mutableStateOf(initial?.phone.orEmpty()) }
    var email by remember(initial) { mutableStateOf(initial?.email.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = { Text(stringResource(R.string.my_profile_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.editor_section_name)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text(stringResource(R.string.editor_phone_number)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text(stringResource(R.string.editor_email_address)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() || phone.isNotBlank() || email.isNotBlank(),
                onClick = { onSave(name, phone, email) },
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
