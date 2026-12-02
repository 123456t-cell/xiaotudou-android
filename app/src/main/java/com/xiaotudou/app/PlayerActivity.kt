package com.xiaotudou.app

import android.app.Dialog
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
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
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 播放器：全屏自绘控件（进度 / 上一集 / 下一集 / 弹幕 / 选集 / 倍速 / 画质），
 * 手势（左右滑进度、左半屏调亮度、右半屏调音量、长按 2 倍速），
 * 外挂字幕、弹幕按集自动匹配、进度记忆。
 */
class PlayerActivity : AppCompatActivity() {

    private lateinit var root: FrameLayout
    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var danmaku: DanmakuView
    private lateinit var subtitle: SubtitleView
    private lateinit var ghost: View
    private lateinit var scrim: View
    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var seekBar: SeekBarView
    private lateinit var playBtn: PlayPauseView
    private lateinit var curTime: TextView
    private lateinit var restTime: TextView
    private lateinit var epLabel: TextView
    private lateinit var speedPill: TextView
    private lateinit var qualityPill: TextView
    private lateinit var lockPill: TextView
    private lateinit var prevPill: TextView
    private lateinit var nextPill: TextView
    private lateinit var dmTools: LinearLayout
    private var locked = false
    private var lastOrientation = Configuration.ORIENTATION_UNDEFINED
    private lateinit var tip: TextView
    private lateinit var hud: TextView

    private var vid = ""
    private var name = ""
    private var pic = ""
    private var eps: List<Wencai.Ep> = emptyList()
    private var index = 0
    private var tracks: List<Wencai.Track> = emptyList()
    private var trackIndex = 0
    private var loading = false
    private var seekPending = false
    private var pendingPos = 0L

    private var speed = 1f
    private var lastSaved = 0L
    private var dmSeq = 0

    private val prefs by lazy { getSharedPreferences("xiaotudou", Context.MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }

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
    private var controlsOn = true

    private val longPressRun = Runnable {
        if (!moved && ::player.isInitialized) {
            longPress = true
            player.setPlaybackSpeed(2f)
            showHud("2× 快进中")
        }
    }

    private val autoHide = Runnable {
        if (::player.isInitialized && player.isPlaying && mode == Mode.NONE) setCtrl(false)
    }

    private val pickSubtitle = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@registerForActivityResult
            var text = String(bytes, Charsets.UTF_8)
            if (text.contains('\uFFFD')) text = String(bytes, charset("GBK"))
            val n = SubtitleStore.save(this, vid, text)
            loadSubtitle(true)
            showTip(if (n > 0) "已载入字幕 $n 条" else "字幕解析失败")
        } catch (e: Exception) {
            showTip("字幕载入失败：${e.message}")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // 进全屏默认先给横屏，之后用户想竖屏点 ⤢ 就能来回切
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE

        vid = intent.getStringExtra("vid") ?: ""
        name = intent.getStringExtra("title") ?: ""
        pic = intent.getStringExtra("pic") ?: ""
        index = intent.getIntExtra("index", 0)
        pendingPos = intent.getLongExtra("pos", 0L)
        seekPending = pendingPos > 0
        eps = parseEps(intent.getStringExtra("eps"))

        buildUi()
        setContentView(root)
        hideSystemBars()
        buildPlayer()
        lastOrientation = resources.configuration.orientation
        applyFit()

        if (eps.isEmpty()) {
            showTip("这一集没有播放数据")
            return
        }
        if (name.isEmpty()) name = intent.getStringExtra("vodName") ?: ""
        playAt(index.coerceIn(0, eps.size - 1), pendingPos)
        handler.postDelayed(ticker, 200)
    }

    // ---------------------------------------------------------------- UI

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        playerView = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.BLACK)
            useController = false
            keepScreenOn = true
        }
        root.addView(playerView)

        danmaku = DanmakuView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            dmEnabled = prefs.getBoolean("dm.on", true)
            textSizeSp = prefs.getFloat("dm.size", 15f)
            alphaPct = prefs.getFloat("dm.alpha", 0.92f)
            areaPct = prefs.getFloat("dm.area", 0.52f)
        }
        root.addView(danmaku)

        subtitle = SubtitleView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            textSizeSp = prefs.getFloat("sub.size", 18f)
            colorIndex = prefs.getInt("sub.color", 0)
            bgOn = prefs.getBoolean("sub.bg", false)
            bottomPct = prefs.getFloat("sub.pos", 0.09f)
            offsetSec = prefs.getFloat("sub.off", 0f).toDouble()
            showEnabled = false
        }
        root.addView(subtitle)

        // 底部阴影：横向压满整屏，和 iOS 一致
        scrim = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.argb(10, 0, 0, 0),
                    Color.argb(60, 0, 0, 0),
                    Color.argb(130, 0, 0, 0),
                    Color.argb(180, 0, 0, 0)
                )
            )
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(220), Gravity.BOTTOM
            )
            alpha = 0f
        }
        root.addView(scrim)

        ghost = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.TRANSPARENT)
        }
        root.addView(ghost)

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(14), dp(8))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }
        topBar.addView(circleButton("‹") { saveAndFinish() })
        topBar.addView(TextView(this).apply {
            text = name
            setTextColor(Color.WHITE)
            textSize = 14f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(10), 0, dp(10), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        topBar.addView(pill("弹幕") { toggleDanmaku() })
        topBar.addView(space(dp(6)))
        // 竖屏空间紧，这一组只在横屏显示
        dmTools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(pill("弹设") { danmakuSettings() })
            addView(space(dp(6)))
            addView(pill("字幕") { subtitleSettings() })
        }
        topBar.addView(dmTools)
        topBar.addView(space(dp(6)))
        topBar.addView(pill("⤢") { rotateScreen() })
        topBar.addView(space(dp(6)))
        lockPill = pill("🔓") { toggleLock() }
        topBar.addView(lockPill)
        root.addView(topBar)

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(6), dp(14), dp(8))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        curTime = timeLabel("00:00")
        restTime = timeLabel("-00:00")
        seekBar = SeekBarView().apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(30), 1f)
            onCommit = { r ->
                val d = safeDur()
                if (d > 0) {
                    val target = (d * r).toLong()
                    player.seekTo(target)
                    danmaku.setPosition(target)
                    subtitle.setTime(target / 1000.0)
                }
            }
        }
        row1.addView(curTime)
        row1.addView(seekBar)
        row1.addView(restTime)
        bottomBar.addView(row1)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        playBtn = PlayPauseView().apply {
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        }
        row2.addView(playBtn)
        row2.addView(space(dp(8)))
        prevPill = pill("上一集") { if (index > 0) playAt(index - 1, 0L) }
        row2.addView(prevPill)
        row2.addView(space(dp(6)))
        nextPill = pill("下一集") { if (index < eps.size - 1) playAt(index + 1, 0L) }
        row2.addView(nextPill)
        epLabel = TextView(this).apply {
            setTextColor(Color.argb(0xCC, 255, 255, 255))
            textSize = 12f
            setPadding(dp(10), 0, dp(10), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        row2.addView(epLabel)
        row2.addView(pill("选集") { episodeSheet() })
        row2.addView(space(dp(6)))
        speedPill = pill("倍速 1.0×") { speedSheet() }
        row2.addView(speedPill)
        row2.addView(space(dp(6)))
        qualityPill = pill("画质") { qualitySheet() }
        row2.addView(qualityPill)
        bottomBar.addView(row2)
        root.addView(bottomBar)

        tip = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = rounded(Color.argb(0xCC, 0, 0, 0), dp(10f))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
            visibility = View.GONE
        }
        root.addView(tip)

        hud = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(9), dp(18), dp(9))
            background = rounded(Color.argb(0xD0, 0, 0, 0), dp(10f))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply { topMargin = dp(80) }
            visibility = View.GONE
        }
        root.addView(hud)

        setupGesture()
        setCtrl(true)
    }

    private fun setupGesture() {
        ghost.setOnTouchListener { _, e ->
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
                    val dx = e.x - downX
                    val dy = e.y - downY
                    if (!moved && (abs(dx) > dp(9f) || abs(dy) > dp(9f))) {
                        moved = true
                        handler.removeCallbacks(longPressRun)
                        mode = when {
                            abs(dx) > abs(dy) -> Mode.SEEK
                            downX < root.width / 2f -> Mode.BRIGHT
                            else -> Mode.VOLUME
                        }
                        baseSeek = if (::player.isInitialized) player.currentPosition else 0L
                    }
                    if (moved) {
                        when (mode) {
                            Mode.SEEK -> {
                                val d = safeDur()
                                if (d > 0) {
                                    val delta = (dx / max(1f, root.width.toFloat())) * d * 1.6f
                                    seekTarget = (baseSeek + delta.toLong()).coerceIn(0L, d)
                                    showHud("${fmt(seekTarget)} / ${fmt(d)}")
                                    curTime.text = fmt(seekTarget)
                                    restTime.text = "-" + fmt(d - seekTarget)
                                    seekBar.ratio = (seekTarget.toFloat() / d).coerceIn(0f, 1f)
                                    seekBar.dragging = true
                                }
                            }
                            Mode.BRIGHT -> {
                                val v = (baseBright - dy / max(1f, root.height.toFloat()) * 1.4f)
                                    .coerceIn(0.02f, 1f)
                                val lp = window.attributes
                                lp.screenBrightness = v
                                window.attributes = lp
                                showHud("亮度 ${(v * 100).roundToInt()}%")
                            }
                            Mode.VOLUME -> {
                                val v = (baseVol - dy / max(1f, root.height.toFloat()) * maxVol * 1.2f).roundToInt()
                                val target = v.coerceIn(0, maxVol)
                                if (target != audio.getStreamVolume(AudioManager.STREAM_MUSIC)) {
                                    try {
                                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                                    } catch (ignored: Exception) {
                                    }
                                }
                                showHud("音量 ${target} / ${maxVol}")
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
                        if (::player.isInitialized) player.setPlaybackSpeed(speed)
                        hideHud()
                    } else if (!moved) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapUp < 260) {
                            lastTapUp = 0L
                            togglePlay()
                        } else {
                            lastTapUp = now
                            handler.postDelayed({
                                if (System.currentTimeMillis() - lastTapUp >= 240) setCtrl(!controlsOn)
                            }, 250)
                        }
                    } else {
                        if (mode == Mode.SEEK) {
                            seekBar.dragging = false
                            if (::player.isInitialized) {
                                player.seekTo(seekTarget)
                                danmaku.setPosition(seekTarget)
                                subtitle.setTime(seekTarget / 1000.0)
                            }
                        }
                        mode = Mode.NONE
                        hideHud()
                    }
                    true
                }
            }
            true
        }
    }

    private fun setCtrl(on: Boolean) {
        controlsOn = on
        val target = if (on) 1f else 0f
        for (v in listOf<View>(topBar, bottomBar, scrim)) {
            if (on) v.visibility = View.VISIBLE
            v.animate().alpha(target).setDuration(160).start()
            if (!on) {
                handler.postDelayed({
                    if (!controlsOn) v.visibility = View.GONE
                }, 170)
            }
        }
        handler.removeCallbacks(autoHide)
        if (on) handler.postDelayed(autoHide, 3000)
    }

    // ---------------------------------------------------------------- 播放器

    private fun buildPlayer() {
        val httpFactory = DefaultHttpDataSource.Factory()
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
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
        playerView.player = player
        player.setPlaybackSpeed(speed)

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    hideTip()
                    if (seekPending) {
                        seekPending = false
                        player.seekTo(pendingPos)
                        danmaku.setPosition(pendingPos)
                        subtitle.setTime(pendingPos / 1000.0)
                    }
                    recordHistory()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playBtn.playing = isPlaying
                danmaku.playing = isPlaying
                if (isPlaying) {
                    handler.removeCallbacks(autoHide)
                    handler.postDelayed(autoHide, 3000)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (trackIndex + 1 < tracks.size) {
                    trackIndex += 1
                    val keep = player.currentPosition
                    seekPending = keep > 3000
                    pendingPos = keep
                    showTip("自动切到 ${qualityLabel(tracks[trackIndex].quality)}…")
                    startTrack()
                } else {
                    showTip("播放失败：${error.errorCodeName}")
                }
            }
        })
    }

    private fun playAt(i: Int, startPos: Long) {
        if (loading) return
        if (i < 0 || i >= eps.size) return
        loading = true
        index = i
        tracks = emptyList()
        trackIndex = 0
        seekPending = startPos > 0
        pendingPos = startPos
        lastSaved = 0L
        epLabel.text = "${eps[i].title} · ${i + 1}/${eps.size}"
        loadSubtitle(false)
        showTip("解析中…")

        lifecycleScope.launch {
            try {
                tracks = Wencai.playTracks(eps[i].nid, vid)
                if (tracks.isEmpty()) {
                    showTip("这一集没有播放地址")
                    return@launch
                }
                startTrack()
                loadDanmaku()
            } catch (e: Exception) {
                showTip("播放失败：${e.message ?: e.javaClass.simpleName}")
            } finally {
                loading = false
            }
        }
    }

    private fun startTrack() {
        if (trackIndex >= tracks.size) return
        qualityPill.text = qualityLabel(tracks[trackIndex].quality)
        player.setMediaItem(mediaItem(tracks[trackIndex].url))
        player.prepare()
        // prepare 之后立刻 seek：不放这一下，续播会先闪一下第 0 秒再跳，看着像重播
        if (pendingPos > 0) {
            player.seekTo(pendingPos)
            danmaku.setPosition(pendingPos)
            subtitle.setTime(pendingPos / 1000.0)
            pendingPos = 0L
            seekPending = false
        }
        player.play()
    }

    /** 文采只给 m3u8，但 URL 不一定带后缀，必须显式告诉 ExoPlayer 按 HLS 解析。 */
    private fun mediaItem(url: String): MediaItem {
        val mime = when {
            url.contains(".mp4", true) -> MimeTypes.VIDEO_MP4
            url.contains(".mpd", true) -> MimeTypes.APPLICATION_MPD
            else -> MimeTypes.APPLICATION_M3U8
        }
        return MediaItem.Builder()
            .setUri(url)
            .setMimeType(mime)
            .build()
    }

    private fun togglePlay() {
        if (!::player.isInitialized) return
        if (player.isPlaying) player.pause() else player.play()
        setCtrl(true)
    }

    private fun toggleDanmaku() {
        danmaku.dmEnabled = !danmaku.dmEnabled
        prefs.edit().putBoolean("dm.on", danmaku.dmEnabled).apply()
        showTip(if (danmaku.dmEnabled) "弹幕已开" else "弹幕已关")
        setCtrl(true)
    }

    private fun loadDanmaku() {
        val seq = ++dmSeq
        danmaku.items = emptyList()
        if (!danmaku.dmEnabled) return
        val epNo = index + 1
        val fixed = prefs.getInt("dm.ep_${vid}_$epNo", 0)
        showTip("弹幕匹配中…")
        lifecycleScope.launch {
            try {
                val list = if (fixed > 0) {
                    DanmakuClient.comments(this@PlayerActivity, fixed)
                } else {
                    DanmakuClient.autoLoad(
                        this@PlayerActivity,
                        if (name.isEmpty()) eps.getOrNull(index)?.title ?: "" else name,
                        epNo
                    )
                }
                if (seq != dmSeq) return@launch
                danmaku.items = list
                if (list.isEmpty()) {
                    showTip("本集没匹配到弹幕，可在「弹幕设置」里手动搜")
                } else {
                    showTip("弹幕 ${list.size} 条")
                }
            } catch (e: Exception) {
                if (seq == dmSeq) showTip("弹幕加载失败，可在「弹幕设置」里手动搜")
            }
        }
    }

    private fun loadSubtitle(reload: Boolean) {
        val list = SubtitleStore.load(this, vid)
        subtitle.cues = list
        subtitle.showEnabled = list.isNotEmpty() && prefs.getBoolean("sub.on", true)
        if (reload) {
            prefs.edit().putBoolean("sub.on", list.isNotEmpty()).apply()
            setCtrl(true)
        }
    }

    private fun safeDur(): Long {
        if (!::player.isInitialized) return 0
        val d = player.duration
        return if (d > 0) d else 0
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (::player.isInitialized) {
                val p = player.currentPosition.coerceAtLeast(0)
                val d = safeDur()
                if (mode != Mode.SEEK) {
                    seekBar.ratio = if (d > 0) (p.toFloat() / d).coerceIn(0f, 1f) else 0f
                    curTime.text = fmt(p)
                    restTime.text = if (d > 0) "-" + fmt(d - p) else "--:--"
                }
                danmaku.setPosition(p)
                subtitle.setTime(p / 1000.0)
                if (d > 0 && p - lastSaved > 8000) {
                    lastSaved = p
                    recordHistory()
                }
            }
            handler.postDelayed(this, 200)
        }
    }

    private fun recordHistory() {
        if (vid.isEmpty() || eps.isEmpty()) return
        val i = index.coerceIn(0, eps.size - 1)
        val p = if (::player.isInitialized) player.currentPosition else 0L
        val d = safeDur()
        if (p < 3000) return
        val existing = History.load(this, vid)
        val ep = eps[i].title
        if (existing == null) {
            History.upsert(
                this,
                History.Entry(
                    vid = vid, name = name, pic = pic, index = i, epTitle = ep,
                    pos = p, dur = d, updated = System.currentTimeMillis()
                )
            )
        } else {
            History.update(this, vid, i, ep, p, d)
        }
    }

    private fun saveAndFinish() {
        recordHistory()
        finish()
    }

    // ---------------------------------------------------------------- 面板

    private fun episodeSheet() {
        val dlg = Dialog(this)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.argb(0xF7, 15, 15, 17), dp(16f))
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        panel.addView(TextView(this).apply {
            text = "选集 · 共 ${eps.size} 集"
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(dp(2), 0, 0, dp(10))
        })

        val scroll = ScrollView(this)
        val grid = GridLayout(this).apply {
            columnCount = 10
            rowCount = (eps.size / 10) + 1
        }
        for ((i, ep) in eps.withIndex()) {
            val picked = i == index
            grid.addView(TextView(this).apply {
                text = (i + 1).toString()
                gravity = Gravity.CENTER
                setTextColor(if (picked) Color.WHITE else Color.argb(0xCC, 255, 255, 255))
                textSize = 13f
                background = rounded(
                    if (picked) Color.rgb(0xFF, 0x8A, 0x3C)
                    else Color.argb(0x24, 255, 255, 255),
                    dp(8f)
                )
                setOnClickListener {
                    dlg.dismiss()
                    if (i != index) playAt(i, 0L) else showTip("正在播放第 ${i + 1} 集")
                }
            }, GridLayout.LayoutParams().apply {
                width = dp(46)
                height = dp(38)
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
        scroll.addView(grid)
        panel.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(280)
            )
        )

        dlg.setContentView(panel)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                (resources.displayMetrics.widthPixels * 0.72f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setGravity(Gravity.CENTER)
        }
        dlg.show()
    }

    private fun speedSheet() {
        val options = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val labels = options.map { if (it == 1f) "1.0× 正常" else "${it}×" }
        sheet("播放倍速", labels, options.indexOfFirst { it == speed }) { i ->
            speed = options[i]
            player.setPlaybackSpeed(speed)
            speedPill.text = if (speed == 1f) "倍速 1.0×" else "倍速 ${speed}×"
        }
    }

    private fun qualitySheet() {
        if (tracks.isEmpty()) {
            showTip("还没有拿到清晰度")
            return
        }
        val labels = tracks.map { qualityLabel(it.quality) }
        sheet("清晰度", labels, trackIndex) { i ->
            if (i == trackIndex) {
                showTip("已经就是这个清晰度")
            } else {
                val keep = player.currentPosition
                trackIndex = i
                pendingPos = keep
                seekPending = keep > 2000
                startTrack()
                showTip("已切到 ${labels[i]}")
            }
        }
    }

    private fun danmakuSettings() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.argb(0xF7, 15, 15, 17), dp(16f))
            setPadding(dp(18), dp(14), dp(18), dp(16))
        }
        panel.addView(panelTitle("弹幕设置"))
        panel.addView(switchRow("显示弹幕", danmaku.dmEnabled) { on ->
            danmaku.dmEnabled = on
            prefs.edit().putBoolean("dm.on", on).apply()
            if (on) loadDanmaku()
        })
        panel.addView(sliderRow("字号", 10f, 26f, danmaku.textSizeSp, { "${it.roundToInt()}" }) {
            danmaku.textSizeSp = it
            prefs.edit().putFloat("dm.size", it).apply()
        })
        panel.addView(sliderRow("不透明度", 0.35f, 1f, danmaku.alphaPct, { "${(it * 100).roundToInt()}%" }) {
            danmaku.alphaPct = it
            prefs.edit().putFloat("dm.alpha", it).apply()
        })
        panel.addView(sliderRow("显示区域", 0.25f, 0.8f, danmaku.areaPct, { "${(it * 100).roundToInt()}%" }) {
            danmaku.areaPct = it
            prefs.edit().putFloat("dm.area", it).apply()
        })
        panel.addView(TextView(this).apply {
            text = "默认按「剧名 + 集号」自动匹配，匹配不到就手动搜一次，选中的片源会记住"
            setTextColor(Color.argb(0x88, 255, 255, 255))
            textSize = 11.5f
            setPadding(0, dp(8), 0, 0)
        })

        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(2))
        }
        val kwInput = EditText(this).apply {
            hint = "搜剧名"
            setText(name)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.argb(0x77, 255, 255, 255))
            textSize = 13f
            isSingleLine = true
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = rounded(Color.argb(0x33, 255, 255, 255), dp(9f))
            setSelection(text.length)
        }
        searchRow.addView(kwInput, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchRow.addView(pill("搜弹幕") {
            searchDanmaku(kwInput.text.toString())
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(8) })
        panel.addView(searchRow)

        panel.addView(TextView(this).apply {
            text = "当前已载入 ${danmaku.items.size} 条"
            setTextColor(Color.argb(0x99, 255, 255, 255))
            textSize = 12f
            setPadding(0, dp(8), 0, 0)
        })

        dialog(panel, 0.46f)
    }

    private fun searchDanmaku(kw: String) {
        val q = kw.trim().ifEmpty { name }
        if (q.isEmpty()) return
        showTip("搜索弹幕库…")
        lifecycleScope.launch {
            try {
                val groups = DanmakuClient.search(q)
                if (groups.isEmpty()) {
                    sheet("没搜到「$q」", listOf("换个名字试试，比如去掉年份、副标题"), -1) {}
                    return@launch
                }
                val labels = groups.map { "${it.title}\n${it.eps.size} 集" }
                sheet("选择片源", labels, 0) { gi ->
                    val g = groups[gi]
                    val cur = index.coerceIn(0, g.eps.size - 1)
                    val eps = g.eps.mapIndexed { k, e ->
                        "第 ${k + 1} 集  " + e.second.replace("\n", " ").take(20)
                    }
                    sheet("选择集数 · 第 ${cur + 1} 集", eps, cur) { ei ->
                        applyDanmaku(g.eps[ei].first, "${g.title} 第 ${ei + 1} 集")
                    }
                }
            } catch (e: Exception) {
                sheet("搜索失败", listOf(e.message ?: "网络异常，稍后再试"), -1) {}
            }
        }
    }

    private fun applyDanmaku(episodeId: Int, label: String) {
        prefs.edit().putInt("dm.ep_${vid}_${index + 1}", episodeId).apply()
        dmSeq++
        val seq = dmSeq
        showTip("弹幕加载中…")
        lifecycleScope.launch {
            try {
                val list = DanmakuClient.comments(this@PlayerActivity, episodeId)
                if (seq != dmSeq) return@launch
                if (!danmaku.dmEnabled) {
                    danmaku.dmEnabled = true
                    prefs.edit().putBoolean("dm.on", true).apply()
                }
                danmaku.items = list
                showTip(if (list.isEmpty()) "这一集没有弹幕" else "已匹配 $label · ${list.size} 条")
            } catch (e: Exception) {
                if (seq == dmSeq) showTip("弹幕加载失败，稍后再试")
            }
        }
    }

    private fun subtitleSettings() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.argb(0xF7, 15, 15, 17), dp(16f))
            setPadding(dp(18), dp(14), dp(18), dp(16))
        }
        panel.addView(panelTitle("字幕设置"))
        panel.addView(switchRow("显示字幕", subtitle.showEnabled) { on ->
            subtitle.showEnabled = on
            prefs.edit().putBoolean("sub.on", on).apply()
        })
        panel.addView(sliderRow("字号", 12f, 32f, subtitle.textSizeSp, { "${it.roundToInt()}" }) {
            subtitle.textSizeSp = it
            prefs.edit().putFloat("sub.size", it).apply()
        })
        panel.addView(sliderRow("离底高度", 0.02f, 0.30f, subtitle.bottomPct, { "${(it * 100).roundToInt()}%" }) {
            subtitle.bottomPct = it
            prefs.edit().putFloat("sub.pos", it).apply()
        })
        panel.addView(sliderRow("时间校正", -5f, 5f, subtitle.offsetSec.toFloat(), { "${if (it >= 0) "+" else ""}${String.format(Locale.US, "%.1f", it)}s" }) {
            subtitle.offsetSec = it.toDouble()
            prefs.edit().putFloat("sub.off", it).apply()
        })

        panel.addView(TextView(this).apply {
            text = "文字颜色"
            setTextColor(Color.argb(0xCC, 255, 255, 255))
            textSize = 12.5f
            setPadding(0, dp(10), 0, dp(6))
        })
        val colors = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (i in SubColors.values.indices) {
            colors.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(SubColors.values[i])
                    setStroke(dp(2), if (i == subtitle.colorIndex) Color.WHITE else Color.TRANSPARENT)
                }
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply { rightMargin = dp(12) }
                setOnClickListener {
                    subtitle.colorIndex = i
                    prefs.edit().putInt("sub.color", i).apply()
                    for (j in 0 until colors.childCount) {
                        val dot = colors.getChildAt(j)
                        (dot.background as GradientDrawable).setStroke(
                            dp(2), if (j == i) Color.WHITE else Color.TRANSPARENT
                        )
                    }
                }
            })
        }
        panel.addView(colors)

        panel.addView(switchRow("文字加底色", subtitle.bgOn) { on ->
            subtitle.bgOn = on
            prefs.edit().putBoolean("sub.bg", on).apply()
        })

        val loaded = subtitle.cues.size
        panel.addView(TextView(this).apply {
            text = if (loaded > 0) "已载入 $loaded 条字幕" else "还没有载入字幕"
            setTextColor(Color.argb(0x99, 255, 255, 255))
            textSize = 12f
            setPadding(0, dp(8), 0, dp(8))
        })

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(pill("导入字幕文件") { pickSubtitle.launch(arrayOf("*/*")) })
        actions.addView(space(dp(8)))
        actions.addView(pill("清除字幕") {
            SubtitleStore.clear(this, vid)
            subtitle.cues = emptyList()
            subtitle.showEnabled = false
            showTip("字幕已清除")
        })
        panel.addView(actions)

        dialog(panel, 0.46f)
    }

    // ---------------------------------------------------------------- 小件

    private fun dialog(panel: LinearLayout, widthPct: Float): Dialog {
        val dlg = Dialog(this)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(panel)
        dlg.setContentView(scroll)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                (resources.displayMetrics.widthPixels * widthPct).toInt(),
                (resources.displayMetrics.heightPixels * 0.80f).toInt()
            )
            setGravity(Gravity.CENTER)
        }
        dlg.show()
        return dlg
    }

    private fun sheet(title: String, items: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val dlg = Dialog(this)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.argb(0xF7, 15, 15, 17), dp(16f))
            setPadding(dp(14), dp(12), dp(14), dp(14))
        }
        panel.addView(panelTitle(title))
        for ((i, s) in items.withIndex()) {
            panel.addView(TextView(this).apply {
                text = s
                setTextColor(if (i == selected) Color.rgb(0xFF, 0x8A, 0x3C) else Color.argb(0xE6, 255, 255, 255))
                textSize = 14f
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(11), dp(12), dp(11))
                background = rounded(
                    if (i == selected) Color.argb(0x30, 255, 138, 60) else Color.TRANSPARENT,
                    dp(10f)
                )
                setOnClickListener {
                    dlg.dismiss()
                    onPick(i)
                }
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(4) })
        }
        dlg.setContentView(panel)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(dp(220), ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
        }
        dlg.show()
    }

    private fun panelTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 15f
        setPadding(dp(2), 0, 0, dp(10))
    }

    private fun switchRow(name: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(4))
        }
        row.addView(TextView(this).apply {
            text = name
            setTextColor(Color.argb(0xE6, 255, 255, 255))
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(Switch(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { _: CompoundButton, on: Boolean -> onChange(on) }
        })
        return row
    }

    private fun sliderRow(
        name: String,
        minV: Float,
        maxV: Float,
        value: Float,
        fmt: (Float) -> String,
        onChange: (Float) -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, 0)
        }
        val head = TextView(this).apply {
            text = "$name  ${fmt(value)}"
            setTextColor(Color.argb(0xE6, 255, 255, 255))
            textSize = 13f
        }
        val bar = SeekBar(this).apply {
            this.max = 100
            progress = (((value - minV) / (maxV - minV)) * 100f).roundToInt().coerceIn(0, 100)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    val v = minV + (maxV - minV) * p / 100f
                    head.text = "$name  ${fmt(v)}"
                    onChange(v)
                }

                override fun onStartTrackingTouch(s: SeekBar) {}

                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }
        row.addView(head)
        row.addView(
            bar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(32)
            )
        )
        return row
    }

    private fun circleButton(text: String, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 22f
        gravity = Gravity.CENTER
        background = rounded(Color.argb(0x3D, 255, 255, 255), dp(20f))
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        setOnClickListener { onClick() }
    }

    private fun pill(text: String, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 12.5f
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(7), dp(12), dp(7))
        background = rounded(Color.argb(0x3D, 255, 255, 255), dp(16f))
        setOnClickListener { onClick() }
    }

    private fun space(w: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(w, 1)
    }

    private fun timeLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.argb(0xDD, 255, 255, 255))
        textSize = 11.5f
        setPadding(dp(4), 0, dp(4), 0)
    }

    private fun showTip(text: String) {
        runOnUiThread {
            tip.text = text
            tip.visibility = View.VISIBLE
            handler.removeCallbacks(hideTipRun)
            handler.postDelayed(hideTipRun, 2200)
        }
    }

    private val hideTipRun = Runnable { tip.visibility = View.GONE }

    private fun hideTip() {
        runOnUiThread { tip.visibility = View.GONE }
    }

    private fun showHud(text: String) {
        hud.text = text
        hud.visibility = View.VISIBLE
    }

    private fun hideHud() {
        hud.visibility = View.GONE
    }

    private fun qualityLabel(q: Int): String = when {
        q >= 1000 -> "1080P"
        q >= 700 -> "720P"
        q >= 400 -> "480P"
        q > 0 -> "${q}P"
        else -> "高清"
    }

    private fun fmt(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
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

    // ------------------------------------------------ 横竖屏：铺满 / 锁定 / 平滑旋转

    private fun isLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** 横屏裁切铺满（不留上下黑边），竖屏完整显示（保持比例）。 */
    private fun applyFit() {
        val land = isLandscape()
        if (::playerView.isInitialized) {
            playerView.resizeMode = if (land) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        if (::prevPill.isInitialized) {
            prevPill.visibility = if (land) View.VISIBLE else View.GONE
            nextPill.visibility = if (land) View.VISIBLE else View.GONE
        }
        if (::dmTools.isInitialized) {
            dmTools.visibility = if (land) View.VISIBLE else View.GONE
        }
    }

    /** 点按锁定当前方向，再点一次解开。 */
    private fun toggleLock() {
        locked = !locked
        lockPill.text = if (locked) "🔒" else "🔓"
        if (locked) {
            requestedOrientation = if (isLandscape())
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            showTip("已锁定当前方向，再点一次解开")
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
            showTip("已解锁，转动手机可切换横竖屏")
        }
    }

    /** 手动切到另一个方向（不重建 Activity，播放不中断）。 */
    private fun rotateScreen() {
        if (locked) {
            showTip("先点一下 🔒 解锁再旋转")
            return
        }
        requestedOrientation = if (isLandscape())
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        hideSystemBars()
        applyFit()
        animateRotate(newConfig.orientation)
    }

    /** 方向变了补一段 240ms 回正动画，视觉上像整屏一起转过去，不是瞬切。 */
    private fun animateRotate(now: Int) {
        val prev = lastOrientation
        lastOrientation = now
        if (prev == Configuration.ORIENTATION_UNDEFINED || prev == now) return
        if (!::root.isInitialized) return
        val from = if (now == Configuration.ORIENTATION_LANDSCAPE) -90f else 90f
        root.rotation = from
        root.scaleX = 0.9f
        root.scaleY = 0.9f
        root.animate().rotation(0f).scaleX(1f).scaleY(1f)
            .setDuration(240)
            .setInterpolator(DecelerateInterpolator())
            .start()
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

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    private fun rounded(color: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }

    // ---------------------------------------------------------------- 自绘控件

    private inner class PlayPauseView : View(this@PlayerActivity) {
        var playing = false
            set(value) {
                field = value
                invalidate()
            }

        private val p = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            setOnClickListener { togglePlay() }
        }

        override fun onDraw(canvas: Canvas) {
            val r = min(width, height) / 2f
            p.style = Paint.Style.FILL
            p.color = Color.argb(0x3D, 255, 255, 255)
            canvas.drawCircle(width / 2f, height / 2f, r, p)
            p.color = Color.WHITE
            if (!playing) {
                val path = Path()
                path.moveTo(width / 2f - r * 0.26f, height / 2f - r * 0.36f)
                path.lineTo(width / 2f + r * 0.34f, height / 2f)
                path.lineTo(width / 2f - r * 0.26f, height / 2f + r * 0.36f)
                path.close()
                canvas.drawPath(path, p)
            } else {
                val bw = r * 0.13f
                val bh = r * 0.56f
                canvas.drawRect(
                    width / 2f - r * 0.26f, height / 2f - bh / 2,
                    width / 2f - r * 0.26f + bw, height / 2f + bh / 2, p
                )
                canvas.drawRect(
                    width / 2f + r * 0.13f, height / 2f - bh / 2,
                    width / 2f + r * 0.13f + bw, height / 2f + bh / 2, p
                )
            }
        }
    }

    private inner class SeekBarView : View(this@PlayerActivity) {

        var ratio = 0f
            set(value) {
                field = value
                invalidate()
            }

        var dragging = false
        var onCommit: ((Float) -> Unit)? = null

        private val p = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            val cy = height / 2f
            val left = dp(6f)
            val right = width - dp(6f)
            if (right <= left) return
            val h = dp(3.5f)
            p.color = Color.argb(0x40, 255, 255, 255)
            canvas.drawRoundRect(left, cy - h / 2, right, cy + h / 2, h / 2, h / 2, p)
            val x = left + (right - left) * ratio.coerceIn(0f, 1f)
            p.color = Color.WHITE
            canvas.drawRoundRect(left, cy - h / 2, x, cy + h / 2, h / 2, h / 2, p)
            canvas.drawCircle(x, cy, dp(6f), p)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = true
                    update(e.x)
                }

                MotionEvent.ACTION_MOVE -> update(e.x)

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    update(e.x)
                    dragging = false
                    onCommit?.invoke(ratio)
                }
            }
            invalidate()
            return true
        }

        private fun update(x: Float) {
            val left = dp(6f)
            val right = width - dp(6f)
            ratio = ((x - left) / max(1f, right - left)).coerceIn(0f, 1f)
        }
    }

    override fun onPause() {
        super.onPause()
        if (::player.isInitialized) {
            recordHistory()
            player.pause()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }
}
