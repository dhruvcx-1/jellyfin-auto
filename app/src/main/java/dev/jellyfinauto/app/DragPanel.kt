package dev.jellyfinauto.app

import android.content.Context
import android.view.View
import android.widget.FrameLayout

/** Centered panel while a drag seeks: target / duration, the signed jump and a track at the target. */
internal class DragPanel(ctx: Context) {
    private var time: android.widget.TextView? = null
    private var diff: android.widget.TextView? = null
    private var fill: View? = null

    val view: FrameLayout = FrameLayout(ctx).apply {
        visibility = View.GONE
        addView(android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(16), dp(28), dp(20))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(PANEL_CORNER_DP).toFloat()
                setColor(PANEL_SCRIM)
            }
            addView(android.widget.TextView(ctx).also { time = it }.apply {
                setTextColor(android.graphics.Color.WHITE)
                textSize = 32f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                fontFeatureSettings = "tnum" // digits keep their width while they change
            }, android.widget.LinearLayout.LayoutParams(-2, -2))
            addView(android.widget.TextView(ctx).also { diff = it }.apply {
                setTextColor(0xB3FFFFFF.toInt())
                textSize = 20f
                fontFeatureSettings = "tnum"
                setPadding(0, dp(2), 0, dp(12))
            }, android.widget.LinearLayout.LayoutParams(-2, -2))
            addView(FrameLayout(ctx).apply {
                setBackgroundColor(0x4DFFFFFF)
                addView(View(ctx).also { fill = it }.apply { setBackgroundColor(android.graphics.Color.WHITE) }, FrameLayout.LayoutParams(0, -1))
            }, android.widget.LinearLayout.LayoutParams(dp(240), dp(PANEL_BAR_DP)))
        }, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER))
    }

    /** Shows [targetMs] of [durationMs], with the jump from [startMs]. */
    fun show(targetMs: Long, durationMs: Long, startMs: Long) {
        val (t, d) = dragLabel(targetMs, durationMs, startMs)
        time?.text = t
        diff?.text = d
        val track = (fill?.parent as? View)?.width ?: 0
        fill?.layoutParams = fill?.layoutParams?.apply { width = (track * targetMs / durationMs).toInt() }
        view.visibility = View.VISIBLE
    }

    fun hide() {
        view.visibility = View.GONE
    }
}
