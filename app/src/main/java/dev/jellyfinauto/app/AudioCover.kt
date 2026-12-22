package dev.jellyfinauto.app

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.widget.FrameLayout

/**
 * Black screen with the video's art, title and "Audio only while driving"; swallows taps.
 * Sizes in dp of [ctx]'s display: the car's virtual display.
 */
internal class AudioCover(ctx: Context) {
    private var art: android.widget.ImageView? = null
    private var title: android.widget.TextView? = null

    val view: FrameLayout = FrameLayout(ctx).apply {
        setBackgroundColor(android.graphics.Color.BLACK)
        visibility = View.GONE
        isClickable = true
        addView(
            android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                setPadding(dp(32), 0, dp(32), 0)
                addView(android.widget.ImageView(ctx).also { art = it }, android.widget.LinearLayout.LayoutParams(dp(320), dp(180)))
                addView(android.widget.TextView(ctx).also { title = it }.apply {
                    setTextColor(android.graphics.Color.WHITE)
                    textSize = 24f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    gravity = android.view.Gravity.CENTER
                    setPadding(0, dp(24), 0, dp(8))
                })
                addView(android.widget.TextView(ctx).apply {
                    setText(R.string.audio_only_moving)
                    setTextColor(0xB3FFFFFF.toInt())
                    textSize = 20f
                    gravity = android.view.Gravity.CENTER
                })
            },
            FrameLayout.LayoutParams(-1, -2, android.view.Gravity.CENTER),
        )
    }

    val shown get() = view.visibility == View.VISIBLE

    /** Shows the cover when [on], with [titleText] and [artwork]. */
    fun update(on: Boolean, titleText: String, artwork: Bitmap?) {
        view.visibility = if (on) View.VISIBLE else View.GONE
        title?.text = titleText
        // No artwork: a headphones icon in its place.
        art?.imageTintList = if (artwork != null) null else android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
        if (artwork != null) art?.setImageBitmap(artwork) else art?.setImageResource(R.drawable.ic_headphones)
    }

    /** Hides the art so the title moves up, clear of the end countdown at the bottom. */
    fun hideArt(hidden: Boolean) {
        art?.visibility = if (hidden) View.GONE else View.VISIBLE
    }
}
