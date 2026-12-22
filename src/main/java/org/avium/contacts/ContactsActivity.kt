/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.avium.contacts.data.AccountFilter
import org.avium.contacts.ui.ContactsEffect
import org.avium.contacts.ui.ContactsScreen
import org.avium.contacts.ui.ContactsViewModel
import org.avium.contacts.ui.screens.AccountAndToolsSheet
import org.avium.contacts.ui.screens.ContactDetailScreen
import org.avium.contacts.ui.screens.ContactEditorScreen
import org.avium.contacts.ui.screens.ContactsHomeScreen
import org.avium.contacts.ui.theme.AviumContactsTheme

class ContactsActivity : ComponentActivity() {

    private lateinit var viewModel: ContactsViewModel

    private val requiredPermissions = arrayOf(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
    )

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.onPermissionsUpdated(hasContactsPermissions())
    }

    private val importVCardLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importVCardFromUri(uri)
        }
    }

    private val exportVCardLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/x-vcard"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportVCardToUri(uri)
        } else {
            viewModel.prepareExportContactIds(null)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        viewModel = ViewModelProvider(
            this,
            ViewModelProvider.AndroidViewModelFactory.getInstance(application),
        )[ContactsViewModel::class.java]

        val granted = hasContactsPermissions()
        viewModel.onPermissionsUpdated(granted)
        if (!granted) {
            permissionLauncher.launch(requiredPermissions)
        }

        if (savedInstanceState == null) {
            viewModel.handleIncomingIntent(intent)
        }

        setContent {
            AviumContactsTheme {
                ContactsAppRoot(
                    viewModel = viewModel,
                    onRequestPermissions = { permissionLauncher.launch(requiredPermissions) },
                    onOpenAppSettings = { openAppSettings() },
                    onLaunchImportVCard = {
                        importVCardLauncher.launch(arrayOf("text/x-vcard", "text/vcard", "*/*"))
                    },
                    onLaunchExportVCard = { suggestedName, ids ->
                        viewModel.prepareExportContactIds(ids)
                        exportVCardLauncher.launch("$suggestedName.vcf")
                    },
                    onFinishWithPick = { uri ->
                        val result = Intent().apply {
                            data = uri
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        setResult(Activity.RESULT_OK, result)
                        finish()
                    },
                    onShareVCard = { uri, subject ->
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/x-vcard"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, subject)
                            clipData = ClipData.newRawUri(subject, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        runCatching {
                            startActivity(Intent.createChooser(shareIntent, subject))
                        }.onFailure {
                            viewModel.emitMessage(getString(R.string.no_app_available))
                        }
                    },
                    onFinishActivity = { finish() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val granted = hasContactsPermissions()
        if (granted != viewModel.uiState.value.hasPermissions) {
            viewModel.onPermissionsUpdated(granted)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIncomingIntent(intent)
    }

    private fun hasContactsPermissions(): Boolean {
        return requiredPermissions.all { perm ->
            ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun openAppSettings() {
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", packageName, null),
                ),
            )
        }
    }
}

@Composable
private fun ContactsAppRoot(
    viewModel: ContactsViewModel,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onLaunchImportVCard: () -> Unit,
    onLaunchExportVCard: (String, Set<Long>?) -> Unit,
    onFinishWithPick: (Uri) -> Unit,
    onShareVCard: (Uri, String) -> Unit,
    onFinishActivity: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showToolsSheet by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is ContactsEffect.FinishWithPickResult -> onFinishWithPick(effect.uri)
                is ContactsEffect.ShareVCard -> onShareVCard(effect.uri, effect.subject)
                is ContactsEffect.ShowMessage -> snackbarHostState.showSnackbar(effect.message)
                ContactsEffect.FinishActivity -> onFinishActivity()
            }
        }
    }

    // Intercept system back for Home/Detail (Editor registers its own BackHandler with discard prompt)
    BackHandler(
        enabled = state.hasPermissions &&
            state.screen !is ContactsScreen.Editor &&
            (state.screen !is ContactsScreen.Home || state.isSelectionMode || state.searchQuery.isNotEmpty()),
    ) {
        viewModel.navigateBack()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (!state.hasPermissions) {
            PermissionOnboardingScreen(
                onGrantClick = onRequestPermissions,
                onOpenSettingsClick = onOpenAppSettings,
            )
        } else {
            AnimatedContent(
                targetState = state.screen,
                transitionSpec = {
                    val forward = (targetState is ContactsScreen.Detail && initialState is ContactsScreen.Home) ||
                        targetState is ContactsScreen.Editor
                    if (forward) {
                        (fadeIn(tween(220)) + slideInHorizontally(tween(240)) { it / 6 }) togetherWith
                            (fadeOut(tween(160)) + slideOutHorizontally(tween(200)) { -it / 10 })
                    } else {
                        (fadeIn(tween(220)) + slideInHorizontally(tween(240)) { -it / 8 }) togetherWith
                            (fadeOut(tween(160)) + slideOutHorizontally(tween(200)) { it / 6 })
                    }
                },
                label = "ContactsScreenTransition",
            ) { screen ->
                when (screen) {
                    ContactsScreen.Home -> {
                        ContactsHomeScreen(
                            state = state,
                            onSearchQueryChange = viewModel::updateSearchQuery,
                            onContactClick = viewModel::onContactClicked,
                            onContactLongClick = { contact -> viewModel.toggleSelectionMode(contact.id) },
                            onCreateContactClick = viewModel::openCreateContact,
                            onOpenToolsSheet = { showToolsSheet = true },
                            onClearFilter = { viewModel.setAccountFilter(AccountFilter.All) },
                            onClearSelection = viewModel::clearSelection,
                            onSelectAll = viewModel::selectAllFiltered,
                            onDeleteSelected = viewModel::deleteSelectedContacts,
                            onExportSelected = {
                                val ids = state.selectedContactIds
                                if (ids.isNotEmpty()) {
                                    viewModel.clearSelection()
                                    onLaunchExportVCard("selected_contacts", ids)
                                }
                            },
                            onPickBack = onFinishActivity,
                            onPickDisambiguationSelect = viewModel::onPickDisambiguationSelected,
                            onDismissPickDisambiguation = viewModel::dismissPickDisambiguation,
                            onShowMessage = viewModel::emitMessage,
                        )
                    }

                    is ContactsScreen.Detail -> {
                        ContactDetailScreen(
                            detail = state.activeDetail,
                            isLoading = state.isDetailLoading,
                            onBack = { viewModel.navigateBack() },
                            onEdit = viewModel::openEditContact,
                            onToggleStarred = viewModel::toggleStarred,
                            onShareVCard = viewModel::shareContactAsVCard,
                            onExportVCard = { detail ->
                                val baseName = detail.displayName
                                    .replace(Regex("[^\\p{L}\\p{N}._-]"), "_")
                                    .trim('_')
                                    .ifBlank { "contact_${detail.id}" }
                                onLaunchExportVCard(baseName, setOf(detail.id))
                            },
                            onDelete = viewModel::deleteSingleContact,
                            onShowMessage = viewModel::emitMessage,
                        )
                    }

                    is ContactsScreen.Editor -> {
                        ContactEditorScreen(
                            initialDraft = screen.initialDraft,
                            accounts = state.accounts,
                            groups = state.groups,
                            isSaving = state.isSaving,
                            onSave = viewModel::saveContact,
                            onCancel = { viewModel.navigateBack() },
                            onCreateGroup = { title, onCreated -> viewModel.createGroup(title, onCreated) },
                            onCompressPhoto = viewModel::compressPickedPhoto,
                        )
                    }
                }
            }

            if (showToolsSheet) {
                AccountAndToolsSheet(
                    accounts = state.accounts,
                    groups = state.groups,
                    activeFilter = state.accountFilter,
                    totalContactsCount = state.contacts.size,
                    onSelectFilter = viewModel::setAccountFilter,
                    onCreateGroup = { title -> viewModel.createGroup(title) },
                    onDeleteGroup = viewModel::deleteGroup,
                    onImportVCard = onLaunchImportVCard,
                    onExportAllVCard = { onLaunchExportVCard("avium_contacts", null) },
                    onShareAllVCard = viewModel::shareAllContactsAsVCard,
                    onDismiss = { showToolsSheet = false },
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 12.dp),
        )
    }
}

@Composable
private fun PermissionOnboardingScreen(
    onGrantClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surface,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 32.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(30.dp),
                color = cs.primaryContainer,
                modifier = Modifier.size(92.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = cs.onPrimaryContainer,
                        modifier = Modifier.size(46.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = stringResource(R.string.permission_title),
                style = MaterialTheme.typography.headlineSmall,
                color = cs.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.permission_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(28.dp))
            Button(
                onClick = onGrantClick,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.height(48.dp),
            ) {
                Text(stringResource(R.string.permission_grant))
            }
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(onClick = onOpenSettingsClick) {
                Text(stringResource(R.string.permission_open_settings))
            }
        }
    }
}
