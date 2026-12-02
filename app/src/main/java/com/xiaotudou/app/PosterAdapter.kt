package com.xiaotudou.app

import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel

/**
 * 海报卡片：2:3 封面（圆角 10、白 7% 细边）、左下角备注小标、下方固定两行剧名。
 * 对齐 iOS PosterCard。
 */
class PosterAdapter(
    private val onClick: (Wencai.Vod) -> Unit
) : RecyclerView.Adapter<PosterAdapter.VH>() {

    private val items = ArrayList<Wencai.Vod>()

    fun clear() {
        items.clear()
        notifyDataSetChanged()
    }

    fun add(list: List<Wencai.Vod>) {
        val start = items.size
        val exist = items.map { it.id }.toHashSet()
        val fresh = list.filter { !exist.contains(it.id) }
        if (fresh.isEmpty()) {
            notifyDataSetChanged()
            return
        }
        items.addAll(fresh)
        notifyItemRangeInserted(start, fresh.size)
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val ctx = parent.context
        val d = ctx.resources.displayMetrics.density
        val w = (ctx.resources.displayMetrics.widthPixels - (14 * 2 + 5 * 2 * 3) * d) / 3f

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding((5 * d).toInt(), 0, (5 * d).toInt(), (11 * d).toInt())
        }

        val box = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (w * 1.5f).toInt()
            )
        }

        val cover = ShapeableImageView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, 10f * d)
                .build()
            setBackgroundColor(Color.argb(20, 255, 255, 255))
            clipToOutline = true
        }
        box.addView(cover)

        val remark = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            textSize = 10f
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding((5 * d).toInt(), (2 * d).toInt(), (5 * d).toInt(), (2 * d).toInt())
            background = GradientDrawableBuilder.black70(ctx, 4f * d)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START
            ).apply { leftMargin = (5 * d).toInt(); bottomMargin = (5 * d).toInt() }
            visibility = android.view.View.GONE
        }
        box.addView(remark)
        root.addView(box)

        val name = TextView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (36 * d).toInt()
            )
            setTextColor(Color.argb(235, 255, 255, 255))
            textSize = 12.5f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.TOP or Gravity.START
            includeFontPadding = false
            setPadding(0, (6 * d).toInt(), 0, 0)
        }
        root.addView(name)

        return VH(root, cover, name, remark)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val vod = items[position]
        holder.name.text = vod.name
        if (vod.remarks.isEmpty()) {
            holder.remark.visibility = android.view.View.GONE
        } else {
            holder.remark.visibility = android.view.View.VISIBLE
            holder.remark.text = vod.remarks
        }
        holder.cover.load(vod.pic.ifEmpty { null }) {
            crossfade(true)
            placeholder(Color.argb(20, 255, 255, 255))
            error(Color.argb(20, 255, 255, 255))
        }
        holder.itemView.setOnClickListener { onClick(vod) }
    }

    class VH(
        itemView: LinearLayout,
        val cover: ShapeableImageView,
        val name: TextView,
        val remark: TextView
    ) : RecyclerView.ViewHolder(itemView)
}

/** 少量圆角底色，避免到处写 GradientDrawable。 */
object GradientDrawableBuilder {
    fun black70(ctx: android.content.Context, radius: Float): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.argb(178, 0, 0, 0))
            cornerRadius = radius
        }
}
