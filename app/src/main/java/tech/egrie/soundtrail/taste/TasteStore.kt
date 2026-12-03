package tech.egrie.soundtrail.taste

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keeps the entry quiz's answers, and nothing else.
 *
 * Stored in the **same** `soundtrail_mood` preferences file the mood settings already use, on
 * purpose: that file is already excluded from Android Auto Backup, from device transfer, from the
 * app's managed snapshots, and from every JSON export, and it is never cloud-synced. Reusing it
 * means a new privacy claim does not have to be invented for the quiz — the quiz inherits a rule
 * that is already enforced by `BackupRulesTest` rather than adding a file those rules would have
 * to be taught about.
 *
 * What is stored is only what the quiz asks: option ids, and artist names the listener typed.
 * There is no free text, no device identifier, no timestamp beyond "was it completed", and no
 * code path that transmits any of it.
 */
internal class TasteStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Whether the listener has finished (or skipped through) the quiz.
     *
     * Separate from "has a profile" because finishing with everything skipped is a real outcome —
     * it means "don't ask me again", not "I have expressed preferences".
     */
    var completed: Boolean
        get() = prefs.getBoolean(KEY_COMPLETED, false)
        set(value) = prefs.edit().putBoolean(KEY_COMPLETED, value).apply()

    /** The answers as stored, or empty when the quiz was never taken. */
    fun answers(): TasteQuiz.Answers {
        val raw = prefs.getString(KEY_ANSWERS, null) ?: return TasteQuiz.Answers()
        return runCatching {
            val json = JSONObject(raw)
            val picked = mutableMapOf<String, Set<String>>()
            val ids = json.optJSONObject(KEY_PICKED)
            if (ids != null) {
                ids.keys().forEach { questionId ->
                    val values = ids.optJSONArray(questionId) ?: return@forEach
                    picked[questionId] = (0 until values.length())
                        .mapNotNull { values.optString(it).takeIf { id -> id.isNotBlank() } }
                        .toSet()
                }
            }
            val artists = json.optJSONArray(KEY_ARTISTS)?.let { array ->
                (0 until array.length())
                    .mapNotNull { array.optString(it).takeIf { name -> name.isNotBlank() } }
            }.orEmpty()
            TasteQuiz.Answers(picked = picked, artists = artists)
        }.getOrDefault(TasteQuiz.Answers())
    }

    /** Writes the answers. Encoding never leaves the keys the quiz itself asked about. */
    fun save(answers: TasteQuiz.Answers) {
        val picked = JSONObject()
        answers.picked.forEach { (questionId, values) ->
            if (values.isEmpty()) return@forEach
            picked.put(questionId, JSONArray(values.toList()))
        }
        val json = JSONObject()
            .put(KEY_PICKED, picked)
            .put(KEY_ARTISTS, JSONArray(answers.artists))
        prefs.edit()
            .putString(KEY_ANSWERS, json.toString())
            .putBoolean(KEY_COMPLETED, true)
            .apply()
    }

    /**
     * Records that the quiz was shown and declined.
     *
     * Stores no answers — there are none — only that the question has been asked. Without this a
     * declined quiz would reappear on every launch.
     */
    fun markSeen() {
        prefs.edit().putBoolean(KEY_COMPLETED, true).apply()
    }

    /** Forgets everything. The listener can always undo their answers. */
    fun clear() {
        prefs.edit()
            .remove(KEY_ANSWERS)
            .putBoolean(KEY_COMPLETED, false)
            .apply()
    }

    /** The profile for the current answers, or null when there is nothing to apply. */
    fun profile(): TasteQuiz.TasteProfile? {
        if (!completed) return null
        val profile = TasteQuiz.profile(answers())
        return profile.takeUnless { it.isEmpty }
    }

    private companion object {
        /**
         * The mood layer's own file. Reusing it is what makes the quiz inherit its exclusion from
         * backups; a new file here would have to be re-excluded by hand in two rule files.
         */
        const val PREFS = "soundtrail_mood"
        const val KEY_COMPLETED = "taste_quiz_completed"
        const val KEY_ANSWERS = "taste_quiz_answers"
        const val KEY_PICKED = "picked"
        const val KEY_ARTISTS = "artists"
    }
}
