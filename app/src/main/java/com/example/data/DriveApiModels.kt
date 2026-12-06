package com.example.data

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class DriveAboutResponse(
    val storageQuota: StorageQuotaDto? = null,
    val user: DriveUserDto? = null
)

@JsonClass(generateAdapter = true)
data class StorageQuotaDto(
    val limit: String? = null,
    val usage: String? = null,
    val usageInDrive: String? = null
)

@JsonClass(generateAdapter = true)
data class DriveUserDto(
    val displayName: String? = null,
    val emailAddress: String? = null,
    val photoLink: String? = null
)

@JsonClass(generateAdapter = true)
data class DriveFileListResponse(
    val files: List<DriveFileDto>? = null,
    val nextPageToken: String? = null
)

@JsonClass(generateAdapter = true)
data class DriveFileDto(
    val id: String,
    val name: String? = null,
    val mimeType: String? = null,
    val thumbnailLink: String? = null,
    val webContentLink: String? = null,
    val createdTime: String? = null,
    val size: String? = null,
    val parents: List<String>? = null,
    val md5Checksum: String? = null
)

@JsonClass(generateAdapter = true)
data class CreateFolderRequest(
    val name: String,
    val mimeType: String = "application/vnd.google-apps.folder"
)

@JsonClass(generateAdapter = true)
data class UploadFileMetadata(
    val name: String,
    val mimeType: String,
    val parents: List<String>? = null
)

enum class AccountAuthStatus {
    IDLE,
    AUTHORIZING,
    READY,
    CONSENT_REQUIRED,
    ERROR
}

data class ConnectedAccount(
    val email: String,
    val displayName: String? = null,
    val avatarUrl: String? = null,
    val quotaUsedBytes: Long = 0L,
    val quotaLimitBytes: Long = DEFAULT_QUOTA_LIMIT_BYTES,
    val authStatus: AccountAuthStatus = AccountAuthStatus.IDLE,
    val errorMessage: String? = null
) {
    val freeBytes: Long
        get() = (quotaLimitBytes - quotaUsedBytes).coerceAtLeast(0L)

    val usageFraction: Float
        get() = if (quotaLimitBytes > 0L) {
            (quotaUsedBytes.toFloat() / quotaLimitBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    companion object {
        const val DEFAULT_QUOTA_LIMIT_BYTES = 15L * 1024L * 1024L * 1024L
    }
}

data class VaultPhoto(
    val id: String,
    val name: String,
    val mimeType: String,
    val thumbnailUrl: String,
    val fullResUrl: String,
    val createdTime: String?,
    val sizeBytes: Long,
    val accountEmail: String,
    val md5Checksum: String? = null
)

data class PhotoDateSection(
    val title: String,
    val photos: List<VaultPhoto>
)

enum class UploadStatus {
    QUEUED,
    CHECKING_DUPLICATE,
    UPLOADING,
    COMPLETED,
    SKIPPED_DUPLICATE,
    FAILED
}

data class UploadTaskItem(
    val id: String,
    val fileName: String,
    val targetEmail: String,
    val progress: Float = 0f,
    val status: UploadStatus = UploadStatus.QUEUED,
    val duplicateInEmail: String? = null,
    val error: String? = null
)

data class DuplicateMatch(
    val accountEmail: String,
    val existingFileName: String
)
