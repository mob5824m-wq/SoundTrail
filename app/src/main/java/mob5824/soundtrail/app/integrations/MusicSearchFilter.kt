package mob5824.soundtrail.app.integrations

import mob5824.soundtrail.app.integrations.youtube.YouTubeMusicApi

/**
 * What a library search is asking for: a song, a performer, or a record.
 *
 * The same three answers mean different things to each provider, and the difference is not
 * cosmetic — it decides whether a row can be played:
 *
 * - **YouTube Music** can answer all three. A song is a video id; an artist or an album is a page,
 *   which this app cannot play directly, so [YouTubeMusicService] turns an album into its songs and
 *   an artist into their most popular songs. Either way a result row stays playable.
 * - **Jellyfin** can answer songs and can *find* an artist or an album by name, but the object it
 *   returns is a collection, not audio. Those rows open the collection on the server rather than
 *   pretending a page has a stream.
 *
 * This type is deliberately tiny and pure so the query each provider is sent can be tested without
 * a device: see `JellyfinApiTest` and `SearchFilterTest`.
 */
enum class MusicSearchFilter {
    SONG,
    ARTIST,
    ALBUM;

    /** What the filter is called where the listener sees it, and in messages. */
    val label: String
        get() = when (this) {
            SONG -> "Songs"
            ARTIST -> "Artists"
            ALBUM -> "Albums"
        }

    /** The same name in the singular, for "Open artist" and the like. */
    val singular: String
        get() = when (this) {
            SONG -> "song"
            ARTIST -> "artist"
            ALBUM -> "album"
        }

    /**
     * The item types a Jellyfin search asks its server for.
     *
     * `Audio` is the only type that is itself playable. `MusicArtist` and `MusicAlbum` are the
     * library's own collection types, so asking for them returns the real objects the library
     * holds rather than a guess reconstructed from track metadata. A song search also asks for
     * `Audio` under its media type, which is what the original search did.
     */
    val jellyfinTypes: List<String>
        get() = when (this) {
            SONG -> listOf("Audio")
            ARTIST -> listOf("MusicArtist")
            ALBUM -> listOf("MusicAlbum")
        }

    /** The YouTube Music search mode that corresponds to this filter. */
    val youTubeMode: String
        get() = when (this) {
            SONG -> YouTubeMusicApi.MODE_SONGS
            ARTIST -> YouTubeMusicApi.MODE_ARTISTS
            ALBUM -> YouTubeMusicApi.MODE_ALBUMS
        }

    /**
     * True when a result of this filter is a collection rather than something that starts playing.
     *
     * The UI uses this to offer the honest action — open, not play — instead of a play button that
     * would fail when pressed.
     */
    val opensACollection: Boolean get() = this != SONG
}
