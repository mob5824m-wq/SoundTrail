package mob5824.soundtrail.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import mob5824.soundtrail.app.AppState
import mob5824.soundtrail.app.data.PassportFormat
import mob5824.soundtrail.app.data.QrEncoder
import mob5824.soundtrail.app.data.QrMatrix

/**
 * SoundTrail Passport dialog: displays every saved pin and Sound Trail as a portable Passport
 * with a scannable local QR code, system Share Sheet options (link or JSON file), clipboard copy,
 * and 1-tap import from a friend's Passport code or file.
 */
@Composable
internal fun PassportDialog(
    state: AppState,
    onSharePassportLink: (String) -> Unit,
    onSharePassportFile: (String) -> Unit,
    onImportPassportText: (String) -> Unit,
    onPickPassportFile: () -> Unit,
    onNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val compactCode = remember(state.pins, state.trails, state.playlists) {
        PassportFormat.encodeCompact(state.pins, state.trails, state.playlists)
    }
    val jsonExport = remember(state.pins, state.trails, state.playlists) {
        PassportFormat.toJson(state.pins, state.trails, state.playlists)
    }
    val hasContent = state.pins.isNotEmpty() || state.trails.isNotEmpty()
    val qrMatrix = remember(compactCode, hasContent) {
        if (hasContent && PassportFormat.fitsInQr(compactCode)) QrEncoder.encode(compactCode) else null
    }
    var showImport by rememberSaveable { mutableStateOf(false) }
    var pasteText by rememberSaveable { mutableStateOf("") }

    val statsLine = buildList {
        add("${state.pins.size} " + if (state.pins.size == 1) "pin" else "pins")
        add("${state.trails.size} " + if (state.trails.size == 1) "trail" else "trails")
    }.joinToString(" · ")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Rounded.QrCode2,
                    contentDescription = null,
                    tint = Palette.primary,
                    modifier = Modifier.size(24.dp)
                )
                Column {
                    Eyebrow("SOUNDTRAIL PASSPORT")
                    Text(
                        statsLine,
                        style = MaterialTheme.typography.titleMedium,
                        color = Palette.text
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (!hasContent) {
                    Text(
                        "Save a pin or create a Sound Trail to fill your Passport. You can still import a friend's Passport below.",
                        color = Palette.secondary,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                } else if (qrMatrix != null) {
                    QrCodeCard(
                        matrix = qrMatrix,
                        modifier = Modifier
                            .fillMaxWidth(0.78f)
                            .aspectRatio(1f)
                    )
                    Text(
                        "Scan this QR code with any phone camera to import your pins & trails, or share it your way below.",
                        color = Palette.secondary,
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Palette.background)
                            .border(1.dp, Palette.border, RoundedCornerShape(12.dp))
                            .padding(14.dp)
                    ) {
                        Text(
                            "Your Passport has too many pins for a single QR code. Use Share file or Share link below to send the full collection.",
                            color = Palette.secondary,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                if (hasContent) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PrimaryButton(
                            text = "Share file",
                            onClick = { onSharePassportFile(jsonExport) },
                            modifier = Modifier.weight(1f)
                        )
                        SubtleButton(
                            text = "Share link",
                            onClick = { onSharePassportLink(compactCode) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    TextButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(compactCode))
                            onNotice("Passport link copied to clipboard.")
                        }
                    ) {
                        Icon(
                            Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            tint = Palette.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.size(6.dp))
                        Text("Copy passport link", color = Palette.primary)
                    }
                }

                HorizontalDivider(color = Palette.border.copy(alpha = 0.6f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Import a Passport",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Palette.text
                    )
                    TextButton(onClick = { showImport = !showImport }) {
                        Text(
                            if (showImport) "Hide" else "Open",
                            color = Palette.primary
                        )
                    }
                }

                if (showImport) {
                    SubtleButton(
                        text = "Import from file (.json)",
                        onClick = onPickPassportFile,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = { pasteText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Paste passport link or code") },
                        placeholder = { Text("soundtrail://passport/…") },
                        maxLines = 3
                    )
                    PrimaryButton(
                        text = "Import pasted passport",
                        onClick = {
                            if (pasteText.isNotBlank()) {
                                onImportPassportText(pasteText)
                                pasteText = ""
                            }
                        },
                        enabled = pasteText.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = Palette.primary)
            }
        },
        containerColor = Palette.elevated
    )
}

/** Crisp white-backed QR code with a 4-module quiet zone so phone cameras scan reliably. */
@Composable
private fun QrCodeCard(
    matrix: QrMatrix,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .border(1.dp, Palette.border, RoundedCornerShape(16.dp))
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
            val quiet = 2
            val totalModules = matrix.size + quiet * 2
            val cell = size.minDimension / totalModules.toFloat()
            val offsetX = (size.width - cell * totalModules) / 2f
            val offsetY = (size.height - cell * totalModules) / 2f
            for (y in 0 until matrix.size) {
                for (x in 0 until matrix.size) {
                    if (matrix[x, y]) {
                        drawRect(
                            color = Color.Black,
                            topLeft = Offset(
                                x = offsetX + (x + quiet) * cell,
                                y = offsetY + (y + quiet) * cell
                            ),
                            size = Size(cell + 0.5f, cell + 0.5f)
                        )
                    }
                }
            }
        }
    }
}
