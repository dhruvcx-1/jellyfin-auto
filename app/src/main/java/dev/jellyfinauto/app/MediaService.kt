package dev.jellyfinauto.app

import android.content.ContentProvider
import android.content.ContentValues
import android.media.MediaDescription
import android.media.browse.MediaBrowser
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.service.media.MediaBrowserService
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

internal const val THUMBS_AUTHORITY = "dev.jellyfinauto.app.thumbs"

/**
 * Serves content://dev.jellyfinauto.app.thumbs/<itemId> as the Jellyfin item's Primary image:
 * Android Auto only loads browse-list artwork from content:// URIs.
 */
class ThumbProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw java.io.FileNotFoundException(uri.toString())
        val id = uri.lastPathSegment?.takeIf(::isJellyfinItemId) ?: throw java.io.FileNotFoundException(uri.toString())
        val file = File(ctx.cacheDir, "thumbs/$id.jpg")
        if (!file.exists()) {
            val creds = savedCredentials(ctx)
            if (creds.serverUrl.isEmpty()) throw java.io.FileNotFoundException("No server configured")
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            val url = itemImageUrl(creds.serverUrl, id, creds.accessToken, maxWidth = 320)
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 10_000
                if (creds.accessToken.isNotEmpty()) {
                    setRequestProperty("Authorization", authHeader(creds.accessToken, deviceId(prefs(ctx))))
                    setRequestProperty("X-Emby-Token", creds.accessToken)
                }
            }
            try {
                if (conn.responseCode !in 200..299) throw java.io.FileNotFoundException("HTTP ${conn.responseCode}")
                conn.inputStream.use { input -> tmp.outputStream().use(input::copyTo) }
                tmp.renameTo(file)
            } finally {
                tmp.delete()
                conn.disconnect()
            }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = "image/jpeg"
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

/** Title and subtitle (string ids) of the placeholder row shown when a Jellyfin browse list has no items. */
internal fun feedNotice(authenticated: Boolean, failed: Boolean) = when {
    !authenticated -> R.string.notice_signed_out to R.string.notice_signed_out_hint
    failed -> R.string.notice_failed to R.string.notice_failed_hint
    else -> R.string.notice_empty to R.string.notice_empty_hint
}

/**
 * Makes Jellyfin Auto a media source for Android Auto: the now-playing card shows metadata/artwork,
 * and the browse list offers Continue Watching, Next Up, Latest, Favorites, and Libraries.
 */
class MediaService : MediaBrowserService() {
    override fun onCreate() {
        super.onCreate()
        sessionToken = mediaSession(this).sessionToken
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot {
        if (notifyInstall(clientPackageName, installWarningNow())) notifyWrongInstall()
        return BrowserRoot("root", null)
    }

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowser.MediaItem>>) {
        fun folder(id: String, title: String) =
            MediaBrowser.MediaItem(MediaDescription.Builder().setMediaId(id).setTitle(title).build(), MediaBrowser.MediaItem.FLAG_BROWSABLE)

        if (parentId == "root") {
            result.sendResult(
                mutableListOf(
                    folder(FOLDER_RESUME, getString(R.string.continue_watching)),
                    folder(FOLDER_NEXT_UP, getString(R.string.next_up)),
                    folder(FOLDER_LATEST, getString(R.string.latest)),
                    folder(FOLDER_FAVORITES, getString(R.string.favorites)),
                    folder(FOLDER_LIBRARIES, getString(R.string.libraries)),
                )
            )
            return
        }

        result.detach()
        thread {
            val creds = savedCredentials(this)
            val devId = deviceId(prefs(this))
            val fetched = if (!creds.isAuthenticated) {
                kotlin.Result.success(emptyList())
            } else {
                runCatching { fetchMediaItems(creds, parentId, devId) }
            }
            val items = fetched.getOrDefault(emptyList()).map { item ->
                val browsable = item.isFolder && (parentId == FOLDER_LIBRARIES || item.type in setOf("CollectionFolder", "Folder", "Series", "Season", "MusicAlbum", "MusicArtist"))
                val desc = MediaDescription.Builder()
                    .setMediaId(if (browsable) LIB_PREFIX + item.id else item.id)
                    .setTitle(item.name)
                    .apply { if (item.subtitle.isNotEmpty()) setSubtitle(item.subtitle) }
                    .setIconUri(Uri.parse("content://$THUMBS_AUTHORITY/${item.id}"))
                    .build()
                MediaBrowser.MediaItem(desc, if (browsable) MediaBrowser.MediaItem.FLAG_BROWSABLE else MediaBrowser.MediaItem.FLAG_PLAYABLE)
            }.ifEmpty {
                val (title, subtitle) = feedNotice(creds.isAuthenticated, fetched.isFailure)
                listOf(
                    MediaBrowser.MediaItem(
                        MediaDescription.Builder()
                            .setMediaId("empty")
                            .setTitle(getString(title))
                            .setSubtitle(getString(subtitle))
                            .build(),
                        0
                    )
                )
            }
            mainExecutor.execute { result.sendResult(items.toMutableList()) }
        }
    }
}
