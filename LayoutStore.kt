package com.kamu.km

import android.content.Context
import org.json.JSONObject
import java.io.File

object LayoutStore {
    private fun file(ctx: Context) = File(ctx.filesDir, "layout.json")

    fun load(ctx: Context): JSONObject {
        val f = file(ctx)
        return if (f.exists()) JSONObject(f.readText())
        else JSONObject(ctx.assets.open("profiles/default.json").bufferedReader().readText())
    }

    fun save(ctx: Context, o: JSONObject) = file(ctx).writeText(o.toString(2))

    fun empty(): JSONObject = JSONObject()
        .put("name", "custom")
        .put("aimSensitivity", 0.85)
        .put("aimAccel", 0.35)
        .put("buttons", org.json.JSONArray())
}
