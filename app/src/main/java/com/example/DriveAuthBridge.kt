package com.example

import android.accounts.Account
import android.accounts.AccountManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import com.google.android.gms.auth.GoogleAuthException
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Native Kotlin-to-WebView bridge exposed as `window.AndroidBridge`.
 * Discovers Google accounts on the device, retrieves OAuth 2.0 access tokens
 * for Google Drive REST APIs via GoogleAuthUtil, handles first-time OAuth
 * consent via UserRecoverableAuthException, and saves downloaded photos to MediaStore.
 */
class DriveAuthBridge(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
    private val getWebView: () -> WebView?,
    private val onLaunchConsent: (Intent) -> Unit,
    private val onLaunchAccountPicker: (Intent) -> Unit
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var pendingConsentEmail: String? = null

    @Volatile
    private var lastFetchedTokenByEmail: MutableMap<String, String> = mutableMapOf()

    /**
     * Returns JSON payload of discovered Google accounts:
     * { "accounts": ["a@gmail.com", "b@gmail.com"], "deviceCount": 2 }
     */
    @JavascriptInterface
    fun getGoogleAccounts(): String {
        val accounts = collectKnownGoogleAccounts()
        return JSONObject().apply {
            put("accounts", JSONArray(accounts))
            put("deviceCount", accounts.size)
        }.toString()
    }

    /**
     * Triggers an async refresh of connected Google accounts and pushes the result
     * back to JS via `window.onAccountsUpdated(payload)`.
     */
    @JavascriptInterface
    fun refreshGoogleAccounts() {
        val json = getGoogleAccounts()
        dispatchToJs("onAccountsUpdated", json)
    }

    /**
     * Opens the native Android Google Account Picker (`AccountManager.newChooseAccountIntent`)
     * so the user can select any existing Gmail account on the phone (even without broad
     * GET_ACCOUNTS visibility on Android 8+) or add another Google account.
     */
    @JavascriptInterface
    fun pickGoogleAccount() {
        coroutineScope.launch(Dispatchers.Main) {
            val intent = AccountManager.newChooseAccountIntent(
                null,
                null,
                arrayOf(GOOGLE_ACCOUNT_TYPE),
                context.getString(R.string.choose_google_account),
                null,
                null,
                null
            )
            onLaunchAccountPicker(intent)
        }
    }

    /**
     * Removes a remembered account from the local vault list (does not remove it from Android OS).
     */
    @JavascriptInterface
    fun disconnectAccount(email: String) {
        val trimmed = email.trim()
        if (trimmed.isEmpty()) return
        val updated = getStoredAccountSet().toMutableSet()
        updated.remove(trimmed)
        prefs.edit().putStringSet(KEY_CONNECTED_ACCOUNTS, updated).apply()
        lastFetchedTokenByEmail.remove(trimmed)
        refreshGoogleAccounts()
    }

    /**
     * Fetches a Google Drive OAuth 2.0 Access Token for [email] on Dispatchers.IO.
     * Results are delivered asynchronously to `window.onDriveTokenReceived(jsonPayload)`.
     */
    @JavascriptInterface
    fun requestDriveToken(email: String) {
        requestDriveTokenInternal(email = email, forceRefresh = false)
    }

    /**
     * Invalidates any cached OAuth token for [email] and requests a fresh token.
     */
    @JavascriptInterface
    fun refreshDriveToken(email: String) {
        requestDriveTokenInternal(email = email, forceRefresh = true)
    }

    private fun requestDriveTokenInternal(email: String, forceRefresh: Boolean) {
        val cleanEmail = email.trim()
        if (cleanEmail.isEmpty()) {
            dispatchTokenPayload(
                status = "error",
                email = cleanEmail,
                error = "Account email cannot be empty."
            )
            return
        }

        coroutineScope.launch {
            try {
                val token = withContext(Dispatchers.IO) {
                    if (forceRefresh) {
                        lastFetchedTokenByEmail[cleanEmail]?.let { staleToken ->
                            runCatching { GoogleAuthUtil.clearToken(context, staleToken) }
                        }
                    }
                    val account = Account(cleanEmail, GOOGLE_ACCOUNT_TYPE)
                    GoogleAuthUtil.getToken(context, account, DRIVE_OAUTH_SCOPE)
                }

                lastFetchedTokenByEmail[cleanEmail] = token
                rememberAccount(cleanEmail)

                dispatchTokenPayload(
                    status = "success",
                    email = cleanEmail,
                    accessToken = token
                )
            } catch (recoverable: UserRecoverableAuthException) {
                pendingConsentEmail = cleanEmail
                val consentIntent = recoverable.intent
                if (consentIntent != null) {
                    withContext(Dispatchers.Main) {
                        onLaunchConsent(consentIntent)
                    }
                } else {
                    dispatchTokenPayload(
                        status = "error",
                        email = cleanEmail,
                        error = "Google Drive consent screen could not be launched."
                    )
                }
            } catch (authEx: GoogleAuthException) {
                dispatchTokenPayload(
                    status = "error",
                    email = cleanEmail,
                    error = authEx.localizedMessage ?: "Google authentication failed."
                )
            } catch (ioEx: IOException) {
                dispatchTokenPayload(
                    status = "error",
                    email = cleanEmail,
                    error = ioEx.localizedMessage ?: "Network error while contacting Google Auth."
                )
            } catch (secEx: SecurityException) {
                dispatchTokenPayload(
                    status = "error",
                    email = cleanEmail,
                    error = "Account permission required. Use Add Account to authorize $cleanEmail."
                )
            } catch (ex: Exception) {
                dispatchTokenPayload(
                    status = "error",
                    email = cleanEmail,
                    error = ex.localizedMessage ?: "Unexpected authentication error."
                )
            }
        }
    }

    /**
     * Called by MainActivity when the native Account Picker returns a selected account name.
     */
    fun handleAccountPicked(accountName: String?) {
        val email = accountName?.trim().orEmpty()
        if (email.isEmpty()) return
        rememberAccount(email)
        refreshGoogleAccounts()
        requestDriveTokenInternal(email = email, forceRefresh = false)
    }

    /**
     * Called by MainActivity when the UserRecoverableAuthException consent Activity finishes.
     */
    fun handleConsentResult(approved: Boolean) {
        val email = pendingConsentEmail
        pendingConsentEmail = null
        if (email.isNullOrBlank()) return

        if (approved) {
            requestDriveTokenInternal(email = email, forceRefresh = false)
        } else {
            dispatchTokenPayload(
                status = "cancelled",
                email = email,
                error = "Drive permission was declined for $email."
            )
        }
    }

    /**
     * Saves a downloaded image (base64 encoded) directly to the device Pictures/MultiDriveVault
     * collection via MediaStore without requiring legacy storage permissions.
     */
    @JavascriptInterface
    fun savePhotoToDevice(fileName: String, mimeType: String, base64Data: String) {
        coroutineScope.launch {
            val resultJson = withContext(Dispatchers.IO) {
                try {
                    val cleanBase64 = base64Data.substringAfter("base64,", base64Data)
                    val bytes = Base64.decode(cleanBase64, Base64.DEFAULT)
                    val safeName = fileName.ifBlank { "vault_photo_${System.currentTimeMillis()}.jpg" }
                    val safeMime = mimeType.ifBlank { "image/jpeg" }

                    val resolver = context.contentResolver
                    val contentValues = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, safeName)
                        put(MediaStore.Images.Media.MIME_TYPE, safeMime)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(
                                MediaStore.Images.Media.RELATIVE_PATH,
                                "${Environment.DIRECTORY_PICTURES}/MultiDriveVault"
                            )
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                    }

                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                        ?: throw IOException("Could not create MediaStore entry.")

                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: throw IOException("Failed to open output stream.")

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        contentValues.clear()
                        contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
                        resolver.update(uri, contentValues, null, null)
                    }

                    JSONObject().apply {
                        put("status", "success")
                        put("fileName", safeName)
                    }.toString()
                } catch (e: Exception) {
                    JSONObject().apply {
                        put("status", "error")
                        put("error", e.localizedMessage ?: "Failed to save image.")
                    }.toString()
                }
            }
            dispatchToJs("onNativePhotoSaved", resultJson)
        }
    }

    @JavascriptInterface
    fun showToast(message: String) {
        if (message.isBlank()) return
        coroutineScope.launch(Dispatchers.Main) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    @JavascriptInterface
    fun getEnvironmentInfo(): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val online = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && cm != null) {
            val network = cm.activeNetwork
            val caps = network?.let { cm.getNetworkCapabilities(it) }
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        } else {
            @Suppress("DEPRECATION")
            cm?.activeNetworkInfo?.isConnected == true
        }
        return JSONObject().apply {
            put("appName", context.getString(R.string.app_name))
            put("packageName", context.packageName)
            put("sdkInt", Build.VERSION.SDK_INT)
            put("isOnline", online)
        }.toString()
    }

    private fun collectKnownGoogleAccounts(): List<String> {
        val merged = linkedSetOf<String>()
        merged.addAll(getStoredAccountSet())

        try {
            val am = AccountManager.get(context)
            val deviceAccounts = am.getAccountsByType(GOOGLE_ACCOUNT_TYPE)
            for (acc in deviceAccounts) {
                if (acc.name.isNotBlank()) {
                    merged.add(acc.name)
                }
            }
            if (deviceAccounts.isNotEmpty()) {
                prefs.edit().putStringSet(KEY_CONNECTED_ACCOUNTS, merged).apply()
            }
        } catch (_: SecurityException) {
            // Android API < 26 without runtime GET_ACCOUNTS falls back to AccountManager picker
        }

        return merged.toList()
    }

    private fun getStoredAccountSet(): Set<String> {
        return prefs.getStringSet(KEY_CONNECTED_ACCOUNTS, emptySet()) ?: emptySet()
    }

    private fun rememberAccount(email: String) {
        val current = getStoredAccountSet().toMutableSet()
        if (current.add(email)) {
            prefs.edit().putStringSet(KEY_CONNECTED_ACCOUNTS, current).apply()
        }
    }

    private fun dispatchTokenPayload(
        status: String,
        email: String,
        accessToken: String? = null,
        error: String? = null
    ) {
        val payload = JSONObject().apply {
            put("status", status)
            put("email", email)
            if (accessToken != null) put("accessToken", accessToken)
            if (error != null) put("error", error)
        }.toString()
        dispatchToJs("onDriveTokenReceived", payload)
    }

    private fun dispatchToJs(callbackName: String, jsonPayload: String) {
        val quoted = JSONObject.quote(jsonPayload)
        val script = "window.$callbackName && window.$callbackName(JSON.parse($quoted));"
        coroutineScope.launch(Dispatchers.Main) {
            getWebView()?.evaluateJavascript(script, null)
        }
    }

    companion object {
        private const val PREFS_NAME = "drive_vault_prefs"
        private const val KEY_CONNECTED_ACCOUNTS = "connected_accounts"
        private const val GOOGLE_ACCOUNT_TYPE = "com.google"
        private const val DRIVE_OAUTH_SCOPE =
            "oauth2:https://www.googleapis.com/auth/drive.file https://www.googleapis.com/auth/drive.readonly"
    }
}
