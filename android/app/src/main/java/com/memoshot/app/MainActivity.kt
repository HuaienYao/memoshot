package com.memoshot.app
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

// 服务器地址不再写死在代码里：首次打开 App 显示设置界面，
// 用户填入自己的 MemoShot 地址后存到 SharedPreferences，之后自动使用；
// 页面右上角的 ⚙ 按钮可随时重新设置。
class MainActivity : Activity() {
    private var web: WebView? = null
    private val prefs by lazy { getSharedPreferences("memoshot", MODE_PRIVATE) }

    private fun savedServer(): String = prefs.getString("server_url", "") ?: ""

    private fun normalize(raw: String): String {
        var u = raw.trim()
        if (u.isEmpty()) return ""
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
        return u.trimEnd('/')
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val server = savedServer()
        if (server.isEmpty()) showSetup() else showWeb(server)
    }

    private fun showSetup() {
        val pad = (24 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val title = TextView(this).apply { text = "MemoShot"; textSize = 28f }
        val desc = TextView(this).apply {
            text = "\n首次使用请设置你的 MemoShot 服务器地址。\n保存后自动记住，以后在页面右上角点 ⚙ 可以修改。\n"
            textSize = 14f
        }
        val input = EditText(this).apply {
            setText(savedServer().ifEmpty { "https://memo.333002.xyz" })
            hint = "例如 https://memo.333002.xyz"
            setSingleLine(true)
        }
        val save = Button(this).apply { text = "保存并打开" }
        save.setOnClickListener {
            val url = normalize(input.text.toString())
            if (url.isEmpty()) {
                Toast.makeText(this, "地址不能为空", Toast.LENGTH_SHORT).show()
            } else {
                prefs.edit().putString("server_url", url).apply()
                showWeb(url)
            }
        }
        layout.addView(title)
        layout.addView(desc)
        layout.addView(input)
        layout.addView(save)
        setContentView(layout)
    }

    private fun showWeb(server: String) {
        val frame = FrameLayout(this)
        val wv = WebView(this)
        web = wv
        frame.addView(wv, FrameLayout.LayoutParams(-1, -1))
        val gear = Button(this).apply {
            text = "⚙"
            alpha = 0.55f
            setOnClickListener { showSetup() }
        }
        val lp = FrameLayout.LayoutParams(-2, -2).apply { gravity = Gravity.TOP or Gravity.END }
        frame.addView(gear, lp)
        setContentView(frame)

        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.webViewClient = WebViewClient()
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

    override fun onBackPressed() {
        val wv = web
        if (wv != null && wv.canGoBack()) wv.goBack() else super.onBackPressed()
    }
}
