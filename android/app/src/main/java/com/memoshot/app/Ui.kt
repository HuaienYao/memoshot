package com.memoshot.app

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

// 共享的样式与小工具
object Ui {
    val BRAND = Color.rgb(13, 148, 136)
    val BRAND_LIGHT = Color.rgb(20, 184, 166)
    val BRAND_DARK = Color.rgb(15, 118, 110)
    var INK = Color.rgb(31, 41, 55)
    var BODY = Color.rgb(55, 65, 81)
    var SUB = Color.rgb(107, 114, 128)
    var PAGE_BG = Color.rgb(243, 244, 246)
    var LINE = Color.rgb(229, 231, 235)
    var CARD = Color.WHITE
    var CHIP_BG = Color.WHITE
    var TAG_BG = Color.rgb(204, 251, 241)
    var dark = false

    fun init(ctx: Context) {
        val night = (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        dark = night
        if (night) {
            INK = Color.rgb(229, 231, 235)
            BODY = Color.rgb(209, 213, 219)
            SUB = Color.rgb(156, 163, 175)
            PAGE_BG = Color.rgb(17, 24, 39)
            LINE = Color.rgb(55, 65, 81)
            CARD = Color.rgb(31, 41, 55)
            CHIP_BG = Color.rgb(31, 41, 55)
            TAG_BG = Color.rgb(17, 60, 56)
        }
    }

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun rounded(color: Int, radiusDp: Int, ctx: Context): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(ctx, radiusDp).toFloat() }

    fun chip(ctx: Context, text: String, selected: Boolean): TextView {
        val t = TextView(ctx)
        t.text = text
        t.textSize = 13f
        t.setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 12), dp(ctx, 6))
        if (selected) {
            t.setTextColor(Color.WHITE)
            t.background = rounded(BRAND, 16, ctx)
        } else {
            t.setTextColor(INK)
            t.background = rounded(CHIP_BG, 16, ctx).apply {
                setStroke(dp(ctx, 1), LINE)
            }
        }
        return t
    }

    fun tagChip(ctx: Context, text: String): TextView {
        val t = TextView(ctx)
        t.text = "#$text"
        t.textSize = 11f
        t.setTextColor(if (dark) BRAND_LIGHT else BRAND_DARK)
        t.setPadding(dp(ctx, 8), dp(ctx, 3), dp(ctx, 8), dp(ctx, 3))
        t.background = rounded(TAG_BG, 10, ctx)
        return t
    }

    /** ISO UTC 时间 → 本地 MM-dd HH:mm */
    fun fmtTime(iso: String?): String {
        if (iso.isNullOrEmpty()) return ""
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
            parser.timeZone = TimeZone.getTimeZone("UTC")
            val d = parser.parse(iso.take(19)) ?: return iso.take(16).replace("T", " ")
            val out = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
            out.format(d)
        } catch (e: Exception) {
            iso.take(16).replace("T", " ")
        }
    }

    fun hostOf(url: String?): String {
        if (url.isNullOrEmpty()) return ""
        return try { java.net.URI(url).host ?: url } catch (e: Exception) { url }
    }

    fun gone(v: View, hide: Boolean) { v.visibility = if (hide) View.GONE else View.VISIBLE }
}
