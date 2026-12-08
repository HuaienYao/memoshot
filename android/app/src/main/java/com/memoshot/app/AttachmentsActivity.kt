package com.memoshot.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray

// 附件管理（原生）：列出全部附件，可预览图片、删除附件（服务器会同步清孤儿文件）
class AttachmentsActivity : Activity() {
    private var listBox: LinearLayout? = null

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        window.statusBarColor = Ui.BRAND_DARK
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.PAGE_BG)
        }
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
            text = "附件管理"; textSize = 17f; setTextColor(Ui.INK)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        root.addView(header)
        val scroll = ScrollView(this)
        listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(16))
        }
        scroll.addView(listBox)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        load()
    }

    private fun load() {
        val box = listBox ?: return
        box.removeAllViews()
        box.addView(TextView(this).apply { text = "加载中…"; setTextColor(Ui.SUB); textSize = 14f })
        Api.io({ Api.attachments() }, { arr, err ->
            box.removeAllViews()
            if (err != null || arr == null) {
                box.addView(TextView(this).apply { text = "加载失败：${err?.message}"; setTextColor(Ui.SUB) })
                return@io
            }
            if (arr.length() == 0) {
                box.addView(TextView(this).apply { text = "还没有任何附件"; setTextColor(Ui.SUB); textSize = 14f })
                return@io
            }
            for (i in 0 until arr.length()) renderRow(box, arr.getJSONObject(i))
        })
    }

    private fun renderRow(box: LinearLayout, a: org.json.JSONObject) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(Ui.CARD, 12, this@AttachmentsActivity).apply { setStroke(dp(1), Ui.LINE) }
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        if (a.optBoolean("is_image")) {
            val img = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = Ui.rounded(Color.rgb(229, 231, 235), 8, this@AttachmentsActivity)
            }
            card.addView(img, LinearLayout.LayoutParams(-1, dp(170)).apply { bottomMargin = dp(8) })
            val path = a.optString("url")
            Api.loadBitmap(path) { bmp -> if (bmp != null) img.setImageBitmap(bmp) }
            img.setOnClickListener {
                val intent = Intent(this@AttachmentsActivity, ImageViewerActivity::class.java)
                intent.putExtra("path", path)
                startActivity(intent)
            }
        }
        card.addView(TextView(this).apply {
            text = a.optString("name").ifEmpty { a.optString("filename") }
            textSize = 14.5f; setTextColor(Ui.INK)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        val kb = a.optLong("size") / 1024
        val owner = a.optString("owner")
        card.addView(TextView(this).apply {
            text = "${kb} KB · 来自：${a.optString("item_title")}${if (owner.isNotEmpty()) " · $owner" else ""}"
            textSize = 12f; setTextColor(Ui.SUB)
            setPadding(0, dp(4), 0, 0)
        })
        val del = Button(this).apply {
            text = "🗑 删除附件"; textSize = 13.5f; setTextColor(Color.rgb(185, 28, 28))
            background = Ui.rounded(Ui.CARD, 8, this@AttachmentsActivity).apply { setStroke(dp(1), Ui.LINE) }
            setOnClickListener {
                AlertDialog.Builder(this@AttachmentsActivity)
                    .setMessage("确定删除附件「${a.optString("name")}」吗？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("删除") { _, _ ->
                        Api.io({ Api.deleteAttachment(a.optInt("item_id"), a.optString("filename")); true }, { _, e2 ->
                            if (e2 == null) {
                                MainActivity.needReload = true
                                Toast.makeText(this@AttachmentsActivity, "已删除", Toast.LENGTH_SHORT).show()
                                load()
                            } else Toast.makeText(this@AttachmentsActivity, "删除失败：${e2.message}", Toast.LENGTH_LONG).show()
                        })
                    }
                    .show()
            }
        }
        card.addView(del, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })
        box.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }
}
