package com.memoshot.app

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.webkit.CookieManager
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

// 全屏看图：双指缩放 / 双击放大 / 拖动，点 ✕ 或按返回键关闭
class ImageViewerActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent.getStringExtra("path") ?: ""
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val wv = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
        }
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        if (Api.cookie.isNotEmpty()) cm.setCookie(Api.server, Api.cookie)
        val url = if (path.startsWith("http")) path else Api.server + path
        val html = "<html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=5.0, user-scalable=yes\">" +
            "<style>html,body{margin:0;padding:0;background:#000;height:100%}body{display:flex;align-items:center;justify-content:center}img{max-width:100%;height:auto}</style>" +
            "</head><body><img src=\"" + url + "\"></body></html>"
        wv.loadDataWithBaseURL(Api.server, html, "text/html", "utf-8", null)
        root.addView(wv, FrameLayout.LayoutParams(-1, -1))
        val close = TextView(this).apply {
            text = "✕"; textSize = 19f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = Ui.rounded(Color.argb(150, 0, 0, 0), 20, this@ImageViewerActivity)
            setOnClickListener { finish() }
        }
        root.addView(close, FrameLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)).apply {
            gravity = Gravity.TOP or Gravity.END
            setMargins(0, Ui.dp(this@ImageViewerActivity, 14), Ui.dp(this@ImageViewerActivity, 14), 0)
        })
        setContentView(root)
    }
}
