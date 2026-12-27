package zw.co.tinytoes.app

import android.Manifest
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.ContentValues
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import java.io.File
import java.io.FileOutputStream
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.PermissionRequest
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.firebase.messaging.FirebaseMessaging
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private lateinit var webView: WebView
    private var fileChooserCallback: android.webkit.ValueCallback<Array<Uri>>? = null
    private var pendingRoute: String? = null
    private var pendingCameraRequest: PermissionRequest? = null

    private val productionUrl = "https://tinytoes-1sn.pages.dev/"
    private val allowedHost = "tinytoes-1sn.pages.dev"

    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = fileChooserCallback ?: return@registerForActivityResult
        fileChooserCallback = null
        val data = result.data
        val results = if (result.resultCode == RESULT_OK && data != null) {
            WebChromeClient.FileChooserParams.parseResult(result.resultCode, data)
        } else null
        callback.onReceiveValue(results)
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val request = pendingCameraRequest
        pendingCameraRequest = null
        if (granted && request != null && request.resources?.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE) == true) {
            request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
        } else {
            request?.deny()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingRoute = intent?.getStringExtra(EXTRA_ROUTE)
        createNotificationChannel()
        requestNotificationPermissionIfNeeded()
        // Keep Android system bars outside the WebView viewport. This prevents
        // the clock, battery and Wi-Fi indicators from drawing over the school header.
        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = android.graphics.Color.WHITE
        window.navigationBarColor = android.graphics.Color.WHITE
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        webView = WebView(this).apply {
            addJavascriptInterface(TinyToesDownloadBridge(), "TinyToesAndroid")
            setBackgroundColor(android.graphics.Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.loadsImagesAutomatically = true
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.setSupportMultipleWindows(false)
            settings.allowFileAccess = false
            settings.allowContentAccess = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.setSupportZoom(false)
            settings.userAgentString = settings.userAgentString + " TinyToesAndroid/1.0.0"
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    when (uri.scheme?.lowercase()) {
                        "tel", "mailto", "sms" -> {
                            runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                            return true
                        }
                        "https" -> {
                            if (uri.host == allowedHost || uri.host?.endsWith(".$allowedHost") == true) return false
                            runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                            return true
                        }
                        else -> return true
                    }
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    super.onPageFinished(view, url)
                    registerNativeTokenWithWebSession()
                    deliverPendingRoute()
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) {
                    runOnUiThread {
                        val originHost = runCatching { Uri.parse(request.origin.toString()).host }.getOrNull()
                        val trustedOrigin = originHost == allowedHost || originHost?.endsWith(".$allowedHost") == true
                        val asksForCamera = request.resources?.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE) == true
                        if (!trustedOrigin || !asksForCamera) {
                            request.deny()
                        } else if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                            request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                        } else {
                            pendingCameraRequest?.deny()
                            pendingCameraRequest = request
                            cameraPermission.launch(Manifest.permission.CAMERA)
                        }
                    }
                }

                override fun onShowFileChooser(
                    view: WebView,
                    filePathCallback: android.webkit.ValueCallback<Array<Uri>>,
                    fileChooserParams: FileChooserParams
                ): Boolean {
                    fileChooserCallback?.onReceiveValue(null)
                    fileChooserCallback = filePathCallback
                    return try {
                        filePicker.launch(fileChooserParams.createIntent())
                        true
                    } catch (_: Exception) {
                        fileChooserCallback = null
                        false
                    }
                }
            }

            setDownloadListener(DownloadListener { url, userAgent, _, mimeType, _ ->
                // Blob/data PDFs are saved through TinyToesDownloadBridge by the web app.
                // DownloadManager cannot fetch a WebView blob URL; ignoring it avoids a
                // second, misleading "unable to download" message.
                if (url.startsWith("blob:", ignoreCase = true) || url.startsWith("data:", ignoreCase = true)) {
                    return@DownloadListener
                }
                try {
                    val request = DownloadManager.Request(Uri.parse(url))
                        .setMimeType(mimeType)
                        .addRequestHeader("User-Agent", userAgent)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "TinyToes-" + System.currentTimeMillis())
                    (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                    Toast.makeText(this@MainActivity, "Download started", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "Unable to start download", Toast.LENGTH_LONG).show()
                }
            })
        }

        setContentView(webView)
        // Android now applies system-bar insets to the app window; the WebView starts below the status bar.
        if (savedInstanceState == null) webView.loadUrl(productionUrl) else webView.restoreState(savedInstanceState)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) registerNativeTokenWithWebSession()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingRoute = intent.getStringExtra(EXTRA_ROUTE)
        deliverPendingRoute()
    }

    private fun registerNativeTokenWithWebSession() {
        if (!::webView.isInitialized) return
        FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
            if (token.isNullOrBlank() || !::webView.isInitialized) return@addOnSuccessListener
            val quotedToken = JSONObject.quote(token)
            val script = """
                (function() {
                  window.__tinyToesAndroidToken = $quotedToken;
                  const register = function() {
                    const t = window.__tinyToesAndroidToken;
                    if (t && window.TinyToesAPI && typeof window.TinyToesAPI.registerPushToken === 'function') {
                      window.TinyToesAPI.registerPushToken(t, 'android').catch(function(){});
                    }
                  };
                  if (!window.__tinyToesAndroidPushHooked) {
                    window.addEventListener('tinytoes:session-ready', register);
                    window.__tinyToesAndroidPushHooked = true;
                  }
                  register();
                })();
            """.trimIndent()
            webView.evaluateJavascript(script, null)
        }
    }

    private fun deliverPendingRoute() {
        val route = pendingRoute ?: return
        val allowed = setOf("dashboard", "learners", "attendance", "receipts", "reception", "transport", "expenses", "alerts", "reports", "messages", "care", "lesson-plans", "parent_messages")
        if (route !in allowed || !::webView.isInitialized) return
        pendingRoute = null
        val quoted = JSONObject.quote(route)
        webView.evaluateJavascript("""
            (function() {
              const open = function() { if (typeof window.switchRoleTab === 'function') window.switchRoleTab($quoted); };
              if (!window.__tinyToesAndroidRouteHooked) {
                window.addEventListener('tinytoes:session-ready', open);
                window.__tinyToesAndroidRouteHooked = true;
              }
              open();
            })();
        """.trimIndent(), null)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "TinyToes school alerts", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "Important school and account activity alerts" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::webView.isInitialized) webView.saveState(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        fileChooserCallback?.onReceiveValue(null)
        fileChooserCallback = null
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    private inner class TinyToesDownloadBridge {
        @JavascriptInterface
        fun saveBase64File(encoded: String, filename: String, mimeType: String): Boolean {
            return try {
                val bytes = Base64.decode(encoded, Base64.DEFAULT)
                val safeName = filename.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120).ifBlank { "TinyToes-download.pdf" }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                        put(MediaStore.MediaColumns.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/TinyToes")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
                    contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
                    val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    contentResolver.update(uri, ready, null, null)
                } else {
                    val folder = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "TinyToes").apply { mkdirs() }
                    FileOutputStream(File(folder, safeName)).use { it.write(bytes) }
                }
                true
            } catch (error: Exception) {
                false
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "tinytoes_school_alerts"
        const val EXTRA_ROUTE = "tinytoes_notification_route"
    }
}
