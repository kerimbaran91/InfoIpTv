package com.kerim.infoiptv.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.kerim.infoiptv.data.Item
import com.kerim.infoiptv.data.Titles

/** Horizontal row of posters; the focused poster grows and gets a white frame */
class PosterAdapter(private val onClick: (Item) -> Unit) : RecyclerView.Adapter<PosterAdapter.H>() {
    var items: List<Item> = emptyList()

    init { setHasStableIds(true) }
    override fun getItemId(position: Int) = items[position].id.toLong() * 2 + if (items[position].series) 1 else 0

    class H(root: View, val frame: FrameLayout, val img: ImageView, val ph: TextView,
            val title: TextView, val sub: TextView) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): H {
        val c = parent.context
        val w = c.dp(132); val hgt = c.dp(198)
        val root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true; isClickable = true
            clipChildren = false; clipToPadding = false
            setPadding(c.dp(6), c.dp(10), c.dp(6), c.dp(4))
            layoutParams = RecyclerView.LayoutParams(w + c.dp(12), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val frame = FrameLayout(c).apply {
            background = round(c, C.panel, 6)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            foreground = GradientDrawable().apply {
                cornerRadius = c.dpf(6f); setColor(Color.TRANSPARENT); setStroke(c.dp(3), Color.TRANSPARENT)
            }
        }
        val ph = c.tv("", 15f, C.mut, true, 4).apply { gravity = Gravity.CENTER; setPadding(c.dp(8), 0, c.dp(8), 0) }
        val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        frame.addView(ph, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
        val title = c.tv("", 14f, C.txt, true, 2)
        val sub = c.tv("", 12f, C.mut)
        root.addView(frame, lp(w, hgt))
        root.addView(title, lp(w, WRAP).apply { topMargin = c.dp(8) })
        root.addView(sub, lp(w, WRAP).apply { topMargin = c.dp(2) })
        root.setOnFocusChangeListener { _, f ->
            val s = if (f) 1.08f else 1f
            frame.animate().scaleX(s).scaleY(s).setDuration(120).start()
            (frame.foreground as GradientDrawable).setStroke(c.dp(3), if (f) Color.WHITE else Color.TRANSPARENT)
        }
        return H(root, frame, img, ph, title, sub)
    }

    override fun onBindViewHolder(h: H, position: Int) {
        val it = items[position]
        val name = Titles.display(it.name)
        h.title.text = name
        h.ph.text = name
        h.sub.text = listOf(ago(it.added), it.rating.takeIf { r -> r.isNotBlank() && r != "0" && r != "0.0" }?.let { r -> "★ $r" })
            .filter { s -> !s.isNullOrBlank() }.joinToString("  ·  ")
        if (it.cover.isNotBlank()) {
            h.img.visibility = View.VISIBLE
            h.img.load(it.cover) {
                crossfade(true); size(300, 450)
                listener(onError = { _, _ -> h.img.visibility = View.INVISIBLE })
            }
        } else { h.img.setImageDrawable(null); h.img.visibility = View.INVISIBLE }
        h.itemView.setOnClickListener { _ -> onClick(it) }
    }

    override fun getItemCount() = items.size
}
