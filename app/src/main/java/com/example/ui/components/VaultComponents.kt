package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.UploadStatus
import com.example.data.UploadTaskItem
import com.example.ui.theme.GoogleBlue
import com.example.ui.theme.GoogleGreen
import com.example.ui.theme.GoogleRed
import com.example.ui.theme.GoogleYellow
import java.util.Locale
import kotlin.math.abs

private val AvatarPalette = listOf(
    GoogleBlue,
    GoogleRed,
    GoogleGreen,
    Color(0xFF8E24AA),
    Color(0xFF00897B),
    Color(0xFFE65100)
)

fun avatarColorForEmail(email: String): Color {
    if (email.isBlank()) return GoogleBlue
    return AvatarPalette[abs(email.hashCode()) % AvatarPalette.size]
}

fun formatStorageBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 GB"
    val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 0.1) {
        return String.format(Locale.US, "%.1f GB", gb)
    }
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}

@Composable
fun GmailAvatar(
    email: String,
    avatarUrl: String? = null,
    size: Dp = 34.dp,
    showGoogleRing: Boolean = false
) {
    val bgColor = avatarColorForEmail(email)
    val initial = email.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "G"

    val ringModifier = if (showGoogleRing) {
        Modifier
            .size(size + 4.dp)
            .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f), CircleShape)
            .padding(2.dp)
    } else {
        Modifier.size(size)
    }

    Box(
        modifier = ringModifier
            .clip(CircleShape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        if (!avatarUrl.isNullOrBlank()) {
            AsyncImage(
                model = avatarUrl,
                contentDescription = "Profile photo for $email",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .clip(CircleShape)
            )
        }
    }
}

@Composable
fun DriveStorageProgressBar(
    usedBytes: Long,
    limitBytes: Long,
    modifier: Modifier = Modifier
) {
    val fraction = if (limitBytes > 0L) {
        (usedBytes.toFloat() / limitBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val barColor = when {
        fraction >= 0.9f -> GoogleRed
        fraction >= 0.75f -> GoogleYellow
        else -> MaterialTheme.colorScheme.primary
    }

    Column(modifier = modifier.fillMaxWidth()) {
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            strokeCap = StrokeCap.Round
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "${formatStorageBytes(usedBytes)} of ${formatStorageBytes(limitBytes)} used",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun UploadProgressBanner(
    tasks: List<UploadTaskItem>,
    isUploadInProgress: Boolean,
    onOpenSummaryClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (tasks.isEmpty()) return
    val completed = tasks.count { it.status == UploadStatus.COMPLETED }
    val skipped = tasks.count { it.status == UploadStatus.SKIPPED_DUPLICATE }
    val processed = tasks.count {
        it.status == UploadStatus.COMPLETED ||
            it.status == UploadStatus.SKIPPED_DUPLICATE ||
            it.status == UploadStatus.FAILED
    }
    val active = tasks.firstOrNull {
        it.status == UploadStatus.CHECKING_DUPLICATE || it.status == UploadStatus.UPLOADING
    } ?: tasks.last()
    val overallProgress = tasks.map { it.progress }.average().toFloat().coerceIn(0f, 1f)

    val headline = when {
        !isUploadInProgress -> "Backup complete • $completed uploaded" +
            if (skipped > 0) ", $skipped duplicate(s) skipped" else ""
        active.status == UploadStatus.CHECKING_DUPLICATE ->
            "Checking ${processed + 1} of ${tasks.size} across all Drives…"
        else -> "Uploading ${processed + 1} of ${tasks.size}"
    }

    val rightLabel = when {
        !isUploadInProgress -> "View details"
        active.status == UploadStatus.CHECKING_DUPLICATE -> active.fileName
        else -> active.targetEmail
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clickable(onClick = onOpenSummaryClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = rightLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { overallProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp)),
                strokeCap = StrokeCap.Round
            )
        }
    }
}
