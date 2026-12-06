package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.PersonAddAlt
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.AccountAuthStatus
import com.example.data.DriveImageLoaderFactory
import com.example.data.VaultPhoto
import com.example.ui.components.GmailAvatar
import com.example.ui.components.UploadProgressBanner
import com.example.ui.components.avatarColorForEmail
import com.example.viewmodel.PhotoVaultUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotosTopBar(
    uiState: PhotoVaultUiState,
    onToggleSearch: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onRefreshClick: () -> Unit,
    onAvatarClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
                titleContentColor = MaterialTheme.colorScheme.onBackground
            ),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_app_logo),
                        contentDescription = stringResource(R.string.app_name),
                        modifier = Modifier.size(28.dp)
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.top_bar_photos),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1
                        )
                        val subtitle = when {
                            uiState.selectedAccountEmail != null -> uiState.selectedAccountEmail
                            uiState.readyAccounts.isNotEmpty() ->
                                "${uiState.readyAccounts.size} connected Drives"
                            else -> null
                        }
                        if (subtitle != null) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            actions = {
                IconButton(
                    onClick = { onToggleSearch(!uiState.isSearchActive) },
                    modifier = Modifier.testTag("search_toggle_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = stringResource(R.string.action_search_photos)
                    )
                }
                IconButton(
                    onClick = onRefreshClick,
                    modifier = Modifier.testTag("sync_drive_button")
                ) {
                    if (uiState.isLoadingPhotos) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.action_sync_drive)
                        )
                    }
                }
                IconButton(
                    onClick = onAvatarClick,
                    modifier = Modifier.testTag("account_avatar_button")
                ) {
                    val active = uiState.activeAccount
                    GmailAvatar(
                        email = active?.email ?: "G",
                        avatarUrl = active?.avatarUrl,
                        size = 32.dp,
                        showGoogleRing = true
                    )
                }
            }
        )

        AnimatedVisibility(visible = uiState.isSearchActive) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (uiState.searchQuery.isEmpty()) {
                            Text(
                                text = "Search photos or Gmail Drive…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        BasicTextField(
                            value = uiState.searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("search_input_field")
                        )
                    }
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChange("") },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Clear search",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        )
    }
}

@Composable
fun GalleryScreen(
    uiState: PhotoVaultUiState,
    imageLoader: ImageLoader,
    onPhotoClick: (Int) -> Unit,
    onAddAccountClick: () -> Unit,
    onAuthorizeAccountClick: (String) -> Unit,
    onPickPhotosClick: () -> Unit,
    onOpenUploadSummary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    Column(modifier = modifier.fillMaxSize()) {
        UploadProgressBanner(
            tasks = uiState.uploadQueue,
            isUploadInProgress = uiState.isUploadInProgress,
            onOpenSummaryClick = onOpenUploadSummary
        )

        when {
            uiState.accounts.isEmpty() -> {
                EmptyVaultState(
                    title = stringResource(R.string.empty_accounts_title),
                    subtitle = stringResource(R.string.empty_accounts_body),
                    primaryLabel = stringResource(R.string.action_add_account),
                    onPrimaryClick = onAddAccountClick,
                    icon = {
                        Icon(
                            imageVector = Icons.Outlined.PersonAddAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp)
                        )
                    }
                )
            }
            uiState.visibleSections.isEmpty() && !uiState.isLoadingPhotos -> {
                val needsAuthAccount = uiState.accounts.firstOrNull {
                    it.authStatus == AccountAuthStatus.CONSENT_REQUIRED ||
                        it.authStatus == AccountAuthStatus.ERROR
                }
                if (needsAuthAccount != null && uiState.readyAccounts.isEmpty()) {
                    EmptyVaultState(
                        title = "Google Drive permission needed",
                        subtitle = needsAuthAccount.errorMessage
                            ?: "Authorize ${needsAuthAccount.email} to view and back up photos.",
                        primaryLabel = stringResource(R.string.action_authorize_drive),
                        onPrimaryClick = { onAuthorizeAccountClick(needsAuthAccount.email) },
                        secondaryLabel = stringResource(R.string.action_add_account),
                        onSecondaryClick = onAddAccountClick,
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    )
                } else {
                    EmptyVaultState(
                        title = stringResource(R.string.empty_photos_title),
                        subtitle = stringResource(R.string.empty_photos_body),
                        primaryLabel = stringResource(R.string.action_upload_photos),
                        onPrimaryClick = onPickPhotosClick,
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.AddPhotoAlternate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    )
                }
            }
            else -> {
                val flatLookup = uiState.visiblePhotosFlat
                    .mapIndexed { idx, p -> "${p.accountEmail}::${p.id}" to idx }
                    .toMap()

                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 114.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("photo_gallery_grid")
                ) {
                    uiState.visibleSections.forEach { section ->
                        item(
                            key = "header_${section.title}",
                            span = { GridItemSpan(maxLineSpan) }
                        ) {
                            Text(
                                text = section.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                            )
                        }

                        itemsIndexed(
                            items = section.photos,
                            key = { _, item -> "${item.accountEmail}::${item.id}" }
                        ) { _, photo ->
                            val flatIdx = flatLookup["${photo.accountEmail}::${photo.id}"] ?: 0
                            PhotoGridTile(
                                photo = photo,
                                showAccountDot = uiState.selectedAccountEmail == null,
                                imageLoader = imageLoader,
                                context = context,
                                onClick = { onPhotoClick(flatIdx) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoGridTile(
    photo: VaultPhoto,
    showAccountDot: Boolean,
    imageLoader: ImageLoader,
    context: android.content.Context,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(photo.thumbnailUrl)
                .addHeader(DriveImageLoaderFactory.HEADER_ACCOUNT_EMAIL, photo.accountEmail)
                .build(),
            imageLoader = imageLoader,
            contentDescription = photo.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        if (showAccountDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(avatarColorForEmail(photo.accountEmail)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = photo.accountEmail.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "G",
                    style = MaterialTheme.typography.labelSmall,
                    color = androidx.compose.ui.graphics.Color.White
                )
            }
        }
    }
}

@Composable
private fun EmptyVaultState(
    title: String,
    subtitle: String,
    primaryLabel: String,
    onPrimaryClick: () -> Unit,
    secondaryLabel: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
    icon: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.size(88.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                icon()
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = onPrimaryClick,
            modifier = Modifier
                .height(48.dp)
                .testTag("empty_state_primary_button")
        ) {
            Text(primaryLabel)
        }
        if (secondaryLabel != null && onSecondaryClick != null) {
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onSecondaryClick,
                modifier = Modifier.height(48.dp)
            ) {
                Text(secondaryLabel)
            }
        }
    }
}
