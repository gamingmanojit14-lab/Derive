package com.example.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.auth.DriveAuthManager
import com.example.auth.DriveTokenResult
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class DriveRepository(
    private val context: Context,
    private val authManager: DriveAuthManager
) {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private val apiService: DriveApiService = Retrofit.Builder()
        .baseUrl("https://www.googleapis.com/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(DriveApiService::class.java)

    private val vaultFolderCache = ConcurrentHashMap<String, String>()

    suspend fun fetchAccountDetails(email: String): Result<ConnectedAccount> {
        return executeWithTokenRetry(email) { bearer ->
            apiService.getAbout(bearer)
        }.map { about ->
            val quota = about.storageQuota
            val user = about.user
            ConnectedAccount(
                email = user?.emailAddress ?: email,
                displayName = user?.displayName,
                avatarUrl = user?.photoLink,
                quotaUsedBytes = quota?.usage?.toLongOrNull() ?: 0L,
                quotaLimitBytes = quota?.limit?.toLongOrNull()
                    ?: ConnectedAccount.DEFAULT_QUOTA_LIMIT_BYTES,
                authStatus = AccountAuthStatus.READY
            )
        }
    }

    suspend fun fetchPhotos(email: String): Result<List<VaultPhoto>> {
        val query = "mimeType contains 'image/' and trashed=false"
        return executeWithTokenRetry(email) { bearer ->
            apiService.listFiles(bearerToken = bearer, query = query)
        }.map { response ->
            (response.files ?: emptyList()).map { dto ->
                val mediaUrl = "https://www.googleapis.com/drive/v3/files/${dto.id}?alt=media"
                VaultPhoto(
                    id = dto.id,
                    name = dto.name ?: "Photo",
                    mimeType = dto.mimeType ?: "image/jpeg",
                    thumbnailUrl = dto.thumbnailLink ?: mediaUrl,
                    fullResUrl = mediaUrl,
                    createdTime = dto.createdTime,
                    sizeBytes = dto.size?.toLongOrNull() ?: 0L,
                    accountEmail = email
                )
            }
        }
    }

    suspend fun uploadPhoto(
        email: String,
        photoUri: Uri,
        organizeInVaultFolder: Boolean,
        onProgress: (Float) -> Unit
    ): Result<VaultPhoto> = withContext(Dispatchers.IO) {
        val folderId = if (organizeInVaultFolder) {
            ensureVaultFolder(email).getOrNull()
        } else {
            null
        }

        val (fileName, mimeType, fileSize) = resolveUriMetadata(photoUri)
        val metadataJson = moshi.adapter(UploadFileMetadata::class.java).toJson(
            UploadFileMetadata(
                name = fileName,
                mimeType = mimeType,
                parents = folderId?.let { listOf(it) }
            )
        )
        val metadataBody = metadataJson.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())

        val streamingBody = object : RequestBody() {
            override fun contentType() = mimeType.toMediaTypeOrNull()
            override fun contentLength(): Long = if (fileSize > 0L) fileSize else -1L

            override fun writeTo(sink: BufferedSink) {
                val inputStream = context.contentResolver.openInputStream(photoUri)
                    ?: throw IOException("Unable to open selected photo.")
                inputStream.use { stream ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var uploaded = 0L
                    var read: Int
                    while (stream.read(buffer).also { read = it } != -1) {
                        sink.write(buffer, 0, read)
                        uploaded += read
                        if (fileSize > 0L) {
                            onProgress((uploaded.toFloat() / fileSize.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
        }

        val filePart = MultipartBody.Part.createFormData("file", fileName, streamingBody)

        executeWithTokenRetry(email) { bearer ->
            apiService.uploadPhotoMultipart(
                bearerToken = bearer,
                metadata = metadataBody,
                file = filePart
            )
        }.map { dto ->
            onProgress(1f)
            val mediaUrl = "https://www.googleapis.com/drive/v3/files/${dto.id}?alt=media"
            VaultPhoto(
                id = dto.id,
                name = dto.name ?: fileName,
                mimeType = dto.mimeType ?: mimeType,
                thumbnailUrl = dto.thumbnailLink ?: mediaUrl,
                fullResUrl = mediaUrl,
                createdTime = dto.createdTime,
                sizeBytes = dto.size?.toLongOrNull() ?: fileSize,
                accountEmail = email
            )
        }
    }

    suspend fun deletePhoto(photo: VaultPhoto): Result<Unit> {
        return executeWithTokenRetry(photo.accountEmail) { bearer ->
            apiService.deleteFile(bearerToken = bearer, fileId = photo.id)
        }
    }

    suspend fun savePhotoToDevice(photo: VaultPhoto): Result<String> = withContext(Dispatchers.IO) {
        val tokenResult = authManager.getAccessToken(photo.accountEmail)
        val token = when (tokenResult) {
            is DriveTokenResult.Success -> tokenResult.accessToken
            is DriveTokenResult.ConsentRequired ->
                return@withContext Result.failure(IllegalStateException("Drive authorization needed."))
            is DriveTokenResult.Error ->
                return@withContext Result.failure(IllegalStateException(tokenResult.message))
        }

        val response = apiService.downloadFileMedia("Bearer $token", photo.id)
        if (!response.isSuccessful) {
            return@withContext Result.failure(IOException("Download failed (${response.code()})"))
        }

        val body = response.body()
            ?: return@withContext Result.failure(IOException("Empty photo response."))

        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, photo.name)
            put(MediaStore.Images.Media.MIME_TYPE, photo.mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/MultiDriveVault"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val outputUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext Result.failure(IOException("Unable to save photo to MediaStore."))

        body.byteStream().use { input ->
            resolver.openOutputStream(outputUri)?.use { output ->
                input.copyTo(output)
            } ?: return@withContext Result.failure(IOException("Unable to open output stream."))
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(outputUri, values, null, null)
        }

        Result.success(photo.name)
    }

    private suspend fun ensureVaultFolder(email: String): Result<String> {
        vaultFolderCache[email]?.let { return Result.success(it) }

        val query = "name='$VAULT_FOLDER_NAME' and mimeType='application/vnd.google-apps.folder' and trashed=false"
        val existing = executeWithTokenRetry(email) { bearer ->
            apiService.listFiles(
                bearerToken = bearer,
                query = query,
                pageSize = 5,
                fields = "files(id,name)"
            )
        }

        existing.getOrNull()?.files?.firstOrNull()?.id?.let { id ->
            vaultFolderCache[email] = id
            return Result.success(id)
        }

        return executeWithTokenRetry(email) { bearer ->
            apiService.createFolder(bearer, CreateFolderRequest(name = VAULT_FOLDER_NAME))
        }.map { folder ->
            vaultFolderCache[email] = folder.id
            folder.id
        }
    }

    private suspend fun <T> executeWithTokenRetry(
        email: String,
        call: suspend (String) -> Response<T>
    ): Result<T> = withContext(Dispatchers.IO) {
        val initialToken = when (val result = authManager.getAccessToken(email)) {
            is DriveTokenResult.Success -> result.accessToken
            is DriveTokenResult.ConsentRequired ->
                return@withContext Result.failure(ConsentRequiredException(email, result.consentIntent))
            is DriveTokenResult.Error ->
                return@withContext Result.failure(IOException(result.message))
        }

        var response = call("Bearer $initialToken")
        if (response.code() == 401) {
            val refreshed = when (val refreshRes = authManager.getAccessToken(email, forceRefresh = true)) {
                is DriveTokenResult.Success -> refreshRes.accessToken
                is DriveTokenResult.ConsentRequired ->
                    return@withContext Result.failure(ConsentRequiredException(email, refreshRes.consentIntent))
                is DriveTokenResult.Error ->
                    return@withContext Result.failure(IOException(refreshRes.message))
            }
            response = call("Bearer $refreshed")
        }

        if (response.isSuccessful) {
            val body = response.body()
            @Suppress("UNCHECKED_CAST")
            return@withContext Result.success(body ?: (Unit as T))
        }

        val errMsg = when (response.code()) {
            403 -> "Permission denied by Google Drive (403)."
            404 -> "File was not found on Google Drive."
            else -> "Drive API error (${response.code()})"
        }
        Result.failure(IOException(errMsg))
    }

    private fun resolveUriMetadata(uri: Uri): Triple<String, String, Long> {
        var displayName = "photo_${System.currentTimeMillis()}.jpg"
        var size = -1L
        val mimeType = context.contentResolver.getType(uri) ?: "image/jpeg"

        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0) {
                    cursor.getString(nameIndex)?.takeIf { it.isNotBlank() }?.let {
                        displayName = it
                    }
                }
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex)
                }
            }
        }
        return Triple(displayName, mimeType, size)
    }

    companion object {
        const val VAULT_FOLDER_NAME = "MultiDrive_Photos"
    }
}

class ConsentRequiredException(
    val email: String,
    val consentIntent: android.content.Intent
) : IOException("Consent required for $email")
