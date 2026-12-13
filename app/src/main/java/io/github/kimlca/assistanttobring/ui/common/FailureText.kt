package io.github.kimlca.assistanttobring.ui.common

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.health.Service
import io.github.kimlca.assistanttobring.sync.Failure

/** A short, localized reason; also used in notifications. */
fun failureText(res: Resources, f: Failure): String = when (f.kind) {
    Failure.Kind.NETWORK -> res.getString(R.string.failure_network)
    Failure.Kind.SIGN_IN -> res.getString(R.string.failure_sign_in)
    Failure.Kind.RATE_LIMITED -> res.getString(R.string.failure_rate_limited)
    Failure.Kind.HTTP -> res.getString(R.string.failure_http, f.detail.orEmpty())
    Failure.Kind.CHANGED -> res.getString(R.string.failure_changed, f.detail.orEmpty())
    Failure.Kind.NOT_READY -> res.getString(R.string.failure_not_ready)
    Failure.Kind.INTERNAL -> res.getString(R.string.error_internal, f.detail.orEmpty())
}

@Composable
fun failureText(f: Failure): String = failureText(LocalResources.current, f)

fun serviceName(res: Resources, service: Service): String = res.getString(
    when (service) {
        Service.KEEP -> R.string.keep_title
        Service.ALEXA -> R.string.alexa_title
        Service.BRING -> R.string.bring_title
    },
)
