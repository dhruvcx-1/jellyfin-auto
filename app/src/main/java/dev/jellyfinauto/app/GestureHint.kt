package dev.jellyfinauto.app

import android.content.Context
import android.os.Handler
import android.view.View
import android.widget.FrameLayout

/**
 * The three video gestures on the first videos (takeGestureHint), at the bottom in the panels' family: icon, what
 * to do, what it does. Never takes touches; goes after 8 s or at the first touch (the driver is trying them).
 */
internal class GestureHint(ctx: Context, private val ui: Handler) {
    val view: FrameLayout = FrameLayout(ctx).apply {
        visibility = View.GONE
        addView(android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(28), dp(16))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(PANEL_CORNER_DP).toFloat()
                setColor(PANEL_SCRIM)
            }
            GESTURE_ROWS.forEachIndexed { i, (title, text, icon) ->
                addView(android.widget.LinearLayout(ctx).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    addView(android.widget.ImageView(ctx).apply {
                        setImageResource(icon)
                        imageTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
                    }, android.widget.LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(16) })
                    addView(android.widget.LinearLayout(ctx).apply {
                        orientation = android.widget.LinearLayout.VERTICAL
                        addView(android.widget.TextView(ctx).apply {
                            setText(title)
                            setTextColor(android.graphics.Color.WHITE)
                            textSize = 20f
                            typeface = android.graphics.Typeface.DEFAULT_BOLD
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        })
                        addView(android.widget.TextView(ctx).apply {
                            setText(text)
                            setTextColor(0xB3FFFFFF.toInt())
                            textSize = 20f
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        })
                    }, android.widget.LinearLayout.LayoutParams(-2, -2))
                }, android.widget.LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) topMargin = dp(10) })
            }
        }, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(16)
            marginStart = dp(16)
            marginEnd = dp(16)
        })
    }

    private val hide = Runnable {
        view.animate().alpha(0f).setDuration(200).withEndAction { view.visibility = View.GONE }.start()
    }

    fun show() {
        view.animate().cancel()
        view.alpha = 0f
        view.translationY = view.resources.displayMetrics.density * 8
        view.visibility = View.VISIBLE
        view.animate().alpha(1f).translationY(0f).setDuration(240).setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start()
        ui.removeCallbacks(hide)
        ui.postDelayed(hide, 8000)
    }

    /** A touch on the car screen: the hint has done its job. */
    fun dismiss() {
        if (view.visibility != View.VISIBLE) return
        ui.removeCallbacks(hide)
        hide.run()
    }

    fun release() = ui.removeCallbacks(hide)
}
