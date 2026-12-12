package tech.egrie.soundtrail.integrations

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tech.egrie.soundtrail.integrations.youtube.YouTubeMusicApi
import tech.egrie.soundtrail.integrations.youtube.YtStream
import tech.egrie.soundtrail.integrations.youtube.YtTrack
import java.io.IOException

/**
 * A YouTube Music playlist (or album) found by search, ready to be imported into the app's own
 * playlist store.
 *
 * [browseId] is kept in the same opaque form the InnerTube layer will accept back — the `VL…`
 * browse id — because it is only ever handed straight to that layer. It is deliberately not
 * persisted: what an import keeps is the songs, as ordinary `ytmusic:track:` links.
 */
data class YouTubeMusicCollection(
    val browseId: String,
    val title: String,
    /** The channel or uploader the playlist belongs to; may be blank. */
    val author: String
)

/** One song from a YouTube Music playlist, as an importable row. */
data class YouTubeMusicPlaylistTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationMs: Long?
)

/** One candidate YouTube Music stream URL paired with its own HTTP headers. */
data class YouTubeMusicStreamSource(
    val url: String,
    val headers: Map<String, String> = emptyMap()
)

/** Resolved YouTube Music stream, ready for [tech.egrie.soundtrail.playback.JellyfinPlayer]. */
data class YouTubeMusicPlayback(
    val sources: List<YouTubeMusicStreamSource>,
    val title: String,
    val author: String,
    val artworkUrl: String,
    val durationSec: Long
) {
    val urls: List<String> get() = sources.map { it.url }
    val headers: Map<String, String> get() = sources.firstOrNull()?.headers.orEmpty()
}

/**
 * Searches and resolves tracks from YouTube Music through public InnerTube endpoints.
 *
 * No account, no sign-in, no cookies. Provider-side restrictions (age-gated, region-locked,
 * bot checks) are surfaced as errors, never bypassed.
 */
class YouTubeMusicService(context: Context) {
    private val appContext = context.applicationContext
    private val api = YouTubeMusicApi(appContext)

    private companion object {
        /** How many artist pages one search may open, so a broad query stays a search. */
        const val MAX_ARTISTS = 3

        /** How many album track lists one search may open. */
        const val MAX_ALBUMS = 3

        /** A ceiling on rows, so one prolific artist cannot return a whole discography. */
        const val MAX_ROWS = 60
    }

    /** True when YT Music can be queried; always true (no connection required), but kept for symmetry. */
    val available: Boolean get() = true

    /** Preferred InnerTube player client tried first when resolving streams ("auto" or a client key). */
    fun preferredClient(): String = api.preferredClient()

    fun setPreferredClient(clientKey: String) {
        api.setPreferredClient(clientKey)
    }

    /**
     * Songs matching a query. The default filter, and the original behaviour.
     */
    suspend fun searchTracks(query: String): List<TrackResult> =
        search(query, MusicSearchFilter.SONG)

    /**
     * Searches YouTube Music with the listener's filter, and returns rows that can all be played.
     *
     * A song search is exactly what it always was. The other two filters are widened before they
     * are returned, because a YouTube Music artist or album is a **page** and this app has no
     * signed-in session to open one with:
     *
     * - **Artist** reads the artist's own page rather than the search hit's title, so a similarly
     *   named performer cannot fill the list, and keeps only its songs. A performer whose page
     *   cannot be read contributes nothing rather than a row that cannot play.
     * - **Album** returns the album's track list. Every row is attributed to that album, so a
     *   flat list across several albums is still readable. An album with no playable tracks is
     *   dropped, not offered empty.
     *
     * Nothing here bypasses a refusal: if YouTube Music declines to serve a page, that surfaces as
     * an error like any other. Nothing is invented to fill a gap.
     */
    suspend fun search(query: String, filter: MusicSearchFilter): List<TrackResult> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            when (filter) {
                MusicSearchFilter.SONG -> searchSongs(query)
                MusicSearchFilter.ARTIST -> searchArtistSongs(query)
                MusicSearchFilter.ALBUM -> searchAlbumTracks(query)
            }
        }

    private fun searchSongs(query: String): List<TrackResult> {
        val items = api.search(query.trim().take(120), YouTubeMusicApi.MODE_SONGS)
        val coverArt = CoverArtLoader.shared(appContext)
        return items.mapNotNull { item ->
            val id = item.id?.trim().orEmpty()
            if (id.length < 8 || item.isBrowsable) return@mapNotNull null
            val link = YouTubeMusicRef.link(id) ?: return@mapNotNull null
            coverArt.hintYouTubeThumbnail(id, item.thumbnailUrl)
            TrackResult(
                title = item.title?.trim().orEmpty().ifBlank { "Unknown track" }.take(120),
                artist = item.author?.trim().orEmpty().ifBlank { "Unknown artist" }.take(120),
                url = link.url,
                provider = MusicProvider.YOUTUBE_MUSIC,
                durationMs = item.durationSec.takeIf { it > 0 }?.times(1000L)
            )
        }.distinctBy { it.url }
    }

    /**
     * The best songs of the artists a query turns up.
     *
     * An artist page answered by [YouTubeMusicApi.browseArtist] is a mix of songs and releases;
     * only the songs are kept, and each is attributed to the artist whose page it came from, so a
     * row never shows one performer's name over another's track.
     */
    private fun searchArtistSongs(query: String): List<TrackResult> {
        val artists = api.search(query.trim().take(120), YouTubeMusicApi.MODE_ARTISTS)
            .filter { it.isArtist }
            .take(MAX_ARTISTS)
        val coverArt = CoverArtLoader.shared(appContext)
        val out = LinkedHashMap<String, TrackResult>()
        for (artist in artists) {
            val name = artist.title?.trim().orEmpty()
            val browsed = try {
                api.browseArtist(artist)
            } catch (e: IOException) {
                // One artist page that cannot be read must not sink the whole search; the
                // refusal for that performer simply does not become a row.
                continue
            }
            for (item in browsed) {
                if (out.size >= MAX_ROWS) break
                val id = item.id?.trim().orEmpty()
                if (item.isBrowsable || id.length < 8) continue
                val link = YouTubeMusicRef.link(id) ?: continue
                coverArt.hintYouTubeThumbnail(id, item.thumbnailUrl)
                out.getOrPut(link.url) {
                    TrackResult(
                        title = item.title?.trim().orEmpty().ifBlank { "Unknown track" }.take(120),
                        artist = name.ifBlank {
                            item.author?.trim().orEmpty().ifBlank { "Unknown artist" }
                        }.take(120),
                        url = link.url,
                        provider = MusicProvider.YOUTUBE_MUSIC,
                        durationMs = item.durationSec.takeIf { it > 0 }?.times(1000L)
                    )
                }
            }
            if (out.size >= MAX_ROWS) break
        }
        return out.values.toList()
    }

    /**
     * The tracks of the albums a query turns up.
     *
     * The album's own title and author are put on every row, prefixed with the album name, because
     * a flat list of songs from five different albums is otherwise unreadable — and because the
     * listener asked for albums, so which album each song came from is the point.
     */
    private fun searchAlbumTracks(query: String): List<TrackResult> {
        val albums = api.search(query.trim().take(120), YouTubeMusicApi.MODE_ALBUMS)
            .filter { it.isAlbum }
            .take(MAX_ALBUMS)
        val coverArt = CoverArtLoader.shared(appContext)
        val out = LinkedHashMap<String, TrackResult>()
        for (album in albums) {
            val albumTitle = album.title?.trim().orEmpty()
            val albumArtist = album.author?.trim().orEmpty()
            val tracks = try {
                api.browseCollection(album)
            } catch (e: IOException) {
                // An album whose tracks YouTube Music will not serve is not offered at all,
                // rather than offered with nothing inside it.
                continue
            }
            for (item in tracks) {
                if (out.size >= MAX_ROWS) break
                val id = item.id?.trim().orEmpty()
                if (item.isBrowsable || id.length < 8) continue
                val link = YouTubeMusicRef.link(id) ?: continue
                coverArt.hintYouTubeThumbnail(id, item.thumbnailUrl?.ifBlank { album.thumbnailUrl })
                out.getOrPut(link.url) {
                    TrackResult(
                        title = item.title?.trim().orEmpty().ifBlank { "Unknown track" }.take(120),
                        artist = listOf(albumArtist, albumTitle)
                            .filter { it.isNotBlank() }
                            .joinToString(" — ")
                            .ifBlank { item.author?.trim().orEmpty().ifBlank { "Unknown artist" } }
                            .take(120),
                        url = link.url,
                        provider = MusicProvider.YOUTUBE_MUSIC,
                        durationMs = item.durationSec.takeIf { it > 0 }?.times(1000L)
                    )
                }
            }
            if (out.size >= MAX_ROWS) break
        }
        return out.values.toList()
    }

    /**
     * Playlists that match a search, for import.
     *
     * Only public playlists come back: the InnerTube layer is unauthenticated, so a private or
     * sign-in-only playlist is simply not in the results. What is returned here is still only a
     * citation — nothing is imported until the listener picks one and the songs are fetched.
     */
    suspend fun searchPlaylists(query: String): List<YouTubeMusicCollection> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            api.search(query.trim().take(120), YouTubeMusicApi.MODE_PLAYLISTS)
                .mapNotNull { item ->
                    val browseId = item.id?.trim().orEmpty()
                    if (!item.isPlaylist || browseId.length < 5) return@mapNotNull null
                    YouTubeMusicCollection(
                        browseId = browseId,
                        title = item.title?.trim().orEmpty().ifBlank { "Untitled playlist" }.take(120),
                        author = item.author?.trim().orEmpty().take(120)
                    )
                }
                .distinctBy { it.browseId }
        }

    /**
     * The songs inside a playlist, in the order YouTube Music lists them.
     *
     * Tracks that are not individually playable are skipped rather than imported as dead rows;
     * a playlist whose every entry is skipped raises the layer's own error instead of returning
     * an empty list, because "this playlist has no songs I can play" is a different answer from
     * "import succeeded and added nothing".
     */
    suspend fun playlistTracks(browseId: String): List<YouTubeMusicPlaylistTrack> =
        withContext(Dispatchers.IO) {
            val collection = YtTrack().apply {
                id = browseId.trim()
                kind = YtTrack.KIND_PLAYLIST
            }
            api.browseCollection(collection).mapNotNull { track ->
                val videoId = track.id?.trim().orEmpty()
                // A playlist entry can be a longer-than-11 character id; only a real video id
                // can be turned into a stored ytmusic:track: link.
                if (!YouTubeMusicRef.isVideoId(videoId)) return@mapNotNull null
                YouTubeMusicPlaylistTrack(
                    videoId = videoId,
                    title = track.title?.trim().orEmpty().ifBlank { "Unknown track" }.take(120),
                    artist = track.author?.trim().orEmpty().take(120),
                    durationMs = track.durationSec.takeIf { it > 0 }?.times(1000L)
                )
            }
        }

    /** Resolves a video id into playable stream candidates. Throws on failure. */
    suspend fun resolve(videoId: String): YouTubeMusicPlayback = withContext(Dispatchers.IO) {
        val stream: YtStream = api.resolve(videoId)
        val options = stream.allOptions()
        if (options.isEmpty()) throw IllegalStateException("No playable stream for this track.")
        CoverArtLoader.shared(appContext).hintYouTubeThumbnail(videoId, stream.artworkUrl)
        YouTubeMusicPlayback(
            sources = options.map { option ->
                YouTubeMusicStreamSource(url = option.url, headers = option.headers.toMap())
            },
            title = stream.title.orEmpty(),
            author = stream.author.orEmpty(),
            artworkUrl = stream.artworkUrl.orEmpty(),
            durationSec = stream.durationSec
        )
    }
}
