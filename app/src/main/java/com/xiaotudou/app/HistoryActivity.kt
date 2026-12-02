package com.xiaotudou.app

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import coil.load
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import java.util.Locale

/** 观看记录：44×60 封面 + 剧名 / 集数 / 进度，长按删除。 */
class HistoryActivity : AppCompatActivity() {

    private lateinit var listBox: LinearLayout
    private lateinit var empty: TextView
    private lateinit var clearBtn: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(10), dp(16), dp(8))
        }
        bar.addView(TextView(this).apply {
            text = "‹"
            setTextColor(Color.WHITE)
            textSize = 26f
            gravity = Gravity.CENTER
            setPadding(0, 0, dp(8), 0)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(38), dp(38)))
        bar.addView(TextView(this).apply {
            text = "观看记录"
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        clearBtn = TextView(this).apply {
            text = "清空"
            setTextColor(Color.argb(200, 255, 255, 255))
            textSize = 13f
            setPadding(dp(8), dp(6), 0, dp(6))
            setOnClickListener { confirmClear() }
        }
        bar.addView(clearBtn)
        root.addView(bar)

        empty = TextView(this).apply {
            text = "还没有观看记录"
            setTextColor(Color.argb(115, 255, 255, 255))
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, dp(50), 0, 0)
            visibility = View.GONE
        }
        root.addView(empty)

        val scroll = ScrollView(this)
        listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(30))
        }
        scroll.addView(listBox)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        render()
    }

    private fun render() {
        listBox.removeAllViews()
        val list = History.all(this)
        clearBtn.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE

        val den = resources.displayMetrics.density
        for (h in list) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                isClickable = true
                setOnClickListener { open(h) }
                setOnLongClickListener {
                    AlertDialog.Builder(this@HistoryActivity)
                        .setMessage("删掉「${h.name}」这条记录？")
                        .setPositiveButton("删除") { _, _ ->
                            History.remove(this@HistoryActivity, h.vid)
                            render()
                        }
                        .setNegativeButton("取消", null)
                        .show()
                    true
                }
            }

            val cover = ShapeableImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams((44 * den).toInt(), (60 * den).toInt())
                scaleType = ImageView.ScaleType.CENTER_CROP
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 6f * den)
                    .build()
                setBackgroundColor(Color.argb(20, 255, 255, 255))
                clipToOutline = true
            }
            cover.load(h.pic.ifEmpty { null }) {
                crossfade(true)
                placeholder(Color.argb(20, 255, 255, 255))
                error(Color.argb(20, 255, 255, 255))
            }
            row.addView(cover)

            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((12 * den).toInt(), 0, 0, 0)
            }
            texts.addView(TextView(this).apply {
                text = h.name
                setTextColor(Color.WHITE)
                textSize = 14f
                maxLines = 1
                includeFontPadding = false
            })
            texts.addView(TextView(this).apply {
                text = "第 ${h.index + 1} 集 · ${h.epTitle}"
                setTextColor(Color.argb(153, 255, 255, 255))
                textSize = 11f
                maxLines = 1
                includeFontPadding = false
                setPadding(0, (3 * den).toInt(), 0, 0)
            })
            texts.addView(TextView(this).apply {
                text = if (h.dur > 0) "${fmt(h.pos)} / ${fmt(h.dur)}" else fmt(h.pos)
                setTextColor(Color.argb(110, 255, 255, 255))
                textSize = 10.5f
                maxLines = 1
                includeFontPadding = false
                setPadding(0, (3 * den).toInt(), 0, 0)
            })
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            listBox.addView(row)

            listBox.addView(View(this).apply {
                setBackgroundColor(Color.argb(16, 255, 255, 255))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        }
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setMessage("清空所有观看记录？")
            .setPositiveButton("清空") { _, _ ->
                val all = History.all(this)
                all.forEach { History.remove(this, it.vid) }
                render()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun open(h: History.Entry) {
        val i = Intent(this, DetailActivity::class.java)
        i.putExtra("vid", h.vid)
        i.putExtra("name", h.name)
        i.putExtra("pic", h.pic)
        startActivity(i)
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
}
