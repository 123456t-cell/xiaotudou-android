package com.xiaotudou.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID

/**
 * 「文采|秒播」源，全部在本地算签名，直连 www.sizhengxt.com，不需要任何服务端。
 */
object Wencai {

    private const val BASE = "https://www.sizhengxt.com"
    private const val SECRET = "cb808529bae6b6be45ecfab29a4889bc"
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/118.0.0.0 Safari/537.36"

    val categories: List<Pair<String, String>> = listOf(
        "1" to "电影",
        "2" to "电视剧",
        "3" to "综艺",
        "4" to "动漫"
    )

    data class Vod(
        val id: String,
        val name: String,
        val pic: String,
        val remarks: String,
        val year: String,
        val area: String,
        val actor: String,
        val director: String,
        val content: String
    )

    data class Ep(val nid: String, val title: String)

    data class Line(val quality: Int, val url: String)

    data class Track(val quality: Int, val url: String)

    // MARK: - 签名

    private fun hex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append(String.format("%02x", b))
        return sb.toString()
    }

    private fun md5(s: String): String =
        hex(MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)))

    private fun sha1(s: String): String =
        hex(MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8)))

    private fun makeSign(params: Map<String, String>, t: String): String {
        val raw = params.toSortedMap()
            .filter { it.value.isNotEmpty() && it.value != "undefined" && it.value != "null" }
            .entries.joinToString("&") { "${it.key}=${it.value}" }
        val payload = (if (raw.isEmpty()) "" else "$raw&") + "key=$SECRET&t=$t"
        return sha1(md5(payload))
    }

    private fun call(path: String, params: Map<String, String>): String {
        val t = System.currentTimeMillis().toString()
        val q = params.toSortedMap()
            .filter { it.value.isNotEmpty() }
            .entries.joinToString("&") {
                "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}"
            }
        val url = URL(BASE + path + if (q.isEmpty()) "" else "?$q")
        val c = url.openConnection() as HttpURLConnection
        try {
            c.requestMethod = "GET"
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.setRequestProperty("User-Agent", USER_AGENT)
            c.setRequestProperty("Accept", "application/json, text/plain, */*")
            c.setRequestProperty("client-type", "1")
            c.setRequestProperty("authorization", "")
            c.setRequestProperty("deviceId", UUID.randomUUID().toString())
            c.setRequestProperty("t", t)
            c.setRequestProperty("sign", makeSign(params, t))
            c.setRequestProperty("Referer", "$BASE/")
            val code = c.responseCode
            val body = (if (code in 200..399) c.inputStream else c.errorStream)
                ?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            if (code !in 200..399) throw IOException("服务器返回 $code")
            return body
        } finally {
            c.disconnect()
        }
    }

    private fun toVod(o: JSONObject): Vod = Vod(
        id = o.optInt("vodId", 0).toString(),
        name = o.optString("vodName", "未命名"),
        pic = o.optString("vodPic", ""),
        remarks = o.optString("vodRemarks", ""),
        year = o.optString("vodYear", ""),
        area = o.optString("vodArea", ""),
        actor = o.optString("vodActor", ""),
        director = o.optString("vodDirector", ""),
        content = o.optString("vodBlurb", "")
    )

    private fun parseList(o: JSONObject): List<Vod> {
        val arr = o.optJSONObject("data")?.optJSONArray("list") ?: return emptyList()
        val out = ArrayList<Vod>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val v = toVod(item)
            if (v.id != "0") out.add(v)
        }
        return out
    }

    // MARK: - 接口

    suspend fun list(tid: String, page: Int): Pair<List<Vod>, Boolean> = withContext(Dispatchers.IO) {
        val body = call(
            "/api/mw-movie/anonymous/video/list",
            mapOf("pageNum" to page.toString(), "type1" to tid)
        )
        val vods = parseList(JSONObject(body))
        vods to (vods.size >= 20)
    }

    suspend fun search(keyword: String): List<Vod> = withContext(Dispatchers.IO) {
        val body = call(
            "/api/mw-movie/anonymous/video/searchByWord",
            mapOf("keyword" to keyword, "pageNum" to "1", "pageSize" to "8")
        )
        val arr = JSONObject(body)
            .optJSONObject("data")?.optJSONObject("result")?.optJSONArray("list")
            ?: return@withContext emptyList()
        val out = ArrayList<Vod>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val v = toVod(item)
            if (v.id != "0") out.add(v)
        }
        out
    }

    suspend fun detail(id: String): Pair<Vod, List<Ep>> = withContext(Dispatchers.IO) {
        val body = call("/api/mw-movie/anonymous/video/detail", mapOf("id" to id))
        val d = JSONObject(body).optJSONObject("data") ?: throw IOException("详情为空")
        val vod = Vod(
            id = id,
            name = d.optString("vodName", "未命名"),
            pic = d.optString("vodPic", ""),
            remarks = d.optString("vodRemarks", ""),
            year = d.optString("vodYear", ""),
            area = d.optString("vodArea", ""),
            actor = d.optString("vodActor", ""),
            director = d.optString("vodDirector", ""),
            content = d.optString("vodBlurb", "")
        )
        val eps = ArrayList<Ep>()
        val arr: JSONArray? = d.optJSONArray("episodeList")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val nid = e.optInt("nid", 0)
                if (nid <= 0) continue
                val title = e.optString("name", "").trim().ifEmpty { "第${i + 1}集" }
                eps.add(Ep(nid.toString(), title))
            }
        }
        vod to eps
    }

    /**
     * 解析出可直接播放的 m3u8。
     * @param quality 0 自动（取最高档）、1080、720、480
     */
    suspend fun play(nid: String, vid: String, quality: Int = 0): String = withContext(Dispatchers.IO) {
        val lines = playLines(nid, vid)
        if (lines.isEmpty()) throw IOException("没有拿到播放地址")
        lines.first()
    }

    /**
     * 一次拿到全部分辨率的直链，按 1080/720/480 从高到低排好。
     * needLogin 只是站点标记，实测带不带都能直接拉流，所以不做过滤。
     */
    suspend fun playLines(nid: String, vid: String): List<String> = withContext(Dispatchers.IO) {
        playTracks(nid, vid).map { it.url }
    }

    val LINE_NAMES = listOf("1080P", "720P", "480P")

    suspend fun playTracks(nid: String, vid: String): List<Track> = withContext(Dispatchers.IO) {
        val body = call(
            "/api/mw-movie/anonymous/v2/video/episode/url",
            mapOf("id" to vid, "nid" to nid)
        )
        val arr = JSONObject(body).optJSONObject("data")?.optJSONArray("list")
        if (arr == null) throw IOException("没有拿到播放地址")
        val tracks = ArrayList<Track>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url", "")
            if (url.isEmpty()) continue
            tracks.add(Track(o.optInt("resolution", 0), url))
        }
        val sorted = tracks.sortedByDescending { it.quality }
        if (sorted.isEmpty()) throw IOException("没有拿到播放地址")
        // 用户手动指定了画质档位就只给这一档
        val pick = Source.linePick
        if (pick >= 0 && pick < sorted.size) listOf(sorted[pick]) else sorted
    }
}

