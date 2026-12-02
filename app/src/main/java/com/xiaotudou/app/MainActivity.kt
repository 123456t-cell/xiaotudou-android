package com.xiaotudou.app

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var recycler: RecyclerView
    private lateinit var adapter: PosterAdapter
    private lateinit var status: TextView
    private lateinit var chipRow: LinearLayout

    private var tid = "1"
    private var page = 1
    private var hasMore = true
    private var loading = false
    private var firstLoad = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0A0A"))
        }

        // 顶栏
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(8))
        }
        val title = TextView(this).apply {
            text = "小土豆"
            setTextColor(Color.WHITE)
            textSize = 21f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val search = TextView(this).apply {
            text = "  搜索  "
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = rounded(Color.parseColor("#2A2A2E"), dp(16f))
        }
        search.setOnClickListener { askKeyword() }
        header.addView(search)
        root.addView(header)

        // 分类
        val scroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(4), dp(16), dp(10))
        }
        scroll.addView(chipRow)
        root.addView(scroll)

        buildChips()

        // 列表
        recycler = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, 3)
            setPadding(dp(12), 0, dp(12), dp(80))
            clipToPadding = false
            setBackgroundColor(Color.parseColor("#0A0A0A"))
        }
        adapter = PosterAdapter { vod -> openDetail(vod) }
        recycler.adapter = adapter
        root.addView(recycler, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        status = TextView(this).apply {
            setTextColor(Color.parseColor("#888888"))
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(12))
            visibility = View.GONE
        }
        root.addView(status)

        setContentView(root)

        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0) return
                val lm = rv.layoutManager as GridLayoutManager
                if (lm.findLastVisibleItemPosition() >= adapter.itemCount - 6) loadMore()
            }
        })

        load(clear = true)
    }

    private fun buildChips() {
        chipRow.removeAllViews()
        Wencai.categories.forEach { (id, name) ->
            val chip = TextView(this).apply {
                text = name
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(7), dp(14), dp(7))
                setTextColor(if (id == tid) Color.WHITE else Color.parseColor("#B0B0B5"))
                background = rounded(
                    if (id == tid) Color.parseColor("#3B7BFF") else Color.parseColor("#1C1C20"),
                    dp(15f)
                )
                setOnClickListener {
                    if (tid == id) return@setOnClickListener
                    tid = id
                    buildChips()
                    load(clear = true)
                }
            }
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.rightMargin = dp(8)
            chipRow.addView(chip, lp)
        }
    }

    private fun load(clear: Boolean) {
        if (loading) return
        loading = true
        if (clear) {
            page = 1
            hasMore = true
            adapter.clear()
            showStatus(if (firstLoad) "加载中…" else null)
        }
        lifecycleScope.launch {
            try {
                val (vods, more) = Wencai.list(tid, page)
                hasMore = more
                if (clear && vods.isEmpty()) showStatus("这个分类暂时没有内容") else showStatus(null)
                adapter.add(vods)
            } catch (e: Exception) {
                showStatus("接口连不上：${e.message}")
            } finally {
                loading = false
                firstLoad = false
            }
        }
    }

    private fun loadMore() {
        if (loading || !hasMore) return
        page += 1
        loading = true
        showStatus("加载中…")
        lifecycleScope.launch {
            try {
                val (vods, more) = Wencai.list(tid, page)
                hasMore = more
                adapter.add(vods)
                showStatus(if (vods.isEmpty()) "没有更多了" else null)
            } catch (e: Exception) {
                showStatus("加载失败：${e.message}")
            } finally {
                loading = false
            }
        }
    }

    private fun showStatus(text: String?) {
        runOnUiThread {
            status.text = text ?: ""
            status.visibility = if (text == null) View.GONE else View.VISIBLE
        }
    }

    private fun openDetail(vod: Wencai.Vod) {
        val i = Intent(this, DetailActivity::class.java)
        i.putExtra("vid", vod.id)
        i.putExtra("name", vod.name)
        i.putExtra("pic", vod.pic)
        i.putExtra("remarks", vod.remarks)
        i.putExtra("year", vod.year)
        i.putExtra("area", vod.area)
        i.putExtra("content", vod.content)
        startActivity(i)
    }

    private fun askKeyword() {
        val input = EditText(this).apply {
            hint = "剧名"
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("搜索")
            .setView(input)
            .setPositiveButton("搜") { _, _ ->
                val kw = input.text.toString().trim()
                if (kw.isEmpty()) return@setPositiveButton
                doSearch(kw)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun doSearch(kw: String) {
        if (loading) return
        loading = true
        adapter.clear()
        showStatus("搜索「$kw」…")
        lifecycleScope.launch {
            try {
                val vods = Wencai.search(kw)
                adapter.add(vods)
                showStatus(if (vods.isEmpty()) "没搜到" else "「$kw」共 ${vods.size} 部")
            } catch (e: Exception) {
                showStatus("搜索失败：${e.message}")
            } finally {
                loading = false
            }
        }
    }

    private fun rounded(color: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dp(v: Float): Float = v * resources.displayMetrics.density
}
