package zw.co.tinytoes.app

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : ComponentActivity() {
    private lateinit var webView: WebView
    private lateinit var environmentLabel: TextView
    private var fileChooserCallback: android.webkit.ValueCallback<Array<Uri>>? = null

    private val productionUrl = "https://tinytoes-1sn.pages.dev/"
    private val previewUrl = "https://integration-preview.tinytoes-1sn.pages.dev/"
    private val prefs by lazy { getSharedPreferences("tinytoes_app", Context.MODE_PRIVATE) }

    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = fileChooserCallback ?: return@registerForActivityResult
        fileChooserCallback = null
        val data = result.data
        val results = if (result.resultCode == RESULT_OK && data != null) {
            WebChromeClient.FileChooserParams.parseResult(result.resultCode, data)
        } else null
        callback.onReceiveValue(results)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.WHITE)
        }
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(7), dp(8), dp(7))
            setBackgroundColor(android.graphics.Color.WHITE)
        }
        val title = TextView(this).apply {
            text = "Tiny Toes"
            textSize = 18f
            setTextColor(android.graphics.Color.rgb(60, 27, 76))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        environmentLabel = TextView(this).apply {
            textSize = 11f
            setPadding(dp(8), 0, dp(8), 0)
            setTextColor(android.graphics.Color.DKGRAY)
        }
        val menuButton = Button(this).apply {
            text = "⋮"
            textSize = 22f
            minWidth = dp(44)
            setOnClickListener { showEnvironmentMenu(it) }
        }
        topBar.addView(title, LinearLayout.LayoutParams(0, dp(44), 1f))
        topBar.addView(environmentLabel)
        topBar.addView(menuButton, LinearLayout.LayoutParams(dp(48), dp(44)))
        root.addView(topBar)

        webView = WebView(this).apply {
            setBackgroundColor(android.graphics.Color.rgb(245, 246, 249))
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
                        "http", "https" -> return false
                        else -> return true
                    }
                }
            }
            webChromeClient = object : WebChromeClient() {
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
            setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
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
        root.addView(webView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        updateEnvironmentLabel()
        val start = if (prefs.getBoolean("use_preview", false)) previewUrl else productionUrl
        if (savedInstanceState == null) webView.loadUrl(start) else webView.restoreState(savedInstanceState)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun showEnvironmentMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add("Open Live Production").setOnMenuItemClickListener {
                prefs.edit().putBoolean("use_preview", false).apply()
                updateEnvironmentLabel()
                webView.loadUrl(productionUrl)
                true
            }
            menu.add("Open Preview / Testing").setOnMenuItemClickListener {
                prefs.edit().putBoolean("use_preview", true).apply()
                updateEnvironmentLabel()
                webView.loadUrl(previewUrl)
                true
            }
            menu.add("Refresh").setOnMenuItemClickListener {
                webView.reload()
                true
            }
            show()
        }
    }

    private fun updateEnvironmentLabel() {
        environmentLabel.text = if (prefs.getBoolean("use_preview", false)) "PREVIEW" else "LIVE"
    }

    override fun onSaveInstanceState(outState: Bundle) {
        webView.saveState(outState)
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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
