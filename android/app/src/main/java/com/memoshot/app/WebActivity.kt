package com.memoshot.app

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.graphics.Color
import android.webkit.WebChromeClient

// 只用来看文章类 HTML 页面（阅读器 / 离线快照）的小 WebView 页，带登录 Cookie
class WebActivity : Activity() {
    private var web: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        window.statusBarColor = Ui.BRAND_DARK
        val url = intent.getStringExtra("url") ?: ""
        val title = intent.getStringExtra("title") ?: "MemoShot"

        val root = FrameLayout(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Ui.CARD)
            setPadding(Ui.dp(this@WebActivity, 8), Ui.dp(this@WebActivity, 10), Ui.dp(this@WebActivity, 16), Ui.dp(this@WebActivity, 10))
        }
        header.addView(TextView(this).apply {
            text = " ← "; textSize = 20f; setTextColor(Ui.INK)
            setOnClickListener { finish() }
        })
        header.addView(TextView(this).apply {
            text = title; textSize = 17f; setTextColor(Ui.INK)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        col.addView(header)

        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; visibility = View.GONE
        }
        col.addView(progress, LinearLayout.LayoutParams(-1, Ui.dp(this, 3)))

        val wv = WebView(this)
        web = wv
        col.addView(wv, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(col)
        setContentView(root)

        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        if (Api.cookie.isNotEmpty()) cm.setCookie(Api.server, Api.cookie)
        cm.setAcceptThirdPartyCookies(wv, true)
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.webViewClient = WebViewClient()
        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) {
                progress.progress = p
                progress.visibility = if (p in 1..99) View.VISIBLE else View.GONE
            }
        }
        wv.loadUrl(url)
    }

    override fun onBackPressed() {
        val wv = web
        if (wv != null && wv.canGoBack()) wv.goBack() else super.onBackPressed()
    }
}
