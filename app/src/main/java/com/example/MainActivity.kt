package com.example

import android.accounts.AccountManager
import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.screens.AccountSwitcherSheet
import com.example.ui.screens.AccountsScreen
import com.example.ui.screens.AccountsTopBar
import com.example.ui.screens.GalleryScreen
import com.example.ui.screens.PhotoViewerScreen
import com.example.ui.screens.PhotosTopBar
import com.example.ui.screens.UploadSummarySheet
import com.example.ui.screens.UploadTargetSheet
import com.example.ui.theme.PhotoVaultTheme
import com.example.viewmodel.PhotoVaultViewModel
import com.example.viewmodel.VaultTab

class MainActivity : ComponentActivity() {

    private val viewModel: PhotoVaultViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            PhotoVaultTheme {
                PhotoVaultApp(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun PhotoVaultApp(viewModel: PhotoVaultViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.onConsentResult(result.resultCode == Activity.RESULT_OK)
    }

    val accountPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val email = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
            viewModel.onAccountChosenFromPicker(email)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onPhotosPickedForUpload(uris)
        }
    }

    LaunchedEffect(uiState.pendingConsentIntent) {
        val intent = uiState.pendingConsentIntent ?: return@LaunchedEffect
        viewModel.consumePendingConsentIntent()
        consentLauncher.launch(intent)
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    val launchPhotoPicker = {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    val launchAccountPicker = {
        accountPickerLauncher.launch(viewModel.createChooseAccountIntent())
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                when (uiState.selectedTab) {
                    VaultTab.PHOTOS -> PhotosTopBar(
                        uiState = uiState,
                        onToggleSearch = viewModel::toggleSearch,
                        onSearchQueryChange = viewModel::updateSearchQuery,
                        onRefreshClick = viewModel::refreshVisibleDrives,
                        onAvatarClick = viewModel::openAccountSwitcher
                    )
                    VaultTab.ACCOUNTS -> AccountsTopBar(
                        onScanAccounts = viewModel::refreshDeviceAccounts,
                        onAddAccount = launchAccountPicker
                    )
                }
            },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        tonalElevation = 0.dp
                    ) {
                        NavigationBarItem(
                            selected = uiState.selectedTab == VaultTab.PHOTOS,
                            onClick = { viewModel.selectTab(VaultTab.PHOTOS) },
                            icon = {
                                Icon(
                                    imageVector = if (uiState.selectedTab == VaultTab.PHOTOS) {
                                        Icons.Filled.PhotoLibrary
                                    } else {
                                        Icons.Outlined.PhotoLibrary
                                    },
                                    contentDescription = stringResource(R.string.nav_photos)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_photos)) },
                            modifier = Modifier.testTag("nav_photos")
                        )
                        NavigationBarItem(
                            selected = uiState.selectedTab == VaultTab.ACCOUNTS,
                            onClick = { viewModel.selectTab(VaultTab.ACCOUNTS) },
                            icon = {
                                Icon(
                                    imageVector = if (uiState.selectedTab == VaultTab.ACCOUNTS) {
                                        Icons.Filled.ManageAccounts
                                    } else {
                                        Icons.Outlined.ManageAccounts
                                    },
                                    contentDescription = stringResource(R.string.nav_accounts)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_accounts)) },
                            modifier = Modifier.testTag("nav_accounts")
                        )
                    }
                }
            },
            floatingActionButton = {
                FloatingActionButton(
                    onClick = launchPhotoPicker,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.testTag("upload_fab")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.action_upload_photos)
                    )
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Spacer(modifier = Modifier.weight(0.1f))
                        NavigationRailItem(
                            selected = uiState.selectedTab == VaultTab.PHOTOS,
                            onClick = { viewModel.selectTab(VaultTab.PHOTOS) },
                            icon = {
                                Icon(
                                    imageVector = if (uiState.selectedTab == VaultTab.PHOTOS) {
                                        Icons.Filled.PhotoLibrary
                                    } else {
                                        Icons.Outlined.PhotoLibrary
                                    },
                                    contentDescription = stringResource(R.string.nav_photos)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_photos)) },
                            modifier = Modifier.testTag("rail_photos")
                        )
                        NavigationRailItem(
                            selected = uiState.selectedTab == VaultTab.ACCOUNTS,
                            onClick = { viewModel.selectTab(VaultTab.ACCOUNTS) },
                            icon = {
                                Icon(
                                    imageVector = if (uiState.selectedTab == VaultTab.ACCOUNTS) {
                                        Icons.Filled.ManageAccounts
                                    } else {
                                        Icons.Outlined.ManageAccounts
                                    },
                                    contentDescription = stringResource(R.string.nav_accounts)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_accounts)) },
                            modifier = Modifier.testTag("rail_accounts")
                        )
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                when (uiState.selectedTab) {
                    VaultTab.PHOTOS -> GalleryScreen(
                        uiState = uiState,
                        imageLoader = viewModel.imageLoader,
                        onPhotoClick = viewModel::openPhotoViewer,
                        onAddAccountClick = launchAccountPicker,
                        onAuthorizeAccountClick = { email ->
                            viewModel.authorizeAndSyncAccount(email, promptConsentIfNeeded = true)
                        },
                        onPickPhotosClick = launchPhotoPicker,
                        onOpenUploadSummary = viewModel::openUploadSummarySheet,
                        modifier = Modifier.weight(1f)
                    )
                    VaultTab.ACCOUNTS -> AccountsScreen(
                        uiState = uiState,
                        onViewAccountPhotos = { email ->
                            viewModel.selectAccountFilter(email)
                            viewModel.selectTab(VaultTab.PHOTOS)
                        },
                        onAuthorizeAccount = { email ->
                            viewModel.authorizeAndSyncAccount(email, promptConsentIfNeeded = true)
                        },
                        onDisconnectAccount = viewModel::disconnectAccount,
                        onAddAccount = launchAccountPicker,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (uiState.isAccountSwitcherOpen) {
            AccountSwitcherSheet(
                accounts = uiState.accounts,
                selectedAccountEmail = uiState.selectedAccountEmail,
                onSelectAccount = viewModel::selectAccountFilter,
                onAuthorizeAccount = { email ->
                    viewModel.authorizeAndSyncAccount(email, promptConsentIfNeeded = true)
                },
                onAddAccount = {
                    viewModel.dismissAccountSwitcher()
                    launchAccountPicker()
                },
                onDismiss = viewModel::dismissAccountSwitcher
            )
        }

        if (uiState.pendingUploadUris.isNotEmpty()) {
            UploadTargetSheet(
                selectedUris = uiState.pendingUploadUris,
                readyAccounts = uiState.readyAccounts,
                defaultAccountEmail = uiState.selectedAccountEmail,
                onConfirmUpload = { targetEmail, organizeInFolder ->
                    viewModel.startUpload(
                        uris = uiState.pendingUploadUris,
                        targetEmail = targetEmail,
                        organizeInVaultFolder = organizeInFolder
                    )
                },
                onDismiss = viewModel::dismissUploadTargetSheet
            )
        }

        if (uiState.showUploadSummarySheet && uiState.uploadQueue.isNotEmpty()) {
            UploadSummarySheet(
                tasks = uiState.uploadQueue,
                isUploadInProgress = uiState.isUploadInProgress,
                onDismiss = viewModel::dismissUploadSummarySheet
            )
        }

        val viewerIndex = uiState.viewerPhotoIndex
        if (viewerIndex != null && uiState.visiblePhotosFlat.isNotEmpty()) {
            PhotoViewerScreen(
                photos = uiState.visiblePhotosFlat,
                initialIndex = viewerIndex,
                imageLoader = viewModel.imageLoader,
                onDownloadClick = viewModel::downloadPhotoToDevice,
                onDeleteClick = viewModel::deletePhoto,
                onDismiss = viewModel::closePhotoViewer
            )
        }
    }
}
