package mob5824.soundtrail.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import mob5824.soundtrail.app.integrations.MusicProvider
import mob5824.soundtrail.app.mood.TrackMoodTags
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One local playback event recorded strictly on this device for your personal recap. */
internal data class LocalPlayEvent(
    val title: String,
    val artist: String,
    val provider: MusicProvider?,
    val playedAtMs: Long
)

internal data class RankedCount(
    val label: String,
    val count: Int
)

internal data class TimeBucketCount(
    val label: String,
    val count: Int
)

/** Completely on-device listening and pinning recap. */
internal data class ListeningRecap(
    val totalPins: Int,
    val totalPlaylistSongs: Int,
    val totalTrails: Int,
    val totalLocalPlays: Int,
    val uniquePlaces: Int,
    val uniqueArtists: Int,
    val topPlaces: List<RankedCount>,
    val topArtists: List<RankedCount>,
    val topMoodTags: List<RankedCount>,
    val timeOfDay: List<TimeBucketCount>,
    val monthlyTimeline: List<RankedCount>
)

/**
 * Computes your on-device Sound Map & Recap purely from local pins, playlists, trails, and
 * local playback history — zero network calls, zero telemetry.
 */
internal object ListeningInsights {

    private val monthFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)

    fun build(
        pins: List<MusicPin>,
        playlists: List<Playlist>,
        trails: List<SoundTrail>,
        plays: List<LocalPlayEvent>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ListeningRecap {
        val playlistSongs = playlists.flatMap { it.items }

        // Top pinned places (grouped case-insensitively, keeping cleanest display casing)
        val placeCounts = LinkedHashMap<String, Pair<String, Int>>()
        for (pin in pins) {
            val clean = pin.place.trim()
            if (clean.isEmpty()) continue
            val key = clean.lowercase(Locale.ROOT)
            val prev = placeCounts[key]
            placeCounts[key] = if (prev == null) clean to 1 else prev.first to (prev.second + 1)
        }

        // Top artists across pins, playlists, and local plays
        val artistCounts = LinkedHashMap<String, Pair<String, Int>>()
        fun countArtist(raw: String) {
            val clean = raw.trim()
            if (clean.isEmpty()) return
            val key = clean.lowercase(Locale.ROOT)
            val prev = artistCounts[key]
            artistCounts[key] = if (prev == null) clean to 1 else prev.first to (prev.second + 1)
        }
        for (pin in pins) countArtist(pin.artist)
        for (song in playlistSongs) countArtist(song.artist)
        for (play in plays) countArtist(play.artist)

        // Top mood vibes inferred locally from track titles & artists
        val moodCounts = LinkedHashMap<String, Int>()
        fun countMood(title: String, artist: String) {
            val tags = TrackMoodTags.fromText(title, artist).tags
            for (tag in tags) {
                moodCounts[tag] = (moodCounts[tag] ?: 0) + 1
            }
        }
        for (pin in pins) countMood(pin.title, pin.artist)
        for (song in playlistSongs) countMood(song.title, song.artist)
        for (play in plays) countMood(play.title, play.artist)

        // Time-of-day distribution (from pins and local plays with valid timestamps)
        var morning = 0
        var afternoon = 0
        var evening = 0
        var night = 0
        val monthCounts = LinkedHashMap<String, Pair<Long, Int>>()

        fun recordTimestamp(ms: Long) {
            if (ms <= 0L) return
            val zoned = Instant.ofEpochMilli(ms).atZone(zoneId)
            when (zoned.hour) {
                in 5..11 -> morning++
                in 12..16 -> afternoon++
                in 17..21 -> evening++
                else -> night++
            }
            val ymKey = String.format(Locale.US, "%04d-%02d", zoned.year, zoned.monthValue)
            val sortEpoch = zoned.year * 100L + zoned.monthValue
            val prev = monthCounts[ymKey]
            monthCounts[ymKey] = if (prev == null) sortEpoch to 1 else prev.first to (prev.second + 1)
        }
        for (pin in pins) recordTimestamp(pin.createdAt)
        for (play in plays) recordTimestamp(play.playedAtMs)

        val timeline = monthCounts.entries
            .sortedByDescending { it.value.first }
            .take(6)
            .map { (ymKey, pair) ->
                val parts = ymKey.split('-')
                val label = runCatching {
                    val dt = java.time.LocalDate.of(parts[0].toInt(), parts[1].toInt(), 1)
                    dt.format(monthFormatter)
                }.getOrElse { ymKey }
                RankedCount(label, pair.second)
            }

        return ListeningRecap(
            totalPins = pins.size,
            totalPlaylistSongs = playlistSongs.size,
            totalTrails = trails.size,
            totalLocalPlays = plays.size,
            uniquePlaces = placeCounts.size,
            uniqueArtists = artistCounts.size,
            topPlaces = placeCounts.values
                .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase(Locale.ROOT) })
                .take(5)
                .map { RankedCount(it.first, it.second) },
            topArtists = artistCounts.values
                .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase(Locale.ROOT) })
                .take(6)
                .map { RankedCount(it.first, it.second) },
            topMoodTags = moodCounts.entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .take(6)
                .map { RankedCount(formatMoodLabel(it.key), it.value) },
            timeOfDay = listOf(
                TimeBucketCount("Morning", morning),
                TimeBucketCount("Afternoon", afternoon),
                TimeBucketCount("Evening", evening),
                TimeBucketCount("Late night", night)
            ),
            monthlyTimeline = timeline
        )
    }

    private fun formatMoodLabel(tag: String): String = when (tag) {
        "rnb" -> "R&B"
        "edm" -> "EDM"
        "hiphop" -> "Hip-hop"
        "lofi" -> "Lo-fi"
        else -> tag.replaceFirstChar { it.titlecase(Locale.US) }
    }
}

/**
 * Strictly local, capped play-history log stored in `soundtrail_insights` (never backed up or
 * synced to any server).
 */
internal class PlayHistoryStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val analytics = AppAnalyticsStore(appContext)
    private val settings = AppSettingsStore(appContext)

    fun all(): List<LocalPlayEvent> {
        val raw = prefs.getString(KEY_PLAYS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val list = ArrayList<LocalPlayEvent>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val title = obj.optString("title", "").trim()
                if (title.isEmpty()) continue
                val providerName = obj.optString("provider", "")
                val provider = MusicProvider.entries.firstOrNull { it.name == providerName }
                list.add(
                    LocalPlayEvent(
                        title = title,
                        artist = obj.optString("artist", "").trim(),
                        provider = provider,
                        playedAtMs = obj.optLong("at", 0L)
                    )
                )
            }
            list
        }.getOrElse { emptyList() }
    }

    fun record(title: String, artist: String, provider: MusicProvider?, atMs: Long = System.currentTimeMillis()) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        val existing = all()
        val updated = (listOf(LocalPlayEvent(cleanTitle, artist.trim(), provider, atMs)) + existing)
            .take(MAX_EVENTS)
        write(updated)
        analytics.recordIfEnabled(
            metric = AppMetricKey.forProvider(provider),
            enabled = settings.shareAnonymousAnalytics
        )
    }

    fun clear() {
        prefs.edit().remove(KEY_PLAYS).apply()
    }

    private fun write(events: List<LocalPlayEvent>) {
        val array = JSONArray()
        for (e in events) {
            array.put(
                JSONObject()
                    .put("title", e.title)
                    .put("artist", e.artist)
                    .put("provider", e.provider?.name ?: "")
                    .put("at", e.playedAtMs)
            )
        }
        prefs.edit().putString(KEY_PLAYS, array.toString()).apply()
    }

    companion object {
        private const val PREFS = "soundtrail_insights"
        private const val KEY_PLAYS = "plays"
        private const val MAX_EVENTS = 500
    }
}
