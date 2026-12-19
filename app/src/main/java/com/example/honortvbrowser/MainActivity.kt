package com.example.honortvbrowser

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.net.URLEncoder

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var topBar: LinearLayout
    private lateinit var btnUrlBar: Button
    private lateinit var btnCursorMode: Button
    private lateinit var btnUaMode: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var virtualCursor: ImageView
    private lateinit var webContainer: FrameLayout

    private var remoteServer: WebRemoteServer? = null
    private var localIp: String = "127.0.0.1"
    private var cursorMode = false
    private var desktopUa = true
    private var cursorX = 400f
    private var cursorY = 300f

    private val desktopUserAgent =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private val mobileUserAgent =
        "Mozilla/5.0 (Linux; Android 9; LOK-350) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.web_view)
        topBar = findViewById(R.id.top_bar)
        btnUrlBar = findViewById(R.id.btn_url_bar)
        btnCursorMode = findViewById(R.id.btn_cursor_mode)
        btnUaMode = findViewById(R.id.btn_ua_mode)
        progressBar = findViewById(R.id.progress_bar)
        virtualCursor = findViewById(R.id.virtual_cursor)
        webContainer = findViewById(R.id.web_container)

        localIp = getLocalIpAddress() ?: "127.0.0.1"

        setupWebView()
        setupButtons()

        remoteServer = WebRemoteServer(
            port = 8899,
            getCurrentUrl = { webView.url ?: "" },
            onNavigate = { target ->
                runOnUiThread {
                    navigateToInput(target)
                    Toast.makeText(this, "手机推送打开: $target", Toast.LENGTH_SHORT).show()
                }
            }
        ).also { it.start() }

        loadHomePortal()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            userAgentString = desktopUserAgent
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                progressBar.visibility = View.VISIBLE
                if (url != null && !url.startsWith("data:")) {
                    btnUrlBar.text = url
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                progressBar.visibility = View.GONE
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar.progress = newProgress
                if (newProgress == 100) progressBar.visibility = View.GONE
            }
        }

        // 支持直接点击网页里的 .apk 链接下载并安装
        webView.setDownloadListener { url, _, _, _, _ ->
            if (url.lowercase().contains(".apk")) {
                downloadAndInstallApk(url)
            } else {
                Toast.makeText(this, "暂不支持下载此类型文件: $url", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun setupButtons() {
        findViewById<Button>(R.id.btn_back).setOnClickListener {
            if (webView.canGoBack()) webView.goBack() else loadHomePortal()
        }
        findViewById<Button>(R.id.btn_forward).setOnClickListener {
            if (webView.canGoForward()) webView.goForward()
        }
        findViewById<Button>(R.id.btn_reload).setOnClickListener {
            webView.reload()
        }
        findViewById<Button>(R.id.btn_home).setOnClickListener {
            loadHomePortal()
        }
        btnUrlBar.setOnClickListener {
            showAddressDialog()
        }
        btnCursorMode.setOnClickListener {
            toggleCursorMode()
        }
        btnUaMode.setOnClickListener {
            desktopUa = !desktopUa
            webView.settings.userAgentString = if (desktopUa) desktopUserAgent else mobileUserAgent
            btnUaMode.text = if (desktopUa) "UA: 桌面版" else "UA: 手机版"
            webView.reload()
        }
        findViewById<Button>(R.id.btn_hide_bar).setOnClickListener {
            topBar.visibility = View.GONE
            Toast.makeText(this, "已进入全屏，按遥控器【菜单键】恢复顶部栏", Toast.LENGTH_LONG).show()
        }
    }

    private fun toggleCursorMode() {
        cursorMode = !cursorMode
        if (cursorMode) {
            btnCursorMode.text = "虚拟鼠标: 开"
            cursorX = webContainer.width / 2f
            cursorY = webContainer.height / 2f
            updateCursorPosition()
            virtualCursor.visibility = View.VISIBLE
            webView.requestFocus()
            Toast.makeText(this, "方向键移动红点，确定键模拟点击，菜单键退出鼠标", Toast.LENGTH_LONG).show()
        } else {
            btnCursorMode.text = "虚拟鼠标: 关"
            virtualCursor.visibility = View.GONE
        }
    }

    private fun updateCursorPosition() {
        val maxX = (webContainer.width - virtualCursor.width).coerceAtLeast(0).toFloat()
        val maxY = (webContainer.height - virtualCursor.height).coerceAtLeast(0).toFloat()
        cursorX = cursorX.coerceIn(0f, maxX)
        cursorY = cursorY.coerceIn(0f, maxY)
        virtualCursor.x = cursorX
        virtualCursor.y = cursorY
    }

    private fun simulateTouchClick(x: Float, y: Float) {
        val downTime = SystemClock.uptimeMillis()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
        val upEvent = MotionEvent.obtain(downTime, downTime + 50, MotionEvent.ACTION_UP, x, y, 0)
        webView.dispatchTouchEvent(downEvent)
        webView.dispatchTouchEvent(upEvent)
        downEvent.recycle()
        upEvent.recycle()
    }

    private fun showAddressDialog() {
        val current = webView.url?.takeIf { !it.startsWith("data:") } ?: ""
        val input = EditText(this).apply {
            setText(current)
            hint = "输入网址（如 baidu.com）或搜索关键词"
            setSingleLine(true)
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("输入网址或搜索词（手机访问 $localIp:8899 可代输入）")
            .setView(input)
            .setPositiveButton("前往") { _, _ ->
                navigateToInput(input.text.toString())
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun navigateToInput(raw: String) {
        val s = raw.trim()
        if (s.isEmpty()) return
        val targetUrl = when {
            s.startsWith("http://") || s.startsWith("https://") -> s
            s.contains(".") && !s.contains(" ") -> "https://$s"
            else -> "https://www.baidu.com/s?wd=${URLEncoder.encode(s, "UTF-8")}"
        }
        btnUrlBar.text = targetUrl
        webView.loadUrl(targetUrl)
    }

    private fun loadHomePortal() {
        btnUrlBar.text = "荣耀大屏浏览器 · 快捷导航主页"
        val html = """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<style>
  body { background: #0d1117; color: #f8fafc; font-family: sans-serif; margin: 0; padding: 36px 48px; }
  h1 { font-size: 28px; margin-bottom: 6px; }
  .sub { color: #94a3b8; font-size: 15px; margin-bottom: 28px; }
  .grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 18px; }
  a.card {
    display: block; background: #161b22; border: 2px solid #30363d; border-radius: 12px;
    padding: 22px 18px; text-decoration: none; color: #fff; font-size: 18px; font-weight: bold;
  }
  a.card:focus, a.card:hover { background: #2563eb; border-color: #ffffff; outline: none; }
  .desc { display: block; font-size: 13px; color: #94a3b8; font-weight: normal; margin-top: 6px; }
  a.card:focus .desc { color: #e2e8f0; }
</style>
</head>
<body>
  <h1>荣耀大屏浏览器</h1>
  <div class="sub">手机同局域网打开 <b>http://$localIp:8899</b> 可直接推网址 · 网页点击 .apk 链接可直接安装</div>
  <div class="grid">
    <a class="card" href="https://www.baidu.com">百度搜索<span class="desc">国内常用网页搜索</span></a>
    <a class="card" href="https://cn.bing.com">必应 Bing<span class="desc">清爽无广告搜索</span></a>
    <a class="card" href="https://www.bilibili.com">哔哩哔哩<span class="desc">B站网页版视频</span></a>
    <a class="card" href="https://github.com">GitHub<span class="desc">开源项目与 Releases 下载</span></a>
    <a class="card" href="https://www.zhihu.com">知乎<span class="desc">问答与文章阅读</span></a>
    <a class="card" href="https://www.douyin.com">抖音网页版<span class="desc">大屏刷短视频</span></a>
    <a class="card" href="https://tv.cctv.com/live/">CCTV 官网直播<span class="desc">央视全频道网页直播</span></a>
    <a class="card" href="https://midi.city">在线 MIDI 测试<span class="desc">电钢琴 USB 连线按键测试</span></a>
  </div>
</body>
</html>"""
        webView.loadDataWithBaseURL("https://home.local/", html, "text/html", "UTF-8", null)
    }

    private fun downloadAndInstallApk(urlStr: String) {
        Toast.makeText(this, "检测到 APK，开始后台下载...", Toast.LENGTH_LONG).show()
        Thread {
            try {
                val apkDir = File(cacheDir, "apks").apply { if (!exists()) mkdirs() }
                val outFile = File(apkDir, "browser_download_${System.currentTimeMillis()}.apk")
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 30000
                    setRequestProperty("User-Agent", desktopUserAgent)
                }
                if (conn.responseCode !in 200..299) throw RuntimeException("HTTP ${conn.responseCode}")
                conn.inputStream.use { input ->
                    outFile.outputStream().use { output -> input.copyTo(output) }
                }
                conn.disconnect()

                runOnUiThread {
                    val uri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        FileProvider.getUriForFile(this, "$packageName.fileprovider", outFile)
                    } else {
                        Uri.fromFile(outFile)
                    }
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(intent)
                }
            } catch (t: Throwable) {
                runOnUiThread {
                    Toast.makeText(this, "APK 下载失败: ${t.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (topBar.visibility != View.VISIBLE) {
                topBar.visibility = View.VISIBLE
                btnUrlBar.requestFocus()
            } else if (cursorMode) {
                toggleCursorMode()
            } else {
                topBar.visibility = View.GONE
            }
            return true
        }

        if (cursorMode) {
            val step = 36f
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    cursorY -= step
                    updateCursorPosition()
                    if (cursorY <= 0f) webView.scrollBy(0, -120)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    cursorY += step
                    updateCursorPosition()
                    val maxY = (webContainer.height - virtualCursor.height).toFloat()
                    if (cursorY >= maxY) webView.scrollBy(0, 120)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    cursorX -= step
                    updateCursorPosition()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    cursorX += step
                    updateCursorPosition()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    simulateTouchClick(cursorX + 14f, cursorY + 14f)
                    return true
                }
            }
        }

        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (cursorMode) {
                toggleCursorMode()
                return true
            }
            if (webView.canGoBack()) {
                webView.goBack()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun getLocalIpAddress(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (iface.isLoopback || !iface.isUp) continue
                val addresses = iface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return addr.hostAddress
                    }
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        remoteServer?.stop()
        webView.destroy()
    }
}
