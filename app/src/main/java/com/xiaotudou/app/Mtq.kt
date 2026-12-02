package com.xiaotudou.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * 「太奇|秒播」（AppV7 / 蒙太奇）源。
 *
 * 链路： {网关}/appv7/crypto.php?action=config|encrypt|decrypt  ⇄  {host}/v7/logs
 * 明文请求体先由 crypto.php 加密，业务响应再由 crypto.php 解密，全部在客户端完成。
 */
object Mtq {

    /** wex 配置网关（抓包取得，路径里的 wexfnwshinidie 是站点目录名） */
    private const val CRYPTO = "http://103.36.222.35:9595/wexfnwshinidie/appv7/crypto.php"

    private const val KEY_ID = "AppV7Mtq"
    private const val UA = "okhttp/4.12.0"

    private const val APK_TMPL =
        "/data/app/~~mLGfF_Nezy4R4TqUevJVlg==/{PKID}-NlNuzFF6p4657CBJv-ue4Q==/base.apk"

    val categories: List<Pair<String, String>> = listOf(
        "1" to "电影",
        "2" to "电视剧",
        "3" to "动漫",
        "4" to "综艺"
    )

    @Volatile
    private var cfg: JSONObject? = null

    /** vid → 全部线路，按优先级从高到低（4K 在最前），每条线路是「集 → 地址」 */
    private val epsCache = ConcurrentHashMap<String, List<List<EpUrl>>>()

    private data class EpUrl(
        val title: String,
        val url: String,
        val parse: String,
        val code: String,
        val lineName: String
    )

    // MARK: - 基础网络

    private fun open(url: String, body: ByteArray?, ctype: String?): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 25000
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept", "*/*")
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", ctype ?: "application/json")
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            val s = (if (code in 200..399) c.inputStream else c.errorStream)
                ?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            if (code !in 200..399) throw IOException("服务器返回 $code")
            return s
        } finally {
            c.disconnect()
        }
    }

    private fun config(): JSONObject {
        cfg?.let { return it }
        synchronized(this) {
            cfg?.let { return it }
            val s = open("$CRYPTO?action=config&key=$KEY_ID", null, null)
            val o = JSONObject(s).optJSONObject("data") ?: throw IOException("配置为空")
            if (o.optString("host").isEmpty()) throw IOException("配置缺少 host")
            cfg = o
            return o
        }
    }

    private fun crypt(action: String, raw: String): String {
        val body = JSONObject().put("key", KEY_ID).put("raw", raw).toString()
            .toByteArray(Charsets.UTF_8)
        val s = open("$CRYPTO?action=$action", body, "application/json")
        val o = JSONObject(s)
        if (o.has("body")) return o.optString("body")
        if (o.has("text")) return o.optString("text")
        return s
    }

    private fun call(method: String, data: JSONObject): JSONObject {
        val c = config()
        val plain = JSONObject()
            .put("method", method)
            .put("data", data)
            .put("csrf", System.currentTimeMillis())
            .toString()
        val cipher = crypt("encrypt", plain)
        val host = c.optString("host").trimEnd('/')
        val conn = URL("$host/v7/logs").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            conn.doOutput = true
            conn.setRequestProperty("User-Agent", c.optString("user_agent", UA).ifEmpty { UA })
            conn.setRequestProperty("version", c.optString("version"))
            conn.setRequestProperty("version-number", c.optString("version_number"))
            conn.setRequestProperty("pk-id", c.optString("pk_id"))
            conn.setRequestProperty("build-time", c.optString("build_time"))
            conn.setRequestProperty("platform", c.optString("platform", "android"))
            conn.setRequestProperty("platform-version", c.optString("platform_version"))
            conn.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            conn.outputStream.use { it.write(cipher.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val raw = (if (code in 200..399) conn.inputStream else conn.errorStream)
                ?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            if (code !in 200..399) throw IOException("服务器返回 $code")
            val text = crypt("decrypt", raw)
            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    // MARK: - 解析

    private fun toVod(o: JSONObject): Wencai.Vod = Wencai.Vod(
        id = (o.opt("vod_id") as? Number)?.toInt()?.toString() ?: o.optString("vod_id"),
        name = o.optString("vod_name", "未命名"),
        pic = o.optString("vod_pic", ""),
        remarks = o.optString("vod_remarks", ""),
        year = o.optString("vod_year", ""),
        area = o.optString("vod_area", ""),
        actor = o.optString("vod_actor", ""),
        director = o.optString("vod_director", ""),
        content = o.optString("vod_blurb", "").ifEmpty { o.optString("vod_content", "") }
    )

    private fun listFrom(arr: JSONArray?): List<Wencai.Vod> {
        if (arr == null) return emptyList()
        val out = ArrayList<Wencai.Vod>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val v = toVod(o)
            if (v.id.isEmpty() || v.id == "0") continue
            out.add(v)
        }
        return out
    }

    // MARK: - 接口

    suspend fun list(tid: String, page: Int): Pair<List<Wencai.Vod>, Boolean> =
        withContext(Dispatchers.IO) {
            val data = JSONObject()
                .put("token", "")
                .put("pg", page)
                .put("tid", tid.toIntOrNull() ?: 1)
                .put("class", "")
                .put("area", "")
                .put("lang", "")
                .put("year", "")
                .put("order", "最新")
            val r = call("video_list", data)
            val vods = listFrom(r.optJSONArray("data"))
            val pageCount = r.optInt("pagecount", 1)
            vods to (page < pageCount && vods.isNotEmpty())
        }

    suspend fun search(keyword: String): List<Wencai.Vod> = withContext(Dispatchers.IO) {
        val data = JSONObject()
            .put("token", "")
            .put("pg", 1)
            .put("text", keyword)
        val r = call("search", data)
        listFrom(r.optJSONArray("data"))
    }

    suspend fun detail(id: String): Pair<Wencai.Vod, List<Wencai.Ep>> = withContext(Dispatchers.IO) {
        val c = config()
        val data = JSONObject()
            .put("token", "")
            .put("id", id.toIntOrNull() ?: id)
            .put("sign_md5", c.optString("sign_md5"))
            .put("apk_path", APK_TMPL.replace("{PKID}", c.optString("pk_id")))
            .put("apk_length", c.optString("apk_length"))
        val r = call("video_detail", data)
        val info = r.optJSONObject("data")?.optJSONObject("vod_info")
            ?: throw IOException("详情为空")
        val vod = Wencai.Vod(
            id = id,
            name = info.optString("vod_name", "未命名"),
            pic = info.optString("vod_pic", ""),
            remarks = info.optString("vod_remarks", ""),
            year = info.optString("vod_year", ""),
            area = info.optString("vod_area", ""),
            actor = info.optString("vod_actor", ""),
            director = info.optString("vod_director", ""),
            content = info.optString("vod_blurb", "").ifEmpty { info.optString("vod_content", "") }
        )

        // 每条线路是一串「第N集$地址#第N集$地址」，全部收下并按优先级排序，开播时逐条回退
        val players = info.optJSONArray("vod_url_with_player")
        val lines = ArrayList<List<EpUrl>>()
        if (players != null) {
            for (i in 0 until players.length()) {
                val p = players.optJSONObject(i) ?: continue
                val eps = splitEps(p.optString("url", ""), p.optString("parse_api", ""),
                    p.optString("code", ""), p.optString("name", ""))
                if (eps.isNotEmpty()) lines.add(eps)
            }
        }
        lines.sortBy(::lineRank)
        if (lines.isNotEmpty()) epsCache[id] = lines
        val longest = lines.maxByOrNull { it.size } ?: emptyList()
        val out = longest.mapIndexed { i, e ->
            val t = e.title
            val title = when {
                longest.size == 1 -> t.ifEmpty { "正片" }
                t.startsWith("第") || t.endsWith("集") -> t
                else -> "第${i + 1}集"
            }
            Wencai.Ep(i.toString(), title)
        }
        vod to out
    }

    /** 0 = 内置 4K（ZJ），1 = 直链 m3u8，2 = 需要解析器的加密线路，3 = 其它 */
    private fun lineRank(eps: List<EpUrl>): Int {
        val c = eps.first().code.lowercase()
        return when {
            c == "zijianm3u8" -> 0
            eps.all { it.url.startsWith("http") && (it.url.contains(".m3u8") || it.url.contains(".mp4")) } -> 1
            eps.all { it.parse.contains("?url=") } -> 2
            else -> 3
        }
    }

    private fun splitEps(raw: String, parse: String, code: String, lineName: String): List<EpUrl> {
        if (raw.isEmpty()) return emptyList()
        val out = ArrayList<EpUrl>()
        for (seg in raw.split("#")) {
            val s = seg.trim()
            if (s.isEmpty()) continue
            val idx = s.indexOf('$')
            val title = if (idx > 0) s.substring(0, idx).trim() else ""
            val url = if (idx > 0) s.substring(idx + 1).trim() else s
            if (url.isEmpty()) continue
            out.add(EpUrl(title, url, parse, code, lineName))
        }
        return out
    }

    /** 把某一集解析成可以直接丢给播放器的地址 */
    private fun resolve(e: EpUrl): String? {
        val u = e.url
        if (u.startsWith("http") && (u.contains(".m3u8") || u.contains(".mp4"))) return u
        val p = e.parse
        if (p.contains("?url=")) {
            val r = try {
                open(p + u, null, null)
            } catch (ex: Exception) {
                return null
            }
            return try {
                val j = JSONObject(r)
                j.optString("url").ifEmpty {
                    j.optJSONObject("data")?.optString("url", "") ?: ""
                }.ifEmpty { null }
            } catch (ex: Exception) {
                if (r.trim().startsWith("http")) r.trim() else null
            }
        }
        return null
    }

    suspend fun playTracks(nid: String, vid: String): List<Wencai.Track> = withContext(Dispatchers.IO) {
        val lines = epsCache[vid] ?: throw IOException("请重新打开详情页")
        val i = nid.toIntOrNull() ?: 0
        // 用户手动指定了线路就只走它，否则 4K 优先逐条回退
        val pick = Source.linePick
        val ordered = if (pick >= 0 && pick < lines.size) listOf(lines[pick]) else lines
        for (line in ordered) {
            val e = line.getOrNull(i) ?: continue
            val url = resolve(e) ?: continue
            // 4K 线路标记 2160，其余按 1080 处理，给「画质」按钮一个说得过去的名字
            val q = if ((line.firstOrNull()?.code ?: "").lowercase() == "zijianm3u8") 2160 else 1080
            return@withContext listOf(Wencai.Track(q, url))
        }
        throw IOException("这一集没有可用线路")
    }

    /** 播放器「播放源」面板用的线路名 */
    fun lineNames(vid: String): List<String> =
        epsCache[vid]?.map { l ->
            val e = l.firstOrNull()
            (e?.lineName ?: "").ifEmpty { e?.code ?: "线路" }
        } ?: emptyList()
}
