package dev.jellyfinauto.app

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

internal fun isNetworkError(code: Int) = code in setOf(
    WebViewClient.ERROR_HOST_LOOKUP, WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_TIMEOUT,
    WebViewClient.ERROR_IO, WebViewClient.ERROR_UNKNOWN,
)

/**
 * WebViewClient that covers the page with [overlay] while its main frame can't load (no network / server unreachable),
 * and retries every 5 s and as soon as a validated network comes up. Call [release] when the WebView goes.
 */
internal open class OfflineRetry(ctx: Context, private val overlay: View) : WebViewClient() {
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var web: WebView? = null
    private var failed = false
    private var released = false
    private val retry = Runnable { if (!released) web?.reload() }
    private val connectivity = ctx.getSystemService(android.net.ConnectivityManager::class.java)
    private val network = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(n: android.net.Network) {
            handler.post {
                if (released || !failed) return@post
                handler.removeCallbacks(retry)
                retry.run()
            }
        }
    }

    init {
        connectivity.registerNetworkCallback(
            android.net.NetworkRequest.Builder()
                .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build(),
            network,
        )
    }

    fun release() {
        released = true
        web = null
        handler.removeCallbacks(retry)
        runCatching { connectivity.unregisterNetworkCallback(network) }
    }

    /** The page loaded without a network error. */
    open fun onLoaded(view: WebView) {}

    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
        if (released) return
        web = view
        failed = false
        handler.removeCallbacks(retry)
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (released || !request.isForMainFrame || !isNetworkError(error.errorCode)) return
        web = view
        failed = true
        overlay.visibility = View.VISIBLE
        handler.removeCallbacks(retry)
        handler.postDelayed(retry, 5000)
    }

    override fun onPageFinished(view: WebView, url: String?) {
        if (failed) return
        overlay.visibility = View.GONE
        handler.removeCallbacks(retry)
        onLoaded(view)
    }
}

/** Black loading/offline overlay shown while the Jellyfin server cannot be reached. */
internal fun offlineView(ctx: Context, car: Boolean = false): View = FrameLayout(ctx).apply {
    val dp = ctx.resources.displayMetrics.density
    setBackgroundColor(android.graphics.Color.BLACK)
    visibility = View.GONE
    isClickable = true
    addView(android.widget.ScrollView(ctx).apply {
        isFillViewport = true
        addView(android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding((24 * dp).toInt(), (8 * dp).toInt(), (24 * dp).toInt(), (8 * dp).toInt())
            addView(android.widget.ImageView(ctx).apply {
                setImageResource(R.drawable.ic_wifi_off)
                imageTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
                setPadding(0, 0, 0, (16 * dp).toInt())
            }, if (car) android.widget.LinearLayout.LayoutParams((72 * dp).toInt(), (88 * dp).toInt())
            else android.widget.LinearLayout.LayoutParams((56 * dp).toInt(), (72 * dp).toInt()))
            if (!car) addView(android.widget.ProgressBar(ctx).apply {
                isIndeterminate = true
                indeterminateTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
            })
            addView(android.widget.TextView(ctx).apply {
                setText(R.string.offline_retrying)
                setTextColor(android.graphics.Color.WHITE)
                textSize = if (car) 24f else 20f
                gravity = android.view.Gravity.CENTER
                setPadding(0, (24 * dp).toInt(), 0, 0)
            }, android.widget.LinearLayout.LayoutParams(-2, -2))
            addView(android.widget.TextView(ctx).apply {
                setText(R.string.offline_hint)
                setTextColor(0xB3FFFFFF.toInt())
                textSize = if (car) 20f else 16f
                gravity = android.view.Gravity.CENTER
                setPadding(0, (8 * dp).toInt(), 0, 0)
            }, android.widget.LinearLayout.LayoutParams(-2, -2))
        }, FrameLayout.LayoutParams(-1, -2))
    }, FrameLayout.LayoutParams(-1, -1))
}
