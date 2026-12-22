package dev.jellyfinauto.app

import android.content.Context
import android.content.SharedPreferences

// Turn-by-turn from Waze or Google Maps: Android Auto hides their turn card while this (navigation-category) app is in
// front, so the next turn is read from their ongoing navigation notification and drawn over the car screen.
internal val NAV_APPS = setOf("com.waze", "com.google.android.apps.maps")

// [icon] is the notification's large icon (Maps' turn arrow); Waze has none, so the words pick one (maneuverOf).
// [app] is the package that posted it, shown as a badge on the maneuver icon.
internal data class NavInstruction(val distance: String, val maneuver: String, val icon: android.graphics.drawable.Icon? = null, val app: String = "")

internal fun navInstruction(pkg: String, category: String?, title: CharSequence?, text: CharSequence?): NavInstruction? {
    if (pkg !in NAV_APPS || category != "navigation") return null
    val d = title?.toString()?.trim().orEmpty()
    val m = text?.toString()?.trim().orEmpty()
    if (d.isEmpty() && m.isEmpty()) return null
    // Maps puts the instruction in the title before the first turn ("Siga em direção à ..."): not a distance.
    if (d.isNotEmpty() && !NAV_DISTANCE.matches(d)) return NavInstruction("", listOf(d, m).filter { it.isNotEmpty() }.joinToString(", "))
    return NavInstruction(d, m)
}

// "10 m", "1,2 km", "0.5 mi", "½ mi", "٢٠٠ م": a digit or a fraction first, at most 12 characters.
private val NAV_DISTANCE = Regex("""[\p{Nd}¼½¾].{0,11}""")

// Navigation notifications still posted, by key; the last posted one shows (Waze and Maps both navigating).
internal class NavFeed {
    private val posted = LinkedHashMap<String, NavInstruction>()
    fun post(key: String, i: NavInstruction) {
        posted.remove(key) // re-insert: an update makes it the latest
        posted[key] = i
    }
    fun remove(key: String) = posted.remove(key)
    fun clear() = posted.clear()
    val current get() = posted.values.lastOrNull()
}

// Phone switch state on screen: stored on and access granted (stored on without access does nothing).
internal fun navSwitchShown(stored: Boolean, access: Boolean) = stored && access

internal fun navToShow(prefs: SharedPreferences, feed: NavFeed) = if (flag(prefs, "navOverlay")) feed.current else null

// Filled by NavListener, read by the car screen; both run on the main thread.
internal val navFeed = NavFeed()
internal var onNavChanged: (() -> Unit)? = null

/** Reads the navigation notifications of NAV_APPS into [navFeed]; Android runs it once notification access is granted. */
class NavListener : android.service.notification.NotificationListenerService() {
    override fun onListenerConnected() {
        runCatching { activeNotifications }.getOrNull()?.forEach(::onNotificationPosted)
    }

    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification) {
        val n = sbn.notification
        val i = navInstruction(
            sbn.packageName, n.category,
            n.extras.getCharSequence(android.app.Notification.EXTRA_TITLE), n.extras.getCharSequence(android.app.Notification.EXTRA_TEXT),
        )
        // An update that is no longer an instruction ends it, like a removal.
        if (i == null) navFeed.remove(sbn.key) ?: return else navFeed.post(sbn.key, i.copy(icon = n.getLargeIcon(), app = sbn.packageName))
        onNavChanged?.invoke()
    }

    override fun onNotificationRemoved(sbn: android.service.notification.StatusBarNotification) {
        if (navFeed.remove(sbn.key) != null) onNavChanged?.invoke()
    }

    // Access revoked (or the listener unbound): no more updates, so nothing stale stays on screen.
    override fun onListenerDisconnected() {
        navFeed.clear()
        onNavChanged?.invoke()
    }
}

internal fun Context.navAccess() = getSystemService(android.app.NotificationManager::class.java)
    .isNotificationListenerAccessGranted(android.content.ComponentName(this, NavListener::class.java))

internal enum class Maneuver { ARRIVE, ROUNDABOUT, U_TURN, KEEP_LEFT, KEEP_RIGHT, LEFT, RIGHT, STRAIGHT }

// Words per maneuver in the app's 7 languages (the text is in Waze's or Maps' language). Checked in this order:
// a roundabout text also says "exit", a keep/exit text also says the side.
// ponytail: keyword guess; Maps' own arrow wins when the notification has one, unknown wording falls back to straight
// Whole words only, so a street name or a passing word does not pick the icon ("Rua do Retorno", "When you turn left",
// "вокруг квартала"). \b is spelled out with letter classes: Android's ICU rejects the (?U) flag the JVM needs for a
// Unicode \b, and a bad pattern here crashes the whole app at class load.
private val WORD_EDGE = "(?:(?<![\\p{L}\\p{N}])(?=[\\p{L}\\p{N}])|(?<=[\\p{L}\\p{N}])(?![\\p{L}\\p{N}]))"
private fun words(p: String) = Regex(p.replace("\\b", WORD_EDGE))
private val NAV_WORDS = listOf(
    Maneuver.ARRIVE to words("\\bchegou\\b|chegada ao destino|\\barriv|\\bllegado\\b|\\bllegada\\b|\\barrivat|\\barrivé|прибыли|прибытие|وصلت"),
    Maneuver.ROUNDABOUT to words("rotat[óo]ria|\\brotunda|roundabout|traffic circle|\\brotonda|glorieta|rond-point|кругов|по кругу|кольц|دوار"),
    Maneuver.U_TURN to words("fa[çc]a o retorno|\\bretorne\\b|meia.volta|\\bu.?turn\\b|cambio de sentido|vuelta en u|demi-tour|inversione|\\binverti|развернит|разворот|للخلف|استدر"),
)
private val KEEP_WORDS = words("mantenha|sa[íi]da|\\bsaia\\b|\\bkeep\\b|\\bexit\\b|\\bramp|mant[eé]n|salida|restez|serrez|sortie|tieni|uscita|держит|съезд|ابق|الزم|مخرج")
private val LEFT_WORDS = words("esquerda|\\bleft\\b|izquierda|gauche|sinistra|налево|левее|влево|слева|левой|يسار")
private val RIGHT_WORDS = words("direita|\\bright\\b|derecha|droite|destra|направо|правее|вправо|справа|правой|يمين")

internal fun maneuverOf(text: String): Maneuver {
    val t = text.lowercase()
    NAV_WORDS.firstOrNull { it.second.containsMatchIn(t) }?.let { return it.first }
    // Two sides in one text ("left, then right"): the first is the turn coming up.
    val left = LEFT_WORDS.find(t)?.range?.first ?: Int.MAX_VALUE
    val right = RIGHT_WORDS.find(t)?.range?.first ?: Int.MAX_VALUE
    if (left == right) return Maneuver.STRAIGHT
    val keep = KEEP_WORDS.containsMatchIn(t)
    return when {
        left < right -> if (keep) Maneuver.KEEP_LEFT else Maneuver.LEFT
        else -> if (keep) Maneuver.KEEP_RIGHT else Maneuver.RIGHT
    }
}

internal fun maneuverIcon(m: Maneuver) = when (m) {
    Maneuver.ARRIVE -> R.drawable.ic_flag
    Maneuver.ROUNDABOUT -> R.drawable.ic_roundabout_right
    Maneuver.U_TURN -> R.drawable.ic_u_turn_left
    Maneuver.KEEP_LEFT -> R.drawable.ic_turn_slight_left
    Maneuver.KEEP_RIGHT -> R.drawable.ic_turn_slight_right
    Maneuver.LEFT -> R.drawable.ic_turn_left
    Maneuver.RIGHT -> R.drawable.ic_turn_right
    Maneuver.STRAIGHT -> R.drawable.ic_straight
}
