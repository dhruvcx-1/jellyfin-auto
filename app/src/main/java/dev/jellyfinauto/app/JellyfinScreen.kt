package dev.jellyfinauto.app

import android.app.Presentation
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Renders the user's Jellyfin web client onto the car's navigation Surface via a VirtualDisplay + Presentation.
 * The WebView outlives the surface so audio keeps playing while another car app is on screen.
 */
class JellyfinScreen(ctx: CarContext) : Screen(ctx), SurfaceCallback {
    private var display: VirtualDisplay? = null
    private var displaySize: List<Int>? = null
    private var presentation: Presentation? = null
    private var webView: WebView? = null
    private var root: FrameLayout? = null
    private var area: List<Int>? = null
    private var stable: List<Int>? = null
    private var widest: List<Int>? = null
    private var areaEverUp = false
    private var stripsAt = 0L
    private var areaMoved = false
    private val stripsTimeout = Runnable { fitToArea() }
    private var idle: List<Int>? = null
    private var confirmAt = 0L
    private var client: OfflineRetry? = null
    private var exitFullscreen: WebChromeClient.CustomViewCallback? = null

    private var playing = false
    private var mediaActive = false
    private var videoActive = false
    private var activeItemId = ""
    private var hasPrevious = false
    private var hasNext = false
    private var ended = false
    private var end: EndPanel? = null
    private var endCounting = false
    private val goHome = Runnable {
        stopEnd()
        val url = homeUrl(prefs(carContext))
        if (url.isNotEmpty()) {
            pageUrl = url
            webView?.loadUrl(url)
        }
    }

    private var hintShown = false
    private var hint: GestureHint? = null
    private var toggleShown = false
    private var stripMedia = false
    private var stripNext = false
    private var positionMs = PlaybackState.PLAYBACK_POSITION_UNKNOWN
    private var durationMs = 0L
    private var rate = 1f
    private var published = 0L
    private var meta: MediaMetadata? = null
    private var metaKey = ""
    private var cover: AudioCover? = null
    private var skip: SkipBubble? = null
    private var drag: DragPanel? = null
    private var dragSeeking: Boolean? = null
    private var dragStartMs = 0L
    private var dragFingerX = 0f
    private var dragSumX = 0f
    private var dragSumY = 0f
    private var dragLastDy = 0f
    private val dragTimes = ArrayList<Long>()
    private val dragDys = ArrayList<Float>()
    private var dragTargetMs = 0L
    private val endDrag = Runnable {
        if (dragSeeking == true && videoActive) js(jsSeekTo(dragTargetMs / 1000.0))
        dragSeeking = null
        dragSumX = 0f
        dragSumY = 0f
        dragLastDy = 0f
        dragTimes.clear()
        dragDys.clear()
        drag?.hide()
    }
    private val lift = Runnable {
        val v = dragVelocity(dragTimes, dragDys)
        dragTimes.clear()
        dragDys.clear()
        if (kotlin.math.abs(v) < LIFT_MIN_SPEED) return@Runnable
        startFling(pageFlingY(dragSeeking, dragSumX, dragSumY, dragLastDy, v))
    }
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    private val fling = android.widget.OverScroller(ctx)
    private val flingStep = object : Runnable {
        override fun run() {
            val wv = webView ?: return
            val y = fling.currY
            if (!fling.computeScrollOffset()) return
            val dy = fling.currY - y
            if (dy != 0 && !wv.canScrollVertically(dy)) return fling.forceFinished(true)
            wv.scrollBy(0, dy)
            wv.postOnAnimation(this)
        }
    }
    private var nav: NavCard? = null
    private val navChanged = { showNav() }
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "navOverlay" -> showNav()
            "textZoom" -> webView?.settings?.textZoom = choice(carContext, TEXT_ZOOM).toInt()
            "audioWhileMoving", "locationGrantedAt" -> {
                listenSpeed()
                updateCover()
            }
            "speed", "aspect" -> applyPlayback()
            KEY_SERVER_URL, KEY_CLIENT_URL -> reload()
        }
    }
    private val speed = SpeedWatch(ctx) { updateCover() }
    private val wheelTick = Runnable { wheel.tick() }
    private val wheel: WheelKeys = WheelKeys({ ui.postDelayed(wheelTick, it) }, { ui.removeCallbacks(wheelTick) }) {
        when (it) {
            Wheel.NEXT -> js(JS_NEXT)
            Wheel.PREVIOUS -> js(previousJs(hasPrevious))
            Wheel.FORWARD -> js(jsSeekBy(10))
            Wheel.BACK -> js(jsSeekBy(-10))
        }
    }

    private val session = mediaSession(ctx).apply {
        setCallback(object : MediaSession.Callback() {
            override fun onMediaButtonEvent(i: Intent): Boolean {
                @Suppress("DEPRECATION")
                val k = i.getParcelableExtra<android.view.KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return super.onMediaButtonEvent(i)
                val down = k.action == android.view.KeyEvent.ACTION_DOWN
                val long = k.flags and android.view.KeyEvent.FLAG_LONG_PRESS != 0
                return wheel.key(down, k.keyCode, k.repeatCount, long) || super.onMediaButtonEvent(i)
            }
            override fun onPlay() { js(JS_PLAY) }
            override fun onPause() { js(JS_PAUSE) }
            override fun onSkipToNext() { js(JS_NEXT) }
            override fun onSkipToPrevious() { js(previousJs(hasPrevious)) }
            override fun onSeekTo(pos: Long) { js(jsSeekTo(pos / 1000.0)) }
            override fun onCustomAction(action: String, extras: Bundle?) {
                when (action) {
                    REWIND -> js(jsSeekBy(-10))
                    FORWARD -> js(jsSeekBy(10))
                }
            }
            override fun onPlayFromMediaId(mediaId: String, extras: Bundle?) {
                val url = watchUrl(mediaId)
                if (url.isNotEmpty()) open(url)
            }
            override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                if (query.isNullOrBlank()) js(JS_PLAY) else searchToPlay(query, ::open)
            }
        })
    }

    init {
        carLink = this
        ctx.getCarService(AppManager::class.java).setSurfaceCallback(this)
        pendingUrl?.let { pageUrl = it }
        pendingUrl = null
        pageUrl = startUrl(prefs(ctx), pageUrl)
        setPlaying(false)
        listenSpeed()
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                stopSpeed()
                teardown()
                if (carLink === this@JellyfinScreen) carLink = null
                session.setCallback(idleCallback)
                session.setPlaybackState(playbackState(false))
            }
        })
    }

    val hasPlayer get() = webView != null

    private fun listenSpeed() {
        if (!flag(carContext, "audioWhileMoving")) return stopSpeed()
        speed.start()
    }

    private fun stopSpeed() {
        speed.stop()
        updateCover()
    }

    private fun updateCover() {
        val on = speed.moving && flag(carContext, "audioWhileMoving")
        cover?.update(on, meta?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(), meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART))
        placeEnd()
    }

    private fun open(url: String) {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) return waitForCar(url)
        stopEnd()
        pageUrl = url
        val wv = webView
        if (wv != null) wv.loadUrl(url) else sharedSession?.setPlaybackState(waitingForCar())
    }

    /** Reloads the Jellyfin page (e.g. after server change or phone login). */
    fun reload() {
        val url = homeUrl(prefs(carContext))
        if (url.isNotEmpty() && (pageUrl.isEmpty() || !pageUrl.startsWith(savedClientUrl(carContext), ignoreCase = true))) {
            pageUrl = url
            webView?.loadUrl(url)
        } else {
            webView?.reload()
        }
    }

    /** Re-applies saved aspect ratio and playback speed to the active media element. */
    fun applyPlayback() = js(JS_APPLY_PLAYBACK)

    private fun js(code: String) { webView?.evaluateJavascript(code, null) }

    private fun setMediaActive(active: Boolean, isVideo: Boolean, itemId: String) {
        val changed = active != mediaActive || isVideo != videoActive
        mediaActive = active
        videoActive = isVideo
        if (itemId.isNotEmpty()) activeItemId = itemId
        if (!active && !playing) dropMediaIfGone()
        if (changed) {
            if (!videoActive) expand()
            armCollapse()
            invalidate()
        }
    }

    private fun setPlaying(p: Boolean) {
        val visible = display?.surface != null && cover?.shown != true && screenManager.top === this
        if (p) stopEnd()
        if (p && takeGestureHint(prefs(carContext), videoActive, visible, hintShown)) {
            hintShown = true
            hint?.show()
        }
        val changed = playing != p
        playing = p
        if (!p && collapsed) { collapsed = false; fitToArea() }
        armCollapse()
        if (changed) {
            published = SystemClock.elapsedRealtime()
            session.setPlaybackState(playbackState(p, positionMs, rate))
            invalidate()
        }
        dropMediaIfGone()
    }

    private fun setNeighbors(prev: Boolean, next: Boolean) {
        if (prev == hasPrevious && next == hasNext) return
        hasPrevious = prev
        hasNext = next
        invalidate()
    }

    private fun setEnded(e: Boolean, itemId: String) {
        if (itemId.isNotEmpty()) activeItemId = itemId
        val wasEnded = ended
        ended = e
        val autoHome = flag(carContext, "fullscreen")
        val seen = screenManager.top === this && display?.surface != null
        if (!e || !seen || !autoHome) {
            stopEnd()
        } else if (!wasEnded && !endCounting) {
            startEnd()
        }
    }

    private fun startEnd() {
        val panel = end ?: return
        endCounting = true
        panel.setText(carContext.getString(R.string.going_home, carContext.getString(homeLabel(prefs(carContext)))))
        placeEnd()
        panel.show()
        ui.removeCallbacks(goHome)
        ui.postDelayed(goHome, 5000)
    }

    private fun stopEnd() {
        if (!endCounting) return
        endCounting = false
        ui.removeCallbacks(goHome)
        end?.hide()
        placeEnd()
    }

    private fun placeEnd() {
        val overCover = endCounting && cover?.shown == true
        cover?.hideArt(overCover)
        end?.place(overCover)
    }

    private fun dropMediaIfGone() {
        if (metaKey.isEmpty() || playToggleShown(mediaActive, playing)) return
        meta = null
        metaKey = ""
        durationMs = 0L
        positionMs = PlaybackState.PLAYBACK_POSITION_UNKNOWN
        session.setMetadata(null)
        session.setPlaybackState(playbackState(false))
        updateCover()
    }

    private fun setTime(id: String, seconds: Int, duration: Int, playbackRate: Float) {
        if (id.isNotEmpty()) {
            activeItemId = id
            resumeAt = id to seconds
        }
        val now = SystemClock.elapsedRealtime()
        val expected = positionMs + if (playing) ((now - published) * rate).toLong() else 0L
        positionMs = seconds * 1000L
        if (playbackRate != rate || kotlin.math.abs(positionMs - expected) > 1500) {
            rate = playbackRate
            published = now
            session.setPlaybackState(playbackState(playing, positionMs, rate))
        } else {
            positionMs = expected
        }
        val ms = duration * 1000L
        if (ms > 0 && ms != durationMs) {
            durationMs = ms
            meta?.let { session.setMetadata(MediaMetadata.Builder(it).putLong(MediaMetadata.METADATA_KEY_DURATION, ms).build()) }
        }
    }

    private fun setMeta(title: String, artist: String, art: String) {
        val fallbackArt = art.ifBlank {
            val creds = savedCredentials(carContext)
            if (creds.serverUrl.isNotEmpty() && isJellyfinItemId(activeItemId)) {
                itemImageUrl(creds.serverUrl, activeItemId, creds.accessToken, maxWidth = 320)
            } else ""
        }
        val key = "$title|$artist|$fallbackArt"
        if (key == metaKey) return
        metaKey = key
        durationMs = 0L
        fun publish(bmp: Bitmap?) {
            if (metaKey != key || !lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) return
            meta = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                .apply { bmp?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) } }
                .apply { if (durationMs > 0) putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs) }
                .build()
            session.setMetadata(meta)
            updateCover()
        }
        publish(null)
        if (!fallbackArt.startsWith("http://", true) && !fallbackArt.startsWith("https://", true)) return
        val creds = savedCredentials(carContext)
        val devId = deviceId(prefs(carContext))
        thread {
            val bmp = runCatching {
                val conn = (URL(fallbackArt).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 10_000
                    if (creds.accessToken.isNotEmpty()) {
                        setRequestProperty("Authorization", authHeader(creds.accessToken, devId))
                        setRequestProperty("X-Emby-Token", creds.accessToken)
                    }
                }
                try {
                    val full = conn.inputStream.use(BitmapFactory::decodeStream) ?: return@runCatching null
                    val (w, h) = artSize(full.width, full.height)
                    if (w != full.width || h != full.height) Bitmap.createScaledBitmap(full, w, h, true) else full
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
            carContext.mainExecutor.execute { publish(bmp) }
        }
    }

    private fun icon(id: Int) = CarIcon.Builder(IconCompat.createWithResource(carContext, id)).build()

    private fun goTo(url: String) {
        pageUrl = url
        webView?.loadUrl(url)
        screenManager.popToRoot()
    }

    private fun mapAction(key: String): Action = when (key) {
        "previous" -> Action.Builder().setIcon(icon(R.drawable.ic_skip_previous))
            .setOnClickListener { js(previousJs(hasPrevious)) }.build()
        "next" -> Action.Builder().setIcon(icon(R.drawable.ic_skip_next)).setOnClickListener { js(JS_NEXT) }.build()
        "goto" -> Action.Builder().setIcon(icon(R.drawable.ic_video_library))
            .setOnClickListener { screenManager.push(HomeMenuScreen(carContext, ::goTo)) }.build()
        else -> Action.Builder()
            .setIcon(icon(R.drawable.ic_settings))
            .setOnClickListener {
                stopEnd()
                screenManager.push(SettingsScreen(carContext, onGo = ::goTo) {
                    webView?.settings?.textZoom = choice(carContext, TEXT_ZOOM).toInt()
                    applyPlayback()
                    listenSpeed()
                    updateCover()
                    showNav()
                    invalidate()
                })
            }
            .build()
    }

    private var pin = false
    private fun ActionStrip.Builder.add(a: Action) =
        addAction(if (pin) Action.Builder(a).setFlags(Action.FLAG_IS_PERSISTENT).build() else a)

    private var collapsed = false
    private val collapse = Runnable {
        val (_, h) = displaySize ?: return@Runnable
        if (collapsed || !collapses(playing, videoActive, bottomBar(h, widest), areaMoved)) return@Runnable
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) return@Runnable
        collapsed = true
        fitToArea()
        invalidate()
    }

    private fun armCollapse() {
        ui.removeCallbacks(collapse)
        if (playing && videoActive) ui.postDelayed(collapse, COLLAPSE_AFTER_MS)
    }

    private fun expand(): Boolean {
        if (!collapsed) return false
        collapsed = false
        fitToArea()
        invalidate()
        return true
    }

    override fun onGetTemplate(): androidx.car.app.model.Template {
        stripsShown()
        val pinned = stripsPinned(videoActive, playing, carContext.carAppApiLevel)
        if (pinned != pin) { pin = pinned; fitToArea() }
        if (collapsed && playing && videoActive) {
            toggleShown = true
            stripMedia = mediaActive
            stripNext = hasNext
            return NavigationTemplate.Builder()
                .setActionStrip(ActionStrip.Builder().addAction(
                    Action.Builder().setIcon(icon(R.drawable.ic_pause)).setOnClickListener { js(JS_TOGGLE) }.build()
                ).build())
                .build()
        }
        return NavigationTemplate.Builder()
            .setActionStrip(
                ActionStrip.Builder()
                    .add(Action.Builder().setIcon(icon(R.drawable.ic_arrow_back)).setOnClickListener {
                        stopEnd()
                        exitFullscreen?.onCustomViewHidden() ?: webView?.goBack()
                    }.build())
                    .add(Action.Builder().setIcon(icon(R.drawable.ic_home)).setOnClickListener {
                        stopEnd()
                        val url = homeUrl(prefs(carContext))
                        if (url.isEmpty()) screenManager.push(ServerNeededScreen(carContext))
                        else { pageUrl = url; webView?.loadUrl(url) }
                    }.build())
                    .apply {
                        toggleShown = playToggleShown(mediaActive, playing)
                        if (toggleShown) {
                            add(Action.Builder().setIcon(icon(if (playing) R.drawable.ic_pause else R.drawable.ic_play_arrow))
                                .setOnClickListener { js(JS_TOGGLE) }.build())
                        }
                    }
                    .add(Action.Builder().setIcon(icon(R.drawable.ic_search)).setOnClickListener {
                        stopEnd()
                        val clientBase = activeClientUrl(carContext)
                        if (clientBase.isEmpty()) {
                            screenManager.push(ServerNeededScreen(carContext))
                        } else {
                            screenManager.push(SearchScreen(carContext) { query ->
                                pageUrl = jellyfinSearchUrl(clientBase, query)
                                webView?.loadUrl(pageUrl)
                            })
                        }
                    }.build())
                    .build()
            )
            .setMapActionStrip(
                ActionStrip.Builder().apply {
                    stripMedia = mediaActive
                    stripNext = hasNext
                    for (key in mapStrip(mediaActive, hasNext)) add(mapAction(key))
                }.build()
            )
            .build()
    }

    override fun onSurfaceAvailable(container: SurfaceContainer) {
        val surface = container.surface ?: return
        val size = listOf(container.width, container.height, container.dpi)
        if (display != null && size == displaySize) {
            display?.surface = surface
            return
        }
        teardown()
        val dm = carContext.getSystemService(DisplayManager::class.java)
        val vd = dm.createVirtualDisplay("jellyfin", container.width, container.height, container.dpi, surface, 0)
        display = vd
        displaySize = size
        presentation = Presentation(carContext, vd.display, android.R.style.Theme_DeviceDefault_NoActionBar).apply {
            val frame = FrameLayout(context)
            val offline = offlineView(context, car = true)
            val wv = WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                settings.textZoom = choice(carContext, TEXT_ZOOM).toInt()
                addJavascriptInterface(object {
                    @JavascriptInterface
                    fun playing(p: Boolean) = carContext.mainExecutor.execute { setPlaying(p) }

                    @JavascriptInterface
                    fun mediaActive(active: Boolean, isVideo: Boolean, itemId: String) =
                        carContext.mainExecutor.execute { setMediaActive(active, isVideo, itemId) }

                    @JavascriptInterface
                    fun speed() = choice(carContext, SPEED)

                    @JavascriptInterface
                    fun aspect() = choice(carContext, ASPECT)

                    @JavascriptInterface
                    fun flag(key: String) = flag(carContext, key)

                    @JavascriptInterface
                    fun time(id: String, t: Int, dur: Int, rate: Float) =
                        carContext.mainExecutor.execute { setTime(id, t, dur, rate) }

                    @JavascriptInterface
                    fun neighbors(prev: Boolean, next: Boolean) =
                        carContext.mainExecutor.execute { setNeighbors(prev, next) }

                    @JavascriptInterface
                    fun ended(e: Boolean, itemId: String) =
                        carContext.mainExecutor.execute { setEnded(e, itemId) }

                    @JavascriptInterface
                    fun meta(title: String, artist: String, art: String) =
                        carContext.mainExecutor.execute { setMeta(title, artist, art) }

                    @JavascriptInterface
                    fun saveCredentials(raw: String) {
                        saveCredentialsFromWeb(prefs(carContext), raw)
                    }
                }, "jfa")
                webViewClient = object : OfflineRetry(carContext, offline) {
                    override fun onLoaded(view: WebView) {
                        saveClientBaseFromPage(prefs(carContext), view.url)
                        view.evaluateJavascript(PAGE_JS, null)
                        fitToArea()
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        if (!request.isForMainFrame || !isCarSignIn(request.url.toString())) return false
                        if (screenManager.top !is SignInScreen) screenManager.push(SignInScreen(carContext))
                        return true
                    }

                    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                        url ?: return
                        pageUrl = url
                        saveClientBaseFromPage(prefs(carContext), url)
                        itemIdFromUrl(url)?.let { activeItemId = it }
                        if (isCarSignIn(url) && screenManager.top !is SignInScreen) {
                            screenManager.push(SignInScreen(carContext))
                        }
                        if (playToggleShown(mediaActive, playing) != toggleShown || stripMedia != mediaActive || stripNext != hasNext) {
                            invalidate()
                        }
                    }
                }
                client = webViewClient as OfflineRetry
                webChromeClient = object : WebChromeClient() {
                    private var custom: View? = null

                    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                        custom = view
                        exitFullscreen = callback
                        frame.addView(view, 1)
                        fitToArea()
                    }

                    override fun onHideCustomView() {
                        custom?.let(frame::removeView)
                        custom = null
                        exitFullscreen = null
                    }
                }
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                val target = pageUrl.ifEmpty { homeUrl(prefs(carContext)) }
                if (target.isEmpty()) {
                    carContext.mainExecutor.execute {
                        if (screenManager.top !is ServerNeededScreen) screenManager.push(ServerNeededScreen(carContext))
                    }
                } else {
                    loadUrl(target)
                }
            }
            webView = wv
            root = frame
            frame.addView(wv)
            frame.addView(SkipBubble(context, ui).also { skip = it }.view)
            frame.addView(DragPanel(context).also { drag = it }.view)
            frame.addView(GestureHint(context, ui).also { hint = it }.view)
            frame.addView(offline)
            frame.addView(AudioCover(context).also { cover = it }.view)
            frame.addView(NavCard(context).also { nav = it }.view)
            frame.addView(EndPanel(context).also { end = it }.view)
            onNavChanged = navChanged
            prefs(carContext).registerOnSharedPreferenceChangeListener(prefListener)
            showNav()
            updateCover()
            fitToArea()
            setContentView(frame)
            show()
        }
    }

    override fun onSurfaceDestroyed(container: SurfaceContainer) {
        display?.surface = null
        stopEnd()
        if (!flag(carContext, "background")) js(JS_PAUSE)
    }

    private fun teardown() {
        client?.release()
        client = null
        webView?.destroy()
        presentation?.dismiss()
        display?.release()
        webView = null
        root = null
        cover = null
        skip?.release()
        ui.removeCallbacks(wheelTick)
        ui.removeCallbacks(endDrag)
        ui.removeCallbacks(lift)
        ui.removeCallbacks(stripsTimeout)
        ui.removeCallbacks(collapse)
        collapsed = false
        dragSeeking = null
        drag = null
        hint?.release()
        hint = null
        ui.removeCallbacks(goHome)
        endCounting = false
        end = null
        if (onNavChanged === navChanged) onNavChanged = null
        prefs(carContext).unregisterOnSharedPreferenceChangeListener(prefListener)
        nav = null
        fling.forceFinished(true)
        skip = null
        exitFullscreen = null
        presentation = null
        display = null
        displaySize = null
        widest = null
        areaEverUp = false
        areaMoved = false
        idle = null
    }

    override fun onStableAreaChanged(stableArea: android.graphics.Rect) {
        stable = stableArea.run { listOf(left, top, right, bottom) }
        fitToArea()
    }

    override fun onVisibleAreaChanged(visibleArea: android.graphics.Rect) {
        val before = displaySize?.let { (w, h) -> pageBounds(w, h) }
        val wasHidden = stripsHidden(area, stable)
        val old = area
        area = visibleArea.run { listOf(left, top, right, bottom) }
        if (wasHidden && !stripsHidden(area, stable)) stripsShown()
        if (widest != null && area != old) areaMoved = true
        if (!insideStable(area, stable)) idle = area
        val (w, h) = displaySize ?: return
        widest = widerArea(widest, area)
        fitToArea()
        val now = SystemClock.uptimeMillis()
        if (confirmCard(redesign(w, h, widest), before, pageBounds(w, h), noCardBounds(w, h)) && now - confirmAt > 2000) {
            confirmAt = now
            ui.postDelayed({
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) invalidate()
            }, 500)
        }
    }

    private fun fitToArea() {
        val frame = root ?: return
        val (w, h) = displaySize ?: return
        val byArea = stripsShown(w, h, area, stable, widest)
        areaEverUp = areaEverUp || byArea
        val onRedesign = stripsKept(
            stripsShownOnRedesign(area, stable, widest, h), bottomBar(h, widest), pin,
            SystemClock.uptimeMillis() - stripsAt < STRIPS_MS
        )
        val silent = !bottomBar(h, widest) && !areaMoved
        js(stripsJs(if (silent) stripsOnSilent(collapsed, pin) else stripsOn(redesign(w, h, widest), !onRedesign, stripsUp(byArea, pin, areaEverUp, pageBounds(w, h) == noCardBounds(w, h)))))
        val (l, t, r, b) = pageBounds(w, h)
        for (i in 0 until frame.childCount) {
            frame.getChildAt(i).layoutParams = FrameLayout.LayoutParams(r - l, b - t).apply {
                leftMargin = l
                topMargin = t
            }
        }
    }

    private fun pageBounds(w: Int, h: Int, a: List<Int>? = pageArea(redesign(w, h, widest), area, stable, idle)) =
        webViewBounds(w, h, a, redesign(w, h, widest))

    private fun noCardBounds(w: Int, h: Int) = if (redesign(w, h, widest)) pageBounds(w, h, widest) else listOf(0, 0, w, h)

    private fun geometry(then: (Geometry) -> Unit) {
        val wv = webView ?: return
        val (w, h) = displaySize ?: return
        val (l, t) = pageBounds(w, h)
        wv.evaluateJavascript(JS_GEOMETRY) { then(parseGeometry(it, wv.resources.displayMetrics.density, l, t)) }
    }

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        touched()
        if (scaleFactor != 2f || !videoActive) return
        geometry { g ->
            val skipSec = doubleTapSkip(videoActive, scaleFactor, focusX, focusY, g.player)
            if (skipSec == 0) return@geometry
            js(jsSeekBy(skipSec))
            val (w, h) = displaySize ?: return@geometry
            this.skip?.show(skipSec, pageBounds(w, h), area) { carContext.getString(R.string.seek_seconds, it) }
        }
    }

    private fun showNav() {
        val card = nav ?: return
        val turn = navToShow(prefs(carContext), navFeed)
        card.show(turn, turn?.let { runCatching { carContext.packageManager.getApplicationIcon(it.app) }.getOrNull() })
    }

    private fun stripsShown() {
        stripsAt = SystemClock.uptimeMillis()
        ui.removeCallbacks(stripsTimeout)
        ui.postDelayed(stripsTimeout, STRIPS_MS)
        fitToArea()
    }

    private fun touched() {
        hint?.dismiss()
        armCollapse()
    }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        touched()
        ui.removeCallbacks(endDrag)
        ui.postDelayed(endDrag, 300)
        if (dragSeeking == null) {
            dragSeeking = dragSeeks(videoActive, durationMs, -distanceX, distanceY)
            dragStartMs = positionMs.coerceAtLeast(0)
            dragFingerX = 0f
            fling.forceFinished(true)
            if (dragSeeking == true) geometry { g -> if (dragSeeking == true && g.durationMs > 0) { dragStartMs = g.positionMs; showDrag() } }
        }
        if (dragSeeking != true) {
            dragSumX += kotlin.math.abs(distanceX)
            dragSumY += kotlin.math.abs(distanceY)
            dragLastDy = recentDy(dragLastDy, distanceY)
            dragTimes += SystemClock.uptimeMillis()
            dragDys += distanceY
            if (dragTimes.size > 20) { dragTimes.removeAt(0); dragDys.removeAt(0) }
            ui.removeCallbacks(lift)
            ui.postDelayed(lift, liftDelay(dragTimes))
            if (!fling.isFinished) fling.forceFinished(true)
            webView?.scrollBy(distanceX.toInt(), distanceY.toInt())
            return
        }
        dragFingerX -= distanceX
        showDrag()
    }

    override fun onFling(velocityX: Float, velocityY: Float) {
        ui.removeCallbacks(lift)
        val vy = pageFlingY(dragSeeking, dragSumX, dragSumY, dragLastDy, velocityY)
        if (dragSeeking != true) {
            ui.removeCallbacks(endDrag)
            endDrag.run()
        }
        startFling(vy)
    }

    private fun startFling(vy: Int) {
        val wv = webView ?: return
        if (vy == 0) return
        fling.fling(0, 0, 0, vy, 0, 0, -1_000_000, 1_000_000)
        wv.postOnAnimation(flingStep)
    }

    private fun showDrag() {
        val (w, h) = displaySize ?: return
        val (l, _, r) = pageBounds(w, h)
        dragTargetMs = dragTargetMs(dragStartMs, dragFingerX, (r - l).toFloat(), durationMs)
        drag?.show(dragTargetMs, durationMs, dragStartMs)
    }

    override fun onClick(x: Float, y: Float) {
        touched()
        stripsShown()
        if (!fling.isFinished) return fling.forceFinished(true)
        if (endCounting) return goHome.run()
        if (expand()) return
        if (stripsHidden(area, stable)) return invalidate()
        if (!videoActive) return tap(x, y)
        geometry { g ->
            val ms = barTapMs(x, y, g.bar, g.durationMs)
            if (ms == null) tap(x, y) else js(jsSeekTo(ms / 1000.0))
        }
    }

    private fun tap(x: Float, y: Float) {
        val target = root ?: return
        val t = SystemClock.uptimeMillis()
        for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(t, t, action, x, y, 0)
            target.dispatchTouchEvent(e)
            e.recycle()
        }
    }
}
