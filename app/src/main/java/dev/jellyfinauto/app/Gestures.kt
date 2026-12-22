package dev.jellyfinauto.app

import org.json.JSONObject

// Car video gestures. Points and rects (left, top, right, bottom) are in car surface pixels.

// The host turns a double tap into onScale with factor 2 (a map zoom) and drops both taps: seconds to skip, 0 for none.
internal fun doubleTapSkip(onWatch: Boolean, scale: Float, x: Float, y: Float, player: List<Float>?): Int {
    if (!onWatch || scale != 2f || player == null) return 0
    val (l, t, r, b) = player
    if (x !in l..r || y !in t..b) return 0
    return if (x < (l + r) / 2) -10 else 10
}

// Total the bubble shows: double taps on the same side within 1 s add up.
internal fun addSkip(total: Int, at: Long, skip: Int, now: Long) =
    if (total != 0 && (total > 0) == (skip > 0) && now - at <= 1000) total + skip else skip

// Tap on the player's progress bar (null while its controls are hidden): where to seek, or null to pass the tap on.
internal fun barTapMs(x: Float, y: Float, bar: List<Float>?, durationMs: Long): Long? {
    if (bar == null || durationMs <= 0) return null
    val (l, t, r, b) = bar
    if (x !in l..r || y !in t..b) return null
    return ((x - l) / (r - l) * durationMs).toLong()
}

// A drag seeks when it starts mostly sideways on a video with a known duration; otherwise it scrolls the page.
internal fun dragSeeks(onWatch: Boolean, durationMs: Long, dx: Float, dy: Float) =
    onWatch && durationMs > 0 && kotlin.math.abs(dx) > kotlin.math.abs(dy)

// The player's width is the whole video; [fingerDx] is positive to the right.
internal fun dragTargetMs(startMs: Long, fingerDx: Float, width: Float, durationMs: Long) =
    (startMs + fingerDx / width * durationMs).toLong().coerceIn(0L, durationMs)

// "target / duration" and the signed difference from where the drag started.
internal fun dragLabel(targetMs: Long, durationMs: Long, startMs: Long): Pair<String, String> {
    val diff = targetMs / 1000 - startMs / 1000
    return "${clock(targetMs / 1000)} / ${clock(durationMs / 1000)}" to (if (diff < 0) "-" else "+") + clock(kotlin.math.abs(diff))
}

// Player and progress bar in surface px, the main media element's duration and time; read from the page when a gesture lands.
internal class Geometry(val player: List<Float>?, val bar: List<Float>?, val durationMs: Long, val positionMs: Long)

/** [json] from JS_GEOMETRY (page px) in surface px: times [density], from the WebView's corner [left], [top]. */
internal fun parseGeometry(json: String?, density: Float, left: Int, top: Int): Geometry {
    val o = runCatching { JSONObject(json ?: return@runCatching null) }.getOrNull() ?: JSONObject()
    fun rect(k: String) = o.optJSONArray(k)?.let { a -> List(4) { (a.getDouble(it) * density).toFloat() + if (it % 2 == 0) left else top } }
    return Geometry(rect("p"), rect("b"), (o.optDouble("d", 0.0) * 1000).toLong(), (o.optDouble("t", 0.0) * 1000).toLong())
}

internal const val FLING_GAIN = 1f

// After a drag the host sends the finger's speed (onFling, px/s): vertical fling speed (positive down), 0 for none.
internal fun pageFlingY(dragSeeking: Boolean?, sumX: Float, sumY: Float, lastDy: Float, velocityY: Float): Int =
    if (dragSeeking == true || sumY <= sumX) 0
    else (kotlin.math.abs(velocityY) * FLING_GAIN * kotlin.math.sign(lastDy)).toInt()

internal fun recentDy(recent: Float, distanceY: Float) = recent / 2 + distanceY

internal const val LIFT_MIN_SPEED = 500f
internal const val LIFT_MAX_SPEED = 8000f
internal const val LIFT_MIN_DELAY = 40L
internal const val LIFT_MAX_DELAY = 100L

internal fun liftDelay(times: List<Long>): Long {
    if (times.size < 3) return LIFT_MAX_DELAY
    val gap = times.takeLast(10).zipWithNext { a, b -> b - a }.max()
    return if (gap < 5) LIFT_MAX_DELAY else (gap * 3 / 2).coerceIn(LIFT_MIN_DELAY, LIFT_MAX_DELAY)
}

internal fun dragVelocity(times: List<Long>, dys: List<Float>): Float {
    if (times.size < 2) return 0f
    var first = times.indexOfFirst { it >= times.last() - 100 }.coerceAtMost(times.size - 2)
    while (first > 0 && times.last() - times[first] < 30) first--
    val ms = times.last() - times[first]
    return if (ms <= 0) 0f
    else (dys.subList(first + 1, dys.size).sum() * 1000 / ms).coerceIn(-LIFT_MAX_SPEED, LIFT_MAX_SPEED)
}
