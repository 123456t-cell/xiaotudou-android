package com.xiaotudou.app

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** 设置页：当前接口、内置源、观看记录、说明。视觉对齐 iOS SettingsView（List 分组）。 */
class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
    }

    private fun render() {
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
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(38), dp(38)))
        bar.addView(TextView(this).apply {
            text = "设置"
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(bar)

        val scroll = ScrollView(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(28))
        }
        scroll.addView(page)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        page.addView(section("当前接口"))
        page.addView(card {
            addView(kvRow("使用中", Source.name()))
            addView(divider())
            addView(kvRow("内置源数", "2"))
            addView(divider())
            addView(kvRow("上游", Source.host()))
        })

        page.addView(section("我的接口"))
        page.addView(card {
            addView(siteRow("文采|秒播", "https://www.sizhengxt.com", Source.mode == Source.WENCAI) {
                if (Source.mode != Source.WENCAI) {
                    Source.setMode(this@SettingsActivity, Source.WENCAI)
                    toast("已切换到 文采|秒播")
                    render()
                }
            })
            addView(divider())
            addView(siteRow("太奇|秒播", "AppV7 · 蒙太奇", Source.mode == Source.MTQ) {
                if (Source.mode != Source.MTQ) {
                    Source.setMode(this@SettingsActivity, Source.MTQ)
                    toast("已切换到 太奇|秒播")
                    render()
                }
            })
        })
        page.addView(card {
            addView(note("切换后回首页下拉一次即可生效。太奇源走 AppV7 私有协议，列表、搜索、详情与开播都在客户端本地完成。"))
        })

        page.addView(section("观看记录"))
        page.addView(card {
            addView(actionRow("清空观看记录") {
                AlertDialog.Builder(this@SettingsActivity)
                    .setMessage("清空所有观看记录？")
                    .setPositiveButton("清空") { _, _ ->
                        History.all(this@SettingsActivity).forEach {
                            History.remove(this@SettingsActivity, it.vid)
                        }
                        toast("已清空")
                    }
                    .setNegativeButton("取消", null)
                    .show()
            })
        })

        page.addView(section("说明"))
        page.addView(card {
            addView(note("全部走私有接口直连，签名与加解密都在客户端本地计算，不需要任何服务器。"))
            addView(note("弹幕取自公共弹幕库，按「剧名 + 当前集」自动匹配；字幕需要自己导入 srt / vtt / ass 文件。"))
        })

        page.addView(section("关于"))
        page.addView(card {
            addView(kvRow("版本", versionName()))
            addView(divider())
            addView(kvRow("包名", packageName))
        })

        setContentView(root)
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "-"
    } catch (e: Exception) {
        "-"
    }

    private fun section(title: String): TextView = TextView(this).apply {
        text = title
        setTextColor(Color.argb(128, 255, 255, 255))
        textSize = 12f
        setPadding(dp(4), dp(18), 0, dp(8))
    }

    private fun card(build: LinearLayout.() -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.parseColor("#141416"), dp(12f))
            build()
        }

    private fun kvRow(k: String, v: String): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addView(TextView(this@SettingsActivity).apply {
                text = k
                setTextColor(Color.WHITE)
                textSize = 13.5f
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(this@SettingsActivity).apply {
                text = v
                setTextColor(Color.argb(140, 255, 255, 255))
                textSize = 13f
                maxLines = 1
            })
        }

    private fun siteRow(name: String, api: String, active: Boolean, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(11))
            val col = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
            }
            col.addView(TextView(this@SettingsActivity).apply {
                text = name
                setTextColor(Color.WHITE)
                textSize = 14f
                includeFontPadding = false
            })
            col.addView(TextView(this@SettingsActivity).apply {
                text = api
                setTextColor(Color.argb(110, 255, 255, 255))
                textSize = 10f
                maxLines = 1
                includeFontPadding = false
                setPadding(0, dp(3), 0, 0)
            })
            addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(this@SettingsActivity).apply {
                text = if (active) "✓" else ""
                setTextColor(Color.parseColor("#0A84FF"))
                textSize = 16f
            })
            setOnClickListener { onClick() }
        }

    private fun actionRow(title: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13.5f
            setPadding(dp(14), dp(13), dp(14), dp(13))
            setOnClickListener { onClick() }
        }

    private fun note(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.argb(140, 255, 255, 255))
        textSize = 12.5f
        setLineSpacing(0f, 1.25f)
        setPadding(dp(14), dp(11), dp(14), dp(11))
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(Color.argb(16, 255, 255, 255))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
    }

    private fun toast(text: String) {
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun rounded(color: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dp(v: Float): Float = v * resources.displayMetrics.density
}
