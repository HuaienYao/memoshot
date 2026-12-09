package com.memoshot.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import kotlin.concurrent.thread
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import org.json.JSONObject

// MemoShot 原生 App v2.0：原生界面直连服务器 API（不再是 WebView 套壳）
// 流程：设置服务器 → 登录 → 原生时间流（搜索/筛选/下拉刷新）→ 详情/编辑都是原生页面
class MainActivity : Activity() {
    companion object { var needReload = false }

    private var username = ""
    private var curType = ""
    private var curStatus = ""
    private var curTag = ""
    private var curQuery = ""
    private var adapter: ItemAdapter? = null
    private var swipe: SwipeRefreshLayout? = null
    private var emptyView: TextView? = null
    private var chipRow: LinearLayout? = null
    private var pendingShareUrl: String? = null
    private var undoBar: LinearLayout? = null
    private var undoMsg: TextView? = null
    private var undoBtnAction: (() -> Unit)? = null
    private var undoRunnable: Runnable? = null
    private val uiHandler = Handler(Looper.getMainLooper())
    private var pendingShareTitle: String? = null
    private val handler = Handler(Looper.getMainLooper())

    private fun dp(v: Int) = Ui.dp(this, v)
    private fun prefs() = getSharedPreferences("memoshot", MODE_PRIVATE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        window.statusBarColor = Ui.BRAND_DARK
        Api.init(this)
        captureShare()
        when {
            Api.server.isEmpty() -> showSetup()
            Api.cookie.isEmpty() -> showLogin()
            else -> { showHome(); verifySession() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureShare()
        processShare()
    }

    private fun captureShare() {
        if (intent?.action == Intent.ACTION_SEND) {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
            val url = Regex("https?://\\S+").find(shared)?.value ?: ""
            if (url.isNotEmpty()) {
                pendingShareUrl = url
                pendingShareTitle = intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: ""
            }
        }
    }

    private fun processShare() {
        val url = pendingShareUrl ?: return
        if (Api.cookie.isEmpty()) return // 登录后会自动处理
        pendingShareUrl = null
        val body = JSONObject().put("type", "bookmark").put("url", url)
        Api.io({ Api.create(body) }, { item, err ->
            if (err == null) {
                Toast.makeText(this, "书签已保存：${item?.optString("title") ?: url}", Toast.LENGTH_LONG).show()
                loadItems()
            } else {
                Toast.makeText(this, "保存失败：${err.message}", Toast.LENGTH_LONG).show()
            }
        })
    }

    // ---------- 设置服务器 ----------
    private fun showSetup() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Ui.BRAND_LIGHT, Ui.BRAND_DARK))
            setPadding(dp(32), dp(48), dp(32), dp(32))
        }
        root.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(88), dp(88))
        })
        root.addView(TextView(this).apply {
            text = "MemoShot"; textSize = 30f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "笔记 × 稍后读\n\n首次使用请设置你的服务器地址。\n"
            textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        })
        val input = EditText(this).apply {
            setText(Api.server.ifEmpty { "https://memo.333002.xyz" })
            hint = "例如 https://memo.333002.xyz"
            setSingleLine(true)
            setTextColor(Ui.INK); setHintTextColor(Color.rgb(156, 163, 175))
            background = Ui.rounded(Color.WHITE, 12, this@MainActivity)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val save = Button(this).apply {
            text = "保存，下一步登录"; textSize = 16f; setTextColor(Ui.BRAND_DARK)
            background = Ui.rounded(Color.WHITE, 12, this@MainActivity)
        }
        save.setOnClickListener {
            var u = input.text.toString().trim()
            if (u.isEmpty()) { Toast.makeText(this, "地址不能为空", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
            Api.server = u.trimEnd('/')
            Api.clearSession(this)
            Api.saveSession(this)
            showLogin()
        }
        root.addView(input, LinearLayout.LayoutParams(-1, -2))
        root.addView(save, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        setContentView(root)
    }

    // ---------- 登录 ----------
    private fun showLogin() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Ui.BRAND_LIGHT, Ui.BRAND_DARK))
            setPadding(dp(32), dp(48), dp(32), dp(32))
        }
        root.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(80), dp(80))
        })
        root.addView(TextView(this).apply {
            text = "登录 MemoShot"; textSize = 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "${Api.server}\n"
            textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        })
        fun field(hint: String, pass: Boolean): EditText = EditText(this).apply {
            this.hint = hint
            setSingleLine(true)
            if (pass) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(Ui.INK); setHintTextColor(Color.rgb(156, 163, 175))
            background = Ui.rounded(Color.WHITE, 12, this@MainActivity)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val userInput = field("用户名", false)
        val passInput = field("密码", true)
        val loginBtn = Button(this).apply {
            text = "登录"; textSize = 16f; setTextColor(Ui.BRAND_DARK)
            background = Ui.rounded(Color.WHITE, 12, this@MainActivity)
        }
        val busy = ProgressBar(this).apply {
            indeterminateDrawable?.setTint(Color.WHITE); visibility = View.GONE
        }
        loginBtn.setOnClickListener {
            val u = userInput.text.toString().trim()
            val p = passInput.text.toString()
            if (u.isEmpty() || p.isEmpty()) { Toast.makeText(this, "用户名和密码都要填", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            busy.visibility = View.VISIBLE
            loginBtn.isEnabled = false
            Api.io({ Api.login(Api.server, u, p) }, { me, err ->
                busy.visibility = View.GONE
                loginBtn.isEnabled = true
                if (err == null && me != null) {
                    Api.saveSession(this)
                    username = me.optString("username")
                    Toast.makeText(this, "欢迎回来，$username", Toast.LENGTH_SHORT).show()
                    showHome()
                    processShare()
                } else {
                    val msg = if (err is Api.HttpError && err.code == 401) "用户名或密码错误" else "登录失败：${err?.message}"
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            })
        }
        val changeServer = TextView(this).apply {
            text = "换个服务器地址"; textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
            setOnClickListener { showSetup() }
        }
        root.addView(userInput, LinearLayout.LayoutParams(-1, -2))
        root.addView(passInput, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        root.addView(loginBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        root.addView(busy, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) })
        root.addView(changeServer)
        setContentView(root)
    }

    // ---------- 主界面（原生时间流） ----------
    private fun showHome() {
        val root = FrameLayout(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.PAGE_BG)
        }

        // 顶栏
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Ui.CARD)
            setPadding(dp(16), dp(12), dp(8), dp(12))
        }
        header.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
        })
        header.addView(TextView(this).apply {
            text = " MemoShot"; textSize = 19f; setTextColor(Ui.INK)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        header.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val userLabel = TextView(this).apply {
            text = if (username.isEmpty()) "" else "👤 $username"
            textSize = 13f; setTextColor(Ui.SUB)
        }
        header.addView(userLabel)
        header.addView(TextView(this).apply {
            text = "⋯"; textSize = 20f; setTextColor(Ui.INK)
            setPadding(dp(10), dp(2), dp(6), dp(2))
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setItems(arrayOf("📎 附件管理", "🔗 链接", "⚙️ 设置", "🌐 换服务器地址")) { _, which ->
                        when (which) {
                            0 -> startActivity(Intent(this@MainActivity, AttachmentsActivity::class.java))
                            1 -> startActivity(Intent(this@MainActivity, LinksActivity::class.java))
                            2 -> {
                                val intent = Intent(this@MainActivity, WebActivity::class.java)
                                intent.putExtra("url", Api.server + "/settings")
                                intent.putExtra("title", "设置")
                                startActivity(intent)
                            }
                            3 -> showSetup()
                        }
                    }
                    .show()
            }
        })
        header.addView(TextView(this).apply {
            text = "退出"; textSize = 13f; setTextColor(Ui.BRAND_DARK)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener {
                Api.clearSession(this@MainActivity)
                username = ""
                Toast.makeText(this@MainActivity, "已退出登录", Toast.LENGTH_SHORT).show()
                showLogin()
            }
        })
        page.addView(header)

        // 搜索框
        val search = EditText(this).apply {
            hint = "🔍 搜索笔记、书签…"
            setSingleLine(true)
            textSize = 14f
            setTextColor(Ui.INK); setHintTextColor(Color.rgb(156, 163, 175))
            background = Ui.rounded(Ui.CARD, 10, this@MainActivity).apply { setStroke(dp(1), Ui.LINE) }
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        page.addView(search, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(10), dp(10), dp(10), 0)
        })
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                handler.removeCallbacksAndMessages("search")
                handler.postAtTime({
                    curQuery = s?.toString()?.trim() ?: ""
                    loadItems()
                }, "search", android.os.SystemClock.uptimeMillis() + 400)
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        // 筛选 chips
        chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipRow)
            setPadding(dp(10), dp(10), dp(10), dp(4))
        }
        page.addView(chipScroll)
        renderChips()

        // 列表
        val recycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            setPadding(0, dp(4), 0, dp(76))
            clipToPadding = false
        }
        adapter = ItemAdapter(
            onClick = { item ->
                val intent = Intent(this, DetailActivity::class.java)
                intent.putExtra("item", item.toString())
                startActivity(intent)
            },
            onTag = { tag ->
                curTag = tag
                renderChips()
                loadItems()
                Toast.makeText(this, "标签 #$tag", Toast.LENGTH_SHORT).show()
            }
        )
        recycler.adapter = adapter
        // 滑动手势：右滑标已读（仅书签）/ 左滑归档，带撤销
        val swipeCb = object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
            override fun onMove(r: RecyclerView, v: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder) = false
            override fun getSwipeDirs(r: RecyclerView, v: RecyclerView.ViewHolder): Int {
                val item = adapter?.itemAt(v.bindingAdapterPosition) ?: return 0
                return if (item.optString("type") == "bookmark") ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT else ItemTouchHelper.LEFT
            }
            override fun onSwiped(v: RecyclerView.ViewHolder, dir: Int) {
                val pos = v.bindingAdapterPosition
                val item = adapter?.itemAt(pos) ?: return
                val id = item.optInt("id")
                if (dir == ItemTouchHelper.RIGHT) {
                    adapter?.notifyItemChanged(pos)
                    swipeDo(id, JSONObject().put("read_status", "read"), "已标已读", JSONObject().put("read_status", "unread"))
                } else {
                    adapter?.removeAt(pos)
                    swipeDo(id, JSONObject().put("archived", 1), "已归档", JSONObject().put("archived", 0))
                }
            }
            override fun onChildDraw(c: Canvas, r: RecyclerView, v: RecyclerView.ViewHolder, dX: Float, dY: Float, state: Int, active: Boolean) {
                val iv = v.itemView
                val bg = Paint().apply { color = if (dX > 0) Color.parseColor("#22c55e") else Color.parseColor("#f59e0b") }
                if (dX > 0) c.drawRect(iv.left.toFloat(), iv.top.toFloat(), iv.left + dX, iv.bottom.toFloat(), bg)
                else if (dX < 0) c.drawRect(iv.right + dX, iv.top.toFloat(), iv.right.toFloat(), iv.bottom.toFloat(), bg)
                val tp = Paint().apply { color = Color.WHITE; textSize = 38f; isFakeBoldText = true }
                val label = if (dX > 0) "✓ 已读" else "🗄 归档"
                val cy = iv.top + iv.height / 2f + 13f
                if (dX > 50) c.drawText(label, iv.left + 30f, cy, tp)
                if (dX < -50) c.drawText(label, iv.right - tp.measureText(label) - 30f, cy, tp)
                super.onChildDraw(c, r, v, dX, dY, state, active)
            }
        }
        ItemTouchHelper(swipeCb).attachToRecyclerView(recycler)
        swipe = SwipeRefreshLayout(this).apply {
            setColorSchemeColors(Ui.BRAND)
            addView(recycler, FrameLayout.LayoutParams(-1, -1))
            setOnRefreshListener { loadItems() }
        }
        page.addView(swipe, LinearLayout.LayoutParams(-1, 0, 1f))

        emptyView = TextView(this).apply {
            text = "这里还空空的\n点右下角 + 记第一条吧"
            textSize = 15f; setTextColor(Ui.SUB); gravity = Gravity.CENTER
            visibility = View.GONE
        }
        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        root.addView(emptyView, FrameLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER })

        // 滑动操作撤销条
        val ub = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(Ui.BRAND) }
            setPadding(dp(18), dp(12), dp(10), dp(12))
            visibility = View.GONE
        }
        undoMsg = TextView(this).apply { setTextColor(Color.WHITE); textSize = 14f }
        val ubBtn = TextView(this).apply {
            text = "撤销"; setTextColor(Color.parseColor("#fde68a")); textSize = 14f
            setPadding(dp(18), dp(2), dp(10), dp(2))
            setOnClickListener { undoBtnAction?.invoke(); ub.visibility = View.GONE }
        }
        ub.addView(undoMsg, LinearLayout.LayoutParams(0, -2, 1f))
        ub.addView(ubBtn)
        undoBar = ub
        root.addView(ub, FrameLayout.LayoutParams(-1, -2).apply { gravity = Gravity.BOTTOM; bottomMargin = dp(76); leftMargin = dp(14); rightMargin = dp(14) })

        // 新建 FAB
        val fab = TextView(this).apply {
            text = "+"; textSize = 28f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = Ui.rounded(Ui.BRAND, 28, this@MainActivity)
            elevation = dp(6).toFloat()
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setItems(arrayOf("📝 写笔记", "🔖 存书签（粘贴网址）")) { _, which ->
                        val intent = Intent(this@MainActivity, EditActivity::class.java)
                        intent.putExtra("mode", if (which == 0) "note" else "bookmark")
                        startActivity(intent)
                    }
                    .show()
            }
        }
        root.addView(fab, FrameLayout.LayoutParams(dp(56), dp(56)).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            setMargins(0, 0, dp(18), dp(84))
        })

        // 我的面板（底部导航切换）
        val mePanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        fun meEntry(label: String, action: () -> Unit) {
            val tv = TextView(this).apply {
                text = label; textSize = 15f; setTextColor(Ui.INK)
                setPadding(dp(16), dp(15), dp(16), dp(15))
                background = Ui.rounded(Ui.CARD, 12, this@MainActivity).apply { setStroke(dp(1), Ui.LINE) }
                setOnClickListener { action() }
            }
            mePanel.addView(tv, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
        meEntry("📎  附件管理") { startActivity(Intent(this, AttachmentsActivity::class.java)) }
        meEntry("🔗  链接") { startActivity(Intent(this, LinksActivity::class.java)) }
        meEntry("⚙️  设置") {
            val intent = Intent(this, WebActivity::class.java)
            intent.putExtra("url", Api.server + "/settings")
            intent.putExtra("title", "设置")
            startActivity(intent)
        }
        meEntry("🌐  换服务器地址") { showSetup() }
        meEntry("🚪  退出登录") {
            Api.clearSession(this)
            username = ""
            Toast.makeText(this, "已退出登录", Toast.LENGTH_SHORT).show()
            showLogin()
        }
        page.addView(mePanel, LinearLayout.LayoutParams(-1, 0, 1f))

        // 底部导航
        val tabLabels = listOf("🏠 首页", "🔖 书签", "📬 未读", "👤 我的")
        val tabViews = mutableListOf<TextView>()
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Ui.CARD)
            setPadding(dp(6), dp(8), dp(6), dp(12))
        }
        fun selectTab(idx: Int) {
            tabViews.forEachIndexed { i, tv ->
                tv.setTextColor(if (i == idx) Ui.BRAND_DARK else Ui.SUB)
                tv.setTypeface(tv.typeface, if (i == idx) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            }
            val me = idx == 3
            mePanel.visibility = if (me) View.VISIBLE else View.GONE
            swipe?.visibility = if (me) View.GONE else View.VISIBLE
            chipScroll.visibility = if (me) View.GONE else View.VISIBLE
            search.visibility = if (me) View.GONE else View.VISIBLE
            if (!me) {
                when (idx) {
                    0 -> { curType = ""; curStatus = "" }
                    1 -> { curType = "bookmark"; curStatus = "" }
                    2 -> { curType = ""; curStatus = "unread" }
                }
                curTag = ""
                renderChips(); loadItems()
            }
        }
        tabLabels.forEachIndexed { i, label ->
            val tv = TextView(this).apply {
                text = label; textSize = 12.5f; gravity = Gravity.CENTER
                setTextColor(if (i == 0) Ui.BRAND_DARK else Ui.SUB)
                if (i == 0) setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(dp(4), dp(6), dp(4), dp(6))
                setOnClickListener { selectTab(i) }
            }
            tabViews.add(tv)
            bottomBar.addView(tv, LinearLayout.LayoutParams(0, -2, 1f))
        }
        page.addView(bottomBar)

        setContentView(root)
        loadItems()
        if (username.isEmpty()) {
            Api.io({ Api.me() }, { me, _ -> if (me != null) { username = me.optString("username"); userLabel.text = "👤 $username" } })
        }
    }

    private data class Filter(val label: String, val type: String, val status: String)

    private fun renderChips() {
        val row = chipRow ?: return
        row.removeAllViews()
        val filters = listOf(
            Filter("全部", "", ""),
            Filter("笔记", "note", ""),
            Filter("书签", "bookmark", ""),
            Filter("未读", "", "unread"),
            Filter("收藏", "", "favorite"),
            Filter("归档", "", "archived")
        )
        for (f in filters) {
            val selected = curTag.isEmpty() && curType == f.type && curStatus == f.status
            val chip = Ui.chip(this, f.label, selected)
            chip.setOnClickListener {
                curType = f.type; curStatus = f.status; curTag = ""
                renderChips(); loadItems()
            }
            row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        if (curTag.isNotEmpty()) {
            val chip = Ui.chip(this, "#$curTag ✕", true)
            chip.setOnClickListener { curTag = ""; renderChips(); loadItems() }
            row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
    }

    private fun swipeDo(id: Int, body: JSONObject, msg: String, undoBody: JSONObject) {
        thread {
            val r = Api.patch(id, body)
            runOnUiThread {
                if (r.has("id")) showUndo(msg) {
                    thread { Api.patch(id, undoBody); runOnUiThread { loadItems() } }
                } else loadItems()
            }
        }
    }

    private fun showUndo(msg: String, action: () -> Unit) {
        val bar = undoBar ?: return
        undoMsg?.text = msg
        undoBtnAction = action
        bar.visibility = View.VISIBLE
        undoRunnable?.let { uiHandler.removeCallbacks(it) }
        val r = Runnable { bar.visibility = View.GONE }
        undoRunnable = r
        uiHandler.postDelayed(r, 4000)
    }

    private fun loadItems() {
        val ad = adapter ?: return
        if (!ad.hasData) { ad.loading = true; ad.notifyDataSetChanged() }
        swipe?.isRefreshing = true
        Api.io({ Api.items(q = curQuery, type = curType, status = curStatus, tag = curTag) }, { arr, err ->
            swipe?.isRefreshing = false
            when {
                err is Api.SessionExpired -> {
                    Toast.makeText(this, "登录已过期，请重新登录", Toast.LENGTH_SHORT).show()
                    showLogin()
                }
                err != null -> Toast.makeText(this, "加载失败：${err.message}", Toast.LENGTH_LONG).show()
                arr != null -> {
                    ad.submit(arr)
                    emptyView?.visibility = if (arr.length() == 0) View.VISIBLE else View.GONE
                }
            }
        })
    }

    private fun verifySession() {
        Api.io({ Api.me() }, { me, err ->
            if (err is Api.SessionExpired) showLogin()
            else if (me != null) username = me.optString("username")
        })
    }

    override fun onResume() {
        super.onResume()
        if (needReload) {
            needReload = false
            if (adapter != null) loadItems()
        }
    }
}
