package com.memoshot.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PointF
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.sqrt

// 全屏看图（原生实现，不依赖 WebView 组件）：双指缩放 / 双击放大还原 / 单指拖动，点 ✕ 或返回键关闭
class ImageViewerActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent.getStringExtra("path") ?: ""
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val img = ZoomImageView(this)
        root.addView(img, FrameLayout.LayoutParams(-1, -1))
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
        if (path.isNotEmpty()) {
            Api.loadBitmap(path) { bmp ->
                if (bmp != null) img.setImage(bmp)
                else Toast.makeText(this, "图片加载失败", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

class ZoomImageView(ctx: Context) : ImageView(ctx) {
    private val mtx = Matrix()
    private val saved = Matrix()
    private var mode = 0 // 0 无，1 拖动，2 缩放
    private val start = PointF()
    private val mid = PointF()
    private var oldDist = 1f
    private var baseScale = 1f
    private var curScale = 1f
    private var bmpW = 0
    private var bmpH = 0
    private var lastTap = 0L

    init { scaleType = ScaleType.MATRIX }

    fun setImage(bmp: Bitmap) {
        bmpW = bmp.width; bmpH = bmp.height
        setImageBitmap(bmp)
        post { resetToFit() }
    }

    private fun resetToFit() {
        val vw = width.toFloat(); val vh = height.toFloat()
        if (vw == 0f || vh == 0f || bmpW == 0 || bmpH == 0) return
        baseScale = minOf(vw / bmpW, vh / bmpH)
        curScale = baseScale
        mtx.reset()
        mtx.postScale(baseScale, baseScale)
        mtx.postTranslate((vw - bmpW * baseScale) / 2, (vh - bmpH * baseScale) / 2)
        imageMatrix = mtx
    }

    private fun spacing(e: MotionEvent): Float {
        val x = e.getX(0) - e.getX(1); val y = e.getY(0) - e.getY(1)
        return sqrt(x * x + y * y)
    }

    private fun midPoint(p: PointF, e: MotionEvent) {
        p.set((e.getX(0) + e.getX(1)) / 2, (e.getY(0) + e.getY(1)) / 2)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action and MotionEvent.ACTION_MASK) {
            MotionEvent.ACTION_DOWN -> {
                saved.set(mtx); start.set(e.x, e.y); mode = 1
                val now = System.currentTimeMillis()
                if (now - lastTap < 300) {
                    // 双击：在适配与 2.5 倍之间切换
                    if (curScale > baseScale * 1.5f) resetToFit()
                    else {
                        val sc = (baseScale * 2.5f) / curScale
                        mtx.postScale(sc, sc, e.x, e.y)
                        imageMatrix = mtx
                        val v = FloatArray(9); mtx.getValues(v); curScale = v[Matrix.MSCALE_X]
                    }
                }
                lastTap = now
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                oldDist = spacing(e)
                if (oldDist > 10f) { saved.set(mtx); midPoint(mid, e); mode = 2 }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> mode = 0
            MotionEvent.ACTION_MOVE -> {
                if (mode == 1) {
                    mtx.set(saved); mtx.postTranslate(e.x - start.x, e.y - start.y)
                } else if (mode == 2) {
                    val nd = spacing(e)
                    if (nd > 10f) {
                        mtx.set(saved)
                        val sc = nd / oldDist
                        mtx.postScale(sc, sc, mid.x, mid.y)
                    }
                }
            }
        }
        imageMatrix = mtx
        val v = FloatArray(9); mtx.getValues(v); curScale = v[Matrix.MSCALE_X]
        return true
    }
}
