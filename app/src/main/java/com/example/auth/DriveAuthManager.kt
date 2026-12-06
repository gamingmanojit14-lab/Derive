package com.example.auth

import android.accounts.Account
import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import com.example.R
import com.google.android.gms.auth.GoogleAuthException
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

sealed interface DriveTokenResult {
    data class Success(val email: String, val accessToken: String) : DriveTokenResult
    data class ConsentRequired(val email: String, val consentIntent: Intent) : DriveTokenResult
    data class Error(val email: String, val message: String) : DriveTokenResult
}

/**
 * Native Google account discovery and OAuth 2.0 token manager backed by
 * [AccountManager] and [GoogleAuthUtil].
 */
class DriveAuthManager(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val tokenCache = ConcurrentHashMap<String, String>()

    fun discoverDeviceGoogleAccounts(): List<String> {
        val discovered = linkedSetOf<String>()
        discovered.addAll(getStoredAccountEmails())

        try {
            val accountManager = AccountManager.get(context)
            val deviceAccounts = accountManager.getAccountsByType(GOOGLE_ACCOUNT_TYPE)
            for (account in deviceAccounts) {
                if (account.name.isNotBlank()) {
                    discovered.add(account.name)
                }
            }
            if (deviceAccounts.isNotEmpty()) {
                prefs.edit().putStringSet(KEY_ACCOUNTS, discovered).apply()
            }
        } catch (_: SecurityException) {
            // On Android 8+, user grants per-account visibility via newChooseAccountIntent
        }

        return discovered.sorted()
    }

    fun isAccountVisibleToApp(email: String): Boolean {
        val clean = email.trim()
        if (clean.isEmpty()) return false
        return try {
            val deviceAccounts = AccountManager.get(context).getAccountsByType(GOOGLE_ACCOUNT_TYPE)
            deviceAccounts.any { it.name.equals(clean, ignoreCase = true) }
        } catch (_: SecurityException) {
            false
        }
    }

    fun rememberAccount(email: String) {
        val clean = email.trim()
        if (clean.isEmpty()) return
        val updated = getStoredAccountEmails().toMutableSet()
        if (updated.add(clean)) {
            prefs.edit().putStringSet(KEY_ACCOUNTS, updated).apply()
        }
    }

    fun forgetAccount(email: String) {
        val clean = email.trim()
        val updated = getStoredAccountEmails().toMutableSet()
        updated.remove(clean)
        prefs.edit().putStringSet(KEY_ACCOUNTS, updated).apply()
        tokenCache.remove(clean)
    }

    fun createChooseAccountIntent(hintEmail: String? = null): Intent {
        val selected = hintEmail?.trim()?.takeIf { it.isNotEmpty() }?.let {
            Account(it, GOOGLE_ACCOUNT_TYPE)
        }
        return AccountManager.newChooseAccountIntent(
            selected,
            null,
            arrayOf(GOOGLE_ACCOUNT_TYPE),
            context.getString(R.string.choose_google_account),
            null,
            null,
            null
        )
    }

    fun getCachedToken(email: String): String? = tokenCache[email]

    suspend fun getAccessToken(
        email: String,
        forceRefresh: Boolean = false
    ): DriveTokenResult = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim()
        if (cleanEmail.isEmpty()) {
            return@withContext DriveTokenResult.Error(cleanEmail, "Account email is empty.")
        }

        if (!forceRefresh) {
            tokenCache[cleanEmail]?.let { cached ->
                return@withContext DriveTokenResult.Success(cleanEmail, cached)
            }
        }

        try {
            if (forceRefresh) {
                tokenCache.remove(cleanEmail)?.let { stale ->
                    runCatching { GoogleAuthUtil.clearToken(context, stale) }
                }
            }

            val account = Account(cleanEmail, GOOGLE_ACCOUNT_TYPE)
            val token = GoogleAuthUtil.getToken(context, account, DRIVE_OAUTH_SCOPE)
            tokenCache[cleanEmail] = token
            rememberAccount(cleanEmail)
            DriveTokenResult.Success(cleanEmail, token)
        } catch (recoverable: UserRecoverableAuthException) {
            val intent = recoverable.intent
            if (intent != null) {
                DriveTokenResult.ConsentRequired(cleanEmail, intent)
            } else {
                DriveTokenResult.Error(cleanEmail, "Unable to launch Google Drive consent screen.")
            }
        } catch (secEx: SecurityException) {
            DriveTokenResult.ConsentRequired(cleanEmail, createChooseAccountIntent(cleanEmail))
        } catch (authEx: GoogleAuthException) {
            if (!isAccountVisibleToApp(cleanEmail)) {
                DriveTokenResult.ConsentRequired(cleanEmail, createChooseAccountIntent(cleanEmail))
            } else {
                DriveTokenResult.Error(
                    cleanEmail,
                    authEx.localizedMessage ?: "Google Drive authorization failed."
                )
            }
        } catch (ioEx: IOException) {
            DriveTokenResult.Error(
                cleanEmail,
                ioEx.localizedMessage ?: "Network error while requesting OAuth token."
            )
        } catch (ex: Exception) {
            DriveTokenResult.Error(
                cleanEmail,
                ex.localizedMessage ?: "Unexpected authentication error."
            )
        }
    }

    /**
     * Synchronous token lookup/refresh intended for OkHttp interceptor threads.
     */
    fun getOrRefreshTokenBlocking(email: String, forceRefresh: Boolean = false): String? {
        if (!forceRefresh) {
            tokenCache[email]?.let { return it }
        } else {
            tokenCache.remove(email)?.let { stale ->
                runCatching { GoogleAuthUtil.clearToken(context, stale) }
            }
        }
        return runCatching {
            val token = GoogleAuthUtil.getToken(
                context,
                Account(email, GOOGLE_ACCOUNT_TYPE),
                DRIVE_OAUTH_SCOPE
            )
            tokenCache[email] = token
            token
        }.getOrNull()
    }

    private fun getStoredAccountEmails(): Set<String> {
        return prefs.getStringSet(KEY_ACCOUNTS, emptySet()) ?: emptySet()
    }

    companion object {
        private const val PREFS_NAME = "native_drive_vault_prefs"
        private const val KEY_ACCOUNTS = "connected_google_accounts"
        private const val GOOGLE_ACCOUNT_TYPE = "com.google"
        private const val DRIVE_OAUTH_SCOPE =
            "oauth2:https://www.googleapis.com/auth/drive.file https://www.googleapis.com/auth/drive.readonly"
    }
}
