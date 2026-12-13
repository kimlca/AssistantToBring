package io.github.kimlca.assistanttobring.health

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.kimlca.assistanttobring.MainActivity
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.ui.common.failureText
import io.github.kimlca.assistanttobring.ui.common.serviceName
import io.github.kimlca.assistanttobring.sync.Transfer
import io.github.kimlca.assistanttobring.ui.common.stuckLine
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Android system notifications, one per service, so a problem replaces its own
 * earlier notification. Texts name the service and the kind of problem only.
 */
class SystemAlertNotifier(context: Context) : AlertNotifier, WatchNotifier {

    private val context = context.applicationContext
    private val manager = NotificationManagerCompat.from(this.context)

    /** True if the app may show notifications (permission granted and not switched off). */
    fun enabled(): Boolean = manager.areNotificationsEnabled() && permitted()

    override fun show(alert: Alert) {
        val res = context.resources
        val name = serviceName(res, alert.service)
        val (title, text) = if (alert.signIn) {
            res.getString(R.string.notify_sign_in_title, name) to res.getString(R.string.notify_sign_in_text, name)
        } else {
            res.getString(R.string.notify_broken_title, name) to
                res.getString(R.string.notify_broken_text, TIME.format(alert.since), failureText(res, alert.failure))
        }
        post(ID_BASE + alert.service.ordinal, title, text)
    }

    /** A new version is available; tapping opens the app on its settings. */
    fun showUpdate(version: String) {
        val res = context.resources
        post(
            ID_UPDATE,
            res.getString(R.string.notify_update_title, version),
            res.getString(R.string.notify_update_text),
            channel = Channel.UPDATES,
            open = MainActivity.OPEN_SETTINGS,
        )
    }

    override fun cancel(service: Service) = manager.cancel(ID_BASE + service.ordinal)

    override fun showStalled(since: Instant) {
        val res = context.resources
        post(
            ID_STALLED,
            res.getString(R.string.notify_stalled_title),
            res.getString(R.string.notify_stalled_text, TIME.format(since)),
            open = MainActivity.OPEN_SETTINGS,
        )
    }

    override fun cancelStalled() = manager.cancel(ID_STALLED)

    override fun showStuck(stuck: Map<String, Transfer.Stuck>) {
        val res = context.resources
        val lines = stuck.map { (source, s) -> stuckLine(res, source, s) }
        post(
            ID_STUCK,
            res.getString(R.string.notify_stuck_title),
            (lines + res.getString(R.string.notify_stuck_text)).joinToString("\n"),
        )
    }

    override fun cancelStuck() = manager.cancel(ID_STUCK)

    /** Shows a sample, so the user can see that notifications arrive. */
    fun showTest() {
        val res = context.resources
        post(ID_TEST, res.getString(R.string.notify_test_title), res.getString(R.string.notify_test_text))
    }

    private enum class Channel(val id: String, val nameRes: Int, val descriptionRes: Int) {
        CONNECTIONS("connections", R.string.notify_channel_name, R.string.notify_channel_description),
        UPDATES("updates", R.string.notify_update_channel_name, R.string.notify_update_channel_description),
    }

    private fun post(id: Int, title: String, text: String, channel: Channel = Channel.CONNECTIONS, open: String? = null) {
        ensureChannel(channel)
        if (!permitted()) return
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (open != null) intent.putExtra(MainActivity.EXTRA_OPEN, open)
        val openApp = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, channel.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(if (channel == Channel.UPDATES) NotificationCompat.CATEGORY_RECOMMENDATION else NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(id, notification)
        } catch (_: SecurityException) {
            // Permission withdrawn between the check and the call: nothing to show.
        }
    }

    private fun permitted(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannel(channel: Channel) {
        val res = context.resources
        val android = NotificationChannel(channel.id, res.getString(channel.nameRes), NotificationManager.IMPORTANCE_DEFAULT)
        android.description = res.getString(channel.descriptionRes)
        // Creating an existing channel only updates its name and description.
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(android)
    }

    private companion object {
        const val ID_BASE = 100
        const val ID_UPDATE = 98
        const val ID_TEST = 99
        const val ID_STALLED = 96
        const val ID_STUCK = 97
        val TIME: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault())
    }
}
