package com.kerim.infoiptv.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

object C {
    // TiviMate design language (same values as TiviTV)
    val bg = Color.parseColor("#131619")
    val panel = Color.parseColor("#232629")
    val panel2 = Color.parseColor("#333639")
    val line = Color.parseColor("#313336")
    val txt = Color.parseColor("#FFFFFF")
    val mut = Color.parseColor("#A7A8A9")
    val acc = Color.parseColor("#2196F3")
    val focus = Color.parseColor("#E0E2E4")
    val focusTxt = Color.parseColor("#000000")
    val sel = Color.parseColor("#272A2D")
    val warn = Color.parseColor("#F0A03C")
    val bad = Color.parseColor("#E5534B")
    val good = Color.parseColor("#4CAF50")
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density

fun round(ctx: Context, color: Int, r: Int = 10): GradientDrawable =
    GradientDrawable().apply { setColor(color); cornerRadius = ctx.dpf(r.toFloat()) }

/** Light focus bar like in TiviMate */
fun focusBg(ctx: Context, normal: Int = Color.TRANSPARENT, r: Int = 6): Drawable {
    val s = StateListDrawable()
    val f = round(ctx, C.focus, r)
    s.addState(intArrayOf(android.R.attr.state_focused), f)
    s.addState(intArrayOf(android.R.attr.state_pressed), f)
    s.addState(intArrayOf(), if (normal == Color.TRANSPARENT) ColorDrawable(Color.TRANSPARENT) else round(ctx, normal, r))
    return s
}

/** Text that turns black on the light focus bar */
fun focusText(normal: Int = C.txt) = ColorStateList(
    arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf(android.R.attr.state_pressed), intArrayOf()),
    intArrayOf(C.focusTxt, C.focusTxt, normal)
)

fun Context.tv(text: String = "", size: Float = 16f, color: Int = C.txt, bold: Boolean = false, lines: Int = 1): TextView =
    TextView(this).apply {
        this.text = text; textSize = size; setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        if (lines > 0) { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
    }

fun Context.button(text: String, onClick: () -> Unit): TextView = tv(text, 17f, C.txt, true).apply {
    isFocusable = true; isClickable = true
    background = focusBg(this@button, C.panel2, 6)
    setTextColor(focusText())
    setPadding(dp(22), dp(13), dp(22), dp(13))
    gravity = Gravity.CENTER
    setOnClickListener { onClick() }
}

fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.progressBar(): ProgressBar =
    ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000
        progressTintList = ColorStateList.valueOf(C.acc)
        progressBackgroundTintList = ColorStateList.valueOf(C.line)
    }

private val dayFmt = java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale.GERMANY)

/** "Heute", "Gestern", "vor 3 Tagen", "12.11.2026" */
fun ago(unixSec: Long): String {
    if (unixSec <= 0) return ""
    val cal = java.util.Calendar.getInstance()
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0)
    val today = cal.timeInMillis
    val t = unixSec * 1000
    return when {
        t >= today -> "Heute"
        t >= today - 86_400_000L -> "Gestern"
        t >= today - 6 * 86_400_000L -> "vor ${((today - t) / 86_400_000L) + 1} Tagen"
        else -> dayFmt.format(java.util.Date(t))
    }
}

fun date(unixSec: Long): String = dayFmt.format(java.util.Date(unixSec * 1000))
