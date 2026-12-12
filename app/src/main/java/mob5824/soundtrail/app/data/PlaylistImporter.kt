package mob5824.soundtrail.app.data

import mob5824.soundtrail.app.integrations.MusicLinkParser
import mob5824.soundtrail.app.integrations.MusicProvider

/**
 * One song a provider contributed to an import.
 *
 * [link] is the stored reference shape (`ytmusic:track:<videoId>`), not a web URL — the same shape
 * a search result or an assistant answer would carry, so an imported row behaves exactly like one
 * the listener added by hand.
 */
data class ImportTrack(
    val title: String,
    val artist: String,
    val link: String,
    val durationMs: Long? = null
)

/** Outcome of turning a provider's playlist into rows the app can store. */
data class PlaylistImport(
    /** Rows to append, in the provider's order, with duplicates within the source already removed. */
    val items: List<PlaylistItem>,
    /** Entries skipped because they were not a song this app can play. */
    val skipped: Int,
    /** Entries dropped because the same song already appeared earlier in this import. */
    val duplicates: Int
) {
    val isEmpty: Boolean get() = items.isEmpty()
}

/**
 * Pure rules for importing a third-party playlist into this app's own playlist store.
 *
 * Kept free of Android and network types so the decisions can be tested on the JVM: which entries
 * become rows, what a row's link is, and what happens when the same playlist is imported twice.
 *
 * Two properties matter and are the reason this is not done inline in the view model:
 *
 * - **Only playable links become rows.** An entry whose link this app cannot parse, or that has no
 *   title, is counted as skipped rather than stored as a row that will never start. A provider we
 *   cannot resolve (an album `MPRE…` id, a deleted video) lands here too.
 * - **An import is additive and idempotent.** Songs carry stable ids derived from their link, so
 *   importing the same playlist twice adds nothing the second time, and songs the listener added by
 *   hand — including ones with attached audio and a null link — are never touched or removed.
 *
 * The name is only a name: collisions are resolved by [importedName], never by overwriting the
 * playlist that already has it.
 */
object PlaylistImporter {

    /** Longest playlist name the store accepts, matching `createPlaylist`'s limit. */
    const val MAX_NAME_LENGTH = 80

    /** A cap so one enormous playlist cannot stall the UI or bloat a synced record. */
    const val MAX_ITEMS = 500

    /**
     * A stable id for an imported song, derived from its link.
     *
     * Deriving it from the link (rather than a random UUID) is what makes a re-import a no-op:
     * the same YouTube video always produces the same id. The prefix keeps these ids from ever
     * colliding with the random UUIDs the manual paths generate.
     */
    fun itemId(link: String): String = "import:" + link.lowercase()

    /**
     * Converts provider tracks into rows for a playlist.
     *
     * [existing] is the target playlist's current contents; its ids are used to drop songs the
     * playlist already has, so importing into a playlist that is already partly populated only
     * adds what is missing.
     */
    fun rows(
        tracks: List<ImportTrack>,
        existing: List<PlaylistItem> = emptyList(),
        createdAt: Long = System.currentTimeMillis(),
        maxItems: Int = MAX_ITEMS
    ): PlaylistImport {
        val taken = existing.mapTo(HashSet()) { it.id }
        val items = ArrayList<PlaylistItem>()
        var skipped = 0
        var duplicates = 0
        for (track in tracks) {
            if (items.size >= maxItems) break
            val title = track.title.trim()
            val parsed = MusicLinkParser.fromText(track.link.trim())
            // No title means there is nothing to show; an unparseable link means it cannot play.
            // Either way it is not a row.
            if (title.isEmpty() || parsed == null) {
                skipped += 1
                continue
            }
            val id = itemId(parsed.url)
            if (id in taken) {
                duplicates += 1
                continue
            }
            taken += id
            items += PlaylistItem(
                id = id,
                title = title.take(120),
                artist = track.artist.trim().take(120),
                url = parsed.url,
                provider = parsed.provider,
                createdAt = createdAt
            )
        }
        return PlaylistImport(items, skipped, duplicates)
    }

    /**
     * The name an imported playlist should take.
     *
     * A provider playlist called "Road trip" imported into an app that already has one becomes
     * "Road trip (YouTube Music)" rather than overwriting it or failing; a second import of the
     * same name becomes "Road trip (YouTube Music 2)". The result is trimmed to the store's limit.
     */
    fun importedName(
        sourceName: String,
        provider: MusicProvider,
        existing: List<Playlist>
    ): String {
        val base = sourceName.trim().ifEmpty { "${provider.label} playlist" }
            .take(MAX_NAME_LENGTH)
        fun clash(candidate: String) = existing.any { it.name.equals(candidate, ignoreCase = true) }
        if (!clash(base)) return base
        val tagged = "$base (${provider.label})".take(MAX_NAME_LENGTH)
        if (!clash(tagged)) return tagged
        var index = 2
        while (true) {
            val numbered = "$base (${provider.label} $index)".take(MAX_NAME_LENGTH)
            if (!clash(numbered)) return numbered
            index += 1
        }
    }
}
