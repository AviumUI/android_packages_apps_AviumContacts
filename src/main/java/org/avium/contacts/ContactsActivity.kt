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
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telecom.TelecomManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.toShape
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.avium.contacts.data.AccountFilter
import org.avium.contacts.data.ContactDetail
import org.avium.contacts.data.ContactAccount
import org.avium.contacts.data.ContactDraft
import org.avium.contacts.data.PendingVCardImport
import org.avium.contacts.ui.ContactsEffect
import org.avium.contacts.ui.ContactsScreen
import org.avium.contacts.ui.ContactsViewModel
import org.avium.contacts.ui.components.ExpressiveSegmentedItemSurface
import org.avium.contacts.ui.components.rememberContactsResponsiveSpec
import org.avium.contacts.ui.screens.AccountAndToolsSheet
import org.avium.contacts.ui.screens.ContactDetailScreen
import org.avium.contacts.ui.screens.ContactEditorScreen
import org.avium.contacts.ui.screens.ContactsHomeScreen
import org.avium.contacts.ui.theme.AviumContactsTheme

class ContactsActivity : ComponentActivity() {

    private lateinit var viewModel: ContactsViewModel
    private var pendingRingtoneContactId: Long? = null

    private val permPrefs by lazy {
        getSharedPreferences(PREFS_PERMISSIONS, MODE_PRIVATE)
    }

    private val requiredPermissions = arrayOf(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
    )

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        permPrefs.edit().putBoolean(KEY_CONTACTS_PERM_REQUESTED, true).apply()
        viewModel.onPermissionsUpdated(hasContactsPermissions())
    }

    private val ringtonePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val contactId = pendingRingtoneContactId
        pendingRingtoneContactId = null
        if (result.resultCode == Activity.RESULT_OK && contactId != null) {
            val pickedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(
                    RingtoneManager.EXTRA_RINGTONE_PICKED_URI,
                    Uri::class.java,
                )
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            val normalized = if (pickedUri == null || pickedUri == Settings.System.DEFAULT_RINGTONE_URI) {
                null
            } else {
                pickedUri.toString()
            }
            viewModel.updateCustomRingtone(contactId, normalized)
        }
    }

    private val importVCardLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.previewVCardFromUri(uri)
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
        if (!granted && savedInstanceState == null && !isPermanentlyDenied()) {
            permPrefs.edit().putBoolean(KEY_CONTACTS_PERM_REQUESTED, true).apply()
            permissionLauncher.launch(requiredPermissions)
        }

        if (savedInstanceState == null) {
            viewModel.handleIncomingIntent(intent)
        }

        setContent {
            AviumContactsTheme {
                ContactsAppRoot(
                    viewModel = viewModel,
                    onRequestPermissions = { requestContactsPermissionsOrOpenSettings() },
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
                    onFinishWithSave = { uri ->
                        val result = Intent().apply {
                            data = uri
                        }
                        setResult(Activity.RESULT_OK, result)
                        finish()
                    },
                    onFinishWithShortcut = { contactUri, label ->
                        val launchIntent = Intent(Intent.ACTION_VIEW, contactUri).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                        @Suppress("DEPRECATION")
                        val result = Intent().apply {
                            putExtra(Intent.EXTRA_SHORTCUT_INTENT, launchIntent)
                            putExtra(Intent.EXTRA_SHORTCUT_NAME, label)
                            putExtra(
                                Intent.EXTRA_SHORTCUT_ICON_RESOURCE,
                                Intent.ShortcutIconResource.fromContext(
                                    this@ContactsActivity,
                                    R.mipmap.ic_launcher,
                                ),
                            )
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
                    onShareImage = { uri, subject ->
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "image/png"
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
                    onLaunchRingtonePicker = { detail -> launchRingtonePicker(detail) },
                    onOpenBlockedNumbersManager = { openBlockedNumbersManager() },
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

    private fun isPermanentlyDenied(): Boolean {
        if (!permPrefs.getBoolean(KEY_CONTACTS_PERM_REQUESTED, false)) return false
        val missing = requiredPermissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        return missing.isNotEmpty() && missing.any { !shouldShowRequestPermissionRationale(it) }
    }

    private fun requestContactsPermissionsOrOpenSettings() {
        if (hasContactsPermissions()) {
            viewModel.onPermissionsUpdated(true)
            return
        }
        if (isPermanentlyDenied()) {
            Toast.makeText(
                this,
                getString(R.string.permission_permanently_denied_toast),
                Toast.LENGTH_LONG,
            ).show()
            openAppSettings()
        } else {
            permPrefs.edit().putBoolean(KEY_CONTACTS_PERM_REQUESTED, true).apply()
            permissionLauncher.launch(requiredPermissions)
        }
    }

    private fun launchRingtonePicker(detail: ContactDetail) {
        pendingRingtoneContactId = detail.id
        val existingUri = detail.customRingtone?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
            ?: Settings.System.DEFAULT_RINGTONE_URI
        val pickerIntent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, getString(R.string.action_custom_ringtone))
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, Settings.System.DEFAULT_RINGTONE_URI)
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
        }
        runCatching {
            ringtonePickerLauncher.launch(pickerIntent)
        }.onFailure {
            pendingRingtoneContactId = null
            viewModel.emitMessage(getString(R.string.no_app_available))
        }
    }

    private fun openBlockedNumbersManager() {
        val telecom = getSystemService(TelecomManager::class.java)
        val intent = runCatching { telecom?.createManageBlockedNumbersIntent() }.getOrNull()
        if (intent != null) {
            runCatching {
                startActivity(intent)
            }.onFailure {
                viewModel.emitMessage(getString(R.string.no_app_available))
            }
        } else {
            viewModel.emitMessage(getString(R.string.no_app_available))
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

    companion object {
        private const val PREFS_PERMISSIONS = "avium_contacts_perm_prefs"
        private const val KEY_CONTACTS_PERM_REQUESTED = "contacts_perm_requested"
    }
}

private fun ContactsScreen.depthRank(): Int = when (this) {
    ContactsScreen.Home -> 0
    is ContactsScreen.Detail -> 1
    is ContactsScreen.Editor -> 2
}

@Composable
private fun ContactsAppRoot(
    viewModel: ContactsViewModel,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onLaunchImportVCard: () -> Unit,
    onLaunchExportVCard: (String, Set<Long>?) -> Unit,
    onFinishWithPick: (Uri) -> Unit,
    onFinishWithSave: (Uri) -> Unit,
    onFinishWithShortcut: (Uri, String) -> Unit,
    onShareVCard: (Uri, String) -> Unit,
    onShareImage: (Uri, String) -> Unit,
    onLaunchRingtonePicker: (ContactDetail) -> Unit,
    onOpenBlockedNumbersManager: () -> Unit,
    onFinishActivity: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showToolsSheet by remember { mutableStateOf(false) }
    var lastRenderedDetail by remember { mutableStateOf(state.activeDetail) }
    if (state.activeDetail != null) {
        lastRenderedDetail = state.activeDetail
    }

    LaunchedEffect(viewModel) {
        var snackbarJob: Job? = null
        viewModel.effects.collect { effect ->
            when (effect) {
                is ContactsEffect.FinishWithPickResult -> onFinishWithPick(effect.uri)
                is ContactsEffect.FinishWithSaveResult -> onFinishWithSave(effect.uri)
                is ContactsEffect.FinishWithShortcutResult -> onFinishWithShortcut(effect.contactUri, effect.label)
                is ContactsEffect.ShareVCard -> onShareVCard(effect.uri, effect.subject)
                is ContactsEffect.ShareImage -> onShareImage(effect.uri, effect.subject)
                ContactsEffect.OpenBlockedNumbersManager -> onOpenBlockedNumbersManager()
                is ContactsEffect.ShowMessage -> {
                    snackbarJob?.cancel()
                    snackbarJob = launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(effect.message)
                    }
                }
                is ContactsEffect.ShowUndoDelete -> {
                    snackbarJob?.cancel()
                    snackbarJob = launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        val timeoutJob = launch {
                            delay(6_000L)
                            snackbarHostState.currentSnackbarData?.dismiss()
                        }
                        val result = snackbarHostState.showSnackbar(
                            message = effect.message,
                            actionLabel = effect.actionLabel,
                            duration = SnackbarDuration.Indefinite,
                        )
                        timeoutJob.cancel()
                        if (result == SnackbarResult.ActionPerformed) {
                            viewModel.undoLastDelete()
                        } else {
                            viewModel.clearLastDeletedSnapshots()
                        }
                    }
                }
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
                contentKey = { screen ->
                    when (screen) {
                        ContactsScreen.Home -> "home"
                        is ContactsScreen.Detail -> "detail_${screen.contactId}"
                        is ContactsScreen.Editor -> "editor_${screen.initialDraft.contactId ?: "new"}"
                    }
                },
                transitionSpec = {
                    val direction = if (targetState.depthRank() >= initialState.depthRank()) 1 else -1
                    val enterSpec = spring<IntOffset>(
                        dampingRatio = 0.84f,
                        stiffness = 460f,
                    )
                    val enterScaleSpec = spring<Float>(
                        dampingRatio = 0.84f,
                        stiffness = 460f,
                    )
                    (slideInHorizontally(
                        animationSpec = enterSpec,
                        initialOffsetX = { fullWidth -> (fullWidth * 0.16f * direction).roundToInt() },
                    ) + fadeIn(tween(220)) + scaleIn(
                        initialScale = if (direction > 0) 0.965f else 0.98f,
                        animationSpec = enterScaleSpec,
                    )) togetherWith (slideOutHorizontally(
                        animationSpec = tween(180),
                        targetOffsetX = { fullWidth -> (-fullWidth * 0.10f * direction).roundToInt() },
                    ) + fadeOut(tween(140)) + scaleOut(
                        targetScale = if (direction > 0) 0.985f else 0.97f,
                        animationSpec = tween(180),
                    )) using SizeTransform(clip = false)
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
                            onImportVCard = onLaunchImportVCard,
                            onOpenToolsSheet = { showToolsSheet = true },
                            onRefresh = { viewModel.refreshAll(silent = true, isPullToRefresh = true) },
                            onToggleStarredFilter = viewModel::toggleStarredFilter,
                            onClearFilter = { viewModel.setAccountFilter(AccountFilter.All) },
                            onClearStarredFilter = viewModel::clearStarredFilter,
                            onClearPhonesOnlyFilter = viewModel::clearPhonesOnlyFilter,
                            onClearAllFilters = viewModel::clearAllFilters,
                            onClearSelection = viewModel::clearSelection,
                            onSelectAll = viewModel::selectAllFiltered,
                            onShareSelected = viewModel::shareSelectedContactsAsVCard,
                            onToggleStarredSelected = viewModel::toggleStarredSelected,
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
                            onSaveMyProfile = viewModel::saveMyProfile,
                            onShareMyProfile = viewModel::shareMyProfileAsVCard,
                            onShareQrBitmap = viewModel::shareQrBitmap,
                            onShowMessage = viewModel::emitMessage,
                        )
                    }

                    is ContactsScreen.Detail -> {
                        val displayDetail = state.activeDetail
                            ?: lastRenderedDetail?.takeIf { it.id == screen.contactId }
                        ContactDetailScreen(
                            detail = displayDetail,
                            isLoading = state.isDetailLoading,
                            isBlocked = state.activeDetailBlocked,
                            isBusyVCard = state.isBusyVCard,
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
                            onPickRingtone = onLaunchRingtonePicker,
                            onToggleBlock = viewModel::toggleBlockContact,
                            onShareQrBitmap = viewModel::shareQrBitmap,
                            onDelete = viewModel::deleteSingleContact,
                            onShowMessage = viewModel::emitMessage,
                        )
                    }

                    is ContactsScreen.Editor -> {
                        ContactEditorScreen(
                            initialDraft = screen.initialDraft,
                            draft = state.activeEditorDraft ?: screen.initialDraft,
                            onDraftChange = viewModel::updateEditorDraft,
                            accounts = state.accounts,
                            groups = state.groups,
                            isSaving = state.isSaving,
                            onSave = viewModel::saveContact,
                            onCancel = { viewModel.navigateBack() },
                            onCreateGroup = { title, accName, accType, onCreated ->
                                viewModel.createGroup(
                                    title = title,
                                    accountName = accName,
                                    accountType = accType,
                                    useFilterAccountIfUnset = false,
                                    onCreated = onCreated,
                                )
                            },
                            onCompressPhoto = viewModel::compressPickedPhoto,
                            onShowMessage = viewModel::emitMessage,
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
                    duplicateClusters = state.duplicateClusters,
                    isBusy = state.isBusyVCard || state.isSaving,
                    onSelectFilter = viewModel::setAccountFilter,
                    onCreateGroup = { title -> viewModel.createGroup(title) },
                    onDeleteGroup = viewModel::deleteGroup,
                    onMergeDuplicateCluster = viewModel::mergeDuplicateCluster,
                    onImportVCard = onLaunchImportVCard,
                    onExportAllVCard = { onLaunchExportVCard("avium_contacts", null) },
                    onShareAllVCard = viewModel::shareAllContactsAsVCard,
                    onDismiss = { showToolsSheet = false },
                )
            }

            state.pendingInsertOrEditDraft?.let { incomingDraft ->
                InsertOrEditChoiceDialog(
                    draft = incomingDraft,
                    onCreateNew = viewModel::onInsertOrEditCreateNew,
                    onAddToExisting = viewModel::onInsertOrEditAddToExisting,
                    onDismiss = viewModel::dismissInsertOrEdit,
                )
            }

            state.pendingVCardImport?.let { pendingImport ->
                VCardImportPreviewDialog(
                    pending = pendingImport,
                    accounts = state.accounts,
                    onConfirm = viewModel::confirmVCardImport,
                    onDismiss = viewModel::dismissVCardImport,
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 560.dp)
                .displayCutoutPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 12.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PermissionOnboardingScreen(
    onGrantClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val spec = rememberContactsResponsiveSpec()
    val iconBoxSize = if (spec.isCompactHeight) 72.dp else 92.dp
    val iconSize = if (spec.isCompactHeight) 36.dp else 46.dp

    Surface(
        color = cs.surfaceContainer,
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .displayCutoutPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (spec.isNarrow) 20.dp else 32.dp, vertical = 20.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth(),
            ) {
                Surface(
                    shape = MaterialShapes.Clover4Leaf.toShape(),
                    color = cs.primaryContainer,
                    modifier = Modifier.size(iconBoxSize),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = null,
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(iconSize),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(if (spec.isCompactHeight) 16.dp else 24.dp))
                Text(
                    text = stringResource(R.string.permission_title),
                    style = MaterialTheme.typography.headlineSmallEmphasized,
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
                Spacer(modifier = Modifier.height(if (spec.isCompactHeight) 20.dp else 28.dp))
                Button(
                    onClick = onGrantClick,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.height(48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.permission_grant),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(onClick = onOpenSettingsClick) {
                    Text(stringResource(R.string.permission_open_settings))
                }
            }
        }
    }
}


@Composable
private fun InsertOrEditChoiceDialog(
    draft: ContactDraft,
    onCreateNew: () -> Unit,
    onAddToExisting: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val previewSummary = listOfNotNull(
        draft.buildDisplayName().takeIf { it.isNotBlank() },
        draft.phones.firstOrNull { it.number.isNotBlank() }?.number,
        draft.emails.firstOrNull { it.address.isNotBlank() }?.address,
    ).joinToString(" · ")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(28.dp),
        title = { Text(stringResource(R.string.insert_or_edit_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.insert_or_edit_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                )
                if (previewSummary.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.surfaceBright,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = previewSummary,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = cs.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    ExpressiveSegmentedItemSurface(
                        index = 0,
                        count = 2,
                        outerRadius = 20.dp,
                        innerRadius = 4.dp,
                        containerColor = cs.surfaceBright,
                        onClick = onCreateNew,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                        ) {
                            Icon(Icons.Rounded.PersonAdd, contentDescription = null, tint = cs.primary)
                            Text(
                                text = stringResource(R.string.new_contact),
                                style = MaterialTheme.typography.bodyLarge,
                                color = cs.onSurface,
                            )
                        }
                    }
                    ExpressiveSegmentedItemSurface(
                        index = 1,
                        count = 2,
                        outerRadius = 20.dp,
                        innerRadius = 4.dp,
                        containerColor = cs.surfaceBright,
                        onClick = onAddToExisting,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, tint = cs.primary)
                            Text(
                                text = stringResource(R.string.add_to_existing_contact),
                                style = MaterialTheme.typography.bodyLarge,
                                color = cs.onSurface,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VCardImportPreviewDialog(
    pending: PendingVCardImport,
    accounts: List<ContactAccount>,
    onConfirm: (String?, String?, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val unnamedLabel = stringResource(R.string.unnamed_contact)
    var selectedAccName by remember(pending) { mutableStateOf(pending.selectedAccountName) }
    var selectedAccType by remember(pending) { mutableStateOf(pending.selectedAccountType) }
    var skipDuplicates by remember(pending) { mutableStateOf(pending.skipDuplicates) }

    val previewLimit = 6
    val previewNames = remember(pending.drafts, unnamedLabel) {
        pending.drafts.take(previewLimit).map { d ->
            d.buildDisplayName().ifBlank {
                d.phones.firstOrNull { it.number.isNotBlank() }?.number
                    ?: d.emails.firstOrNull { it.address.isNotBlank() }?.address
                    ?: unnamedLabel
            }
        }
    }
    val remainingCount = (pending.drafts.size - previewNames.size).coerceAtLeast(0)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(28.dp),
        title = { Text(stringResource(R.string.vcard_import_preview_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = stringResource(R.string.vcard_import_preview_count, pending.drafts.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurface,
                )

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = cs.surfaceBright,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        previewNames.forEach { name ->
                            Text(
                                text = "• $name",
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (remainingCount > 0) {
                            Text(
                                text = stringResource(R.string.vcard_import_more_count, remainingCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (accounts.size > 1) {
                    Text(
                        text = stringResource(R.string.editor_save_to_account),
                        style = MaterialTheme.typography.labelLarge,
                        color = cs.primary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        accounts.forEach { acc ->
                            val isSelected = acc.name == selectedAccName && acc.type == selectedAccType
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedAccName = acc.name
                                    selectedAccType = acc.type
                                },
                                label = {
                                    Text(
                                        text = acc.displayName,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                leadingIcon = if (isSelected) {
                                    { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }

                if (pending.duplicateCount > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { skipDuplicates = !skipDuplicates },
                    ) {
                        Checkbox(
                            checked = skipDuplicates,
                            onCheckedChange = { skipDuplicates = it },
                        )
                        Text(
                            text = stringResource(R.string.vcard_import_skip_duplicates, pending.duplicateCount),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedAccName, selectedAccType, skipDuplicates) },
            ) {
                Text(stringResource(R.string.vcard_import_action))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
