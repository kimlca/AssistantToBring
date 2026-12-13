package io.github.kimlca.assistanttobring.health

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * Whether Android lets the background work run (automatic transfer, connection
 * check, update check) when the app has not been opened for a while, and the
 * links to the Android settings that change it. As in GalaxyTimerSync.
 */
object BackgroundHealth {

    data class Status(
        /** Battery set to "Unrestricted" (exempt from battery optimisation). */
        val batteryUnrestricted: Boolean,
        /** "Pause app activity if unused": true = exempt, false = may be paused, null = not on this Android. */
        val pauseExempt: Boolean?,
    ) {
        val ready get() = batteryUnrestricted && pauseExempt != false
    }

    fun status(context: Context) = Status(isBatteryUnrestricted(context), isExemptFromPausing(context))

    fun isBatteryUnrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) ?: true

    /**
     * Asks for "Unrestricted"; falls back to the list of apps and then to the app's info page.
     * The direct request is fine here: the app is not distributed through Google Play, and its
     * background runs are its purpose.
     */
    @SuppressLint("BatteryLife")
    fun requestBatteryUnrestricted(context: Context) {
        val uri = packageUri(context)
        start(
            context,
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, uri),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri),
        )
    }

    fun isExemptFromPausing(context: Context): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching { context.packageManager.isAutoRevokeWhitelisted }.getOrNull()
    }

    fun openPauseSettings(context: Context) {
        val uri = packageUri(context)
        start(
            context,
            *listOfNotNull(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Intent(Intent.ACTION_AUTO_REVOKE_PERMISSIONS, uri) else null,
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri),
            ).toTypedArray(),
        )
    }

    fun openAppDetails(context: Context) {
        start(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context)))
    }

    private fun packageUri(context: Context) = Uri.fromParts("package", context.packageName, null)

    private fun start(context: Context, vararg attempts: Intent) {
        attempts.firstOrNull { runCatching { context.startActivity(it) }.isSuccess }
    }
}
