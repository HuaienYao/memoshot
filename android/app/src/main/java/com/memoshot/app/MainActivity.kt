package com.memoshot.app
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
class MainActivity : AppCompatActivity() {
    companion object { const val SERVER_URL = "http://192.168.1.100:8025" } // ← 改成你的 MemoShot 地址
    private lateinit var web: WebView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this); setContentView(web)
        web.settings.javaScriptEnabled = true; web.settings.domStorageEnabled = true
        web.webViewClient = WebViewClient()
        val url = when (intent?.action) {
            Intent.ACTION_SEND -> {
                val shared = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
                val m = Regex("https?://\\S+").find(shared)?.value ?: shared
                SERVER_URL + "/share-target?url=" + Uri.encode(m) + "&title=" + Uri.encode(intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: "")
            }
            Intent.ACTION_VIEW -> intent.dataString ?: SERVER_URL
            else -> SERVER_URL
        }
        web.loadUrl(url)
    }
    override fun onBackPressed() { if (web.canGoBack()) web.goBack() else super.onBackPressed() }
}
