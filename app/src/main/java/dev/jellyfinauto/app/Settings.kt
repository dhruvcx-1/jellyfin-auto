package dev.jellyfinauto.app

import android.content.Context
import android.content.SharedPreferences

// Settings, shared by the car's SettingsScreen and the phone's SettingsActivity.
internal class Choice(val key: String, val title: Int, val options: Map<String, Int>, val default: String)
internal class Flag(val key: String, val title: Int, val default: Boolean = true)

internal val SPEED = Choice(
    "speed", R.string.speed_title,
    linkedMapOf(
        "0.75" to R.string.speed_075, "1" to R.string.speed_normal, "1.25" to R.string.speed_125,
        "1.5" to R.string.speed_150, "1.75" to R.string.speed_175, "2" to R.string.speed_200,
    ),
    "1",
)

// Keys are Jellyfin Web hash routes appended to the resolved client URL (not hardcoded to /web).
internal val HOME_PAGE = Choice(
    "home", R.string.home_title,
    linkedMapOf(
        "home" to R.string.home_home,
        "home?tab=1" to R.string.favorites,
        "search" to R.string.search,
    ),
    "home",
)

internal val TEXT_ZOOM = Choice(
    "textZoom", R.string.text_size_title,
    linkedMapOf("100" to R.string.zoom_100, "115" to R.string.zoom_115, "130" to R.string.zoom_130, "150" to R.string.zoom_150),
    "115",
)

// Keys are CSS object-fit values applied to Jellyfin's <video> player.
internal val ASPECT = Choice(
    "aspect", R.string.aspect_title,
    linkedMapOf("contain" to R.string.aspect_fit, "cover" to R.string.aspect_fill, "fill" to R.string.aspect_stretch),
    "contain",
)

internal val CHOICES = listOf(SPEED, ASPECT, HOME_PAGE, TEXT_ZOOM)

internal val FLAGS = listOf(
    Flag("audioWhileMoving", R.string.flag_audio_while_moving, default = false),
    Flag("fullscreen", R.string.flag_fullscreen, default = false),
    Flag("background", R.string.flag_background, default = true),
    Flag("navOverlay", R.string.flag_nav_overlay, default = true),
    Flag("resumeOnReconnect", R.string.flag_resume_on_reconnect, default = false),
)

// Car settings (setting key, icon), in order.
internal val CAR_SETTINGS = listOf(
    SPEED.key to R.drawable.ic_speed,
    ASPECT.key to R.drawable.ic_aspect_ratio,
    "navOverlay" to R.drawable.ic_navigation,
    "resumeOnReconnect" to R.drawable.ic_history,
)

// Phone settings layout: group title -> setting keys, in order.
internal val PHONE_GROUPS = listOf(
    R.string.group_playback to listOf("speed", "aspect", "fullscreen"),
    R.string.group_car to listOf("audioWhileMoving", "background", "navOverlay", "home", "resumeOnReconnect", "textZoom"),
)

internal val SETTING_ICONS = mapOf(
    "speed" to R.drawable.ic_speed,
    "aspect" to R.drawable.ic_aspect_ratio,
    "fullscreen" to R.drawable.ic_fullscreen,
    "audioWhileMoving" to R.drawable.ic_headphones,
    "background" to R.drawable.ic_picture_in_picture_alt,
    "home" to R.drawable.ic_home,
    "textZoom" to R.drawable.ic_format_size,
    "navOverlay" to R.drawable.ic_navigation,
    "resumeOnReconnect" to R.drawable.ic_history,
)

internal val SWITCH_SUMMARIES = mapOf(
    "audioWhileMoving" to R.string.summary_audio_while_moving,
    "fullscreen" to R.string.summary_fullscreen,
    "background" to R.string.summary_background,
    "navOverlay" to R.string.summary_nav_overlay,
    "resumeOnReconnect" to R.string.summary_resume_on_reconnect,
)

internal fun Context.label(c: Choice, key: String) = getString(c.options.getValue(key))

internal fun prefs(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
internal fun choice(prefs: SharedPreferences, c: Choice) = prefs.getString(c.key, null)?.takeIf { it in c.options } ?: c.default
internal fun setChoice(prefs: SharedPreferences, c: Choice, v: String) {
    if (v in c.options) prefs.edit().putString(c.key, v).apply()
}
internal fun flag(prefs: SharedPreferences, key: String) =
    prefs.getBoolean(key, FLAGS.find { it.key == key }?.default ?: true)
internal fun setFlag(prefs: SharedPreferences, key: String, on: Boolean) = prefs.edit().putBoolean(key, on).apply()

// Cycles aspect mode (Fit -> Fill -> Stretch -> Fit) and saves it.
internal fun nextAspect(prefs: SharedPreferences): String {
    val keys = ASPECT.options.keys.toList()
    return keys[(keys.indexOf(choice(prefs, ASPECT)) + 1) % keys.size].also { setChoice(prefs, ASPECT, it) }
}

// Home URL: default "home" uses the user's entry URL so server-side redirects pick the right client (e.g. /remux or /web).
internal fun homeUrl(prefs: SharedPreferences): String {
    val entry = savedClientUrl(prefs)
    if (entry.isEmpty()) return ""
    val route = choice(prefs, HOME_PAGE)
    return if (route == "home") entry else jellyfinWebUrl(activeClientUrl(prefs), route)
}

// Page the car screen opens on: the last page shown in this process, else the configured Jellyfin home page.
internal fun startUrl(prefs: SharedPreferences, lastPage: String) =
    lastPage.ifEmpty { homeUrl(prefs) }

// Home button label (string id).
internal fun homeLabel(prefs: SharedPreferences) = HOME_PAGE.options.getValue(choice(prefs, HOME_PAGE))

internal fun choice(ctx: Context, c: Choice) = choice(prefs(ctx), c)
internal fun setChoice(ctx: Context, c: Choice, v: String) = setChoice(prefs(ctx), c, v)
internal fun flag(ctx: Context, key: String) = flag(prefs(ctx), key)
internal fun setFlag(ctx: Context, key: String, on: Boolean) = setFlag(prefs(ctx), key, on)
