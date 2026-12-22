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
import org.avium.contacts.data.ContactAccount
import org.avium.contacts.data.ContactDetail
import org.avium.contacts.data.ContactDraft
import org.avium.contacts.data.ContactGroup
import org.avium.contacts.data.ContactSummary
import org.avium.contacts.data.ContactsRepository
import org.avium.contacts.data.DuplicateContactCluster
import org.avium.contacts.data.EmailEntry
import org.avium.contacts.data.MyProfileInfo
import org.avium.contacts.data.PhoneEntry
import org.avium.contacts.data.PhotoCache
import org.avium.contacts.data.PickMode
import org.avium.contacts.data.VCardHelper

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
    data class ShowMessage(val message: String) : ContactsEffect
    data object FinishActivity : ContactsEffect
}

data class ContactsUiState(
    val hasPermissions: Boolean = false,
    val isLoading: Boolean = true,
    val contacts: List<ContactSummary> = emptyList(),
    val myProfile: MyProfileInfo? = null,
    val duplicateClusters: List<DuplicateContactCluster> = emptyList(),
    val accounts: List<ContactAccount> = emptyList(),
    val groups: List<ContactGroup> = emptyList(),
    val searchQuery: String = "",
    val accountFilter: AccountFilter = AccountFilter.All,
    val starredOnlyFilter: Boolean = false,
    val isSelectionMode: Boolean = false,
    val selectedContactIds: Set<Long> = emptySet(),
    val pickMode: PickMode = PickMode.NONE,
    val launchedForExternalAction: Boolean = false,
    val finishOnSaveCompleted: Boolean = false,
    val screen: ContactsScreen = ContactsScreen.Home,
    val activeDetail: ContactDetail? = null,
    val activeEditorDraft: ContactDraft? = null,
    val isDetailLoading: Boolean = false,
    val isSaving: Boolean = false,
    val isBusyVCard: Boolean = false,
    val pickDisambiguationContact: ContactDetail? = null,
    val pendingExportContactIds: Set<Long>? = null,
) {
    val filteredContacts: List<ContactSummary>
        get() {
            val byFilter = when (val f = accountFilter) {
                AccountFilter.All -> contacts
                AccountFilter.LocalDevice -> contacts.filter { c ->
                    if (c.allAccounts.isNotEmpty()) {
                        c.allAccounts.any { (n, t) -> n.isNullOrBlank() && t.isNullOrBlank() }
                    } else {
                        c.accountName.isNullOrBlank() && c.accountType.isNullOrBlank()
                    }
                }
                is AccountFilter.Account -> contacts.filter { c ->
                    if (c.allAccounts.isNotEmpty()) {
                        (f.name to f.type) in c.allAccounts
                    } else {
                        c.accountName == f.name && c.accountType == f.type
                    }
                }
                is AccountFilter.Group -> contacts.filter {
                    f.groupId in it.groupIds
                }
            }

            val byStarred = if (starredOnlyFilter) byFilter.filter { it.starred } else byFilter
            val byPickMode = when (pickMode) {
                PickMode.PHONE -> byStarred.filter { it.hasPhoneNumber || it.allPhones.isNotEmpty() }
                PickMode.EMAIL -> byStarred.filter { it.allEmails.isNotEmpty() }
                else -> byStarred
            }

            val q = searchQuery.trim()
            if (q.isEmpty()) return byPickMode
            val qLower = q.lowercase()
            val qAlphaNum = qLower.filter { it.isLetterOrDigit() }
            val qDigits = q.filter { it.isDigit() }

            return byPickMode.filter { c ->
                c.displayName.contains(q, ignoreCase = true) ||
                    (qAlphaNum.isNotEmpty() &&
                        (c.searchPinyin.contains(qAlphaNum) || c.searchInitials.contains(qAlphaNum))) ||
                    (c.company?.contains(q, ignoreCase = true) == true) ||
                    c.allEmails.any { it.contains(q, ignoreCase = true) } ||
                    c.allPhones.any { phone ->
                        phone.contains(q, ignoreCase = true) ||
                            (qDigits.length >= 2 && phone.filter { it.isDigit() }.contains(qDigits))
                    }
            }
        }

    val favorites: List<ContactSummary>
        get() = filteredContacts.filter { it.starred }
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

    override fun onCleared() {
        super.onCleared()
        scope.cancel()
    }

    fun onPermissionsUpdated(granted: Boolean) {
        val wasGranted = _uiState.value.hasPermissions
        _uiState.update { it.copy(hasPermissions = granted) }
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
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (!_uiState.value.hasPermissions) {
            pendingIntent = intent
            // Pre-configure pick mode even before permissions are granted
            val mode = detectPickMode(intent)
            if (mode != PickMode.NONE) {
                _uiState.update { it.copy(pickMode = mode, launchedForExternalAction = true) }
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
                _uiState.update {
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
                _uiState.update {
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
                        importVCardFromUri(dataUri)
                        return
                    }
                    // Handle directory URI (e.g. AviumDialer InCallActivity opening Contacts list)
                    val isDirectoryUri = dataUri == ContactsContract.Contacts.CONTENT_URI ||
                        resolvedType?.startsWith("vnd.android.cursor.dir/", ignoreCase = true) == true
                    if (isDirectoryUri) {
                        _uiState.update {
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
                            _uiState.update {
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
                            _uiState.update {
                                it.copy(
                                    launchedForExternalAction = true,
                                    finishOnSaveCompleted = finishOnSave,
                                    pickMode = PickMode.NONE,
                                )
                            }
                            val detail = repository.loadContactDetail(cid)
                            if (detail != null) {
                                val draft = detail.toDraft()
                                _uiState.update {
                                    it.copy(
                                        activeDetail = detail,
                                        activeEditorDraft = draft,
                                        screen = ContactsScreen.Editor(
                                            initialDraft = draft,
                                            returnToDetailId = detail.id,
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

            Intent.ACTION_INSERT, Intent.ACTION_INSERT_OR_EDIT -> {
                val prefilledDraft = extractInsertDraft(intent)
                val finishOnSave = intent.getBooleanExtra("finishActivityOnSaveCompleted", false)
                _uiState.update {
                    it.copy(
                        launchedForExternalAction = true,
                        finishOnSaveCompleted = finishOnSave,
                        pickMode = PickMode.NONE,
                        activeEditorDraft = prefilledDraft,
                        screen = ContactsScreen.Editor(
                            initialDraft = prefilledDraft,
                            returnToDetailId = null,
                        ),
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
                        _uiState.update {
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
                        _uiState.update {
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
                _uiState.update {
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
                    _uiState.update {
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
                _uiState.update {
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
                _uiState.update {
                    it.copy(
                        pickMode = PickMode.NONE,
                        starredOnlyFilter = true,
                        screen = ContactsScreen.Home,
                    )
                }
            }

            "com.android.contacts.action.LIST_DEFAULT",
            "com.android.contacts.action.LIST_CONTACTS",
            "com.android.contacts.action.LIST_ALL_CONTACTS",
            "com.android.contacts.action.LIST_CONTACTS_WITH_PHONES",
            "com.android.contacts.action.LIST_FREQUENT",
            "com.android.contacts.action.LIST_STREQUENT",
            -> {
                _uiState.update {
                    it.copy(
                        pickMode = PickMode.NONE,
                        starredOnlyFilter = false,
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

        return ContactDraft(
            givenName = rawName,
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
                    PhotoCache.clearAll()
                    refreshAll(silent = true)
                }
            }
        }
    }

    fun refreshAll(silent: Boolean = false) {
        if (!_uiState.value.hasPermissions) return
        refreshJob?.cancel()
        refreshJob = scope.launch {
            if (!silent) {
                _uiState.update { it.copy(isLoading = true) }
            }
            val contacts = repository.loadContacts()
            val myProfile = repository.loadMyProfile()
            val accounts = repository.loadAccounts()
            val groups = repository.loadGroups()
            val duplicates = computeDuplicateClusters(contacts)
            _uiState.update { state ->
                val validIds = contacts.map { it.id }.toSet()
                state.copy(
                    isLoading = false,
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
                if (_uiState.value.screen == currentScreen) {
                    _uiState.update { it.copy(activeDetail = updated, isDetailLoading = false) }
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setAccountFilter(filter: AccountFilter) {
        _uiState.update { it.copy(accountFilter = filter, starredOnlyFilter = false) }
    }

    fun toggleSelectionMode(initialContactId: Long) {
        if (_uiState.value.pickMode != PickMode.NONE) return
        _uiState.update { state ->
            state.copy(
                isSelectionMode = true,
                selectedContactIds = state.selectedContactIds + initialContactId,
            )
        }
    }

    fun toggleContactSelection(contactId: Long) {
        _uiState.update { state ->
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
        _uiState.update { state ->
            val allIds = state.filteredContacts.map { it.id }.toSet()
            state.copy(
                isSelectionMode = allIds.isNotEmpty(),
                selectedContactIds = allIds,
            )
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(isSelectionMode = false, selectedContactIds = emptySet()) }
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
                        else -> _uiState.update { it.copy(pickDisambiguationContact = detail) }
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
                        else -> _uiState.update { it.copy(pickDisambiguationContact = detail) }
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
                    if (addrs.isEmpty()) {
                        emitMessage(appContext.getString(R.string.no_address_for_contact))
                    } else {
                        val uri = repository.buildPostalUri(addrs.first().dataId!!)
                        _effects.tryEmit(ContactsEffect.FinishWithPickResult(uri))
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
                        _uiState.update {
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
        }
    }

    fun onPickDisambiguationSelected(dataId: Long) {
        val mode = _uiState.value.pickMode
        _uiState.update { it.copy(pickDisambiguationContact = null) }
        val uri = when (mode) {
            PickMode.PHONE -> repository.buildPhoneUri(dataId)
            PickMode.EMAIL -> repository.buildEmailUri(dataId)
            else -> repository.buildDataUri(dataId)
        }
        _effects.tryEmit(ContactsEffect.FinishWithPickResult(uri))
    }

    fun dismissPickDisambiguation() {
        _uiState.update { it.copy(pickDisambiguationContact = null) }
    }

    fun openDetail(contactId: Long, lookupKey: String? = null) {
        val targetScreen = ContactsScreen.Detail(contactId, lookupKey)
        _uiState.update { state ->
            state.copy(
                screen = targetScreen,
                activeDetail = if (state.activeDetail?.id == contactId) state.activeDetail else null,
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
            _uiState.update { state ->
                if (state.screen != targetScreen) {
                    state
                } else if (detail == null) {
                    state.copy(
                        screen = ContactsScreen.Home,
                        activeDetail = null,
                        isDetailLoading = false,
                    )
                } else {
                    state.copy(
                        activeDetail = detail,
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
        _uiState.update {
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
        _uiState.update {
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
        _uiState.update { it.copy(activeEditorDraft = draft) }
    }

    fun navigateBack(): Boolean {
        val state = _uiState.value
        return when (val current = state.screen) {
            is ContactsScreen.Editor -> {
                if (current.returnToDetailId != null) {
                    openDetail(current.returnToDetailId, state.activeDetail?.lookupKey)
                    true
                } else if (state.launchedForExternalAction) {
                    _uiState.update { it.copy(activeEditorDraft = null) }
                    _effects.tryEmit(ContactsEffect.FinishActivity)
                    true
                } else {
                    _uiState.update { it.copy(screen = ContactsScreen.Home, activeEditorDraft = null) }
                    true
                }
            }
            is ContactsScreen.Detail -> {
                if (state.launchedForExternalAction) {
                    _effects.tryEmit(ContactsEffect.FinishActivity)
                    true
                } else {
                    _uiState.update { it.copy(screen = ContactsScreen.Home, activeDetail = null) }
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
        _uiState.update { it.copy(isSaving = true) }
        scope.launch {
            val result = repository.saveContact(draft)
            _uiState.update { it.copy(isSaving = false) }
            result.onSuccess { savedId ->
                emitMessage(appContext.getString(R.string.contact_saved))
                _uiState.update { it.copy(activeEditorDraft = null) }
                refreshAll(silent = true)
                if (shouldFinishOnSave && savedId > 0L) {
                    val savedDetail = repository.loadContactDetail(savedId)
                    val uri = repository.buildContactUri(savedId, savedDetail?.lookupKey.orEmpty())
                    _effects.tryEmit(ContactsEffect.FinishWithSaveResult(uri))
                } else if (savedId > 0L) {
                    openDetail(savedId, null)
                } else {
                    _uiState.update { it.copy(screen = ContactsScreen.Home) }
                }
            }.onFailure {
                emitMessage(appContext.getString(R.string.contact_save_failed))
            }
        }
    }

    fun toggleStarred(contactId: Long, currentStarred: Boolean) {
        val next = !currentStarred
        // Optimistic UI update
        _uiState.update { state ->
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

    fun deleteSingleContact(contactId: Long) {
        scope.launch {
            val deleted = repository.deleteContacts(setOf(contactId))
            if (deleted > 0) {
                emitMessage(appContext.getString(R.string.contact_deleted))
                if (_uiState.value.launchedForExternalAction) {
                    _effects.tryEmit(ContactsEffect.FinishActivity)
                } else {
                    _uiState.update { it.copy(screen = ContactsScreen.Home, activeDetail = null) }
                    refreshAll(silent = true)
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
            val deleted = repository.deleteContacts(ids)
            clearSelection()
            if (deleted > 0) {
                emitMessage(appContext.getString(R.string.contacts_deleted, deleted))
                refreshAll(silent = true)
            } else {
                emitMessage(appContext.getString(R.string.contact_delete_failed))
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
        _uiState.update { it.copy(isBusyVCard = true) }
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val vcf = VCardHelper.toVCard(detail)
                    val baseName = detail.displayName.ifBlank { "contact_${detail.id}" }
                    VCardHelper.writeVCardToCacheUri(appContext, baseName, vcf)
                }.getOrNull()
            }
            _uiState.update { it.copy(isBusyVCard = false) }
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
        val ids = _uiState.value.filteredContacts.map { it.id }.toSet()
        if (ids.isEmpty()) {
            emitMessage(appContext.getString(R.string.vcard_nothing_to_export))
            return
        }
        if (_uiState.value.isBusyVCard) return
        _uiState.update { it.copy(isBusyVCard = true) }
        scope.launch {
            val cachedGroups = _uiState.value.groups
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val details = ids.mapNotNull { repository.loadContactDetail(it, cachedGroups = cachedGroups) }
                    if (details.isEmpty()) return@runCatching null
                    val vcf = VCardHelper.toVCardList(details)
                    VCardHelper.writeVCardToCacheUri(appContext, "avium_contacts", vcf)
                }.getOrNull()
            }
            _uiState.update { it.copy(isBusyVCard = false) }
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
        _uiState.update { it.copy(pendingExportContactIds = ids) }
    }

    fun exportVCardToUri(destinationUri: Uri) {
        val targetIds = _uiState.value.pendingExportContactIds
            ?: _uiState.value.filteredContacts.map { it.id }.toSet()
        _uiState.update { it.copy(pendingExportContactIds = null) }
        if (targetIds.isEmpty()) {
            emitMessage(appContext.getString(R.string.vcard_nothing_to_export))
            return
        }
        if (_uiState.value.isBusyVCard) return
        _uiState.update { it.copy(isBusyVCard = true) }
        scope.launch {
            val cachedGroups = _uiState.value.groups
            val count = withContext(Dispatchers.IO) {
                runCatching {
                    val details = targetIds.mapNotNull { repository.loadContactDetail(it, cachedGroups = cachedGroups) }
                    if (details.isEmpty()) return@runCatching 0
                    val vcf = VCardHelper.toVCardList(details)
                    appContext.contentResolver.openOutputStream(destinationUri)?.use { out ->
                        out.write(vcf.toByteArray(Charsets.UTF_8))
                    } ?: return@runCatching -1
                    details.size
                }.getOrDefault(-1)
            }
            _uiState.update { it.copy(isBusyVCard = false) }
            when {
                count > 0 -> emitMessage(appContext.getString(R.string.vcard_exported, count))
                count == 0 -> emitMessage(appContext.getString(R.string.vcard_nothing_to_export))
                else -> emitMessage(appContext.getString(R.string.vcard_export_failed))
            }
        }
    }

    fun importVCardFromUri(sourceUri: Uri) {
        if (_uiState.value.isBusyVCard) return
        _uiState.update { it.copy(isBusyVCard = true) }
        scope.launch {
            val importedCount = withContext(Dispatchers.IO) {
                runCatching {
                    val drafts = appContext.contentResolver.openInputStream(sourceUri)?.use { stream ->
                        VCardHelper.parseVCards(stream)
                    } ?: return@runCatching -1

                    if (drafts.isEmpty()) return@runCatching 0

                    var saved = 0
                    for (draft in drafts) {
                        if (repository.saveContact(draft).isSuccess) {
                            saved++
                        }
                    }
                    saved
                }.getOrDefault(-1)
            }
            _uiState.update { it.copy(isBusyVCard = false) }
            when {
                importedCount > 0 -> {
                    emitMessage(appContext.getString(R.string.vcard_imported, importedCount))
                    refreshAll(silent = true)
                }
                importedCount == 0 -> emitMessage(appContext.getString(R.string.vcard_import_empty))
                else -> emitMessage(appContext.getString(R.string.vcard_import_failed))
            }
        }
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
        _uiState.update { it.copy(isBusyVCard = true) }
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
            _uiState.update { it.copy(isBusyVCard = false) }
            if (uri != null) {
                _effects.tryEmit(ContactsEffect.ShareVCard(uri, profile.displayName))
            } else {
                emitMessage(appContext.getString(R.string.vcard_export_failed))
            }
        }
    }

    fun mergeDuplicateCluster(cluster: DuplicateContactCluster) {
        if (cluster.contacts.size < 2 || _uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true) }
        scope.launch {
            val cachedGroups = _uiState.value.groups
            val details = cluster.contacts.mapNotNull {
                repository.loadContactDetail(it.id, it.lookupKey, cachedGroups)
            }
            if (details.size < 2) {
                _uiState.update { it.copy(isSaving = false) }
                return@launch
            }
            val primary = details.first()
            val others = details.drop(1)
            val baseDraft = primary.toDraft()

            val mergedPhones = baseDraft.phones.filter { it.number.isNotBlank() }.toMutableList()
            val seenPhoneDigits = mergedPhones.map { it.number.filter(Char::isDigit) }.toMutableSet()
            val mergedEmails = baseDraft.emails.filter { it.address.isNotBlank() }.toMutableList()
            val seenEmails = mergedEmails.map { it.address.lowercase() }.toMutableSet()
            val mergedAddresses = baseDraft.addresses.filter { it.formattedAddress.isNotBlank() }.toMutableList()
            val seenAddresses = mergedAddresses.map { it.formattedAddress.lowercase() }.toMutableSet()
            val mergedGroupIds = baseDraft.selectedGroupIds.toMutableSet()
            var mergedCompany = baseDraft.company
            var mergedTitle = baseDraft.title
            var mergedNotes = baseDraft.notes
            var mergedWebsite = baseDraft.website
            var mergedBirthday = baseDraft.birthday
            var anyStarred = primary.starred

            for (other in others) {
                if (other.starred) anyStarred = true
                for (p in other.phones) {
                    val d = p.number.filter(Char::isDigit)
                    if (p.number.isNotBlank() && (d.isEmpty() || seenPhoneDigits.add(d))) {
                        mergedPhones.add(p.copy(dataId = null))
                    }
                }
                for (e in other.emails) {
                    if (e.address.isNotBlank() && seenEmails.add(e.address.lowercase())) {
                        mergedEmails.add(e.copy(dataId = null))
                    }
                }
                for (a in other.addresses) {
                    if (a.formattedAddress.isNotBlank() && seenAddresses.add(a.formattedAddress.lowercase())) {
                        mergedAddresses.add(a.copy(dataId = null))
                    }
                }
                mergedGroupIds.addAll(other.groupIds)
                if (mergedCompany.isBlank() && other.company.isNotBlank()) mergedCompany = other.company
                if (mergedTitle.isBlank() && other.title.isNotBlank()) mergedTitle = other.title
                if (mergedWebsite.isBlank() && other.website.isNotBlank()) mergedWebsite = other.website
                if (mergedBirthday.isBlank() && other.birthday.isNotBlank()) mergedBirthday = other.birthday
                if (other.notes.isNotBlank() && !mergedNotes.contains(other.notes)) {
                    mergedNotes = if (mergedNotes.isBlank()) other.notes else "$mergedNotes\n${other.notes}"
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
                notes = mergedNotes,
                selectedGroupIds = mergedGroupIds,
            )

            val saved = repository.saveContact(mergedDraft)
            if (saved.isSuccess) {
                if (anyStarred && !primary.starred) {
                    repository.setStarred(primary.id, true)
                }
                repository.deleteContacts(others.map { it.id }.toSet())
                emitMessage(appContext.getString(R.string.duplicates_merged, details.size))
                refreshAll(silent = true)
            } else {
                emitMessage(appContext.getString(R.string.contact_save_failed))
            }
            _uiState.update { it.copy(isSaving = false) }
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

        // 2. Same normalized phone number (last 7+ digits) among remaining contacts
        val byPhone = HashMap<String, MutableList<ContactSummary>>()
        for (c in contacts) {
            if (c.id in usedIds) continue
            for (phone in c.allPhones) {
                val digits = phone.filter(Char::isDigit)
                if (digits.length >= 7) {
                    val key = if (digits.length > 10) digits.takeLast(10) else digits
                    val list = byPhone.getOrPut(key) { ArrayList() }
                    if (list.none { it.id == c.id }) list.add(c)
                }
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
