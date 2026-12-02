package com.xiaotudou.app

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import java.io.File

data class Cue(val start: Double, val end: Double, val text: String)

/** SRT / WebVTT / ASS 三种外挂字幕，就地解析。 */
object SubtitleParser {

    fun parse(raw: String): List<Cue> {
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        val isAss = text.contains("[Events]", true) ||
            Regex("(?m)^\\s*Dialogue:").containsMatchIn(text)
        return if (isAss) parseAss(text) else parseSrt(text)
    }

    private fun sec(s: String): Double? {
        var t = s.trim()
        val arrow = t.indexOf("-->")
        if (arrow >= 0) t = t.substring(0, arrow)
        t = t.replace(',', '.').trim()
        val parts = t.split(":")
        return try {
            when (parts.size) {
                3 -> parts[0].toDouble() * 3600 + parts[1].toDouble() * 60 + parts[2].toDouble()
                2 -> parts[0].toDouble() * 60 + parts[1].toDouble()
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun parseSrt(text: String): List<Cue> {
        val out = ArrayList<Cue>()
        for (block in text.split(Regex("\n[ \t]*\n"))) {
            val lines = block.trim().lines()
            val at = lines.indexOfFirst { it.contains("-->") }
            if (at < 0) continue
            val s = sec(lines[at]) ?: continue
            val e = lines[at].split("-->").getOrNull(1)?.let { sec(it) } ?: continue
            val body = clean(lines.drop(at + 1).joinToString("\n"))
            if (body.isNotEmpty() && e > s) out.add(Cue(s, e, body))
        }
        out.sortBy { it.start }
        return out
    }

    private fun parseAss(text: String): List<Cue> {
        val out = ArrayList<Cue>()
        for (line in text.lines()) {
            val t = line.trim()
            if (!t.startsWith("Dialogue:")) continue
            val parts = t.removePrefix("Dialogue:").split(",")
            if (parts.size < 10) continue
            val s = sec(parts[1]) ?: continue
            val e = sec(parts[2]) ?: continue
            val body = clean(parts.drop(9).joinToString(","))
            if (body.isNotEmpty() && e > s) out.add(Cue(s, e, body))
        }
        out.sortBy { it.start }
        return out
    }

    private fun clean(raw: String): String {
        var s = raw
        s = s.replace(Regex("<[^>]*>"), "")
        s = s.replace(Regex("\\{[^}]*}"), "")
        s = s.replace("\\N", "\n").replace("\\n", "\n")
        s = s.replace("&nbsp;", " ").replace("&amp;", "&")
            .replace("&lt;", "<").replace("&gt;", ">")
            .replace("&#39;", "'").replace("&quot;", "\"")
        s = s.lines().joinToString("\n") { it.trim() }
        return s.trim()
    }
}

object SubColors {
    val names = listOf("白", "黄", "青", "粉", "橙")
    val values = listOf(
        0xFFFFFFFF.toInt(),
        0xFFFFE066.toInt(),
        0xFF8EF2E6.toInt(),
        0xFFFFB3D1.toInt(),
        0xFFFFC078.toInt()
    )
}

/** 按剧缓存的字幕文件，存在 App 私有目录。 */
object SubtitleStore {

    private fun file(ctx: Context, vid: String): File =
        File(ctx.filesDir, "sub-${if (vid.isEmpty()) "default" else vid}.txt")

    fun exists(ctx: Context, vid: String): Boolean = file(ctx, vid).exists()

    fun load(ctx: Context, vid: String): List<Cue> {
        val f = file(ctx, vid)
        if (!f.exists()) return emptyList()
        return try {
            SubtitleParser.parse(f.readText())
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(ctx: Context, vid: String, raw: String): Int {
        val f = file(ctx, vid)
        f.writeText(raw)
        return SubtitleParser.parse(raw).size
    }

    fun clear(ctx: Context, vid: String) {
        val f = file(ctx, vid)
        if (f.exists()) f.delete()
    }
}

/** 贴底显示的字幕层，不吃触摸。 */
class SubtitleView(context: Context) : FrameLayout(context) {

    private val label = TextView(context).apply {
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setLineSpacing(0f, 1.15f)
        setShadowLayer(5f, 1.5f, 1.5f, Color.BLACK)
        visibility = GONE
    }

    private val lp = LayoutParams(
        LayoutParams.MATCH_PARENT,
        LayoutParams.WRAP_CONTENT,
        Gravity.BOTTOM
    )

    var cues: List<Cue> = emptyList()
    var showEnabled = true
        set(value) {
            field = value
            if (!value) label.visibility = GONE
        }
    var textSizeSp = 18f
        set(value) {
            field = value
            label.textSize = value
        }
    var colorIndex = 0
        set(value) {
            field = value
            label.setTextColor(SubColors.values[value.coerceIn(0, SubColors.values.size - 1)])
        }
    var bgOn = false
        set(value) {
            field = value
            paintBg()
        }
    var bottomPct = 0.09f
        set(value) {
            field = value
            applyPosition()
        }
    var offsetSec = 0.0

    private var lastText = ""

    init {
        addView(label, lp)
        isClickable = false
        isFocusable = false
        setPadding(0, 0, 0, 0)
        label.textSize = textSizeSp
        label.setTextColor(SubColors.values[0])
        paintBg()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyPosition()
    }

    private fun applyPosition() {
        val p = label.layoutParams as LayoutParams
        p.bottomMargin = (height * bottomPct).toInt()
        label.layoutParams = p
    }

    private fun paintBg() {
        label.background = GradientDrawable().apply {
            cornerRadius = dp(6f)
            setColor(if (bgOn) Color.parseColor("#7A000000") else Color.TRANSPARENT)
        }
    }

    fun setTime(sec: Double) {
        if (!showEnabled) return
        if (cues.isEmpty()) {
            if (label.visibility != GONE) label.visibility = GONE
            return
        }
        val hit = find(sec - offsetSec)
        if (hit < 0) {
            if (label.visibility != GONE) label.visibility = GONE
            lastText = ""
            return
        }
        val c = cues[hit]
        if (c.text != lastText) {
            lastText = c.text
            label.text = c.text
        }
        if (label.visibility != VISIBLE) label.visibility = VISIBLE
    }

    private fun find(t: Double): Int {
        var lo = 0
        var hi = cues.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (cues[mid].start <= t) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        var i = ans
        val stop = ans - 4
        while (i >= 0 && i > stop) {
            if (t < cues[i].end) return i
            i--
        }
        return -1
    }

    private fun dp(v: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics
    )
}
