package com.memoshot.app
import android.app.Activity
import android.app.DownloadManager
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

// MemoShot 安卓壳 v1.1：原生启动屏、顶部加载进度、下拉刷新、文件上传/下载、
// 断网错误页、外链跳浏览器；服务器地址在 App 内设置（首次打开填写，存 SharedPreferences）。
class MainActivity : Activity() {
    companion object {
        val BRAND = Color.rgb(13, 148, 136)       // #0D9488
        val BRAND_LIGHT = Color.rgb(20, 184, 166) // #14B8A6
        val BRAND_DARK = Color.rgb(15, 118, 110)  // #0F766E
        const val REQ_FILE = 1001
    }

    private var web: WebView? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val prefs by lazy { getSharedPreferences("memoshot", MODE_PRIVATE) }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun savedServer(): String = prefs.getString("server_url", "") ?: ""

    private fun normalize(raw: String): String {
        var u = raw.trim()
        if (u.isEmpty()) return ""
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
        return u.trimEnd('/')
    }

    private fun brandGradient(): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(BRAND_LIGHT, BRAND_DARK))

    private fun roundedBg(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radiusDp).toFloat() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BRAND_DARK
        val server = savedServer()
        if (server.isEmpty()) showSetup() else showWeb(server)
    }

    // ---------- 服务器设置界面 ----------
    private fun showSetup() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = brandGradient()
            setPadding(dp(32), dp(48), dp(32), dp(32))
        }
        val icon = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(88), dp(88))
        }
        val title = TextView(this).apply {
            text = "MemoShot"; textSize = 30f; setTextColor(Color.WHITE)
            gravity = Gravity.CENTER; setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val sub = TextView(this).apply {
            text = "笔记 × 稍后读\n\n首次使用请设置你的服务器地址，保存后自动记住；\n以后在主界面右下角点 ⚙ 可随时修改。\n"
            textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        }
        val input = EditText(this).apply {
            setText(savedServer().ifEmpty { "https://memo.333002.xyz" })
            hint = "例如 https://memo.333002.xyz"
            setSingleLine(true)
            setTextColor(Color.rgb(31, 41, 55)); setHintTextColor(Color.rgb(156, 163, 175))
            background = roundedBg(Color.WHITE, 12)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val save = Button(this).apply {
            text = "保存并打开"; textSize = 16f; setTextColor(BRAND_DARK)
            background = roundedBg(Color.WHITE, 12)
        }
        save.setOnClickListener {
            val url = normalize(input.text.toString())
            if (url.isEmpty()) {
                Toast.makeText(this, "地址不能为空", Toast.LENGTH_SHORT).show()
            } else {
                prefs.edit().putString("server_url", url).apply()
                showWeb(url)
            }
        }
        root.addView(icon)
        root.addView(title)
        root.addView(sub)
        root.addView(input, LinearLayout.LayoutParams(-1, -2))
        val lp = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) }
        root.addView(save, lp)
        setContentView(root)
    }

    // ---------- 主界面 ----------
    private fun showWeb(server: String) {
        val serverHost = Uri.parse(server).host ?: ""
        val root = FrameLayout(this)

        val wv = WebView(this)
        web = wv
        val swipe = SwipeRefreshLayout(this).apply {
            setColorSchemeColors(BRAND)
            addView(wv, FrameLayout.LayoutParams(-1, -1))
            setOnRefreshListener { wv.reload() }
        }
        root.addView(swipe, FrameLayout.LayoutParams(-1, -1))
        wv.setOnScrollChangeListener { _, _, scrollY, _, _ -> swipe.isEnabled = scrollY == 0 }

        // 顶部加载进度条
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; visibility = View.GONE
            progressDrawable = roundedBg(BRAND, 0)
        }
        root.addView(progress, FrameLayout.LayoutParams(-1, dp(3)).apply { gravity = Gravity.TOP })

        // 错误页（断网/服务器连不上时显示，带重试）
        val errorBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.WHITE); visibility = View.GONE
            setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        val errTitle = TextView(this).apply {
            text = "连不上服务器"; textSize = 20f; setTextColor(Color.rgb(31, 41, 55)); gravity = Gravity.CENTER
        }
        val errMsg = TextView(this).apply {
            textSize = 14f; setTextColor(Color.rgb(107, 114, 128)); gravity = Gravity.CENTER
        }
        val retry = Button(this).apply {
            text = "重试"; setTextColor(Color.WHITE); background = roundedBg(BRAND, 10)
        }
        retry.setOnClickListener { errorBox.visibility = View.GONE; wv.reload() }
        errorBox.addView(errTitle); errorBox.addView(errMsg)
        errorBox.addView(retry, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(16) })
        root.addView(errorBox, FrameLayout.LayoutParams(-1, -1))

        // 启动屏（页面加载完成前盖住白屏，加载完淡出）
        val splash = FrameLayout(this).apply { background = brandGradient() }
        val splashInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        }
        splashInner.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(96))
        })
        splashInner.addView(TextView(this).apply {
            text = "MemoShot"; textSize = 28f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        splashInner.addView(TextView(this).apply {
            text = "笔记 × 稍后读"; textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        })
        splashInner.addView(ProgressBar(this).apply {
            indeterminateDrawable?.setTint(Color.WHITE)
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(24) })
        splash.addView(splashInner, FrameLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER })
        root.addView(splash, FrameLayout.LayoutParams(-1, -1))

        // 右下角悬浮设置按钮
        val fab = TextView(this).apply {
            text = "⚙"; textSize = 20f; gravity = Gravity.CENTER
            setTextColor(BRAND_DARK); background = roundedBg(Color.WHITE, 28)
            elevation = dp(6).toFloat()
            setOnClickListener { showSetup() }
        }
        root.addView(fab, FrameLayout.LayoutParams(dp(52), dp(52)).apply {
            gravity = Gravity.BOTTOM or Gravity.END; setMargins(0, 0, dp(16), dp(16))
        })

        setContentView(root)

        // WebView 配置
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setSupportZoom(false)
            mediaPlaybackRequiresUserGesture = false
            userAgentString = "$userAgentString MemoShotApp/1.1"
        }
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if ((u.scheme == "http" || u.scheme == "https") && u.host != serverHost) {
                    // 外部链接交给系统浏览器，App 内只留自己的站
                    try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (e: Exception) {}
                    return true
                }
                return false
            }
            override fun onPageFinished(view: WebView, url: String) {
                swipe.isRefreshing = false
                cm.flush()
                if (splash.parent != null) {
                    splash.animate().alpha(0f).setDuration(250).withEndAction { root.removeView(splash) }.start()
                }
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    errMsg.text = "\n${error.description}\n请检查网络，或确认服务器地址是否正确。\n"
                    errorBox.visibility = View.VISIBLE
                    if (splash.parent != null) root.removeView(splash)
                }
            }
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }
            override fun onShowFileChooser(
                webView: WebView, callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                val intent = try { params.createIntent() } catch (e: Exception) {
                    Intent(Intent.ACTION_GET_CONTENT).apply { type = "*/*"; addCategory(Intent.CATEGORY_OPENABLE) }
                }
                try { startActivityForResult(intent, REQ_FILE) } catch (e: Exception) {
                    fileCallback = null; return false
                }
                return true
            }
        }
        // 下载走系统下载管理器（带登录 Cookie，存到系统下载目录并通知）
        wv.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            try {
                val req = DownloadManager.Request(Uri.parse(url))
                val cookie = cm.getCookie(url)
                if (!cookie.isNullOrEmpty()) req.addRequestHeader("Cookie", cookie)
                req.addRequestHeader("User-Agent", userAgent)
                req.setMimeType(mimetype)
                req.setTitle(URLUtil.guessFileName(url, contentDisposition, mimetype))
                req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                req.setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS, URLUtil.guessFileName(url, contentDisposition, mimetype)
                )
                (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                Toast.makeText(this, "开始下载…", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e2: Exception) {}
            }
        })

        val url = when (intent?.action) {
            Intent.ACTION_SEND -> {
                val shared = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
                val m = Regex("https?://\\S+").find(shared)?.value ?: shared
                server + "/share-target?url=" + Uri.encode(m) + "&title=" + Uri.encode(intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: "")
            }
            Intent.ACTION_VIEW -> intent.dataString ?: server
            else -> server
        }
        wv.loadUrl(url)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_FILE) {
            val cb = fileCallback ?: return
            cb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            fileCallback = null
        }
    }

    override fun onBackPressed() {
        val wv = web
        if (wv != null && wv.canGoBack()) wv.goBack() else super.onBackPressed()
    }
}
