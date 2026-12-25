package com.memoshot.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject

// 详情页（原生）：笔记看全文+附件图；书签看标题/封面/正文，操作都是原生按钮调 API
class DetailActivity : Activity() {
    private lateinit var item: JSONObject
    private var isBookmark = false
    private var id = 0

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        window.statusBarColor = Ui.BRAND_DARK
        item = JSONObject(intent.getStringExtra("item") ?: "{}")
        id = item.optInt("id")
        isBookmark = item.optString("type") == "bookmark"
        buildUi()
    }

    private fun sectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text; textSize = 14f; setTextColor(Ui.INK)
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(18), 0, dp(6))
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.PAGE_BG)
        }
        // 顶栏
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Ui.CARD)
            setPadding(dp(8), dp(10), dp(16), dp(10))
        }
        header.addView(TextView(this).apply {
            text = " ← "; textSize = 20f; setTextColor(Ui.INK)
            setOnClickListener { finish() }
        })
        header.addView(TextView(this).apply {
            text = if (isBookmark) "书签详情" else "笔记详情"
            textSize = 17f; setTextColor(Ui.INK)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        root.addView(header)

        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(20))
        }
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        if (isBookmark) {
            body.addView(TextView(this).apply {
                text = item.optString("title").ifEmpty { item.optString("url") }
                textSize = 20f; setTextColor(Ui.INK)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setLineSpacing(0f, 1.2f)
            })
            val mins = item.optInt("reading_minutes")
            body.addView(TextView(this).apply {
                text = "${Ui.hostOf(item.optString("url"))}${if (mins > 0) " · 约 $mins 分钟" else ""} · ${Ui.fmtTime(item.optString("created_at"))}"
                textSize = 12.5f; setTextColor(Ui.SUB)
                setPadding(0, dp(6), 0, 0)
            })
            if (item.optBoolean("has_thumb")) {
                val img = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = Ui.rounded(Color.rgb(229, 231, 235), 10, this@DetailActivity)
                }
                body.addView(img, LinearLayout.LayoutParams(-1, dp(190)).apply { topMargin = dp(12) })
                Api.loadBitmap("/thumb/$id") { bmp -> if (bmp != null) img.setImageBitmap(bmp) }
                img.setOnClickListener {
                    val intent = Intent(this@DetailActivity, ImageViewerActivity::class.java)
                    intent.putExtra("path", "/thumb/$id")
                    startActivity(intent)
                }
            }
            val desc = item.optString("description")
            if (desc.isNotEmpty()) {
                body.addView(sectionTitle("摘要"))
                body.addView(TextView(this).apply {
                    text = desc; textSize = 15f; setTextColor(Color.rgb(55, 65, 81)); setLineSpacing(0f, 1.4f)
                })
            }
            val note = item.optString("content")
            if (note.isNotEmpty()) {
                body.addView(sectionTitle("我的备注"))
                body.addView(TextView(this).apply {
                    text = Md.render(note); textSize = 15f; setTextColor(Color.rgb(55, 65, 81)); setLineSpacing(0f, 1.4f)
                    movementMethod = android.text.method.LinkMovementMethod.getInstance()
                })
            }
            val text = item.optString("text_content")
            if (text.isNotEmpty()) {
                body.addView(sectionTitle("正文"))
                val card = TextView(this).apply {
                    this.text = text; textSize = 15f; setTextColor(Color.rgb(55, 65, 81))
                    setLineSpacing(0f, 1.5f)
                    background = Ui.rounded(Ui.CARD, 10, this@DetailActivity)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                }
                body.addView(card)
            }
        } else {
            body.addView(TextView(this).apply {
                text = Md.render(item.optString("content"))
                textSize = 16f; setTextColor(Ui.INK); setLineSpacing(0f, 1.45f)
                movementMethod = android.text.method.LinkMovementMethod.getInstance()
            })
            body.addView(TextView(this).apply {
                text = Ui.fmtTime(item.optString("created_at"))
                textSize = 12.5f; setTextColor(Ui.SUB)
                setPadding(0, dp(8), 0, 0)
            })
            val link = item.optString("url")
            if (link.isNotEmpty()) {
                body.addView(sectionTitle("附带链接"))
                body.addView(TextView(this).apply {
                    text = item.optString("title").ifEmpty { link }
                    textSize = 15f; setTextColor(Ui.BRAND_DARK)
                    setOnClickListener { openExternal(link) }
                })
            }
        }

        // 标签
        val tags = item.optJSONArray("tags")
        if (tags != null && tags.length() > 0) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(14), 0, 0)
            }
            for (i in 0 until tags.length()) {
                row.addView(Ui.tagChip(this, tags.optString(i)), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
            }
            body.addView(row)
        }

        // 附件
        val atts = item.optJSONArray("attachments")
        if (atts != null && atts.length() > 0) {
            body.addView(sectionTitle("附件"))
            for (i in 0 until atts.length()) {
                val a = atts.optJSONObject(i) ?: continue
                if (a.optBoolean("is_image")) {
                    val img = ImageView(this).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = Ui.rounded(Color.rgb(229, 231, 235), 10, this@DetailActivity)
                    }
                    body.addView(img, LinearLayout.LayoutParams(-1, dp(200)).apply { bottomMargin = dp(8) })
                    val path = a.optString("url")
                    Api.loadBitmap(path) { bmp -> if (bmp != null) img.setImageBitmap(bmp) }
                    img.setOnClickListener {
                        val intent = Intent(this@DetailActivity, ImageViewerActivity::class.java)
                        intent.putExtra("path", path)
                        startActivity(intent)
                    }
                } else {
                    body.addView(TextView(this).apply {
                        val kb = a.optLong("size") / 1024
                        text = "📎 ${a.optString("name")}（${kb} KB）"
                        textSize = 14f; setTextColor(Color.rgb(55, 65, 81))
                        setPadding(0, dp(4), 0, dp(4))
                    })
                }
            }
        }

        // 操作按钮区：固定在底部横向滚动，长内容也不用滚到底找按钮
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(10), dp(16), dp(14))
        }
        val actionsScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(Ui.PAGE_BG)
            addView(actions)
        }
        root.addView(actionsScroll, LinearLayout.LayoutParams(-1, -2))
        fun actionBtn(label: String, block: () -> Unit) {
            val b = Button(this).apply {
                text = label; textSize = 14f; setTextColor(Ui.INK)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = Ui.rounded(Ui.CARD, 999, this@DetailActivity).apply { setStroke(dp(1), Ui.LINE) }
                setOnClickListener { block() }
            }
            actions.addView(b, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }

        if (isBookmark) {
            val read = item.optString("read_status") == "read"
            actionBtn(if (read) "↩️ 标为未读" else "✅ 标为已读") {
                patch(JSONObject().put("read_status", if (read) "unread" else "read"), "已更新")
            }
            actionBtn("📖 阅读器（网页版）") { openWeb("/reader/$id", "阅读器") }
            actionBtn("📸 离线快照") { openWeb("/snapshot/$id", "离线快照") }
            actionBtn("🌐 打开原文") { openExternal(item.optString("url")) }
            actionBtn("🔄 重新抓取") {
                Toast.makeText(this, "正在重新抓取…", Toast.LENGTH_SHORT).show()
                Api.io({ Api.refetch(id) }, { fresh, err ->
                    if (err == null && fresh != null) {
                        item = fresh
                        MainActivity.needReload = true
                        buildUiRefresh()
                        Toast.makeText(this, "抓取完成", Toast.LENGTH_SHORT).show()
                    } else Toast.makeText(this, "抓取失败：${err?.message}", Toast.LENGTH_LONG).show()
                })
            }
        } else {
            actionBtn("✏️ 编辑笔记") {
                val intent = Intent(this, EditActivity::class.java)
                intent.putExtra("mode", "edit")
                intent.putExtra("id", id)
                intent.putExtra("content", item.optString("content"))
                startActivity(intent)
            }
        }
        actionBtn(if (item.optBoolean("favorite")) "⭐ 取消收藏" else "⭐ 收藏") {
            patch(JSONObject().put("favorite", !item.optBoolean("favorite")), "已更新")
        }
        actionBtn(if (item.optBoolean("pinned")) "📌 取消置顶" else "📌 置顶") {
            patch(JSONObject().put("pinned", !item.optBoolean("pinned")), "已更新")
        }
        actionBtn("🗄 归档") {
            patch(JSONObject().put("archived", true), "已归档") { finish() }
        }
        actionBtn("🗑 删除") {
            AlertDialog.Builder(this)
                .setMessage("确定删除这条${if (isBookmark) "书签" else "笔记"}吗？删了就没了。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除") { _, _ ->
                    Api.io({ Api.delete(id); id }, { _, err ->
                        if (err == null) {
                            MainActivity.needReload = true
                            Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show()
                            finish()
                        } else Toast.makeText(this, "删除失败：${err.message}", Toast.LENGTH_LONG).show()
                    })
                }
                .show()
        }

        setContentView(root)
    }

    private fun buildUiRefresh() {
        // 重抓后简单重建界面
        recreate()
    }

    private fun patch(body: JSONObject, okMsg: String, after: (() -> Unit)? = null) {
        Api.io({ Api.patch(id, body) }, { fresh, err ->
            if (err == null && fresh != null) {
                item = fresh
                MainActivity.needReload = true
                Toast.makeText(this, okMsg, Toast.LENGTH_SHORT).show()
                if (after != null) after() else recreate()
            } else {
                Toast.makeText(this, "操作失败：${err?.message}", Toast.LENGTH_LONG).show()
            }
        })
    }

    private fun openWeb(path: String, title: String) {
        val intent = Intent(this, WebActivity::class.java)
        intent.putExtra("url", Api.server + path)
        intent.putExtra("title", title)
        startActivity(intent)
    }

    private fun openExternal(url: String) {
        if (url.isEmpty()) return
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (e: Exception) { Toast.makeText(this, "打不开这个链接", Toast.LENGTH_SHORT).show() }
    }

    override fun onResume() {
        super.onResume()
        if (MainActivity.needReload && !isBookmark) {
            // 编辑笔记返回后，主列表会刷新；详情页内容从列表重进即可，这里直接关闭避免显示旧内容
            finish()
        }
    }
}
