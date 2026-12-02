package com.xiaotudou.app

import android.content.Intent
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.EditText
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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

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

    private lateinit var infoBox: LinearLayout
    private lateinit var fs: FrameLayout
    private lateinit var fsTitle: TextView
    private lateinit var fsCur: TextView
    private lateinit var fsRest: TextView
    private lateinit var fsFill: View
    private lateinit var fsPlay: TextView
    private lateinit var fsSpeed: TextView
    private lateinit var fsQuality: TextView
    private lateinit var fsSource: TextView
    private lateinit var fsCtrlBox: LinearLayout
    private lateinit var fsLock: FrameLayout
    private lateinit var lockIcon: LockIcon
    private lateinit var fsTop: LinearLayout
    private lateinit var netTip: TextView
    private lateinit var pvCtrl: LinearLayout
    private lateinit var danmaku: DanmakuView
    private lateinit var ghost: View
    private lateinit var hud: TextView
    private lateinit var fsBarWrap: FrameLayout
    private lateinit var fsTrack: View
    private lateinit var fsKnob: View
    private lateinit var dmPill: TextView
    private val prefs by lazy { getSharedPreferences("xiaotudou", Context.MODE_PRIVATE) }
    private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private var dmSeq = 0
    private var dmOn = true

    private enum class Mode { NONE, SEEK, BRIGHT, VOLUME }
    private var mode = Mode.NONE
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var longPress = false
    private var baseSeek = 0L
    private var seekTarget = 0L
    private var baseBright = 0.5f
    private var baseVol = 0
    private var maxVol = 15
    private var lastTapUp = 0L
    private var tapRun: Runnable? = null
    private var baseSpeed = 1f
    private var netPaused = false
    private var netRetry: Runnable? = null

    private var tracks: List<Wencai.Track> = emptyList()
    private var trackIdx = 0
    private var playingIndex = -1
    private var seekOnce = 0L
    private var lastSaved = 0L
    private var locked = false
    private var lastOrientation = Configuration.ORIENTATION_UNDEFINED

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
                if (isLandscape()) updateFsBar()
                if (::danmaku.isInitialized) {
                    danmaku.playing = player.isPlaying
                    danmaku.setPosition(p)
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
            setOnClickListener {
                if (isLandscape()) {
                    val show = if (::fsCtrlBox.isInitialized) fsCtrlBox.visibility != View.VISIBLE else false
                    fsChrome(show)
                } else if (::player.isInitialized && player.isPlaying) setOverlay(false)
            }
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

        danmaku = DanmakuView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            dmEnabled = prefs.getBoolean("dm.on", true)
            textSizeSp = prefs.getFloat("dm.size", 15f)
            alphaPct = prefs.getFloat("dm.alpha", 0.92f)
            areaPct = prefs.getFloat("dm.area", 0.52f)
            laneGap = prefs.getFloat("dm.gap", 1.55f)
            densityPct = prefs.getFloat("dm.density", 1f)
        }
        playerBox.addView(danmaku)
        dmOn = danmaku.dmEnabled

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

        ghost = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(Color.TRANSPARENT)
        }
        playerBox.addView(ghost)

        hud = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(9), dp(18), dp(9))
            background = rounded(Color.argb(0xD0, 0, 0, 0), dp(10f))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER).apply { topMargin = dp(60) }
            visibility = View.GONE
        }
        playerBox.addView(hud)
        bigPlay.bringToFront()

        // 底部控制条
        pvCtrl = LinearLayout(this).apply {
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
        pvCtrl.addView(pvPlay, LinearLayout.LayoutParams(dp(36), dp(36)))
        pvTime = TextView(this).apply {
            setTextColor(Color.argb(220, 255, 255, 255))
            textSize = 11.5f
            text = "00:00"
            setPadding(dp(2), 0, 0, 0)
        }
        pvCtrl.addView(pvTime, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        pvFull = TextView(this).apply {
            text = "⤢"
            setTextColor(Color.WHITE)
            textSize = 19f
            gravity = Gravity.CENTER
            setPadding(dp(10), 0, dp(6), 0)
            setOnClickListener { goFullscreen() }
        }
        pvCtrl.addView(pvFull, LinearLayout.LayoutParams(dp(42), dp(40)))
        playerBox.addView(pvCtrl)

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

        // ---------------- 横屏全屏层：就地放大同一个播放器，不重播、不开第二个播放页
        fs = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            visibility = View.GONE
        }
        playerBox.addView(fs)
        fs.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(
                Color.argb(130, 0, 0, 0), Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(190, 0, 0, 0)))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        })

        fsTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(12), dp(8))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        }
        fsTop.addView(fsIcon("‹") { exitFull() }, LinearLayout.LayoutParams(dp(34), dp(34)))
        fsTitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(8), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        fsTop.addView(fsTitle)
        dmPill = fsPill("弹") { toggleDm() }
        fsTop.addView(dmPill)
        fsTop.addView(space(dp(6)))
        fsTop.addView(fsPill("弹幕") { dmSettings() })
        fsTop.setOnTouchListener { _, _ ->
            handler.removeCallbacks(autoHideFs)
            if (::player.isInitialized && player.isPlaying) handler.postDelayed(autoHideFs, 3000)
            false
        }
        fs.addView(fsTop)
        dmPill.text = if (dmOn) "弹" else "弹幕关"

        // 左中锁：和 iOS 一样，锁上后只留这一个按钮，点一下解锁
        fsLock = FrameLayout(this).apply {
            background = rounded(Color.argb(0x38, 255, 255, 255), dp(9f))
            layoutParams = FrameLayout.LayoutParams(dp(42), dp(28)).apply {
                leftMargin = dp(14)
                gravity = Gravity.CENTER_VERTICAL
            }
            setOnClickListener { toggleFsLock() }
        }
        lockIcon = LockIcon(this).apply {
            opened = true
            layoutParams = FrameLayout.LayoutParams(dp(15), dp(18), Gravity.CENTER)
        }
        fsLock.addView(lockIcon)
        fs.addView(fsLock)

        fsCtrlBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(6), dp(14), dp(10))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        }

        val fsRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fsCur = fsTime("00:00")
        fsRest = fsTime("-00:00")
        fsBarWrap = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(26), 1f)
            setPadding(dp(8), 0, dp(8), 0)
        }
        fsTrack = View(this).apply {
            background = rounded(Color.argb(0x3D, 255, 255, 255), dp(2f))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(4), Gravity.CENTER_VERTICAL)
        }
        fsBarWrap.addView(fsTrack)
        fsFill = View(this).apply {
            background = rounded(Color.WHITE, dp(2f))
            layoutParams = FrameLayout.LayoutParams(0, dp(4), Gravity.CENTER_VERTICAL)
        }
        fsBarWrap.addView(fsFill)
        fsKnob = View(this).apply {
            background = rounded(Color.WHITE, dp(7f))
            layoutParams = FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER_VERTICAL)
        }
        fsBarWrap.addView(fsKnob)
        fsBarWrap.setOnTouchListener { v, e ->
            if (e.action == MotionEvent.ACTION_DOWN || e.action == MotionEvent.ACTION_MOVE) {
                val usable = (v.width - v.paddingLeft - v.paddingRight).coerceAtLeast(1)
                val pct = ((e.x - v.paddingLeft) / usable.toFloat()).coerceIn(0f, 1f)
                val d = if (::player.isInitialized) player.duration else 0L
                if (d > 0) {
                    player.seekTo((d * pct).toLong())
                    drawFsProgress(pct)
                    fsCur.text = fmt((d * pct).toLong())
                    fsRest.text = "-" + fmt((d - (d * pct).toLong()).coerceAtLeast(0))
                }
            }
            true
        }
        fsRow1.addView(fsCur)
        fsRow1.addView(fsBarWrap)
        fsRow1.addView(fsRest)
        fsCtrlBox.addView(fsRow1)

        val fsRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        fsPlay = TextView(this).apply {
            text = "❚❚"
            setTextColor(Color.WHITE)
            textSize = 17f
            gravity = Gravity.CENTER
            setOnClickListener {
                if (!::player.isInitialized) return@setOnClickListener
                if (player.isPlaying) player.pause() else player.play()
            }
        }
        fsRow2.addView(fsPlay, LinearLayout.LayoutParams(dp(36), dp(36)))
        fsRow2.addView(space(dp(10)))
        fsRow2.addView(fsPill("上一集") { if (playingIndex > 0) playAt(playingIndex - 1, 0L) })
        fsRow2.addView(space(dp(6)))
        fsRow2.addView(fsPill("下一集") { if (playingIndex >= 0 && playingIndex < episodes.size - 1) playAt(playingIndex + 1, 0L) })
        fsRow2.addView(space(dp(6)))
        fsSource = fsPill("源") { fsSourceSheet() }
        fsRow2.addView(fsSource)
        // 右侧一组：倍速 → 画质 → 选集 → 横竖屏
        fsRow2.addView(View(this), LinearLayout.LayoutParams(0, dp(1), 1f))
        fsSpeed = fsPill("倍速 1.0×") { fsSpeedSheet() }
        fsRow2.addView(fsSpeed)
        fsRow2.addView(space(dp(6)))
        fsQuality = fsPill("1080P") { fsQualitySheet() }
        fsRow2.addView(fsQuality)
        fsRow2.addView(space(dp(6)))
        fsRow2.addView(fsPill("选集") { fsEpisodeSheet() })
        fsRow2.addView(space(dp(6)))
        fsRow2.addView(fsPill("竖屏") { exitFull() })
        fsCtrlBox.addView(fsRow2)
        fsCtrlBox.setOnTouchListener { _, _ ->
            handler.removeCallbacks(autoHideFs)
            if (::player.isInitialized && player.isPlaying) handler.postDelayed(autoHideFs, 3000)
            false
        }
        fs.addView(fsCtrlBox)

        netTip = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = rounded(Color.argb(0xD0, 0, 0, 0), dp(10f))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            visibility = View.GONE
            setOnClickListener { hideNetTip() }
        }
        fs.addView(netTip)

        // ---------------- 信息区
        infoBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), 0)
        }
        root.addView(infoBox)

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
        infoBox.addView(top)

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
        infoBox.addView(infoRow)

        // 选集
        infoBox.addView(label("选集", 15f, Color.WHITE).apply {
            setPadding(0, dp(18), 0, dp(8))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        gridBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        infoBox.addView(gridBox)

        tip = label("加载中…", 12f, Color.argb(130, 255, 255, 255)).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(30))
        }
        infoBox.addView(tip)

        setContentView(scroll)

        setupGesture()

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
                if (::fsPlay.isInitialized) fsPlay.text = if (isPlaying) "❚❚" else "▶"
                bigPlay.visibility = if (isPlaying || isLandscape()) View.GONE else View.VISIBLE
                // 播放期间常亮，暂停 2 秒后放开（暂停久了也别一直亮着）
                handler.removeCallbacks(screenOnOff)
                if (isPlaying) keepScreenOn(true) else handler.postDelayed(screenOnOff, 2000)
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    if (seekOnce > 0) {
                        player.seekTo(seekOnce)
                        seekOnce = 0
                    }
                    bufferingSince = 0L
                    if (netPaused) {
                        netPaused = false
                        hideNetTip()
                        player.play()
                    }
                }
                if (state == Player.STATE_BUFFERING) {
                    if (bufferingSince == 0L) bufferingSince = System.currentTimeMillis()
                    handler.removeCallbacks(bufferingWatch)
                    handler.postDelayed(bufferingWatch, 1200)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (isNetworkError(error)) {
                    // 断网/网络抖动：先暂停，明确告诉用户是网络问题，别以为软件坏了
                    if (::player.isInitialized) player.pause()
                    netPaused = true
                    showNetTip("网络波动，播放已暂停\n网络恢复后自动继续")
                    scheduleNetRetry()
                    return
                }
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

    private var bufferingSince = 0L

    private fun keepScreenOn(on: Boolean) {
        if (on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private val screenOnOff = Runnable { keepScreenOn(false) }

    private val bufferingWatch = Runnable {
        if (!::player.isInitialized) return@Runnable
        if (player.playbackState == Player.STATE_BUFFERING && bufferingSince > 0L &&
            System.currentTimeMillis() - bufferingSince > 4000L) {
            showNetTip("网络波动，正在缓冲…")
        }
    }

    private fun isNetworkError(e: PlaybackException): Boolean {
        val codes = intArrayOf(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
        return e.errorCode in codes
    }
    private fun startTrack(autoPlay: Boolean = true) {
        if (trackIdx >= tracks.size) return
        val url = tracks[trackIdx].url
        if (::fsQuality.isInitialized) fsQuality.text = qualityText(trackIdx)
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
        if (::danmaku.isInitialized) danmaku.items = emptyList()
        loadDanmaku()

        lifecycleScope.launch {
            try {
                tracks = Source.playTracks(episodes[i].nid, vid)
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
        // 就地转横屏，同一个播放器继续播，不再开第二个播放页
        enterFull()
    }

    private fun loadDetail() {
        tip.text = "加载中…"
        lifecycleScope.launch {
            try {
                val (vod, eps) = Source.detail(vid)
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

    // ------------------------------------------------ 横竖屏：就地全屏 / 锁定 / 平滑旋转

    private fun isLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** 竖屏 16:9 内嵌 + 详情列表；横屏就地铺满 + 全屏控件。同一个播放器实例，不重播、不开第二个页。 */
    private fun applyFit() {
        val land = isLandscape()
        if (::playerView.isInitialized) {
            playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        if (::fs.isInitialized) fs.visibility = if (land) View.VISIBLE else View.GONE
        if (::pvCtrl.isInitialized) pvCtrl.visibility = if (land) View.GONE else View.VISIBLE
        if (::pvBar.isInitialized) pvBar.visibility = if (land) View.GONE else View.VISIBLE
        if (::infoBox.isInitialized) infoBox.visibility = if (land) View.GONE else View.VISIBLE
        if (land) {
            if (::episodes.isInitialized) updateFsTexts()
            hideBigPlay()
            hideSystemBars()
            fsChrome(true)
        } else {
            if (::episodes.isInitialized) updateFsTexts()
            exitSystemBars()
            if (locked) { locked = false }
            if (::lockIcon.isInitialized) lockIcon.opened = true
            if (::fsLock.isInitialized) {
                fsLock.alpha = 1f
                fsLock.background = rounded(Color.argb(0x38, 255, 255, 255), dp(9f))
            }
            if (::fsCtrlBox.isInitialized) { fsCtrlBox.visibility = View.VISIBLE; fsCtrlBox.alpha = 1f }
            if (::fsTop.isInitialized) fsTop.visibility = View.VISIBLE
        }
        if (::playerBox.isInitialized) playerBox.requestLayout()
        handler.postDelayed({ if (::playerBox.isInitialized) playerBox.requestLayout() }, 240)
        if (::player.isInitialized) updateFsBar()
    }

    private val autoHideFs = Runnable { if (!locked) fsChrome(false) }

    /** 横屏顶栏 + 底部进度条整体淡入淡出，避免挡画面 */
    private fun fsChrome(show: Boolean) {
        val targets = ArrayList<View>()
        if (::fsCtrlBox.isInitialized) targets.add(fsCtrlBox)
        if (::fsTop.isInitialized && !locked) targets.add(fsTop)
        if (::fsLock.isInitialized && !locked) targets.add(fsLock)
        for (v in targets) {
            v.animate().cancel()
            if (show) {
                v.visibility = View.VISIBLE
                v.alpha = 0f
                v.animate().alpha(1f).setDuration(200).start()
            } else if (v.alpha > 0f || v.visibility == View.VISIBLE) {
                v.animate().alpha(0f).setDuration(300).withEndAction {
                    if (v.alpha <= 0f) v.visibility = View.GONE
                }.start()
            }
        }
        handler.removeCallbacks(autoHideFs)
        if (show && ::player.isInitialized && player.isPlaying && (panelDialog?.isShowing != true)) {
            handler.postDelayed(autoHideFs, 3000)
        }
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

    private fun exitSystemBars() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
    }

    override fun onBackPressed() {
        if (isLandscape()) {
            exitFull()
            return
        }
        super.onBackPressed()
    }

    private fun hideBigPlay() {
        if (::bigPlay.isInitialized) bigPlay.visibility = View.GONE
    }

    /** ⤢ / 转手机都走这里：把详情页就地转成横屏全屏，播放器不重建 */
    private fun enterFull() {
        resetLockUi()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    }

    /** 横屏 ‹ 或返回键：回到详情页，播放继续 */
    private fun exitFull() {
        resetLockUi()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    private fun resetLockUi() {
        locked = false
        handler.removeCallbacks(fadeLockRun)
        if (::lockIcon.isInitialized) lockIcon.opened = true
        if (::fsLock.isInitialized) {
            fsLock.visibility = View.VISIBLE
            fsLock.alpha = 1f
            fsLock.background = rounded(Color.argb(0x38, 255, 255, 255), dp(9f))
        }
        if (::fsCtrlBox.isInitialized) {
            fsCtrlBox.visibility = View.VISIBLE
            fsCtrlBox.alpha = 1f
        }
        if (::fsTop.isInitialized) {
            fsTop.visibility = View.VISIBLE
            fsTop.alpha = 1f
        }
    }

    /** 和 iOS 一样的锁：锁上只留锁按钮，其它控件全部隐藏 */
    private fun toggleFsLock() {
        locked = !locked
        lockIcon.opened = !locked
        fsLock.background = rounded(
            if (locked) Color.argb(0xB0, 10, 132, 255) else Color.argb(0x38, 255, 255, 255),
            dp(9f)
        )
        fsCtrlBox.visibility = if (locked) View.GONE else View.VISIBLE
        if (::fsTop.isInitialized) fsTop.visibility = if (locked) View.GONE else View.VISIBLE
        if (::bigPlay.isInitialized) bigPlay.visibility = View.GONE
        // 控件隐藏 2.5 秒后锁按钮也淡出到半透明，点屏幕任意处恢复
        handler.removeCallbacks(fadeLockRun)
        if (locked) {
            fsLock.visibility = View.VISIBLE
            fsLock.alpha = 1f
            handler.postDelayed(fadeLockRun, 2500)
        } else {
            fsLock.visibility = View.VISIBLE
            fsLock.alpha = 1f
            fsCtrlBox.alpha = 1f
            if (::fsTop.isInitialized) fsTop.alpha = 1f
        }
    }

    private val fadeLockRun = Runnable { if (locked && ::fsLock.isInitialized) fsLock.alpha = 0f }

    private fun updateFsTexts() {
        if (!::fsTitle.isInitialized) return
        val ep = if (::episodes.isInitialized && playingIndex in episodes.indices) episodes[playingIndex] else null
        fsTitle.text = if (ep != null) "$name · ${ep.title}" else name
        if (::fsQuality.isInitialized && tracks.isNotEmpty()) {
            fsQuality.text = qualityText(trackIdx.coerceIn(0, tracks.size - 1))
        }
    }

    private fun qualityText(i: Int): String {
        val q = if (i in tracks.indices) tracks[i].quality else 1080
        return when {
            q >= 2160 -> "4K"
            q >= 1080 -> "1080P"
            q >= 720 -> "720P"
            q >= 480 -> "480P"
            q >= 360 -> "360P"
            else -> "${q}P"
        }
    }

    private fun updateFsBar() {
        if (!::fsCur.isInitialized || !::player.isInitialized) return
        val d = player.duration.let { if (it > 0) it else 0L }
        val p = player.currentPosition.coerceAtLeast(0)
        fsCur.text = fmt(p)
        fsRest.text = if (d > 0) "-" + fmt((d - p).coerceAtLeast(0)) else "-00:00"
        val pct = if (d > 0) (p.toFloat() / d).coerceIn(0f, 1f) else 0f
        drawFsProgress(pct)
        if (::fsPlay.isInitialized) fsPlay.text = if (player.isPlaying) "❚❚" else "▶"
        if (::pvPlay.isInitialized) pvPlay.text = if (player.isPlaying) "❚❚" else "▶"
    }

    private fun drawFsProgress(pct: Float) {
        if (!::fsBarWrap.isInitialized || !::fsFill.isInitialized) return
        val w = (fsBarWrap.width - fsBarWrap.paddingLeft - fsBarWrap.paddingRight).coerceAtLeast(0)
        if (w <= 0) return
        val fw = (w * pct).toInt().coerceIn(0, w)
        fsFill.layoutParams = FrameLayout.LayoutParams(fw, dp(4), Gravity.CENTER_VERTICAL)
        if (::fsKnob.isInitialized) {
            fsKnob.layoutParams = FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER_VERTICAL).apply {
                leftMargin = (fw - dp(7)).coerceAtLeast(0)
            }
        }
    }

    // ---- 横屏小控件

    private fun fsPill(text: String, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 12f
        gravity = Gravity.CENTER
        setPadding(dp(11), dp(6), dp(11), dp(6))
        background = rounded(Color.argb(0x33, 255, 255, 255), dp(15f))
        setOnClickListener { onClick() }
    }

    private fun fsIcon(text: String, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 20f
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    private fun fsTime(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.argb(0xDD, 255, 255, 255))
        textSize = 11.5f
        setPadding(dp(4), 0, dp(4), 0)
    }

    private fun space(w: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(w, 1)
    }

    // ---- 横屏面板：选集 / 倍速 / 画质

    private fun fsEpisodeSheet() {
        if (!::episodes.isInitialized || episodes.isEmpty()) return
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
            setBackgroundColor(Color.argb(0xF2, 0x11, 0x11, 0x11))
        }
        panel.addView(label("选集", 15f, Color.WHITE).apply {
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, dp(10))
        })
        val per = 5
        var i = 0
        while (i < episodes.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in 0 until per) {
                val idx = i + j
                if (idx >= episodes.size) {
                    row.addView(View(this), LinearLayout.LayoutParams(0, dp(1), 1f))
                    continue
                }
                row.addView(TextView(this).apply {
                    text = "${idx + 1}"
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    textSize = 12.5f
                    background = rounded(
                        if (idx == playingIndex) Color.argb(220, 10, 132, 255)
                        else Color.argb(26, 255, 255, 255), dp(7f))
                    setOnClickListener {
                        dismissDialog(it)
                        playAt(idx, 0L)
                    }
                }, LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                })
            }
            panel.addView(row)
            i += per
        }
        showPanel(panel)
    }

    private fun dismissDialog(v: View) {
        panelDialog?.dismiss()
        panelDialog = null
    }

    private fun fsSpeedSheet() {
        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val labels = speeds.map { if (it == 1f) "1.0×（正常）" else "${it}×" }
        showList("播放速度", labels) { i ->
            applySpeed(speeds[i])
            if (::fsSpeed.isInitialized) fsSpeed.text = "倍速 ${if (speeds[i] == 1f) "1.0" else speeds[i].toString()}×"
        }
    }

    private fun fsSourceSheet() {
        val names = Source.lines(vid)
        if (names.isEmpty()) return
        val labels = names.mapIndexed { i, n -> if (Source.linePick == i) "$n   ✓" else n }
        showList("播放源 · ${Source.name()}", listOf("自动（推荐）") + labels) { i ->
            Source.linePick = i - 1
            if (::fsSource.isInitialized) {
                fsSource.text = if (i == 0) "源" else "源·" + names[i - 1].take(3)
            }
            val pos = if (::player.isInitialized) player.currentPosition else 0L
            playAt(playingIndex, pos, true)
        }
    }

    private fun fsQualitySheet() {
        if (tracks.isEmpty()) return
        showList("画质", tracks.map { qualityText(tracks.indexOf(it)) }) { i ->
            if (i != trackIdx) {
                val pos = if (::player.isInitialized) player.currentPosition else 0L
                trackIdx = i
                seekOnce = pos
                startTrack(true)
            }
            if (::fsQuality.isInitialized) fsQuality.text = qualityText(i)
        }
    }

    private fun showList(title: String, items: List<String>, onPick: (Int) -> Unit) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
            setBackgroundColor(Color.argb(0xF2, 0x11, 0x11, 0x11))
        }
        panel.addView(label(title, 15f, Color.WHITE).apply {
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        })
        items.forEachIndexed { i, s ->
            panel.addView(TextView(this).apply {
                text = s
                setTextColor(Color.WHITE)
                textSize = 13f
                setPadding(dp(4), dp(10), dp(4), dp(10))
                setOnClickListener {
                    dismissDialog(it)
                    onPick(i)
                }
            })
        }
        showPanel(panel)
    }

    private var panelDialog: android.app.Dialog? = null

    private fun showPanel(panel: LinearLayout) {
        panelDialog?.dismiss()
        val dm = resources.displayMetrics
        val w = (dm.widthPixels * 0.62f).toInt()
        val maxH = (dm.heightPixels * 0.72f).toInt()
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = panel.measuredHeight.coerceAtMost(maxH)
        val sv = ScrollView(this).apply {
            addView(panel, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            isFillViewport = true
            setBackgroundColor(Color.argb(0xF2, 0x11, 0x11, 0x11))
        }
        val d = android.app.Dialog(this)
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(sv, android.view.ViewGroup.LayoutParams(w, h))
        d.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        d.window?.setGravity(Gravity.CENTER)
        d.setOnDismissListener { panelDialog = null }
        panelDialog = d
        d.show()
    }

    // ---- 手势：左右滑进度 / 左半屏亮度 右半屏音量 / 长按 2 倍 / 双击暂停

    private val longPressRun = Runnable {
        if (!::player.isInitialized) return@Runnable
        longPress = true
        baseSpeed = player.playbackParameters.speed.let { if (it > 0f) it else 1f }
        applySpeed(baseSpeed * 2f)
        showHud("2× 快进中")
    }

    private fun setupGesture() {
        ghost.setOnTouchListener { _, e ->
            // 锁定后手势全部失效，只允许点一下把锁按钮点亮
            if (locked) {
                if (e.actionMasked == MotionEvent.ACTION_DOWN && ::fsLock.isInitialized) {
                    handler.removeCallbacks(fadeLockRun)
                    fsLock.visibility = View.VISIBLE
                    fsLock.alpha = 1f
                    handler.postDelayed(fadeLockRun, 2500)
                }
                return@setOnTouchListener true
            }
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x
                    downY = e.y
                    moved = false
                    longPress = false
                    mode = Mode.NONE
                    baseSeek = if (::player.isInitialized) player.currentPosition else 0L
                    baseVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    maxVol = max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
                    baseBright = window.attributes.screenBrightness.let { if (it < 0f) 0.5f else it }
                    handler.removeCallbacks(longPressRun)
                    handler.postDelayed(longPressRun, 550)
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    // 已经长按进 2× 后，滑动不再调亮度/音量/进度
                    if (longPress) return@setOnTouchListener true
                    // 长按 2× 期间不响应任何滑动
                    if (longPress) return@setOnTouchListener true
                    val dx = e.x - downX
                    val dy = e.y - downY
                    if (!moved && isLandscape() && (abs(dx) > dp(9f) || abs(dy) > dp(9f))) {
                        moved = true
                        handler.removeCallbacks(longPressRun)
                        mode = when {
                            abs(dx) > abs(dy) -> Mode.SEEK
                            downX < playerBox.width / 2f -> Mode.BRIGHT
                            else -> Mode.VOLUME
                        }
                        baseSeek = if (::player.isInitialized) player.currentPosition else 0L
                    }
                    if (moved) {
                        when (mode) {
                            Mode.SEEK -> {
                                val d = if (::player.isInitialized) player.duration else 0L
                                if (d > 0) {
                                    val delta = (dx / max(1f, playerBox.width.toFloat())) * d * 1.6f
                                    seekTarget = (baseSeek + delta.toLong()).coerceIn(0L, d)
                                    showHud("${fmt(seekTarget)} / ${fmt(d)}")
                                    drawFsProgress((seekTarget.toFloat() / d).coerceIn(0f, 1f))
                                    if (::fsCur.isInitialized) {
                                        fsCur.text = fmt(seekTarget)
                                        fsRest.text = "-" + fmt(d - seekTarget)
                                    }
                                }
                            }
                            Mode.BRIGHT -> {
                                val v = (baseBright - dy / max(1f, playerBox.height.toFloat()) * 1.4f)
                                    .coerceIn(0.02f, 1f)
                                val lp = window.attributes
                                lp.screenBrightness = v
                                window.attributes = lp
                                showHud("亮度 ${(v * 100).roundToInt()}%")
                            }
                            Mode.VOLUME -> {
                                val v = (baseVol - dy / max(1f, playerBox.height.toFloat()) * maxVol * 1.2f).roundToInt()
                                val target = v.coerceIn(0, maxVol)
                                if (target != audio.getStreamVolume(AudioManager.STREAM_MUSIC)) {
                                    try {
                                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                                    } catch (ignored: Exception) {
                                    }
                                }
                                showHud("音量 $target / $maxVol")
                            }
                            Mode.NONE -> {}
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPressRun)
                    if (longPress) {
                        longPress = false
                        applySpeed(baseSpeed)
                        hideHud()
                    } else if (!moved) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapUp < 260) {
                            lastTapUp = 0L
                            tapRun?.let { handler.removeCallbacks(it) }
                            tapRun = null
                            if (::player.isInitialized) {
                                if (player.isPlaying) player.pause() else player.play()
                            }
                        } else {
                            lastTapUp = now
                            var r: Runnable? = null
                            r = Runnable {
                                if (tapRun === r) {
                                    tapRun = null
                                    tapChrome()
                                }
                            }
                            tapRun = r
                            handler.postDelayed(r, 250)
                        }
                    } else {
                        if (mode == Mode.SEEK && ::player.isInitialized) {
                            player.seekTo(seekTarget)
                            danmaku.setPosition(seekTarget)
                        }
                        mode = Mode.NONE
                        hideHud()
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRun)
                    mode = Mode.NONE
                    hideHud()
                    true
                }

                else -> false
            }
        }
    }

    /** 单击：横屏收起/展开控件，竖屏和以前一样只把大播放键收掉 */
    private fun tapChrome() {
        if (!isLandscape()) {
            if (::player.isInitialized && player.isPlaying) setOverlay(false)
            return
        }
        if (!::fsCtrlBox.isInitialized) return
        val show = fsCtrlBox.visibility != View.VISIBLE || fsCtrlBox.alpha < 0.5f
        fsChrome(show)
    }

    private fun showHud(text: String) {
        if (!::hud.isInitialized) return
        hud.text = text
        hud.visibility = View.VISIBLE
        handler.removeCallbacks(hideHudRun)
        handler.postDelayed(hideHudRun, 1400)
    }

    private val hideHudRun = Runnable { if (::hud.isInitialized) hud.visibility = View.GONE }

    private fun hideHud() {
        if (::hud.isInitialized) hud.visibility = View.GONE
    }

    /** 统一处理倍速：播放器 + 弹幕流速一起变 */
    private fun applySpeed(mult: Float) {
        if (!::player.isInitialized) return
        val m = if (mult <= 0f) 1f else mult
        player.setPlaybackSpeed(m)
        if (::danmaku.isInitialized) danmaku.speedScale = m
    }

    // ---- 弹幕：按集自动匹配 + 手动搜

    private fun toggleDm() {
        dmOn = !dmOn
        danmaku.dmEnabled = dmOn
        prefs.edit().putBoolean("dm.on", dmOn).apply()
        if (::dmPill.isInitialized) dmPill.text = if (dmOn) "弹" else "弹幕关"
        if (dmOn) {
            if (!::danmaku.isInitialized || danmaku.items.isEmpty()) loadDanmaku()
        } else {
            danmaku.items = emptyList()
            showHud("弹幕已关")
        }
    }

    private fun loadDanmaku() {
        if (!::episodes.isInitialized || episodes.isEmpty() || playingIndex < 0) return
        if (!dmOn) return
        val seq = ++dmSeq
        danmaku.items = emptyList()
        val epNo = playingIndex + 1
        val fixed = prefs.getInt("dm.ep_${vid}_$epNo", 0)
        lifecycleScope.launch {
            try {
                val list = if (fixed > 0) {
                    DanmakuClient.comments(this@DetailActivity, fixed)
                } else {
                    DanmakuClient.autoLoad(this@DetailActivity, name, epNo)
                }
                if (seq != dmSeq) return@launch
                danmaku.items = list
                if (list.isEmpty()) showHud("本集没匹配到弹幕，点「弹幕搜」手动搜")
                else showHud("弹幕 ${list.size} 条")
            } catch (e: Exception) {
                if (seq == dmSeq) showHud("弹幕加载失败，点「弹幕搜」手动搜")
            }
        }
    }

    private fun dmSettings() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
            setBackgroundColor(Color.argb(0xF2, 0x11, 0x11, 0x11))
        }
        panel.addView(label("弹幕设置", 15f, Color.WHITE).apply {
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, dp(6))
        })
        panel.addView(dmSlider("字号", 12f, 26f, danmaku.textSizeSp, "sp") { v ->
            danmaku.textSizeSp = v
            prefs.edit().putFloat("dm.size", v).apply()
        })
        panel.addView(dmSlider("透明度", 30f, 100f, danmaku.alphaPct * 100f, "%") { v ->
            danmaku.alphaPct = v / 100f
            prefs.edit().putFloat("dm.alpha", v / 100f).apply()
        })
        panel.addView(dmSlider("显示区域", 20f, 90f, danmaku.areaPct * 100f, "%") { v ->
            danmaku.areaPct = v / 100f
            prefs.edit().putFloat("dm.area", v / 100f).apply()
        })
        panel.addView(dmSlider("行距", 1.2f, 2.6f, danmaku.laneGap, "x") { v ->
            danmaku.laneGap = v
            prefs.edit().putFloat("dm.gap", v).apply()
        })
        panel.addView(dmSlider("密度", 30f, 100f, danmaku.densityPct * 100f, "%") { v ->
            danmaku.densityPct = v / 100f
            prefs.edit().putFloat("dm.density", v / 100f).apply()
        })
        panel.addView(View(this).apply {
            setBackgroundColor(Color.argb(0x1F, 255, 255, 255))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply { setMargins(0, dp(12), 0, dp(4)) }
        })
        panel.addView(label("搜弹幕", 13f, Color.WHITE).apply {
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(8))
        })
        val input = EditText(this).apply {
            setText(name)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.argb(0x80, 255, 255, 255))
            textSize = 13f
            setSingleLine(true)
            setBackgroundColor(Color.argb(0x22, 255, 255, 255))
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        panel.addView(input, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val go = TextView(this).apply {
            text = "搜索"
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            textSize = 13f
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(Color.argb(220, 10, 132, 255), dp(8f))
            setOnClickListener {
                val kw = input.text.toString().trim()
                if (kw.isEmpty()) return@setOnClickListener
                panelDialog?.dismiss()
                panelDialog = null
                searchDm(kw)
            }
        }
        panel.addView(go, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
        showPanel(panel)
    }

    private fun dmSlider(
        name: String,
        min: Float,
        max: Float,
        cur: Float,
        unit: String,
        onChange: (Float) -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(label(name, 12.5f, Color.argb(0xE0, 255, 255, 255)))
        val valTv = TextView(this).apply {
            setTextColor(accent)
            textSize = 12f
            gravity = Gravity.END
            text = dmValText(cur, unit)
        }
        head.addView(valTv, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        head.addView(View(this), LinearLayout.LayoutParams(0, dp(1), 1f))
        row.addView(head)
        val sb = SeekBar(this).apply {
            this.max = 100
            progress = (((cur - min) / (max - min)) * 100f).roundToInt().coerceIn(0, 100)
            progressTintList = android.content.res.ColorStateList.valueOf(accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            setPadding(0, dp(2), 0, dp(2))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = min + (max - min) * p / 100f
                    valTv.text = dmValText(v, unit)
                    if (fromUser) onChange(v)
                }

                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        row.addView(sb, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return row
    }

    private fun dmValText(v: Float, unit: String): String = when (unit) {
        "x" -> String.format(Locale.US, "%.2f×", v)
        "sp" -> "${v.roundToInt()} sp"
        else -> "${v.roundToInt()}%"
    }

    private fun searchDm(kw: String) {
        showHud("搜弹幕中…")
        lifecycleScope.launch {
            try {
                val groups = DanmakuClient.search(kw)
                if (groups.isEmpty()) {
                    showHud("没搜到「$kw」的弹幕库条目")
                    return@launch
                }
                val titles = groups.map { "${it.title}（${it.eps.size} 集）" }
                showList("选片源", titles) { i -> pickDmEpisode(groups[i]) }
            } catch (e: Exception) {
                showHud("搜索失败：${e.message}")
            }
        }
    }

    private fun pickDmEpisode(g: DanmakuClient.Group) {
        val titles = g.eps.mapIndexed { i, p -> "${i + 1}. ${p.second}" }
        showList("${g.title} · 选哪一集", titles) { i ->
            val epId = g.eps[i].first
            prefs.edit().putInt("dm.ep_${vid}_${i + 1}", epId).apply()
            val curNo = playingIndex + 1
            if (i + 1 == curNo) {
                prefs.edit().putInt("dm.ep_${vid}_$curNo", epId).apply()
            }
            loadDanmakuById(epId)
        }
    }

    private fun loadDanmakuById(epId: Int) {
        val seq = ++dmSeq
        danmaku.items = emptyList()
        showHud("弹幕加载中…")
        lifecycleScope.launch {
            try {
                val list = DanmakuClient.comments(this@DetailActivity, epId)
                if (seq != dmSeq) return@launch
                danmaku.items = list
                showHud(if (list.isEmpty()) "这一集没有弹幕" else "弹幕 ${list.size} 条")
            } catch (e: Exception) {
                if (seq == dmSeq) showHud("弹幕加载失败")
            }
        }
    }

    // ---- 网络波动

    private fun showNetTip(text: String) {
        if (!::netTip.isInitialized) {
            tip.text = text
            tip.visibility = View.VISIBLE
            return
        }
        netTip.text = text
        netTip.visibility = View.VISIBLE
        if (!isLandscape()) {
            netTip.visibility = View.GONE
            tip.text = text
            tip.visibility = View.VISIBLE
        }
    }

    private fun hideNetTip() {
        if (::netTip.isInitialized) netTip.visibility = View.GONE
        if (::tip.isInitialized) tip.visibility = View.GONE
    }

    private fun scheduleNetRetry() {
        netRetry?.let { handler.removeCallbacks(it) }
        val r = object : Runnable {
            override fun run() {
                if (!netPaused) return
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
                val net = cm.activeNetworkInfo
                if (net != null && net.isConnected) {
                    netPaused = false
                    if (::player.isInitialized) {
                        hideNetTip()
                        seekOnce = player.currentPosition
                        startTrack(true)
                    }
                } else {
                    handler.postDelayed(this, 2000)
                }
            }
        }
        netRetry = r
        handler.postDelayed(r, 2000)
    }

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

/** 横屏锁图标：自绘描边锁，关=合上，开=锁梁抬起右移 */
private class LockIcon(context: Context) : View(context) {
    var opened = true
        set(value) {
            field = value
            invalidate()
        }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val bodyW = w * 0.74f
        val bodyH = h * 0.40f
        val bodyLeft = (w - bodyW) / 2f
        val bodyTop = h - bodyH
        val corner = bodyW * 0.16f

        p.style = Paint.Style.STROKE
        p.strokeWidth = w * 0.11f
        p.color = Color.WHITE

        canvas.drawRoundRect(
            RectF(bodyLeft, bodyTop, bodyLeft + bodyW, bodyTop + bodyH),
            corner, corner, p
        )

        val arcR = bodyW * 0.28f
        val cx = if (opened) w / 2f + bodyW * 0.34f else w / 2f
        val top = bodyTop - arcR * 2f - bodyH * 0.10f
        canvas.drawArc(RectF(cx - arcR, top, cx + arcR, top + arcR * 2f), 180f, 180f, false, p)
        canvas.drawLine(cx - arcR, top + arcR, cx - arcR, bodyTop + bodyH * 0.05f, p)
        canvas.drawLine(cx + arcR, top + arcR, cx + arcR, bodyTop + bodyH * 0.05f, p)

        p.style = Paint.Style.FILL
        canvas.drawCircle(w / 2f, bodyTop + bodyH * 0.40f, w * 0.075f, p)
    }
}

