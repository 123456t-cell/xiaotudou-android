package com.xiaotudou.app

import android.content.Context

/**
 * 播放源门面：0 = 文采|秒播（sizhengxt 私有接口），1 = 太奇|秒播（AppV7 协议）。
 * 选择结果存在 SharedPreferences，App 里所有取片入口都走这里。
 */
object Source {

    const val WENCAI = 0
    const val MTQ = 1

    private const val PREF = "xiaotudou_source"
    private const val K_MODE = "mode"

    @Volatile
    var mode: Int = WENCAI
        private set

    /** 播放器里手动挑的线路：-1 = 自动（太奇走 4K 优先，文采走最高清晰度），0..n = 指定 */
    @Volatile
    var linePick: Int = -1

    fun init(ctx: Context) {
        mode = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(K_MODE, WENCAI)
    }

    fun setMode(ctx: Context, m: Int) {
        if (mode != m) linePick = -1
        mode = m
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(K_MODE, m).apply()
    }

    /** 播放器「播放源」面板可选的线路名 */
    fun lines(vid: String): List<String> =
        if (mode == MTQ) Mtq.lineNames(vid).ifEmpty { listOf("4K-ZJ", "蓝光A", "备用b") }
        else Wencai.LINE_NAMES

    fun name(): String = if (mode == MTQ) "太奇|秒播" else "文采|秒播"

    fun host(): String = if (mode == MTQ) "AppV7 · 蒙太奇" else "https://www.sizhengxt.com"

    val categories: List<Pair<String, String>>
        get() = if (mode == MTQ) Mtq.categories else Wencai.categories

    suspend fun list(tid: String, page: Int): Pair<List<Wencai.Vod>, Boolean> =
        if (mode == MTQ) Mtq.list(tid, page) else Wencai.list(tid, page)

    suspend fun search(keyword: String): List<Wencai.Vod> =
        if (mode == MTQ) Mtq.search(keyword) else Wencai.search(keyword)

    suspend fun detail(id: String): Pair<Wencai.Vod, List<Wencai.Ep>> =
        if (mode == MTQ) Mtq.detail(id) else Wencai.detail(id)

    suspend fun playTracks(nid: String, vid: String): List<Wencai.Track> =
        if (mode == MTQ) Mtq.playTracks(nid, vid) else Wencai.playTracks(nid, vid)
}
