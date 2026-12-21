package mob5824.soundtrail.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mob5824.soundtrail.app.AppState
import mob5824.soundtrail.app.AssistantUiState
import mob5824.soundtrail.app.assistant.AssistantHit
import mob5824.soundtrail.app.assistant.PlacePlaylistMatcher
import mob5824.soundtrail.app.voice.CarWakePhase
import mob5824.soundtrail.app.voice.CarWakeStatus

/**
 * Everything the Ask tab can ask the app to do.
 *
 * The microphone and the speaker are not the app's own services: they belong to the activity,
 * which owns the permission and the recognizer's lifetime, so [onMic] and the availability flags
 * come from there. Everything else is the view model's.
 */
internal data class AssistantActions(
    val onInput: (String) -> Unit,
    val onAsk: (String) -> Unit,
    /** Starts listening, or ends it when the microphone is already open. */
    val onMic: () -> Unit,
    val onSetSpeakReplies: (Boolean) -> Unit,
    val onPlayHit: (AssistantHit) -> Unit,
    /** False when this phone has no speech recognition, which hides the button. */
    val micAvailable: Boolean,
    /** False when this phone cannot speak this language, which hides that switch. */
    val speakerAvailable: Boolean,
    val onToggleCarWakeWord: (Boolean) -> Unit = {},
    val onPauseResumeCarWakeWord: (Boolean) -> Unit = {},
    val onSetCarAutoStartWakeWord: (Boolean) -> Unit = {}
)

/** Examples that show what a spoken request sounds like, without being a manual. */
private val examples = listOf(
    "I’m going to church",
    "I’m on my way to the gym",
    "Play Sunsets by The xx",
    "Something calm for a long drive"
)

/** One-tap destination and mood presets so listeners don't have to type or speak every time. */
private val quickAskPresets = listOf(
    "Going to church" to "I'm going to church",
    "Workout" to "I'm on my way to the gym",
    "Driving" to "Something upbeat for a long drive",
    "Late night chill" to "Something calm for late night",
    "Focus / work" to "I'm heading to work",
    "Coffee shop" to "I'm going to a coffee shop",
    "Happy upbeat" to "Something happy and upbeat"
)

@Composable
internal fun AssistantScreen(state: AppState, actions: AssistantActions, onNotice: (String) -> Unit) {
    val ask = state.assistant
    val quickPlaces = remember(state.playlists, state.automations, state.pins) {
        PlacePlaylistMatcher.quickDestinations(state.playlists, state.automations, state.pins)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        BrandHeader()
        Spacer(Modifier.height(18.dp))
        Eyebrow("Ask")
        Spacer(Modifier.height(6.dp))
        Text("Say it, and it finds it", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            "Ask for a song, tell Soundtrail where you’re headed to start that place’s playlist or matching pin, " +
                "or describe a feeling for a mood mix. Your own pins and playlists play first.",
            color = Palette.secondary, style = MaterialTheme.typography.bodyMedium
        )

        Spacer(Modifier.height(16.dp))
        CarPlayWakeWordCard(
            carWake = state.carWakeStatus,
            autoStartWithCar = state.carAutoStartWakeWord,
            actions = actions
        )

        Spacer(Modifier.height(14.dp))
        AskCard(ask, actions, onNotice)

        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            quickAskPresets.forEach { (label, prompt) ->
                val chipShape = RoundedCornerShape(50)
                Text(
                    label,
                    color = Palette.primary,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(chipShape)
                        .background(Palette.primary.copy(alpha = 0.13f))
                        .border(1.dp, Palette.primary.copy(alpha = 0.45f), chipShape)
                        .clickable(enabled = !ask.thinking) {
                            actions.onAsk(prompt)
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }

        if (quickPlaces.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            SurfaceCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.LocationOn, null, tint = Palette.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("On my way to…", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    quickPlaces.forEach { place ->
                        val chipShape = RoundedCornerShape(50)
                        Text(
                            place,
                            color = Palette.text,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(chipShape)
                                .background(Palette.elevated)
                                .border(1.dp, Palette.border, chipShape)
                                .clickable(enabled = !ask.thinking) {
                                    actions.onAsk("I'm on my way to $place")
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }

        if (ask.reply != null) {
            Spacer(Modifier.height(16.dp))
            ReplyCard(ask, actions)
        }

        if (ask.reply == null) {
            Spacer(Modifier.height(16.dp))
            SurfaceCard(Modifier.fillMaxWidth()) {
                Text("Try saying", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                examples.forEach { example ->
                    Text(
                        "“$example”",
                        color = Palette.secondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(4.dp))
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            "What the search is: your own Jellyfin server's music library, searched with the " +
                "account you connected in Settings, so what comes back is limited to what " +
                "that server lets you read. Nothing you say is sent anywhere but your own pins, " +
                "playlists and that server.",
            color = Palette.muted, style = MaterialTheme.typography.labelMedium
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun CarPlayWakeWordCard(
    carWake: CarWakeStatus,
    autoStartWithCar: Boolean,
    actions: AssistantActions
) {
    val active = carWake.active
    val armed = carWake.phase == CarWakePhase.ARMED
    val paused = carWake.phase == CarWakePhase.PAUSED
    val accent = when {
        armed -> Palette.lilac
        active && !paused -> Palette.primary
        else -> Palette.muted
    }
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .background(accent.copy(alpha = if (active) .20f else .12f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.DirectionsCar,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Car Play hands-free", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        !actions.micAvailable -> "Speech recognizer unavailable on this device"
                        armed && carWake.partialTranscript.isNotBlank() ->
                            "Heard wake word · ${carWake.partialTranscript}"
                        armed -> "Heard “Sound Trail” — speak your request…"
                        carWake.phase == CarWakePhase.PROCESSING ->
                            "Finding “${carWake.lastCommand.ifBlank { "your request" }}”…"
                        paused -> "Paused · tap Resume to listen for “Sound Trail”"
                        active -> {
                            val badge = if (carWake.onDeviceRecognizer) "On-device · " else ""
                            "${badge}Listening for “Sound Trail” or “SoundTrail”"
                        }
                        else -> "Off · say “Sound Trail” or “SoundTrail” anytime while driving"
                    },
                    color = if (active && !paused) accent else Palette.secondary,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = active,
                enabled = actions.micAvailable || active,
                onCheckedChange = actions.onToggleCarWakeWord
            )
        }

        if (active) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { actions.onPauseResumeCarWakeWord(!paused) }) {
                    Text(
                        if (paused) "Resume listening" else "Pause listening",
                        color = Palette.primary
                    )
                }
                TextButton(onClick = { actions.onToggleCarWakeWord(false) }) {
                    Text("Turn off", color = Palette.coral)
                }
            }
            if (!carWake.error.isNullOrBlank()) {
                Text(
                    carWake.error,
                    color = Palette.coral,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        } else {
            Spacer(Modifier.height(8.dp))
            Text(
                "Try: “Sound Trail, play Midnight City”, “SoundTrail, I’m going to Central Park”, " +
                    "“Sound Trail, next song”, or “SoundTrail, pin this song”.",
                color = Palette.muted,
                style = MaterialTheme.typography.labelMedium
            )
        }

        if (actions.micAvailable) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = Palette.border.copy(alpha = 0.6f))
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Auto-start with Android Auto",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Palette.text
                    )
                    Text(
                        "Start wake-word listening automatically when your car connects.",
                        style = MaterialTheme.typography.labelMedium,
                        color = Palette.secondary
                    )
                }
                Switch(
                    checked = autoStartWithCar,
                    onCheckedChange = actions.onSetCarAutoStartWakeWord
                )
            }
        }
    }
}

@Composable
private fun AskCard(ask: AssistantUiState, actions: AssistantActions, onNotice: (String) -> Unit) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(52.dp)
                    .clip(CircleShape)
                    .background(
                        if (ask.listening) Palette.primary.copy(alpha = .22f)
                        else Palette.primary.copy(alpha = .12f)
                    )
                    .clickable(enabled = actions.micAvailable) {
                        if (actions.micAvailable) actions.onMic()
                        else onNotice("This phone has no speech recognition available.")
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Mic,
                    contentDescription = if (ask.listening) "Stop listening" else "Speak",
                    tint = if (ask.listening) Palette.primary else Palette.muted,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        ask.listening && ask.partial.isNotBlank() -> ask.partial
                        ask.listening -> "Listening…"
                        actions.micAvailable -> "Tap the microphone and ask"
                        else -> "Type your request"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (ask.listening) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Say a song, an artist, or how you feel.",
                        color = Palette.muted, style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = ask.input,
            onValueChange = actions.onInput,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Song, mood, or where you’re headed") },
            placeholder = { Text("I’m on my way to the gym") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { actions.onAsk(ask.input) })
        )
        Spacer(Modifier.height(11.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PrimaryButton(
                if (ask.thinking) "Looking…" else "Ask",
                { actions.onAsk(ask.input) },
                Modifier.weight(1f),
                enabled = !ask.thinking && ask.input.isNotBlank()
            )
            if (ask.listening) {
                Spacer(Modifier.width(10.dp))
                TextButton(onClick = actions.onMic) { Text("Stop", color = Palette.coral) }
            }
        }

        if (ask.thinking) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Looking in your library, then on your Jellyfin server…", color = Palette.secondary)
            }
        }
    }
}

@Composable
private fun ReplyCard(ask: AssistantUiState, actions: AssistantActions) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.MusicNote, null, tint = Palette.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                ask.reply.orEmpty(),
                style = MaterialTheme.typography.titleMedium
            )
        }
        if (ask.question.isNotBlank() && ask.question != ask.reply) {
            Spacer(Modifier.height(6.dp))
            Text(
                "You asked: “${ask.question}”",
                color = Palette.muted, style = MaterialTheme.typography.labelMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }

        if (ask.hits.isEmpty()) {
            return@SurfaceCard
        }

        Spacer(Modifier.height(14.dp))
        ask.hits.forEach { hit ->
            HitRow(hit, actions)
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun HitRow(hit: AssistantHit, actions: AssistantActions) {
    val cover = rememberCoverBitmap(url = hit.url, localFile = hit.localFile)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(38.dp)
                .clip(if (cover != null) RoundedCornerShape(10.dp) else CircleShape)
                .background(Palette.elevated)
                .clickable(enabled = hit.playable) { actions.onPlayHit(hit) },
            contentAlignment = Alignment.Center
        ) {
            if (cover != null) {
                Image(
                    bitmap = cover,
                    contentDescription = if (hit.playable) "Play ${hit.title}" else null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize()
                )
            } else {
                Icon(
                    Icons.Rounded.PlayArrow, contentDescription = "Play ${hit.title}",
                    tint = if (hit.playable) Palette.primary else Palette.muted
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(hit.title, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(hit.artist.takeIf(String::isNotBlank), hit.detail.takeIf(String::isNotBlank))
                    .joinToString(" · "),
                color = Palette.secondary, style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        if (cover != null && hit.playable) {
            IconButton(onClick = { actions.onPlayHit(hit) }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Play ${hit.title}", tint = Palette.primary)
            }
        }
    }
}
