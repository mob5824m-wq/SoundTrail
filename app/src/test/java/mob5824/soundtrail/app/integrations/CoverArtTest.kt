package mob5824.soundtrail.app.integrations

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.MainSources

/**
 * Album cover art rules, verified on the JVM and against the source tree.
 *
 * Covers must come strictly from each track's own source (YouTube Music's public thumbnail CDN,
 * the listener's own Jellyfin server via an `Authorization` header, or embedded ID3/MP4 tags in
 * local audio files), stay in memory only, respect `EndpointPolicy` through `httpRequestBytes`,
 * and store the toggle inside the existing `soundtrail_settings` preference file.
 */
class CoverArtTest {
    private val jellyfinId = "a1b2c3d4e5f60718293a4b5c6d7e8f90"
    private val videoId = "dQw4w9WgXcQ"

    @Test fun `cache keys use only opaque ids and local filenames, never server addresses`() {
        assertEquals(
            "ytmusic:$videoId",
            CoverArtPolicy.cacheKey("ytmusic:track:$videoId")
        )
        assertEquals(
            "jellyfin:$jellyfinId",
            CoverArtPolicy.cacheKey("jellyfin:item:$jellyfinId")
        )
        assertEquals(
            "local:12345.mp3",
            CoverArtPolicy.cacheKey(url = null, localFile = "12345.mp3")
        )
        assertEquals(
            "local:12345.mp3|jellyfin:$jellyfinId",
            CoverArtPolicy.cacheKey(url = "jellyfin:item:$jellyfinId", localFile = "12345.mp3")
        )
        assertNull(CoverArtPolicy.cacheKey(url = null, localFile = null))
        assertNull(CoverArtPolicy.cacheKey(url = "https://open.spotify.com/track/xyz", localFile = "   "))
    }

    @Test fun `youtube cover candidates prefer validated https hints and direct i ytimg endpoints`() {
        val squareHint = "https://lh3.googleusercontent.com/a-/ALV-UjSquareCover=w544-h544"
        assertEquals(
            listOf(
                squareHint,
                "https://i.ytimg.com/vi/$videoId/mqdefault.jpg",
                "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            ),
            CoverArtPolicy.youTubeCandidates(videoId, squareHint)
        )
        assertEquals(
            listOf(
                "https://i.ytimg.com/vi/$videoId/mqdefault.jpg",
                "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            ),
            CoverArtPolicy.youTubeCandidates(videoId, null)
        )
        assertTrue(CoverArtPolicy.youTubeCandidates("bad-id").isEmpty())
    }

    @Test fun `untrusted, cleartext or credentialed thumbnail hints are rejected`() {
        assertTrue(CoverArtPolicy.isAllowedYouTubeThumbnail("https://i.ytimg.com/vi/$videoId/mqdefault.jpg"))
        assertTrue(CoverArtPolicy.isAllowedYouTubeThumbnail("https://lh3.googleusercontent.com/cover=w512"))

        // Plain HTTP, unknown third-party hosts, embedded credentials, fragments, and spaces are refused.
        assertFalse(CoverArtPolicy.isAllowedYouTubeThumbnail("http://i.ytimg.com/vi/$videoId/mqdefault.jpg"))
        assertFalse(CoverArtPolicy.isAllowedYouTubeThumbnail("https://evil.example.net/vi/$videoId/mqdefault.jpg"))
        assertFalse(CoverArtPolicy.isAllowedYouTubeThumbnail("https://user:pass@i.ytimg.com/vi/$videoId/mqdefault.jpg"))
        assertFalse(CoverArtPolicy.isAllowedYouTubeThumbnail("https://i.ytimg.com/vi/$videoId/mqdefault.jpg#frag"))
        assertFalse(CoverArtPolicy.isAllowedYouTubeThumbnail("https://i.ytimg.com/vi/$videoId/bad space.jpg"))
        assertFalse(CoverArtPolicy.isAllowedYouTubeThumbnail(""))
    }

    @Test fun `html and json error pages are rejected before bitmap decoding`() {
        assertTrue(CoverArtPolicy.isImageContentType("image/jpeg"))
        assertTrue(CoverArtPolicy.isImageContentType("image/webp; charset=binary"))
        assertTrue(CoverArtPolicy.isImageContentType(null))

        assertFalse(CoverArtPolicy.isImageContentType("text/html; charset=utf-8"))
        assertFalse(CoverArtPolicy.isImageContentType("application/json"))
        assertFalse(CoverArtPolicy.isImageContentType("application/problem+json"))
    }

    @Test fun `sample sizing uses power-of-two downsampling without shrinking below target`() {
        assertEquals(1, CoverArtPolicy.sampleSizeFor(256, 256, maxDim = 256))
        assertEquals(1, CoverArtPolicy.sampleSizeFor(320, 180, maxDim = 256))
        assertEquals(2, CoverArtPolicy.sampleSizeFor(600, 600, maxDim = 256))
        assertEquals(8, CoverArtPolicy.sampleSizeFor(3000, 3000, maxDim = 256))
        assertEquals(1, CoverArtPolicy.sampleSizeFor(0, 0, maxDim = 256))
    }

    @Test fun `non-square video thumbnails crop cleanly to their center square`() {
        // YouTube mqdefault.jpg is 320x180, with the 1:1 art-track cover centered in 180x180.
        assertArrayEquals(intArrayOf(70, 0, 180), CoverArtPolicy.squareCropBounds(320, 180))
        assertArrayEquals(intArrayOf(0, 0, 256), CoverArtPolicy.squareCropBounds(256, 256))
        assertArrayEquals(intArrayOf(0, 100, 400), CoverArtPolicy.squareCropBounds(400, 600))
    }

    @Test fun `cover art loader uses httpRequestBytes, soundtrail_settings and zero disk cache`() {
        val source = MainSources.read("integrations/CoverArt.kt")
        assertTrue(
            "YouTube thumbnail fetches must go through httpRequestBytes",
            source.contains("httpRequestBytes(")
        )
        assertTrue(
            "YouTube thumbnail fetches must enforce TransportRule.HTTPS",
            source.contains("transport = TransportRule.HTTPS")
        )
        assertFalse(
            "CoverArtLoader must never open a direct URLConnection bypassing Http.kt",
            source.contains("openConnection(")
        )
        assertTrue(
            "Album cover toggle must reuse soundtrail_settings rather than creating an unguarded prefs file",
            source.contains("\"soundtrail_settings\"")
        )
        assertFalse(
            "Cover bitmaps must stay in memory and never be written to disk",
            source.contains("Bitmap.CompressFormat") || source.contains(".compress(")
        )
    }
}
