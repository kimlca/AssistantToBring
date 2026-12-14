package io.github.kimlca.assistanttobring.health

import io.github.kimlca.assistanttobring.sync.Failure
import io.github.kimlca.assistanttobring.sync.Transfer
import io.github.kimlca.assistanttobring.sync.TransferJournal
import io.github.kimlca.assistanttobring.sync.TransferSettings
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * A plain-text report to paste into a chat or an issue when something does
 * not work. Built only from states, counts, times and error kinds: never
 * tokens, e-mail addresses, list names or item texts (it gets none of them).
 */
object DiagnosticReport {

    /** One connection: account state and whether a list is chosen; no names. */
    data class Account(val state: String, val list: String? = null)

    data class Input(
        val now: Instant,
        val zone: ZoneId,
        val appVersion: String,
        val appVersionCode: Long,
        val androidRelease: String,
        val sdk: Int,
        val device: String,
        val language: String,
        val background: BackgroundHealth.Status,
        val notifications: Boolean,
        val accounts: Map<Service, Account>,
        val settings: TransferSettings.Values,
        val status: Transfer.Status,
        val alerts: ConnectionAlerts.State,
        val includePrereleases: Boolean?,
        val lastUpdateCheck: Instant?,
    )

    fun build(input: Input): String {
        val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(input.zone)
        fun t(instant: Instant?) = instant?.let(time::format) ?: "never"
        val status = input.status
        return buildString {
            appendLine("AssistantToBring diagnostic report")
            appendLine("Created: ${t(input.now)} (${input.zone.id})")
            appendLine("App: ${input.appVersion} (${input.appVersionCode})")
            appendLine("Android: ${input.androidRelease} (API ${input.sdk}), ${input.device}, language ${input.language}")
            val pause = when (input.background.pauseExempt) {
                true -> "off"
                false -> "ON"
                null -> "n/a"
            }
            appendLine(
                "Background: battery=${if (input.background.batteryUnrestricted) "unrestricted" else "RESTRICTED"}, " +
                    "pauseIfUnused=$pause, notifications=${if (input.notifications) "on" else "OFF"}",
            )
            appendLine()
            appendLine("Connections:")
            Service.entries.forEach { service ->
                val account = input.accounts[service]
                val alert = input.alerts.alerts[service]
                val last = input.alerts.lastResults[service]?.let(::health)
                append("- ${service.key}: ${account?.state ?: "?"}")
                account?.list?.let { append(", list $it") }
                last?.let { append(", last check $it") }
                alert?.let { append(", ALERT ${failure(it.failure)} since ${t(it.since)}") }
                appendLine()
            }
            appendLine("Last connection check: ${t(input.alerts.lastCheck)}")
            appendLine()
            val automatic = when {
                !input.settings.automatic -> "off"
                input.settings.automaticSince == null -> "on"
                else -> "on since ${t(input.settings.automaticSince)}"
            }
            appendLine("Transfer: clear=${input.settings.clearMode}, automatic=$automatic")
            appendLine("Last automatic run: ${t(status.lastAutomatic)}")
            if (status.journal.isEmpty()) appendLine("Journal: empty")
            status.journal.forEach { (source, counts) ->
                appendLine("Journal $source: " + counts.entries.sortedBy { it.key }.joinToString(", ") { "${it.key}=${it.value}" })
            }
            status.waiting.forEach { (source, count) -> appendLine("Waiting $source: $count") }
            if (status.stuck.isEmpty()) appendLine("Stuck: none")
            status.stuck.forEach { (source, s) -> appendLine("STUCK $source: unconfirmed=${s.unconfirmed}, notCleared=${s.notCleared}") }
            appendLine()
            appendLine("Updates: prereleases=${input.includePrereleases ?: "?"}, last check ${t(input.lastUpdateCheck)}")
            appendLine()
            appendLine("Last runs (newest first, quiet automatic runs not listed):")
            if (status.runs.isEmpty()) appendLine("none")
            status.runs.forEach { appendLine(run(it, t(it.at))) }
        }.trimEnd()
    }

    private fun run(run: TransferJournal.Run, at: String): String {
        val parts = run.sources.map { r ->
            val counts = listOf(
                "sent" to r.sent, "alreadyOnList" to r.alreadyOnList, "earlier" to r.earlier, "unconfirmed" to r.unconfirmed,
                "cleared" to r.cleared, "notCleared" to r.notCleared, "kept" to r.keptInSource,
            ).filter { it.second > 0 }.joinToString(" ") { "${it.first}=${it.second}" }
            buildString {
                append("${r.source}: ")
                when {
                    r.skipped -> append("skipped")
                    r.failure != null -> append("FAILED ${failure(r.failure)}")
                    counts.isEmpty() -> append("nothing")
                    else -> append(counts)
                }
                r.clearFailure?.let { append(" CLEAR FAILED ${failure(it)}") }
            }
        }
        val bring = when {
            run.bringFailure != null -> "bring: FAILED ${failure(run.bringFailure)}"
            !run.bringContacted -> "bring: not needed"
            else -> "bring: ok"
        }
        val kind = if (run.automatic) "auto" else "manual"
        val mode = run.clearMode?.let { " clear=$it" }.orEmpty()
        return "- $at $kind$mode | " + (parts + bring).joinToString(" | ")
    }

    private fun health(h: Health) = when (h) {
        Health.Ok -> "ok"
        Health.NotSetUp -> "not set up"
        is Health.Broken -> "FAILED ${failure(h.failure)}"
    }

    /** Kind and detail; [Failure.detail] is never a secret. */
    private fun failure(f: Failure) = f.kind.name + (f.detail?.let { " ($it)" } ?: "")
}
