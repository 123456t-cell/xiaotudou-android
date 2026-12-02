package com.xiaotudou.app

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import coil.load
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class DetailActivity : AppCompatActivity() {

    private var vid = ""
    private lateinit var episodes: List<Wencai.Ep>
    private lateinit var gridBox: LinearLayout
    private lateinit var tip: TextView
    private lateinit var playBtn: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        vid = intent.getStringExtra("vid") ?: ""
        val name = intent.getStringExtra("name") ?: "未命名"
        val pic = intent.getStringExtra("pic") ?: ""
        val remarks = intent.getStringExtra("remarks") ?: ""
        val year = intent.getStringExtra("year") ?: ""
        val area = intent.getStringExtra("area") ?: ""
        val content = intent.getStringExtra("content") ?: ""

        val scroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#0A0A0A")) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(28))
        }
        scroll.addView(root)

        // 顶栏
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val back = TextView(this).apply {
            text = "‹"
            setTextColor(Color.WHITE)
            textSize = 26f
            gravity = Gravity.CENTER
            setPadding(0, 0, dp(12), 0)
        }
        back.setOnClickListener { finish() }
        top.addView(back)
        val head = TextView(this).apply {
            text = name
            setTextColor(Color.WHITE)
            textSize = 18f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            maxLines = 1
        }
        top.addView(head, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(top)

        // 海报 + 信息
        val infoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14), 0, 0)
        }
        val poster = ShapeableImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(104), dp(150))
            scaleType = ImageView.ScaleType.CENTER_CROP
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, dp(8f))
                .build()
            setBackgroundColor(Color.parseColor("#1A1A1E"))
        }
        poster.load(pic.ifEmpty { null }) { crossfade(true) }
        infoRow.addView(poster)

        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }
        info.addView(label(remarks, 13f, "#9A9AA0"))
        info.addView(label(listOfNotNull(year.ifEmpty { null }, area.ifEmpty { null }).joinToString(" · "), 12f, "#7C7C82"))
        info.addView(label(content.take(120) + if (content.length > 120) "…" else "", 12f, "#8A8A90"))
        infoRow.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(infoRow)

        // 选集
        root.addView(label("选集", 15f, "#FFFFFF").apply {
            setPadding(0, dp(20), 0, dp(8))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })

        gridBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(gridBox)

        tip = label("", 12f, "#888888").apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        }
        root.addView(tip)

        // 底部播放按钮
        playBtn = TextView(this).apply {
            text = "  播放第 1 集  "
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(26), dp(12), dp(26), dp(12))
            background = rounded(Color.parseColor("#3B7BFF"), dp(22f))
            visibility = View.GONE
            setOnClickListener {
                if (episodes.isNotEmpty()) openPlayer(0)
            }
        }
        val playWrap = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(22), 0, 0)
        }
        playWrap.addView(playBtn)
        root.addView(playWrap)

        setContentView(scroll)

        loadDetail()
    }

    private fun loadDetail() {
        tip.text = "加载中…"
        lifecycleScope.launch {
            try {
                val (vod, eps) = Wencai.detail(vid)
                episodes = eps
                tip.text = if (eps.isEmpty()) "这个源没有返回剧集" else ""
                if (eps.isNotEmpty()) {
                    playBtn.visibility = View.VISIBLE
                    playBtn.text = "  播放第 1 集（共 ${eps.size} 集）  "
                    buildEpisodes()
                    bindResume()
                }
                if (vod.content.isNotEmpty() && vod.content.length > 0) {
                    // 详情里简介可能更完整，不再覆盖已显示内容
                }
            } catch (e: Exception) {
                tip.text = "详情加载失败：${e.message}"
            }
        }
    }

    private fun buildEpisodes() {
        gridBox.removeAllViews()
        var row: LinearLayout? = null
        episodes.forEachIndexed { index, ep ->
            if (index % 4 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 0, 0, dp(8))
                }
                gridBox.addView(row)
            }
            val cell = TextView(this).apply {
                text = ep.title
                textSize = 12.5f
                maxLines = 1
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setPadding(dp(6), dp(10), dp(6), dp(10))
                background = rounded(Color.parseColor("#1C1C20"), dp(8f))
                setOnClickListener { openPlayer(index) }
            }
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            lp.rightMargin = dp(8)
            row?.addView(cell, lp)
        }
    }

    private fun bindResume() {
        val h = History.load(this, vid) ?: return
        if (h.pos <= 3000 || h.index >= episodes.size) return
        playBtn.text = "  继续观看 第 ${h.index + 1} 集 · ${fmt(h.pos)}  "
        playBtn.setOnClickListener {
            openPlayer(h.index.coerceIn(0, episodes.size - 1), h.pos)
        }
    }

    private fun fmt(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
        else String.format("%02d:%02d", m, s)
    }

    private fun openPlayer(index: Int, pos: Long = 0L) {
        val arr = JSONArray()
        episodes.forEach { e ->
            arr.put(JSONObject().apply {
                put("nid", e.nid)
                put("title", e.title)
            })
        }
        val i = Intent(this, PlayerActivity::class.java)
        i.putExtra("vid", vid)
        i.putExtra("title", intent.getStringExtra("name") ?: "")
        i.putExtra("pic", intent.getStringExtra("pic") ?: "")
        i.putExtra("eps", arr.toString())
        i.putExtra("index", index)
        if (pos > 0) i.putExtra("pos", pos)
        startActivity(i)
    }

    private fun label(text: String, size: Float, color: String): TextView =
        TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor(color))
            textSize = size
            includeFontPadding = false
        }

    private fun rounded(color: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dp(v: Float): Float = v * resources.displayMetrics.density
}
