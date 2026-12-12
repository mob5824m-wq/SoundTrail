package mob5824.soundtrail.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mob5824.soundtrail.app.data.ListeningRecap
import mob5824.soundtrail.app.data.RankedCount

/**
 * On-device Sound Map & Listening Recap computed strictly from this phone's pins, playlists,
 * trails, and local play history — zero telemetry, zero servers.
 */
@Composable
internal fun InsightsScreen(
    recap: ListeningRecap,
    onBack: () -> Unit,
    onClearPlayHistory: () -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        IconButton(onClick = onBack) {
            Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = Palette.text)
        }
        Spacer(Modifier.height(8.dp))
        Eyebrow("ON-DEVICE RECAP")
        Spacer(Modifier.height(4.dp))
        Text("Your Sound Map", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(4.dp))
        Text(
            "Computed strictly on this phone from your pins, playlists, trails, and local plays. Nothing is sent anywhere.",
            color = Palette.secondary,
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(16.dp))

        // 2x2 summary grid
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Soundspots", recap.totalPins.toString(), "${recap.uniquePlaces} places", Palette.primary, Modifier.weight(1f))
            StatTile("Playlist songs", recap.totalPlaylistSongs.toString(), "${recap.uniqueArtists} artists", Palette.lilac, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Sound Trails", recap.totalTrails.toString(), "saved routes", Palette.coral, Modifier.weight(1f))
            StatTile("Local plays", recap.totalLocalPlays.toString(), "this device", Palette.youTubeMusic, Modifier.weight(1f))
        }

        Spacer(Modifier.height(14.dp))
        SurfaceCard(Modifier.fillMaxWidth()) {
            Text("When you listen & pin", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            val maxBucket = (recap.timeOfDay.maxOfOrNull { it.count } ?: 0).coerceAtLeast(1)
            recap.timeOfDay.forEach { bucket ->
                BarRow(bucket.label, bucket.count, maxBucket, Palette.primary)
                Spacer(Modifier.height(8.dp))
            }
        }

        if (recap.topPlaces.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            RankedCard("Most-pinned places", recap.topPlaces, Palette.primary)
        }

        if (recap.topArtists.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            RankedCard("Top artists", recap.topArtists, Palette.lilac)
        }

        if (recap.topMoodTags.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            RankedCard("Top mood vibes", recap.topMoodTags, Palette.coral)
        }

        if (recap.monthlyTimeline.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            RankedCard("Activity timeline", recap.monthlyTimeline, Palette.secondary)
        }

        if (recap.totalLocalPlays > 0) {
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = onClearPlayHistory, modifier = Modifier.fillMaxWidth()) {
                Text("Clear local play history", color = Palette.coral)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    SurfaceCard(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Palette.secondary)
        Spacer(Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.headlineMedium, color = accent)
        Spacer(Modifier.height(2.dp))
        Text(sub, style = MaterialTheme.typography.labelSmall, color = Palette.muted)
    }
}

@Composable
private fun RankedCard(title: String, items: List<RankedCount>, accent: Color) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(10.dp))
        val maxCount = (items.maxOfOrNull { it.count } ?: 0).coerceAtLeast(1)
        items.forEach { item ->
            BarRow(item.label, item.count, maxCount, accent)
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun BarRow(label: String, count: Int, maxCount: Int, accent: Color) {
    val fraction = if (count <= 0) 0f else (count.toFloat() / maxCount.toFloat()).coerceIn(0.06f, 1f)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Text(
                count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = Palette.secondary
            )
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Palette.elevated)
        ) {
            if (fraction > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(accent)
                )
            }
        }
    }
}
