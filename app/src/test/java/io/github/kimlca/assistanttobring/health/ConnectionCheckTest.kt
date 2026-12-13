package io.github.kimlca.assistanttobring.health

import io.github.kimlca.assistanttobring.bring.auth.BringAuthException
import io.github.kimlca.assistanttobring.sync.Failure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class ConnectionCheckTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val start = Instant.parse("2026-12-13T08:00:00Z")
    private var now = start
    private val clock = object : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant() = now
    }

    private class FakeNotifier : AlertNotifier {
        val shown = mutableListOf<Alert>()
        val cancelled = mutableListOf<Service>()
        override fun show(alert: Alert) {
            shown += alert
        }
        override fun cancel(service: Service) {
            cancelled += service
        }
    }

    private val results = mutableMapOf<Service, () -> Health>(
        Service.KEEP to { Health.Ok },
        Service.ALEXA to { Health.NotSetUp },
        Service.BRING to { Health.Ok },
    )
    private val notifier = FakeNotifier()
    private fun alertsFile() = tmp.root.resolve("connection_alerts.json")
    private fun check() = ConnectionCheck(
        checks = Service.entries.associateWith { service -> { results.getValue(service)() } },
        alerts = ConnectionAlerts(alertsFile()),
        notifier = notifier,
        clock = clock,
    )

    private fun later(hours: Long) {
        now = now.plus(Duration.ofHours(hours))
    }

    @Test
    fun `all working shows nothing and records the check`() {
        val check = check()
        check.run()
        assertTrue(notifier.shown.isEmpty())
        val state = check.state()
        assertEquals(start, state.lastCheck)
        assertEquals(Health.NotSetUp, state.lastResults[Service.ALEXA])
        assertTrue(state.alerts.isEmpty())
    }

    @Test
    fun `expired sign-in notifies at once and again after a day`() {
        results[Service.BRING] = { throw BringAuthException.RefreshRefused() }
        val check = check()
        check.run()
        assertEquals(1, notifier.shown.size)
        assertEquals(Service.BRING, notifier.shown[0].service)
        assertTrue(notifier.shown[0].signIn)

        later(6); check.run()
        later(6); check.run()
        later(6); check.run()
        assertEquals("not again within a day", 1, notifier.shown.size)

        later(6); check.run() // 24 h after the first
        assertEquals(2, notifier.shown.size)
        assertEquals("since stays the first time", start, notifier.shown[1].since)
    }

    @Test
    fun `other problems notify only from the second check`() {
        results[Service.KEEP] = { throw IOException("offline") }
        val check = check()
        check.run()
        assertTrue(notifier.shown.isEmpty())
        assertEquals(Failure.Kind.NETWORK, (check.state().lastResults[Service.KEEP] as Health.Broken).failure.kind)

        later(6); check.run()
        assertEquals(1, notifier.shown.size)
        assertEquals(Failure.Kind.NETWORK, notifier.shown[0].failure.kind)
        assertEquals(start, notifier.shown[0].since)
    }

    @Test
    fun `a problem that passes by itself never notifies`() {
        results[Service.KEEP] = { throw IOException("offline") }
        val check = check()
        check.run()
        results[Service.KEEP] = { Health.Ok }
        later(6); check.run()
        results[Service.KEEP] = { throw IOException("offline") }
        later(6); check.run()
        assertTrue("the clock starts again", notifier.shown.isEmpty())
    }

    @Test
    fun `working again removes the notification`() {
        results[Service.ALEXA] = { Health.Broken(Failure(Failure.Kind.SIGN_IN)) }
        val check = check()
        check.run()
        assertEquals(1, notifier.shown.size)
        results[Service.ALEXA] = { Health.Ok }
        later(6); check.run()
        assertTrue(Service.ALEXA in notifier.cancelled)
        assertNull(check.state().alerts[Service.ALEXA])
    }

    @Test
    fun `network problem turning into a sign-in problem notifies at once`() {
        results[Service.KEEP] = { throw IOException("offline") }
        val check = check()
        check.run()
        later(6); check.run()
        assertEquals(1, notifier.shown.size)
        results[Service.KEEP] = { Health.Broken(Failure(Failure.Kind.SIGN_IN)) }
        later(1); check.run()
        assertEquals(2, notifier.shown.size)
        assertTrue(notifier.shown[1].signIn)
    }

    @Test
    fun `fixed in the app clears the alert without waiting for the next check`() {
        results[Service.BRING] = { Health.Broken(Failure(Failure.Kind.SIGN_IN)) }
        val check = check()
        check.run()
        notifier.cancelled.clear()
        check.working(Service.BRING)
        assertEquals(listOf(Service.BRING), notifier.cancelled)
        assertNull(check.state().alerts[Service.BRING])
        assertEquals(Health.Ok, check.state().lastResults[Service.BRING])

        // A new problem later starts from scratch.
        later(1); check.run()
        assertEquals(2, notifier.shown.size)
    }

    @Test
    fun `signed out counts as not set up`() {
        results[Service.KEEP] = { Health.Broken(Failure(Failure.Kind.SIGN_IN)) }
        val check = check()
        check.run()
        check.working(Service.KEEP, Health.NotSetUp)
        assertEquals(Health.NotSetUp, check.state().lastResults[Service.KEEP])
    }

    @Test
    fun `state survives a restart and a broken file is ignored`() {
        results[Service.KEEP] = { throw IOException("offline") }
        check().run()
        later(6)
        check().run() // fresh objects, same file
        assertEquals(1, notifier.shown.size)

        alertsFile().writeText("{not json")
        assertEquals(ConnectionAlerts.State(), ConnectionAlerts(alertsFile()).load())
    }

    @Test
    fun `stored state never holds more than kind and detail`() {
        results[Service.BRING] = { throw IllegalArgumentException("token=abc") }
        check().run()
        val text = alertsFile().readText()
        assertTrue(text.contains("IllegalArgumentException"))
        assertTrue(!text.contains("token=abc"))
    }

    @Test
    fun `decide waits exactly the persist time`() {
        val broken = Health.Broken(Failure(Failure.Kind.HTTP, "503"))
        val (first, a1) = ConnectionAlerts.decide(null, Service.KEEP, broken, start)
        assertEquals(ConnectionAlerts.Action.Nothing, a1)
        val (_, early) = ConnectionAlerts.decide(first, Service.KEEP, broken, start.plus(ConnectionAlerts.PERSIST).minusSeconds(1))
        assertEquals(ConnectionAlerts.Action.Nothing, early)
        val (_, due) = ConnectionAlerts.decide(first, Service.KEEP, broken, start.plus(ConnectionAlerts.PERSIST))
        assertTrue(due is ConnectionAlerts.Action.Notify)
    }
}
