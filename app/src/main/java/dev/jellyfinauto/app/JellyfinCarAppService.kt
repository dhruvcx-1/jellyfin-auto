package dev.jellyfinauto.app

import android.content.Context
import android.content.Intent
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.connection.CarConnection
import androidx.car.app.validation.HostValidator
import kotlin.concurrent.thread

class JellyfinCarAppService : CarAppService() {
    // Accepts any host for sideloaded personal use; restrict to Google's hosts if ever published.
    override fun createHostValidator() = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreate() {
        super.onCreate()
        if (!watchingConnection) {
            CarConnection(applicationContext).type.observeForever {
                onCarConnection(it, flag(applicationContext, "resumeOnReconnect"))
            }
        }
        watchingConnection = true
    }

    override fun onCreateSession() = object : Session() {
        init {
            if (notifyOnSession(applicationContext.installWarningNow())) applicationContext.notifyWrongInstall()
        }

        override fun onCreateScreen(intent: Intent): Screen = JellyfinScreen(carContext)
    }
}

// One MediaSession per process: the car screen drives it, MediaService exposes it to Android Auto's media UI.
internal var sharedSession: MediaSession? = null

// Last page URL shown in the car; survives screen recreation while connected.
internal var pageUrl = ""

// Android Auto disconnected: next car screen opens on the home page unless [resume] is enabled.
internal fun onCarConnection(type: Int, resume: Boolean = false) {
    if (type != CarConnection.CONNECTION_TYPE_NOT_CONNECTED || resume) return
    pageUrl = ""
    resumeAt = null
    sharedSession?.setMetadata(null)
    sharedSession?.setPlaybackState(if (pendingUrl != null) waitingForCar() else playbackState(false))
}

private var watchingConnection = false

// Item picked from phone remote / voice search / car media list while no car screen was alive.
internal var pendingUrl: String? = null

// Last playback position reported by the page (itemId to seconds).
internal var resumeAt: Pair<String, Int>? = null

// Live car screen, for what the phone remote controls beyond the media session.
internal var carLink: JellyfinScreen? = null

internal fun cycleAspect(ctx: Context) = ctx.label(ASPECT, nextAspect(prefs(ctx)))

/**
 * WebView bounds (left, top, right, bottom) on a [w] x [h] surface, from the host's visible area.
 * Shallow insets (action strips) are covered so buttons float over the page; deeper insets (media card) crop it.
 */
internal fun webViewBounds(w: Int, h: Int, area: List<Int>?, redesign: Boolean = false): List<Int> {
    val full = listOf(0, 0, w, h)
    val (l, t, r, b) = area ?: return full
    val bounds = listOf(
        if (l > if (redesign) w / 20 else w / 3) l.coerceAtMost(w) else 0,
        if (t > h / 3) t.coerceAtMost(h) else 0,
        if (w - r > if (redesign) w / 4 else w / 3) r.coerceAtLeast(0) else w,
        if (h - b > if (redesign) h / 10 else h / 3) b.coerceAtLeast(0) else h,
    )
    return if (bounds[0] < bounds[2] && bounds[1] < bounds[3]) bounds else full
}

// Target Jellyfin item page URL (auto-plays on load) for a mediaId from phone remote, media list, or share.
internal fun watchUrl(mediaId: String): String {
    val base = activeClientUrl(appContext)
    if (base.isEmpty()) return ""
    return itemUrl(base, mediaId, autoPlay = true)
}

internal fun searchRouteUrl(query: String): String {
    val base = activeClientUrl(appContext)
    if (base.isEmpty()) return ""
    return jellyfinSearchUrl(base, query)
}

internal val idleCallback = object : MediaSession.Callback() {
    override fun onPlayFromMediaId(mediaId: String, extras: Bundle?) {
        val url = watchUrl(mediaId)
        if (url.isNotEmpty()) waitForCar(url)
    }
    override fun onPlayFromSearch(query: String?, extras: Bundle?) = searchToPlay(query, ::waitForCar)
}

internal fun waitForCar(url: String) {
    pendingUrl = url
    sharedSession?.setPlaybackState(waitingForCar())
}

/**
 * Voice search ("Hey Google, play X on Jellyfin Auto"): queries Jellyfin's REST API for the first playable match
 * and calls [open] on the main thread, falling back to Jellyfin's web search route if unauthenticated or no match.
 */
internal fun searchToPlay(query: String?, open: (String) -> Unit) {
    if (query.isNullOrBlank()) return
    thread {
        val creds = savedCredentials(appContext)
        val devId = deviceId(prefs(appContext))
        val item = searchFirstPlayable(creds, query, devId)
        val base = activeClientUrl(appContext)
        val url = if (item != null && base.isNotEmpty()) {
            itemUrl(base, item.id, autoPlay = true)
        } else {
            searchRouteUrl(query)
        }
        if (url.isNotEmpty()) {
            android.os.Handler(android.os.Looper.getMainLooper()).post { open(url) }
        }
    }
}

private lateinit var appContext: Context

internal fun waitingForCar() = PlaybackState.Builder()
    .setState(PlaybackState.STATE_ERROR, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f)
    .setErrorMessage(appContext.getString(R.string.open_car_to_play))
    .build()

internal fun carPlaying() = carLink?.hasPlayer == true

internal fun mediaSession(ctx: Context) = sharedSession
    ?: MediaSession(ctx.applicationContext.also { appContext = it }, "jellyfin-auto").also {
        it.setCallback(idleCallback)
        it.setPlaybackState(playbackState(false))
        it.isActive = true
        sharedSession = it
    }

internal const val REWIND = "rewind"
internal const val FORWARD = "forward"

internal fun playbackState(playing: Boolean, positionMs: Long = PlaybackState.PLAYBACK_POSITION_UNKNOWN, rate: Float = 1f): PlaybackState =
    PlaybackState.Builder()
        .setActions(
            PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or PlaybackState.ACTION_PLAY_FROM_SEARCH
        )
        .addCustomAction(PlaybackState.CustomAction.Builder(REWIND, appContext.getString(R.string.rewind_10), R.drawable.ic_rewind).build())
        .addCustomAction(PlaybackState.CustomAction.Builder(FORWARD, appContext.getString(R.string.forward_10), R.drawable.ic_forward).build())
        .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, positionMs, rate)
        .build()
