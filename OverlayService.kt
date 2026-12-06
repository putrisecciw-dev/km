package com.kamu.km

import android.app.*
import android.content.Intent
import android.graphics.*
import android.os.IBinder
import android.view.*
import org.json.JSONArray

class OverlayService : Service() {

    companion object {
        var buttons: JSONArray? = null
        val pressed = mutableSetOf<Int>()
        var view: OverlayView? = null
    }

    private lateinit var wm: WindowManager

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("km", "kmd", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "km")
            .setContentTitle("kmd aktif").setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true).build())

        val v = OverlayView(this).also { view = it }
        val lp = WindowManager.LayoutParams(
            -1, -1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            alpha = 0.5f
        }
        wm.addView(v, lp)
    }

    override fun onDestroy() {
        runCatching { wm.removeView(view) }
        view = null
        super.onDestroy()
    }

    class OverlayView(c: android.content.Context) : View(c) {
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 3f; color = 0xFF35F0C0.toInt()
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3335F0C0 }
        private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = -1; textSize = 22f; textAlign = Paint.Align.CENTER
        }
        override fun onDraw(canvas: Canvas) {
            val a = buttons ?: return
            val w = width.toFloat(); val h = height.toFloat()
            for (i in 0 until a.length()) {
                val b = a.getJSONObject(i)
                val cx = (b.optDouble("nx", 0.5) * w).toFloat()
                val cy = (b.optDouble("ny", 0.5) * h).toFloat()
                val r = (b.optDouble("r", 0.04) * w).toFloat()
                if (pressed.contains(i)) canvas.drawCircle(cx, cy, r, fill)
                canvas.drawCircle(cx, cy, r, ring)
                canvas.drawText(b.optString("id", ""), cx, cy + 8f, txt)
            }
        }
    }
}
