package mob5824.soundtrail.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import mob5824.soundtrail.app.MainActivity
import mob5824.soundtrail.app.R
import mob5824.soundtrail.app.playback.NowPlaying
import mob5824.soundtrail.app.playback.PlaybackHub

/**
 * Compact home-screen widget showing the currently playing track with Play/Pause, Next, and a
 * 1-tap "Pin Here" shortcut that opens [MainActivity] with the current track and GPS fix ready.
 */
class SoundtrailWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val state = runCatching { PlaybackHub.shared(context).player.state.value }.getOrNull()
        updateWidgets(context, appWidgetManager, appWidgetIds, state)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TOGGLE -> {
                val hub = PlaybackHub.shared(context)
                hub.player.toggle()
                refresh(context, hub.player.state.value)
            }
            ACTION_NEXT -> {
                val hub = PlaybackHub.shared(context)
                hub.skipToNext()
                refresh(context, hub.player.state.value)
            }
        }
    }

    companion object {
        const val ACTION_QUICK_PIN = "mob5824.soundtrail.app.action.QUICK_PIN"
        const val ACTION_PLAY_TASTE = "mob5824.soundtrail.app.action.PLAY_TASTE"
        private const val ACTION_TOGGLE = "mob5824.soundtrail.app.widget.ACTION_TOGGLE"
        private const val ACTION_NEXT = "mob5824.soundtrail.app.widget.ACTION_NEXT"

        /** Refreshes every placed Soundtrail home-screen widget with the latest playback state. */
        internal fun refresh(context: Context, nowPlaying: NowPlaying?) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(
                ComponentName(appContext, SoundtrailWidgetProvider::class.java)
            )
            if (ids.isEmpty()) return
            updateWidgets(appContext, manager, ids, nowPlaying)
        }

        private fun updateWidgets(
            context: Context,
            manager: AppWidgetManager,
            widgetIds: IntArray,
            nowPlaying: NowPlaying?
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_soundtrail)

            val title = nowPlaying?.title?.takeIf { it.isNotBlank() } ?: "Soundtrail"
            val subtitle = when {
                nowPlaying == null -> "Tap Pin to save a spot here"
                nowPlaying.error != null -> nowPlaying.error
                nowPlaying.buffering -> "Buffering…"
                nowPlaying.artist.isNotBlank() -> nowPlaying.artist
                nowPlaying.playing -> "Playing"
                else -> "Paused"
            }
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_subtitle, subtitle)
            views.setImageViewResource(
                R.id.widget_play_pause,
                if (nowPlaying?.playing == true) R.drawable.ic_media_pause else R.drawable.ic_media_play
            )

            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

            // Tapping the track text opens Soundtrail normally.
            val openIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            views.setOnClickPendingIntent(
                R.id.widget_track_area,
                PendingIntent.getActivity(context, 1001, openIntent, flags)
            )

            // Play / Pause broadcast
            val toggleIntent = Intent(context, SoundtrailWidgetProvider::class.java).apply {
                action = ACTION_TOGGLE
            }
            views.setOnClickPendingIntent(
                R.id.widget_play_pause,
                PendingIntent.getBroadcast(context, 1002, toggleIntent, flags)
            )

            // Next track broadcast
            val nextIntent = Intent(context, SoundtrailWidgetProvider::class.java).apply {
                action = ACTION_NEXT
            }
            views.setOnClickPendingIntent(
                R.id.widget_next,
                PendingIntent.getBroadcast(context, 1003, nextIntent, flags)
            )

            // 1-tap Play My Taste shortcut
            val tasteIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_PLAY_TASTE
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            views.setOnClickPendingIntent(
                R.id.widget_play_taste,
                PendingIntent.getActivity(context, 1005, tasteIntent, flags)
            )

            // 1-tap Pin Here shortcut
            val pinIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_QUICK_PIN
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            views.setOnClickPendingIntent(
                R.id.widget_pin_here,
                PendingIntent.getActivity(context, 1004, pinIntent, flags)
            )

            for (id in widgetIds) {
                manager.updateAppWidget(id, views)
            }
        }
    }
}
