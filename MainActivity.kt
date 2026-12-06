package com.kamu.km

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import rikka.shizuku.Shizuku
import java.io.File

class MainActivity : Activity() {

    private var daemon: Daemon? = null
    private var status: TextView? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        installCrashHandler()
        try {
            buildUi()
        } catch (e: Throwable) {
            showCrash("onCreate", e)
        }
    }

    private fun installCrashHandler() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                File(getExternalFilesDir(null) ?: filesDir, "crash.txt")
                    .writeText("${BuildConfig.VERSION_NAME} API ${Build.VERSION.SDK_INT}\n" +
                        Log.getStackTraceString(e))
            }
            prev?.uncaughtException(t, e)
        }
    }

    private fun showCrash(where: String, e: Throwable) {
        val trace = "GAGAL di $where\n\n" + Log.getStackTraceString(e)
        val tv = TextView(this).apply {
            setTextColor(0xFFFF6E6E.toInt()); textSize = 11f; text = trace
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(32, 96, 32, 32)
        }
        root.addView(tv, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(Button(this).apply {
            text = "Salin trace"
            setOnClickListener {
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("crash", trace))
            }
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun buildUi() {
        val d = Daemon(this)
        daemon = d

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(48, 96, 48, 48)
        }
        val st = TextView(this).apply {
            setTextColor(0xFF35F0C0.toInt()); textSize = 12f
            text = "versi ${BuildConfig.VERSION_NAME} • API ${Build.VERSION.SDK_INT} • " +
                   "ABI ${Build.SUPPORTED_ABIS[0]}\n" +
                   "lib native: ${File(applicationInfo.nativeLibraryDir, "libkmd.so").exists()}\n" +
                   "overlay: ${Settings.canDrawOverlays(this)}\n" +
                   "Shizuku: ${runCatching { Shizuku.pingBinder() }.getOrDefault(false)}"
        }
        status = st

        fun add(label: String, act: () -> Unit) =
            root.addView(Button(this).apply { text = label; setOnClickListener { act() } })

        add("1. Beri izin") {
            runCatching {
                if (!Settings.canDrawOverlays(this))
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")))
                if (Build.VERSION.SDK_INT >= 33)
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
                if (!Shizuku.pingBinder() || Shizuku.isPreV11()) {
                    st.text = "Shizuku belum aktif — buka Shizuku dulu"
                    return@runCatching
                }
                if (Shizuku.checkSelfPermission() != 0) Shizuku.requestPermission(0)
                st.text = "izin diproses, buka lagi setelah selesai"
            }.onFailure { showCrash("izin", it) }
        }

        add("2. Susun layout") {
            runCatching {
                if (!Settings.canDrawOverlays(this)) { st.text = "izin overlay belum ada"; return@runCatching }
                startActivity(Intent(this, EditActivity::class.java))
            }.onFailure { showCrash("editor", it) }
        }

        add("3. Mulai") {
            runCatching {
                if (!Shizuku.pingBinder()) { st.text = "Shizuku belum jalan"; return@runCatching }
                if (Shizuku.checkSelfPermission() != 0) { st.text = "izin Shizuku belum diberikan"; return@runCatching }
                val layout = LayoutStore.load(this)
                if ((layout.optJSONArray("buttons")?.length() ?: 0) == 0) {
                    st.text = "layout masih kosong"; return@runCatching
                }
                val err = d.install()
                if (err != null) { st.text = err; return@runCatching }

                d.onStatus = { op, idx ->
                    runOnUiThread {
                        when (op) {
                            'D' -> OverlayService.pressed.add(idx)
                            'U' -> OverlayService.pressed.remove(idx)
                            'R' -> st.text = "daemon siap"
                            'E' -> st.text = if (idx == 1) "touchscreen tidak ditemukan"
                                             else "keyboard tidak ditemukan"
                        }
                        OverlayService.view?.postInvalidate()
                    }
                }
                OverlayService.buttons = layout.optJSONArray("buttons")
                startForegroundService(Intent(this, OverlayService::class.java))
                d.start(layout)
            }.onFailure { showCrash("mulai", it) }
        }

        add("Stop") {
            runCatching { daemon?.stop() }
            stopService(Intent(this, OverlayService::class.java))
            st.text = "berhenti"
        }

        add("Debug / kalibrasi") {
            runCatching { startActivity(Intent(this, DebugActivity::class.java)) }
                .onFailure { showCrash("debug", it) }
        }

        root.addView(st)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onDestroy() {
        runCatching { daemon?.stop() }
        super.onDestroy()
    }
}
