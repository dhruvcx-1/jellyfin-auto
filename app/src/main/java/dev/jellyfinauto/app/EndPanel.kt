package dev.jellyfinauto.app

import android.content.Context
import android.view.View
import android.widget.FrameLayout

/**
 * Centered panel at the end of a video (spec video-end): "Voltando para Início" and a bar emptying in 5 s; same
 * family as the drag panel. Never takes touches: a tap reaches the screen's onClick, which goes at once.
 */
internal class EndPanel(ctx: Context) {
    private var panel: View? = null
    private var text: android.widget.TextView? = null
    private var fill: View? = null

    val view: FrameLayout = FrameLayout(ctx).apply {
        visibility = View.GONE
        addView(android.widget.LinearLayout(ctx).also { panel = it }.apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(16), dp(28), dp(20))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(PANEL_CORNER_DP).toFloat()
                setColor(PANEL_SCRIM)
            }
            addView(android.widget.TextView(ctx).also { text = it }.apply {
                setTextColor(android.graphics.Color.WHITE)
                textSize = 24f
                gravity = android.view.Gravity.CENTER
                maxLines = 2
                maxWidth = dp(420)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }, android.widget.LinearLayout.LayoutParams(-2, -2))
            // What the tap does (onClick goes at once): otherwise nothing on screen says it.
            addView(android.widget.TextView(ctx).apply {
                setText(R.string.going_home_tap)
                setTextColor(0xB3FFFFFF.toInt())
                textSize = 20f
                gravity = android.view.Gravity.CENTER
                maxLines = 2 // "Коснитесь, чтобы перейти сейчас" is 2.4x the English
                maxWidth = dp(420)
                setPadding(0, dp(2), 0, dp(12))
            }, android.widget.LinearLayout.LayoutParams(-2, -2))
            addView(FrameLayout(ctx).apply {
                setBackgroundColor(0x4DFFFFFF)
                addView(View(ctx).also { fill = it }.apply { setBackgroundColor(android.graphics.Color.WHITE) }, FrameLayout.LayoutParams(-1, -1))
            }, android.widget.LinearLayout.LayoutParams(dp(240), dp(PANEL_BAR_DP)))
        }, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER))
    }

    fun setText(s: String) {
        text?.text = s
    }

    /** Fades in with the bar emptying over 5 s. */
    fun show() {
        fill?.run {
            animate().cancel()
            // The track's fixed width: the panel may never have been laid out yet (GONE), so width can still be 0.
            pivotX = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) 240 * resources.displayMetrics.density else 0f
            scaleX = 1f
            animate().scaleX(0f).setDuration(5000).setInterpolator(android.view.animation.LinearInterpolator()).start()
        }
        view.alpha = 0f
        view.visibility = View.VISIBLE
        view.animate().alpha(1f).setDuration(200).start()
    }

    fun hide() {
        fill?.animate()?.cancel()
        view.visibility = View.GONE
    }

    /** At the bottom over the audio-only cover ([overCover]), centered otherwise. */
    fun place(overCover: Boolean) {
        val panel = panel ?: return
        panel.layoutParams = FrameLayout.LayoutParams(-2, -2,
            if (overCover) android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL else android.view.Gravity.CENTER).apply {
            if (overCover) bottomMargin = (8 * panel.resources.displayMetrics.density).toInt()
        }
    }
}
