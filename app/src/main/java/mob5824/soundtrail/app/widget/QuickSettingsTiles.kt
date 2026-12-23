package mob5824.soundtrail.app.widget

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import mob5824.soundtrail.app.MainActivity

/**
 * Quick Settings tile: 1-tap "Pin Song Here" from the notification shade.
 * Opens [MainActivity] with [SoundtrailWidgetProvider.ACTION_QUICK_PIN] so the current track and
 * GPS fix are ready to save immediately.
 */
class PinHereTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "Pin Song Here"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = "Soundtrail"
            }
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        launchQuickAction(this, SoundtrailWidgetProvider.ACTION_QUICK_PIN, requestCode = 2001)
    }
}

/**
 * Quick Settings tile: 1-tap "Play My Taste" from the notification shade.
 * Opens [MainActivity] with [SoundtrailWidgetProvider.ACTION_PLAY_TASTE] to start playing music
 * matched to the listener's Taste Quiz right away.
 */
class PlayMyTasteTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "Play My Taste"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = "Soundtrail"
            }
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        launchQuickAction(this, SoundtrailWidgetProvider.ACTION_PLAY_TASTE, requestCode = 2002)
    }
}

private fun launchQuickAction(service: TileService, actionName: String, requestCode: Int) {
    val intent = Intent(service, MainActivity::class.java).apply {
        action = actionName
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val pending = PendingIntent.getActivity(
            service,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching { service.startActivityAndCollapse(pending) }
    } else {
        @Suppress("DEPRECATION")
        runCatching { service.startActivityAndCollapse(intent) }
    }
}
