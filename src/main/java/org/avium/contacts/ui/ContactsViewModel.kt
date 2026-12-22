/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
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
import org.avium.contacts.data.EmailEntry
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
    data class ShareVCard(val uri: Uri, val subject: String) : ContactsEffect
    data class ShowMessage(val message: String) : ContactsEffect
    data object FinishActivity : ContactsEffect
}

data class ContactsUiState(
    val hasPermissions: Boolean = false,
    val isLoading: Boolean = true,
    val contacts: List<ContactSummary> = emptyList(),
    val accounts: List<ContactAccount> = emptyList(),
    val groups: List<ContactGroup> = emptyList(),
    val searchQuery: String = "",
    val accountFilter: AccountFilter = AccountFilter.All,
    val isSelectionMode: Boolean = false,
    val selectedContactIds: Set<Long> = emptySet(),
    val pickMode: PickMode = PickMode.NONE,
    val launchedForExternalAction: Boolean = false,
    val screen: ContactsScreen = ContactsScreen.Home,
    val activeDetail: ContactDetail? = null,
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

            val byPickMode = when (pickMode) {
                PickMode.PHONE -> byFilter.filter { it.hasPhoneNumber || it.allPhones.isNotEmpty() }
                PickMode.EMAIL -> byFilter.filter { it.allEmails.isNotEmpty() }
                else -> byFilter
            }

            val q = searchQuery.trim()
            if (q.isEmpty()) return byPickMode
            val qDigits = q.filter { it.isDigit() }

            return byPickMode.filter { c ->
                c.displayName.contains(q, ignoreCase = true) ||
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
                        screen = ContactsScreen.Home,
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
                        dataUri.lastPathSegment?.endsWith(".vcf", ignoreCase = true) == true
                    if (isVCard) {
                        importVCardFromUri(dataUri)
                        return
                    }
                    scope.launch {
                        val cid = repository.resolveContactIdFromUri(dataUri)
                        if (cid != null) {
                            _uiState.update { it.copy(launchedForExternalAction = true, pickMode = PickMode.NONE) }
                            openDetail(cid, null)
                        }
                    }
                }
            }

            Intent.ACTION_EDIT -> {
                if (dataUri != null) {
                    scope.launch {
                        val cid = repository.resolveContactIdFromUri(dataUri)
                        if (cid != null) {
                            _uiState.update { it.copy(launchedForExternalAction = true, pickMode = PickMode.NONE) }
                            val detail = repository.loadContactDetail(cid)
                            if (detail != null) {
                                _uiState.update {
                                    it.copy(
                                        activeDetail = detail,
                                        screen = ContactsScreen.Editor(
                                            initialDraft = detail.toDraft(),
                                            returnToDetailId = detail.id,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Intent.ACTION_INSERT, Intent.ACTION_INSERT_OR_EDIT -> {
                val prefilledDraft = extractInsertDraft(intent)
                _uiState.update {
                    it.copy(
                        launchedForExternalAction = true,
                        pickMode = PickMode.NONE,
                        screen = ContactsScreen.Editor(
                            initialDraft = prefilledDraft,
                            returnToDetailId = null,
                        ),
                    )
                }
            }
        }
    }

    private fun detectPickMode(intent: Intent): PickMode {
        val type = (intent.type ?: runCatching { intent.resolveType(appContext) }.getOrNull()).orEmpty()
        val dataStr = intent.dataString.orEmpty()
        return when {
            type.contains("phone", ignoreCase = true) || dataStr.contains("phones") -> PickMode.PHONE
            type.contains("email", ignoreCase = true) || dataStr.contains("emails") -> PickMode.EMAIL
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
                val type = intent.getIntExtra(typeKey, Phone.TYPE_MOBILE)
                phones.add(PhoneEntry(number = num, type = type))
            }
        }
        addPhone(ContactsContract.Intents.Insert.PHONE, ContactsContract.Intents.Insert.PHONE_TYPE)
        addPhone(ContactsContract.Intents.Insert.SECONDARY_PHONE, ContactsContract.Intents.Insert.SECONDARY_PHONE_TYPE)
        addPhone(ContactsContract.Intents.Insert.TERTIARY_PHONE, ContactsContract.Intents.Insert.TERTIARY_PHONE_TYPE)
        if (phones.isEmpty()) phones.add(PhoneEntry(number = ""))

        val emails = mutableListOf<EmailEntry>()
        fun addEmail(extraKey: String, typeKey: String) {
            val addr = intent.getStringExtra(extraKey)?.trim().orEmpty()
            if (addr.isNotEmpty()) {
                val type = intent.getIntExtra(typeKey, Email.TYPE_HOME)
                emails.add(EmailEntry(address = addr, type = type))
            }
        }
        addEmail(ContactsContract.Intents.Insert.EMAIL, ContactsContract.Intents.Insert.EMAIL_TYPE)
        addEmail(ContactsContract.Intents.Insert.SECONDARY_EMAIL, ContactsContract.Intents.Insert.SECONDARY_EMAIL_TYPE)
        addEmail(ContactsContract.Intents.Insert.TERTIARY_EMAIL, ContactsContract.Intents.Insert.TERTIARY_EMAIL_TYPE)
        if (emails.isEmpty()) emails.add(EmailEntry(address = ""))

        val postal = intent.getStringExtra(ContactsContract.Intents.Insert.POSTAL)?.trim().orEmpty()
        val addresses = if (postal.isNotEmpty()) {
            val postalType = intent.getIntExtra(
                ContactsContract.Intents.Insert.POSTAL_TYPE,
                StructuredPostal.TYPE_HOME,
            )
            listOf(AddressEntry(formattedAddress = postal, type = postalType))
        } else {
            emptyList()
        }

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
            val accounts = repository.loadAccounts()
            val groups = repository.loadGroups()
            _uiState.update { state ->
                val validIds = contacts.map { it.id }.toSet()
                state.copy(
                    isLoading = false,
                    contacts = contacts,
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
        _uiState.update { it.copy(accountFilter = filter) }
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
        _uiState.update {
            it.copy(
                screen = targetScreen,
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
        _uiState.update {
            it.copy(
                screen = ContactsScreen.Editor(
                    initialDraft = ContactDraft(
                        accountName = initialAccName,
                        accountType = initialAccType,
                        selectedGroupIds = initialGroups,
                    ),
                    returnToDetailId = null,
                ),
            )
        }
    }

    fun openEditContact(detail: ContactDetail) {
        _uiState.update {
            it.copy(
                screen = ContactsScreen.Editor(
                    initialDraft = detail.toDraft(),
                    returnToDetailId = detail.id,
                ),
            )
        }
    }

    fun navigateBack(): Boolean {
        val state = _uiState.value
        return when (val current = state.screen) {
            is ContactsScreen.Editor -> {
                if (current.returnToDetailId != null) {
                    openDetail(current.returnToDetailId, state.activeDetail?.lookupKey)
                    true
                } else if (state.launchedForExternalAction) {
                    _effects.tryEmit(ContactsEffect.FinishActivity)
                    true
                } else {
                    _uiState.update { it.copy(screen = ContactsScreen.Home) }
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
        _uiState.update { it.copy(isSaving = true) }
        scope.launch {
            val result = repository.saveContact(draft)
            _uiState.update { it.copy(isSaving = false) }
            result.onSuccess { savedId ->
                emitMessage(appContext.getString(R.string.contact_saved))
                refreshAll(silent = true)
                if (savedId > 0L) {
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
                _uiState.update { it.copy(screen = ContactsScreen.Home, activeDetail = null) }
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
            }
        }
    }

    fun createGroup(title: String, onCreated: ((Long) -> Unit)? = null) {
        val filter = _uiState.value.accountFilter
        val accName = (filter as? AccountFilter.Account)?.name
        val accType = (filter as? AccountFilter.Account)?.type
        scope.launch {
            val id = repository.createGroup(title, accName, accType)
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

    suspend fun compressPickedPhoto(uri: Uri): ByteArray? {
        return PhotoCache.compressUriForContactPhoto(appContext, uri)
    }

    fun emitMessage(message: String) {
        _effects.tryEmit(ContactsEffect.ShowMessage(message))
    }
}
