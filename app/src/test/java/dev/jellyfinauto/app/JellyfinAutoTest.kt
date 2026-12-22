package dev.jellyfinauto.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinAutoTest {

    private val hexId = "0123456789abcdef0123456789abcdef"
    private val uuidId = "01234567-89ab-cdef-0123-456789abcdef"

    @Test
    fun normalizeServerUrl_handlesCommonInputs() {
        assertEquals("http://192.168.1.50:8096", normalizeServerUrl("192.168.1.50:8096"))
        assertEquals("http://192.168.1.50:8096", normalizeServerUrl("  http://192.168.1.50:8096/  "))
        assertEquals("http://192.168.1.50:8096/web/index.html", normalizeServerUrl("http://192.168.1.50:8096/web/index.html#!/home"))
        assertEquals("http://192.168.1.50:8096/remux", normalizeServerUrl("http://192.168.1.50:8096/remux/"))
        assertEquals("http://localhost:8096", normalizeServerUrl("localhost:8096"))
        assertEquals("http://media.local", normalizeServerUrl("media.local"))
        assertEquals("https://jf.example.com", normalizeServerUrl("jf.example.com"))
        assertEquals("https://jf.example.com/jellyfin/remux", normalizeServerUrl("https://jf.example.com/jellyfin/remux#!/home"))
        assertNull(normalizeServerUrl(""))
        assertNull(normalizeServerUrl("   "))
        assertNull(normalizeServerUrl("ftp://jf.example.com"))
        assertNull(normalizeServerUrl("javascript:alert(1)"))
    }

    @Test
    fun serverProbeCandidates_resolveCustomClientsAndSubpaths() {
        assertEquals(
            listOf("https://jf.example.com"),
            serverProbeCandidates("https://jf.example.com"),
        )
        assertEquals(
            listOf("https://jf.example.com/remux", "https://jf.example.com"),
            serverProbeCandidates("https://jf.example.com/remux"),
        )
        assertEquals(
            listOf(
                "https://example.com/jellyfin/web/index.html",
                "https://example.com/jellyfin/web",
                "https://example.com/jellyfin",
            ),
            serverProbeCandidates("https://example.com/jellyfin/web/index.html"),
        )
    }

    @Test
    fun urls_doNotForceWebPath() {
        assertEquals("https://jf.example.com", jellyfinWebUrl("https://jf.example.com"))
        assertEquals("https://jf.example.com/remux", jellyfinWebUrl("https://jf.example.com/remux"))
        assertEquals("https://jf.example.com/remux/#!/home", jellyfinWebUrl("https://jf.example.com/remux", "home"))
        assertEquals("https://jf.example.com/remux/index.html#!/home", jellyfinWebUrl("https://jf.example.com/remux/index.html", "home"))
        assertEquals(
            "https://jf.example.com/remux/index.html#!/details?id=$hexId&jfa_play=1",
            itemUrl("https://jf.example.com/remux/index.html", hexId, autoPlay = true),
        )
        assertEquals(
            "https://jf.example.com/#!/search?query=sci+fi",
            jellyfinSearchUrl("https://jf.example.com", "sci fi"),
        )
        assertEquals(
            "https://jf.example.com/Items/$hexId/Images/Primary?maxWidth=320&quality=85&api_key=tok",
            itemImageUrl("https://jf.example.com", hexId, token = "tok"),
        )
        assertEquals(
            "https://jf.example.com/remux/index.html",
            extractClientBaseUrl("https://jf.example.com/remux/index.html#!/home?tab=0"),
        )
    }

    @Test
    fun itemId_extractsAndValidatesSafely() {
        assertTrue(isJellyfinItemId(hexId))
        assertTrue(isJellyfinItemId(uuidId))
        assertFalse(isJellyfinItemId("../secret"))
        assertFalse(isJellyfinItemId("short"))

        assertEquals(hexId, itemIdFromUrl("https://jf.example.com/web/index.html#!/details?id=$hexId&serverId=abc"))
        assertEquals(uuidId, itemIdFromUrl("https://jf.example.com/Items/$uuidId/Images/Primary"))
        assertEquals(hexId, sharedItemId("Check out this movie https://jf.example.com/web/index.html#!/details?id=$hexId"))
        assertNull(sharedItemId("No link here"))
    }

    @Test
    fun routeHelpers_detectHomeAndSignIn() {
        assertTrue(isHomeUrl("https://jf.example.com/web/index.html"))
        assertTrue(isHomeUrl("https://jf.example.com/web/index.html#!/home"))
        assertFalse(isHomeUrl("https://jf.example.com/web/index.html#!/details?id=$hexId"))
        assertTrue(isCarSignIn("https://jf.example.com/web/index.html#!/login.html"))
        assertTrue(isCarSignIn("https://jf.example.com/web/index.html#!/selectserver.html"))
        assertFalse(isCarSignIn("https://jf.example.com/web/index.html#!/home"))
    }

    @Test
    fun parseCredentialsJson_picksMatchingOrLatestAuthenticatedServer() {
        val raw = """
            {
              "Servers": [
                {"ManualAddress":"http://old.local:8096","UserId":"u1","AccessToken":"t1","DateLastAccessed":100},
                {"ManualAddress":"https://jf.example.com","UserId":"u2","AccessToken":"t2","DateLastAccessed":200},
                {"ManualAddress":"https://empty.example.com","UserId":"","AccessToken":"","DateLastAccessed":999}
              ]
            }
        """.trimIndent()
        val matched = parseCredentialsJson(raw, "http://old.local:8096")
        assertNotNull(matched)
        assertEquals("u1", matched!!.userId)
        assertEquals("t1", matched.accessToken)

        val latest = parseCredentialsJson(raw, "")
        assertNotNull(latest)
        assertEquals("https://jf.example.com", latest!!.serverUrl)
        assertEquals("t2", latest.accessToken)

        assertNull(parseCredentialsJson("{}", ""))
        assertNull(parseCredentialsJson("not-json", ""))
    }

    @Test
    fun parseItemsJson_parsesObjectAndArrayResponsesWithSubtitles() {
        val objJson = """
            {
              "Items": [
                {"Id":"$hexId","Name":"Pilot","Type":"Episode","SeriesName":"Show","ParentIndexNumber":1,"IndexNumber":1,"IsFolder":false},
                {"Id":"$uuidId","Name":"Movie","Type":"Movie","ProductionYear":2024,"IsFolder":false},
                {"Id":"bad-id","Name":"Skipped","Type":"Movie","IsFolder":false}
              ]
            }
        """.trimIndent()
        val items = parseItemsJson(objJson)
        assertEquals(2, items.size)
        assertEquals("Show · S1:E1", items[0].subtitle)
        assertEquals("2024", items[1].subtitle)

        val arrJson = """
            [
              {"Id":"$hexId","Name":"Song","Type":"Audio","Artists":["Artist"],"Album":"LP","IsFolder":false}
            ]
        """.trimIndent()
        val audio = parseItemsJson(arrJson)
        assertEquals(1, audio.size)
        assertEquals("Artist · LP", audio[0].subtitle)
    }

    @Test
    fun mediaEndpoint_buildsExpectedEndpointsAndRejectsUnauth() {
        val unauth = JellyfinCredentials("https://jf.example.com", "", "")
        assertNull(mediaEndpoint(unauth, FOLDER_RESUME))

        val creds = JellyfinCredentials("https://jf.example.com", "user1", "tok1")
        assertTrue(mediaEndpoint(creds, FOLDER_RESUME)!!.contains("/Users/user1/Items/Resume"))
        assertTrue(mediaEndpoint(creds, FOLDER_NEXT_UP)!!.contains("/Shows/NextUp?UserId=user1"))
        assertTrue(mediaEndpoint(creds, FOLDER_LATEST)!!.contains("/Users/user1/Items/Latest"))
        assertTrue(mediaEndpoint(creds, FOLDER_FAVORITES)!!.contains("IsFavorite=true"))
        assertTrue(mediaEndpoint(creds, FOLDER_LIBRARIES)!!.contains("/Users/user1/Views"))
        assertTrue(mediaEndpoint(creds, LIB_PREFIX + hexId)!!.contains("ParentId=$hexId"))
        assertNull(mediaEndpoint(creds, LIB_PREFIX + "../evil"))
    }

    @Test
    fun authHeader_includesTokenWhenPresent() {
        val noTok = authHeader(null, "dev1")
        assertTrue(noTok.contains("Jellyfin Auto"))
        assertFalse(noTok.contains("Token="))
        val withTok = authHeader("abc", "dev1")
        assertTrue(withTok.contains("""Token="abc""""))
    }

    @Test
    fun carRules_and_gestures_workCorrectly() {
        assertFalse(playToggleShown(mediaActive = false, playing = false))
        assertTrue(playToggleShown(mediaActive = true, playing = false))
        assertTrue(playToggleShown(mediaActive = false, playing = true))

        assertEquals(listOf("goto", "settings"), mapStrip(mediaActive = false, hasNext = false))
        assertEquals(listOf("previous", "settings"), mapStrip(mediaActive = true, hasNext = false))
        assertEquals(listOf("previous", "next", "settings"), mapStrip(mediaActive = true, hasNext = true))

        assertEquals(-10, doubleTapSkip(true, 2f, 100f, 200f, listOf(0f, 0f, 800f, 480f)))
        assertEquals(10, doubleTapSkip(true, 2f, 600f, 200f, listOf(0f, 0f, 800f, 480f)))
        assertEquals(0, doubleTapSkip(false, 2f, 600f, 200f, listOf(0f, 0f, 800f, 480f)))

        assertEquals(50000L, barTapMs(400f, 410f, listOf(0f, 400f, 800f, 420f), 100000L))
        assertNull(barTapMs(400f, 100f, listOf(0f, 400f, 800f, 420f), 100000L))

        assertEquals("1:05", clock(65))
        assertEquals("1:01:01", clock(3661))
        assertEquals(listOf("Dune", "Matrix"), addRecentSearch(listOf("Matrix", "dune"), "Dune"))
    }

    @Test
    fun installAndNavHelpers_remainFunctional() {
        assertTrue(installWarning(installer = "com.android.shell", updatedAt = 10L, ignoredAt = 0L))
        assertFalse(installWarning(installer = "com.android.vending", updatedAt = 10L, ignoredAt = 0L))
        assertEquals(R.string.notice_signed_out to R.string.notice_signed_out_hint, feedNotice(false, false))
        assertEquals(R.string.notice_failed to R.string.notice_failed_hint, feedNotice(true, true))
        assertEquals(R.string.notice_empty to R.string.notice_empty_hint, feedNotice(true, false))
        assertEquals(320 to 180, artSize(1280, 720))
        assertEquals(200 to 100, artSize(200, 100))
    }
}
