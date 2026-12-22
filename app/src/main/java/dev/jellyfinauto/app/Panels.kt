package dev.jellyfinauto.app

import android.view.View

// Corners, background and progress bar of the car's panels (drag, end countdown, turn card): one look. The background
// keeps white text above 12:1 even over a white video frame.
internal const val PANEL_CORNER_DP = 16
// dp in px of this view's display (the car's virtual display for car overlays).
internal fun View.dp(n: Int) = (n * resources.displayMetrics.density).toInt()
internal const val PANEL_BAR_DP = 6
internal const val PANEL_SCRIM = 0xCC000000.toInt()
