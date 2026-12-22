package dev.jellyfinauto.app

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.session.MediaController
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

internal const val EXTRA_CHANGE_SERVER = "changeServer"

// Tracks whether the first-video gesture hint should show on this car session.
internal fun takeGestureHint(prefs: SharedPreferences, onVideo: Boolean, visible: Boolean, shownThisSession: Boolean): Boolean {
    if (!onVideo || !visible || shownThisSession) return false
    val shown = prefs.getInt("gestureHints", 0)
    if (shown >= GESTURE_HINT_SESSIONS) return false
    prefs.edit().putInt("gestureHints", shown + 1).apply()
    return true
}

/**
 * Phone launcher activity:
 * - Shows a dark Jellyfin server setup screen when no server URL is configured (or when switching servers).
 * - Once connected, displays the Jellyfin web client (cookies & localStorage shared with the car WebView)
 *   plus the bottom RemoteBar to cast and control playback on Android Auto.
 */
class LoginActivity : Activity() {
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) =
        locationAnswered()

    private var client: OfflineRetry? = null
    private var web: WebView? = null
    private var bar: RemoteBar? = null
    private var installBanner: View? = null
    private var setupContainer: View? = null
    private var webContainer: View? = null
    private var serverInput: EditText? = null
    private var statusText: TextView? = null
    private var loadAnywayBtn: Button? = null
    private var cancelSetupBtn: Button? = null
    private var connectBtn: Button? = null
    private val car by lazy { MediaController(this, mediaSession(this).sessionToken) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.apply {
            val dp = resources.displayMetrics.density
            val px = (32 * dp).toInt()
            val bmp = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
            getDrawable(R.mipmap.ic_launcher)!!.apply { setBounds(0, 0, px, px) }.draw(android.graphics.Canvas(bmp))
            setIcon(android.graphics.drawable.LayerDrawable(arrayOf(android.graphics.drawable.BitmapDrawable(resources, bmp)))
                .apply { setLayerInsetEnd(0, (12 * dp).toInt()) })
            setDisplayShowHomeEnabled(true)
        }

        val offline = offlineView(this)
        val barBox = FrameLayout(this)
        val retrying = object : OfflineRetry(this, offline) {
            override fun onLoaded(view: WebView) {
                saveClientBaseFromPage(prefs(this@LoginActivity), view.url)
                view.evaluateJavascript(PHONE_JS, null)
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                saveClientBaseFromPage(prefs(this@LoginActivity), url)
                barBox.visibility = if (isCarSignIn(url)) View.GONE else View.VISIBLE
            }
        }.also { client = it }

        bar = RemoteBar(this, car).also { barBox.addView(it) }

        val webPage = FrameLayout(this).apply {
            addView(WebView(context).also { web = it }.apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                settings.mediaPlaybackRequiresUserGesture = true
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                addJavascriptInterface(object {
                    @JavascriptInterface
                    fun cast(itemId: String): Boolean {
                        if (!isJellyfinItemId(itemId)) return false
                        runOnUiThread {
                            if (!carPlaying()) {
                                Toast.makeText(this@LoginActivity, R.string.video_saved, Toast.LENGTH_LONG).show()
                            }
                            car.transportControls.playFromMediaId(itemId, null)
                        }
                        return true
                    }

                    @JavascriptInterface
                    fun saveCredentials(raw: String) {
                        if (saveCredentialsFromWeb(prefs(this@LoginActivity), raw)) {
                            runOnUiThread {
                                Toast.makeText(this@LoginActivity, R.string.signed_in_toast, Toast.LENGTH_LONG).show()
                                carLink?.reload()
                            }
                        }
                    }
                }, "remote")
                webViewClient = retrying
            })
            addView(offline)
        }

        val webArea = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(webPage, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(barBox)
        }.also { webContainer = it }

        val setupArea = buildServerSetupView().also { setupContainer = it }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(installBanner().also { installBanner = it })
            addView(FrameLayout(context).apply {
                addView(webArea, FrameLayout.LayoutParams(-1, -1))
                addView(setupArea, FrameLayout.LayoutParams(-1, -1))
            }, LinearLayout.LayoutParams(-1, 0, 1f))
        })

        val showSetup = intent.getBooleanExtra(EXTRA_CHANGE_SERVER, false) || savedServerUrl(this).isEmpty()
        if (showSetup) showServerSetup() else openJellyfinWeb(savedClientUrl(this))

        if (savedInstanceState == null && flag(this, "audioWhileMoving")) requestLocation()
        updateInstallBanner()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_CHANGE_SERVER, false)) showServerSetup()
    }

    override fun onResume() {
        super.onResume()
        installBanner?.let { old ->
            val parent = old.parent as? ViewGroup ?: return@let
            val at = parent.indexOfChild(old)
            parent.removeView(old)
            parent.addView(installBanner().also { installBanner = it }, at)
        }
        updateInstallBanner()
    }

    private fun buildServerSetupView(): View {
        val dp = resources.displayMetrics.density
        fun px(n: Int) = (n * dp).toInt()
        return ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(0xFF101010.toInt())
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(px(28), px(48), px(28), px(32))

                addView(ImageView(context).apply {
                    setImageResource(R.mipmap.ic_launcher)
                }, LinearLayout.LayoutParams(px(80), px(80)).apply { bottomMargin = px(20) })

                addView(TextView(context).apply {
                    setText(R.string.server_setup_title)
                    setTextColor(Color.WHITE)
                    textSize = 24f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(10) })

                addView(TextView(context).apply {
                    setText(R.string.server_setup_hint)
                    setTextColor(0xB3FFFFFF.toInt())
                    textSize = 15f
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(28) })

                addView(EditText(context).also { serverInput = it }.apply {
                    setText(savedClientUrl(this@LoginActivity))
                    setHint(R.string.server_url_placeholder)
                    setTextColor(Color.WHITE)
                    setHintTextColor(0x66FFFFFF)
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                    maxLines = 1
                    setSingleLine(true)
                    setPadding(px(16), px(14), px(16), px(14))
                    background = GradientDrawable().apply {
                        cornerRadius = 10 * dp
                        setColor(0xFF1E1E1E.toInt())
                        setStroke(px(1), 0xFF444444.toInt())
                    }
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(16) })

                addView(Button(context).also { connectBtn = it }.apply {
                    setText(R.string.server_connect)
                    setTextColor(Color.WHITE)
                    isAllCaps = false
                    textSize = 16f
                    background = GradientDrawable(
                        GradientDrawable.Orientation.LEFT_RIGHT,
                        intArrayOf(0xFFAA5CC3.toInt(), 0xFF00A4DC.toInt()),
                    ).apply { cornerRadius = 10 * dp }
                    setOnClickListener { tryConnect() }
                }, LinearLayout.LayoutParams(-1, px(48)))

                addView(TextView(context).also { statusText = it }.apply {
                    setTextColor(0xFFFF8A80.toInt())
                    textSize = 14f
                    gravity = Gravity.CENTER
                    visibility = View.GONE
                    setPadding(0, px(16), 0, 0)
                }, LinearLayout.LayoutParams(-1, -2))

                addView(Button(context, null, android.R.attr.borderlessButtonStyle).also { loadAnywayBtn = it }.apply {
                    setText(R.string.server_load_anyway)
                    setTextColor(0xFF00A4DC.toInt())
                    isAllCaps = false
                    visibility = View.GONE
                    setOnClickListener {
                        val normalized = normalizeServerUrl(serverInput?.text?.toString()) ?: return@setOnClickListener
                        saveServer(prefs(this@LoginActivity), apiUrl = normalized, clientUrl = normalized)
                        openJellyfinWeb(normalized)
                    }
                }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(8) })

                addView(Button(context, null, android.R.attr.borderlessButtonStyle).also { cancelSetupBtn = it }.apply {
                    setText(R.string.cancel)
                    setTextColor(0xB3FFFFFF.toInt())
                    isAllCaps = false
                    visibility = View.GONE
                    setOnClickListener { openJellyfinWeb(savedClientUrl(this@LoginActivity)) }
                }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(8) })
            }, FrameLayout.LayoutParams(-1, -2))
        }
    }

    private fun showServerSetup() {
        val current = savedClientUrl(this)
        serverInput?.setText(current)
        statusText?.visibility = View.GONE
        loadAnywayBtn?.visibility = View.GONE
        cancelSetupBtn?.visibility = if (current.isNotEmpty()) View.VISIBLE else View.GONE
        setupContainer?.visibility = View.VISIBLE
        webContainer?.visibility = View.GONE
    }

    private fun tryConnect() {
        val raw = serverInput?.text?.toString()
        val normalized = normalizeServerUrl(raw)
        if (normalized == null) {
            statusText?.apply {
                setTextColor(0xFFFF8A80.toInt())
                setText(R.string.server_invalid_url)
                visibility = View.VISIBLE
            }
            loadAnywayBtn?.visibility = View.GONE
            return
        }
        connectBtn?.isEnabled = false
        statusText?.apply {
            setTextColor(0xB3FFFFFF.toInt())
            setText(R.string.server_connecting)
            visibility = View.VISIBLE
        }
        loadAnywayBtn?.visibility = View.GONE
        thread {
            val resolved = probeServer(normalized)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                connectBtn?.isEnabled = true
                if (resolved != null) {
                    val (apiUrl, serverName) = resolved
                    saveServer(prefs(this), apiUrl = apiUrl, name = serverName, clientUrl = normalized)
                    Toast.makeText(this, getString(R.string.server_connected, serverName), Toast.LENGTH_SHORT).show()
                    carLink?.reload()
                    openJellyfinWeb(normalized)
                } else {
                    statusText?.apply {
                        setTextColor(0xFFFF8A80.toInt())
                        setText(R.string.server_unreachable)
                        visibility = View.VISIBLE
                    }
                    loadAnywayBtn?.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun openJellyfinWeb(entryUrl: String) {
        val url = jellyfinWebUrl(entryUrl)
        if (url.isEmpty()) return showServerSetup()
        setupContainer?.visibility = View.GONE
        webContainer?.visibility = View.VISIBLE
        web?.loadUrl(url)
    }

    private fun updateInstallBanner() {
        val install = installWarningNow()
        installBanner?.visibility = if (install) View.VISIBLE else View.GONE
        val p = prefs(this)
        if (install && android.os.Build.VERSION.SDK_INT >= 33 && !p.getBoolean("notifAsked", false) &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            p.edit().putBoolean("notifAsked", true).apply()
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 2)
        }
    }

    private fun installBanner() = LinearLayout(this).apply {
        val dp = resources.displayMetrics.density
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(0xFF1F1F1F.toInt())
        setPadding((12 * dp).toInt(), (8 * dp).toInt(), 0, (8 * dp).toInt())
        val white = android.content.res.ColorStateList.valueOf(Color.WHITE)
        val (title, text) = installTextsNow()
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_flag)
            imageTintList = white
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * dp).toInt(), 0, (8 * dp).toInt(), 0)
            addView(TextView(context).apply {
                setText(title)
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
            })
            addView(TextView(context).apply {
                setText(text)
                setTextColor(0xB3FFFFFF.toInt())
            })
            addView(Button(context, null, android.R.attr.borderlessButtonStyle).apply {
                val king = packageManager.getLaunchIntentForPackage(KING_PACKAGE)
                when (kingAction(king != null)) {
                    KingAction.OPEN -> { setText(R.string.install_open_king); setOnClickListener { startActivity(king) } }
                    KingAction.DOWNLOAD -> {
                        setText(R.string.install_get_king)
                        setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KING_RELEASES))) }
                    }
                }
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
            })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(ImageButton(context).apply {
            setImageResource(R.drawable.ic_close)
            imageTintList = white
            contentDescription = getString(R.string.install_ignore)
            setBackgroundResource(obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless)).run {
                getResourceId(0, 0).also { recycle() }
            })
            minimumWidth = (48 * dp).toInt()
            minimumHeight = (48 * dp).toInt()
            setOnClickListener {
                prefs(this@LoginActivity).edit().putLong("installIgnoredAt", installedAt()).apply()
                updateInstallBanner()
            }
        })
    }

    override fun onBackPressed() {
        val wv = web
        if (webContainer?.visibility == View.VISIBLE && wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        bar?.release()
        client?.release()
        web?.destroy()
        super.onDestroy()
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        val tint = obtainStyledAttributes(intArrayOf(android.R.attr.colorControlNormal)).run {
            getColorStateList(0).also { recycle() }
        }
        menu.add(0, SERVER_MENU, 0, R.string.server_change)
            .setIcon(getDrawable(R.drawable.ic_home)!!.mutate().apply { setTintList(tint) })
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        menu.add(0, SETTINGS_MENU, 1, R.string.settings)
            .setIcon(getDrawable(R.drawable.ic_settings)!!.mutate().apply { setTintList(tint) })
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            SERVER_MENU -> showServerSetup()
            else -> startActivity(Intent(this, SettingsActivity::class.java))
        }
        return true
    }

    private companion object {
        const val SERVER_MENU = 1
        const val SETTINGS_MENU = 2
    }
}
