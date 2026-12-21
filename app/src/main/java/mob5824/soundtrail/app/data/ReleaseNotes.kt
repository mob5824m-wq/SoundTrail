package mob5824.soundtrail.app.data

/**
 * Structured release notes shown once when the listener opens Soundtrail for the first time after
 * an app update.
 */
internal data class ReleaseNotesEntry(
    val versionCode: Long,
    val versionName: String,
    val added: List<String>,
    val changed: List<String>,
    val removed: List<String>
) {
    val isEmpty: Boolean get() = added.isEmpty() && changed.isEmpty() && removed.isEmpty()
}

/**
 * Pure policy for deciding when to show the post-update Release Notes dialog and what it displays.
 */
internal object ReleaseNotesPolicy {

    /**
     * Returns true when [currentVersionCode] is newer than [lastSeenVersionCode].
     *
     * When [lastSeenVersionCode] is `0` (either a fresh install or upgrading from a build before
     * release-notes tracking existed), only existing installs with saved data ([hasExistingData])
     * are treated as an update so brand-new installs are not greeted with an "after update" dialog.
     */
    fun shouldShowAfterUpdate(
        lastSeenVersionCode: Long,
        currentVersionCode: Long,
        hasExistingData: Boolean
    ): Boolean {
        if (currentVersionCode <= 0L) return false
        if (lastSeenVersionCode <= 0L) return hasExistingData
        return currentVersionCode > lastSeenVersionCode
    }

    /** Release notes for the current build, parameterized with the live installed version. */
    fun current(versionCode: Long, versionName: String): ReleaseNotesEntry = ReleaseNotesEntry(
        versionCode = versionCode,
        versionName = versionName.trim().ifBlank { "1.3.1" },
        added = listOf(
            "Mood by location — tell Ask or Car Play where you're going (e.g. \"I'm going to church\") to stream a matching YouTube Music community playlist.",
            "Between-pins Sound Trail playlists — assign a separate playlist between any two pins that starts automatically when leaving the first pin.",
            "Green house Home marker on the map — tap it to schedule multiple Home playlists by day of week and time of day.",
            "Optional Christmas theme — festive pine, holly, and gold palette with a toggle in Settings.",
            "Add pin button directly below the map on the Pins tab.",
            "Post-update Release Notes popup showing what was added, changed, and removed."
        ),
        changed = listOf(
            "Taste Quiz now lets you select up to 10 genres, fixes dark-text readability, and gently tilts Ask & location music.",
            "Time-based automations now have a 12-hour clock picker, quick presets, day-of-week filters, once-per-window firing, auto-play, and in-place editing.",
            "Settings reorganized into 5 cleaner categories with collapsible accordion rows."
        ),
        removed = listOf(
            "Dedicated Mood tab, Home mood banner, and external Mood AI model settings."
        )
    )
}
