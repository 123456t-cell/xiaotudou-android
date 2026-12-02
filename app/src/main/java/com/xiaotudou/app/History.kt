package com.xiaotudou.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 观看记录，纯本地 SharedPreferences，最多 60 条。 */
object History {

    data class Entry(
        val vid: String,
        val name: String,
        val pic: String,
        val index: Int,
        val epTitle: String,
        val pos: Long,
        val dur: Long,
        val updated: Long
    )

    private const val PREF = "xiaotudou"
    private const val KEY = "history_v1"

    fun all(ctx: Context): List<Entry> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<Entry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("vid").isEmpty()) continue
                out.add(
                    Entry(
                        vid = o.optString("vid"),
                        name = o.optString("name"),
                        pic = o.optString("pic"),
                        index = o.optInt("index", 0),
                        epTitle = o.optString("ep"),
                        pos = o.optLong("pos", 0),
                        dur = o.optLong("dur", 0),
                        updated = o.optLong("t", 0)
                    )
                )
            }
            out.sortedByDescending { it.updated }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save(ctx: Context, list: List<Entry>) {
        val arr = JSONArray()
        list.take(60).forEach { e ->
            arr.put(JSONObject().apply {
                put("vid", e.vid)
                put("name", e.name)
                put("pic", e.pic)
                put("index", e.index)
                put("ep", e.epTitle)
                put("pos", e.pos)
                put("dur", e.dur)
                put("t", e.updated)
            })
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY, arr.toString()).apply()
    }

    fun upsert(ctx: Context, e: Entry) {
        val list = all(ctx).filterNot { it.vid == e.vid }.toMutableList()
        list.add(0, e)
        save(ctx, list)
    }

    fun update(ctx: Context, vid: String, index: Int, ep: String, pos: Long, dur: Long) {
        if (vid.isEmpty()) return
        val list = all(ctx).toMutableList()
        val at = list.indexOfFirst { it.vid == vid }
        if (at < 0) return
        list[at] = list[at].copy(
            index = index, epTitle = ep, pos = pos, dur = dur,
            updated = System.currentTimeMillis()
        )
        save(ctx, list)
    }

    fun load(ctx: Context, vid: String): Entry? = all(ctx).firstOrNull { it.vid == vid }

    fun remove(ctx: Context, vid: String) {
        save(ctx, all(ctx).filterNot { it.vid == vid })
    }
}
