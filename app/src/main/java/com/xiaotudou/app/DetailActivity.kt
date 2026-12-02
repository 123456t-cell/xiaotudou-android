package com.xiaotudou.app

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * 详情页：顶部内嵌播放器（就地播放、就地选集、右下角进全屏），下方标题 / 简介 / 选集网格。
 */
class DetailActivity : AppCompatActivity() {

    private var vid = ""
    private var name = ""
    private var pic = ""
    private lateinit var scroll: ScrollView
    private lateinit var episodes: List<Wencai.Ep>
    private lateinit var gridBox: LinearLayout
    private lateinit var tip: TextView
    private lateinit var epBadge: TextView

    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var playerBox: FrameLayout
    private lateinit var bigPlay: TextView
    private lateinit var pvPlay: TextView
    private lateinit var pvTime: TextView
    private lateinit var pvBar: LinearLayout
    private lateinit var pvFill: View
    private lateinit var pvFull: TextView

    private var tracks: List<Wencai.Track> = emptyList()
    private var trackIdx = 0
    private var playingIndex = -1
    private var seekOnce = 0L
    private var lastSaved = 0L
    private var locked = false
    private var lastOrientation = Configuration.ORIENTATION_UNDEFINED
    private lateinit var lockBtn: TextView

    private val accent = Color.parseColor("#0A84FF")
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    private val tick = object : Runnable {
        override fun run() {
            if (::player.isInitialized) {
                val d = player.duration.let { if (it > 0) it else 0L }
                val p = player.currentPosition.coerceAtLeast(0)
                pvTime.text = if (d > 0) "${fmt(p)} / ${fmt(d)}" else fmt(p)
                if (pvBar.width > 0) {
                    val pct = if (d > 0) (p.toFloat() / d).coerceIn(0f, 1f) else 0f
                    pvFill.layoutParams = LinearLayout.LayoutParams(
                        (pvBar.width * pct).toInt().coerceAtLeast(0),
                        (2 * resources.displayMetrics.density).toInt()
                    )
                }
                if (d > 0 && p - lastSaved > 8000) {
                    lastSaved = p
                    saveProgress()
                }
            }
            handler.postDelayed(this, 400)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        vid = intent.getStringExtra("vid") ?: ""
        name = intent.getStringExtra("name") ?: "未命名"
        pic = intent.getStringExtra("pic") ?: ""

        scroll = ScrollView(this).apply { setBackgroundColor(Color.BLACK) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        scroll.addView(root)

        // ---------------- 顶部内嵌播放器（竖屏 16:9，横屏铺满整屏）
        playerBox = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            setOnClickListener { if (::player.isInitialized && player.isPlaying) setOverlay(false) }
            // 切换方向时按新尺寸重算：竖屏 16:9，横屏直接占满全屏高度，画面不留黑边
            addOnLayoutChangeListener { v, left, _, right, _, _, _, _, _ ->
                val w = right - left
                if (w <= 0) return@addOnLayoutChangeListener
                val land = isLandscape()
                val want = if (land) {
                    window.decorView.height.takeIf { it > 0 }
                        ?: resources.displayMetrics.heightPixels
                } else (w * 9) / 16
                val lp = v.layoutParams as LinearLayout.LayoutParams
                if (lp.height != want) {
                    lp.height = want
                    v.layoutParams = lp
                }
            }
        }
        root.addView(playerBox, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (resources.displayMetrics.widthPixels * 9) / 16))

        playerView = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(Color.BLACK)
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        playerBox.addView(playerView)

        // 横屏时才出现的方向锁：点按锁定 / 解开
        lockBtn = TextView(this).apply {
            text = "🔓"
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            background = rounded(Color.argb(0x59, 0, 0, 0), dp(17f))
            layoutParams = FrameLayout.LayoutParams(dp(34), dp(34), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(8)
                rightMargin = dp(10)
            }
            visibility = View.GONE
            setOnClickListener { toggleLock() }
        }
        playerBox.addView(lockBtn)

        bigPlay = TextView(this).apply {
            text = "▶"
            setTextColor(Color.WHITE)
            textSize = 26f
            gravity = Gravity.CENTER
            background = rounded(Color.argb(0x55, 0, 0, 0), dp(28f))
            layoutParams = FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER)
            setOnClickListener {
                if (!::episodes.isInitialized || episodes.isEmpty()) return@setOnClickListener
                if (playingIndex >= 0 && ::player.isInitialized) {
                    player.play()
                    setOverlay(false)
                } else {
                    val h = History.load(this@DetailActivity, vid)
                    if (h != null && h.index < episodes.size) playAt(h.index, h.pos) else playAt(0, 0L)
                }
            }
        }
        playerBox.addView(bigPlay)

        epBadge = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 11.5f
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = rounded(Color.argb(0x66, 0, 0, 0), dp(6f))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(10); topMargin = dp(8) }
            visibility = View.GONE
        }
        playerBox.addView(epBadge)

        // 底部控制条
        val ctrl = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(8), 0)
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(
                Color.TRANSPARENT, Color.argb(150, 0, 0, 0)
            ))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40), Gravity.BOTTOM)
        }
        pvPlay = TextView(this).apply {
            text = "▶"
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(dp(4), 0, dp(10), 0)
            setOnClickListener {
                if (!::player.isInitialized) return@setOnClickListener
                if (player.isPlaying) player.pause() else player.play()
            }
        }
        ctrl.addView(pvPlay, LinearLayout.LayoutParams(dp(36), dp(36)))
        pvTime = TextView(this).apply {
            setTextColor(Color.argb(220, 255, 255, 255))
            textSize = 11.5f
            text = "00:00"
            setPadding(dp(2), 0, 0, 0)
        }
        ctrl.addView(pvTime, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        pvFull = TextView(this).apply {
            text = "⤢"
            setTextColor(Color.WHITE)
            textSize = 19f
            gravity = Gravity.CENTER
            setPadding(dp(10), 0, dp(6), 0)
            setOnClickListener { goFullscreen() }
        }
        ctrl.addView(pvFull, LinearLayout.LayoutParams(dp(42), dp(40)))
        playerBox.addView(ctrl)

        pvBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(2), Gravity.BOTTOM)
            setBackgroundColor(Color.argb(60, 255, 255, 255))
        }
        pvFill = View(this).apply {
            setBackgroundColor(accent)
            layoutParams = LinearLayout.LayoutParams(0, dp(2))
        }
        pvBar.addView(pvFill)
        playerBox.addView(pvBar)

        // ---------------- 信息区
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), 0)
        }
        root.addView(info)

        // 返回 + 标题
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(this).apply {
            text = "‹"
            setTextColor(Color.WHITE)
            textSize = 26f
            gravity = Gravity.CENTER
            setPadding(0, 0, dp(8), 0)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(32), dp(34)))
        top.addView(TextView(this).apply {
            text = name
            setTextColor(Color.WHITE)
            textSize = 18f
            maxLines = 1
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            includeFontPadding = false
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        info.addView(top)

        // 海报 + 简介
        val infoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        val poster = ShapeableImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(144))
            scaleType = ImageView.ScaleType.CENTER_CROP
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, dp(8f))
                .build()
            setBackgroundColor(Color.argb(20, 255, 255, 255))
            clipToOutline = true
        }
        Img.load(poster, pic)
        infoRow.addView(poster)

        val meta = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        meta.addView(label(intent.getStringExtra("remarks") ?: "", 13f, Color.argb(200, 255, 255, 255)))
        meta.addView(label(
            listOfNotNull(
                intent.getStringExtra("year")?.ifEmpty { null },
                intent.getStringExtra("area")?.ifEmpty { null }
            ).joinToString(" · "), 12f, Color.argb(130, 255, 255, 255)
        ))
        meta.addView(label((intent.getStringExtra("content") ?: "").take(120), 12f, Color.argb(150, 255, 255, 255)))
        infoRow.addView(meta, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        info.addView(infoRow)

        // 选集
        info.addView(label("选集", 15f, Color.WHITE).apply {
            setPadding(0, dp(18), 0, dp(8))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        gridBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(gridBox)

        tip = label("加载中…", 12f, Color.argb(130, 255, 255, 255)).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(30))
        }
        info.addView(tip)

        setContentView(scroll)

        lastOrientation = resources.configuration.orientation
        applyFit()

        buildPlayer()
        loadDetail()
    }

    private fun buildPlayer() {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(Wencai.USER_AGENT)
            .setDefaultRequestProperties(
                mapOf(
                    "Referer" to "https://www.sizhengxt.com/",
                    "Origin" to "https://www.sizhengxt.com"
                )
            )
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(20000)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .build()
        playerView.player = player

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                pvPlay.text = if (isPlaying) "❚❚" else "▶"
                bigPlay.visibility = if (isPlaying) View.GONE else View.VISIBLE
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && seekOnce > 0) {
                    player.seekTo(seekOnce)
                    seekOnce = 0
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (trackIdx + 1 < tracks.size) {
                    trackIdx += 1
                    startTrack()
                } else {
                    tip.text = "播放失败：${error.errorCodeName}"
                }
            }
        })

        handler.postDelayed(tick, 300)
    }
    private fun startTrack(autoPlay: Boolean = true) {
        if (trackIdx >= tracks.size) return
        val url = tracks[trackIdx].url
        val mime = when {
            url.contains(".mp4", true) -> MimeTypes.VIDEO_MP4
            url.contains(".mpd", true) -> MimeTypes.APPLICATION_MPD
            else -> MimeTypes.APPLICATION_M3U8
        }
        player.setMediaItem(
            MediaItem.Builder().setUri(url).setMimeType(mime).build()
        )
        player.prepare()
        // prepare 之后立刻 seek，避免先闪第 0 秒再跳，看着像重播
        if (seekOnce > 0) {
            player.seekTo(seekOnce)
            seekOnce = 0L
        }
        if (autoPlay) player.play()
    }

    private fun playAt(i: Int, startPos: Long, autoPlay: Boolean = true) {
        if (i < 0 || i >= episodes.size) return
        playingIndex = i
        tracks = emptyList()
        trackIdx = 0
        seekOnce = startPos
        lastSaved = 0L
        epBadge.text = "第 ${i + 1} 集"
        epBadge.visibility = View.VISIBLE
        tip.text = ""
        bigPlay.visibility = View.GONE
        highlightEpisodes()

        lifecycleScope.launch {
            try {
                tracks = Wencai.playTracks(episodes[i].nid, vid)
                if (tracks.isEmpty()) {
                    tip.text = "这一集没有播放地址"
                    return@launch
                }
                startTrack(autoPlay)
            } catch (e: Exception) {
                tip.text = "播放失败：${e.message}"
            }
        }
    }

    private fun setOverlay(show: Boolean) {
        bigPlay.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun goFullscreen() {
        val i = if (playingIndex >= 0) playingIndex else 0
        val pos = if (::player.isInitialized) player.currentPosition else 0L
        if (::player.isInitialized) player.pause()
        openPlayer(i, pos)
    }

    private fun loadDetail() {
        tip.text = "加载中…"
        lifecycleScope.launch {
            try {
                val (vod, eps) = Wencai.detail(vid)
                episodes = eps
                tip.text = if (eps.isEmpty()) "这个源没有返回剧集" else ""
                if (eps.isNotEmpty()) {
                    buildEpisodes()
                    bindResume()
                }
            } catch (e: Exception) {
                tip.text = "详情加载失败：${e.message}"
            }
        }
    }

    private fun bindResume() {
        val h = History.load(this, vid) ?: return
        if (h.index >= episodes.size) return
        val left = if (h.pos > 3000) "继续观看 第 ${h.index + 1} 集 · ${fmt(h.pos)}" else ""
        if (left.isNotEmpty()) {
            bigPlay.text = "▶"
            epBadge.text = left
            epBadge.visibility = View.VISIBLE
            highlightEpisodes(h.index)
        }
    }

    private fun buildEpisodes() {
        gridBox.removeAllViews()
        episodes.forEachIndexed { index, ep ->
            if (index % 4 == 0) {
                gridBox.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 0, 0, dp(8))
                })
            }
            val row = gridBox.getChildAt(gridBox.childCount - 1) as LinearLayout
            val cell = TextView(this).apply {
                text = ep.title
                textSize = 12.5f
                maxLines = 1
                gravity = Gravity.CENTER
                setPadding(dp(6), dp(10), dp(6), dp(10))
                tag = index
                setOnClickListener {
                    if (playingIndex == index) {
                        playerBox.post { scroll.smoothScrollTo(0, 0) }
                    } else {
                        playAt(index, 0L)
                    }
                }
            }
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            lp.rightMargin = dp(8)
            row.addView(cell, lp)
        }
        highlightEpisodes()
    }

    private var highlightAt = -1

    private fun highlightEpisodes(at: Int = highlightAt) {
        highlightAt = at
        for (r in 0 until gridBox.childCount) {
            val row = gridBox.getChildAt(r) as? LinearLayout ?: continue
            for (c in 0 until row.childCount) {
                val cell = row.getChildAt(c) as? TextView ?: continue
                val idx = (cell.tag as? Int) ?: -1
                val on = idx == at
                cell.setTextColor(Color.WHITE)
                cell.background = rounded(
                    if (on) Color.argb(220, 10, 132, 255) else Color.argb(24, 255, 255, 255),
                    dp(8f)
                )
            }
        }
    }

    private fun saveProgress() {
        if (vid.isEmpty() || !::episodes.isInitialized || episodes.isEmpty()) return
        if (playingIndex < 0 || playingIndex >= episodes.size) return
        if (!::player.isInitialized) return
        val p = player.currentPosition
        if (p < 3000) return
        val d = player.duration.let { if (it > 0) it else 0L }
        val ep = episodes[playingIndex].title
        if (History.load(this, vid) == null) {
            History.upsert(this, History.Entry(
                vid = vid, name = name, pic = pic, index = playingIndex,
                epTitle = ep, pos = p, dur = d, updated = System.currentTimeMillis()
            ))
        } else {
            History.update(this, vid, playingIndex, ep, p, d)
        }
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
        i.putExtra("title", name)
        i.putExtra("pic", pic)
        i.putExtra("eps", arr.toString())
        i.putExtra("index", index)
        if (pos > 0) i.putExtra("pos", pos)
        startActivity(i)
    }

    private fun label(text: String, size: Float, color: Int): TextView =
        TextView(this).apply {
            this.text = text
            setTextColor(color)
            textSize = size
            includeFontPadding = false
            setLineSpacing(0f, 1.2f)
        }

    private fun fmt(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    private fun rounded(color: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    // ------------------------------------------------ 横竖屏：铺满 / 锁定 / 平滑旋转

    private fun isLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun applyFit() {
        val land = isLandscape()
        if (::playerView.isInitialized) {
            playerView.resizeMode = if (land) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        if (::lockBtn.isInitialized) {
            lockBtn.visibility = if (land) View.VISIBLE else View.GONE
        }
        if (::playerBox.isInitialized) playerBox.requestLayout()
    }

    private fun toggleLock() {
        locked = !locked
        lockBtn.text = if (locked) "🔒" else "🔓"
        requestedOrientation = if (!locked) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR
        } else if (isLandscape()) {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        tip.text = if (locked) "已锁定当前方向，再点一次解开" else "已解锁，转动手机可切换"
        tip.visibility = View.VISIBLE
        handler.removeCallbacks(tickHideTip)
        handler.postDelayed(tickHideTip, 1800)
    }

    private val tickHideTip = Runnable { if (::tip.isInitialized) tip.visibility = View.GONE }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyFit()
        animateRotate(newConfig.orientation)
    }

    private fun animateRotate(now: Int) {
        val prev = lastOrientation
        lastOrientation = now
        if (prev == Configuration.ORIENTATION_UNDEFINED || prev == now) return
        if (!::scroll.isInitialized) return
        val from = if (now == Configuration.ORIENTATION_LANDSCAPE) -90f else 90f
        scroll.rotation = from
        scroll.scaleX = 0.9f
        scroll.scaleY = 0.9f
        scroll.animate().rotation(0f).scaleX(1f).scaleY(1f)
            .setDuration(240)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    override fun onPause() {
        super.onPause()
        saveProgress()
        handler.removeCallbacks(tick)
        if (::player.isInitialized) player.pause()
    }

    override fun onResume() {
        super.onResume()
        syncFromHistory()
        handler.removeCallbacks(tick)
        if (::player.isInitialized) handler.postDelayed(tick, 400)
    }

    /** 从全屏回到详情时，把内嵌播放器对齐到刚才看到的进度，别再从头开始。 */
    private fun syncFromHistory() {
        if (!::episodes.isInitialized || episodes.isEmpty()) return
        // 只在本页已经播过（即从全屏返回）时对齐，首次进详情仍交给「继续观看」角标
        if (playingIndex < 0) return
        val h = History.load(this, vid) ?: return
        if (h.index !in episodes.indices) return
        if (h.pos <= 0) return
        if (playingIndex == h.index && ::player.isInitialized && player.currentPosition > h.pos - 3000) return
        playAt(h.index, h.pos, autoPlay = false)
        playerView.postDelayed({
            if (::player.isInitialized && !player.isPlaying) setOverlay(true)
        }, 900)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }
}
