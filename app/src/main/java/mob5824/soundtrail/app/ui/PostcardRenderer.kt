package mob5824.soundtrail.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import mob5824.soundtrail.app.data.AppAnalyticsStore
import mob5824.soundtrail.app.data.AppMetricKey
import mob5824.soundtrail.app.data.AppSettingsStore
import mob5824.soundtrail.app.data.MusicPin
import mob5824.soundtrail.app.data.ShareCardFormat
import mob5824.soundtrail.app.data.SoundTrail
import mob5824.soundtrail.app.data.SoundTrailLogic
import mob5824.soundtrail.app.integrations.MusicProvider
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/** Target item waiting in the share chooser dialog (either a single soundspot or a Sound Trail). */
internal sealed class ShareTarget {
    data class PinTarget(val pin: MusicPin) : ShareTarget()
    data class TrailTarget(val trail: SoundTrail, val stops: List<MusicPin>) : ShareTarget()
}

/**
 * Dialog offering two offline, tracker-free ways to share a soundspot or Sound Trail:
 * 1. A rendered visual postcard PNG in Soundtrail's Brand Kit palette.
 * 2. A portable `.soundtrail.json` card another Soundtrail user can import in one tap.
 */
@Composable
internal fun ShareCardDialog(
    target: ShareTarget,
    onSharePostcard: () -> Unit,
    onSharePortableCard: () -> Unit,
    onDismiss: () -> Unit
) {
    val heading = when (target) {
        is ShareTarget.PinTarget -> "Share soundspot"
        is ShareTarget.TrailTarget -> "Share Sound Trail"
    }
    val itemTitle = when (target) {
        is ShareTarget.PinTarget -> "${target.pin.title} · ${target.pin.place}"
        is ShareTarget.TrailTarget -> "${target.trail.name} · ${target.stops.size} stops"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.elevated,
        title = { Text(heading) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(itemTitle, color = Palette.secondary, style = MaterialTheme.typography.bodyMedium)
                ShareOptionRow(
                    icon = Icons.Rounded.Image,
                    title = "Visual postcard (PNG image)",
                    subtitle = "Rendered offline on this phone with your route/place artwork and memory note.",
                    onClick = {
                        onSharePostcard()
                        onDismiss()
                    }
                )
                ShareOptionRow(
                    icon = Icons.Rounded.Route,
                    title = "Portable .soundtrail card",
                    subtitle = "Opens in Soundtrail on another phone. Never includes tokens, server URLs, or sync keys.",
                    onClick = {
                        onSharePortableCard()
                        onDismiss()
                    }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ShareOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Palette.surface)
            .border(1.dp, Palette.border, shape)
            .clickable(onClick = onClick)
            .padding(13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Palette.primary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Palette.text)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Palette.secondary)
        }
    }
}

/**
 * Pure on-device Brand-Kit postcard generator and `FileProvider` share launcher.
 */
internal object PostcardExporter {
    private const val WIDTH = 1080
    private const val HEIGHT = 1350
    private const val STALE_CACHE_MS = 12L * 3600L * 1000L

    private const val COLOR_BG = 0xFF101114.toInt()
    private const val COLOR_SURFACE = 0xFF1A1D23.toInt()
    private const val COLOR_MAP_BG = 0xFF141820.toInt()
    private const val COLOR_GRID = 0xFF232834.toInt()
    private const val COLOR_BORDER = 0xFF2C313C.toInt()
    private const val COLOR_PRIMARY = 0xFFD0BCFF.toInt()
    private const val COLOR_TEXT = 0xFFF2F3F7.toInt()
    private const val COLOR_SECONDARY = 0xFFB8BDC9.toInt()
    private const val COLOR_MUTED = 0xFF8C92A0.toInt()
    private const val COLOR_YTM = 0xFFFF6B6B.toInt()
    private const val COLOR_JELLYFIN = 0xFFC59BFF.toInt()

    fun sharePostcardImage(context: Context, target: ShareTarget): Boolean = runCatching {
        val dir = prepareShareDir(context)
        val bitmap = when (target) {
            is ShareTarget.PinTarget -> renderPinPostcard(target.pin)
            is ShareTarget.TrailTarget -> renderTrailPostcard(target.trail, target.stops)
        }
        val slug = when (target) {
            is ShareTarget.PinTarget -> ShareCardFormat.safeFileSlug(target.pin.title)
            is ShareTarget.TrailTarget -> ShareCardFormat.safeFileSlug(target.trail.name)
        }
        val outFile = File(dir, "soundtrail-$slug.png")
        FileOutputStream(outFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 96, out)
        }
        bitmap.recycle()
        launchChooser(
            context = context,
            file = outFile,
            mimeType = "image/png",
            chooserTitle = "Share Soundtrail postcard"
        ).also { shared ->
            if (shared) {
                AppAnalyticsStore(context).recordIfEnabled(
                    metric = AppMetricKey.POSTCARDS_SHARED,
                    enabled = AppSettingsStore(context).shareAnonymousAnalytics
                )
            }
        }
    }.getOrDefault(false)

    fun sharePortableJson(context: Context, target: ShareTarget, allPins: List<MusicPin>): Boolean = runCatching {
        val dir = prepareShareDir(context)
        val (slug, json) = when (target) {
            is ShareTarget.PinTarget ->
                ShareCardFormat.safeFileSlug(target.pin.title) to ShareCardFormat.exportPin(target.pin)
            is ShareTarget.TrailTarget ->
                ShareCardFormat.safeFileSlug(target.trail.name) to ShareCardFormat.exportTrail(target.trail, allPins)
        }
        val outFile = File(dir, "$slug.soundtrail.json")
        outFile.writeText(json, Charsets.UTF_8)
        launchChooser(
            context = context,
            file = outFile,
            mimeType = "application/json",
            chooserTitle = "Share .soundtrail card"
        ).also { shared ->
            if (shared) {
                AppAnalyticsStore(context).recordIfEnabled(
                    metric = AppMetricKey.POSTCARDS_SHARED,
                    enabled = AppSettingsStore(context).shareAnonymousAnalytics
                )
            }
        }
    }.getOrDefault(false)

    private fun prepareShareDir(context: Context): File {
        val dir = File(context.cacheDir, "shares")
        if (!dir.exists()) dir.mkdirs()
        val cutoff = System.currentTimeMillis() - STALE_CACHE_MS
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cutoff) {
                runCatching { file.delete() }
            }
        }
        return dir
    }

    private fun launchChooser(
        context: Context,
        file: File,
        mimeType: String,
        chooserTitle: String
    ): Boolean {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        return true
    }

    private fun renderPinPostcard(pin: MusicPin): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawCardShell(canvas, eyebrow = "SOUNDSPOT POSTCARD")

        val mapRect = RectF(96f, 210f, WIDTH - 96f, 690f)
        drawMapFrame(canvas, mapRect)

        // Concentric radar ripples & glowing provider pin
        val cx = mapRect.centerX()
        val cy = mapRect.centerY() + 24f
        val accent = if (pin.provider == MusicProvider.JELLYFIN) COLOR_JELLYFIN else COLOR_YTM
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = COLOR_PRIMARY
        }
        for (r in listOf(76f, 144f, 212f)) {
            ringPaint.alpha = (58 - (r / 6f).toInt()).coerceAtLeast(18)
            canvas.drawCircle(cx, cy - 42f, r, ringPaint)
        }
        drawMarkerGlyph(canvas, cx, cy, accent, radius = 34f)
        drawCoordBadge(
            canvas,
            mapRect,
            String.format(Locale.US, "%.4f, %.4f", pin.point.latitude, pin.point.longitude)
        )

        var y = 760f
        y = drawWrappedText(
            canvas = canvas,
            text = pin.title,
            x = 96f,
            y = y,
            maxWidth = WIDTH - 192f,
            textSize = 54f,
            color = COLOR_TEXT,
            bold = true,
            maxLines = 2
        )
        val artistLine = listOfNotNull(
            pin.artist.takeIf { it.isNotBlank() },
            pin.provider.label
        ).joinToString(" · ")
        y = drawWrappedText(
            canvas = canvas,
            text = artistLine,
            x = 96f,
            y = y + 14f,
            maxWidth = WIDTH - 192f,
            textSize = 32f,
            color = COLOR_SECONDARY,
            bold = false,
            maxLines = 1
        )

        y += 34f
        drawPlacePill(canvas, 96f, y, pin.place.ifBlank { "Saved place" })
        y += 84f

        if (pin.note.isNotBlank()) {
            drawWrappedText(
                canvas = canvas,
                text = "\u201C${pin.note}\u201D",
                x = 96f,
                y = y + 16f,
                maxWidth = WIDTH - 192f,
                textSize = 29f,
                color = COLOR_SECONDARY,
                bold = false,
                italic = true,
                maxLines = 4
            )
        }
        drawFooter(canvas)
        return bitmap
    }

    private fun renderTrailPostcard(trail: SoundTrail, stops: List<MusicPin>): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawCardShell(canvas, eyebrow = "SOUND TRAIL ROUTE")

        val mapRect = RectF(96f, 200f, WIDTH - 96f, 650f)
        drawMapFrame(canvas, mapRect)

        if (stops.isNotEmpty()) {
            val minLat = stops.minOf { it.point.latitude }
            val maxLat = stops.maxOf { it.point.latitude }
            val minLon = stops.minOf { it.point.longitude }
            val maxLon = stops.maxOf { it.point.longitude }
            val latSpan = (maxLat - minLat).coerceAtLeast(0.0005)
            val lonSpan = (maxLon - minLon).coerceAtLeast(0.0005)
            val pad = 74f
            val innerW = (mapRect.width() - pad * 2f).coerceAtLeast(40f)
            val innerH = (mapRect.height() - pad * 2f).coerceAtLeast(40f)

            val pts = stops.map { stop ->
                val nx = ((stop.point.longitude - minLon) / lonSpan).toFloat()
                val ny = 1f - ((stop.point.latitude - minLat) / latSpan).toFloat()
                (mapRect.left + pad + nx * innerW) to (mapRect.top + pad + ny * innerH)
            }
            if (pts.size >= 2) {
                val path = Path()
                pts.forEachIndexed { idx, (px, py) ->
                    if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 18f
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    color = COLOR_PRIMARY
                    alpha = 65
                }
                val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 6.5f
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    color = COLOR_PRIMARY
                }
                canvas.drawPath(path, glow)
                canvas.drawPath(path, stroke)
            }
            val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_PRIMARY }
            val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_BG
                textSize = 23f
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
            }
            pts.forEachIndexed { idx, (px, py) ->
                canvas.drawCircle(px, py, 21f, dotFill)
                canvas.drawText("${idx + 1}", px, py + 8f, numPaint)
            }
            val dist = SoundTrailLogic.formatTrailDistance(SoundTrailLogic.totalDistanceMeters(stops))
            drawCoordBadge(canvas, mapRect, "${stops.size} stops · $dist")
        }

        var y = 715f
        y = drawWrappedText(
            canvas = canvas,
            text = trail.name,
            x = 96f,
            y = y,
            maxWidth = WIDTH - 192f,
            textSize = 50f,
            color = COLOR_TEXT,
            bold = true,
            maxLines = 2
        )
        if (trail.note.isNotBlank()) {
            y = drawWrappedText(
                canvas = canvas,
                text = trail.note,
                x = 96f,
                y = y + 10f,
                maxWidth = WIDTH - 192f,
                textSize = 27f,
                color = COLOR_SECONDARY,
                bold = false,
                italic = true,
                maxLines = 2
            )
        }
        y += 26f
        val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 26f
            color = COLOR_TEXT
            typeface = Typeface.DEFAULT
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 23f
            color = COLOR_MUTED
        }
        stops.take(5).forEachIndexed { idx, stop ->
            val line = "${idx + 1}. ${stop.title}" +
                (stop.artist.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty())
            val clipped = ellipsize(line, rowPaint, WIDTH - 192f)
            canvas.drawText(clipped, 96f, y + 26f, rowPaint)
            val placeText = ellipsize(stop.place, subPaint, WIDTH - 224f)
            canvas.drawText(placeText, 126f, y + 54f, subPaint)
            y += 66f
        }
        if (stops.size > 5) {
            canvas.drawText("+${stops.size - 5} more stops along this trail", 96f, y + 24f, subPaint)
        }
        drawFooter(canvas)
        return bitmap
    }

    private fun drawCardShell(canvas: Canvas, eyebrow: String) {
        canvas.drawColor(COLOR_BG)
        val cardRect = RectF(44f, 44f, WIDTH - 44f, HEIGHT - 44f)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(),
                intArrayOf(0xFF1F252B.toInt(), COLOR_SURFACE, 0xFF151820.toInt()),
                null,
                Shader.TileMode.CLAMP
            )
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = COLOR_BORDER
        }
        canvas.drawRoundRect(cardRect, 48f, 48f, fillPaint)
        canvas.drawRoundRect(cardRect, 48f, 48f, borderPaint)

        val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_PRIMARY
            textSize = 24f
            letterSpacing = 0.16f
            typeface = Typeface.DEFAULT_BOLD
        }
        canvas.drawText(eyebrow, 96f, 145f, eyePaint)
    }

    private fun drawMapFrame(canvas: Canvas, rect: RectF) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_MAP_BG }
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = COLOR_BORDER
        }
        canvas.drawRoundRect(rect, 34f, 34f, bg)
        val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = COLOR_GRID
        }
        for (i in 1..4) {
            val gx = rect.left + rect.width() * (i / 5f)
            val gy = rect.top + rect.height() * (i / 5f)
            canvas.drawLine(gx, rect.top + 8f, gx, rect.bottom - 8f, grid)
            canvas.drawLine(rect.left + 8f, gy, rect.right - 8f, gy, grid)
        }
        canvas.drawRoundRect(rect, 34f, 34f, border)
    }

    private fun drawMarkerGlyph(canvas: Canvas, x: Float, y: Float, color: Int, radius: Float) {
        val headY = y - radius * 1.8f
        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            alpha = 64
        }
        canvas.drawCircle(x, headY, radius * 2.1f, halo)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val stem = Path().apply {
            moveTo(x, y)
            lineTo(x - radius * 0.68f, headY - radius * 0.45f)
            lineTo(x + radius * 0.68f, headY - radius * 0.45f)
            close()
        }
        canvas.drawPath(stem, fill)
        canvas.drawCircle(x, headY, radius, fill)
        val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = COLOR_BG }
        canvas.drawCircle(x, headY, radius * 0.42f, hole)
    }

    private fun drawCoordBadge(canvas: Canvas, mapRect: RectF, label: String) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_SECONDARY
            textSize = 23f
            typeface = Typeface.MONOSPACE
        }
        val padX = 20f
        val w = textPaint.measureText(label) + padX * 2f
        val badgeRect = RectF(
            mapRect.right - w - 24f,
            mapRect.bottom - 66f,
            mapRect.right - 24f,
            mapRect.bottom - 20f
        )
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_BG
            alpha = 220
        }
        canvas.drawRoundRect(badgeRect, 16f, 16f, bg)
        canvas.drawText(label, badgeRect.left + padX, badgeRect.bottom - 14f, textPaint)
    }

    private fun drawPlacePill(canvas: Canvas, x: Float, top: Float, place: String) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_PRIMARY
            textSize = 27f
            typeface = Typeface.DEFAULT_BOLD
        }
        val label = ellipsize(place, textPaint, WIDTH - 260f)
        val w = textPaint.measureText(label) + 52f
        val rect = RectF(x, top, x + w, top + 58f)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_PRIMARY
            alpha = 38
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = COLOR_PRIMARY
            alpha = 135
        }
        canvas.drawRoundRect(rect, 29f, 29f, bg)
        canvas.drawRoundRect(rect, 29f, 29f, stroke)
        canvas.drawText(label, x + 26f, top + 38f, textPaint)
    }

    private fun drawFooter(canvas: Canvas) {
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT
            textSize = 32f
            typeface = Typeface.DEFAULT_BOLD
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_MUTED
            textSize = 23f
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_PRIMARY }
        canvas.drawCircle(108f, HEIGHT - 108f, 12f, dotPaint)
        canvas.drawText("soundtrail", 132f, HEIGHT - 97f, brandPaint)
        canvas.drawText("music for the places you love", WIDTH - 440f, HEIGHT - 98f, subPaint)
    }

    private fun drawWrappedText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        maxWidth: Float,
        textSize: Float,
        color: Int,
        bold: Boolean,
        italic: Boolean = false,
        maxLines: Int = 2
    ): Float {
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            this.textSize = textSize
            this.typeface = Typeface.create(Typeface.DEFAULT, style)
        }
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return y
        val lines = ArrayList<String>(maxLines)
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                current = candidate
            } else {
                lines.add(current)
                current = word
                if (lines.size == maxLines - 1) break
            }
        }
        if (current.isNotEmpty() && lines.size < maxLines) {
            val usedWords = lines.sumOf { it.split(' ').size }
            val remainder = words.drop(usedWords).joinToString(" ")
            lines.add(ellipsize(remainder, paint, maxWidth))
        }
        var cursorY = y
        val lineHeight = textSize * 1.26f
        for (line in lines) {
            cursorY += lineHeight
            canvas.drawText(line, x, cursorY, paint)
        }
        return cursorY
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end -= 1
        }
        return text.substring(0, end).trimEnd() + "…"
    }
}
