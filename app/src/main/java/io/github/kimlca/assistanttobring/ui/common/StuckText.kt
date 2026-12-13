package io.github.kimlca.assistanttobring.ui.common

import android.content.res.Resources
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.health.Service
import io.github.kimlca.assistanttobring.sync.Transfer

/** E.g. "Google Keep: 1 item not confirmed by Bring!, 2 not checked off or deleted". */
fun stuckLine(res: Resources, source: String, stuck: Transfer.Stuck): String {
    val parts = buildList {
        if (stuck.unconfirmed > 0) add(res.getQuantityString(R.plurals.stuck_unconfirmed, stuck.unconfirmed, stuck.unconfirmed))
        if (stuck.notCleared > 0) add(res.getQuantityString(R.plurals.stuck_not_cleared, stuck.notCleared, stuck.notCleared))
    }
    val name = Service.of(source)?.let { serviceName(res, it) } ?: source
    return res.getString(R.string.stuck_line, name, parts.joinToString(", "))
}
