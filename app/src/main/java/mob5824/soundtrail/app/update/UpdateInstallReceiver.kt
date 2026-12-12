package mob5824.soundtrail.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build

/**
 * Receives `PackageInstaller.Session` commit callbacks for verified Soundtrail self-updates.
 *
 * When Android requires user confirmation (`STATUS_PENDING_USER_ACTION`), launches the platform's
 * confirmation activity immediately; otherwise reports completion or failure back to
 * [AppUpdateManager] so the Settings UI reflects what happened.
 */
class UpdateInstallReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_INSTALL_STATUS = "mob5824.soundtrail.app.update.INSTALL_STATUS"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_INSTALL_STATUS) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = readConfirmIntent(intent)
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }.onFailure {
                        AppUpdateManager.reportInstallResult(
                            false,
                            "Open Soundtrail to confirm the verified update installation."
                        )
                    }
                } else {
                    AppUpdateManager.reportInstallResult(
                        false,
                        "Android requested confirmation for the update, but provided no prompt."
                    )
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                AppUpdateManager.reportInstallResult(true, "Soundtrail updated.")
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                AppUpdateManager.reportInstallResult(false, "Update installation was cancelled.")
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                AppUpdateManager.reportInstallResult(
                    false,
                    "Signing key conflict: the installed app was signed with a different certificate."
                )
            }
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                AppUpdateManager.reportInstallResult(
                    false,
                    "This update package is not compatible with this device."
                )
            }
            PackageInstaller.STATUS_FAILURE_STORAGE -> {
                AppUpdateManager.reportInstallResult(
                    false,
                    "Not enough free storage space to install the update."
                )
            }
            else -> {
                val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    ?.takeIf { it.isNotBlank() }
                AppUpdateManager.reportInstallResult(
                    false,
                    detail ?: "Android could not complete the update installation."
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun readConfirmIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
}
