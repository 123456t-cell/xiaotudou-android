package com.xiaotudou.app

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.launch
import org.json.JSONArray

class PlayerActivity : AppCompatActivity() {

    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var tip: TextView
    private lateinit var epLabel: TextView

    private var vid = ""
    private var eps: List<Wencai.Ep> = emptyList()
    private var index = 0
    private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        vid = intent.getStringExtra("vid") ?: ""
        index = intent.getIntExtra("index", 0)
        eps = parseEps(intent.getStringExtra("eps"))

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        playerView = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(Color.BLACK)
            useController = true
            setShowNextButton(false)
            setShowPreviousButton(false)
            setControllerShowTimeoutMs(4000)
        }
        root.addView(playerView)

        // 左上返回
        val back = TextView(this).apply {
            text = "‹"
            setTextColor(Color.WHITE)
            textSize = 26f
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = rounded(Color.parseColor("#33000000"), dp(16f))
            layoutParams = FrameLayout.LayoutParams(dp(40), dp(40)).apply {
                leftMargin = dp(16); topMargin = dp(12)
            }
            setOnClickListener { finish() }
        }
        root.addView(back)

        // 底部一行：上一集 / 集数 / 下一集
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(14))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM)
        }
        val prev = pill("上一集") { if (index > 0) playAt(index - 1) }
        epLabel = TextView(this).apply {
            setTextColor(Color.parseColor("#DDDDDD"))
            textSize = 12f
            gravity = Gravity.CENTER
        }
        val next = pill("下一集") { if (index < eps.size - 1) playAt(index + 1) }

        bar.addView(prev)
        bar.addView(epLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(next)
        root.addView(bar)

        tip = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = rounded(Color.parseColor("#CC000000"), dp(10f))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER)
            visibility = View.GONE
        }
        root.addView(tip)

        setContentView(root)
        hideSystemBars()

        player = ExoPlayer.Builder(this).build()
        playerView.player = player

        if (eps.isEmpty()) {
            showTip("这一集没有播放数据")
            return
        }
        playAt(index.coerceIn(0, eps.size - 1))
    }

    private fun playAt(i: Int) {
        if (loading) return
        if (i < 0 || i >= eps.size) return
        loading = true
        index = i
        epLabel.text = "${eps[i].title}  ·  ${i + 1}/${eps.size}"
        showTip("解析中…")
        lifecycleScope.launch {
            try {
                val url = Wencai.play(eps[i].nid, vid)
                player.setMediaItem(MediaItem.fromUri(url))
                player.prepare()
                player.play()
                hideTip()
            } catch (e: Exception) {
                showTip("播放失败：${e.message}")
            } finally {
                loading = false
            }
        }
    }

    private fun parseEps(json: String?): List<Wencai.Ep> {
        if (json.isNullOrEmpty()) return emptyList()
        return try {
            val arr = JSONArray(json)
            val out = ArrayList<Wencai.Ep>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(Wencai.Ep(o.optString("nid"), o.optString("title")))
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun showTip(text: String) {
        runOnUiThread {
            tip.text = text
            tip.visibility = View.VISIBLE
        }
    }

    private fun hideTip() {
        runOnUiThread { tip.visibility = View.GONE }
    }

    private fun hideSystemBars() {
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }

    private fun pill(text: String, action: () -> Unit): TextView =
        TextView(this).apply {
            this.text = "  $text  "
            setTextColor(Color.WHITE)
            textSize = 12.5f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = rounded(Color.parseColor("#33FFFFFF"), dp(16f))
            setOnClickListener { action() }
        }

    override fun onPause() {
        super.onPause()
        if (::player.isInitialized) player.pause()
    }

    override fun onDestroy() {
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }

    private fun rounded(color: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dp(v: Float): Float = v * resources.displayMetrics.density
}
