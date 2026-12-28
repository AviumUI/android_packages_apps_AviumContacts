/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.ui

import android.app.Application
import android.app.SearchManager
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.avium.contacts.R
import org.avium.contacts.data.AccountFilter
import org.avium.contacts.data.AddressEntry
import org.avium.contacts.data.BlockToggleResult
import org.avium.contacts.data.ContactAccount
import org.avium.contacts.data.ContactDetail
import org.avium.contacts.data.ContactDraft
import org.avium.contacts.data.ContactGroup
import org.avium.contacts.data.ContactSummary
import org.avium.contacts.data.ContactsRepository
import org.avium.contacts.data.DuplicateContactCluster
import org.avium.contacts.data.EmailEntry
import org.avium.contacts.data.MyProfileInfo
import org.avium.contacts.data.PendingVCardImport
import org.avium.contacts.data.PhoneEntry
import org.avium.contacts.data.PhotoCache
import org.avium.contacts.data.PickMode
import org.avium.contacts.data.VCardHelper
import org.avium.contacts.data.normalizePhoneMatchKey
import org.avium.contacts.data.splitChineseFullName

sealed interface ContactsScreen {
    data object Home : ContactsScreen
    data class Detail(val contactId: Long, val lookupKey: String? = null) : ContactsScreen
    data class Editor(
        val initialDraft: ContactDraft,
        val returnToDetailId: Long? = null,
    ) : ContactsScreen
}

sealed interface ContactsEffect {
    data class FinishWithPickResult(val uri: Uri) : ContactsEffect
    data class FinishWithSaveResult(val uri: Uri) : ContactsEffect
    data class FinishWithShortcutResult(val contactUri: Uri, val label: String) : ContactsEffect
    data class ShareVCard(val uri: Uri, val subject: String) : ContactsEffect
    data class ShareImage(val uri: Uri, val subject: String) : ContactsEffect
    data class ShowMessage(val message: String) : ContactsEffect
    data class ShowUndoDelete(val message: String, val actionLabel: String) : ContactsEffect
    data object OpenBlockedNumbersManager : ContactsEffect
    data object FinishActivity : ContactsEffect
}

data class ContactsUiState(
    val hasPermissions: Boolean = false,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val contacts: List<ContactSummary> = emptyList(),
    val filteredContacts: List<ContactSummary> = emptyList(),
    val favorites: List<ContactSummary> = emptyList(),
    val myProfile: MyProfileInfo? = null,
    val duplicateClusters: List<DuplicateContactCluster> = emptyList(),
    val accounts: List<ContactAccount> = emptyList(),
    val groups: List<ContactGroup> = emptyList(),
    val searchQuery: String = "",
    val accountFilter: AccountFilter = AccountFilter.All,
    val starredOnlyFilter: Boolean = false,
    val phonesOnlyFilter: Boolean = false,
    val isSelectionMode: Boolean = false,
    val selectedContactIds: Set<Long> = emptySet(),
    val pickMode: PickMode = PickMode.NONE,
    val launchedForExternalAction: Boolean = false,
    val finishOnSaveCompleted: Boolean = false,
    val screen: ContactsScreen = ContactsScreen.Home,
    val activeDetail: ContactDetail? = null,
    val activeDetailBlocked: Boolean? = null,
    val activeEditorDraft: ContactDraft? = null,
    val isDetailLoading: Boolean = false,
    val isSaving: Boolean = false,
    val isBusyVCard: Boolean = false,
    val pickDisambiguationContact: ContactDetail? = null,
    val pendingExportContactIds: Set<Long>? = null,
    val pendingInsertOrEditDraft: ContactDraft? = null,
    val pendingVCardImport: PendingVCardImport? = null,
)

private fun matchesSpacedPinyin(queryParts: List<String>, pinyinTokens: List<String>): Boolean {
    if (queryParts.size < 2 || pinyinTokens.isEmpty()) return false
    var tokenIdx = 0
    for (part in queryParts) {
        var matched = false
        while (tokenIdx < pinyinTokens.size) {
            if (pinyinTokens[tokenIdx].startsWith(part)) {
                tokenIdx++
                matched = true
                break
            }
            tokenIdx++
        }
        if (!matched) return false
    }
    return true
}

private fun computeFilteredContacts(state: ContactsUiState): List<ContactSummary> {
    val byFilter = when (val f = state.accountFilter) {
        AccountFilter.All -> state.contacts
        AccountFilter.LocalDevice -> state.contacts.filter { c ->
            if (c.allAccounts.isNotEmpty()) {
                c.allAccounts.any { (n, t) -> n.isNullOrBlank() && t.isNullOrBlank() }
            } else {
                c.accountName.isNullOrBlank() && c.accountType.isNullOrBlank()
            }
        }
        is AccountFilter.Account -> state.contacts.filter { c ->
            if (c.allAccounts.isNotEmpty()) {
                (f.name to f.type) in c.allAccounts
            } else {
                c.accountName == f.name && c.accountType == f.type
            }
        }
        is AccountFilter.Group -> state.contacts.filter {
            f.groupId in it.groupIds
        }
    }

    val byStarred = if (state.starredOnlyFilter) byFilter.filter { it.starred } else byFilter
    val byPhones = if (state.phonesOnlyFilter) {
        byStarred.filter { it.hasPhoneNumber || it.allPhones.isNotEmpty() }
    } else {
        byStarred
    }
    val byPickMode = when (state.pickMode) {
        PickMode.PHONE -> byPhones.filter { it.hasPhoneNumber || it.allPhones.isNotEmpty() }
        PickMode.EMAIL -> byPhones.filter { it.allEmails.isNotEmpty() }
        PickMode.POSTAL -> byPhones.filter { it.allAddresses.isNotEmpty() }
        else -> byPhones
    }

    val q = state.searchQuery.trim()
    if (q.isEmpty()) return byPickMode
    val qLower = q.lowercase()
    val qAlphaNum = qLower.filter { it.isLetterOrDigit() }
    val qDigits = q.filter { it.isDigit() }
    val qParts = qLower.split(Regex("\\s+")).filter { it.isNotEmpty() }

    return byPickMode.filter { c ->
        c.displayName.contains(q, ignoreCase = true) ||
            (qAlphaNum.isNotEmpty() &&
                (c.searchPinyin.contains(qAlphaNum) || c.searchInitials.contains(qAlphaNum))) ||
            (qParts.size >= 2 && matchesSpacedPinyin(qParts, c.searchPinyinTokens)) ||
            (c.company?.contains(q, ignoreCase = true) == true) ||
            (qAlphaNum.isNotEmpty() &&
                (c.companyPinyin.contains(qAlphaNum) || c.companyInitials.contains(qAlphaNum))) ||
            (c.noteSnippet?.contains(q, ignoreCase = true) == true) ||
            c.allAddresses.any { it.contains(q, ignoreCase = true) } ||
            c.allEmails.any { it.contains(q, ignoreCase = true) } ||
            c.allPhones.any { phone ->
                phone.contains(q, ignoreCase = true) ||
                    (qDigits.length >= 2 && phone.filter { it.isDigit() }.contains(qDigits))
            }
    }
}

class ContactsViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = ContactsRepository(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(ContactsUiState())
    val uiState: StateFlow<ContactsUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<ContactsEffect>(extraBufferCapacity = 8)
    val effects: SharedFlow<ContactsEffect> = _effects.asSharedFlow()

    private var observerJob: Job? = null
    private var reloadDebounceJob: Job? = null
    private var refreshJob: Job? = null
    private var loadDetailJob: Job? = null
    private var pendingIntent: Intent? = null
    private var pendingAttachPhotoUri: Uri? = null
    private var pendingAddToExistingDraft: ContactDraft? = null
    private var pendingInsertOrEditFinishOnSave: Boolean = false
    private var lastDeletedSnapshots: List<ContactDetail> = emptyList()

    private fun updateState(transform: (ContactsUiState) -> ContactsUiState) {
        _uiState.update { prev ->
            val next = transform(prev)
            val filterInputsChanged = prev.contacts !== next.contacts ||
                prev.searchQuery != next.searchQuery ||
                prev.accountFilter != next.accountFilter ||
                prev.starredOnlyFilter != next.starredOnlyFilter ||
                prev.phonesOnlyFilter != next.phonesOnlyFilter ||
                prev.pickMode != next.pickMode
            if (filterInputsChanged) {
                val filtered = computeFilteredContacts(next)
                next.copy(
                    filteredContacts = filtered,
                    favorites = filtered.filter { it.starred },
                )
            } else {
                next
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        scope.cancel()
    }

    fun onPermissionsUpdated(granted: Boolean) {
        val wasGranted = _uiState.value.hasPermissions
        updateState { it.copy(hasPermissions = granted) }
        if (granted) {
            if (!wasGranted || observerJob == null) {
                startObservingContacts()
            }
            refreshAll()
            pendingIntent?.let { intent ->
                pendingIntent = null
                processIntentNow(intent)
            }
        } else {
            updateState { it.copy(isLoading = false) }
        }
    }

    fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (!_uiState.value.hasPermissions) {
            pendingIntent = intent
            // Pre-configure pick mode even before permissions are granted
            val mode = detectPickMode(intent)
            if (mode != PickMode.NONE) {
                updateState { it.copy(pickMode = mode, launchedForExternalAction = true) }
            }
            return
        }
        processIntentNow(intent)
    }

    private fun processIntentNow(intent: Intent) {
        val action = intent.action ?: return
        val dataUri = intent.data
        val mimeType = intent.type

        when (action) {
            Intent.ACTION_MAIN -> {
                updateState {
                    it.copy(
                        pickMode = PickMode.NONE,
                        launchedForExternalAction = false,
                        finishOnSaveCompleted = false,
                        pickDisambiguationContact = null,
                    )
                }
            }

            Intent.ACTION_PICK, Intent.ACTION_GET_CONTENT -> {
                val mode = detectPickMode(intent)
                updateState {
                    it.copy(
                        pickMode = mode,
                        launchedForExternalAction = true,
                        finishOnSaveCompleted = false,
                        screen = ContactsScreen.Home,
                        activeEditorDraft = null,
                        isSelectionMode = false,
                        selectedContactIds = emptySet(),
                    )
                }
            }

            Intent.ACTION_VIEW,
            ContactsContract.QuickContact.ACTION_QUICK_CONTACT,
            "com.android.contacts.action.QUICK_CONTACT",
            -> {
                if (dataUri != null) {
                    val resolvedType = mimeType ?: runCatching {
                        appContext.contentResolver.getType(dataUri)
                    }.getOrNull()
                    val isVCard = resolvedType.equals("text/x-vcard", ignoreCase = true) ||
                        resolvedType.equals("text/vcard", ignoreCase = true) ||
                        resolvedType.equals("text/directory", ignoreCase = true) ||
                        dataUri.lastPathSegment?.endsWith(".vcf", ignoreCase = true) == true
                    if (isVCard) {
                        previewVCardFromUri(dataUri)
                        return
                    }
                    // Handle directory URI (e.g. AviumDialer InCallActivity opening Contacts list)
                    val isDirectoryUri = dataUri == ContactsContract.Contacts.CONTENT_URI ||
                        resolvedType?.startsWith("vnd.android.cursor.dir/", ignoreCase = true) == true
                    if (isDirectoryUri) {
                        updateState {
                            it.copy(
                                pickMode = PickMode.NONE,
                                launchedForExternalAction = false,
                                finishOnSaveCompleted = false,
                                screen = ContactsScreen.Home,
                                activeEditorDraft = null,
                            )
                        }
                        return
                    }
                    scope.launch {
                        val cid = repository.resolveContactIdFromUri(dataUri)
                        if (cid != null) {
                            updateState {
                                it.copy(
                                    launchedForExternalAction = true,
                                    finishOnSaveCompleted = false,
                                    pickMode = PickMode.NONE,
                                )
                            }
                            openDetail(cid, null)
                        } else {
                            emitMessage(appContext.getString(R.string.contact_not_found))
                        }
                    }
                }
            }

            Intent.ACTION_EDIT -> {
                if (dataUri != null) {
                    val finishOnSave = intent.getBooleanExtra("finishActivityOnSaveCompleted", false)
                    scope.launch {
                        val cid = repository.resolveContactIdFromUri(dataUri)
                        if (cid != null) {
                            updateState {
                                it.copy(
                                    launchedForExternalAction = true,
                                    finishOnSaveCompleted = finishOnSave,
                                    pickMode = PickMode.NONE,
                                )
                            }
                            val detail = repository.loadContactDetail(cid)
                            if (detail != null) {
                                val draft = detail.toDraft()
                                updateState {
                                    it.copy(
                                        activeDetail = detail,
                                        activeEditorDraft = draft,
                                        screen = ContactsScreen.Editor(
                                            initialDraft = draft,
                                            returnToDetailId = null,
                                        ),
                                    )
                                }
                            } else {
                                emitMessage(appContext.getString(R.string.contact_not_found))
                            }
                        } else {
                            emitMessage(appContext.getString(R.string.contact_not_found))
                        }
                    }
                }
            }

            Intent.ACTION_INSERT -> {
                val prefilledDraft = extractInsertDraft(intent)
                val finishOnSave = intent.getBooleanExtra("finishActivityOnSaveCompleted", false)
                updateState {
                    it.copy(
                        launchedForExternalAction = true,
                        finishOnSaveCompleted = finishOnSave,
                        pickMode = PickMode.NONE,
                        pendingInsertOrEditDraft = null,
                        activeEditorDraft = prefilledDraft,
                        screen = ContactsScreen.Editor(
                            initialDraft = prefilledDraft,
                            returnToDetailId = null,
                        ),
                    )
                }
            }

            Intent.ACTION_INSERT_OR_EDIT -> {
                val prefilledDraft = extractInsertDraft(intent)
                val finishOnSave = intent.getBooleanExtra("finishActivityOnSaveCompleted", false)
                pendingInsertOrEditFinishOnSave = finishOnSave
                updateState {
                    it.copy(
                        launchedForExternalAction = true,
                        finishOnSaveCompleted = finishOnSave,
                        pickMode = PickMode.NONE,
                        screen = ContactsScreen.Home,
                        pendingInsertOrEditDraft = prefilledDraft,
                    )
                }
            }

            ContactsContract.Intents.SHOW_OR_CREATE_CONTACT,
            "com.android.contacts.action.SHOW_OR_CREATE_CONTACT",
            -> {
                val scheme = dataUri?.scheme?.lowercase()
                val ssp = Uri.decode(dataUri?.schemeSpecificPart.orEmpty()).trim()
                scope.launch {
                    val existingId = when (scheme) {
                        "tel" -> repository.findContactIdByPhone(ssp)
                        "mailto" -> repository.findContactIdByEmail(ssp)
                        else -> null
                    }
                    if (existingId != null) {
                        updateState {
                            it.copy(
                                launchedForExternalAction = true,
                                finishOnSaveCompleted = false,
                                pickMode = PickMode.NONE,
                            )
                        }
                        openDetail(existingId, null)
                    } else {
                        val baseDraft = extractInsertDraft(intent)
                        val enrichedDraft = when (scheme) {
                            "tel" -> if (ssp.isNotEmpty() && baseDraft.phones.all { it.number.isBlank() }) {
                                baseDraft.copy(phones = listOf(PhoneEntry(number = ssp)))
                            } else {
                                baseDraft
                            }
                            "mailto" -> if (ssp.isNotEmpty() && baseDraft.emails.all { it.address.isBlank() }) {
                                baseDraft.copy(emails = listOf(EmailEntry(address = ssp)))
                            } else {
                                baseDraft
                            }
                            else -> baseDraft
                        }
                        updateState {
                            it.copy(
                                launchedForExternalAction = true,
                                finishOnSaveCompleted = false,
                                pickMode = PickMode.NONE,
                                activeEditorDraft = enrichedDraft,
                                screen = ContactsScreen.Editor(
                                    initialDraft = enrichedDraft,
                                    returnToDetailId = null,
                                ),
                            )
                        }
                    }
                }
            }

            Intent.ACTION_SEARCH -> {
                val query = intent.getStringExtra(SearchManager.QUERY).orEmpty().trim()
                updateState {
                    it.copy(
                        pickMode = PickMode.NONE,
                        starredOnlyFilter = false,
                        searchQuery = query,
                        screen = ContactsScreen.Home,
                    )
                }
            }

            Intent.ACTION_ATTACH_DATA -> {
                if (dataUri != null) {
                    pendingAttachPhotoUri = dataUri
                    updateState {
                        it.copy(
                            pickMode = PickMode.ATTACH_PHOTO,
                            launchedForExternalAction = true,
                            screen = ContactsScreen.Home,
                            activeEditorDraft = null,
                            isSelectionMode = false,
                            selectedContactIds = emptySet(),
                        )
                    }
                }
            }

            Intent.ACTION_CREATE_SHORTCUT -> {
                updateState {
                    it.copy(
                        pickMode = PickMode.SHORTCUT,
                        launchedForExternalAction = true,
                        screen = ContactsScreen.Home,
                        activeEditorDraft = null,
                        isSelectionMode = false,
                        selectedContactIds = emptySet(),
                    )
                }
            }

            "com.android.contacts.action.LIST_STARRED" -> {
                updateState {
                    it.copy(
                        pickMode = PickMode.NONE,
                        starredOnlyFilter = true,
                        phonesOnlyFilter = false,
                        screen = ContactsScreen.Home,
                    )
                }
            }

            "com.android.contacts.action.LIST_CONTACTS_WITH_PHONES" -> {
                updateState {
                    it.copy(
                        pickMode = PickMode.NONE,
                        starredOnlyFilter = false,
                        phonesOnlyFilter = true,
                        screen = ContactsScreen.Home,
                    )
                }
            }

            "com.android.contacts.action.LIST_DEFAULT",
            "com.android.contacts.action.LIST_CONTACTS",
            "com.android.contacts.action.LIST_ALL_CONTACTS",
            "com.android.contacts.action.LIST_FREQUENT",
            "com.android.contacts.action.LIST_STREQUENT",
            -> {
                updateState {
                    it.copy(
                        pickMode = PickMode.NONE,
                        starredOnlyFilter = false,
                        phonesOnlyFilter = false,
                        screen = ContactsScreen.Home,
                    )
                }
            }
        }
    }

    private fun detectPickMode(intent: Intent): PickMode {
        if (intent.action == Intent.ACTION_ATTACH_DATA) return PickMode.ATTACH_PHOTO
        if (intent.action == Intent.ACTION_CREATE_SHORTCUT) return PickMode.SHORTCUT
        val type = (intent.type ?: runCatching { intent.resolveType(appContext) }.getOrNull()).orEmpty()
        val dataStr = intent.dataString.orEmpty()
        return when {
            type.contains("phone", ignoreCase = true) || dataStr.contains("phones") -> PickMode.PHONE
            type.contains("email", ignoreCase = true) || dataStr.contains("emails") -> PickMode.EMAIL
            type.contains("postal", ignoreCase = true) -> PickMode.POSTAL
            intent.action == Intent.ACTION_PICK || intent.action == Intent.ACTION_GET_CONTENT -> PickMode.CONTACT
            else -> PickMode.NONE
        }
    }

    private fun extractInsertDraft(intent: Intent): ContactDraft {
        val rawName = intent.getStringExtra(ContactsContract.Intents.Insert.NAME)?.trim().orEmpty()
        val phones = mutableListOf<PhoneEntry>()

        fun addPhone(extraKey: String, typeKey: String) {
            val num = intent.getStringExtra(extraKey)?.trim().orEmpty()
            if (num.isNotEmpty()) {
                val intType = intent.getIntExtra(typeKey, -1)
                val type = if (intType > 0) {
                    intType
                } else {
                    when (intent.getStringExtra(typeKey)?.lowercase()) {
                        "home" -> Phone.TYPE_HOME
                        "work" -> Phone.TYPE_WORK
                        "main" -> Phone.TYPE_MAIN
                        "other" -> Phone.TYPE_OTHER
                        else -> Phone.TYPE_MOBILE
                    }
                }
                phones.add(PhoneEntry(number = num, type = type))
            }
        }
        addPhone(ContactsContract.Intents.Insert.PHONE, ContactsContract.Intents.Insert.PHONE_TYPE)
        addPhone(ContactsContract.Intents.Insert.SECONDARY_PHONE, ContactsContract.Intents.Insert.SECONDARY_PHONE_TYPE)
        addPhone(ContactsContract.Intents.Insert.TERTIARY_PHONE, ContactsContract.Intents.Insert.TERTIARY_PHONE_TYPE)

        val emails = mutableListOf<EmailEntry>()
        fun addEmail(extraKey: String, typeKey: String) {
            val addr = intent.getStringExtra(extraKey)?.trim().orEmpty()
            if (addr.isNotEmpty()) {
                val intType = intent.getIntExtra(typeKey, -1)
                val type = if (intType > 0) {
                    intType
                } else {
                    when (intent.getStringExtra(typeKey)?.lowercase()) {
                        "work" -> Email.TYPE_WORK
                        "other" -> Email.TYPE_OTHER
                        else -> Email.TYPE_HOME
                    }
                }
                emails.add(EmailEntry(address = addr, type = type))
            }
        }
        addEmail(ContactsContract.Intents.Insert.EMAIL, ContactsContract.Intents.Insert.EMAIL_TYPE)
        addEmail(ContactsContract.Intents.Insert.SECONDARY_EMAIL, ContactsContract.Intents.Insert.SECONDARY_EMAIL_TYPE)
        addEmail(ContactsContract.Intents.Insert.TERTIARY_EMAIL, ContactsContract.Intents.Insert.TERTIARY_EMAIL_TYPE)

        val addresses = mutableListOf<AddressEntry>()
        val postal = intent.getStringExtra(ContactsContract.Intents.Insert.POSTAL)?.trim().orEmpty()
        if (postal.isNotEmpty()) {
            val postalType = intent.getIntExtra(
                ContactsContract.Intents.Insert.POSTAL_TYPE,
                StructuredPostal.TYPE_HOME,
            )
            addresses.add(AddressEntry(formattedAddress = postal, type = postalType))
        }

        // Also parse optional ContactsContract.Intents.Insert.DATA ContentValues list
        val extraData: ArrayList<ContentValues>? = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(
                    ContactsContract.Intents.Insert.DATA,
                    ContentValues::class.java,
                )
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra(ContactsContract.Intents.Insert.DATA)
            }
        }.getOrNull()
        extraData?.forEach { cv ->
            when (cv.getAsString(ContactsContract.Data.MIMETYPE)) {
                Phone.CONTENT_ITEM_TYPE -> {
                    val num = cv.getAsString(Phone.NUMBER)?.trim().orEmpty()
                    if (num.isNotEmpty() && phones.none { it.number == num }) {
                        phones.add(PhoneEntry(number = num, type = cv.getAsInteger(Phone.TYPE) ?: Phone.TYPE_MOBILE))
                    }
                }
                Email.CONTENT_ITEM_TYPE -> {
                    val addr = cv.getAsString(Email.ADDRESS)?.trim().orEmpty()
                    if (addr.isNotEmpty() && emails.none { it.address.equals(addr, ignoreCase = true) }) {
                        emails.add(EmailEntry(address = addr, type = cv.getAsInteger(Email.TYPE) ?: Email.TYPE_HOME))
                    }
                }
                StructuredPostal.CONTENT_ITEM_TYPE -> {
                    val formatted = cv.getAsString(StructuredPostal.FORMATTED_ADDRESS)?.trim().orEmpty()
                    if (formatted.isNotEmpty()) {
                        addresses.add(
                            AddressEntry(
                                formattedAddress = formatted,
                                type = cv.getAsInteger(StructuredPostal.TYPE) ?: StructuredPostal.TYPE_HOME,
                            ),
                        )
                    }
                }
            }
        }

        if (phones.isEmpty()) phones.add(PhoneEntry(number = ""))
        if (emails.isEmpty()) emails.add(EmailEntry(address = ""))

        val company = intent.getStringExtra(ContactsContract.Intents.Insert.COMPANY)?.trim().orEmpty()
        val jobTitle = intent.getStringExtra(ContactsContract.Intents.Insert.JOB_TITLE)?.trim().orEmpty()
        val notes = intent.getStringExtra(ContactsContract.Intents.Insert.NOTES)?.trim().orEmpty()

        val (parsedFamily, parsedGiven) = splitChineseFullName(rawName)
        return ContactDraft(
            familyName = parsedFamily,
            givenName = parsedGiven,
            phones = phones,
            emails = emails,
            addresses = addresses,
            company = company,
            title = jobTitle,
            notes = notes,
        )
    }

    private fun startObservingContacts() {
        observerJob?.cancel()
        observerJob = scope.launch {
            repository.observeContactsChanges().collect {
                reloadDebounceJob?.cancel()
                reloadDebounceJob = scope.launch {
                    delay(250)
                    refreshAll(silent = true)
                }
            }
        }
    }

    fun refreshAll(silent: Boolean = false, isPullToRefresh: Boolean = false) {
        if (!_uiState.value.hasPermissions) return
        refreshJob?.cancel()
        refreshJob = scope.launch {
            if (isPullToRefresh) {
                updateState { it.copy(isRefreshing = true) }
            } else if (!silent) {
                updateState { it.copy(isLoading = true) }
            }
            val prevContactsById = _uiState.value.contacts.associateBy { it.id }
            val prevProfilePhoto = _uiState.value.myProfile?.photoThumbUri
            val contacts = repository.loadContacts()
            val myProfile = repository.loadMyProfile()
            val accounts = repository.loadAccounts()
            val groups = repository.loadGroups()
            val duplicates = computeDuplicateClusters(contacts)

            // Selectively invalidate only contacts whose photo URI actually changed (prevents avatar flicker)
            for (c in contacts) {
                val prev = prevContactsById[c.id]
                if (prev != null && (prev.photoThumbUri != c.photoThumbUri || prev.photoUri != c.photoUri)) {
                    PhotoCache.invalidate(c.id)
                }
            }
            if (prevProfilePhoto != myProfile?.photoThumbUri) {
                PhotoCache.invalidateUri(prevProfilePhoto)
                PhotoCache.invalidateUri(myProfile?.photoThumbUri)
            }

            updateState { state ->
                val validIds = contacts.map { it.id }.toSet()
                state.copy(
                    isLoading = false,
                    isRefreshing = false,
                    contacts = contacts,
                    myProfile = myProfile,
                    duplicateClusters = duplicates,
                    accounts = accounts,
                    groups = groups,
                    selectedContactIds = state.selectedContactIds.intersect(validIds),
                )
            }
            // Refresh active detail if currently viewing one
            val currentScreen = _uiState.value.screen
            if (currentScreen is ContactsScreen.Detail) {
                val updated = repository.loadContactDetail(
                    contactId = currentScreen.contactId,
                    lookupKey = currentScreen.lookupKey,
                    cachedGroups = groups,
                )
                val blocked = updated?.let { repository.checkContactBlockedState(it.phones.map { p -> p.number }) }
                if (_uiState.value.screen == currentScreen) {
                    updateState {
                        it.copy(
                            activeDetail = updated,
                            activeDetailBlocked = blocked,
                            isDetailLoading = false,
                        )
                    }
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        updateState { it.copy(searchQuery = query) }
    }

    fun setAccountFilter(filter: AccountFilter) {
        updateState { it.copy(accountFilter = filter, starredOnlyFilter = false, phonesOnlyFilter = false) }
    }

    fun toggleStarredFilter() {
        updateState { it.copy(starredOnlyFilter = !it.starredOnlyFilter) }
    }

    fun clearStarredFilter() {
        updateState { it.copy(starredOnlyFilter = false) }
    }

    fun clearPhonesOnlyFilter() {
        updateState { it.copy(phonesOnlyFilter = false) }
    }

    fun clearAllFilters() {
        updateState {
            it.copy(
                accountFilter = AccountFilter.All,
                starredOnlyFilter = false,
                phonesOnlyFilter = false,
            )
        }
    }

    fun onInsertOrEditCreateNew() {
        val draft = _uiState.value.pendingInsertOrEditDraft ?: return
        pendingAddToExistingDraft = null
        updateState {
            it.copy(
                pendingInsertOrEditDraft = null,
                finishOnSaveCompleted = pendingInsertOrEditFinishOnSave,
                activeEditorDraft = draft,
                screen = ContactsScreen.Editor(
                    initialDraft = draft,
                    returnToDetailId = null,
                ),
            )
        }
    }

    fun onInsertOrEditAddToExisting() {
        val draft = _uiState.value.pendingInsertOrEditDraft ?: return
        pendingAddToExistingDraft = draft
        updateState {
            it.copy(
                pendingInsertOrEditDraft = null,
                pickMode = PickMode.ADD_TO_EXISTING,
                screen = ContactsScreen.Home,
            )
        }
    }

    fun dismissInsertOrEdit() {
        val external = _uiState.value.launchedForExternalAction
        pendingAddToExistingDraft = null
        updateState { it.copy(pendingInsertOrEditDraft = null) }
        if (external) {
            _effects.tryEmit(ContactsEffect.FinishActivity)
        }
    }

    fun toggleSelectionMode(initialContactId: Long) {
        if (_uiState.value.pickMode != PickMode.NONE) return
        updateState { state ->
            state.copy(
                isSelectionMode = true,
                selectedContactIds = state.selectedContactIds + initialContactId,
            )
        }
    }

    fun toggleContactSelection(contactId: Long) {
        updateState { state ->
            val next = if (contactId in state.selectedContactIds) {
                state.selectedContactIds - contactId
            } else {
                state.selectedContactIds + contactId
            }
            state.copy(
                selectedContactIds = next,
                isSelectionMode = next.isNotEmpty(),
            )
        }
    }

    fun selectAllFiltered() {
        updateState { state ->
            val allIds = state.filteredContacts.map { it.id }.toSet()
            state.copy(
                isSelectionMode = allIds.isNotEmpty(),
                selectedContactIds = allIds,
            )
        }
    }

    fun clearSelection() {
        updateState { it.copy(isSelectionMode = false, selectedContactIds = emptySet()) }
    }

    fun onContactClicked(contact: ContactSummary) {
        val state = _uiState.value
        if (state.isSelectionMode) {
            toggleContactSelection(contact.id)
            return
        }
        when (state.pickMode) {
            PickMode.NONE -> openDetail(contact.id, contact.lookupKey)
            PickMode.CONTACT -> {
                val uri = repository.buildContactUri(contact.id, contact.lookupKey)
                _effects.tryEmit(ContactsEffect.FinishWithPickResult(uri))
            }
            PickMode.PHONE -> {
                scope.launch {
                    val detail = repository.loadContactDetail(
                        contactId = contact.id,
                        lookupKey = contact.lookupKey,
                        cachedGroups = _uiState.value.groups,
                    )
                    val phones = detail?.phones?.filter { it.dataId != null }.orEmpty()
                    when {
                        phones.isEmpty() -> emitMessage(appContext.getString(R.string.no_phone_for_contact))
                        phones.size == 1 -> {
                            val uri = repository.buildPhoneUri(phones.first().dataId!!)
                            _effects.tryEmit(ContactsEffect.FinishWithPickResult(uri))
                        }
                        else -> updateState { it.copy(pickDisambiguationContact = detail) }
                    }
                }
            }
            PickMode.EMAIL -> {
                scope.launch {
                    val detail = repository.loadContactDetail(
                        contactId = contact.id,
                        lookupKey = contact.lookupKey,
                        cachedGroups = _uiState.value.groups,
                    )
                    val emails = detail?.emails?.filter { it.dataId != null }.orEmpty()
                    when {
                        emails.isEmpty() -> emitMessage(appContext.getString(R.string.no_email_for_contact))
                        emails.size == 1 -> {
                            val uri = repository.buildEmailUri(emails.first().dataId!!)
                            _effects.tryEmit(ContactsEffect.FinishWithPickResult(uri))
                        }
                        else -> updateState { it.copy(pickDisambiguationContact = detail) }
                    }
                }
            }
            PickMode.POSTAL -> {
                scope.launch {
                    val detail = repository.loadContactDetail(
                        contactId = contact.id,
                        lookupKey = contact.lookupKey,
                        cachedGroups = _uiState.value.groups,
                    )
                    val addrs = detail?.addresses?.filter { it.dataId != null }.orEmpty()
                    when {
                        addrs.isEmpty() -> emitMessage(appContext.getString(R.string.no_address_for_contact))
                        addrs.size == 1 -> {
                            val uri = repository.buildPostalUri(addrs.first().dataId!!)
                            _effects.tryEmit(ContactsEffect.FinishWithPickResult(uri))
                        }
                        else -> updateState { it.copy(pickDisambiguationContact = detail) }
                    }
                }
            }
            PickMode.ATTACH_PHOTO -> {
                val photoUri = pendingAttachPhotoUri ?: return
                scope.launch {
                    val detail = repository.loadContactDetail(
                        contactId = contact.id,
                        lookupKey = contact.lookupKey,
                        cachedGroups = _uiState.value.groups,
                    )
                    val bytes = PhotoCache.compressUriForContactPhoto(appContext, photoUri)
                    if (detail != null && bytes != null) {
                        pendingAttachPhotoUri = null
                        val updatedDraft = detail.toDraft().copy(
                            photoBytes = bytes,
                            photoChanged = true,
                        )
                        updateState {
                            it.copy(
                                pickMode = PickMode.NONE,
                                finishOnSaveCompleted = true,
                                activeDetail = detail,
                                activeEditorDraft = updatedDraft,
                                screen = ContactsScreen.Editor(
                                    initialDraft = updatedDraft,
                                    returnToDetailId = detail.id,
                                ),
                            )
                        }
                    } else {
                        emitMessage(appContext.getString(R.string.photo_load_failed))
                    }
                }
            }
            PickMode.SHORTCUT -> {
                val uri = repository.buildContactUri(contact.id, contact.lookupKey)
                val label = contact.displayName.ifBlank {
                    contact.primaryPhone ?: appContext.getString(R.string.app_name)
                }
                _effects.tryEmit(ContactsEffect.FinishWithShortcutResult(uri, label))
            }
            PickMode.ADD_TO_EXISTING -> {
                val incoming = pendingAddToExistingDraft ?: return
                scope.launch {
                    val detail = repository.loadContactDetail(
                        contactId = contact.id,
                        lookupKey = contact.lookupKey,
                        cachedGroups = _uiState.value.groups,
                    )
                    if (detail == null) {
                        emitMessage(appContext.getString(R.string.contact_not_found))
                        return@launch
                    }
                    val baseDraft = detail.toDraft()
                    val mergedPhones = baseDraft.phones.filter { it.number.isNotBlank() }.toMutableList()
                    val seenPhoneKeys = mergedPhones.mapNotNull { normalizePhoneMatchKey(it.number) }.toMutableSet()
                    val seenRawPhones = mergedPhones.map { it.number.filter(Char::isDigit) }.toMutableSet()
                    for (p in incoming.phones) {
                        if (p.number.isBlank()) continue
                        val key = normalizePhoneMatchKey(p.number)
                        val rawDigits = p.number.filter(Char::isDigit)
                        val isNew = if (key != null) seenPhoneKeys.add(key) else seenRawPhones.add(rawDigits)
                        if (isNew) {
                            mergedPhones.add(p.copy(dataId = null, rawContactId = null, isSuperPrimary = false))
                        }
                    }
                    if (mergedPhones.isEmpty()) mergedPhones.add(PhoneEntry(number = ""))

                    val mergedEmails = baseDraft.emails.filter { it.address.isNotBlank() }.toMutableList()
                    val seenEmails = mergedEmails.map { it.address.trim().lowercase() }.toMutableSet()
                    for (e in incoming.emails) {
                        if (e.address.isNotBlank() && seenEmails.add(e.address.trim().lowercase())) {
                            mergedEmails.add(e.copy(dataId = null, rawContactId = null, isSuperPrimary = false))
                        }
                    }
                    if (mergedEmails.isEmpty()) mergedEmails.add(EmailEntry(address = ""))

                    val mergedAddrs = baseDraft.addresses.filter { it.formattedAddress.isNotBlank() }.toMutableList()
                    val seenAddrs = mergedAddrs.map { it.formattedAddress.trim().lowercase() }.toMutableSet()
                    for (a in incoming.addresses) {
                        if (a.formattedAddress.isNotBlank() && seenAddrs.add(a.formattedAddress.trim().lowercase())) {
                            mergedAddrs.add(a.copy(dataId = null, rawContactId = null))
                        }
                    }

                    val mergedNotes = when {
                        incoming.notes.isBlank() -> baseDraft.notes
                        baseDraft.notes.isBlank() -> incoming.notes
                        baseDraft.notes.contains(incoming.notes) -> baseDraft.notes
                        else -> "${baseDraft.notes}\n${incoming.notes}"
                    }

                    val mergedDraft = baseDraft.copy(
                        familyName = baseDraft.familyName.ifBlank { incoming.familyName },
                        givenName = baseDraft.givenName.ifBlank { incoming.givenName },
                        phones = mergedPhones,
                        emails = mergedEmails,
                        addresses = mergedAddrs,
                        company = baseDraft.company.ifBlank { incoming.company },
                        title = baseDraft.title.ifBlank { incoming.title },
                        notes = mergedNotes,
                    )
                    pendingAddToExistingDraft = null
                    updateState {
                        it.copy(
                            pickMode = PickMode.NONE,
                            finishOnSaveCompleted = pendingInsertOrEditFinishOnSave,
                            activeDetail = detail,
                            activeEditorDraft = mergedDraft,
                            screen = ContactsScreen.Editor(
                                initialDraft = baseDraft,
                                returnToDetailId = null,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun onPickDisambiguationSelected(dataId: Long) {
        val mode = _uiState.value.pickMode
        updateState { it.copy(pickDisambiguationContact = null) }
        val uri = when (mode) {
            PickMode.PHONE -> repository.buildPhoneUri(dataId)
            PickMode.EMAIL -> repository.buildEmailUri(dataId)
            PickMode.POSTAL -> repository.buildPostalUri(dataId)
            else -> repository.buildDataUri(dataId)
        }
        _effects.tryEmit(ContactsEffect.FinishWithPickResult(uri))
    }

    fun dismissPickDisambiguation() {
        updateState { it.copy(pickDisambiguationContact = null) }
    }

    fun openDetail(contactId: Long, lookupKey: String? = null) {
        val targetScreen = ContactsScreen.Detail(contactId, lookupKey)
        updateState { state ->
            state.copy(
                screen = targetScreen,
                activeDetail = if (state.activeDetail?.id == contactId) state.activeDetail else null,
                activeDetailBlocked = if (state.activeDetail?.id == contactId) state.activeDetailBlocked else null,
                activeEditorDraft = null,
                isDetailLoading = true,
            )
        }
        loadDetailJob?.cancel()
        loadDetailJob = scope.launch {
            val detail = repository.loadContactDetail(
                contactId = contactId,
                lookupKey = lookupKey,
                cachedGroups = _uiState.value.groups.ifEmpty { null },
            )
            val blocked = detail?.let { repository.checkContactBlockedState(it.phones.map { p -> p.number }) }
            updateState { state ->
                if (state.screen != targetScreen) {
                    state
                } else if (detail == null) {
                    state.copy(
                        screen = ContactsScreen.Home,
                        activeDetail = null,
                        activeDetailBlocked = null,
                        isDetailLoading = false,
                    )
                } else {
                    state.copy(
                        activeDetail = detail,
                        activeDetailBlocked = blocked,
                        isDetailLoading = false,
                    )
                }
            }
        }
    }

    fun openCreateContact() {
        val state = _uiState.value
        val filter = state.accountFilter
        val matchedGroup = (filter as? AccountFilter.Group)?.let { gf ->
            state.groups.firstOrNull { it.id == gf.groupId }
        }
        val initialAccName = (filter as? AccountFilter.Account)?.name ?: matchedGroup?.accountName
        val initialAccType = (filter as? AccountFilter.Account)?.type ?: matchedGroup?.accountType
        val initialGroups = if (filter is AccountFilter.Group) setOf(filter.groupId) else emptySet()
        val draft = ContactDraft(
            accountName = initialAccName,
            accountType = initialAccType,
            selectedGroupIds = initialGroups,
        )
        updateState {
            it.copy(
                activeEditorDraft = draft,
                screen = ContactsScreen.Editor(
                    initialDraft = draft,
                    returnToDetailId = null,
                ),
            )
        }
    }

    fun openEditContact(detail: ContactDetail) {
        val draft = detail.toDraft()
        updateState {
            it.copy(
                activeEditorDraft = draft,
                screen = ContactsScreen.Editor(
                    initialDraft = draft,
                    returnToDetailId = detail.id,
                ),
            )
        }
    }

    fun updateEditorDraft(draft: ContactDraft) {
        updateState { it.copy(activeEditorDraft = draft) }
    }

    fun navigateBack(): Boolean {
        val state = _uiState.value
        return when (val current = state.screen) {
            is ContactsScreen.Editor -> {
                if (current.returnToDetailId != null) {
                    openDetail(current.returnToDetailId, state.activeDetail?.lookupKey)
                    true
                } else if (state.launchedForExternalAction) {
                    updateState { it.copy(activeEditorDraft = null) }
                    _effects.tryEmit(ContactsEffect.FinishActivity)
                    true
                } else {
                    updateState { it.copy(screen = ContactsScreen.Home, activeEditorDraft = null) }
                    true
                }
            }
            is ContactsScreen.Detail -> {
                if (state.launchedForExternalAction) {
                    _effects.tryEmit(ContactsEffect.FinishActivity)
                    true
                } else {
                    updateState { it.copy(screen = ContactsScreen.Home, activeDetail = null, activeDetailBlocked = null) }
                    true
                }
            }
            ContactsScreen.Home -> {
                if (state.isSelectionMode) {
                    clearSelection()
                    true
                } else if (state.searchQuery.isNotEmpty()) {
                    updateSearchQuery("")
                    true
                } else {
                    false
                }
            }
        }
    }

    fun saveContact(draft: ContactDraft) {
        if (_uiState.value.isSaving) return
        if (!draft.hasContent) {
            emitMessage(appContext.getString(R.string.editor_empty_warning))
            return
        }
        val shouldFinishOnSave = _uiState.value.finishOnSaveCompleted
        updateState { it.copy(isSaving = true) }
        scope.launch {
            val result = repository.saveContact(draft)
            updateState { it.copy(isSaving = false) }
            result.onSuccess { savedId ->
                emitMessage(appContext.getString(R.string.contact_saved))
                updateState { it.copy(activeEditorDraft = null) }
                refreshAll(silent = true)
                if (shouldFinishOnSave && savedId > 0L) {
                    val savedDetail = repository.loadContactDetail(savedId)
                    val uri = repository.buildContactUri(savedId, savedDetail?.lookupKey.orEmpty())
                    _effects.tryEmit(ContactsEffect.FinishWithSaveResult(uri))
                } else if (savedId > 0L) {
                    openDetail(savedId, null)
                } else {
                    updateState { it.copy(screen = ContactsScreen.Home) }
                }
            }.onFailure {
                emitMessage(appContext.getString(R.string.contact_save_failed))
            }
        }
    }

    fun toggleStarred(contactId: Long, currentStarred: Boolean) {
        val next = !currentStarred
        // Optimistic UI update
        updateState { state ->
            state.copy(
                contacts = state.contacts.map {
                    if (it.id == contactId) it.copy(starred = next) else it
                },
                activeDetail = state.activeDetail?.let { d ->
                    if (d.id == contactId) d.copy(starred = next) else d
                },
            )
        }
        scope.launch {
            val ok = repository.setStarred(contactId, next)
            if (!ok) {
                refreshAll(silent = true)
            }
        }
    }

    fun toggleStarredSelected() {
        val state = _uiState.value
        val ids = state.selectedContactIds
        if (ids.isEmpty()) return
        val selectedContacts = state.contacts.filter { it.id in ids }
        val targetStarred = !selectedContacts.all { it.starred }
        updateState { cur ->
            cur.copy(
                contacts = cur.contacts.map { c ->
                    if (c.id in ids) c.copy(starred = targetStarred) else c
                },
            )
        }
        scope.launch {
            var allOk = true
            for (cid in ids) {
                if (!repository.setStarred(cid, targetStarred)) {
                    allOk = false
                }
            }
            if (!allOk) {
                refreshAll(silent = true)
            }
        }
    }

    fun shareSelectedContactsAsVCard() {
        val ids = _uiState.value.selectedContactIds
        if (ids.isEmpty()) {
            emitMessage(appContext.getString(R.string.vcard_nothing_to_export))
            return
        }
        if (_uiState.value.isBusyVCard) return
        clearSelection()
        updateState { it.copy(isBusyVCard = true) }
        scope.launch {
            val cachedGroups = _uiState.value.groups
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val file = VCardHelper.createVCardCacheFile(appContext, "selected_contacts")
                    var written = 0
                    file.bufferedWriter(Charsets.UTF_8).use { writer ->
                        for (id in ids) {
                            val detail = repository.loadContactDetail(
                                id,
                                cachedGroups = cachedGroups,
                                includeRingtoneTitle = false,
                            ) ?: continue
                            VCardHelper.writeVCard(writer, detail)
                            written++
                        }
                    }
                    if (written == 0) {
                        file.delete()
                        null
                    } else {
                        VCardHelper.getUriForCacheFile(appContext, file)
                    }
                }.getOrNull()
            }
            updateState { it.copy(isBusyVCard = false) }
            if (uri != null) {
                _effects.tryEmit(
                    ContactsEffect.ShareVCard(
                        uri = uri,
                        subject = appContext.getString(R.string.app_name),
                    ),
                )
            } else {
                emitMessage(appContext.getString(R.string.vcard_export_failed))
            }
        }
    }

    fun deleteSingleContact(contactId: Long) {
        scope.launch {
            val cachedGroups = _uiState.value.groups.ifEmpty { null }
            val snapshot = _uiState.value.activeDetail?.takeIf { it.id == contactId }
                ?: repository.loadContactDetail(contactId, cachedGroups = cachedGroups)
            val deleted = repository.deleteContacts(setOf(contactId))
            if (deleted > 0) {
                if (_uiState.value.launchedForExternalAction) {
                    lastDeletedSnapshots = emptyList()
                    emitMessage(appContext.getString(R.string.contact_deleted))
                    _effects.tryEmit(ContactsEffect.FinishActivity)
                } else {
                    updateState {
                        it.copy(
                            screen = ContactsScreen.Home,
                            activeDetail = null,
                            activeDetailBlocked = null,
                        )
                    }
                    refreshAll(silent = true)
                    if (snapshot != null) {
                        lastDeletedSnapshots = listOf(snapshot)
                        val label = snapshot.displayName.ifBlank {
                            snapshot.primaryPhone?.number
                                ?: snapshot.primaryEmail?.address
                                ?: appContext.getString(R.string.unnamed_contact)
                        }
                        _effects.tryEmit(
                            ContactsEffect.ShowUndoDelete(
                                message = appContext.getString(R.string.contact_deleted_named, label),
                                actionLabel = appContext.getString(R.string.action_undo),
                            ),
                        )
                    } else {
                        lastDeletedSnapshots = emptyList()
                        emitMessage(appContext.getString(R.string.contact_deleted))
                    }
                }
            } else {
                emitMessage(appContext.getString(R.string.contact_delete_failed))
                refreshAll(silent = true)
            }
        }
    }

    fun deleteSelectedContacts() {
        val ids = _uiState.value.selectedContactIds
        if (ids.isEmpty()) return
        scope.launch {
            val cachedGroups = _uiState.value.groups.ifEmpty { null }
            val snapshots = if (ids.size <= 20) {
                withContext(Dispatchers.IO) {
                    ids.mapNotNull { cid ->
                        repository.loadContactDetail(cid, cachedGroups = cachedGroups)
                    }
                }
            } else {
                emptyList()
            }
            val deleted = repository.deleteContacts(ids)
            clearSelection()
            if (deleted > 0) {
                refreshAll(silent = true)
                if (snapshots.isNotEmpty()) {
                    lastDeletedSnapshots = snapshots
                    val msg = if (snapshots.size == 1) {
                        val single = snapshots.first()
                        val label = single.displayName.ifBlank {
                            single.primaryPhone?.number
                                ?: single.primaryEmail?.address
                                ?: appContext.getString(R.string.unnamed_contact)
                        }
                        appContext.getString(R.string.contact_deleted_named, label)
                    } else {
                        appContext.getString(R.string.contacts_deleted, deleted)
                    }
                    _effects.tryEmit(
                        ContactsEffect.ShowUndoDelete(
                            message = msg,
                            actionLabel = appContext.getString(R.string.action_undo),
                        ),
                    )
                } else {
                    lastDeletedSnapshots = emptyList()
                    emitMessage(appContext.getString(R.string.contacts_deleted, deleted))
                }
            } else {
                emitMessage(appContext.getString(R.string.contact_delete_failed))
            }
        }
    }

    fun clearLastDeletedSnapshots() {
        lastDeletedSnapshots = emptyList()
    }

    fun undoLastDelete() {
        val snapshots = lastDeletedSnapshots
        if (snapshots.isEmpty()) return
        lastDeletedSnapshots = emptyList()
        scope.launch {
            var restored = 0
            for (detail in snapshots) {
                val baseDraft = detail.toDraft()
                val (fallbackFamily, fallbackGiven) = if (
                    baseDraft.familyName.isBlank() &&
                    baseDraft.givenName.isBlank() &&
                    detail.displayName.isNotBlank()
                ) {
                    splitChineseFullName(detail.displayName)
                } else {
                    baseDraft.familyName to baseDraft.givenName
                }
                val restoreDraft = baseDraft.copy(
                    contactId = null,
                    rawContactId = null,
                    familyName = fallbackFamily,
                    givenName = fallbackGiven,
                    phones = detail.phones
                        .map { it.copy(dataId = null, rawContactId = null) }
                        .ifEmpty { listOf(PhoneEntry(number = "")) },
                    emails = detail.emails
                        .map { it.copy(dataId = null, rawContactId = null) }
                        .ifEmpty { listOf(EmailEntry(address = "")) },
                    addresses = detail.addresses.map { it.copy(dataId = null, rawContactId = null) },
                    photoBytes = detail.photoBytes,
                    photoChanged = detail.photoBytes != null && detail.photoBytes.isNotEmpty(),
                )
                if (!restoreDraft.hasContent) continue
                val result = repository.saveContact(restoreDraft)
                val newId = result.getOrNull() ?: -1L
                if (newId > 0L) {
                    if (detail.starred) {
                        repository.setStarred(newId, true)
                    }
                    if (!detail.customRingtone.isNullOrBlank()) {
                        repository.setCustomRingtone(newId, detail.customRingtone)
                    }
                    restored++
                }
            }
            refreshAll(silent = true)
            if (restored == 1) {
                emitMessage(appContext.getString(R.string.contact_restored))
            } else if (restored > 1) {
                emitMessage(appContext.getString(R.string.contacts_restored, restored))
            }
        }
    }

    fun updateCustomRingtone(contactId: Long, ringtoneUri: String?) {
        scope.launch {
            val ok = repository.setCustomRingtone(contactId, ringtoneUri)
            if (ok) {
                val resolvedTitle = withContext(Dispatchers.IO) {
                    repository.resolveRingtoneTitle(ringtoneUri)
                }
                updateState { state ->
                    state.copy(
                        activeDetail = state.activeDetail?.let { d ->
                            if (d.id == contactId) {
                                d.copy(
                                    customRingtone = ringtoneUri?.takeIf { it.isNotBlank() },
                                    customRingtoneTitle = resolvedTitle,
                                )
                            } else {
                                d
                            }
                        },
                    )
                }
                emitMessage(
                    appContext.getString(
                        if (ringtoneUri.isNullOrBlank()) R.string.ringtone_reset_default else R.string.ringtone_updated,
                    ),
                )
            } else {
                emitMessage(appContext.getString(R.string.ringtone_update_failed))
            }
        }
    }

    fun toggleBlockContact(detail: ContactDetail) {
        val numbers = detail.phones.map { it.number }.filter { it.isNotBlank() }
        if (numbers.isEmpty()) return
        val targetBlock = _uiState.value.activeDetailBlocked != true
        scope.launch {
            when (val res = repository.setContactBlocked(numbers, targetBlock)) {
                is BlockToggleResult.Success -> {
                    updateState { state ->
                        if (state.activeDetail?.id == detail.id) {
                            state.copy(activeDetailBlocked = res.blocked)
                        } else {
                            state
                        }
                    }
                    emitMessage(
                        appContext.getString(
                            if (res.blocked) R.string.contact_blocked else R.string.contact_unblocked,
                        ),
                    )
                }
                BlockToggleResult.NeedsSystemManager -> {
                    emitMessage(appContext.getString(R.string.block_open_system_manager))
                    _effects.tryEmit(ContactsEffect.OpenBlockedNumbersManager)
                }
                BlockToggleResult.Failed -> {
                    emitMessage(appContext.getString(R.string.block_action_failed))
                }
            }
        }
    }

    fun shareQrBitmap(bitmap: Bitmap, displayName: String) {
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    VCardHelper.writeQrBitmapToCacheUri(appContext, displayName, bitmap)
                }.getOrNull()
            }
            if (uri != null) {
                _effects.tryEmit(
                    ContactsEffect.ShareImage(
                        uri = uri,
                        subject = displayName.ifBlank { appContext.getString(R.string.action_qr_card) },
                    ),
                )
            } else {
                emitMessage(appContext.getString(R.string.qr_generate_failed))
            }
        }
    }

    fun createGroup(
        title: String,
        accountName: String? = null,
        accountType: String? = null,
        useFilterAccountIfUnset: Boolean = true,
        onCreated: ((Long) -> Unit)? = null,
    ) {
        val filter = _uiState.value.accountFilter
        val resolvedAccName = if (useFilterAccountIfUnset && accountName == null && accountType == null) {
            (filter as? AccountFilter.Account)?.name
        } else {
            accountName
        }
        val resolvedAccType = if (useFilterAccountIfUnset && accountName == null && accountType == null) {
            (filter as? AccountFilter.Account)?.type
        } else {
            accountType
        }
        scope.launch {
            val id = repository.createGroup(title, resolvedAccName, resolvedAccType)
            if (id != null) {
                emitMessage(appContext.getString(R.string.label_created, title.trim()))
                refreshAll(silent = true)
                onCreated?.invoke(id)
            }
        }
    }

    fun deleteGroup(groupId: Long) {
        scope.launch {
            val ok = repository.deleteGroup(groupId)
            if (ok) {
                if ((_uiState.value.accountFilter as? AccountFilter.Group)?.groupId == groupId) {
                    setAccountFilter(AccountFilter.All)
                }
                emitMessage(appContext.getString(R.string.label_deleted))
                refreshAll(silent = true)
            }
        }
    }

    fun shareContactAsVCard(detail: ContactDetail) {
        if (_uiState.value.isBusyVCard) return
        updateState { it.copy(isBusyVCard = true) }
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val vcf = VCardHelper.toVCard(detail)
                    val baseName = detail.displayName.ifBlank { "contact_${detail.id}" }
                    VCardHelper.writeVCardToCacheUri(appContext, baseName, vcf)
                }.getOrNull()
            }
            updateState { it.copy(isBusyVCard = false) }
            if (uri != null) {
                _effects.tryEmit(
                    ContactsEffect.ShareVCard(
                        uri = uri,
                        subject = detail.displayName.ifBlank { appContext.getString(R.string.app_name) },
                    ),
                )
            } else {
                emitMessage(appContext.getString(R.string.vcard_export_failed))
            }
        }
    }

    fun shareAllContactsAsVCard() {
        val ids = _uiState.value.contacts.map { it.id }.toSet()
        if (ids.isEmpty()) {
            emitMessage(appContext.getString(R.string.vcard_nothing_to_export))
            return
        }
        if (_uiState.value.isBusyVCard) return
        updateState { it.copy(isBusyVCard = true) }
        scope.launch {
            val cachedGroups = _uiState.value.groups
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val file = VCardHelper.createVCardCacheFile(appContext, "avium_contacts")
                    var written = 0
                    file.bufferedWriter(Charsets.UTF_8).use { writer ->
                        for (id in ids) {
                            val detail = repository.loadContactDetail(
                                id,
                                cachedGroups = cachedGroups,
                                includeRingtoneTitle = false,
                            ) ?: continue
                            VCardHelper.writeVCard(writer, detail)
                            written++
                        }
                    }
                    if (written == 0) {
                        file.delete()
                        null
                    } else {
                        VCardHelper.getUriForCacheFile(appContext, file)
                    }
                }.getOrNull()
            }
            updateState { it.copy(isBusyVCard = false) }
            if (uri != null) {
                _effects.tryEmit(
                    ContactsEffect.ShareVCard(
                        uri = uri,
                        subject = appContext.getString(R.string.app_name),
                    ),
                )
            } else {
                emitMessage(appContext.getString(R.string.vcard_export_failed))
            }
        }
    }

    fun prepareExportContactIds(ids: Set<Long>?) {
        updateState { it.copy(pendingExportContactIds = ids) }
    }

    fun exportVCardToUri(destinationUri: Uri) {
        // Export All uses all contacts (not just filteredContacts); selected export passes explicit IDs
        val targetIds = _uiState.value.pendingExportContactIds
            ?: _uiState.value.contacts.map { it.id }.toSet()
        updateState { it.copy(pendingExportContactIds = null) }
        if (targetIds.isEmpty()) {
            emitMessage(appContext.getString(R.string.vcard_nothing_to_export))
            return
        }
        if (_uiState.value.isBusyVCard) return
        updateState { it.copy(isBusyVCard = true) }
        scope.launch {
            val cachedGroups = _uiState.value.groups
            val count = withContext(Dispatchers.IO) {
                runCatching {
                    var written = 0
                    appContext.contentResolver.openOutputStream(destinationUri)?.bufferedWriter(Charsets.UTF_8)?.use { writer ->
                        for (id in targetIds) {
                            val detail = repository.loadContactDetail(
                                id,
                                cachedGroups = cachedGroups,
                                includeRingtoneTitle = false,
                            ) ?: continue
                            VCardHelper.writeVCard(writer, detail)
                            written++
                        }
                    } ?: return@runCatching -1
                    written
                }.getOrDefault(-1)
            }
            updateState { it.copy(isBusyVCard = false) }
            when {
                count > 0 -> emitMessage(appContext.getString(R.string.vcard_exported, count))
                count == 0 -> emitMessage(appContext.getString(R.string.vcard_nothing_to_export))
                else -> emitMessage(appContext.getString(R.string.vcard_export_failed))
            }
        }
    }

    fun previewVCardFromUri(sourceUri: Uri) {
        if (_uiState.value.isBusyVCard) return
        updateState { it.copy(isBusyVCard = true) }
        scope.launch {
            val drafts = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openInputStream(sourceUri)?.use { stream ->
                        VCardHelper.parseVCards(stream)
                    }
                }.getOrNull()
            }
            updateState { it.copy(isBusyVCard = false) }
            if (drafts == null) {
                emitMessage(appContext.getString(R.string.vcard_import_failed))
                return@launch
            }
            if (drafts.isEmpty()) {
                emitMessage(appContext.getString(R.string.vcard_import_empty))
                return@launch
            }

            val existing = _uiState.value.contacts
            val existingNames = existing.mapNotNull {
                it.displayName.trim().lowercase().takeIf { n -> n.length >= 2 }
            }.toSet()
            val existingPhones = existing.flatMap { c ->
                c.allPhones.mapNotNull { normalizePhoneMatchKey(it) }
            }.toSet()

            val duplicateCount = drafts.count { d -> isDraftDuplicate(d, existingNames, existingPhones) }
            val currentFilter = _uiState.value.accountFilter
            val defaultAccName = (currentFilter as? AccountFilter.Account)?.name
            val defaultAccType = (currentFilter as? AccountFilter.Account)?.type

            updateState {
                it.copy(
                    pendingVCardImport = PendingVCardImport(
                        drafts = drafts,
                        duplicateCount = duplicateCount,
                        selectedAccountName = defaultAccName,
                        selectedAccountType = defaultAccType,
                        skipDuplicates = duplicateCount > 0,
                    ),
                )
            }
        }
    }

    fun dismissVCardImport() {
        updateState { it.copy(pendingVCardImport = null) }
    }

    fun confirmVCardImport(
        accountName: String?,
        accountType: String?,
        skipDuplicates: Boolean,
    ) {
        val pending = _uiState.value.pendingVCardImport ?: return
        if (_uiState.value.isBusyVCard) return
        updateState { it.copy(pendingVCardImport = null, isBusyVCard = true) }
        scope.launch {
            val existing = _uiState.value.contacts
            val seenNames = existing.mapNotNull {
                it.displayName.trim().lowercase().takeIf { n -> n.length >= 2 }
            }.toMutableSet()
            val seenPhones = existing.flatMap { c ->
                c.allPhones.mapNotNull { normalizePhoneMatchKey(it) }
            }.toMutableSet()

            val (savedCount, skippedCount) = withContext(Dispatchers.IO) {
                runCatching {
                    val groupIdCache = HashMap<String, Long>()
                    var saved = 0
                    var skipped = 0
                    for (rawDraft in pending.drafts) {
                        if (skipDuplicates && isDraftDuplicate(rawDraft, seenNames, seenPhones)) {
                            skipped++
                            continue
                        }
                        val resolvedGroupIds = LinkedHashSet<Long>(rawDraft.selectedGroupIds)
                        for (title in rawDraft.importedGroupTitles) {
                            val cleanTitle = title.trim()
                            if (cleanTitle.isEmpty()) continue
                            val key = cleanTitle.lowercase()
                            val gid = groupIdCache[key] ?: repository.createGroup(
                                title = cleanTitle,
                                accountName = accountName,
                                accountType = accountType,
                            )?.also { groupIdCache[key] = it }
                            if (gid != null) resolvedGroupIds.add(gid)
                        }
                        val prepared = rawDraft.copy(
                            accountName = accountName,
                            accountType = accountType,
                            selectedGroupIds = resolvedGroupIds,
                        )
                        if (repository.saveContact(prepared).isSuccess) {
                            saved++
                            val dn = prepared.buildDisplayName().trim().lowercase()
                            if (dn.length >= 2) seenNames.add(dn)
                            prepared.phones.mapNotNull { normalizePhoneMatchKey(it.number) }
                                .forEach { seenPhones.add(it) }
                        }
                    }
                    saved to skipped
                }.getOrDefault(-1 to 0)
            }
            updateState { it.copy(isBusyVCard = false) }
            when {
                savedCount > 0 && skippedCount > 0 -> {
                    emitMessage(appContext.getString(R.string.vcard_imported_with_skipped, savedCount, skippedCount))
                    refreshAll(silent = true)
                }
                savedCount > 0 -> {
                    emitMessage(appContext.getString(R.string.vcard_imported, savedCount))
                    refreshAll(silent = true)
                }
                savedCount == 0 && skippedCount > 0 -> {
                    emitMessage(appContext.getString(R.string.vcard_all_duplicates_skipped, skippedCount))
                }
                savedCount == 0 -> emitMessage(appContext.getString(R.string.vcard_import_empty))
                else -> emitMessage(appContext.getString(R.string.vcard_import_failed))
            }
        }
    }

    private fun isDraftDuplicate(
        draft: ContactDraft,
        existingNames: Set<String>,
        existingPhones: Set<String>,
    ): Boolean {
        val nameKey = draft.buildDisplayName().trim().lowercase()
        if (nameKey.length >= 2 && nameKey in existingNames) return true
        return draft.phones.any { p ->
            val key = normalizePhoneMatchKey(p.number)
            key != null && key in existingPhones
        }
    }

    fun importVCardFromUri(sourceUri: Uri) {
        previewVCardFromUri(sourceUri)
    }

    fun saveMyProfile(displayName: String, phone: String, email: String) {
        scope.launch {
            val ok = repository.saveMyProfile(displayName, phone, email)
            if (ok) {
                emitMessage(appContext.getString(R.string.profile_saved))
                refreshAll(silent = true)
            } else {
                emitMessage(appContext.getString(R.string.contact_save_failed))
            }
        }
    }

    fun shareMyProfileAsVCard() {
        val profile = _uiState.value.myProfile ?: return
        if (_uiState.value.isBusyVCard) return
        updateState { it.copy(isBusyVCard = true) }
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val detail = ContactDetail(
                        id = -1L,
                        lookupKey = "profile",
                        rawContactId = -1L,
                        displayName = profile.displayName,
                        phones = profile.phone?.takeIf { it.isNotBlank() }?.let { listOf(PhoneEntry(number = it)) }.orEmpty(),
                        emails = profile.email?.takeIf { it.isNotBlank() }?.let { listOf(EmailEntry(address = it)) }.orEmpty(),
                    )
                    val vcf = VCardHelper.toVCard(detail)
                    VCardHelper.writeVCardToCacheUri(appContext, "my_profile", vcf)
                }.getOrNull()
            }
            updateState { it.copy(isBusyVCard = false) }
            if (uri != null) {
                _effects.tryEmit(ContactsEffect.ShareVCard(uri, profile.displayName))
            } else {
                emitMessage(appContext.getString(R.string.vcard_export_failed))
            }
        }
    }

    fun mergeDuplicateCluster(cluster: DuplicateContactCluster) {
        if (cluster.contacts.size < 2 || _uiState.value.isSaving) return
        updateState { it.copy(isSaving = true) }
        scope.launch {
            val cachedGroups = _uiState.value.groups.ifEmpty { repository.loadGroups() }
            val details = cluster.contacts.mapNotNull {
                repository.loadContactDetail(it.id, it.lookupKey, cachedGroups)
            }
            if (details.size < 2) {
                updateState { it.copy(isSaving = false) }
                return@launch
            }
            val primary = details.first()
            val others = details.drop(1)

            // Prefer AOSP lossless AggregationExceptions (TYPE_KEEP_TOGETHER) whenever contacts belong
            // to different accounts or carry multiple RawContacts, so synced/IM/ringtone data is never destroyed.
            val sameAccountOthers = mutableListOf<ContactDetail>()
            val crossAccountOrMultiRawOthers = mutableListOf<ContactDetail>()
            for (other in others) {
                val isSameAccount = other.accountName == primary.accountName &&
                    other.accountType == primary.accountType
                if (isSameAccount && other.allRawContactIds.size <= 1) {
                    sameAccountOthers.add(other)
                } else {
                    crossAccountOrMultiRawOthers.add(other)
                }
            }

            var anyStarred = primary.starred
            var mergedCount = 1
            var anyFailure = false

            // 1. Lossless join for cross-account or multi-RawContact duplicates
            val rawIdsToJoin = crossAccountOrMultiRawOthers.flatMap { other ->
                if (other.starred) anyStarred = true
                other.allRawContactIds.ifEmpty { listOfNotNull(other.rawContactId.takeIf { it > 0L }) }
            }.filter { it > 0L && it != primary.rawContactId }

            if (rawIdsToJoin.isNotEmpty() && primary.rawContactId > 0L) {
                val joined = repository.joinRawContacts(primary.rawContactId, rawIdsToJoin)
                if (joined) {
                    mergedCount += crossAccountOrMultiRawOthers.size
                } else {
                    // Fallback to safe field merge without cross-account groupIds if provider rejects join
                    sameAccountOthers.addAll(crossAccountOrMultiRawOthers)
                }
            } else if (crossAccountOrMultiRawOthers.isNotEmpty()) {
                sameAccountOthers.addAll(crossAccountOrMultiRawOthers)
            }

            // 2. Safe lossless field merge for same-account single-RawContact duplicates
            if (sameAccountOthers.isNotEmpty()) {
                val baseDraft = primary.toDraft()
                val sameAccountGroupIds = cachedGroups
                    .filter { it.accountName == primary.accountName && it.accountType == primary.accountType }
                    .map { it.id }
                    .toSet()

                val mergedPhones = baseDraft.phones.filter { it.number.isNotBlank() }.toMutableList()
                val seenPhoneKeys = mergedPhones.mapNotNull { normalizePhoneMatchKey(it.number) }.toMutableSet()
                val seenRawDigits = mergedPhones.map { it.number.filter(Char::isDigit) }.toMutableSet()
                val mergedEmails = baseDraft.emails.filter { it.address.isNotBlank() }.toMutableList()
                val seenEmails = mergedEmails.map { it.address.trim().lowercase() }.toMutableSet()
                val mergedAddresses = baseDraft.addresses.filter { it.formattedAddress.isNotBlank() }.toMutableList()
                val seenAddresses = mergedAddresses.map { it.formattedAddress.trim().lowercase() }.toMutableSet()
                val mergedGroupIds = baseDraft.selectedGroupIds.toMutableSet()
                var mergedCompany = baseDraft.company
                var mergedTitle = baseDraft.title
                var mergedNotes = baseDraft.notes
                var mergedWebsite = baseDraft.website
                var mergedBirthday = baseDraft.birthday
                var mergedAnniversary = baseDraft.anniversary
                var mergedPhoto = baseDraft.photoBytes
                var photoUpdated = false

                fun appendNoteLine(line: String) {
                    val trimmed = line.trim()
                    if (trimmed.isNotEmpty() && !mergedNotes.contains(trimmed, ignoreCase = true)) {
                        mergedNotes = if (mergedNotes.isBlank()) trimmed else "$mergedNotes\n$trimmed"
                    }
                }

                for (other in sameAccountOthers) {
                    if (other.starred) anyStarred = true
                    // Preserve secondary contact's photo if primary has none
                    if ((mergedPhoto == null || mergedPhoto.isEmpty()) &&
                        other.photoBytes != null && other.photoBytes.isNotEmpty()
                    ) {
                        mergedPhoto = other.photoBytes
                        photoUpdated = true
                    }
                    for (p in other.phones) {
                        if (p.number.isBlank()) continue
                        val matchKey = normalizePhoneMatchKey(p.number)
                        val d = p.number.filter(Char::isDigit)
                        val isNew = if (matchKey != null) seenPhoneKeys.add(matchKey) else (d.isEmpty() || seenRawDigits.add(d))
                        if (isNew) {
                            mergedPhones.add(p.copy(dataId = null, rawContactId = null, isSuperPrimary = false))
                        }
                    }
                    for (e in other.emails) {
                        if (e.address.isNotBlank() && seenEmails.add(e.address.trim().lowercase())) {
                            mergedEmails.add(e.copy(dataId = null, rawContactId = null, isSuperPrimary = false))
                        }
                    }
                    for (a in other.addresses) {
                        if (a.formattedAddress.isNotBlank() && seenAddresses.add(a.formattedAddress.trim().lowercase())) {
                            mergedAddresses.add(a.copy(dataId = null, rawContactId = null))
                        }
                    }
                    // Only merge groupIds that belong to primary's account (never cross-write foreign account groups!)
                    mergedGroupIds.addAll(other.groupIds.intersect(sameAccountGroupIds))

                    if (other.company.isNotBlank()) {
                        if (mergedCompany.isBlank()) {
                            mergedCompany = other.company
                        } else if (!mergedCompany.equals(other.company, ignoreCase = true)) {
                            appendNoteLine("${appContext.getString(R.string.editor_company)}: ${other.company}")
                        }
                    }
                    if (other.title.isNotBlank()) {
                        if (mergedTitle.isBlank()) {
                            mergedTitle = other.title
                        } else if (!mergedTitle.equals(other.title, ignoreCase = true)) {
                            appendNoteLine("${appContext.getString(R.string.editor_job_title)}: ${other.title}")
                        }
                    }
                    if (other.website.isNotBlank()) {
                        if (mergedWebsite.isBlank()) {
                            mergedWebsite = other.website
                        } else if (!mergedWebsite.equals(other.website, ignoreCase = true)) {
                            appendNoteLine("${appContext.getString(R.string.editor_website)}: ${other.website}")
                        }
                    }
                    if (other.birthday.isNotBlank()) {
                        if (mergedBirthday.isBlank()) {
                            mergedBirthday = other.birthday
                        } else if (mergedBirthday != other.birthday) {
                            appendNoteLine("${appContext.getString(R.string.editor_birthday)}: ${other.birthday}")
                        }
                    }
                    if (other.anniversary.isNotBlank()) {
                        if (mergedAnniversary.isBlank()) {
                            mergedAnniversary = other.anniversary
                        } else if (mergedAnniversary != other.anniversary) {
                            appendNoteLine("${appContext.getString(R.string.editor_anniversary)}: ${other.anniversary}")
                        }
                    }
                    if (other.notes.isNotBlank()) {
                        appendNoteLine(other.notes)
                    }
                }

                if (mergedPhones.isEmpty()) mergedPhones.add(PhoneEntry(number = ""))
                if (mergedEmails.isEmpty()) mergedEmails.add(EmailEntry(address = ""))

                val mergedDraft = baseDraft.copy(
                    phones = mergedPhones,
                    emails = mergedEmails,
                    addresses = mergedAddresses,
                    company = mergedCompany,
                    title = mergedTitle,
                    website = mergedWebsite,
                    birthday = mergedBirthday,
                    anniversary = mergedAnniversary,
                    notes = mergedNotes,
                    photoBytes = mergedPhoto,
                    photoChanged = photoUpdated,
                    selectedGroupIds = mergedGroupIds,
                )

                val saved = repository.saveContact(mergedDraft)
                if (saved.isSuccess) {
                    repository.deleteContacts(sameAccountOthers.map { it.id }.toSet())
                    mergedCount += sameAccountOthers.size
                } else {
                    anyFailure = true
                }
            }

            if (anyStarred && !primary.starred && !anyFailure) {
                repository.setStarred(primary.id, true)
            }

            if (mergedCount > 1 && !anyFailure) {
                emitMessage(appContext.getString(R.string.duplicates_merged, mergedCount))
                refreshAll(silent = true)
            } else if (anyFailure) {
                emitMessage(appContext.getString(R.string.contact_save_failed))
            }
            updateState { it.copy(isSaving = false) }
        }
    }

    private fun computeDuplicateClusters(contacts: List<ContactSummary>): List<DuplicateContactCluster> {
        if (contacts.size < 2) return emptyList()
        val clusters = ArrayList<DuplicateContactCluster>()
        val usedIds = HashSet<Long>()

        // 1. Same normalized non-blank display name
        val byName = contacts
            .filter { it.displayName.trim().length >= 2 }
            .groupBy { it.displayName.trim().lowercase() }
        for ((_, group) in byName) {
            if (group.size >= 2) {
                clusters.add(
                    DuplicateContactCluster(
                        reason = appContext.getString(R.string.duplicate_reason_name),
                        contacts = group,
                    )
                )
                group.forEach { usedIds.add(it.id) }
            }
        }

        // 2. Same normalized phone number (last 11 digits for Chinese mobile/landline, 7-10 exact)
        val byPhone = HashMap<String, MutableList<ContactSummary>>()
        for (c in contacts) {
            if (c.id in usedIds) continue
            for (phone in c.allPhones) {
                val key = normalizePhoneMatchKey(phone) ?: continue
                val list = byPhone.getOrPut(key) { ArrayList() }
                if (list.none { it.id == c.id }) list.add(c)
            }
        }
        for ((_, group) in byPhone) {
            val fresh = group.filter { it.id !in usedIds }
            if (fresh.size >= 2) {
                clusters.add(
                    DuplicateContactCluster(
                        reason = appContext.getString(R.string.duplicate_reason_phone),
                        contacts = fresh,
                    )
                )
                fresh.forEach { usedIds.add(it.id) }
            }
        }

        return clusters
    }

    suspend fun compressPickedPhoto(uri: Uri): ByteArray? {
        return PhotoCache.compressUriForContactPhoto(appContext, uri)
    }

    fun emitMessage(message: String) {
        _effects.tryEmit(ContactsEffect.ShowMessage(message))
    }
}
