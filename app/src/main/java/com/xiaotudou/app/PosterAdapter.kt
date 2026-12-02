package com.xiaotudou.app

import android.graphics.Color
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel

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
        val density = ctx.resources.displayMetrics.density
        val one = (ctx.resources.displayMetrics.widthPixels - (24 + 16) * density) / 3f

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setPadding(
                (4 * density).toInt(), (4 * density).toInt(),
                (4 * density).toInt(), (10 * density).toInt()
            )
        }

        val cover = ShapeableImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (one * 1.45f).toInt())
            scaleType = ImageView.ScaleType.CENTER_CROP
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, 10f * density)
                .build()
            setBackgroundColor(Color.parseColor("#1A1A1E"))
        }
        root.addView(cover)

        val name = TextView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setTextColor(Color.WHITE)
            textSize = 12.5f
            maxLines = 2
            setPadding(0, (7 * density).toInt(), 0, 0)
            includeFontPadding = false
        }
        root.addView(name)

        val remark = TextView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setTextColor(Color.parseColor("#7C7C82"))
            textSize = 11f
            maxLines = 1
            setPadding(0, (2 * density).toInt(), 0, 0)
            includeFontPadding = false
        }
        root.addView(remark)

        return VH(root, cover, name, remark)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val vod = items[position]
        holder.name.text = vod.name
        holder.remark.text = vod.remarks
        holder.cover.load(vod.pic.ifEmpty { null }) {
            crossfade(true)
            placeholder(Color.parseColor("#1A1A1E"))
            error(Color.parseColor("#1A1A1E"))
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
