package com.kamu.km

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.*
import rikka.shizuku.Shizuku
import java.io.File

class DebugActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 96, 24, 24)
        }
        val cmd = EditText(this).apply { setText("getevent -p"); hint = "perintah shell" }
        val out = TextView(this).apply {
            setTextColor(0xFF35F0C0.toInt()); textSize = 11f
            text = "API ${android.os.Build.VERSION.SDK_INT}\n" +
                   "ABI ${android.os.Build.SUPPORTED_ABIS.joinToString()}\n" +
                   "Shizuku binder: ${Shizuku.pingBinder()}\n" +
                   "izin Shizuku: ${runCatching { Shizuku.checkSelfPermission() }.getOrDefault(-1)}\n" +
                   "lib: ${File(applicationInfo.nativeLibraryDir, "libkmd.so").exists()}\n"
        }
        val sv = ScrollView(this).apply { addView(out) }

        root.addView(cmd)
        root.addView(Button(this).apply {
            text = "Jalankan"
            setOnClickListener {
                val c = cmd.text.toString()
                if (!Shizuku.pingBinder()) { out.text = "Shizuku belum aktif"; return@setOnClickListener }
                Thread {
                    val text = runCatching {
                        val p = Shizuku.newProcess(arrayOf("sh", "-c", c), null, null)
                        val s = p.inputStream.bufferedReader().readText()
                        p.waitFor()
                        s.ifBlank { "(kosong)" }
                    }.getOrElse { Log.getStackTraceString(it) }
                    runOnUiThread { out.text = text }
                }.start()
            }
        })
        root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }
}
