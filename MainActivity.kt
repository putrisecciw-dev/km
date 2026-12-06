package com.kamu.km

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import rikka.shizuku.Shizuku

class MainActivity : Activity() {

    private lateinit var daemon: Daemon
    private lateinit var status: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        daemon = Daemon(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }
        status = TextView(this).apply {
            setTextColor(0xFF35F0C0.toInt()); textSize = 13f
            text = "1) beri izin  2) susun layout  3) mulai"
        }

        fun add(label: String, act: () -> Unit) =
            root.addView(Button(this).apply { text = label; setOnClickListener { act() } })

        add("1. Beri izin") {
            if (!Settings.canDrawOverlays(this))
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")))
            if (Build.VERSION.SDK_INT >= 33)
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
            if (Shizuku.isPreV11() || Shizuku.checkSelfPermission() != 0)
                Shizuku.requestPermission(0)
            status.text = "setelah semua izin diberikan, kembali ke sini"
        }

        add("2. Susun layout") {
            if (!Settings.canDrawOverlays(this)) { status.text = "izin overlay belum ada"; return@add }
            startActivity(Intent(this, EditActivity::class.java))
        }

        add("3. Mulai") {
            if (!Shizuku.pingBinder()) { status.text = "Shizuku belum jalan"; return@add }
            val layout = LayoutStore.load(this)
            if ((layout.optJSONArray("buttons")?.length() ?: 0) == 0) {
                status.text = "layout masih kosong"; return@add
            }
            if (!daemon.install()) { status.text = "gagal memasang daemon"; return@add }

            daemon.onStatus = { op, idx ->
                runOnUiThread {
                    when (op) {
                        'D' -> OverlayService.pressed.add(idx)
                        'U' -> OverlayService.pressed.remove(idx)
                        'R' -> status.text = "daemon siap — buka game"
                        'E' -> status.text = if (idx == 1) "touchscreen tidak ditemukan"
                                              else "keyboard tidak ditemukan"
                    }
                    OverlayService.view?.postInvalidate()
                }
            }
            OverlayService.buttons = layout.optJSONArray("buttons")
            startForegroundService(Intent(this, OverlayService::class.java))
            daemon.start(layout)
        }

        add("Stop") {
            daemon.stop()
            stopService(Intent(this, OverlayService::class.java))
            status.text = "berhenti"
        }

        add("Debug / kalibrasi") { startActivity(Intent(this, DebugActivity::class.java)) }

        root.addView(status)
        setContentView(root)
    }

    override fun onDestroy() {
        daemon.stop()
        super.onDestroy()
    }
}
