package com.example

import android.accounts.AccountManager
import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewAssetLoader
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {

    private var webViewRef: WebView? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private lateinit var driveAuthBridge: DriveAuthBridge

    private val consentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        driveAuthBridge.handleConsentResult(result.resultCode == Activity.RESULT_OK)
    }

    private val accountPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val selectedEmail = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
            driveAuthBridge.handleAccountPicked(selectedEmail)
        }
    }

    private val multiplePhotoPickerLauncher = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        deliverPickedFiles(uris.toTypedArray())
    }

    private val singlePhotoPickerLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        deliverPickedFiles(if (uri != null) arrayOf(uri) else emptyArray())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )

        driveAuthBridge = DriveAuthBridge(
            context = applicationContext,
            coroutineScope = lifecycleScope,
            getWebView = { webViewRef },
            onLaunchConsent = { intent -> consentLauncher.launch(intent) },
            onLaunchAccountPicker = { intent -> accountPickerLauncher.launch(intent) }
        )

        setContent {
            MyApplicationTheme(darkTheme = true, dynamicColor = false) {
                HybridVaultScreen(
                    driveAuthBridge = driveAuthBridge,
                    onWebViewCreated = { webView -> webViewRef = webView },
                    onOpenPhotoPicker = { allowMultiple ->
                        launchNativePhotoPicker(allowMultiple)
                    },
                    onBackAction = { handleBackNavigation() }
                )
            }
        }
    }

    private fun launchNativePhotoPicker(allowMultiple: Boolean) {
        val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        if (allowMultiple) {
            multiplePhotoPickerLauncher.launch(request)
        } else {
            singlePhotoPickerLauncher.launch(request)
        }
    }

    private fun deliverPickedFiles(uris: Array<Uri>) {
        val callback = filePathCallback
        filePathCallback = null
        callback?.onReceiveValue(if (uris.isEmpty()) null else uris)
    }

    private fun handleBackNavigation() {
        val webView = webViewRef
        if (webView == null) {
            finish()
            return
        }
        webView.evaluateJavascript(
            "(function(){ return window.handleAndroidBack ? String(window.handleAndroidBack()) : 'false'; })();"
        ) { result ->
            val handledByJs = result == "\"true\"" || result == "true"
            if (!handledByJs) {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        }
    }

    override fun onDestroy() {
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        webViewRef?.destroy()
        webViewRef = null
        super.onDestroy()
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    private fun HybridVaultScreen(
        driveAuthBridge: DriveAuthBridge,
        onWebViewCreated: (WebView) -> Unit,
        onOpenPhotoPicker: (Boolean) -> Unit,
        onBackAction: () -> Unit
    ) {
        val context = LocalContext.current

        val assetLoader = remember(context) {
            WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
                .build()
        }

        BackHandler {
            onBackAction()
        }

        val webView = remember(context) {
            WebView(context).apply {
                setBackgroundColor(AndroidColor.parseColor("#0B0F19"))
                overScrollMode = WebView.OVER_SCROLL_NEVER

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    allowFileAccess = false
                    allowContentAccess = true
                    mediaPlaybackRequiresUserGesture = false
                    cacheMode = WebSettings.LOAD_DEFAULT
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    setSupportZoom(false)
                    builtInZoomControls = false
                    displayZoomControls = false
                }

                addJavascriptInterface(driveAuthBridge, "AndroidBridge")

                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest
                    ): WebResourceResponse? {
                        return assetLoader.shouldInterceptRequest(request.url)
                    }
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onShowFileChooser(
                        webView: WebView?,
                        filePathCallback: ValueCallback<Array<Uri>>?,
                        fileChooserParams: FileChooserParams?
                    ): Boolean {
                        this@MainActivity.filePathCallback?.onReceiveValue(null)
                        this@MainActivity.filePathCallback = filePathCallback
                        val allowMultiple =
                            fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                        onOpenPhotoPicker(allowMultiple)
                        return true
                    }
                }

                loadUrl("https://appassets.androidplatform.net/assets/index.html")
            }
        }

        DisposableEffect(webView) {
            onWebViewCreated(webView)
            onDispose { }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0B0F19))
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            AndroidView(
                factory = { webView },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
