package io.github.kimlca.assistanttobring.health

import io.github.kimlca.assistanttobring.sync.Transfer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class TransferWatchTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val events = mutableListOf<String>()
    private val notifier = object : WatchNotifier {
        override fun showStalled(since: Instant) { events += "stalled $since" }
        override fun cancelStalled() { events += "cancel stalled" }
        override fun showStuck(stuck: Map<String, Transfer.Stuck>) { events += "stuck ${stuck.keys}" }
        override fun cancelStuck() { events += "cancel stuck" }
    }
    private val start = Instant.parse("2026-12-13T10:00:00Z")
    private var now = start
    private val clock = object : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
        override fun instant() = now
    }
    private val watch by lazy { TransferWatch(File(tmp.root, "watch.json"), notifier, clock) }

    private fun status(lastAutomatic: Instant? = null, stuck: Map<String, Transfer.Stuck> = emptyMap()) =
        Transfer.Status(runs = emptyList(), waiting = emptyMap(), lastAutomatic = lastAutomatic, stuck = stuck)

    private fun at(hours: Long) {
        now = start.plus(Duration.ofHours(hours))
    }

    @Test
    fun `runs coming regularly cause nothing`() {
        at(3)
        watch.check(true, start, status(lastAutomatic = start.plus(Duration.ofHours(2))))
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `no automatic run for four hours notifies once, daily, and is removed when runs resume`() {
        at(5)
        watch.check(true, start, status(lastAutomatic = start.plus(Duration.ofMinutes(30))))
        assertEquals(listOf("stalled ${start.plus(Duration.ofMinutes(30))}"), events)

        at(11)
        watch.check(true, start, status(lastAutomatic = start.plus(Duration.ofMinutes(30))))
        assertEquals(1, events.size)

        at(29)
        watch.check(true, start, status(lastAutomatic = start.plus(Duration.ofMinutes(30))))
        assertEquals(2, events.size)

        at(30)
        watch.check(true, start, status(lastAutomatic = now.minusSeconds(60)))
        assertEquals("cancel stalled", events.last())
    }

    @Test
    fun `switching on counts as the start, and switching off removes the alert`() {
        at(3)
        watch.check(true, start, status())
        assertEquals(emptyList<String>(), events)
        at(4)
        watch.check(true, start, status())
        assertEquals(listOf("stalled $start"), events)
        watch.check(false, null, status())
        assertEquals("cancel stalled", events.last())
    }

    @Test
    fun `without any reference time the first check starts the clock`() {
        watch.check(true, null, status())
        at(4)
        watch.check(true, null, status())
        assertEquals(listOf("stalled $start"), events)
    }

    @Test
    fun `stuck items notify once a day until they are gone`() {
        val stuck = mapOf("keep" to Transfer.Stuck(1, 0))
        watch.check(false, null, status(stuck = stuck))
        at(6)
        watch.check(false, null, status(stuck = stuck))
        assertEquals(listOf("stuck [keep]"), events)
        at(23)
        watch.check(false, null, status(stuck = stuck))
        assertEquals(2, events.size)
        watch.check(false, null, status())
        assertEquals("cancel stuck", events.last())
        watch.check(false, null, status())
        assertEquals(3, events.size)
    }
}
