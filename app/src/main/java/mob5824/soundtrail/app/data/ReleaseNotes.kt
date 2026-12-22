package mob5824.soundtrail.app.data

import java.nio.charset.StandardCharsets
import java.util.Base64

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
 * Pure policy for deciding when to show the post-update Release Notes dialog and resolving the
 * notes specific to the installed version.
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

    /**
     * Curated per-version release notes, newest first. Each entry is pinned to its real
     * `versionCode` and `versionName` so newer updates never recycle an older release's notes.
     */
    val catalog: List<ReleaseNotesEntry> = listOf(
        ReleaseNotesEntry(
            versionCode = 32L,
            versionName = "2.0.3",
            added = listOf(
                "Classic rock and Christian / worship genres (plus 23 new artists) in the Taste Quiz.",
                "3 selectable on-device local voices (Warm, Bright, Calm) with instant preview in Settings.",
                "\"Play my taste\" quick playback on Ask using your Taste Quiz answers."
            ),
            changed = listOf(
                "Upgraded spoken replies to prefer high-quality offline voices with smoother pacing and phrasing.",
                "Typing artist names now auto-capitalizes the first letter of each word.",
                "Decluttered the Ask tab with the input at the top and a single compact quick-chip row.",
                "Post-update Release Notes now show notes specific to each version instead of repeating older releases."
            ),
            removed = listOf(
                "TheAudioDB song lookup."
            )
        ),
        ReleaseNotesEntry(
            versionCode = 31L,
            versionName = "2.0.2",
            added = listOf(
                "Unrestricted background battery shortcut in Quick Setup and Settings so background playback and location watch stay reliable."
            ),
            changed = listOf(
                "App now runs without persistent ongoing status notifications — notifications only appear to ask if you want to play."
            ),
            removed = listOf(
                "Synced lyrics (LRCLIB)."
            )
        ),
        ReleaseNotesEntry(
            versionCode = 30L,
            versionName = "2.0.1",
            added = listOf(
                "Map Sound Trail lines & tappable leg cards, plus Reverse trail playback.",
                "10 custom pin icons and per-pin day/time playlist schedules.",
                "Smart playlist suggestions in the Pin Editor and smooth fade-out / fade-in audio handoffs.",
                "4-theme picker in Settings (Default Mint, Christmas with optional snowfall, Autumn Warm, Ocean Midnight).",
                "Integrated Quick Setup & first-install runtime permissions prompt, with automatic update checks on by default."
            ),
            changed = listOf(
                "Scrollable Release Notes history showing past updates.",
                "Quick-tap destination & mood chips on Ask and quick section jumps in the Taste Quiz."
            ),
            removed = emptyList()
        ),
        ReleaseNotesEntry(
            versionCode = 29L,
            versionName = "2.0.0",
            added = listOf(
                "Optional Christmas theme with first-open prompt and Settings toggle.",
                "Post-update Release Notes popup showing version number and Added / Changed / Removed sections."
            ),
            changed = listOf(
                "Taste Quiz expanded to 10 genres with improved dark-text readability."
            ),
            removed = emptyList()
        ),
        ReleaseNotesEntry(
            versionCode = 28L,
            versionName = "1.4.0",
            added = listOf(
                "Mood by location — tell Ask or Car Play where you're going (e.g. \"I'm going to church\") to stream a matching community playlist.",
                "Between-pins Sound Trail playlists that start automatically when leaving a pin.",
                "Green house Home marker on the map with multiple day/time schedules, plus an Add pin button below the map."
            ),
            changed = listOf(
                "Reorganized Settings into collapsible accordion categories.",
                "Upgraded time-based automations with 12-hour clock pickers and day-of-week filters."
            ),
            removed = listOf(
                "Dedicated Mood tab and external Mood AI model configuration."
            )
        ),
        ReleaseNotesEntry(
            versionCode = 26L,
            versionName = "1.3.0",
            added = listOf(
                "Unified Settings screen, album cover preferences, and pin arrival pre-approval prompts.",
                "YouTube Music community playlist search, preview, and place-linked saving."
            ),
            changed = listOf(
                "Home time-rule gating so scheduled rules can optionally run only at home."
            ),
            removed = emptyList()
        ),
        ReleaseNotesEntry(
            versionCode = 24L,
            versionName = "1.2.0",
            added = listOf(
                "Expandable Now Playing sheet with queue reordering, sleep timer, and one-tap pin saving.",
                "Hands-free Car Play wake-word listening and Android Auto browse tree.",
                "On-device Listening Insights recap and shareable Soundtrail postcards."
            ),
            changed = listOf(
                "Switched map rendering to on-device OpenFreeMap vector tiles with dark-mode readability tuning."
            ),
            removed = emptyList()
        )
    )

    /**
     * Resolves release notes specific to [versionCode] / [versionName]:
     * 1. Exact match in [catalog] by `versionCode` (or `versionName`), so curated notes always win.
     * 2. Otherwise parses [bundledChangelog] (injected at build time from the version's own
     *    `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`).
     * 3. Otherwise returns a clean, honest version-specific fallback instead of stamping the new
     *    version onto an older release's features.
     */
    fun current(
        versionCode: Long,
        versionName: String,
        bundledChangelog: String = ""
    ): ReleaseNotesEntry {
        val cleanName = versionName.trim().ifBlank { "unknown" }
        val exact = catalog.firstOrNull { entry ->
            (versionCode > 0L && entry.versionCode == versionCode) ||
                entry.versionName.equals(cleanName, ignoreCase = true)
        }
        if (exact != null) {
            return exact.copy(
                versionCode = if (versionCode > 0L) versionCode else exact.versionCode,
                versionName = if (versionName.isNotBlank()) cleanName else exact.versionName
            )
        }
        val parsed = parseChangelog(versionCode, cleanName, bundledChangelog)
        if (parsed != null && !parsed.isEmpty) return parsed

        return ReleaseNotesEntry(
            versionCode = versionCode,
            versionName = cleanName,
            added = emptyList(),
            changed = listOf("Bug fixes and improvements in Soundtrail v$cleanName."),
            removed = emptyList()
        )
    }

    /**
     * Full scrollable release-notes history (newest first): starts with the installed version's
     * own notes, followed by older versions from [catalog].
     */
    fun history(
        currentVersionCode: Long,
        currentVersionName: String,
        bundledChangelog: String = ""
    ): List<ReleaseNotesEntry> {
        val currentEntry = current(currentVersionCode, currentVersionName, bundledChangelog)
        val older = catalog.filter { entry ->
            val sameCode = currentEntry.versionCode > 0L && entry.versionCode == currentEntry.versionCode
            val sameName = entry.versionName.equals(currentEntry.versionName, ignoreCase = true)
            val newerThanInstalled = currentEntry.versionCode > 0L && entry.versionCode > currentEntry.versionCode
            !sameCode && !sameName && !newerThanInstalled
        }
        return listOf(currentEntry) + older
    }

    /**
     * Parses a version's changelog text (e.g. from `fastlane/.../changelogs/<versionCode>.txt`)
     * into structured Added / Changed / Removed lists. Returns `null` for blank text or a bare
     * `"Soundtrail X.Y.Z"` placeholder so callers can fall back cleanly.
     */
    fun parseChangelog(
        versionCode: Long,
        versionName: String,
        raw: String
    ): ReleaseNotesEntry? {
        val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null

        val added = mutableListOf<String>()
        val changed = mutableListOf<String>()
        val removed = mutableListOf<String>()
        var section: String? = null

        for (line in lines) {
            if (PLACEHOLDER_LINE.matches(line)) continue
            val heading = parseHeading(line)
            if (heading != null) {
                section = heading.first
                val inlineItem = heading.second
                if (inlineItem.isNotEmpty()) {
                    appendToSection(section, inlineItem, added, changed, removed)
                }
                continue
            }
            val item = line.removePrefix("- ").removePrefix("• ").removePrefix("* ").trim()
            if (item.isEmpty()) continue
            val target = section ?: classifyLine(item)
            appendToSection(target, item, added, changed, removed)
        }

        if (added.isEmpty() && changed.isEmpty() && removed.isEmpty()) return null
        return ReleaseNotesEntry(
            versionCode = versionCode,
            versionName = versionName.trim().ifBlank { "unknown" },
            added = added,
            changed = changed,
            removed = removed
        )
    }

    /** Safely decodes the Base64 changelog string injected by Gradle at build time. */
    fun decodeBundledChangelog(encoded: String): String {
        val clean = encoded.trim()
        if (clean.isEmpty()) return ""
        return runCatching {
            String(Base64.getDecoder().decode(clean), StandardCharsets.UTF_8)
        }.getOrDefault("")
    }

    private fun parseHeading(line: String): Pair<String, String>? {
        val match = SECTION_HEADING.matchEntire(line) ?: return null
        val key = match.groupValues[1].lowercase()
        val rest = match.groupValues[2].trim()
        return key to rest
    }

    private fun classifyLine(item: String): String {
        val lower = item.lowercase()
        return when {
            lower.startsWith("add ") || lower.startsWith("added ") || lower.startsWith("new ") ||
                lower.startsWith("introduce ") -> "added"
            lower.startsWith("remove ") || lower.startsWith("removed ") || lower.startsWith("drop ") ||
                lower.startsWith("dropped ") || lower.startsWith("delete ") -> "removed"
            else -> "changed"
        }
    }

    private fun appendToSection(
        section: String,
        item: String,
        added: MutableList<String>,
        changed: MutableList<String>,
        removed: MutableList<String>
    ) {
        when (section) {
            "added" -> added += item
            "removed" -> removed += item
            else -> changed += item
        }
    }

    private val PLACEHOLDER_LINE = Regex("^soundtrail\\s+v?\\d+(?:\\.\\d+)*$", RegexOption.IGNORE_CASE)
    private val SECTION_HEADING = Regex("^(?:##\\s*)?(added|changed|removed)\\s*:\\s*(.*)$", RegexOption.IGNORE_CASE)
}
