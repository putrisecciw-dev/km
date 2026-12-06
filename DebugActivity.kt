package com.kamu.km

import android.app.Activity
import android.os.Bundle
import android.widget.*
import rikka.shizuku.Shizuku

class DebugActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24,24,24,24) }
        val cmd = EditText(this).apply {
            setText("getevent -p")
            setTextColor(-1); hint = "perintah shell"
        }
        val out = TextView(this).apply { setTextColor(0xFF35F0C0.toInt()); textSize = 11f }
        val sv = ScrollView(this).apply { addView(out) }
        root.addView(cmd)
        root.addView(Button(this).apply {
            text = "Jalankan"
            setOnClickListener {
                val c = cmd.text.toString()
                Thread {
                    val p = Shizuku.newProcess(arrayOf("sh", "-c", c), null, null)
                    val s = p.inputStream.bufferedReader().readText()
                    p.waitFor()
                    runOnUiThread { out.text = s.ifBlank { "(kosong)" } }
                }.start()
            }
        })
        root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }
}
