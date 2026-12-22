package dev.jellyfinauto.app

import android.app.Activity
import android.content.Intent
import android.media.session.MediaController
import android.os.Bundle

internal fun Activity.locationAnswered() {
    if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
        prefs(this).edit().putLong("locationGrantedAt", System.currentTimeMillis()).apply()
    }
}

internal fun Activity.requestLocation() {
    if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION), 1)
    }
}

internal fun voiceQuery(query: String?) = query?.trim().orEmpty()

/**
 * Share target (plays a shared Jellyfin item link in the car) and voice search entry
 * ("Hey Google, play X on Jellyfin Auto"). No UI of its own: toast only.
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
            val query = voiceQuery(intent.getStringExtra(android.app.SearchManager.QUERY))
            MediaController(this, mediaSession(this).sessionToken).transportControls.playFromSearch(query, intent.extras)
            val msg = if (carPlaying()) R.string.voice_sent else if (query.isNotEmpty()) R.string.voice_saved else null
            msg?.let { android.widget.Toast.makeText(this, it, android.widget.Toast.LENGTH_LONG).show() }
            return finish()
        }
        val id = sharedItemId(intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.dataString)
        val msg = when {
            id == null -> R.string.share_no_item
            carPlaying() -> R.string.video_sent
            else -> R.string.video_saved
        }
        if (id != null) MediaController(this, mediaSession(this).sessionToken).transportControls.playFromMediaId(id, null)
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
        finish()
    }
}

/** Phone settings screen, sharing values with the car's SettingsScreen. */
@Suppress("DEPRECATION")
class SettingsActivity : Activity() {
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) =
        locationAnswered()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(R.string.settings)
        actionBar?.setDisplayHomeAsUpEnabled(true)
        if (savedInstanceState == null) {
            fragmentManager.beginTransaction().replace(android.R.id.content, Prefs()).commit()
        }
    }

    override fun onNavigateUp(): Boolean {
        finish()
        return true
    }

    class Prefs : android.preference.PreferenceFragment() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            preferenceManager.sharedPreferencesName = "settings"
            val ctx = activity
            val screen = preferenceManager.createPreferenceScreen(ctx)
            preferenceScreen = screen
            fun category(title: Int) = android.preference.PreferenceCategory(ctx).also {
                it.setTitle(title)
                screen.addPreference(it)
            }
            fun list(c: Choice) = android.preference.ListPreference(ctx).apply {
                key = c.key
                setTitle(c.title)
                setDialogTitle(c.title)
                entries = c.options.values.map { ctx.getString(it) }.toTypedArray()
                entryValues = c.options.keys.toTypedArray()
                setDefaultValue(c.default)
                value = choice(ctx, c)
                summary = "%s"
            }
            fun switch(f: Flag) = android.preference.SwitchPreference(ctx).apply {
                key = f.key
                setTitle(f.title)
                setDefaultValue(f.default)
                if (f.key == "audioWhileMoving") setOnPreferenceChangeListener { _, on ->
                    if (on == true) ctx.requestLocation()
                    true
                }
                if (f.key == "navOverlay") setOnPreferenceChangeListener { _, on ->
                    if (on == true && !ctx.navAccess()) ctx.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    true
                }
            }

            val tint = ctx.obtainStyledAttributes(intArrayOf(android.R.attr.colorControlNormal)).run {
                getColorStateList(0).also { recycle() }
            }

            // Server group: displays current server URL and allows switching servers.
            category(R.string.group_server).apply {
                addPreference(android.preference.Preference(ctx).apply {
                    key = "serverInfo"
                    setTitle(R.string.server_change)
                    summary = savedClientUrl(prefs(ctx)).ifEmpty { ctx.getString(R.string.server_url_placeholder) }
                    icon = ctx.getDrawable(R.drawable.ic_home)!!.mutate().apply { setTintList(tint) }
                    setOnPreferenceClickListener {
                        ctx.startActivity(Intent(ctx, LoginActivity::class.java).apply {
                            putExtra(EXTRA_CHANGE_SERVER, true)
                            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        })
                        true
                    }
                })
            }

            PHONE_GROUPS.forEach { (title, keys) ->
                category(title).apply {
                    keys.forEach { key ->
                        val c = CHOICES.find { it.key == key }
                        val p = if (c != null) list(c) else switch(FLAGS.first { it.key == key }).apply {
                            setSummary(SWITCH_SUMMARIES.getValue(key))
                        }
                        p.icon = ctx.getDrawable(SETTING_ICONS.getValue(key))!!.mutate().apply { setTintList(tint) }
                        p.isSingleLineTitle = false
                        addPreference(p)
                    }
                }
            }
        }

        override fun onResume() {
            super.onResume()
            (findPreference("serverInfo"))?.summary =
                savedClientUrl(prefs(activity)).ifEmpty { activity.getString(R.string.server_url_placeholder) }
            val p = findPreference("navOverlay") as? android.preference.SwitchPreference ?: return
            p.isChecked = navSwitchShown(flag(activity, "navOverlay"), activity.navAccess())
        }
    }
}
