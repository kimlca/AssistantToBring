package io.github.kimlca.assistanttobring.health

import io.github.kimlca.assistanttobring.sync.Failure
import io.github.kimlca.assistanttobring.sync.TransferJournal
import java.time.Clock

/** Shows and removes the system notifications. */
interface AlertNotifier {
    fun show(alert: Alert)
    fun cancel(service: Service)
}

/**
 * Checks every connection once and turns the result into notifications
 * (see [ConnectionAlerts] for when). Runs in the background every few hours
 * and from "Check now". Nothing is transferred or changed in a source.
 *
 * [checks] read a service afresh; they return [Health.NotSetUp] when there is
 * nothing to check and may throw, which counts as broken.
 */
class ConnectionCheck(
    private val checks: Map<Service, () -> Health>,
    private val alerts: ConnectionAlerts,
    private val notifier: AlertNotifier,
    private val clock: Clock = Clock.systemUTC(),
) {

    @Synchronized
    fun run(): Map<Service, Health> {
        val results = checks.mapValues { (_, check) ->
            try {
                check()
            } catch (e: Exception) {
                Health.Broken(Failure.of(e))
            }
        }
        alerts.checked(results, clock.instant()).forEach(::apply)
        return results
    }

    /** The connection worked in the app: remove its alert and notification. */
    fun working(service: Service, health: Health = Health.Ok) = apply(alerts.working(service, health))

    /**
     * Whatever worked in a transfer run cannot be broken: clear its alert.
     * Failures are not posted from here (the app shows them; the regular check reports them).
     */
    fun afterTransfer(run: TransferJournal.Run) {
        val read = run.sources.filter { it.failure == null && !it.skipped }
        read.forEach { result -> Service.of(result.source)?.let { working(it) } }
        // Bring! is only contacted when at least one source was read and there was something to do.
        if (read.isNotEmpty() && run.bringContacted && run.bringFailure == null) working(Service.BRING)
    }

    /** Last check and open alerts, for the app. */
    fun state(): ConnectionAlerts.State = alerts.load()

    private fun apply(action: ConnectionAlerts.Action) {
        when (action) {
            is ConnectionAlerts.Action.Notify -> notifier.show(action.alert)
            is ConnectionAlerts.Action.Cancel -> notifier.cancel(action.service)
            ConnectionAlerts.Action.Nothing -> Unit
        }
    }
}
