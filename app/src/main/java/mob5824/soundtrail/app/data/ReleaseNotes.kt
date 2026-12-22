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
            "Map Sound Trail lines & tappable leg cards — see all connected trails on the map and tap any between-pins leg to play its playlist or reverse the route.",
            "Custom pin icons (Church, Gym, Coffee, Park, Work, Car, Home, Beach, Music) and per-pin day/time playlist schedules.",
            "Smart playlist suggestions in the Pin Editor based on place names, plus Reverse trail playback.",
            "Smooth fade-out / fade-in audio handoff when transitioning between pins and trail legs.",
            "Quick-tap destination & mood chips on Ask, plus quick section jumps in the Taste Quiz.",
            "Theme picker in Settings (Default Mint, Christmas with optional gentle snowfall, Autumn Warm, Ocean Midnight) with December-only Christmas auto-prompt.",
            "Scrollable Release Notes history showing Added, Changed, and Removed entries across updates."
        ),
        changed = listOf(
            "Taste Quiz now lets you select up to 10 genres, fixes dark-text readability, and gently tilts Ask & location music.",
            "Time-based automations now have a 12-hour clock picker, quick presets, day-of-week filters, once-per-window firing, auto-play, and in-place editing.",
            "Settings reorganized into 5 cleaner categories with collapsible accordion rows."
        ),
        removed = listOf(
            "Dedicated Mood tab, Home mood banner, and external Mood AI model settings.",
            "Synced lyrics (LRCLIB) and persistent background status notifications (notifications now only ask when you want to play)."
        )
    )

    /** Full scrollable release-notes history (newest first) shown in the Release Notes dialog. */
    fun history(currentVersionCode: Long, currentVersionName: String): List<ReleaseNotesEntry> = listOf(
        current(currentVersionCode, currentVersionName),
        ReleaseNotesEntry(
            versionCode = 26L,
            versionName = "1.3.0",
            added = listOf(
                "Mood by location — tell Ask or Car Play where you're going (e.g. \"I'm going to church\") to stream a matching YouTube Music community playlist.",
                "Between-pins Sound Trail playlists — assign a separate playlist between any two pins that starts automatically when leaving the first pin.",
                "Green house Home marker on the map with multiple day/time Home schedules, plus an Add pin button below the map."
            ),
            changed = listOf(
                "Streamlined Settings into collapsible accordion categories.",
                "Upgraded time-based automations with 12-hour clock pickers and day-of-week filters."
            ),
            removed = listOf(
                "Standalone Mood tab and external Mood AI model configuration."
            )
        ),
        ReleaseNotesEntry(
            versionCode = 24L,
            versionName = "1.2.0",
            added = listOf(
                "Expandable Now Playing sheet with queue reordering, synced lyrics, sleep timer, and one-tap pin saving.",
                "Hands-free Car Play wake-word listening and Android Auto browse tree.",
                "On-device Listening Insights recap and shareable Soundtrail postcards."
            ),
            changed = listOf(
                "Switched map rendering to on-device OpenFreeMap vector tiles with dark-mode readability tuning."
            ),
            removed = emptyList()
        )
    )
}
