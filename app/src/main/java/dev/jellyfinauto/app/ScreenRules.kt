package dev.jellyfinauto.app

// Car's Play/Pause: shown while media is active (video/audio loaded) or playing.
internal fun playToggleShown(mediaActive: Boolean, playing: Boolean) = playing || mediaActive

// The car's side strip: on active media, previous, next (when Jellyfin has a next item/track) and settings; else Go to and settings.
internal fun mapStrip(mediaActive: Boolean, hasNext: Boolean) =
    if (!mediaActive) listOf("goto", "settings")
    else listOfNotNull("previous", "next".takeIf { hasNext }, "settings")

// The car's strips stay up while a video is paused; the flag needs Car API 4.
internal fun stripsPinned(onVideo: Boolean, playing: Boolean, carApi: Int) = onVideo && !playing && carApi >= 4

// Android Auto's redesign (18.3+), inferred from the widest visible area.
internal fun redesign(w: Int, h: Int, widest: List<Int>?): Boolean {
    val (l, _, r, b) = widest ?: return false
    return h - b in h / 10 + 1..h / 3 || l in w / 9 + 1..w / 4 || l in w / 20 + 1..w / 4 && w - r > w / 4
}

internal fun stripsShown(w: Int, h: Int, area: List<Int>?, stable: List<Int>?, widest: List<Int>?): Boolean {
    if (area == null || stable == null || widest == null || webViewBounds(w, h, area) != listOf(0, 0, w, h)) return false
    val (l, t, r, b) = area
    val (sl, st, sr, sb) = stable
    return l >= sl && t >= st && r <= sr && b <= sb && span(area) < span(widest)
}

internal fun insideStable(area: List<Int>?, stable: List<Int>?): Boolean {
    if (area == null || stable == null) return false
    return area[0] >= stable[0] && area[1] >= stable[1] && area[2] <= stable[2] && area[3] <= stable[3]
}

internal fun stripsHidden(area: List<Int>?, stable: List<Int>?) = area != null && stable != null && area[1] < stable[1]

internal fun pageArea(redesign: Boolean, area: List<Int>?, stable: List<Int>?, idle: List<Int>?) =
    if (redesign && idle != null && insideStable(area, stable) && insideStable(area, idle)) idle else area

internal fun stripsShownOnRedesign(area: List<Int>?, stable: List<Int>?, widest: List<Int>?, h: Int): Boolean {
    if (area == null || stable == null || stripsHidden(area, stable)) return area == null || stable == null
    return area != stable || widest == null || area == widest && h - area[3] < h / 10 || stable[1] - widest[1] > h / 20
}

internal fun confirmCard(redesign: Boolean, before: List<Int>?, now: List<Int>, noCard: List<Int>) =
    now != noCard && (!redesign || before == noCard)

internal fun stripsKept(shown: Boolean, bottomBar: Boolean, pinned: Boolean, recent: Boolean) =
    shown && (!bottomBar || pinned || recent)

internal fun bottomBar(h: Int, widest: List<Int>?) = widest != null && h - widest[3] in h / 10 + 1..h / 3

internal fun collapses(playing: Boolean, onVideo: Boolean, bottomBar: Boolean, areaMoved: Boolean) =
    playing && onVideo && !bottomBar && !areaMoved

internal fun stripsOnSilent(collapsed: Boolean, pinned: Boolean) = !collapsed || pinned

internal const val COLLAPSE_AFTER_MS = 8_000L
internal const val STRIPS_MS = 10_000L

internal fun stripsOn(redesign: Boolean, hidden: Boolean, byArea: Boolean) = if (redesign) !hidden else byArea

internal fun widerArea(widest: List<Int>?, area: List<Int>?) =
    if (area == null || widest != null && span(widest) >= span(area)) widest else area

private fun span(a: List<Int>) = (a[2] - a[0]).toLong() * (a[3] - a[1])

internal fun stripsUp(byArea: Boolean, pinned: Boolean, areaEverUp: Boolean, fills: Boolean) =
    byArea || pinned && !areaEverUp && fills

internal fun stripsJs(shown: Boolean) = "document.documentElement.classList.toggle('jfa-strips',$shown)"

internal fun previousJs(hasPrevious: Boolean) = if (hasPrevious) JS_PREVIOUS else JS_RESTART

internal const val GESTURE_HINT_SESSIONS = 3
