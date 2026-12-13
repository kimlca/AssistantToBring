package io.github.kimlca.assistanttobring.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat
import io.github.kimlca.assistanttobring.AssistantToBringApp

/** Gets the package installer's answer for an update started by [UpdateManager.install]. Not exported. */
class UpdateInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val updates = (context.applicationContext as AssistantToBringApp).container.updates
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Android's own "Update this app?" dialog.
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (confirm == null) {
                    updates.reportInstall(UpdateManager.InstallResult.Failed(status, null))
                } else {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            PackageInstaller.STATUS_SUCCESS -> updates.reportInstall(UpdateManager.InstallResult.Installed)
            PackageInstaller.STATUS_FAILURE_ABORTED -> updates.reportInstall(UpdateManager.InstallResult.Cancelled)
            else -> updates.reportInstall(
                UpdateManager.InstallResult.Failed(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)),
            )
        }
    }
}
