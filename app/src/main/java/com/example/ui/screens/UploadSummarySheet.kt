package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.UploadStatus
import com.example.data.UploadTaskItem
import com.example.ui.components.GmailAvatar
import com.example.ui.theme.GoogleGreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadSummarySheet(
    tasks: List<UploadTaskItem>,
    isUploadInProgress: Boolean,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val uploadedCount = tasks.count { it.status == UploadStatus.COMPLETED }
    val skippedCount = tasks.count { it.status == UploadStatus.SKIPPED_DUPLICATE }
    val failedCount = tasks.count { it.status == UploadStatus.FAILED }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.CloudDone,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (isUploadInProgress) "Upload in progress" else "Upload summary",
                    style = MaterialTheme.typography.titleLarge
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "$uploadedCount uploaded • $skippedCount duplicate(s) skipped" +
                    if (failedCount > 0) " • $failedCount failed" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(14.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(tasks, key = { it.id }) { task ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            when (task.status) {
                                UploadStatus.COMPLETED -> Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = "Uploaded",
                                    tint = GoogleGreen,
                                    modifier = Modifier.size(22.dp)
                                )
                                UploadStatus.SKIPPED_DUPLICATE -> Icon(
                                    imageVector = Icons.Outlined.FilterNone,
                                    contentDescription = "Skipped duplicate",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                                UploadStatus.FAILED -> Icon(
                                    imageVector = Icons.Outlined.ErrorOutline,
                                    contentDescription = "Failed",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(22.dp)
                                )
                                else -> CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = task.fileName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitle = when (task.status) {
                                    UploadStatus.COMPLETED ->
                                        "Uploaded to ${task.targetEmail}"
                                    UploadStatus.SKIPPED_DUPLICATE ->
                                        "Skipped — already exists in ${task.duplicateInEmail ?: task.targetEmail}"
                                    UploadStatus.CHECKING_DUPLICATE ->
                                        "Checking across all connected Gmail Drives…"
                                    UploadStatus.UPLOADING ->
                                        "Uploading to ${task.targetEmail} (${(task.progress * 100).toInt()}%)"
                                    UploadStatus.FAILED ->
                                        task.error ?: "Upload failed"
                                    UploadStatus.QUEUED ->
                                        "Waiting in queue…"
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (task.status == UploadStatus.FAILED) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            val accountForBadge = task.duplicateInEmail ?: task.targetEmail
                            if (accountForBadge.isNotBlank()) {
                                Spacer(modifier = Modifier.width(8.dp))
                                GmailAvatar(email = accountForBadge, size = 26.dp)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(if (isUploadInProgress) "Hide" else "Done")
            }
        }
    }
}
