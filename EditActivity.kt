package com.kamu.km

import android.app.Activity
import android.os.Bundle
import android.graphics.*
import android.view.*
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject

class EditActivity : Activity() {

    private lateinit var data: JSONObject
    private lateinit var arr: JSONArray
    private var selected = -1
    private lateinit var canvasView: CanvasView
    private lateinit var hint: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        data = LayoutStore.load(this)
        arr = data.optJSONArray("buttons") ?: JSONArray()
        data.put("buttons", arr)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0x66000000)
        }
        canvasView = CanvasView().apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            isFocusableInTouchMode = true
            isFocusable = true
        }
        hint = TextView(this).apply {
            setTextColor(-1); textSize = 13f; setPadding(32, 16, 32, 8)
            text = "Tap tombol untuk assign key • Drag untuk pindah • Long-press = hapus"
        }
        val bar = LinearLayout(this).apply { setPadding(24, 8, 24, 32) }
        fun btn(label: String, act: () -> Unit) = bar.addView(
            Button(this).apply { text = label; setOnClickListener { act() } },
            LinearLayout.LayoutParams(0, -2, 1f))

        btn("+ Tambah") { addButton() }
        btn("Hapus") {
            if (selected in 0 until arr.length()) {
                val list = (0 until arr.length()).filter { it != selected }
                val n = JSONArray()
                list.forEach { n.put(arr.getJSONObject(it)) }
                arr = n; data.put("buttons", arr); selected = -1
                canvasView.invalidate()
            }
        }
        btn("Simpan") { LayoutStore.save(this, data); finish() }
        btn("Batal") { finish() }

        root.addView(canvasView); root.addView(hint); root.addView(bar)
        setContentView(root)
        canvasView.requestFocus()

        window.decorView.post { canvasView.invalidate() }
    }

    private fun addButton() {
        val o = JSONObject()
            .put("id", "b${arr.length()}")
            .put("keyCode", 0)
            .put("type", "TAP")
            .put("finger", "THUMB")
            .put("nx", 0.5)
            .put("ny", 0.5)
            .put("r", 0.05)
        arr.put(o)
        selected = arr.length() - 1
        hint.text = "Tekan tombol keyboard untuk tombol baru ini"
        canvasView.invalidate()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN && selected >= 0) {
            arr.getJSONObject(selected).put("keyCode", e.keyCode)
            hint.text = "Key ${e.keyCode} terpasang"
            selected = -1
            canvasView.invalidate()
            return true
        }
        return super.dispatchKeyEvent(e)
    }

    inner class CanvasView : View(this@EditActivity) {
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 4f; color = 0xFF35F0C0.toInt()
        }
        private val sel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 6f; color = 0xFFFFC400.toInt()
        }
        private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = -1; textSize = 24f; textAlign = Paint.Align.CENTER
        }
        private var drag = -1
        private var offX = 0f
        private var offY = 0f
        private var downAt = 0L
        private var startX = 0f
        private var startY = 0f

        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val cx = (o.optDouble("nx", 0.5) * w).toFloat()
                val cy = (o.optDouble("ny", 0.5) * h).toFloat()
                val r = (o.optDouble("r", 0.05) * w).toFloat()
                c.drawCircle(cx, cy, r, if (i == selected) sel else ring)
                c.drawText(o.optString("id", "?"), cx, cy + 8f, txt)
            }
        }

        private fun hit(x: Float, y: Float): Int {
            val w = width.toFloat(); val h = height.toFloat()
            for (i in arr.length() - 1 downTo 0) {
                val o = arr.getJSONObject(i)
                val dx = x - (o.optDouble("nx", 0.5) * w).toFloat()
                val dy = y - (o.optDouble("ny", 0.5) * h).toFloat()
                val r = (o.optDouble("r", 0.05) * w).toFloat()
                if (dx * dx + dy * dy <= r * r) return i
            }
            return -1
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    drag = hit(e.x, e.y)
                    downAt = System.currentTimeMillis()
                    startX = e.x; startY = e.y
                    if (drag >= 0) {
                        val o = arr.getJSONObject(drag)
                        offX = e.x - (o.optDouble("nx", 0.5) * width).toFloat()
                        offY = e.y - (o.optDouble("ny", 0.5) * height).toFloat()
                        selected = drag
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (drag >= 0 && Math.hypot((e.x - startX).toDouble(), (e.y - startY).toDouble()) > 12) {
                        val o = arr.getJSONObject(drag)
                        o.put("nx", ((e.x - offX) / width).coerceIn(0.02, 0.98))
                        o.put("ny", ((e.y - offY) / height).coerceIn(0.02, 0.98))
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (drag >= 0 && System.currentTimeMillis() - downAt < 400 &&
                        Math.hypot((e.x - startX).toDouble(), (e.y - startY).toDouble()) < 12) {
                        selected = drag
                        hint.text = "Tekan tombol keyboard untuk mengganti key"
                        invalidate()
                    }
                    drag = -1
                    return true
                }
            }
            return super.onTouchEvent(e)
        }

        override fun performLongClick(): Boolean { return true }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean = super.onTouchEvent(e)
}
