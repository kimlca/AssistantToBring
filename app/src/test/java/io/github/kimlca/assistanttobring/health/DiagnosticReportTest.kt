package io.github.kimlca.assistanttobring.health

import io.github.kimlca.assistanttobring.sync.ClearMode
import io.github.kimlca.assistanttobring.sync.Failure
import io.github.kimlca.assistanttobring.sync.Transfer
import io.github.kimlca.assistanttobring.sync.TransferJournal
import io.github.kimlca.assistanttobring.sync.TransferSettings
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class DiagnosticReportTest {

    private val now = Instant.parse("2026-12-13T10:00:00Z")

    private fun report(): String {
        val run = TransferJournal.Run(
            at = now.minusSeconds(900),
            sources = listOf(
                TransferJournal.SourceResult("keep", sent = 2, cleared = 1, notCleared = 1),
                TransferJournal.SourceResult("alexa", failure = Failure(Failure.Kind.SIGN_IN)),
            ),
            bringFailure = null,
            clearMode = ClearMode.CHECK,
            automatic = true,
        )
        return DiagnosticReport.build(
            DiagnosticReport.Input(
                now = now,
                zone = ZoneId.of("Europe/Berlin"),
                appVersion = "0.4.1",
                appVersionCode = 6,
                androidRelease = "15",
                sdk = 35,
                device = "maker model",
                language = "de-DE",
                background = BackgroundHealth.Status(batteryUnrestricted = false, pauseExempt = true),
                notifications = true,
                accounts = mapOf(
                    Service.KEEP to DiagnosticReport.Account("signed in", "chosen"),
                    Service.ALEXA to DiagnosticReport.Account("NEEDS SIGN-IN"),
                    Service.BRING to DiagnosticReport.Account("signed in", "chosen"),
                ),
                settings = TransferSettings.Values(ClearMode.CHECK, automatic = true, automaticSince = now.minusSeconds(7200)),
                status = Transfer.Status(
                    runs = listOf(run),
                    waiting = mapOf("keep" to 0),
                    lastAutomatic = now.minusSeconds(900),
                    stuck = mapOf("keep" to Transfer.Stuck(0, 1)),
                    journal = mapOf("keep" to mapOf(TransferJournal.Entry.State.IN_BRING to 1)),
                ),
                alerts = ConnectionAlerts.State(
                    alerts = mapOf(Service.ALEXA to Alert(Service.ALEXA, Failure(Failure.Kind.SIGN_IN), now.minusSeconds(3600))),
                    lastCheck = now.minusSeconds(3600),
                    lastResults = mapOf(Service.KEEP to Health.Ok, Service.ALEXA to Health.Broken(Failure(Failure.Kind.SIGN_IN))),
                ),
                includePrereleases = true,
                lastUpdateCheck = null,
            ),
        )
    }

    @Test
    fun `report names versions, settings, states and runs`() {
        val text = report()
        listOf(
            "App: 0.4.1 (6)",
            "Android: 15 (API 35), maker model, language de-DE",
            "battery=RESTRICTED, pauseIfUnused=off, notifications=on",
            "- keep: signed in, list chosen, last check ok",
            "- alexa: NEEDS SIGN-IN, last check FAILED SIGN_IN, ALERT SIGN_IN since 2026-12-13 10:00",
            "automatic=on since 2026-12-13 09:00",
            "Last automatic run: 2026-12-13 10:45",
            "Journal keep: IN_BRING=1",
            "STUCK keep: unconfirmed=0, notCleared=1",
            "Updates: prereleases=true, last check never",
            "- 2026-12-13 10:45 auto clear=CHECK | keep: sent=2 cleared=1 notCleared=1 | alexa: FAILED SIGN_IN | bring: ok",
        ).forEach { assertTrue("missing: $it\n$text", text.contains(it)) }
    }
}
