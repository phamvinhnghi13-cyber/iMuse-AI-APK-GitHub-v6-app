package com.imuse.studio

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private val defaultRepo = "phamvinhnghi13-cyber/iMuse-AI-APK-GitHub-app"

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback ?: return@registerForActivityResult
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        callback.onReceiveValue(uris)
        filePathCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Khoi tao giong doc Tieng Viet (Native Android TTS)
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val viLocale = Locale("vi", "VN")
                val res = tts?.setLanguage(viLocale)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.setLanguage(Locale.getDefault())
                }
                ttsReady = true
            }
        }

        webView = WebView(this)
        setContentView(webView)

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.databaseEnabled = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.mediaPlaybackRequiresUserGesture = false

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.addJavascriptInterface(AndroidBridge(this), "AndroidBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                    val intent = Intent(this@MainActivity, MuseWebActivity::class.java)
                    intent.putExtra("url", url)
                    startActivity(intent)
                    return true
                }
                return false
            }
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (url.startsWith("http://") || url.startsWith("https://")) {
                try {
                    val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                    val request = DownloadManager.Request(Uri.parse(url)).apply {
                        setMimeType(mimeType)
                        addRequestHeader("cookie", CookieManager.getInstance().getCookie(url))
                        addRequestHeader("User-Agent", userAgent)
                        setTitle(fileName)
                        setDescription("Đang tải video từ iMuse AI...")
                        setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                    }
                    val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    dm.enqueue(request)
                    Toast.makeText(this, "Đang tải về thư mục Downloads: $fileName", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Lỗi tải tệp: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                return try {
                    val intent = fileChooserParams?.createIntent()
                        ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                        }
                    fileChooserLauncher.launch(intent)
                    true
                } catch (e: Exception) {
                    this@MainActivity.filePathCallback = null
                    Toast.makeText(this@MainActivity, "Không thể mở bộ chọn tệp", Toast.LENGTH_SHORT).show()
                    false
                }
            }
        }

        webView.loadUrl("file:///android_asset/www/index.html")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })

        // Tu dong kiem tra ban cap nhat moi khi mo app (im lang neu da moi nhat)
        webView.postDelayed({
            checkGitHubReleaseUpdate(defaultRepo, true)
        }, 3000)
    }

    private fun parseVersionNumber(ver: String): Int {
        val digits = Regex("\\d+").findAll(ver).map { it.value.toIntOrNull() ?: 0 }.toList()
        if (digits.isEmpty()) return 0
        val major = digits.getOrElse(0) { 0 }
        val minor = digits.getOrElse(1) { 0 }
        val patch = digits.getOrElse(2) { 0 }
        return major * 10000 + minor * 100 + patch
    }

    private fun getCurrentVersionName(): String {
        return try {
            val pInfo = packageManager.getPackageInfo(packageName, 0)
            pInfo.versionName ?: "1.1.7"
        } catch (e: Exception) {
            "1.1.7"
        }
    }

    private fun checkGitHubReleaseUpdate(repoPath: String, silent: Boolean) {
        val repo = repoPath.trim().ifEmpty { defaultRepo }
        Thread {
            try {
                val apiUrl = "https://api.github.com/repos/$repo/releases/latest"
                val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "iMuseAI-Android")
                    connectTimeout = 10000
                    readTimeout = 10000
                }

                if (conn.responseCode != 200) {
                    if (!silent) {
                        runOnUiThread {
                            Toast.makeText(this, "Chưa có bản phát hành (Release) mới trên GitHub.", Toast.LENGTH_SHORT).show()
                        }
                    }
                    return@Thread
                }

                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val latestTag = json.optString("tag_name", "")
                val releaseNotes = json.optString("body", "Bản cập nhật mới cải thiện hiệu năng và tính năng.")
                val assets = json.optJSONArray("assets")

                var apkUrl = ""
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url", "")
                            break
                        }
                    }
                }

                val currentVer = getCurrentVersionName()
                val isNewer = parseVersionNumber(latestTag) > parseVersionNumber(currentVer)

                runOnUiThread {
                    if (isNewer && apkUrl.isNotEmpty()) {
                        AlertDialog.Builder(this)
                            .setTitle("Có bản cập nhật mới ($latestTag)")
                            .setMessage("Phiên bản hiện tại: v$currentVer\nBản mới: $latestTag\n\nCài đè trực tiếp và giữ nguyên toàn bộ dữ liệu (tài khoản, Gemini Key, thư viện).\n\n$releaseNotes")
                            .setPositiveButton("Cập nhật ngay") { _, _ ->
                                downloadAndInstallApk(apkUrl, latestTag)
                            }
                            .setNegativeButton("Để sau", null)
                            .show()
                    } else if (!silent) {
                        Toast.makeText(this, "Bạn đang dùng phiên bản mới nhất (v$currentVer).", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                if (!silent) {
                    runOnUiThread {
                        Toast.makeText(this, "Không kiểm tra được cập nhật: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }.start()
    }

    private fun downloadAndInstallApk(apkUrl: String, versionTag: String) {
        Toast.makeText(this, "Đang tải bản cập nhật $versionTag...", Toast.LENGTH_LONG).show()
        Thread {
            try {
                val outDir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: cacheDir
                if (!outDir.exists()) outDir.mkdirs()
                val apkFile = File(outDir, "iMuse-AI-update.apk")
                if (apkFile.exists()) apkFile.delete()

                val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 30000
                }
                conn.inputStream.use { input ->
                    FileOutputStream(apkFile).use { output ->
                        input.copyTo(output)
                    }
                }

                runOnUiThread {
                    installApkFile(apkFile)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Lỗi tải bản cập nhật: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun installApkFile(apkFile: File) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
                Toast.makeText(this, "Hãy bật quyền 'Cài đặt ứng dụng không xác định' cho iMuse AI rồi thử lại.", Toast.LENGTH_LONG).show()
                val permIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(permIntent)
                return
            }

            val apkUri = FileProvider.getUriForFile(this, "$packageName.fileprovider", apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(installIntent)
        } catch (e: Exception) {
            Toast.makeText(this, "Không mở được trình cài đặt: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onPause() {
        super.onPause()
        tts?.stop()
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    inner class AndroidBridge(private val ctx: Context) {
        @JavascriptInterface
        fun checkForUpdates(repoPath: String, silent: Boolean) {
            checkGitHubReleaseUpdate(repoPath, silent)
        }

        @JavascriptInterface
        fun getAppVersion(): String {
            return getCurrentVersionName()
        }

        @JavascriptInterface
        fun speakText(text: String, rate: Float, pitch: Float) {
            runOnUiThread {
                if (ttsReady && text.isNotBlank()) {
                    tts?.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
                    tts?.setPitch(pitch.coerceIn(0.5f, 2.0f))
                    tts?.speak(
                        text,
                        TextToSpeech.QUEUE_FLUSH,
                        null,
                        "imuse_tts_${System.currentTimeMillis()}"
                    )
                }
            }
        }

        @JavascriptInterface
        fun stopSpeaking() {
            runOnUiThread {
                tts?.stop()
            }
        }

        @JavascriptInterface
        fun openMuseWeb(accountName: String) {
            runOnUiThread {
                val intent = Intent(ctx, MuseWebActivity::class.java)
                intent.putExtra("url", "https://muse.ai")
                intent.putExtra("account", accountName)
                startActivity(intent)
            }
        }

        @JavascriptInterface
        fun openWindscribe() {
            runOnUiThread {
                val pm = ctx.packageManager
                val launchIntent = pm.getLaunchIntentForPackage("com.windscribe.vpn")
                if (launchIntent != null) {
                    startActivity(launchIntent)
                } else {
                    Toast.makeText(ctx, "Chưa cài Windscribe VPN — mở trang tải...", Toast.LENGTH_SHORT).show()
                    val marketIntent = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://play.google.com/store/apps/details?id=com.windscribe.vpn")
                    )
                    startActivity(marketIntent)
                }
            }
        }

        @JavascriptInterface
        fun saveBase64File(base64Data: String, fileName: String, mimeType: String) {
            try {
                val cleanBase64 = if (base64Data.contains(",")) {
                    base64Data.substringAfter(",")
                } else {
                    base64Data
                }
                val bytes = Base64.decode(cleanBase64, Base64.DEFAULT)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, mimeType)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/iMuseAI")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = ctx.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw Exception("Không tạo được tệp trong Downloads")
                    resolver.openOutputStream(uri)?.use { it.write(bytes) }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } else {
                    val dir = File(
                        ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                        "iMuseAI"
                    )
                    if (!dir.exists()) dir.mkdirs()
                    val outFile = File(dir, fileName)
                    FileOutputStream(outFile).use { it.write(bytes) }
                }

                runOnUiThread {
                    Toast.makeText(ctx, "Đã lưu vào Downloads/iMuseAI/$fileName", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(ctx, "Lỗi lưu video: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun copyToClipboard(text: String) {
            runOnUiThread {
                val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("iMuse AI", text))
                Toast.makeText(ctx, "Đã sao chép vào bộ nhớ tạm", Toast.LENGTH_SHORT).show()
            }
        }

        @JavascriptInterface
        fun showToast(msg: String) {
            runOnUiThread {
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
