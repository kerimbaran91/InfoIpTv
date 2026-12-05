package com.kerim.infoiptv.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kerim.infoiptv.data.Item
import com.kerim.infoiptv.data.Xtream

/** Filme or Serien: Turkish on top, German below */
class CategoryActivity : AppCompatActivity() {
    private var series = false
    private val trAd = PosterAdapter { open(it) }
    private val deAd = PosterAdapter { open(it) }
    private lateinit var trHead: TextView
    private lateinit var deHead: TextView
    private lateinit var trRow: RecyclerView
    private lateinit var deRow: RecyclerView
    private lateinit var status: TextView
    private var focused = false
    private val listener = { runOnUiThread { show() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        series = intent.getBooleanExtra("series", false)
        val word = if (series) "Serien" else "Filme"

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(40), dp(22), dp(40), dp(24))
            clipChildren = false; clipToPadding = false
        }
        body.addView(tv("Neue $word", 26f, C.txt, true))
        status = tv("", 15f, C.mut, lines = 2).apply { setPadding(0, dp(6), 0, 0) }
        body.addView(status)

        trHead = tv("Türkische $word", 20f, C.txt, true).apply { setPadding(0, dp(14), 0, 0) }
        body.addView(trHead)
        trRow = row(trAd)
        body.addView(trRow, lp(MATCH, WRAP))

        deHead = tv("Deutsche $word", 20f, C.txt, true).apply { setPadding(0, dp(12), 0, 0) }
        body.addView(deHead)
        deRow = row(deAd)
        body.addView(deRow, lp(MATCH, WRAP))

        setContentView(ScrollView(this).apply {
            setBackgroundColor(C.bg); isFillViewport = true; clipChildren = false; addView(body)
        })
        if (Data.lists == null) Data.lists = Xtream.loadCache(this)
        show()
    }

    override fun onStart() { super.onStart(); Data.listeners.add(listener); show() }
    override fun onStop() { Data.listeners.remove(listener); super.onStop() }

    private fun row(ad: PosterAdapter) = RecyclerView(this).apply {
        layoutManager = LinearLayoutManager(this@CategoryActivity, LinearLayoutManager.HORIZONTAL, false)
        adapter = ad
        clipChildren = false; clipToPadding = false
        setPadding(0, 0, dp(40), 0)
        itemAnimator = null
        descendantFocusability = RecyclerView.FOCUS_AFTER_DESCENDANTS
    }

    private fun show() {
        val l = Data.lists
        val tr = l?.of(series, "tr") ?: emptyList()
        val de = l?.of(series, "de") ?: emptyList()
        trAd.items = tr; trAd.notifyDataSetChanged()
        deAd.items = de; deAd.notifyDataSetChanged()
        trHead.visibility = if (tr.isEmpty()) View.GONE else View.VISIBLE
        trRow.visibility = trHead.visibility
        deHead.visibility = if (de.isEmpty()) View.GONE else View.VISIBLE
        deRow.visibility = deHead.visibility
        status.text = when {
            Data.loading && tr.isEmpty() && de.isEmpty() -> "Wird geladen…"
            Data.loading -> "Wird aktualisiert…"
            tr.isEmpty() && de.isEmpty() -> Data.error ?: "Keine türkischen oder deutschen ${if (series) "Serien" else "Filme"} gefunden."
            else -> ""
        }
        status.visibility = if (status.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        if (!focused && (tr.isNotEmpty() || de.isNotEmpty())) {
            focused = true
            val r = if (tr.isNotEmpty()) trRow else deRow
            r.post { r.layoutManager?.findViewByPosition(0)?.requestFocus() }
        }
    }

    private fun open(it: Item) {
        startActivity(Intent(this, DetailActivity::class.java).putExtra("item", it.toJson().toString()))
    }
}
