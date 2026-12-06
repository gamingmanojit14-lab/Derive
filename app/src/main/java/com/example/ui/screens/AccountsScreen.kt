package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.PersonAddAlt
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AccountAuthStatus
import com.example.data.ConnectedAccount
import com.example.ui.components.DriveStorageProgressBar
import com.example.ui.components.GmailAvatar
import com.example.ui.components.formatStorageBytes
import com.example.viewmodel.PhotoVaultUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsTopBar(
    onScanAccounts: () -> Unit,
    onAddAccount: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
                titleContentColor = MaterialTheme.colorScheme.onBackground
            ),
            title = {
                Text(
                    text = "Accounts & Storage",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            actions = {
                IconButton(
                    onClick = onScanAccounts,
                    modifier = Modifier.testTag("scan_accounts_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Scan device Google accounts"
                    )
                }
                IconButton(
                    onClick = onAddAccount,
                    modifier = Modifier.testTag("accounts_add_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PersonAddAlt,
                        contentDescription = stringResource(R.string.action_add_account)
                    )
                }
            }
        )
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        )
    }
}

@Composable
fun AccountsScreen(
    uiState: PhotoVaultUiState,
    onViewAccountPhotos: (String) -> Unit,
    onAuthorizeAccount: (String) -> Unit,
    onDisconnectAccount: (String) -> Unit,
    onAddAccount: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalUsed = uiState.readyAccounts.sumOf { it.quotaUsedBytes }
    val totalLimit = uiState.readyAccounts.sumOf { it.quotaLimitBytes }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!uiState.signedInEmail.isNullOrBlank()) {
            item(key = "firebase_session") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GmailAvatar(
                            email = uiState.signedInEmail,
                            avatarUrl = null,
                            size = 40.dp,
                            showGoogleRing = true
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = uiState.signedInDisplayName ?: "Signed-in Google Account",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = uiState.signedInEmail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onSignOut,
                            modifier = Modifier
                                .height(40.dp)
                                .testTag("accounts_sign_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Logout,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_sign_out))
                        }
                    }
                }
            }
        }
        item(key = "storage_summary") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.CloudQueue,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Combined Drive Storage",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "${formatStorageBytes(totalUsed)} of ${formatStorageBytes(totalLimit)}",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${uiState.readyAccounts.size} of ${uiState.accounts.size} Gmail account(s) authorized",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    DriveStorageProgressBar(
                        usedBytes = totalUsed,
                        limitBytes = totalLimit.coerceAtLeast(1L)
                    )
                }
            }
        }

        if (uiState.accounts.isEmpty()) {
            item(key = "no_accounts") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "No Gmail accounts connected",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Select an account logged into your phone to authorize Drive access.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = onAddAccount,
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text(stringResource(R.string.action_add_account))
                        }
                    }
                }
            }
        } else {
            items(uiState.accounts, key = { it.email }) { account ->
                val photoCount = uiState.photosByAccount[account.email]?.size ?: 0
                AccountStorageCard(
                    account = account,
                    photoCount = photoCount,
                    isSelected = uiState.selectedAccountEmail == account.email,
                    onViewPhotos = { onViewAccountPhotos(account.email) },
                    onAuthorize = { onAuthorizeAccount(account.email) },
                    onDisconnect = { onDisconnectAccount(account.email) }
                )
            }
        }
    }
}

@Composable
private fun AccountStorageCard(
    account: ConnectedAccount,
    photoCount: Int,
    isSelected: Boolean,
    onViewPhotos: () -> Unit,
    onAuthorize: () -> Unit,
    onDisconnect: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GmailAvatar(
                    email = account.email,
                    avatarUrl = account.avatarUrl,
                    size = 42.dp,
                    showGoogleRing = isSelected
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = account.displayName ?: account.email.substringBefore("@"),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = account.email,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            when (account.authStatus) {
                AccountAuthStatus.READY -> {
                    DriveStorageProgressBar(
                        usedBytes = account.quotaUsedBytes,
                        limitBytes = account.quotaLimitBytes
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "$photoCount photo(s) in Drive",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AccountAuthStatus.AUTHORIZING -> {
                    Text(
                        text = "Authorizing Google Drive access…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                else -> {
                    Text(
                        text = account.errorMessage ?: "Google Drive consent required",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (account.authStatus == AccountAuthStatus.READY) {
                    FilledTonalButton(
                        onClick = onViewPhotos,
                        modifier = Modifier.height(40.dp)
                    ) {
                        Text("View photos")
                    }
                    OutlinedButton(
                        onClick = onAuthorize,
                        modifier = Modifier.height(40.dp)
                    ) {
                        Text("Sync")
                    }
                } else {
                    Button(
                        onClick = onAuthorize,
                        modifier = Modifier.height(40.dp)
                    ) {
                        Text(stringResource(R.string.action_authorize_drive))
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(
                    onClick = onDisconnect,
                    modifier = Modifier.height(40.dp)
                ) {
                    Text("Remove", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
