package com.xiaotudou.app

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch

class SearchActivity : AppCompatActivity() {

    private lateinit var input: EditText
    private lateinit var adapter: PosterAdapter
    private lateinit var status: TextView
    private lateinit var histBlock: LinearLayout
    private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0A0A"))
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(16), dp(8))
        }

        val back = TextView(this).apply {
            text = "‹"
            setTextColor(Color.WHITE)
            textSize = 26f
            gravity = Gravity.CENTER
            setPadding(0, 0, dp(10), 0)
            setOnClickListener { finish() }
        }
        bar.addView(back)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = rounded(Color.parseColor("#1C1C20"), dp(19f))
        }
        input = EditText(this).apply {
            hint = "搜剧名"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#7A7A80"))
            textSize = 14f
            background = null
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(0, 0, 0, 0)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    submit()
                    true
                } else false
            }
        }
        box.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val go = TextView(this).apply {
            text = "搜索"
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(Color.parseColor("#3B7BFF"), dp(17f))
            setOnClickListener { submit() }
        }
        val goLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        goLp.leftMargin = dp(8)
        bar.addView(go, goLp)

        root.addView(bar)

        histBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        root.addView(histBlock)

        val recycler = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@SearchActivity, 3)
            setPadding(dp(12), dp(4), dp(12), dp(60))
            clipToPadding = false
        }
        adapter = PosterAdapter { vod -> openDetail(vod) }
        recycler.adapter = adapter
        root.addView(recycler, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        status = TextView(this).apply {
            setTextColor(Color.parseColor("#888888"))
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(12))
        }
        root.addView(status)

        setContentView(root)
        input.requestFocus()
        refreshHist()
    }

    // ---------------------------------------------------------------- 搜索记录

    private fun loadHist(): MutableList<String> {
        val raw = getSharedPreferences("search", MODE_PRIVATE).getString("hist", "") ?: ""
        return raw.split("\n").filter { it.isNotBlank() }.toMutableList()
    }

    private fun saveHist(list: List<String>) {
        getSharedPreferences("search", MODE_PRIVATE)
            .edit()
            .putString("hist", list.take(12).joinToString("\n"))
            .apply()
    }

    private fun recordHist(kw: String) {
        val l = loadHist()
        l.remove(kw)
        l.add(0, kw)
        saveHist(l)
        refreshHist()
    }

    private fun refreshHist() {
        val list = loadHist()
        histBlock.removeAllViews()
        histBlock.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        if (list.isEmpty()) return

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(2), dp(16), dp(4))
        }
        head.addView(TextView(this).apply {
            text = "最近搜索"
            setTextColor(Color.parseColor("#888888"))
            textSize = 12f
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(TextView(this).apply {
            text = "清空"
            setTextColor(Color.parseColor("#9A9AA0"))
            textSize = 12f
            setPadding(dp(8), dp(2), 0, dp(2))
            setOnClickListener {
                saveHist(emptyList())
                refreshHist()
            }
        })
        histBlock.addView(head)

        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dp(16), 0, dp(16), dp(6))
            clipToPadding = false
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (kw in list) {
            row.addView(TextView(this).apply {
                text = kw
                setTextColor(Color.parseColor("#DDDDDD"))
                textSize = 12.5f
                maxLines = 1
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = rounded(Color.parseColor("#1A1A1E"), dp(15f))
                setOnClickListener {
                    input.setText(kw)
                    input.setSelection(kw.length)
                    submit()
                }
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(8) })
        }
        scroll.addView(row)
        histBlock.addView(scroll)
    }

    private fun submit() {
        val kw = input.text.toString().trim()
        if (kw.isEmpty() || loading) return
        loading = true
        recordHist(kw)
        adapter.clear()
        status.text = "搜索「$kw」…"
        lifecycleScope.launch {
            try {
                val vods = Source.search(kw)
                adapter.add(vods)
                status.text = if (vods.isEmpty()) "没搜到「$kw」" else "共 ${vods.size} 部"
            } catch (e: Exception) {
                status.text = "搜索失败：${e.message}"
            } finally {
                loading = false
            }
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

    private fun rounded(color: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dp(v: Float): Float = v * resources.displayMetrics.density
}

