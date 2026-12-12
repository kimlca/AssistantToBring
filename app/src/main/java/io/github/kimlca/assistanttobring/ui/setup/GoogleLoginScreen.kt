package io.github.kimlca.assistanttobring.ui.setup

import android.webkit.CookieManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.keep.auth.EmbeddedLogin
import io.github.kimlca.assistanttobring.ui.common.WebLoginScreen
import io.github.kimlca.assistanttobring.ui.common.clearWebSession

/**
 * Google's EmbeddedSetup page. Once Google sets the `oauth_token` cookie,
 * [onToken] gets it, plus the account's e-mail address if the page shows it.
 */
@Composable
fun GoogleLoginScreen(
    onToken: (email: String?, token: String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    WebLoginScreen(
        title = stringResource(R.string.login_title),
        startUrl = EmbeddedLogin.URL,
        isAllowedHost = EmbeddedLogin::isGoogleLoginHost,
        inspect = { view, _ ->
            val token = EmbeddedLogin.oauthToken(CookieManager.getInstance().getCookie(EmbeddedLogin.COOKIE_URL))
            if (token != null) {
                view.evaluateJavascript(EmbeddedLogin.EMAIL_SCRIPT) { result ->
                    clearWebSession()
                    onToken(EmbeddedLogin.emailFromScript(result), token)
                }
            }
            token != null
        },
        onCancel = onCancel,
        modifier = modifier,
    )
}
