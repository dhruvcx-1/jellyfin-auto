package dev.jellyfinauto.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

// Jellyfin client identity sent in the Authorization / X-Emby-Authorization header.
private const val CLIENT_NAME = "Jellyfin Auto"
private const val CLIENT_VERSION = "1.0"
private const val DEVICE_NAME = "Android Auto"

internal const val KEY_SERVER_URL = "jellyfinServerUrl"
internal const val KEY_CLIENT_URL = "jellyfinClientUrl"
internal const val KEY_CLIENT_BASE_URL = "jellyfinClientBaseUrl"
internal const val KEY_SERVER_NAME = "jellyfinServerName"
internal const val KEY_USER_ID = "jellyfinUserId"
internal const val KEY_ACCESS_TOKEN = "jellyfinAccessToken"
internal const val KEY_DEVICE_ID = "jellyfinDeviceId"

// Browse tree folder IDs for Android Auto's MediaBrowserService.
internal const val FOLDER_RESUME = "resume"
internal const val FOLDER_NEXT_UP = "next_up"
internal const val FOLDER_LATEST = "latest"
internal const val FOLDER_FAVORITES = "favorites"
internal const val FOLDER_LIBRARIES = "libraries"
internal const val LIB_PREFIX = "lib:"

// URL query flag appended by this app when an item should auto-start playback on its details page.
internal const val AUTOPLAY_PARAM = "jfa_play=1"

// Matches Jellyfin's 32-char hex item ID or hyphenated UUID; guards ThumbProvider against path tricks.
internal val ITEM_ID_REGEX = Regex("""^(?:[0-9a-fA-F]{32}|[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})$""")

internal fun isJellyfinItemId(s: String): Boolean = ITEM_ID_REGEX.matches(s)

internal data class JellyfinCredentials(
    val serverUrl: String,
    val userId: String,
    val accessToken: String,
) {
    val isAuthenticated: Boolean get() = serverUrl.isNotEmpty() && userId.isNotEmpty() && accessToken.isNotEmpty()
}

internal data class JellyfinItem(
    val id: String,
    val name: String,
    val subtitle: String,
    val type: String,
    val isFolder: Boolean,
    val runTimeTicks: Long = 0L,
)

/**
 * Normalizes a user-entered Jellyfin URL without forcing or stripping a specific web client path:
 * - trims whitespace and trailing slashes
 * - strips `#...` hash fragments and `?` query strings
 * - prepends `http://` for bare IP addresses / localhost / port-qualified hosts, `https://` for bare domains
 * Returns null if the input is blank or not a valid HTTP(S) URL.
 */
internal fun normalizeServerUrl(raw: String?): String? {
    var s = raw?.trim().orEmpty()
    if (s.isEmpty()) return null
    val hasScheme = Regex("""^[a-zA-Z][a-zA-Z0-9+.-]*:""").containsMatchIn(s)
    // Reject explicit non-http(s) schemes (e.g. ftp://, javascript:), while still allowing host:port (e.g. localhost:8096).
    val isHostPort = Regex("""^[^/:?#]+:\d+(?:[/?#]|$)""").containsMatchIn(s)
    if (!hasScheme || isHostPort) {
        val hostPart = s.substringBefore('/').substringBefore('#').substringBefore('?')
        val bareHost = hostPart.substringBefore(':')
        val looksLocal = bareHost.equals("localhost", ignoreCase = true) ||
            bareHost.endsWith(".local", ignoreCase = true) ||
            bareHost.endsWith(".lan", ignoreCase = true) ||
            Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(bareHost) ||
            hostPart.contains(':')
        s = (if (looksLocal) "http://" else "https://") + s
    }
    s = s.substringBefore('#').substringBefore('?').trimEnd('/')
    val uri = runCatching { URI(s) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null
    if (uri.host.isNullOrBlank()) return null
    return s
}

/**
 * Candidate API base URLs to probe for `/System/Info/Public`, from most specific to parent paths.
 * Lets both reverse-proxy subpaths (`/jellyfin`) and custom web client paths (`/remux`, `/web/index.html`) resolve cleanly.
 */
internal fun serverProbeCandidates(enteredUrl: String): List<String> {
    val base = normalizeServerUrl(enteredUrl) ?: return emptyList()
    val candidates = mutableListOf(base)
    var current = base
    repeat(2) {
        val uri = runCatching { URI(current) }.getOrNull() ?: return@repeat
        val path = uri.path.orEmpty().trimEnd('/')
        if (path.isEmpty()) return@repeat
        val parentPath = path.substringBeforeLast('/', "")
        val origin = "${uri.scheme}://${uri.rawAuthority}"
        current = if (parentPath.isEmpty()) origin else "$origin$parentPath"
        if (current !in candidates) candidates += current
    }
    return candidates
}

/** Extracts the client base URL (without `#` hash or `?` query) from a loaded page URL. */
internal fun extractClientBaseUrl(url: String?): String? = normalizeServerUrl(url)

/**
 * Builds a Jellyfin client URL without forcing `/web`:
 * - When [route] is blank, returns [baseUrl] directly so server-side redirects choose the client.
 * - When [route] is present, appends `#!/<route>` directly to [baseUrl] (adding `/` only when there is no trailing file/slash).
 */
internal fun jellyfinWebUrl(baseUrl: String, route: String = ""): String {
    val base = normalizeServerUrl(baseUrl) ?: return ""
    if (route.isBlank()) return base
    val lastSeg = runCatching { URI(base).path.orEmpty().substringAfterLast('/') }.getOrDefault("")
    val sep = if (lastSeg.contains('.')) "" else "/"
    return "$base$sep#!/$route"
}

/** Jellyfin details page URL for [itemId], optionally tagged to auto-play once loaded in the car. */
internal fun itemUrl(baseUrl: String, itemId: String, autoPlay: Boolean = false): String {
    val encoded = URLEncoder.encode(itemId, "UTF-8")
    val suffix = if (autoPlay) "&$AUTOPLAY_PARAM" else ""
    return jellyfinWebUrl(baseUrl, "details?id=$encoded$suffix")
}

/** Jellyfin search page URL for [query]. */
internal fun jellyfinSearchUrl(baseUrl: String, query: String): String =
    jellyfinWebUrl(baseUrl, "search?query=" + URLEncoder.encode(query, "UTF-8"))

/** Jellyfin item primary artwork URL (capped at [maxWidth] px wide). */
internal fun itemImageUrl(serverUrl: String, itemId: String, token: String? = null, maxWidth: Int = 320): String {
    val base = normalizeServerUrl(serverUrl) ?: return ""
    val key = token?.takeIf { it.isNotEmpty() }?.let { "&api_key=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
    return "$base/Items/${URLEncoder.encode(itemId, "UTF-8")}/Images/Primary?maxWidth=$maxWidth&quality=85$key"
}

/**
 * Extracts a Jellyfin item ID from a URL or share text:
 * supports `#!/details?id=<id>`, `#!/video?...id=<id>`, `/Items/<id>`, or `?id=<id>`.
 */
internal fun itemIdFromUrl(url: String?): String? {
    if (url.isNullOrBlank()) return null
    val patterns = listOf(
        Regex("""[?&#]id=([0-9a-fA-F-]{32,36})"""),
        Regex("""/Items/([0-9a-fA-F-]{32,36})(?:[/?#]|$)""", RegexOption.IGNORE_CASE),
    )
    for (p in patterns) {
        val m = p.find(url)?.groupValues?.get(1)
        if (m != null && isJellyfinItemId(m)) return m
    }
    return null
}

/** First Jellyfin item ID inside shared text (e.g. "Watch this https://jf.example/web/index.html#!/details?id=..."). */
internal fun sharedItemId(text: String?): String? =
    text?.let { t -> Regex("""https?://\S+""").findAll(t).firstNotNullOfOrNull { itemIdFromUrl(it.value) } }

/** Whether [url] is Jellyfin's home screen (not details, search, or video playback), regardless of web client path. */
internal fun isHomeUrl(url: String): Boolean {
    val lower = url.lowercase()
    if (lower.isBlank()) return false
    if ("#!/home" in lower) return true
    if ("#!/" in lower) return false
    return true
}

/** Whether [url] is a Jellyfin login/onboarding route (the car has no keyboard for typing passwords). */
internal fun isCarSignIn(url: String?): Boolean {
    val lower = url?.lowercase().orEmpty()
    return "#!/login" in lower || "#!/selectserver" in lower || "#!/wizard" in lower || "#!/forgotpassword" in lower
}

/** Saved API server URL (normalized), or empty string if not configured yet. */
internal fun savedServerUrl(prefs: SharedPreferences): String =
    prefs.getString(KEY_SERVER_URL, "").orEmpty()

internal fun savedServerUrl(ctx: Context): String = savedServerUrl(prefs(ctx))

/** Saved user-entered client entry URL (preserves custom client paths or bare root for server redirects). */
internal fun savedClientUrl(prefs: SharedPreferences): String =
    prefs.getString(KEY_CLIENT_URL, "").orEmpty().ifEmpty { savedServerUrl(prefs) }

internal fun savedClientUrl(ctx: Context): String = savedClientUrl(prefs(ctx))

/** Active client base URL for hash routes: prefers the post-redirect page URL (e.g. `/remux/index.html`). */
internal fun activeClientUrl(prefs: SharedPreferences): String =
    prefs.getString(KEY_CLIENT_BASE_URL, "").orEmpty().ifEmpty { savedClientUrl(prefs) }

internal fun activeClientUrl(ctx: Context): String = activeClientUrl(prefs(ctx))

/** Records the resolved client base URL after a server redirect (if it belongs to the configured server). */
internal fun saveClientBaseFromPage(prefs: SharedPreferences, pageUrl: String?) {
    val base = extractClientBaseUrl(pageUrl) ?: return
    val server = savedServerUrl(prefs)
    if (server.isNotEmpty() && !base.startsWith(server, ignoreCase = true)) return
    if (isCarSignIn(pageUrl)) return
    val prev = prefs.getString(KEY_CLIENT_BASE_URL, "").orEmpty()
    if (!prev.equals(base, ignoreCase = true)) {
        prefs.edit().putString(KEY_CLIENT_BASE_URL, base).apply()
    }
}

internal fun savedServerName(prefs: SharedPreferences): String =
    prefs.getString(KEY_SERVER_NAME, "").orEmpty()

internal fun saveServer(prefs: SharedPreferences, apiUrl: String, name: String = "", clientUrl: String = apiUrl) {
    val normalizedApi = normalizeServerUrl(apiUrl) ?: return
    val normalizedClient = normalizeServerUrl(clientUrl) ?: normalizedApi
    val oldApi = savedServerUrl(prefs)
    val oldClient = prefs.getString(KEY_CLIENT_URL, "").orEmpty()
    val edit = prefs.edit()
        .putString(KEY_SERVER_URL, normalizedApi)
        .putString(KEY_CLIENT_URL, normalizedClient)
    if (name.isNotBlank()) edit.putString(KEY_SERVER_NAME, name)
    // Switching servers clears stale auth tokens; changing client URL clears the cached post-redirect base.
    if (oldApi.isNotEmpty() && !oldApi.equals(normalizedApi, ignoreCase = true)) {
        edit.remove(KEY_USER_ID).remove(KEY_ACCESS_TOKEN).remove(KEY_CLIENT_BASE_URL)
        if (name.isBlank()) edit.remove(KEY_SERVER_NAME)
    } else if (!oldClient.equals(normalizedClient, ignoreCase = true)) {
        edit.remove(KEY_CLIENT_BASE_URL)
    }
    edit.apply()
}

internal fun savedCredentials(prefs: SharedPreferences): JellyfinCredentials {
    val server = savedServerUrl(prefs)
    val userId = prefs.getString(KEY_USER_ID, "").orEmpty()
    val token = prefs.getString(KEY_ACCESS_TOKEN, "").orEmpty()
    return JellyfinCredentials(server, userId, token)
}

internal fun savedCredentials(ctx: Context): JellyfinCredentials = savedCredentials(prefs(ctx))

internal fun deviceId(prefs: SharedPreferences): String {
    prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() }?.let { return it }
    return UUID.randomUUID().toString().also { prefs.edit().putString(KEY_DEVICE_ID, it).apply() }
}

/**
 * Parses Jellyfin Web's `localStorage.getItem('jellyfin_credentials')` JSON payload.
 * Returns the authenticated entry matching [fallbackServer] (or the most recently accessed entry with a token).
 */
internal fun parseCredentialsJson(raw: String?, fallbackServer: String): JellyfinCredentials? {
    if (raw.isNullOrBlank()) return null
    val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
    val servers = root.optJSONArray("Servers") ?: return null
    val normalizedFallback = normalizeServerUrl(fallbackServer)
    val candidates = mutableListOf<Pair<Long, JellyfinCredentials>>()
    for (i in 0 until servers.length()) {
        val s = servers.optJSONObject(i) ?: continue
        val userId = s.optString("UserId")
        val token = s.optString("AccessToken")
        if (userId.isBlank() || token.isBlank()) continue
        val address = normalizeServerUrl(s.optString("ManualAddress"))
            ?: normalizeServerUrl(s.optString("LocalAddress"))
            ?: normalizeServerUrl(s.optString("RemoteAddress"))
            ?: normalizedFallback
            ?: continue
        val last = s.optLong("DateLastAccessed", 0L)
        candidates += last to JellyfinCredentials(address, userId, token)
    }
    if (candidates.isEmpty()) return null
    if (normalizedFallback != null) {
        candidates.filter { it.second.serverUrl.equals(normalizedFallback, ignoreCase = true) }
            .maxByOrNull { it.first }?.let { return it.second }
    }
    return candidates.maxByOrNull { it.first }?.second
}

/**
 * Stores credentials synced from the WebView's `localStorage`.
 * Returns true if auth transitioned from signed-out to signed-in (or changed token/user).
 */
internal fun saveCredentialsFromWeb(prefs: SharedPreferences, rawJson: String?): Boolean {
    val parsed = parseCredentialsJson(rawJson, savedServerUrl(prefs)) ?: return false
    val prevUser = prefs.getString(KEY_USER_ID, "").orEmpty()
    val prevToken = prefs.getString(KEY_ACCESS_TOKEN, "").orEmpty()
    if (prevUser == parsed.userId && prevToken == parsed.accessToken) return false
    val edit = prefs.edit()
        .putString(KEY_USER_ID, parsed.userId)
        .putString(KEY_ACCESS_TOKEN, parsed.accessToken)
    if (savedServerUrl(prefs).isEmpty()) edit.putString(KEY_SERVER_URL, parsed.serverUrl)
    edit.apply()
    return prevToken.isEmpty()
}

/** Clears saved auth credentials (e.g. after sign-out). */
internal fun clearCredentials(prefs: SharedPreferences) {
    prefs.edit().remove(KEY_USER_ID).remove(KEY_ACCESS_TOKEN).apply()
}

/** Jellyfin `Authorization` header value. */
internal fun authHeader(token: String?, deviceId: String): String {
    val base = """MediaBrowser Client="$CLIENT_NAME", Device="$DEVICE_NAME", DeviceId="$deviceId", Version="$CLIENT_VERSION""""
    return if (token.isNullOrBlank()) base else """$base, Token="$token""""
}

/** Builds a human-readable subtitle for a Jellyfin item row. */
internal fun itemSubtitle(o: JSONObject): String {
    val type = o.optString("Type")
    return when (type) {
        "Episode" -> {
            val series = o.optString("SeriesName")
            val season = o.optInt("ParentIndexNumber", -1)
            val ep = o.optInt("IndexNumber", -1)
            val code = when {
                season >= 0 && ep >= 0 -> "S%d:E%d".format(season, ep)
                ep >= 0 -> "E%d".format(ep)
                else -> ""
            }
            listOf(series, code).filter { it.isNotBlank() }.joinToString(" · ")
        }
        "Audio" -> {
            val artist = o.optJSONArray("Artists")?.optString(0)?.takeIf { it.isNotBlank() }
                ?: o.optString("AlbumArtist").takeIf { it.isNotBlank() }
                ?: ""
            val album = o.optString("Album")
            listOf(artist, album).filter { it.isNotBlank() }.joinToString(" · ")
        }
        "MusicAlbum" -> {
            val artist = o.optString("AlbumArtist")
            val year = o.optInt("ProductionYear", 0).takeIf { it > 0 }?.toString().orEmpty()
            listOf(artist, year).filter { it.isNotBlank() }.joinToString(" · ")
        }
        else -> {
            o.optInt("ProductionYear", 0).takeIf { it > 0 }?.toString()
                ?: o.optString("SeriesName")
        }
    }
}

/** Parses Jellyfin API item list responses (either `{ "Items": [...] }` or a top-level `[...]`). */
internal fun parseItemsJson(json: String): List<JellyfinItem> {
    val trimmed = json.trim()
    val arr: JSONArray = when {
        trimmed.startsWith("[") -> runCatching { JSONArray(trimmed) }.getOrNull()
        else -> runCatching { JSONObject(trimmed).optJSONArray("Items") }.getOrNull()
    } ?: return emptyList()
    val out = ArrayList<JellyfinItem>(arr.length())
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val id = o.optString("Id")
        val name = o.optString("Name")
        if (id.isBlank() || name.isBlank() || !isJellyfinItemId(id)) continue
        out += JellyfinItem(
            id = id,
            name = name,
            subtitle = itemSubtitle(o),
            type = o.optString("Type"),
            isFolder = o.optBoolean("IsFolder", false),
            runTimeTicks = o.optLong("RunTimeTicks", 0L),
        )
    }
    return out
}

/** Performs a GET request against [url] with optional Jellyfin auth headers. */
internal fun httpGet(url: String, token: String? = null, deviceId: String = "android-auto"): String {
    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 8_000
        readTimeout = 12_000
        setRequestProperty("Accept", "application/json")
        setRequestProperty("Authorization", authHeader(token, deviceId))
        if (!token.isNullOrBlank()) setRequestProperty("X-Emby-Token", token)
    }
    try {
        val code = conn.responseCode
        if (code !in 200..299) throw java.io.IOException("HTTP $code")
        return conn.inputStream.bufferedReader().use { it.readText() }
    } finally {
        conn.disconnect()
    }
}

/** Probes candidate API URLs for `/System/Info/Public`; returns `(apiBaseUrl, serverName)` or null. */
internal fun probeServer(enteredUrl: String): Pair<String, String>? {
    for (candidate in serverProbeCandidates(enteredUrl)) {
        val name = runCatching {
            val body = httpGet("$candidate/System/Info/Public")
            val json = JSONObject(body)
            if (!json.has("ServerName") && !json.has("Id") && !json.has("Version")) return@runCatching null
            json.optString("ServerName").ifBlank { "Jellyfin" }
        }.getOrNull()
        if (name != null) return candidate to name
    }
    return null
}

/** Builds the Jellyfin REST API endpoint for a MediaBrowserService [parentId]. */
internal fun mediaEndpoint(creds: JellyfinCredentials, parentId: String): String? {
    if (!creds.isAuthenticated) return null
    val base = creds.serverUrl
    val uid = URLEncoder.encode(creds.userId, "UTF-8")
    return when {
        parentId == FOLDER_RESUME ->
            "$base/Users/$uid/Items/Resume?Limit=30&MediaTypes=Video,Audio&Fields=SeriesName,Artists,Album,AlbumArtist,ProductionYear"
        parentId == FOLDER_NEXT_UP ->
            "$base/Shows/NextUp?UserId=$uid&Limit=30&Fields=SeriesName,ProductionYear"
        parentId == FOLDER_LATEST ->
            "$base/Users/$uid/Items/Latest?Limit=30&Fields=SeriesName,Artists,Album,AlbumArtist,ProductionYear"
        parentId == FOLDER_FAVORITES ->
            "$base/Users/$uid/Items?IsFavorite=true&Recursive=true&Limit=40&IncludeItemTypes=Movie,Episode,Audio,Video,MusicAlbum&Fields=SeriesName,Artists,Album,AlbumArtist,ProductionYear"
        parentId == FOLDER_LIBRARIES ->
            "$base/Users/$uid/Views"
        parentId.startsWith(LIB_PREFIX) -> {
            val libId = parentId.removePrefix(LIB_PREFIX).takeIf(::isJellyfinItemId) ?: return null
            "$base/Users/$uid/Items?ParentId=$libId&Limit=50&SortBy=SortName&SortOrder=Ascending&Fields=SeriesName,Artists,Album,AlbumArtist,ProductionYear"
        }
        else -> null
    }
}

/** Fetches media items for [parentId] using [creds]. */
internal fun fetchMediaItems(creds: JellyfinCredentials, parentId: String, devId: String): List<JellyfinItem> {
    val url = mediaEndpoint(creds, parentId) ?: return emptyList()
    return parseItemsJson(httpGet(url, creds.accessToken, devId))
}

/** Fetches the user's Jellyfin libraries (views) for the car "Go to" menu. */
internal fun fetchLibraries(creds: JellyfinCredentials, devId: String): List<JellyfinItem> =
    fetchMediaItems(creds, FOLDER_LIBRARIES, devId)

/** Searches Jellyfin for [query] and returns the first playable item (Movie, Episode, Audio, Video), or null. */
internal fun searchFirstPlayable(creds: JellyfinCredentials, query: String, devId: String): JellyfinItem? {
    if (!creds.isAuthenticated || query.isBlank()) return null
    val uid = URLEncoder.encode(creds.userId, "UTF-8")
    val q = URLEncoder.encode(query, "UTF-8")
    val url = "${creds.serverUrl}/Users/$uid/Items?SearchTerm=$q&Recursive=true&Limit=15" +
        "&IncludeItemTypes=Movie,Episode,Audio,Video&Fields=SeriesName,Artists,Album,AlbumArtist,ProductionYear"
    return runCatching { parseItemsJson(httpGet(url, creds.accessToken, devId)).firstOrNull { !it.isFolder } }.getOrNull()
}

/** Artwork size capped at 320 px on the longest side, proportion kept; smaller art is left as is. */
internal fun artSize(w: Int, h: Int): Pair<Int, Int> {
    val scale = 320.0 / maxOf(w, h)
    return if (scale >= 1) w to h else Math.round(w * scale).toInt() to Math.round(h * scale).toInt()
}
