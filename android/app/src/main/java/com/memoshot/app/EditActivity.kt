package com.memoshot.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

// 编辑页（原生）：写笔记（可附链接/附件）/ 存书签 / 改笔记
class EditActivity : Activity() {
    private var mode = "note"
    private var editId = 0
    private val attachments = JSONArray()
    private var attachList: TextView? = null
    private var pickedUri: Uri? = null

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        window.statusBarColor = Ui.BRAND_DARK
        mode = intent.getStringExtra("mode") ?: "note"
        editId = intent.getIntExtra("id", 0)
        buildUi()
    }

    private fun field(hint: String, multi: Boolean): EditText = EditText(this).apply {
        this.hint = hint
        setTextColor(Ui.INK); setHintTextColor(Color.rgb(156, 163, 175))
        background = Ui.rounded(Ui.CARD, 10, this@EditActivity).apply { setStroke(dp(1), Ui.LINE) }
        setPadding(dp(14), dp(12), dp(14), dp(12))
        textSize = 15f
        if (multi) {
            isSingleLine = false
            gravity = Gravity.TOP
            isVerticalScrollBarEnabled = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        } else setSingleLine(true)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.PAGE_BG)
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }
        val titleText = when (mode) {
            "bookmark" -> "🔖 存书签"
            "edit" -> "✏️ 编辑笔记"
            else -> "📝 写笔记"
        }
        root.addView(TextView(this).apply {
            text = titleText; textSize = 20f; setTextColor(Ui.INK)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })

        val urlInput = field("粘贴网址 https://…", false)
        val contentInput = field("写点什么…（用 #标签 分类）", true)
        if (mode == "edit") contentInput.setText(intent.getStringExtra("content") ?: "")

        if (mode == "bookmark") {
            root.addView(urlInput, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            contentInput.hint = "备注（可不填）"
            root.addView(contentInput, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(10) })
        } else if (mode == "edit") {
            root.addView(contentInput, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(14) })
        } else if (mode == "note") {
            root.addView(contentInput, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(14) })
            root.addView(urlInput, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            urlInput.hint = "附带链接（可不填，填了会自动抓标题和快照）"
            val attachBtn = Button(this).apply {
                text = "📎 添加附件（图片/文件）"; textSize = 14f; setTextColor(Ui.INK)
                background = Ui.rounded(Ui.CARD, 10, this@EditActivity).apply { setStroke(dp(1), Ui.LINE) }
                setOnClickListener {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        type = "*/*"; addCategory(Intent.CATEGORY_OPENABLE)
                    }
                    startActivityForResult(intent, 2001)
                }
            }
            root.addView(attachBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            attachList = TextView(this).apply { textSize = 13f; setTextColor(Ui.SUB); maxLines = 4; ellipsize = android.text.TextUtils.TruncateAt.END }
            root.addView(attachList, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }

        if (mode == "note" || mode == "edit") {
            val preview = TextView(this).apply {
                textSize = 15.5f; setTextColor(Ui.INK); setLineSpacing(0f, 1.5f)
                visibility = View.GONE
                movementMethod = android.text.method.LinkMovementMethod.getInstance()
                isVerticalScrollBarEnabled = true
                background = Ui.rounded(Ui.CARD, 10, this@EditActivity).apply { setStroke(dp(1), Ui.LINE) }
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            val previewBtn = Button(this).apply {
                text = "👁 预览 Markdown"; textSize = 14f; setTextColor(Ui.INK)
                background = Ui.rounded(Ui.CARD, 10, this@EditActivity).apply { setStroke(dp(1), Ui.LINE) }
                setOnClickListener {
                    if (preview.visibility == View.GONE) {
                        preview.text = Md.render(contentInput.text.toString())
                        preview.visibility = View.VISIBLE
                        contentInput.visibility = View.GONE
                        text = "✏️ 继续编辑"
                    } else {
                        preview.visibility = View.GONE
                        contentInput.visibility = View.VISIBLE
                        text = "👁 预览 Markdown"
                    }
                }
            }
            root.addView(previewBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            root.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        }

        val busy = ProgressBar(this).apply { visibility = View.GONE }
        val saveBtn = Button(this).apply {
            text = "保存"; textSize = 16f; setTextColor(Color.WHITE)
            background = Ui.rounded(Ui.BRAND, 10, this@EditActivity)
        }
        root.addView(busy, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12); gravity = Gravity.CENTER_HORIZONTAL })
        root.addView(saveBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        saveBtn.setOnClickListener {
            val content = contentInput.text.toString().trim()
            val url = urlInput.text.toString().trim()
            when (mode) {
                "bookmark" -> {
                    if (url.isEmpty()) { Toast.makeText(this, "先粘贴网址", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
                }
                "note", "edit" -> {
                    if (content.isEmpty() && attachments.length() == 0) {
                        Toast.makeText(this, "内容不能为空", Toast.LENGTH_SHORT).show(); return@setOnClickListener
                    }
                }
            }
            busy.visibility = View.VISIBLE
            saveBtn.isEnabled = false
            val fullUrl = if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) "https://$url" else url
            Api.io({
                when (mode) {
                    "bookmark" -> Api.create(JSONObject().put("type", "bookmark").put("url", fullUrl).put("content", content))
                    "edit" -> Api.patch(editId, JSONObject().put("content", content))
                    else -> {
                        val body = JSONObject().put("type", "note").put("content", content)
                        if (fullUrl.isNotEmpty()) body.put("url", fullUrl)
                        if (attachments.length() > 0) body.put("attachments", attachments)
                        Api.create(body)
                    }
                }
            }, { _, err ->
                busy.visibility = View.GONE
                saveBtn.isEnabled = true
                if (err == null) {
                    MainActivity.needReload = true
                    Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show()
                    finish()
                } else {
                    Toast.makeText(this, "保存失败：${err.message}", Toast.LENGTH_LONG).show()
                }
            })
        }
        setContentView(root)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 2001 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            pickedUri = uri
            Toast.makeText(this, "正在上传附件…", Toast.LENGTH_SHORT).show()
            Api.io({ Api.upload(this, uri) }, { att, err ->
                if (err == null && att != null) {
                    attachments.put(att)
                    val names = StringBuilder(attachList?.text ?: "")
                    if (names.isNotEmpty()) names.append("\n")
                    names.append("📎 ").append(att.optString("name"))
                    attachList?.text = names.toString()
                    Toast.makeText(this, "附件已上传", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "上传失败：${err?.message}", Toast.LENGTH_LONG).show()
                }
            })
        }
    }
}
