package com.kerim.infoiptv.ui

import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.kerim.infoiptv.InfoApp
import com.kerim.infoiptv.data.Xtream
import kotlinx.coroutines.launch

/** Choose which Turkish categories appear in the Turkish row (default: only domestic / yerli) */
class TrCategoriesActivity : AppCompatActivity() {
    private var series = false
    private lateinit var list: LinearLayout
    private var selected = HashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        series = intent.getBooleanExtra("series", false)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(48), dp(28), dp(48), dp(28))
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(C.bg); addView(list) })
        list.addView(tv("Türkische ${if (series) "Serien" else "Film"}-Kategorien", 26f, C.txt, true))
        list.addView(tv("Kategorien werden geladen…", 15f, C.mut, lines = 0).apply { setPadding(0, dp(8), 0, dp(12)) })
        load()
    }

    private fun load() {
        val acc = InfoApp.store.account ?: return
        lifecycleScope.launch {
            val cats = try { Xtream.categoryList(acc, series) } catch (e: Exception) { emptyMap() }
            val tr = Xtream.trCategories(cats)
            selected = HashSet(Xtream.trAllowed(cats, InfoApp.store.trCats(series)))
            list.removeViews(1, list.childCount - 1)
            if (tr.isEmpty()) {
                list.addView(tv("Keine türkischen Kategorien gefunden.", 16f, C.bad).apply { setPadding(0, dp(12), 0, 0) })
                return@launch
            }
            list.addView(tv("Mit OK an- und abhaken. Nur angehakte Kategorien erscheinen bei den türkischen ${if (series) "Serien" else "Filmen"}.",
                15f, C.mut, lines = 0).apply { setPadding(0, dp(8), 0, dp(12)) })
            val auto = list.childCount
            list.addView(row("↺  Automatisch (nur yerli)", InfoApp.store.trCats(series) == null) {
                InfoApp.store.setTrCats(series, null); MainActivity.changed = true; load()
            })
            for ((id, name) in tr) {
                lateinit var r: LinearLayout
                r = row(name, id in selected) {
                    if (!selected.remove(id)) selected.add(id)
                    InfoApp.store.setTrCats(series, selected)
                    MainActivity.changed = true
                    mark(r, id in selected)
                    // "automatic" is no longer active
                    mark(list.getChildAt(auto) as LinearLayout, false)
                }
                list.addView(r)
            }
            list.getChildAt(auto + 1)?.requestFocus()
        }
    }

    private fun row(text: String, on: Boolean, onClick: () -> Unit): LinearLayout {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true; isClickable = true
            background = focusBg(this@TrCategoriesActivity, C.panel, 6)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setOnClickListener { onClick() }
        }
        val box = tv("", 20f, C.acc, true).apply { minWidth = dp(36) }
        val t = tv(text, 17f, C.txt)
        r.addView(box); r.addView(t, lp(0, WRAP, 1f))
        r.setOnFocusChangeListener { _, f ->
            t.setTextColor(if (f) C.focusTxt else C.txt)
            box.setTextColor(if (f) C.focusTxt else C.acc)
        }
        r.layoutParams = lp(MATCH, WRAP).apply { bottomMargin = dp(4) }
        mark(r, on)
        return r
    }

    private fun mark(r: LinearLayout, on: Boolean) {
        (r.getChildAt(0) as TextView).text = if (on) "☑" else "☐"
    }
}
