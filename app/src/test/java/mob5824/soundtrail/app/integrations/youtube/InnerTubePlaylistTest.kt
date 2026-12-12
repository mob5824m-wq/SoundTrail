package mob5824.soundtrail.app.integrations.youtube

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.MainSources
import mob5824.soundtrail.app.integrations.CoverArtPolicy
import mob5824.soundtrail.app.integrations.YouTubeMusicCollection
import mob5824.soundtrail.app.integrations.YouTubeMusicPlaylistScope

class InnerTubePlaylistTest {

    @Test fun `community playlist search items parse curator, track count and VL browse id`() {
        val responsiveItem = JSONObject()
            .put(
                "navigationEndpoint",
                JSONObject().put(
                    "browseEndpoint",
                    JSONObject()
                        .put("browseId", "VLPL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i")
                        .put(
                            "browseEndpointContextSupportedConfigs",
                            JSONObject().put(
                                "browseEndpointContextMusicConfig",
                                JSONObject().put("pageType", "MUSIC_PAGE_TYPE_PLAYLIST")
                            )
                        )
                )
            )
            .put(
                "flexColumns",
                JSONArray()
                    .put(flexColumn("Late Night Coding Lofi"))
                    .put(flexColumn("Community playlist • Alex Rivera • 48 songs"))
            )
            .put(
                "thumbnail",
                JSONObject().put(
                    "musicThumbnailRenderer",
                    JSONObject().put(
                        "thumbnail",
                        JSONObject().put(
                            "thumbnails",
                            JSONArray().put(
                                JSONObject().put("url", "https://lh3.googleusercontent.com/cover=w512-h512")
                            )
                        )
                    )
                )
            )

        val root = JSONObject().put(
            "contents",
            JSONArray().put(JSONObject().put("musicResponsiveListItemRenderer", responsiveItem))
        )
        val items = YouTubeMusicApi.parseItems(root, true)
        assertEquals(1, items.size)
        val playlist = items[0]
        assertTrue(playlist.isPlaylist)
        assertEquals("VLPL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i", playlist.id)
        assertEquals("Late Night Coding Lofi", playlist.title)
        assertEquals("Alex Rivera", playlist.author)
        assertEquals(48, playlist.trackCount)
        assertEquals("48 songs", playlist.subtitle)
        assertEquals("https://lh3.googleusercontent.com/cover=w512-h512", playlist.thumbnailUrl)
    }

    @Test fun `multi-column desktop flex columns and overlay watchPlaylistEndpoint resolve as playlists`() {
        val overlayOnlyItem = JSONObject()
            .put(
                "flexColumns",
                JSONArray()
                    .put(flexColumn("90s Boom Bap Crates"))
                    .put(flexColumn("DJ Nova"))
                    .put(flexColumn("72 tracks"))
                    .put(flexColumn("14K views"))
            )
            .put(
                "overlay",
                JSONObject().put(
                    "musicItemThumbnailOverlayRenderer",
                    JSONObject().put(
                        "content",
                        JSONObject().put(
                            "musicPlayButtonRenderer",
                            JSONObject().put(
                                "playNavigationEndpoint",
                                JSONObject().put(
                                    "watchPlaylistEndpoint",
                                    JSONObject().put("playlistId", "PL9876543210abcdef1234")
                                )
                            )
                        )
                    )
                )
            )

        val root = JSONObject().put("musicResponsiveListItemRenderer", overlayOnlyItem)
        val playlist = YouTubeMusicApi.parseItems(root, true).single()
        assertTrue(playlist.isPlaylist)
        assertEquals("VLPL9876543210abcdef1234", playlist.id)
        assertEquals("90s Boom Bap Crates", playlist.title)
        assertEquals("DJ Nova", playlist.author)
        assertEquals(72, playlist.trackCount)
        assertEquals("72 tracks · 14K views", playlist.subtitle)
    }

    @Test fun `extractPlaylistBrowseId accepts pasted public playlist links and ids without claiming search queries`() {
        val id = "PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i"
        assertEquals(
            "VL$id",
            YouTubeMusicApi.extractPlaylistBrowseId("https://music.youtube.com/playlist?list=$id")
        )
        assertEquals(
            "VL$id",
            YouTubeMusicApi.extractPlaylistBrowseId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=$id")
        )
        assertEquals("VL$id", YouTubeMusicApi.extractPlaylistBrowseId(id))
        assertEquals("VL$id", YouTubeMusicApi.extractPlaylistBrowseId("VL$id"))

        // Ordinary search phrases, private short lists, and personal radio mixes stay text queries.
        assertEquals("", YouTubeMusicApi.extractPlaylistBrowseId("chill lofi community"))
        assertEquals("", YouTubeMusicApi.extractPlaylistBrowseId("indie"))
        assertEquals("", YouTubeMusicApi.extractPlaylistBrowseId("https://music.youtube.com/playlist?list=WL"))
        assertEquals("", YouTubeMusicApi.extractPlaylistBrowseId("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDMMdQw4w9WgXcQ"))
    }

    @Test fun `parseCollectionTracks keeps more than 60 tracks and supports web playlistVideoListRenderer fallback`() {
        val shelfContents = JSONArray()
        for (i in 0 until 85) {
            val videoId = String.format("vid%08d", i) // 11 characters
            val row = JSONObject()
                .put("playlistItemData", JSONObject().put("videoId", videoId))
                .put(
                    "flexColumns",
                    JSONArray()
                        .put(flexColumn("Track $i"))
                        .put(flexColumn("Artist $i"))
                )
            shelfContents.put(JSONObject().put("musicResponsiveListItemRenderer", row))
        }
        val remixPage = JSONObject().put(
            "contents",
            JSONObject().put(
                "twoColumnBrowseResultsRenderer",
                JSONObject().put(
                    "secondaryContents",
                    JSONObject().put(
                        "sectionListRenderer",
                        JSONObject().put(
                            "contents",
                            JSONArray().put(
                                JSONObject().put(
                                    "musicPlaylistShelfRenderer",
                                    JSONObject().put("contents", shelfContents)
                                )
                            )
                        )
                    )
                )
            )
        )
        val parsedRemix = YouTubeMusicApi.parseCollectionTracks(remixPage, true)
        assertEquals(85, parsedRemix.size)
        assertEquals("vid00000000", parsedRemix.first().id)
        assertEquals("vid00000084", parsedRemix.last().id)

        val webContents = JSONArray().put(
            JSONObject().put(
                "playlistVideoRenderer",
                JSONObject()
                    .put("videoId", "dQw4w9WgXcQ")
                    .put("title", runs("Indie Upload"))
                    .put("shortBylineText", runs("Bedroom Producer"))
                    .put("lengthText", JSONObject().put("simpleText", "3:33"))
            )
        )
        val webPage = JSONObject().put(
            "contents",
            JSONObject().put(
                "playlistVideoListRenderer",
                JSONObject().put("contents", webContents)
            )
        )
        val parsedWeb = YouTubeMusicApi.parseCollectionTracks(webPage, false)
        assertEquals(1, parsedWeb.size)
        assertEquals("dQw4w9WgXcQ", parsedWeb[0].id)
        assertEquals("Indie Upload", parsedWeb[0].title)
        assertEquals("Bedroom Producer", parsedWeb[0].author)
        assertEquals(213L, parsedWeb[0].durationSec)
    }

    @Test fun `parsePlaylistHeader reads responsive header title, curator and song count`() {
        val raw = JSONObject().put(
            "header",
            JSONObject().put(
                "musicResponsiveHeaderRenderer",
                JSONObject()
                    .put("title", runs("Rainy Seattle Walk"))
                    .put("straplineTextOne", runs("Maya Lin"))
                    .put("subtitle", runs("Community playlist • 2026"))
                    .put("secondSubtitle", runs("34 songs"))
            )
        )
        val header = YouTubeMusicApi.parsePlaylistHeader(raw, "PL1234567890abcdef")
        assertEquals("VLPL1234567890abcdef", header.id)
        assertEquals("Rainy Seattle Walk", header.title)
        assertEquals("Maya Lin", header.author)
        assertEquals(34, header.trackCount)
    }

    @Test fun `collection metadata line and cover thumbnail key stay clean and strictly https`() {
        val collection = YouTubeMusicCollection(
            browseId = "VLPL1234567890abcdef",
            title = "Morning Espresso",
            author = "Cafe Nord",
            trackCount = 29,
            subtitle = "29 songs",
            isCommunity = true,
            thumbnailUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"
        )
        assertEquals("Community · Cafe Nord · 29 songs", collection.metadataLine())
        assertEquals(
            "ytthumb:https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
            CoverArtPolicy.youTubeThumbnailKey(collection.thumbnailUrl)
        )
        assertNull(CoverArtPolicy.youTubeThumbnailKey("http://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"))
        assertNull(CoverArtPolicy.youTubeThumbnailKey("https://evil.example.com/thumb.jpg"))
    }

    @Test fun `playlist search defaults to the community playlist shelf`() {
        assertEquals("Community", YouTubeMusicPlaylistScope.COMMUNITY.label)
        val serviceSource = MainSources.read("integrations/YouTubeMusicService.kt")
        assertTrue(serviceSource.contains("scope: YouTubeMusicPlaylistScope = YouTubeMusicPlaylistScope.COMMUNITY"))
        assertTrue(serviceSource.contains("YouTubeMusicApi.MODE_COMMUNITY"))
    }

    private fun runs(text: String): JSONObject =
        JSONObject().put("runs", JSONArray().put(JSONObject().put("text", text)))

    private fun flexColumn(text: String): JSONObject =
        JSONObject().put(
            "musicResponsiveListItemFlexColumnRenderer",
            JSONObject().put("text", runs(text))
        )
}
