package com.memoshot.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

// 链接（原生）：所有带网址的书签和笔记，点进详情
class LinksActivity : Activity() {
    private var adapter: ItemAdapter? = null
    private var swipe: SwipeRefreshLayout? = null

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
            text = "链接"; textSize = 17f; setTextColor(Ui.INK)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        root.addView(header)

        val recycler = recyclerView()
        swipe = SwipeRefreshLayout(this).apply {
            setColorSchemeColors(Ui.BRAND)
            addView(recycler, LinearLayout.LayoutParams(-1, -1))
            setOnRefreshListener { load() }
        }
        root.addView(swipe, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        load()
    }

    private fun recyclerView(): RecyclerView {
        val rv = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@LinksActivity)
            setPadding(0, dp(6), 0, dp(12))
            clipToPadding = false
        }
        adapter = ItemAdapter(
            onClick = { item ->
                val intent = Intent(this, DetailActivity::class.java)
                intent.putExtra("item", item.toString())
                startActivity(intent)
            },
            onTag = {}
        )
        rv.adapter = adapter
        return rv
    }

    private fun load() {
        swipe?.isRefreshing = true
        Api.io({ Api.links() }, { arr, err ->
            swipe?.isRefreshing = false
            if (err != null || arr == null) {
                Toast.makeText(this, "加载失败：${err?.message}", Toast.LENGTH_LONG).show()
            } else {
                adapter?.submit(arr)
                if (arr.length() == 0) Toast.makeText(this, "还没有带链接的记录", Toast.LENGTH_SHORT).show()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        if (MainActivity.needReload) load()
    }
}
