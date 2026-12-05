package tech.egrie.soundtrail.mood

import tech.egrie.soundtrail.integrations.MusicProvider

/**
 * Where a mood reading goes looking for music.
 *
 * Listeners can choose YouTube Music (built-in, no account needed), their own Jellyfin server,
 * or only their on-device library (pins and playlists).
 */
internal enum class MoodSearchTarget(
    val id: String,
    /** The short name this choice reads as on screen. */
    val short: String,
    /** The name the model is given, and the name shown back to the listener. */
    val label: String,
    /** How the request reads: "find music **on YouTube Music** that fits …". */
    val phrase: String,
    /** The provider its results come from; null for the listener's own pins and playlists. */
    val provider: MusicProvider?,
    val blurb: String,
    /**
     * What this choice is searching: the thing that has to be connected before it can find
     * anything. Null for choices that need no connection of their own.
     */
    val needs: String? = null
) {
    YOUTUBE_MUSIC(
        id = "youtube_music",
        short = "YouTube Music",
        label = "YouTube Music",
        phrase = "on YouTube Music",
        provider = MusicProvider.YOUTUBE_MUSIC,
        blurb = "Search and stream directly from YouTube Music with no account required."
    ),

    JELLYFIN(
        id = "jellyfin",
        short = "Jellyfin",
        label = "Jellyfin",
        phrase = "on your Jellyfin server",
        provider = MusicProvider.JELLYFIN,
        needs = "a connected Jellyfin server",
        blurb = "Your own Jellyfin server's library, searched by name and played here. The " +
            "server's permissions stay in charge of what comes back."
    ),

    LIBRARY(
        id = "library",
        short = "My library",
        label = "your own library",
        phrase = "in your own library",
        provider = null,
        blurb = "The songs you have already pinned or put in a playlist, offline copies included, " +
            "picked by name instead of by score. This is the one choice that needs no network, no " +
            "account, and no key."
    );

    companion object {
        /**
         * Default mood search source: YouTube Music works out of the box with no setup, while
         * listeners can switch to Jellyfin or My library at any time.
         */
        val default: MoodSearchTarget = YOUTUBE_MUSIC

        /**
         * The request itself, in the words the reading asked for: "find music on YouTube Music
         * that fits: …". This is the first line the model reads.
         */
        fun request(text: String, target: MoodSearchTarget): String =
            "find music ${target.phrase} that fits: \"" + text.trim() + "\""
    }

    /**
     * The sentence to show while the connection this choice searches has not been made yet — or
     * null when it is ready, or needs no connection at all.
     */
    fun missingConnection(jellyfin: Boolean): String? = when (this) {
        YOUTUBE_MUSIC -> null
        JELLYFIN -> if (jellyfin) null else "No Jellyfin server is connected yet — connect one " +
            "under Connections so its library can be searched."
        LIBRARY -> null
    }
}
