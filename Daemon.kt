package com.kamu.km

import android.content.Context
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Daemon(private val ctx: Context) {

    private var proc: Process? = null
    var onStatus: ((Char, Int) -> Unit)? = null

    private val dir = "/data/local/tmp/km"
    private val bin = "$dir/kmd"

    fun install(): String? {
        val src = File(ctx.applicationInfo.nativeLibraryDir, "libkmd.so")
        if (!src.exists()) return "libkmd.so tidak ada (ABI ${android.os.Build.SUPPORTED_ABIS[0]} tidak didukung)"

        val p = Shizuku.newProcess(
            arrayOf("sh", "-c",
                "mkdir -p $dir && cp '${src.absolutePath}' $bin && chmod 700 $bin && ls -l $bin"),
            null, null
        )
        val out = p.inputStream.bufferedReader().readText()
        val code = p.waitFor()
        if (code != 0) return "salin gagal (exit $code)"
        if (!out.contains("kmd")) return "binary tidak terpasang"
        return null
    }

    fun start(layout: JSONObject) {
        stop()
        val p = Shizuku.newProcess(arrayOf(bin), null, null)
        proc = p

        val w = ctx.resources.displayMetrics.widthPixels
        val arr = layout.optJSONArray("buttons") ?: org.json.JSONArray()

        val hdr = ByteBuffer.allocate(15).order(ByteOrder.LITTLE_ENDIAN)
        hdr.put('P'.code.toByte())
        hdr.putShort(arr.length().toShort())
        hdr.putFloat(layout.optDouble("aimSensitivity", 0.85).toFloat())
        hdr.putFloat(layout.optDouble("aimAccel", 0.35).toFloat())
        hdr.putInt(w)
        p.outputStream.write(hdr.array())

        for (i in 0 until arr.length()) {
            val b = arr.getJSONObject(i)
            val buf = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            buf.putShort(b.optInt("keyCode", 0).toShort())
            buf.put(when (b.optString("type", "TAP")) {
                "HOLD" -> 1.toByte(); "AIM" -> 2.toByte(); else -> 0.toByte()
            })
            buf.put(when (b.optString("finger", "THUMB")) {
                "INDEX" -> 1.toByte(); "MIDDLE" -> 2.toByte(); else -> 0.toByte()
            })
            buf.putFloat(b.optDouble("nx", 0.5).toFloat())
            buf.putFloat(b.optDouble("ny", 0.5).toFloat())
            buf.putFloat(b.optDouble("r", 0.04).toFloat())
            p.outputStream.write(buf.array())
        }
        p.outputStream.flush()

        Thread {
            try {
                val ins = p.inputStream
                while (true) {
                    val op = ins.read(); if (op < 0) break
                    val idx = ins.read(); if (idx < 0) break
                    onStatus?.invoke(op.toChar(), idx)
                }
            } catch (_: Exception) { }
        }.start()
    }

    fun stop() {
        proc?.let {
            runCatching { it.outputStream.write('Q'.code); it.outputStream.flush() }
            runCatching { it.waitFor() }
        }
        proc = null
    }
}
