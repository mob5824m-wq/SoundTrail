package mob5824.soundtrail.app.playback

import mob5824.soundtrail.app.integrations.MusicProvider
import kotlin.random.Random

/** How the playback queue behaves when it reaches the end of a track or the end of the list. */
internal enum class RepeatMode {
    OFF,
    ALL,
    ONE;

    fun next(): RepeatMode = when (this) {
        OFF -> ALL
        ALL -> ONE
        ONE -> OFF
    }
}

/**
 * One thing the player can be asked to start: a pin, a playlist song, or a mood-mix row.
 *
 * [mediaId] is the identity every layer agrees on — the in-app bar shows [title], the media
 * session's queue is built from the same ids, and Android Auto plays entries by id. A link
 * or an attached file is the *source*; [hasSource] is what makes an entry worth playing.
 */
internal data class QueueEntry(
    val mediaId: String,
    val title: String,
    val artist: String = "",
    /** Where the song came from, for the second line of a row: a place, or a playlist name. */
    val detail: String = "",
    val provider: MusicProvider? = null,
    /** A provider link (`jellyfin:item:<id>` or `ytmusic:track:<id>`), if any. */
    val url: String? = null,
    /** The name of an attached offline copy in private storage, if any. */
    val localFile: String? = null
) {
    val hasSource: Boolean get() = localFile != null || url != null

    /** What a hop from the car's list shows under the title. */
    val subtitle: String get() = artist.ifBlank { detail }
}

/**
 * The playback queue and its cursor: what is playing, what comes next, and what came before.
 *
 * Deliberately free of Android types, so the rules that decide where "next", "previous", shuffle,
 * repeat, and queue edits land are unit-tested rather than discovered in a car. The player itself
 * never sees this — [PlaybackHub] hands one entry at a time to the app's single [JellyfinPlayer].
 */
internal class PlaybackQueue(
    private val random: Random = Random.Default
) {
    private var items: List<QueueEntry> = emptyList()
    private var unshuffledOrder: List<QueueEntry> = emptyList()
    private var cursor = -1

    var shuffleEnabled: Boolean = false
        private set

    var repeatMode: RepeatMode = RepeatMode.OFF
        private set

    val entries: List<QueueEntry> get() = items
    val index: Int get() = cursor
    val current: QueueEntry? get() = items.getOrNull(cursor)

    val isNotEmpty: Boolean get() = items.isNotEmpty()

    fun hasNext(): Boolean = cursor in 0 until items.lastIndex

    fun hasPrevious(): Boolean = cursor > 0

    /** True when pressing Next can advance (either to a later row or by wrapping under [RepeatMode.ALL]). */
    fun canAdvanceNext(): Boolean =
        hasNext() || (repeatMode == RepeatMode.ALL && items.isNotEmpty() && cursor >= 0)

    /** Index to start when a track finishes naturally, honoring [RepeatMode.ONE] and [RepeatMode.ALL]. */
    fun nextIndexForCompletion(): Int? {
        if (items.isEmpty() || cursor !in items.indices) return null
        return when {
            repeatMode == RepeatMode.ONE -> cursor
            hasNext() -> cursor + 1
            repeatMode == RepeatMode.ALL -> 0
            else -> null
        }
    }

    /** Index to start when the listener taps Next manually (wraps under [RepeatMode.ALL]). */
    fun nextIndexForSkip(): Int? {
        if (items.isEmpty() || cursor !in items.indices) return null
        return when {
            hasNext() -> cursor + 1
            repeatMode == RepeatMode.ALL -> 0
            else -> null
        }
    }

    /** Installs a queue and moves to [startIndex], applying shuffle around the chosen track if active. */
    fun start(newItems: List<QueueEntry>, startIndex: Int): QueueEntry? {
        unshuffledOrder = newItems.toList()
        if (newItems.isEmpty()) {
            items = emptyList()
            cursor = -1
            return null
        }
        val clamped = startIndex.coerceIn(0, newItems.lastIndex)
        if (shuffleEnabled && newItems.size > 1) {
            val anchor = newItems[clamped]
            val rest = newItems.filterIndexed { idx, _ -> idx != clamped }.shuffled(random)
            items = listOf(anchor) + rest
            cursor = 0
        } else {
            items = newItems.toList()
            cursor = clamped
        }
        return current
    }

    /** Cycles repeat mode `OFF -> ALL -> ONE -> OFF` and returns the new mode. */
    fun cycleRepeatMode(): RepeatMode {
        repeatMode = repeatMode.next()
        return repeatMode
    }

    fun setRepeat(mode: RepeatMode) {
        repeatMode = mode
    }

    /** Toggles shuffle while keeping the currently playing entry uninterrupted. */
    fun toggleShuffle(): Boolean {
        setShuffle(!shuffleEnabled)
        return shuffleEnabled
    }

    fun setShuffle(enabled: Boolean) {
        if (shuffleEnabled == enabled) return
        shuffleEnabled = enabled
        if (items.isEmpty()) return
        val active = current
        if (enabled) {
            if (items.size <= 1) return
            if (active != null) {
                val rest = items.filterIndexed { idx, _ -> idx != cursor }.shuffled(random)
                items = listOf(active) + rest
                cursor = 0
            } else {
                items = items.shuffled(random)
            }
        } else {
            val restored = if (unshuffledOrder.isNotEmpty()) unshuffledOrder else items
            items = restored.toList()
            cursor = if (active == null) {
                if (items.isEmpty()) -1 else 0
            } else {
                items.indexOfFirst { it.mediaId == active.mediaId }.takeIf { it >= 0 } ?: 0
            }
        }
    }

    /**
     * Inserts [entry] right after the currently playing song ("Play next").
     *
     * If [entry] already sits later in the upcoming queue, it moves up to the next slot instead of
     * duplicating itself twice in a row.
     */
    fun enqueueNext(entry: QueueEntry): Int {
        if (!entry.hasSource) return cursor
        if (items.isEmpty() || cursor !in items.indices) {
            unshuffledOrder = listOf(entry)
            items = listOf(entry)
            cursor = 0
            return 0
        }
        val mutable = items.toMutableList()
        val existingLater = (cursor + 1..mutable.lastIndex)
            .firstOrNull { mutable[it].mediaId == entry.mediaId }
        if (existingLater != null) {
            mutable.removeAt(existingLater)
        }
        val insertAt = (cursor + 1).coerceAtMost(mutable.size)
        mutable.add(insertAt, entry)
        items = mutable
        if (unshuffledOrder.none { it.mediaId == entry.mediaId }) {
            val origMutable = unshuffledOrder.toMutableList()
            origMutable.add(origMutable.size, entry)
            unshuffledOrder = origMutable
        }
        return insertAt
    }

    /** Appends [entry] to the end of the queue ("Add to queue") if not already waiting at the tail. */
    fun enqueueEnd(entry: QueueEntry): Int {
        if (!entry.hasSource) return cursor
        if (items.isEmpty() || cursor !in items.indices) {
            unshuffledOrder = listOf(entry)
            items = listOf(entry)
            cursor = 0
            return 0
        }
        if (items.lastOrNull()?.mediaId == entry.mediaId && items.lastIndex != cursor) {
            return items.lastIndex
        }
        items = items + entry
        unshuffledOrder = unshuffledOrder + entry
        return items.lastIndex
    }

    /**
     * Removes the item at [targetIndex] from the queue, keeping [cursor] aimed at the same active
     * song (or advancing to the neighbour when the active song itself was removed).
     */
    fun removeAt(targetIndex: Int): Boolean {
        if (targetIndex !in items.indices) return false
        val removed = items[targetIndex]
        val mutable = items.toMutableList()
        mutable.removeAt(targetIndex)
        items = mutable
        val origIdx = unshuffledOrder.indexOfLast { it.mediaId == removed.mediaId }
        if (origIdx >= 0) {
            val origMutable = unshuffledOrder.toMutableList()
            origMutable.removeAt(origIdx)
            unshuffledOrder = origMutable
        }
        cursor = when {
            items.isEmpty() -> -1
            targetIndex < cursor -> cursor - 1
            targetIndex == cursor -> cursor.coerceAtMost(items.lastIndex)
            else -> cursor
        }
        return true
    }

    /** Reorders an entry from [fromIndex] to [toIndex] while preserving the active track's cursor. */
    fun moveItem(fromIndex: Int, toIndex: Int): Boolean {
        if (fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) {
            return false
        }
        val mutable = items.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        items = mutable
        cursor = when {
            cursor == fromIndex -> toIndex
            fromIndex < cursor && toIndex >= cursor -> cursor - 1
            fromIndex > cursor && toIndex <= cursor -> cursor + 1
            else -> cursor
        }
        if (!shuffleEnabled) {
            unshuffledOrder = items.toList()
        }
        return true
    }

    /** Moves the cursor straight to [index], or stays put and answers null when it is out of range. */
    fun moveTo(index: Int): QueueEntry? {
        if (index !in items.indices) return null
        cursor = index
        return current
    }

    fun next(): QueueEntry? = moveTo(cursor + 1)

    fun previous(): QueueEntry? = moveTo(cursor - 1)

    /** Jumps to a song by id; null (and no movement) when that song is not in this queue. */
    fun jumpTo(mediaId: String): QueueEntry? = moveTo(items.indexOfFirst { it.mediaId == mediaId })

    /**
     * Updates the songs but keeps playing the same one where it still exists — how the queue
     * follows an edit in the app without interrupting what is coming out of the speaker.
     */
    fun replace(newItems: List<QueueEntry>) {
        val playingId = current?.mediaId
        unshuffledOrder = newItems.toList()
        items = newItems.toList()
        cursor = if (playingId == null) -1 else items.indexOfFirst { it.mediaId == playingId }
    }

    fun clear() {
        items = emptyList()
        unshuffledOrder = emptyList()
        cursor = -1
    }

    fun snapshot(): QueueState = QueueState(
        entries = items,
        index = cursor,
        shuffleEnabled = shuffleEnabled,
        repeatMode = repeatMode
    )
}

/** What the UI and the car need to know about the queue without touching the queue itself. */
internal data class QueueState(
    val entries: List<QueueEntry> = emptyList(),
    val index: Int = -1,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF
) {
    val current: QueueEntry? get() = entries.getOrNull(index)
}
