package com.xiaotudou.app

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import coil.load
import kotlinx.coroutines.launch

/** 发现页：站点名 / 继续观看 / 分类胶囊 / 三列海报墙 / 底部 tab。视觉对齐 iOS HomeView。 */
class MainActivity : AppCompatActivity() {

    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var catName: TextView
    private lateinit var historyBlock: LinearLayout
    private lateinit var chipsRow: LinearLayout
    private lateinit var gridBox: LinearLayout
    private lateinit var status: TextView

    private val items = ArrayList<Wencai.Vod>()
    private var tid = "1"
    private var page = 1
    private var hasMore = true
    private var loading = false

    private val accent = Color.parseColor("#0A84FF")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.BLACK)
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(70))
        }
        scroll.addView(content)
        root.addView(scroll, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // 顶部：站点名 + 当前分类
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(6), dp(14), dp(2))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(this).apply {
            text = "文采|秒播"
            setTextColor(Color.WHITE)
            textSize = 17f
            includeFontPadding = false
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        catName = TextView(this).apply {
            text = "电影"
            setTextColor(Color.argb(115, 255, 255, 255))
            textSize = 12f
            includeFontPadding = false
            setPadding(0, dp(3), 0, 0)
        }
        titles.addView(catName)
        header.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val searchBtn = TextView(this).apply {
            text = "⌕"
            setTextColor(Color.WHITE)
            textSize = 22f
            gravity = Gravity.CENTER
            setOnClickListener {
                startActivity(Intent(this@MainActivity, SearchActivity::class.java))
            }
        }
        header.addView(searchBtn, LinearLayout.LayoutParams(dp(36), dp(36)))
        content.addView(header)

        // 继续观看
        historyBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), 0, 0)
            visibility = View.GONE
        }
        content.addView(historyBlock)

        // 分类胶囊
        chipsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipsRow)
        }
        content.addView(chipScroll)

        // 海报墙
        gridBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), 0, dp(9), 0)
        }
        content.addView(gridBox)

        status = TextView(this).apply {
            setTextColor(Color.argb(128, 255, 255, 255))
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(16))
            visibility = View.GONE
        }
        content.addView(status)

        root.addView(tabBar(), FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(56), Gravity.BOTTOM))

        setContentView(root)

        scroll.setOnScrollChangeListener { _, _, y, _, _ ->
            if (loading || !hasMore || items.isEmpty()) return@setOnScrollChangeListener
            if (y + scroll.height + dp(260) >= content.height) loadMore()
        }

        buildChips()
        load(clear = true)
    }

    override fun onResume() {
        super.onResume()
        renderHistory()
    }

    // ------------------------------------------------------------ 继续观看

    private fun renderHistory() {
        val list = History.all(this).take(12)
        historyBlock.removeAllViews()
        if (list.isEmpty()) {
            historyBlock.visibility = View.GONE
            return
        }
        historyBlock.visibility = View.VISIBLE

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, dp(14), dp(8))
        }
        head.addView(TextView(this).apply {
            text = "继续观看"
            setTextColor(Color.WHITE)
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(TextView(this).apply {
            text = "全部"
            setTextColor(Color.argb(140, 255, 255, 255))
            textSize = 12f
            setPadding(dp(8), dp(4), 0, dp(4))
            setOnClickListener {
                startActivity(Intent(this@MainActivity, HistoryActivity::class.java))
            }
        })
        historyBlock.addView(head)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (h in list) {
            row.addView(historyCard(h), LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(10)
            })
        }
        val hs = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
        historyBlock.addView(hs)
    }

    private fun historyCard(h: History.Entry): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setOnClickListener {
                openDetailById(h.vid, h.name, h.pic)
            }
        }
        val box = FrameLayout(this)
        val cover = ShapeableImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(96), dp(132))
            scaleType = ImageView.ScaleType.CENTER_CROP
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, dp(8f))
                .build()
            setBackgroundColor(Color.argb(20, 255, 255, 255))
            clipToOutline = true
        }
        cover.load(h.pic.ifEmpty { null }) {
            crossfade(true)
            placeholder(Color.argb(20, 255, 255, 255))
            error(Color.argb(20, 255, 255, 255))
        }
        box.addView(cover)

        if (h.dur > 0 && h.pos > 0) {
            val pct = (h.pos.toFloat() / h.dur).coerceIn(0f, 1f)
            val barH = (2.5f * resources.displayMetrics.density).toInt().coerceAtLeast(1)
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = FrameLayout.LayoutParams(dp(94), barH).apply {
                    gravity = Gravity.BOTTOM
                    leftMargin = dp(1); bottomMargin = dp(1)
                }
            }
            bar.addView(View(this).apply {
                background = rounded(Color.argb(64, 255, 255, 255), dp(1.5f))
            }, LinearLayout.LayoutParams((94 * pct).toInt().coerceAtLeast(1), barH))
            bar.addView(View(this).apply {
                background = rounded(accent, dp(1.5f))
            }, LinearLayout.LayoutParams(0, barH, 1f))
            box.addView(bar)
        }
        card.addView(box)

        card.addView(TextView(this).apply {
            text = h.name
            setTextColor(Color.argb(230, 255, 255, 255))
            textSize = 11.5f
            maxLines = 2
            includeFontPadding = false
            setPadding(0, dp(5), 0, 0)
        }, LinearLayout.LayoutParams(dp(96), dp(32)))

        card.addView(TextView(this).apply {
            text = "第 ${h.index + 1} 集"
            setTextColor(Color.argb(115, 255, 255, 255))
            textSize = 10f
            maxLines = 1
            includeFontPadding = false
        })
        return card
    }

    // ------------------------------------------------------------ 分类

    private fun buildChips() {
        chipsRow.removeAllViews()
        Wencai.categories.forEach { (id, name) ->
            val on = id == tid
            val chip = TextView(this).apply {
                text = name
                textSize = 13.5f
                gravity = Gravity.CENTER
                setTextColor(if (on) Color.WHITE else Color.argb(158, 255, 255, 255))
                setTypeface(
                    typeface,
                    if (on) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
                )
                setPadding(dp(14), dp(7), dp(14), dp(7))
                background = rounded(
                    if (on) Color.argb(217, 10, 132, 255) else Color.argb(23, 255, 255, 255),
                    dp(15f)
                )
                setOnClickListener {
                    if (tid == id) return@setOnClickListener
                    tid = id
                    load(clear = true)
                }
            }
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.rightMargin = dp(8)
            chipsRow.addView(chip, lp)
        }
        catName.text = Wencai.categories.firstOrNull { it.first == tid }?.second ?: "全部"
    }

    // ------------------------------------------------------------ 列表

    private fun load(clear: Boolean) {
        if (loading) return
        loading = true
        if (clear) {
            page = 1
            hasMore = true
            items.clear()
            gridBox.removeAllViews()
            buildChips()
            showStatus("加载中…")
        }
        lifecycleScope.launch {
            try {
                val (vods, more) = Wencai.list(tid, page)
                hasMore = more
                appendCells(vods)
                showStatus(if (vods.isEmpty() && items.isEmpty()) "这个分类暂时没有内容" else null)
            } catch (e: Exception) {
                showStatus("接口连不上：${e.message}")
            } finally {
                loading = false
            }
        }
    }

    private fun loadMore() {
        if (loading || !hasMore) return
        loading = true
        page += 1
        lifecycleScope.launch {
            try {
                val (vods, more) = Wencai.list(tid, page)
                hasMore = more
                appendCells(vods)
            } catch (e: Exception) {
                showStatus("加载失败：${e.message}")
            } finally {
                loading = false
            }
        }
    }

    private var row: LinearLayout? = null
    private var cellWidth = 0

    private fun appendCells(vods: List<Wencai.Vod>) {
        if (vods.isEmpty()) return
        if (cellWidth == 0) {
            val w = resources.displayMetrics.widthPixels
            cellWidth = (w - dp(18) - dp(30)) / 3
        }
        val start = items.size
        vods.forEachIndexed { i, vod ->
            if ((start + i) % 3 == 0) {
                val r = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                gridBox.addView(r)
                row = r
            }
            row?.addView(posterCell(vod))
            items.add(vod)
        }
    }

    private fun posterCell(vod: Wencai.Vod): View {
        val d = resources.displayMetrics.density
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = ((5 * d).toInt()); rightMargin = ((5 * d).toInt()) }
            setPadding(0, 0, 0, ((11 * d).toInt()))
        }

        val box = FrameLayout(this)
        val cover = ShapeableImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (cellWidth * 1.5f).toInt())
            scaleType = ImageView.ScaleType.CENTER_CROP
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, dp(10f))
                .build()
            setBackgroundColor(Color.argb(20, 255, 255, 255))
            clipToOutline = true
        }
        cover.load(vod.pic.ifEmpty { null }) {
            crossfade(true)
            placeholder(Color.argb(20, 255, 255, 255))
            error(Color.argb(20, 255, 255, 255))
        }
        box.addView(cover)

        if (vod.remarks.isNotEmpty()) {
            box.addView(TextView(this).apply {
                text = vod.remarks
                setTextColor(Color.WHITE)
                textSize = 10f
                maxLines = 1
                includeFontPadding = false
                setPadding(dp(5), dp(2), dp(5), dp(2))
                background = rounded(Color.argb(178, 0, 0, 0), dp(4f))
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.START
                ).apply { leftMargin = dp(5); bottomMargin = dp(5) }
            })
        }
        cell.addView(box)

        cell.addView(TextView(this).apply {
            text = vod.name
            setTextColor(Color.argb(235, 255, 255, 255))
            textSize = 12.5f
            maxLines = 2
            includeFontPadding = false
            setPadding(0, dp(6), 0, 0)
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, (36 * d).toInt()))

        cell.setOnClickListener { openDetail(vod) }
        return cell
    }

    private fun showStatus(text: String?) {
        runOnUiThread {
            status.text = text ?: ""
            status.visibility = if (text == null) View.GONE else View.VISIBLE
        }
    }

    // ------------------------------------------------------------ 底部 tab

    private fun tabBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(Color.parseColor("#0B0B0C"), 0f)
            setPadding(0, dp(4), 0, dp(6))
        }
        val line = View(this).apply {
            setBackgroundColor(Color.argb(30, 255, 255, 255))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1, Gravity.TOP)
        }
        // 分隔线单独画在 bar 上层
        val wrap = FrameLayout(this)
        wrap.addView(bar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        wrap.addView(line)

        val tabs = listOf(
            Triple("▦", "发现", 0),
            Triple("⌕", "搜索", 1),
            Triple("⚙", "设置", 2)
        )
        for ((icon, label, idx) in tabs) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                isClickable = true
                setOnClickListener {
                    when (idx) {
                        1 -> startActivity(Intent(this@MainActivity, SearchActivity::class.java))
                        2 -> startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                    }
                }
            }
            val on = idx == 0
            col.addView(TextView(this).apply {
                text = icon
                setTextColor(if (on) Color.WHITE else Color.argb(125, 255, 255, 255))
                textSize = 19f
                gravity = Gravity.CENTER
                includeFontPadding = false
            })
            col.addView(TextView(this).apply {
                text = label
                setTextColor(if (on) Color.WHITE else Color.argb(125, 255, 255, 255))
                textSize = 11f
                gravity = Gravity.CENTER
                includeFontPadding = false
                setPadding(0, dp(2), 0, 0)
            })
            bar.addView(col)
        }
        return wrap
    }

    // ------------------------------------------------------------ 跳转

    private fun openDetail(vod: Wencai.Vod) {
        openDetailById(vod.id, vod.name, vod.pic)
    }

    private fun openDetailById(id: String, name: String, pic: String) {
        val i = Intent(this, DetailActivity::class.java)
        i.putExtra("vid", id)
        i.putExtra("name", name)
        i.putExtra("pic", pic)
        startActivity(i)
    }

    private fun rounded(color: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dp(v: Float): Float = v * resources.displayMetrics.density
}
