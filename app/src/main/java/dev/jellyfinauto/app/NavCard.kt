package dev.jellyfinauto.app

import android.content.Context
import android.view.View
import android.widget.FrameLayout

/** Next-turn card, same family as the drag panel: maneuver icon, distance big, maneuver text below. Never takes touches. */
internal class NavCard(ctx: Context) {
    private var card: View? = null
    private var icon: android.widget.ImageView? = null
    private var badge: android.widget.ImageView? = null
    private var distance: android.widget.TextView? = null
    private var text: android.widget.TextView? = null
    // Maneuver text on screen: only a new maneuver animates; the distance ticking down does not.
    private var shown: String? = null

    val view: FrameLayout = FrameLayout(ctx).apply {
        visibility = View.GONE
        addView(android.widget.LinearLayout(ctx).also { card = it }.apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(14), dp(12), dp(20), dp(14))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(PANEL_CORNER_DP).toFloat()
                setColor(PANEL_SCRIM)
            }
            elevation = dp(4).toFloat()
            addView(FrameLayout(ctx).apply {
                addView(android.widget.ImageView(ctx).also { icon = it }, FrameLayout.LayoutParams(dp(72), dp(72)))
                // Source badge: 26 dp app icon in a 2 dp ring of the card's color, so it reads apart from the arrow.
                addView(android.widget.ImageView(ctx).also { badge = it }.apply {
                    visibility = View.GONE
                    setPadding(dp(2), dp(2), dp(2), dp(2))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(0xFF000000.toInt())
                    }
                }, FrameLayout.LayoutParams(dp(30), dp(30), android.view.Gravity.BOTTOM or android.view.Gravity.END))
                // Inside the icon's box: the card clips anything past it (a negative margin cut the badge).
            }, android.widget.LinearLayout.LayoutParams(dp(72), dp(72)).apply {
                marginEnd = dp(14)
            })
            addView(android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                addView(android.widget.TextView(ctx).also { distance = it }.apply {
                    setTextColor(android.graphics.Color.WHITE)
                    textSize = 32f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    fontFeatureSettings = "tnum" // the distance counts down without the card twitching
                    includeFontPadding = false
                    maxLines = 1
                })
                addView(android.widget.TextView(ctx).also { text = it }.apply {
                    setTextColor(0xDEFFFFFF.toInt())
                    textSize = 20f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    maxWidth = dp(290) // two lines of 20 sp at the width 18 sp had
                    setPadding(0, dp(2), 0, 0)
                })
            }, android.widget.LinearLayout.LayoutParams(-2, -2))
        // Start corner: top right in right-to-left languages, where reading begins.
        }, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.START).apply {
            marginStart = dp(12)
            topMargin = dp(12)
        })
    }

    /** Shows or updates [turn], with [badgeIcon] on the maneuver icon's corner, or hides the card when null. */
    fun show(turn: NavInstruction?, badgeIcon: android.graphics.drawable.Drawable?) {
        if (turn == null) {
            if (view.visibility == View.VISIBLE) view.animate().alpha(0f).setDuration(150).withEndAction { view.visibility = View.GONE }.start()
            shown = null
            return
        }
        distance?.text = turn.distance
        distance?.visibility = if (turn.distance.isEmpty()) View.GONE else View.VISIBLE
        text?.text = turn.maneuver
        text?.visibility = if (turn.maneuver.isEmpty()) View.GONE else View.VISIBLE
        val arrow = turn.icon
        // Maps' arrow is a one-color glyph tinted black (seen on the phone): white, like the app's own icons.
        icon?.imageTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
        if (arrow != null) icon?.setImageIcon(arrow) else icon?.setImageResource(maneuverIcon(maneuverOf(turn.maneuver)))
        badge?.setImageDrawable(badgeIcon)
        badge?.visibility = if (badgeIcon == null) View.GONE else View.VISIBLE
        val ease = android.view.animation.DecelerateInterpolator(2f)
        if (view.visibility == View.VISIBLE) {
            view.animate().cancel() // a hide still fading out (a quick remove + post) would end GONE
            view.alpha = 1f
        }
        if (view.visibility != View.VISIBLE) {
            view.animate().cancel()
            view.alpha = 0f
            view.visibility = View.VISIBLE
            card?.translationY = -card!!.resources.displayMetrics.density * 8
            view.animate().alpha(1f).setDuration(200).setInterpolator(ease).start()
            card?.animate()?.translationY(0f)?.setDuration(240)?.setInterpolator(ease)?.start()
        } else if (turn.maneuver != shown) card?.run {
            scaleX = 0.96f
            scaleY = 0.96f
            pivotX = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) width.toFloat() else 0f // grows from its corner
            pivotY = 0f
            animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(ease).start()
        }
        shown = turn.maneuver
    }
}
