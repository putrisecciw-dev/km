package com.kamu.km

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object LayoutStore {

    private fun file(ctx: Context) = File(ctx.filesDir, "layout.json")

    fun empty(): JSONObject = JSONObject()
        .put("name", "custom")
        .put("aimSensitivity", 0.85)
        .put("aimAccel", 0.35)
        .put("buttons", JSONArray())

    fun load(ctx: Context): JSONObject {
        val f = file(ctx)
        if (f.exists()) {
            runCatching { return JSONObject(f.readText()) }
        }
        runCatching {
            val s = ctx.assets.open("profiles/default.json").bufferedReader().readText()
            val o = JSONObject(s)
            if (o.optJSONArray("buttons") == null) o.put("buttons", JSONArray())
            return o
        }
        return empty()
    }

    fun save(ctx: Context, o: JSONObject) {
        if (o.optJSONArray("buttons") == null) o.put("buttons", JSONArray())
        runCatching { file(ctx).writeText(o.toString(2)) }
    }
}
