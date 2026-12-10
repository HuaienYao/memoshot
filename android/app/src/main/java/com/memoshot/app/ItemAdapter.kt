package com.memoshot.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONArray
import org.json.JSONObject

// 时间流列表适配器：一行 = 一条笔记或书签
class ItemAdapter(
    private val onClick: (JSONObject) -> Unit,
    private val onTag: (String) -> Unit
) : RecyclerView.Adapter<ItemAdapter.Holder>() {

    private var data = JSONArray()
    var loading = false
    var hasData = false

    fun itemAt(pos: Int): JSONObject? = if (pos >= 0 && pos < data.length()) data.optJSONObject(pos) else null

    fun removeAt(pos: Int) {
        if (pos >= 0 && pos < data.length()) { data.remove(pos); notifyItemRemoved(pos) }
    }

    fun submit(arr: JSONArray) {
        data = arr
        hasData = true
        loading = false
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = if (loading && !hasData) 5 else data.length()

    override fun getItemViewType(position: Int): Int = if (loading && !hasData) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val layout = if (viewType == 1) R.layout.skeleton_row else R.layout.item_row
        val v = LayoutInflater.from(parent.context).inflate(layout, parent, false)
        return Holder(v)
    }

    override fun onBindViewHolder(h: Holder, position: Int) {
        if (loading && !hasData) return
        h.title.setTextColor(Ui.INK)
        h.text.setTextColor(Ui.BODY)
        h.meta.setTextColor(Ui.SUB)
        val item = data.optJSONObject(position) ?: return
        val ctx = h.itemView.context
        val isBookmark = item.optString("type") == "bookmark"
        val title = item.optString("title")
        val content = item.optString("content")
        val desc = item.optString("description")

        // 标题与正文摘要
        if (isBookmark) {
            h.title.visibility = View.VISIBLE
            h.title.text = title.ifEmpty { item.optString("url") }
            val body = when {
                desc.isNotEmpty() -> desc
                content.isNotEmpty() -> content
                else -> item.optString("text_content").take(300)
            }
            h.text.text = body
            h.text.maxLines = 3
            Ui.gone(h.text, body.isEmpty())
        } else {
            h.title.visibility = View.GONE
            h.text.text = if (item.optString("type") == "note") Md.strip(content) else content
            h.text.maxLines = 6
        }

        // 元信息行
        val flags = StringBuilder()
        if (item.optBoolean("pinned")) flags.append("📌 ")
        if (item.optBoolean("favorite")) flags.append("⭐ ")
        val time = Ui.fmtTime(item.optString("created_at"))
        h.meta.text = if (isBookmark) {
            val mins = item.optInt("reading_minutes")
            val read = when (item.optString("read_status")) {
                "read" -> "已读"; "reading" -> "在读"; else -> "未读"
            }
            val minPart = if (mins > 0) " · 约 $mins 分钟" else ""
            "$flags🔖 ${Ui.hostOf(item.optString("url"))}$minPart · $read · $time"
        } else {
            "$flags📝 笔记 · $time"
        }

        // 缩略图（书签）
        val id = item.optInt("id")
        h.thumb.setImageBitmap(null)
        h.thumb.tag = null
        if (isBookmark && item.optBoolean("has_thumb")) {
            h.thumb.visibility = View.VISIBLE
            val tag = "thumb-$id"
            h.thumb.tag = tag
            Api.loadBitmap("/thumb/$id") { bmp ->
                if (h.thumb.tag == tag && bmp != null) h.thumb.setImageBitmap(bmp)
            }
        } else {
            h.thumb.visibility = View.GONE
        }

        // 笔记的图片附件预览（第一张图）
        val atts = item.optJSONArray("attachments") ?: JSONArray()
        var firstImg: JSONObject? = null
        for (i in 0 until atts.length()) {
            val a = atts.optJSONObject(i) ?: continue
            if (a.optBoolean("is_image")) { firstImg = a; break }
        }
        h.attach.setImageBitmap(null)
        h.attach.tag = null
        val imgUrl = firstImg?.optString("url") ?: ""
        if (!isBookmark && imgUrl.isNotEmpty()) {
            h.attach.visibility = View.VISIBLE
            val tag = "att-$imgUrl"
            h.attach.tag = tag
            Api.loadBitmap(imgUrl) { bmp ->
                if (h.attach.tag == tag && bmp != null) h.attach.setImageBitmap(bmp)
            }
        } else {
            h.attach.visibility = View.GONE
        }

        // 标签
        h.tags.removeAllViews()
        val tags = item.optJSONArray("tags") ?: JSONArray()
        if (tags.length() > 0) {
            h.tags.visibility = View.VISIBLE
            for (i in 0 until tags.length()) {
                val name = tags.optString(i)
                val chip = Ui.tagChip(ctx, name)
                chip.setOnClickListener { onTag(name) }
                val lp = LinearLayout.LayoutParams(-2, -2)
                lp.marginEnd = Ui.dp(ctx, 6)
                h.tags.addView(chip, lp)
            }
        } else {
            h.tags.visibility = View.GONE
        }

        h.itemView.setOnClickListener { onClick(item) }
    }

    class Holder(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.rowTitle)
        val text: TextView = v.findViewById(R.id.rowText)
        val meta: TextView = v.findViewById(R.id.rowMeta)
        val thumb: ImageView = v.findViewById(R.id.rowThumb)
        val attach: ImageView = v.findViewById(R.id.rowAttach)
        val tags: LinearLayout = v.findViewById(R.id.rowTags)
    }
}
