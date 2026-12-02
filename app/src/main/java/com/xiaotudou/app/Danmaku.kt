package com.xiaotudou.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** 弹幕库（弹弹play 同源接口），按剧名 + 集号自动匹配。 */
object DanmakuClient {

    private const val BASE = "https://dm3.hamapi.shop/87654321"
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/118.0.0.0 Mobile Safari/537.36"

    data class Dm(val time: Double, val mode: Int, val color: Int, val text: String)

    data class Group(val title: String, val eps: List<Pair<Int, String>>)

    private fun get(path: String, timeoutMs: Int = 20000): String {
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "GET"
            c.connectTimeout = 12000
            c.readTimeout = timeoutMs
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept", "application/json, text/plain, */*")
            c.setRequestProperty("Referer", "https://dm3.hamapi.shop/")
            val code = c.responseCode
            if (code !in 200..399) throw IOExceptionCompat("弹幕库返回 $code")
            return (c.inputStream ?: throw IOExceptionCompat("弹幕库无响应"))
                .use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
    }

    private class IOExceptionCompat(msg: String) : Exception(msg)

    // 一集弹幕动辄 2MB、接口要 40~60 秒，缓存到本地，第二次秒开
    private fun cacheFile(ctx: Context, id: Int) = java.io.File(ctx.filesDir, "dm_$id.json")

    private fun cachedBody(ctx: Context?, id: Int): String? = try {
        if (ctx == null) null
        else {
            val f = cacheFile(ctx, id)
            if (f.exists() && f.length() > 1024) f.readText() else null
        }
    } catch (e: Exception) {
        null
    }

    private fun saveBody(ctx: Context, id: Int, body: String) {
        try {
            trimCache(ctx)
            cacheFile(ctx, id).writeText(body)
        } catch (e: Exception) {
        }
    }

    /** 缓存只留最近 40 集，避免 2MB/集 撑爆存储。 */
    private fun trimCache(ctx: Context, keep: Int = 40) {
        val files = ctx.filesDir.listFiles { f ->
            f.name.startsWith("dm_") && f.name.endsWith(".json")
        } ?: return
        if (files.size < keep) return
        files.sortedBy { it.lastModified() }
            .take(files.size - keep + 1)
            .forEach { it.delete() }
    }

    private fun clean(raw: String): String =
        raw.replace(Regex("【[^】]*】"), "")
            .replace(Regex("\\[[^\\]]*\\]"), "")
            .replace(Regex("\\([^\\)]*\\)"), "")
            .replace(Regex("（[^）]*）"), "")
            .trim()

    private fun epNumber(title: String): Int? =
        Regex("\\d{1,4}").find(title)?.value?.toIntOrNull()

    private fun score(a: String, b: String): Int {
        val x = clean(a)
        val y = clean(b)
        if (x.isEmpty() || y.isEmpty()) return 0
        return when {
            x == y -> 3
            x.contains(y) || y.contains(x) -> 2
            else -> 0
        }
    }

    suspend fun groups(anime: String): List<Group> = withContext(Dispatchers.IO) {
        val body = get("/api/v2/search/episodes?anime=" + URLEncoder.encode(anime, "UTF-8"))
        val arr = JSONObject(body).optJSONArray("animes") ?: return@withContext emptyList()
        val out = ArrayList<Group>(arr.length())
        for (i in 0 until arr.length()) {
            val g = arr.optJSONObject(i) ?: continue
            val epsArr = g.optJSONArray("episodes") ?: continue
            val eps = ArrayList<Pair<Int, String>>()
            for (j in 0 until epsArr.length()) {
                val e = epsArr.optJSONObject(j) ?: continue
                val id = e.optInt("episodeId", 0)
                if (id <= 0) continue
                eps.add(id to e.optString("episodeTitle", ""))
            }
            if (eps.isNotEmpty()) out.add(Group(g.optString("animeTitle", ""), eps))
        }
        out
    }

    suspend fun comments(ctx: Context?, episodeId: Int): List<Dm> = withContext(Dispatchers.IO) {
        val body = cachedBody(ctx, episodeId) ?: get(
            "/api/v2/comment/$episodeId?withRelated=false&chConvert=1", 120000
        ).also { if (ctx != null) saveBody(ctx, episodeId, it) }
        val arr = JSONObject(body).optJSONArray("comments") ?: return@withContext emptyList()
        val out = ArrayList<Dm>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val p = o.optString("p").split(",")
            val t = p.getOrNull(0)?.toDoubleOrNull() ?: continue
            if (t < 0) continue
            val mode = p.getOrNull(1)?.toIntOrNull() ?: 1
            val color = p.getOrNull(3)?.toLongOrNull()?.toInt() ?: 0xFFFFFF
            val text = o.optString("m").replace("\n", " ").trim()
            if (text.isEmpty()) continue
            out.add(Dm(t, mode, color, text))
        }
        out.sortBy { it.time }
        out
    }

    /** 剧名 + 集号（1 起）→ 该集弹幕。库里找不到条目就返回空。 */
    suspend fun autoLoad(ctx: Context?, name: String, epNo: Int?): List<Dm> {
        val list = groups(name)
        if (list.isEmpty()) return emptyList()
        val want = max(epNo ?: 1, 1)

        val ranked = list.sortedByDescending { score(it.title, name) }
        val best = ranked.firstOrNull { score(it.title, name) >= 2 && it.eps.size >= want }
            ?: ranked.firstOrNull { it.eps.size >= want }
            ?: ranked.first()

        val hit = best.eps.indexOfFirst { epNumber(it.second) == want }
        val idx = if (hit >= 0) hit else (want - 1).coerceIn(0, best.eps.size - 1)
        return comments(ctx, best.eps[idx].first)
    }

    /** 手动搜索用：按关键词拿候选剧集条目。 */
    suspend fun search(kw: String): List<Group> = groups(kw)
}

/** 滚动弹幕层，自己按播放位置推进，不依赖任何动画库。 */
class DanmakuView(context: Context) : View(context) {

    var items: List<DanmakuClient.Dm> = emptyList()
        set(value) {
            field = value
            reset()
            invalidate()
        }

    var dmEnabled = true
        set(value) {
            field = value
            reset()
            invalidate()
        }

    var playing = true
        set(value) {
            field = value
            invalidate()
        }

    /** 弹幕流动速度倍率，跟随播放倍速 */
    var speedScale = 1f

    /** 行距倍率，1.55 为默认行高 */
    var laneGap = 1.55f

    /** 同屏行数占可用区域的比例，越小越稀 */
    var densityPct = 1f

    var textSizeSp = 15f
        set(value) {
            field = value
            laneCursor = 0
            invalidate()
        }
    var alphaPct = 0.92f
        set(value) {
            field = value
            invalidate()
        }
    var areaPct = 0.52f
        set(value) {
            field = value
            invalidate()
        }
    var durationSec = 8.5f

    private val fill = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        isFakeBoldText = true
    }
    private val stroke = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.BLACK
    }

    private class Flying(
        val text: String,
        val color: Int,
        val width: Float,
        var x: Float,
        val y: Float,
        val speed: Float
    )

    private val active = ArrayList<Flying>()
    private var cursor = 0
    private var smoothPos = 0.0
    private var lastFrameNs = 0L
    private var laneCursor = 0

    fun setPosition(ms: Long) {
        if (!dmEnabled) return
        if (abs(ms - smoothPos) > 700.0) {
            smoothPos = ms.toDouble()
            reset()
            cursor = lowerBound(smoothPos)
        }
        posMs = ms
    }

    private var posMs = 0L

    private fun lowerBound(t: Double): Int {
        var lo = 0
        var hi = items.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (items[mid].time * 1000.0 < t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun reset() {
        active.clear()
        cursor = lowerBound(smoothPos)
        lastFrameNs = 0L
        laneCursor = 0
    }

    private val sizePx: Float
        get() = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, textSizeSp, resources.displayMetrics
        )

    private val laneHeight: Float
        get() = sizePx * laneGap

    private fun laneCount(): Int {
        if (height <= 0) return 0
        val raw = ((height * areaPct - sizePx) / laneHeight).toInt().coerceAtLeast(1)
        return (raw * densityPct).toInt().coerceAtLeast(1)
    }

    private fun spawn(dm: DanmakuClient.Dm) {
        if (dm.mode != 1 && dm.mode != 2 && dm.mode != 3) return
        if (width <= 0 || height <= 0) return
        val lanes = laneCount()
        if (lanes <= 0) return

        fill.textSize = sizePx
        val w = fill.measureText(dm.text)
        if (w > width * 0.92f) return

        var lane = laneCursor
        var tries = 0
        while (tries < lanes && !laneFree(lane)) {
            lane = (lane + 1) % lanes
            tries++
        }
        if (tries >= lanes) return

        val y = sizePx + lane * laneHeight + dpTop()
        val speed = (width + w) / durationSec
        active.add(Flying(dm.text, dm.color, w, width.toFloat() + sizePx, y, speed))
        laneCursor = (lane + 1) % lanes
    }

    private fun dpTop(): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, 6f, resources.displayMetrics
    )

    private fun laneFree(lane: Int): Boolean {
        if (active.isEmpty()) return true
        var right = -9999f
        for (f in active) {
            val l = ((f.y - sizePx - dpTop()) / laneHeight).toInt()
            if (l == lane) right = max(right, f.x + f.width)
        }
        return right < width - sizePx * 2f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!dmEnabled || items.isEmpty() || width <= 0) return

        val now = System.nanoTime()
        val dt = if (lastFrameNs == 0L) 0f else min((now - lastFrameNs) / 1_000_000_000f, 0.12f)
        lastFrameNs = now

        if (playing) smoothPos += dt.toDouble() * 1000.0 * speedScale

        while (cursor < items.size && items[cursor].time * 1000.0 <= smoothPos) {
            spawn(items[cursor])
            cursor++
        }

        val alpha = (255 * alphaPct.coerceIn(0.2f, 1f)).toInt()
        fill.textSize = sizePx
        stroke.textSize = sizePx
        stroke.strokeWidth = sizePx * 0.13f
        stroke.color = Color.argb(alpha, 0, 0, 0)

        val it = active.iterator()
        while (it.hasNext()) {
            val f = it.next()
            if (playing) f.x -= f.speed * dt * speedScale
            if (f.x + f.width < -sizePx) {
                it.remove()
                continue
            }
            val c = f.color
            fill.color = Color.argb(
                alpha,
                (c shr 16) and 0xFF,
                (c shr 8) and 0xFF,
                c and 0xFF
            )
            canvas.drawText(f.text, f.x, f.y, stroke)
            canvas.drawText(f.text, f.x, f.y, fill)
        }

        postInvalidateOnAnimation()
    }
}
