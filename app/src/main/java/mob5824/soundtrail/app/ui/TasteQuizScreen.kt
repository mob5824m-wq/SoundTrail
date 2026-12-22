package mob5824.soundtrail.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import mob5824.soundtrail.app.taste.TasteAnswers
import mob5824.soundtrail.app.taste.TasteQuiz

/**
 * The entry quiz: four optional questions, one Save.
 *
 * Everything here is local. The screen collects ids and names, hands them to
 * [mob5824.soundtrail.app.MainViewModel.saveTasteQuiz] once, and that is the only write. There is
 * no "continue with" button, no account, and nothing to agree to — which is the point: a quiz that
 * asks for a taste profile should not also need an identity.
 *
 * Skipping is a first-class answer, not a failure. Every question can be left alone, Skip is on
 * screen the whole time, and saving with nothing picked produces no profile at all rather than a
 * default one. The screen says that plainly instead of implying the listener owes it an answer.
 */
@Composable
internal fun TasteQuizScreen(
    initial: TasteAnswers,
    /** True when this is being shown before anything else, so it offers "Later" rather than Back. */
    entry: Boolean,
    onSave: (TasteAnswers) -> Unit,
    onDismiss: () -> Unit,
    onClear: (() -> Unit)? = null,
    alreadyAnswered: Boolean = false,
    /** Artists already in this phone's pins and playlists, merged into the local dropdown. */
    libraryArtists: List<String> = emptyList()
) {
    var answers by rememberSaveable(stateSaver = AnswersSaver) { mutableStateOf(initial) }
    var artistDraft by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    fun toggle(questionId: String, optionId: String) {
        val question = TasteQuiz.questions.firstOrNull { it.id == questionId } ?: return
        val current = answers.ids(questionId)
        val next = when {
            !question.multiple -> if (current.contains(optionId)) emptySet() else setOf(optionId)
            current.contains(optionId) -> current - optionId
            // At the limit, ignore rather than silently swapping something out: an answer the
            // listener can see they chose must not disappear because they tapped a fourth time.
            current.size >= question.limit -> current
            else -> current + optionId
        }
        answers = answers.with(questionId, next)
    }

    fun addArtist(raw: String) {
        val name = TasteQuiz.cleanArtist(raw) ?: return
        if (answers.artists.size >= TasteQuiz.MAX_ARTISTS) return
        if (answers.artists.any { it.equals(name, ignoreCase = true) }) {
            artistDraft = ""
            return
        }
        answers = answers.copy(artists = answers.artists + name)
        artistDraft = ""
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(Palette.background).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Spacer(Modifier.height(18.dp))
            BrandHeader()
            Spacer(Modifier.height(18.dp))
            Eyebrow(if (entry) "BEFORE YOU START" else "YOUR TASTE")
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (entry) "A quick word about you" else "Your taste",
                    style = MaterialTheme.typography.headlineLarge,
                    color = Palette.text,
                    modifier = Modifier.weight(1f)
                )
                if (!entry) {
                    TextButton(onClick = { onSave(answers) }) {
                        Text("Save", color = Palette.primary)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Four questions, all optional. Answers stay on this phone — they are not synced, " +
                    "not backed up, and never sent anywhere. What they do is gently tilt Ask " +
                    "and location-based music toward what you actually like.",
                style = MaterialTheme.typography.bodyMedium, color = Palette.secondary
            )
            if (!entry) {
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val jumps = TasteQuiz.questions.mapIndexed { idx, q ->
                        val short = when (q.id) {
                            "genres" -> "Genres"
                            "energy" -> "Energy"
                            "tempo" -> "Tempo"
                            "mood" -> "Mood"
                            else -> q.id.replaceFirstChar { it.uppercase() }
                        }
                        short to (idx + 1)
                    } + ("Artists" to (TasteQuiz.questions.size + 1))
                    jumps.forEach { (label, targetIndex) ->
                        val chipShape = RoundedCornerShape(50)
                        Text(
                            label,
                            color = Palette.primary,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier
                                .clip(chipShape)
                                .background(Palette.primary.copy(alpha = 0.13f))
                                .border(1.dp, Palette.primary.copy(alpha = 0.45f), chipShape)
                                .clickable { scope.launch { listState.animateScrollToItem(targetIndex) } }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        TasteQuiz.questions.forEach { question ->
            item(key = question.id) {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Text(question.prompt, style = MaterialTheme.typography.titleMedium, color = Palette.text)
                    Spacer(Modifier.height(3.dp))
                    Text(question.hint, color = Palette.secondary,
                        style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(11.dp))
                    val selected = answers.ids(question.id)
                    // A flowing two-per-row layout keeps even a wide genre list quick to scan.
                    question.options.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()) {
                            pair.forEach { option ->
                                ChoiceTile(
                                    label = option.label,
                                    selected = selected.contains(option.id),
                                    modifier = Modifier.weight(1f)
                                ) { toggle(question.id, option.id) }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    if (question.limit < question.options.size) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "${selected.size} of ${question.limit} picked" +
                                if (selected.isEmpty()) " · tap Skip below if you'd rather not say"
                                else "",
                            color = Palette.muted, style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        // The one free-text answer, paired with an on-device autocomplete dropdown as you type.
        item(key = "artists") {
            val canAddMore = answers.artists.size < TasteQuiz.MAX_ARTISTS
            val suggestions = remember(artistDraft, answers.artists, libraryArtists) {
                if (!canAddMore) emptyList()
                else TasteQuiz.suggestArtists(artistDraft, answers.artists, libraryArtists)
            }
            val cleanedDraft = TasteQuiz.cleanArtist(artistDraft)
            val showCustomAdd = canAddMore && cleanedDraft != null &&
                suggestions.none { it.equals(cleanedDraft, ignoreCase = true) } &&
                answers.artists.none { it.equals(cleanedDraft, ignoreCase = true) }

            SurfaceCard(Modifier.fillMaxWidth()) {
                Text("Name a few artists you love", style = MaterialTheme.typography.titleMedium, color = Palette.text)
                Spacer(Modifier.height(3.dp))
                Text(
                    "Optional, up to ${TasteQuiz.MAX_ARTISTS}. Start typing to pick from the " +
                        "list or add your own — suggestions stay on this phone.",
                    color = Palette.secondary, style = MaterialTheme.typography.labelMedium
                )
                Spacer(Modifier.height(11.dp))
                if (answers.artists.isNotEmpty()) {
                    answers.artists.forEach { name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, modifier = Modifier.weight(1f), maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Palette.text)
                            TextButton(onClick = {
                                answers = answers.copy(artists = answers.artists - name)
                            }) { Text("Remove", color = Palette.coral) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                OutlinedTextField(
                    value = artistDraft,
                    onValueChange = {
                        artistDraft = TasteQuiz.capitalizeWords(it.take(TasteQuiz.MAX_ARTIST_LENGTH))
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = canAddMore,
                    placeholder = {
                        Text(
                            if (canAddMore) "Start typing an artist name"
                            else "Up to ${TasteQuiz.MAX_ARTISTS} artists added"
                        )
                    },
                    leadingIcon = { Icon(Icons.Rounded.Add, null) },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { addArtist(artistDraft) })
                )
                // Anchored inline dropdown so picking a suggestion never steals keyboard focus
                // or gets clipped behind the soft keyboard inside the scrollable list.
                if (canAddMore && (suggestions.isNotEmpty() || showCustomAdd)) {
                    Spacer(Modifier.height(6.dp))
                    val dropdownShape = RoundedCornerShape(12.dp)
                    Column(
                        Modifier.fillMaxWidth()
                            .clip(dropdownShape)
                            .background(Palette.elevated)
                            .border(1.dp, Palette.border, dropdownShape)
                    ) {
                        suggestions.forEachIndexed { index, suggestion ->
                            if (index > 0) {
                                HorizontalDivider(color = Palette.border.copy(alpha = 0.6f))
                            }
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable { addArtist(suggestion) }
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = Palette.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    suggestion,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Palette.text
                                )
                            }
                        }
                        if (showCustomAdd && cleanedDraft != null) {
                            if (suggestions.isNotEmpty()) {
                                HorizontalDivider(color = Palette.border.copy(alpha = 0.6f))
                            }
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable { addArtist(cleanedDraft) }
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = Palette.secondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    "Add \"$cleanedDraft\"",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Palette.secondary
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            PrimaryButton("Save and continue", { onSave(answers) }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { onSave(TasteAnswers()) }, modifier = Modifier.fillMaxWidth()) {
                Text("Skip everything for now", color = Palette.primary)
            }
            if (alreadyAnswered && onClear != null) {
                TextButton(onClick = onClear, modifier = Modifier.fillMaxWidth()) {
                    Text("Clear my answers", color = Palette.coral)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "You can change or clear all of this later in Settings.",
                color = Palette.muted, style = MaterialTheme.typography.labelMedium
            )
            if (entry) {
                // On a fresh install there is nothing to go "back" to, so leaving is its own
                // action rather than the system Back gesture — which is easy to trigger by
                // accident and would look like the app had crashed out of setup.
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("Go to the app", color = Palette.secondary)
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

/**
 * One tappable answer.
 *
 * Selection is shown three ways — fill, border and a tick — so it does not rely on colour alone,
 * which the palette's low-contrast greys would otherwise make easy to miss.
 */
@Composable
private fun ChoiceTile(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(13.dp)
    Row(
        modifier.clip(shape)
            .background(if (selected) Palette.primary.copy(alpha = .16f) else Palette.elevated)
            .border(1.dp, if (selected) Palette.primary.copy(alpha = .55f) else Palette.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) Palette.primary else Palette.text
        )
        if (selected) {
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Rounded.Check, null, tint = Palette.primary, modifier = Modifier.size(16.dp))
        }
    }
}

/**
 * Keeps the in-progress answers across rotation and process death.
 *
 * The ids are plain strings, so the saver is a short encoding rather than a parcelable: one
 * question per line, options comma-separated, artists after a marker.
 */
internal val AnswersSaver = androidx.compose.runtime.saveable.Saver<TasteAnswers, String>(
    save = { answers ->
        buildString {
            answers.picked.forEach { (questionId, values) ->
                append(questionId).append('=').append(values.joinToString(",")).append('\n')
            }
            append("\u0001").append(answers.artists.joinToString("\u0002"))
        }
    },
    restore = { packed ->
        val (pickedPart, artistsPart) = packed.split("\u0001", limit = 2)
            .let { it[0] to it.getOrElse(1) { "" } }
        val picked = pickedPart.lines()
            .filter { it.contains('=') }
            .associate { line ->
                val (questionId, values) = line.split("=", limit = 2)
                questionId to values.split(",").filter { it.isNotBlank() }.toSet()
            }
        val artists = artistsPart.split("\u0002").filter { it.isNotBlank() }
        TasteAnswers(picked = picked, artists = artists)
    }
)
