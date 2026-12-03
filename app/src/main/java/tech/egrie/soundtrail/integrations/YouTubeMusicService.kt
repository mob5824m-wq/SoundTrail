package tech.egrie.soundtrail.integrations

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tech.egrie.soundtrail.integrations.youtube.YouTubeMusicApi
import tech.egrie.soundtrail.integrations.youtube.YtStream
import tech.egrie.soundtrail.integrations.youtube.YtTrack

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

/** Resolved YouTube Music stream, ready for [tech.egrie.soundtrail.playback.JellyfinPlayer]. */
data class YouTubeMusicPlayback(
    val urls: List<String>,
    val headers: Map<String, String>,
    val title: String,
    val author: String,
    val artworkUrl: String,
    val durationSec: Long
)

/**
 * Searches and resolves tracks from YouTube Music through public InnerTube endpoints.
 *
 * No account, no sign-in, no cookies. Provider-side restrictions (age-gated, region-locked,
 * bot checks) are surfaced as errors, never bypassed.
 */
class YouTubeMusicService(context: Context) {
    private val api = YouTubeMusicApi(context.applicationContext)

    /** True when YT Music can be queried; always true (no connection required), but kept for symmetry. */
    val available: Boolean get() = true

    suspend fun searchTracks(query: String): List<TrackResult> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val items = api.search(query.trim().take(120), YouTubeMusicApi.MODE_SONGS)
        items.mapNotNull { item ->
            val id = item.id?.trim().orEmpty()
            if (id.length < 8 || item.isBrowsable) return@mapNotNull null
            val link = YouTubeMusicRef.link(id) ?: return@mapNotNull null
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

    /** Resolves a video id into a playable stream URL. Throws on failure. */
    suspend fun resolve(videoId: String): YouTubeMusicPlayback = withContext(Dispatchers.IO) {
        val stream: YtStream = api.resolve(videoId)
        if (!stream.hasStream()) throw IllegalStateException("No playable stream for this track.")
        YouTubeMusicPlayback(
            urls = listOf(stream.url),
            headers = stream.headers.toMap(),
            title = stream.title.orEmpty(),
            author = stream.author.orEmpty(),
            artworkUrl = stream.artworkUrl.orEmpty(),
            durationSec = stream.durationSec
        )
    }
}
