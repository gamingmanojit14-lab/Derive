package com.example.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import com.example.auth.DriveAuthManager
import com.example.auth.DriveTokenResult
import com.example.data.AccountAuthStatus
import com.example.data.ConnectedAccount
import com.example.data.ConsentRequiredException
import com.example.data.DriveImageLoaderFactory
import com.example.data.DriveRepository
import com.example.data.PhotoDateSection
import com.example.data.UploadStatus
import com.example.data.UploadTaskItem
import com.example.data.VaultPhoto
import com.example.firebase.SavedDriveAccount
import com.example.firebase.UserVaultRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class VaultTab {
    PHOTOS,
    ACCOUNTS
}

sealed interface CloudSyncState {
    data object Loading : CloudSyncState
    data class Success(val accounts: List<SavedDriveAccount>) : CloudSyncState
    data class Error(val message: String) : CloudSyncState
}

data class PhotoVaultUiState(
    val signedInEmail: String? = null,
    val signedInDisplayName: String? = null,
    val accounts: List<ConnectedAccount> = emptyList(),
    val selectedAccountEmail: String? = null, // null = All connected Drives (unified Google Photos feed)
    val selectedTab: VaultTab = VaultTab.PHOTOS,
    val photosByAccount: Map<String, List<VaultPhoto>> = emptyMap(),
    val visibleSections: List<PhotoDateSection> = emptyList(),
    val visiblePhotosFlat: List<VaultPhoto> = emptyList(),
    val isLoadingPhotos: Boolean = false,
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val uploadQueue: List<UploadTaskItem> = emptyList(),
    val isUploadInProgress: Boolean = false,
    val showUploadSummarySheet: Boolean = false,
    val pendingUploadUris: List<Uri> = emptyList(),
    val viewerPhotoIndex: Int? = null,
    val isAccountSwitcherOpen: Boolean = false,
    val pendingConsentIntent: Intent? = null,
    val cloudSyncError: String? = null,
    val snackbarMessage: String? = null
) {
    val activeAccount: ConnectedAccount?
        get() = selectedAccountEmail?.let { email -> accounts.find { it.email == email } }
            ?: accounts.firstOrNull { it.authStatus == AccountAuthStatus.READY }
            ?: accounts.firstOrNull()

    val readyAccounts: List<ConnectedAccount>
        get() = accounts.filter { it.authStatus == AccountAuthStatus.READY }
}

class PhotoVaultViewModel(
    appContext: Context,
    private val vaultRepository: UserVaultRepository,
    private val currentUserId: String,
    private val primaryUserEmail: String?,
    private val primaryUserName: String?
) : ViewModel() {

    private val context = appContext.applicationContext
    val authManager = DriveAuthManager(context)
    private val repository = DriveRepository(context, authManager)
    val imageLoader: ImageLoader = DriveImageLoaderFactory.create(context, authManager)

    private val _uiState = MutableStateFlow(
        PhotoVaultUiState(
            signedInEmail = primaryUserEmail,
            signedInDisplayName = primaryUserName
        )
    )
    val uiState: StateFlow<PhotoVaultUiState> = _uiState.asStateFlow()

    private var pendingConsentEmail: String? = null
    private var consentChainCount = 0
    private val removedAccountEmails = mutableSetOf<String>()
    private var cloudObserverJob: Job? = null

    init {
        if (!primaryUserEmail.isNullOrBlank()) {
            authManager.rememberAccount(primaryUserEmail)
        }
        ensureFirebaseUserProfile()
        startObservingCloudDriveAccounts()
        refreshDeviceAccounts()
    }

    private fun ensureFirebaseUserProfile() {
        val firebaseUser = Firebase.auth.currentUser
        if (firebaseUser != null && firebaseUser.uid == currentUserId) {
            viewModelScope.launch {
                vaultRepository.ensureUserProfile(firebaseUser)
            }
        }
    }

    private fun startObservingCloudDriveAccounts() {
        cloudObserverJob?.cancel()
        cloudObserverJob = viewModelScope.launch {
            vaultRepository.observeSavedDriveAccounts(currentUserId)
                .map<List<SavedDriveAccount>, CloudSyncState> { CloudSyncState.Success(it) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "Error observing saved Drive accounts", rootError)
                    emit(CloudSyncState.Error(rootError.localizedMessage ?: "Cloud sync unavailable"))
                }
                .collect { syncState ->
                    when (syncState) {
                        is CloudSyncState.Loading -> Unit
                        is CloudSyncState.Error -> {
                            _uiState.update { it.copy(cloudSyncError = syncState.message) }
                        }
                        is CloudSyncState.Success -> {
                            _uiState.update { it.copy(cloudSyncError = null) }
                            mergeSavedCloudAccounts(syncState.accounts)
                        }
                    }
                }
        }
    }

    private fun mergeSavedCloudAccounts(savedAccounts: List<SavedDriveAccount>) {
        if (savedAccounts.isEmpty()) return
        val newEmailsToAuthorize = mutableListOf<String>()

        _uiState.update { state ->
            val currentByEmail = state.accounts.associateBy { it.email }.toMutableMap()
            for (saved in savedAccounts) {
                val email = saved.email.trim()
                if (email.isEmpty() || removedAccountEmails.contains(email)) continue
                authManager.rememberAccount(email)
                val existing = currentByEmail[email]
                if (existing == null) {
                    currentByEmail[email] = ConnectedAccount(
                        email = email,
                        displayName = saved.displayName,
                        avatarUrl = saved.avatarUrl,
                        quotaUsedBytes = saved.quotaUsedBytes,
                        quotaLimitBytes = saved.quotaLimitBytes.takeIf { it > 0L }
                            ?: ConnectedAccount.DEFAULT_QUOTA_LIMIT_BYTES,
                        authStatus = AccountAuthStatus.IDLE
                    )
                    newEmailsToAuthorize.add(email)
                }
            }
            state.copy(accounts = currentByEmail.values.sortedBy { it.email })
        }

        newEmailsToAuthorize.forEach { email ->
            authorizeAndSyncAccount(email, promptConsentIfNeeded = false)
        }
    }

    fun prepareForSignOut() {
        cloudObserverJob?.cancel()
        cloudObserverJob = null
    }

    fun refreshDeviceAccounts() {
        val discovered = authManager.discoverDeviceGoogleAccounts().toMutableSet()
        if (!primaryUserEmail.isNullOrBlank() && !removedAccountEmails.contains(primaryUserEmail)) {
            discovered.add(primaryUserEmail)
        }
        val emails = discovered.filterNot { removedAccountEmails.contains(it) }.sorted()
        val existingByEmail = _uiState.value.accounts.associateBy { it.email }

        val merged = emails.map { email ->
            existingByEmail[email] ?: ConnectedAccount(email = email)
        }

        val currentSelection = _uiState.value.selectedAccountEmail
        val nextSelection = if (currentSelection != null && merged.any { it.email == currentSelection }) {
            currentSelection
        } else {
            null
        }

        _uiState.update {
            it.copy(
                accounts = merged,
                selectedAccountEmail = nextSelection
            )
        }

        merged.forEach { account ->
            if (account.authStatus == AccountAuthStatus.IDLE) {
                val visible = authManager.isAccountVisibleToApp(account.email)
                authorizeAndSyncAccount(account.email, promptConsentIfNeeded = visible)
            }
        }
        recomputeVisibleGallery()
    }

    fun createChooseAccountIntent(): Intent = authManager.createChooseAccountIntent()

    fun onAccountChosenFromPicker(email: String?) {
        val clean = email?.trim().orEmpty()
        if (clean.isEmpty()) return
        removedAccountEmails.remove(clean)
        authManager.rememberAccount(clean)
        refreshDeviceAccounts()
        _uiState.update { it.copy(isAccountSwitcherOpen = false) }
        authorizeAndSyncAccount(clean, promptConsentIfNeeded = true)
    }

    fun selectTab(tab: VaultTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun openAccountSwitcher() {
        _uiState.update { it.copy(isAccountSwitcherOpen = true) }
    }

    fun dismissAccountSwitcher() {
        _uiState.update { it.copy(isAccountSwitcherOpen = false) }
    }

    fun selectAccountFilter(email: String?) {
        _uiState.update {
            it.copy(
                selectedAccountEmail = email,
                isAccountSwitcherOpen = false
            )
        }
        recomputeVisibleGallery()

        if (email != null) {
            val acc = _uiState.value.accounts.find { it.email == email }
            if (acc != null && acc.authStatus != AccountAuthStatus.READY && acc.authStatus != AccountAuthStatus.AUTHORIZING) {
                authorizeAndSyncAccount(email, promptConsentIfNeeded = true)
            }
        }
    }

    fun disconnectAccount(email: String) {
        removedAccountEmails.add(email)
        authManager.forgetAccount(email)
        _uiState.update { state ->
            val remaining = state.accounts.filterNot { it.email == email }
            val nextSelection = if (state.selectedAccountEmail == email) null else state.selectedAccountEmail
            state.copy(
                accounts = remaining,
                selectedAccountEmail = nextSelection,
                photosByAccount = state.photosByAccount - email,
                snackbarMessage = "Disconnected $email"
            )
        }
        recomputeVisibleGallery()
        viewModelScope.launch {
            vaultRepository.removeDriveAccount(currentUserId, email)
        }
    }

    fun authorizeAndSyncAccount(
        email: String,
        promptConsentIfNeeded: Boolean = true,
        fromConsentFlow: Boolean = false
    ) {
        val currentStatus = _uiState.value.accounts.find { it.email == email }?.authStatus
        if (currentStatus == AccountAuthStatus.AUTHORIZING) return
        if (!fromConsentFlow) {
            consentChainCount = 0
        }

        viewModelScope.launch {
            updateAccount(email) {
                it.copy(authStatus = AccountAuthStatus.AUTHORIZING, errorMessage = null)
            }

            when (val tokenRes = authManager.getAccessToken(email)) {
                is DriveTokenResult.Success -> {
                    consentChainCount = 0
                    syncAccountDriveData(email)
                }
                is DriveTokenResult.ConsentRequired -> {
                    updateAccount(email) {
                        it.copy(
                            authStatus = AccountAuthStatus.CONSENT_REQUIRED,
                            errorMessage = "Tap Authorize to grant Google Drive access"
                        )
                    }
                    if (promptConsentIfNeeded && _uiState.value.pendingConsentIntent == null) {
                        pendingConsentEmail = email
                        _uiState.update { it.copy(pendingConsentIntent = tokenRes.consentIntent) }
                    }
                }
                is DriveTokenResult.Error -> {
                    updateAccount(email) {
                        it.copy(
                            authStatus = AccountAuthStatus.ERROR,
                            errorMessage = tokenRes.message
                        )
                    }
                }
            }
        }
    }

    fun consumePendingConsentIntent() {
        _uiState.update { it.copy(pendingConsentIntent = null) }
    }

    fun onConsentResult(approved: Boolean, chosenEmail: String? = null) {
        val email = chosenEmail?.trim()?.takeIf { it.isNotEmpty() } ?: pendingConsentEmail
        pendingConsentEmail = null
        if (email.isNullOrBlank()) return

        if (approved) {
            authManager.rememberAccount(email)
            consentChainCount += 1
            authorizeAndSyncAccount(
                email = email,
                promptConsentIfNeeded = consentChainCount < 2,
                fromConsentFlow = true
            )
        } else {
            consentChainCount = 0
            updateAccount(email) {
                it.copy(
                    authStatus = AccountAuthStatus.CONSENT_REQUIRED,
                    errorMessage = "Google Drive permission was declined."
                )
            }
            showSnackbar("Drive consent declined for $email")
        }
    }

    fun refreshVisibleDrives() {
        val targetEmail = _uiState.value.selectedAccountEmail
        val targets = if (targetEmail != null) {
            listOf(targetEmail)
        } else {
            _uiState.value.readyAccounts.map { it.email }
        }
        if (targets.isEmpty()) {
            refreshDeviceAccounts()
            return
        }
        targets.forEach { email ->
            authorizeAndSyncAccount(email, promptConsentIfNeeded = true)
        }
    }

    private suspend fun syncAccountDriveData(email: String) {
        _uiState.update { it.copy(isLoadingPhotos = true) }

        var syncedAccount: ConnectedAccount? = null
        val aboutResult = repository.fetchAccountDetails(email)
        aboutResult.onSuccess { updated ->
            val readyAcc = updated.copy(
                email = email,
                authStatus = AccountAuthStatus.READY,
                errorMessage = null
            )
            syncedAccount = readyAcc
            updateAccount(email) { readyAcc }
        }.onFailure { err ->
            if (err is ConsentRequiredException) {
                updateAccount(email) {
                    it.copy(authStatus = AccountAuthStatus.CONSENT_REQUIRED)
                }
                if (_uiState.value.pendingConsentIntent == null) {
                    pendingConsentEmail = email
                    _uiState.update { it.copy(pendingConsentIntent = err.consentIntent) }
                }
                _uiState.update { it.copy(isLoadingPhotos = false) }
                return
            }
        }

        val photosResult = repository.fetchPhotos(email)
        photosResult.onSuccess { photos ->
            _uiState.update { state ->
                state.copy(
                    photosByAccount = state.photosByAccount + (email to photos),
                    isLoadingPhotos = false
                )
            }
            recomputeVisibleGallery()
            val accountToPersist = syncedAccount ?: _uiState.value.accounts.find { it.email == email }
            if (accountToPersist != null) {
                vaultRepository.upsertDriveAccount(currentUserId, accountToPersist, photos.size)
            }
        }.onFailure { err ->
            _uiState.update {
                it.copy(
                    isLoadingPhotos = false,
                    snackbarMessage = err.localizedMessage ?: "Failed to load Drive photos."
                )
            }
        }
    }

    fun toggleSearch(active: Boolean) {
        _uiState.update {
            it.copy(
                isSearchActive = active,
                searchQuery = if (active) it.searchQuery else ""
            )
        }
        recomputeVisibleGallery()
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        recomputeVisibleGallery()
    }

    fun onPhotosPickedForUpload(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (_uiState.value.readyAccounts.isEmpty()) {
            showSnackbar("Connect and authorize a Google account first.")
            openAccountSwitcher()
            return
        }
        _uiState.update { it.copy(pendingUploadUris = uris) }
    }

    fun dismissUploadTargetSheet() {
        _uiState.update { it.copy(pendingUploadUris = emptyList()) }
    }

    fun openUploadSummarySheet() {
        _uiState.update { it.copy(showUploadSummarySheet = true) }
    }

    fun dismissUploadSummarySheet() {
        _uiState.update { state ->
            state.copy(
                showUploadSummarySheet = false,
                uploadQueue = if (state.isUploadInProgress) state.uploadQueue else emptyList()
            )
        }
    }

    fun startUpload(
        uris: List<Uri>,
        targetEmail: String?,
        organizeInVaultFolder: Boolean
    ) {
        if (uris.isEmpty()) return
        _uiState.update { it.copy(pendingUploadUris = emptyList()) }

        viewModelScope.launch {
            val readyEmails = _uiState.value.readyAccounts.map { it.email }
            val initialTasks = uris.mapIndexed { idx, _ ->
                UploadTaskItem(
                    id = "${System.currentTimeMillis()}_$idx",
                    fileName = "Photo ${idx + 1}",
                    targetEmail = targetEmail ?: "",
                    status = UploadStatus.QUEUED
                )
            }
            _uiState.update {
                it.copy(
                    uploadQueue = initialTasks,
                    isUploadInProgress = true,
                    showUploadSummarySheet = false
                )
            }

            val addedBytesByEmail = mutableMapOf<String, Long>()
            var uploadedCount = 0
            var skippedCount = 0
            val touchedAccounts = mutableSetOf<String>()

            for ((index, uri) in uris.withIndex()) {
                val taskId = initialTasks[index].id

                updateUploadTask(taskId) {
                    it.copy(status = UploadStatus.CHECKING_DUPLICATE, progress = 0.1f)
                }

                val localInfo = repository.inspectLocalPhoto(uri)
                updateUploadTask(taskId) {
                    it.copy(fileName = localInfo.fileName)
                }

                val duplicateMatch = repository.findDuplicateAcrossDrives(
                    localInfo = localInfo,
                    connectedEmails = readyEmails,
                    cachedPhotosByAccount = _uiState.value.photosByAccount
                )

                if (duplicateMatch != null) {
                    skippedCount++
                    updateUploadTask(taskId) {
                        it.copy(
                            status = UploadStatus.SKIPPED_DUPLICATE,
                            duplicateInEmail = duplicateMatch.accountEmail,
                            targetEmail = duplicateMatch.accountEmail,
                            progress = 1f
                        )
                    }
                    continue
                }

                val resolvedEmail = targetEmail ?: pickMostFreeAccountEmail(addedBytesByEmail)
                if (resolvedEmail.isNullOrBlank()) {
                    updateUploadTask(taskId) {
                        it.copy(status = UploadStatus.FAILED, error = "No authorized Drive available")
                    }
                    continue
                }

                touchedAccounts.add(resolvedEmail)
                updateUploadTask(taskId) {
                    it.copy(
                        targetEmail = resolvedEmail,
                        status = UploadStatus.UPLOADING,
                        progress = 0.05f
                    )
                }

                val result = repository.uploadPhoto(
                    email = resolvedEmail,
                    localInfo = localInfo,
                    organizeInVaultFolder = organizeInVaultFolder
                ) { progress ->
                    updateUploadTask(taskId) {
                        it.copy(status = UploadStatus.UPLOADING, progress = progress)
                    }
                }

                result.onSuccess { uploadedPhoto ->
                    uploadedCount++
                    addedBytesByEmail[resolvedEmail] =
                        (addedBytesByEmail[resolvedEmail] ?: 0L) + localInfo.sizeBytes.coerceAtLeast(0L)

                    _uiState.update { state ->
                        val currentList = state.photosByAccount[resolvedEmail].orEmpty()
                        state.copy(
                            photosByAccount = state.photosByAccount + (resolvedEmail to (listOf(uploadedPhoto) + currentList))
                        )
                    }
                    recomputeVisibleGallery()

                    updateUploadTask(taskId) {
                        it.copy(
                            fileName = uploadedPhoto.name,
                            targetEmail = resolvedEmail,
                            status = UploadStatus.COMPLETED,
                            progress = 1f
                        )
                    }
                }.onFailure { err ->
                    updateUploadTask(taskId) {
                        it.copy(
                            status = UploadStatus.FAILED,
                            error = err.localizedMessage ?: "Upload failed"
                        )
                    }
                }
            }

            touchedAccounts.forEach { email ->
                syncAccountDriveData(email)
            }

            val summaryMsg = buildString {
                append("Uploaded $uploadedCount")
                if (skippedCount > 0) append(" • Skipped $skippedCount duplicate(s)")
            }

            _uiState.update {
                it.copy(
                    isUploadInProgress = false,
                    showUploadSummarySheet = true,
                    snackbarMessage = summaryMsg
                )
            }
        }
    }

    fun openPhotoViewer(photoIndex: Int) {
        _uiState.update { it.copy(viewerPhotoIndex = photoIndex) }
    }

    fun closePhotoViewer() {
        _uiState.update { it.copy(viewerPhotoIndex = null) }
    }

    fun deletePhoto(photo: VaultPhoto) {
        viewModelScope.launch {
            val result = repository.deletePhoto(photo)
            result.onSuccess {
                _uiState.update { state ->
                    val updatedList = state.photosByAccount[photo.accountEmail].orEmpty()
                        .filterNot { it.id == photo.id }
                    state.copy(
                        photosByAccount = state.photosByAccount + (photo.accountEmail to updatedList),
                        viewerPhotoIndex = null,
                        snackbarMessage = "Deleted ${photo.name}"
                    )
                }
                recomputeVisibleGallery()
                repository.fetchAccountDetails(photo.accountEmail).onSuccess { refreshed ->
                    val readyRefreshed = refreshed.copy(authStatus = AccountAuthStatus.READY)
                    updateAccount(photo.accountEmail) { readyRefreshed }
                    val remainingCount = _uiState.value.photosByAccount[photo.accountEmail]?.size ?: 0
                    vaultRepository.upsertDriveAccount(currentUserId, readyRefreshed, remainingCount)
                }
            }.onFailure { err ->
                showSnackbar(err.localizedMessage ?: "Unable to delete photo.")
            }
        }
    }

    fun downloadPhotoToDevice(photo: VaultPhoto) {
        viewModelScope.launch {
            showSnackbar("Saving ${photo.name} to Pictures/MultiDriveVault…")
            val result = repository.savePhotoToDevice(photo)
            result.onSuccess { fileName ->
                showSnackbar("Saved $fileName to device gallery")
            }.onFailure { err ->
                showSnackbar(err.localizedMessage ?: "Save failed.")
            }
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun showSnackbar(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    private fun pickMostFreeAccountEmail(addedBytesByEmail: Map<String, Long>): String? {
        return _uiState.value.readyAccounts.maxByOrNull { account ->
            account.freeBytes - (addedBytesByEmail[account.email] ?: 0L)
        }?.email
    }

    private fun updateAccount(email: String, transform: (ConnectedAccount) -> ConnectedAccount) {
        _uiState.update { state ->
            val updated = state.accounts.map { acc ->
                if (acc.email == email) transform(acc) else acc
            }
            state.copy(accounts = updated)
        }
    }

    private fun updateUploadTask(id: String, transform: (UploadTaskItem) -> UploadTaskItem) {
        _uiState.update { state ->
            state.copy(uploadQueue = state.uploadQueue.map { if (it.id == id) transform(it) else it })
        }
    }

    private fun recomputeVisibleGallery() {
        val state = _uiState.value
        val sourcePhotos = if (state.selectedAccountEmail != null) {
            state.photosByAccount[state.selectedAccountEmail].orEmpty()
        } else {
            state.photosByAccount.values.flatten()
        }

        val query = state.searchQuery.trim().lowercase(Locale.getDefault())
        val filtered = if (query.isEmpty()) {
            sourcePhotos
        } else {
            sourcePhotos.filter {
                it.name.lowercase(Locale.getDefault()).contains(query) ||
                    it.accountEmail.lowercase(Locale.getDefault()).contains(query)
            }
        }.sortedByDescending { it.createdTime.orEmpty() }

        val grouped = groupPhotosByDate(filtered)
        val flatOrdered = grouped.flatMap { it.photos }

        _uiState.update {
            it.copy(
                visibleSections = grouped,
                visiblePhotosFlat = flatOrdered
            )
        }
    }

    private fun groupPhotosByDate(photos: List<VaultPhoto>): List<PhotoDateSection> {
        if (photos.isEmpty()) return emptyList()
        val nowCal = Calendar.getInstance()
        val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val monthYearFormat = SimpleDateFormat("MMMM yyyy", Locale.getDefault())

        val buckets = linkedMapOf<String, MutableList<VaultPhoto>>()
        for (photo in photos) {
            val date = parseIsoTimestamp(photo.createdTime)
            val label = if (date == null) {
                "Earlier"
            } else {
                val cal = Calendar.getInstance().apply { time = date }
                when {
                    isSameDay(cal, nowCal) -> "Today"
                    isSameDay(cal, yesterdayCal) -> "Yesterday"
                    else -> monthYearFormat.format(date)
                }
            }
            buckets.getOrPut(label) { mutableListOf() }.add(photo)
        }

        return buckets.entries.map { PhotoDateSection(title = it.key, photos = it.value) }
    }

    private fun isSameDay(a: Calendar, b: Calendar): Boolean {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    private fun parseIsoTimestamp(iso: String?): Date? {
        if (iso.isNullOrBlank()) return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for (pattern in patterns) {
            runCatching {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                sdf.parse(iso)
            }.getOrNull()?.let { return it }
        }
        return null
    }

    private companion object {
        const val TAG = "PhotoVaultVM"
    }
}
