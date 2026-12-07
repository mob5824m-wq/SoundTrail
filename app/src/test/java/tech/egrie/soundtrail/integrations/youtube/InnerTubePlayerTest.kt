package tech.egrie.soundtrail.integrations.youtube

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
        assertEquals("audio/mp4", stream.mimeType)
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
