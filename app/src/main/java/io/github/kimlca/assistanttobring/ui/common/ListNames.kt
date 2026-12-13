package io.github.kimlca.assistanttobring.ui.common

import android.content.res.Resources
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.alexa.AlexaInbox
import io.github.kimlca.assistanttobring.alexa.AlexaNodes
import io.github.kimlca.assistanttobring.bring.BringSetup
import io.github.kimlca.assistanttobring.keep.KeepInbox

/** How a list is shown: its name, or a fallback for lists without one. */
fun listName(res: Resources, list: KeepInbox.ListSummary): String =
    list.title.ifEmpty { res.getString(R.string.inbox_untitled) }

fun listName(res: Resources, list: BringSetup.ListSummary): String =
    list.name.ifEmpty { res.getString(R.string.inbox_untitled) }

fun listName(res: Resources, list: AlexaInbox.ListSummary): String = list.name.ifEmpty {
    when {
        AlexaNodes.isShopping(list.type) -> res.getString(R.string.alexa_shopping_list)
        list.type == AlexaNodes.TO_DO -> res.getString(R.string.alexa_todo_list)
        // An unknown built-in type: show it as alexa-remote does (`listName || listType`).
        else -> list.type?.trim()?.ifEmpty { null } ?: res.getString(R.string.inbox_untitled)
    }
}
