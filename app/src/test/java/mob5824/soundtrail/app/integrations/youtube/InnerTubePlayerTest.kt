package mob5824.soundtrail.app.integrations.youtube

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class InnerTubePlayerTest {

    @Test fun `player order tries PO-token-free clients before legacy mobile and TV fallbacks`() {
        assertEquals(InnerTubeClient.VISIONOS, InnerTubeClient.PLAYER_ORDER[0])
        assertEquals(InnerTubeClient.IOS_PRODUCER, InnerTubeClient.PLAYER_ORDER[1])
        assertTrue(InnerTubeClient.PLAYER_ORDER.contains(InnerTubeClient.ANDROID_MUSIC))
        assertTrue(InnerTubeClient.PLAYER_ORDER.contains(InnerTubeClient.IOS))
        assertTrue(InnerTubeClient.PLAYER_ORDER.contains(InnerTubeClient.TV_SIMPLY))
        assertEquals(InnerTubeClient.VISIONOS, InnerTubeClient.clientByKey("visionos"))
        assertEquals(InnerTubeClient.IOS_PRODUCER, InnerTubeClient.clientByKey("IOS_PRODUCER"))
    }

    @Test fun `client context carries the matching device profile and visitor token`() {
        val visionCtx = InnerTubeClient.buildContext(InnerTubeClient.VISIONOS, "CgtTestVisitor123")
        val visionClient = visionCtx.getJSONObject("client")
        assertEquals("VISIONOS", visionClient.getString("clientName"))
        assertEquals("1.02", visionClient.getString("clientVersion"))
        assertEquals("Apple", visionClient.getString("deviceMake"))
        assertEquals("RealityDevice17,1", visionClient.getString("deviceModel"))
        assertEquals("visionOS", visionClient.getString("osName"))
        assertEquals("CgtTestVisitor123", visionClient.getString("visitorData"))

        val producerCtx = InnerTubeClient.buildContext(InnerTubeClient.IOS_PRODUCER, null)
        val producerClient = producerCtx.getJSONObject("client")
        assertEquals("IOS_PRODUCER", producerClient.getString("clientName"))
        assertEquals("iPhone16,2", producerClient.getString("deviceModel"))
        assertEquals("MOBILE", producerClient.getString("platform"))
        assertFalse(producerClient.has("visitorData"))
    }

    @Test fun `native and app clients do not send web Origin or Referer headers`() {
        listOf(
            InnerTubeClient.VISIONOS,
            InnerTubeClient.IOS_PRODUCER,
            InnerTubeClient.ANDROID_MUSIC,
            InnerTubeClient.IOS,
            InnerTubeClient.TV_SIMPLY
        ).forEach { client ->
            val headers = InnerTubeClient.headers(client, "CgtVisitor999")
            assertNull("${client.key} should not send Origin", headers["Origin"])
            assertNull("${client.key} should not send Referer", headers["Referer"])
            assertEquals(client.numericId, headers["X-YouTube-Client-Name"])
            assertEquals(client.version, headers["X-YouTube-Client-Version"])
            assertEquals("CgtVisitor999", headers["X-Goog-Visitor-Id"])
        }

        val webHeaders = InnerTubeClient.headers(InnerTubeClient.WEB_REMIX, null)
        assertEquals("https://music.youtube.com", webHeaders["Origin"])
        assertEquals("https://music.youtube.com/", webHeaders["Referer"])
        assertNull(webHeaders["X-Goog-Visitor-Id"])
    }

    @Test fun `bot check classification distinguishes human verification from ordinary refusals`() {
        assertTrue(YouTubeMusicApi.isBotCheckReason("LOGIN_REQUIRED", "Sign in to confirm you're not a bot"))
        assertTrue(YouTubeMusicApi.isBotCheckReason("LOGIN_REQUIRED", ""))
        assertTrue(YouTubeMusicApi.isBotCheckReason("ERROR", "Please verify you are human"))
        assertTrue(YouTubeMusicApi.isBotCheckReason("ERROR", "YouTube is requiring a captcha challenge"))
        assertFalse(YouTubeMusicApi.isBotCheckReason("UNPLAYABLE", "Video unavailable in your country"))
        assertFalse(YouTubeMusicApi.isBotCheckReason("AGE_CHECK_REQUIRED", "Sign in to confirm your age"))
        assertFalse(YouTubeMusicApi.isBotCheckReason("AGE_CHECK_REQUIRED", "Verify your age"))
    }

    @Test fun `parsePlayer prefers 128k AAC-LC itag 140 over 48k HE-AAC itag 139`() {
        val response = JSONObject()
            .put("playabilityStatus", JSONObject().put("status", "OK"))
            .put(
                "videoDetails",
                JSONObject()
                    .put("videoId", "dQw4w9WgXcQ")
                    .put("title", "Sample Track")
                    .put("author", "Sample Artist")
                    .put("lengthSeconds", "213")
            )
            .put(
                "streamingData",
                JSONObject().put(
                    "adaptiveFormats",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("itag", 139)
                                .put("mimeType", "audio/mp4; codecs=\"mp4a.40.5\"")
                                .put("averageBitrate", 48800)
                                .put("url", "https://rr1.googlevideo.com/videoplayback?itag=139")
                        )
                        .put(
                            JSONObject()
                                .put("itag", 140)
                                .put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
                                .put("averageBitrate", 130420)
                                .put("url", "https://rr1.googlevideo.com/videoplayback?itag=140")
                        )
                )
            )

        val stream = YouTubeMusicApi.parsePlayer(
            response,
            "dQw4w9WgXcQ",
            InnerTubeClient.VISIONOS,
            YouTubeMusicApi.DEFAULT_TARGET_BITRATE
        )
        assertNotNull(stream)
        assertEquals("https://rr1.googlevideo.com/videoplayback?itag=140", stream.url)
        assertEquals("VISIONOS", stream.sourceLabel)
        assertEquals(InnerTubeClient.VISIONOS.userAgent, stream.headers["User-Agent"])
        assertEquals("bytes=0-", stream.headers["Range"])
        assertEquals("audio/mp4", stream.mimeType)
    }

    @Test fun `parsePlayer populates fallback options and omits Range on HLS streams`() {
        val response = JSONObject()
            .put("playabilityStatus", JSONObject().put("status", "OK"))
            .put(
                "videoDetails",
                JSONObject()
                    .put("videoId", "J7p4bzqLvCw")
                    .put("title", "Blinding Lights")
                    .put("author", "The Weeknd")
                    .put("lengthSeconds", "201")
            )
            .put(
                "streamingData",
                JSONObject()
                    .put(
                        "adaptiveFormats",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put("itag", 140)
                                    .put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
                                    .put("averageBitrate", 129500)
                                    .put("url", "https://rr1.googlevideo.com/videoplayback?itag=140")
                            )
                            .put(
                                JSONObject()
                                    .put("itag", 251)
                                    .put("mimeType", "audio/webm; codecs=\"opus\"")
                                    .put("averageBitrate", 128900)
                                    .put("url", "https://rr1.googlevideo.com/videoplayback?itag=251")
                            )
                    )
                    .put("hlsManifestUrl", "https://manifest.googlevideo.com/api/manifest/hls_variant/master.m3u8")
            )

        val stream = YouTubeMusicApi.parsePlayer(
            response,
            "J7p4bzqLvCw",
            InnerTubeClient.VISIONOS,
            YouTubeMusicApi.DEFAULT_TARGET_BITRATE
        )
        assertNotNull(stream)
        val options = stream.allOptions()
        assertEquals(4, options.size)
        assertEquals("https://rr1.googlevideo.com/videoplayback?itag=140", options[0].url)
        assertEquals("bytes=0-", options[0].headers["Range"])
        assertEquals("https://rr1.googlevideo.com/videoplayback?itag=251", options[1].url)
        assertEquals("bytes=0-", options[1].headers["Range"])
        assertEquals("https://manifest.googlevideo.com/api/manifest/hls_variant/master.m3u8", options[2].url)
        assertNull(options[2].headers["Range"])
        assertEquals("https://rr1.googlevideo.com/videoplayback?itag=140", options[3].url)
        assertNull(options[3].headers["Range"])

        val hlsOnlyResponse = JSONObject()
            .put("playabilityStatus", JSONObject().put("status", "OK"))
            .put(
                "videoDetails",
                JSONObject()
                    .put("videoId", "J7p4bzqLvCw")
                    .put("title", "Blinding Lights")
                    .put("author", "The Weeknd")
                    .put("lengthSeconds", "201")
            )
            .put(
                "streamingData",
                JSONObject().put("hlsManifestUrl", "https://manifest.googlevideo.com/api/manifest/hls_variant/master.m3u8")
            )
        val hlsStream = YouTubeMusicApi.parsePlayer(
            hlsOnlyResponse,
            "J7p4bzqLvCw",
            InnerTubeClient.IOS,
            YouTubeMusicApi.DEFAULT_TARGET_BITRATE
        )
        assertNotNull(hlsStream)
        assertTrue(hlsStream.hls)
        assertNull(hlsStream.headers["Range"])
    }

    @Test fun `parseBestAudioHlsUri selects 128k AAC itag 234 over 48k HE-AAC itag 233`() {
        val master = """
            #EXTM3U
            #EXT-X-INDEPENDENT-SEGMENTS
            #EXT-X-MEDIA:URI="https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/233/playlist/index.m3u8",TYPE=AUDIO,GROUP-ID="233",NAME="Default",DEFAULT=YES
            #EXT-X-MEDIA:URI="https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/234/playlist/index.m3u8",TYPE=AUDIO,GROUP-ID="234",NAME="Default",DEFAULT=YES
            #EXT-X-STREAM-INF:BANDWIDTH=600000,AUDIO="234"
            https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/270/playlist/index.m3u8
        """.trimIndent()
        assertEquals(
            "https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/234/playlist/index.m3u8",
            YouTubeMusicApi.parseBestAudioHlsUri(master)
        )
        assertEquals("", YouTubeMusicApi.parseBestAudioHlsUri("#EXTM3U\n"))
        assertEquals("", YouTubeMusicApi.parseBestAudioHlsUri(null))
    }

    @Test fun `parsePlayer flags LOGIN_REQUIRED bot checks on the thrown exception`() {
        val response = JSONObject().put(
            "playabilityStatus",
            JSONObject()
                .put("status", "LOGIN_REQUIRED")
                .put("reason", "Sign in to confirm you're not a bot")
        )
        try {
            YouTubeMusicApi.parsePlayer(
                response,
                "dQw4w9WgXcQ",
                InnerTubeClient.VISIONOS,
                YouTubeMusicApi.DEFAULT_TARGET_BITRATE
            )
            fail("Expected PlayabilityException")
        } catch (error: YouTubeMusicApi.PlayabilityException) {
            assertTrue(error.botCheck)
            assertEquals("LOGIN_REQUIRED", error.status)
        }
    }
}
