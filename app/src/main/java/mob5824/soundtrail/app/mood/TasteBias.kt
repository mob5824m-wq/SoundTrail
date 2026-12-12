package mob5824.soundtrail.app.mood

import mob5824.soundtrail.app.taste.TasteProfile
import mob5824.soundtrail.app.taste.TasteQuiz

/**
 * Applies a [TasteProfile] to the mood scorer.
 *
 * This is the join between the entry quiz and the mixes it is supposed to improve, and it is
 * deliberately one small, pure function rather than logic spread through [MoodMixer]. Two
 * properties matter:
 *
 * - **Taste tilts, it never overrides.** A mood reading is about right now; a quiz answer is about
 *   in general. When they disagree, right now wins — the bias is worth at most
 *   [TasteProfile.strength] of the total, so a sad reading stays sad even for someone
 *   whose taste leans upbeat. Skipping the quiz changes nothing at all.
 * - **No answer is not an opinion.** A null bias (or a bias near zero, which is what "mid" answers
 *   average to) contributes nothing, rather than dragging every song to the middle.
 *
 * The tag half is the more useful one: [MoodMixer] scores a tag a song shares with the profile,
 * and the taste tags are precisely the shared vocabulary both sides speak.
 */
internal object TasteBias {

    /** Below this, a bias is noise rather than a leaning worth acting on. */
    const val FLOOR = 0.12

    /**
     * The tag overlap between a mood and a taste profile.
     *
     * Returned rather than applied so [MoodMixer] stays the only place a score is computed, and so
     * this is testable without building a mix.
     */
    fun sharedTags(profile: MoodProfile, taste: TasteProfile?, limit: Int = 4): List<String> {
        if (taste == null || taste.isEmpty) return emptyList()
        val wanted = taste.tags.toSet()
        return profile.tags.filter { wanted.contains(it.lowercase()) }.take(limit)
    }

    /**
     * How much to add to a song's score, in −1..1 units of the mixer's tag weight.
     *
     * A song is rewarded for carrying a tag the listener said they like, and for sitting on the
     * side of the energy and valence scales the listener leaned toward. Each term is independent
     * and each is capped, so no single answer can dominate the others.
     */
    fun adjustment(taste: TasteProfile?, songTags: List<String>, valence: Double?, energy: Double?): Double {
        if (taste == null || taste.isEmpty) return 0.0
        val wanted = taste.tags.toSet()
        val overlap = songTags.count { wanted.contains(it.lowercase()) }
        // Two matching genres are as much as the quiz is allowed to say about one song.
        val tagTerm = if (wanted.isEmpty() || overlap == 0) 0.0 else kotlin.math.min(1.0, overlap / 2.0)
        val valenceTerm = lean(taste.valenceBias, valence)
        val energyTerm = lean(taste.energyBias, energy)
        // Averages, so the three terms together stay inside the range the caller expects.
        return ((tagTerm + valenceTerm + energyTerm) / 3.0).coerceIn(-1.0, 1.0)
    }

    /**
     * How much one song agrees with one leaning.
     *
     * A song whose feature is unknown returns 0 — not 0.5 — because an unmeasured song should not
     * be rewarded for matching a leaning it may not have. [MoodMixer] already treats unknown
     * features as neutral; this must not turn that neutrality into a score boost.
     */
    private fun lean(bias: Double?, feature: Double?): Double {
        if (bias == null || feature == null) return 0.0
        if (bias <= FLOOR && bias >= -FLOOR) return 0.0
        // Point the leaning at the right end of the song's 0..1 feature scale.
        val target = (0.5 + bias / 2.0).coerceIn(0.0, 1.0)
        return (1.0 - kotlin.math.abs(feature - target) * 2.0).coerceIn(-1.0, 1.0)
    }

    /**
     * The score a mix row gets once taste is taken into account.
     *
     * Kept close to [MoodMixer]'s own ceiling: the taste term can move a song by at most the
     * profile's strength, and the result can never leave 0..1.
     */
    fun score(base: Double, taste: TasteProfile?, songTags: List<String>, valence: Double?, energy: Double?): Double {
        val strength = taste?.strength ?: return base.coerceIn(0.0, 1.0)
        val shift = adjustment(taste, songTags, valence, energy) * strength
        return (base + shift).coerceIn(0.0, 1.0)
    }
}
