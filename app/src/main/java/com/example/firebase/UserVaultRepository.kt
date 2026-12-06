package com.example.firebase

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.data.AccountAuthStatus
import com.example.data.ConnectedAccount
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import java.util.Locale

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    val photoUrl: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SavedDriveAccount(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String? = null,
    val avatarUrl: String? = null,
    val quotaUsedBytes: Long = 0L,
    val quotaLimitBytes: Long = ConnectedAccount.DEFAULT_QUOTA_LIMIT_BYTES,
    val photoCount: Long = 0L,
    val status: String = AccountAuthStatus.IDLE.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

class UserVaultRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    suspend fun ensureUserProfile(user: FirebaseUser): Result<Unit> {
        val uid = user.uid
        val docPath = "users/$uid"
        return try {
            val currentUid = requireUserId()
            check(currentUid == uid) { "Signed-in user mismatch" }

            val displayName = user.displayName
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: user.email?.substringBefore("@")?.takeIf { it.isNotEmpty() }
                ?: "Vault User"
            val boundedDisplayName = displayName.take(100)
            val boundedEmail = user.email?.trim()?.takeIf { it.isNotEmpty() }?.take(254)
            val boundedPhotoUrl = user.photoUrl?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.take(500)

            val docRef = db.collection("users").document(uid)
            val existingSnap = docRef.get().await()

            if (!existingSnap.exists()) {
                val createPayload = buildMap<String, Any> {
                    put("userId", uid)
                    put("displayName", boundedDisplayName)
                    if (boundedEmail != null) put("email", boundedEmail)
                    if (boundedPhotoUrl != null) put("photoUrl", boundedPhotoUrl)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(createPayload).await()
            } else {
                val updatePayload = buildMap<String, Any> {
                    put("displayName", boundedDisplayName)
                    if (boundedEmail != null) put("email", boundedEmail)
                    if (boundedPhotoUrl != null) put("photoUrl", boundedPhotoUrl)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    fun observeSavedDriveAccounts(userId: String): Flow<List<SavedDriveAccount>> {
        val path = "users/$userId/drive_accounts"
        return db.collection("users").document(userId).collection("drive_accounts")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    SavedDriveAccount::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val exceptionToLog = firestoreError ?: (error as? Exception)
                if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                    handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                }
                throw error
            }
    }

    suspend fun upsertDriveAccount(
        userId: String,
        account: ConnectedAccount,
        photoCount: Int
    ): Result<Unit> {
        val cleanEmail = account.email.trim().take(254)
        if (cleanEmail.length < 3) {
            return Result.failure(IllegalArgumentException("Invalid Gmail address"))
        }
        val docId = accountDocId(cleanEmail)
        val docPath = "users/$userId/drive_accounts/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }

            val safeStatus = AccountAuthStatus.entries
                .firstOrNull { it == account.authStatus }?.name ?: AccountAuthStatus.IDLE.name
            val safeDisplayName = account.displayName?.trim()?.takeIf { it.isNotEmpty() }?.take(100)
            val safeAvatarUrl = account.avatarUrl?.trim()?.takeIf { it.isNotEmpty() }?.take(500)
            val safeUsed = account.quotaUsedBytes.coerceAtLeast(0L)
            val safeLimit = account.quotaLimitBytes.coerceAtLeast(0L)
            val safePhotoCount = photoCount.toLong().coerceAtLeast(0L)

            val docRef = db.collection("users").document(uid)
                .collection("drive_accounts").document(docId)
            val snapshot = docRef.get().await()

            if (!snapshot.exists()) {
                val payload = buildMap<String, Any> {
                    put("userId", uid)
                    put("email", cleanEmail)
                    if (safeDisplayName != null) put("displayName", safeDisplayName)
                    if (safeAvatarUrl != null) put("avatarUrl", safeAvatarUrl)
                    put("quotaUsedBytes", safeUsed)
                    put("quotaLimitBytes", safeLimit)
                    put("photoCount", safePhotoCount)
                    put("status", safeStatus)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(payload).await()
            } else {
                val updatePayload = buildMap<String, Any> {
                    if (safeDisplayName != null) put("displayName", safeDisplayName)
                    if (safeAvatarUrl != null) put("avatarUrl", safeAvatarUrl)
                    put("quotaUsedBytes", safeUsed)
                    put("quotaLimitBytes", safeLimit)
                    put("photoCount", safePhotoCount)
                    put("status", safeStatus)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun removeDriveAccount(userId: String, email: String): Result<Unit> {
        val cleanEmail = email.trim()
        if (cleanEmail.isEmpty()) return Result.success(Unit)
        val docId = accountDocId(cleanEmail)
        val docPath = "users/$userId/drive_accounts/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user delete." }
            db.collection("users").document(uid)
                .collection("drive_accounts").document(docId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        fun accountDocId(email: String): String {
            val normalized = email.trim().lowercase(Locale.US)
            val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }.take(24)
            return "acct_$hex"
        }
    }
}
