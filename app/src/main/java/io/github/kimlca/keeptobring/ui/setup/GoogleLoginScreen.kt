package io.github.kimlca.keeptobring.ui.setup

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.kimlca.keeptobring.R
import io.github.kimlca.keeptobring.keep.auth.EmbeddedLogin

/**
 * Google's own login page inside the app. When Google sets the `oauth_token`
 * cookie, [onToken] gets it (plus the account's e-mail address if the page
 * shows it), and all WebView cookies and storage are wiped so no Google session
 * stays behind in the app.
 */
@SuppressLint("SetJavaScriptEnabled") // Google's login page needs JavaScript; no JS bridge is exposed.
@Composable
fun GoogleLoginScreen(
    onToken: (email: String?, token: String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var loading by remember { mutableStateOf(true) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    BackHandler {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else onCancel()
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.login_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
            TextButton(onClick = onCancel) { Text(stringResource(R.string.login_cancel)) }
        }
        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { context ->
                clearSession()
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = LoginClient(
                        onLoading = { loading = it },
                        onToken = { email, token ->
                            clearSession()
                            onToken(email, token)
                        },
                    )
                    loadUrl(EmbeddedLogin.URL)
                    webView = this
                }
            },
            onRelease = { view ->
                view.stopLoading()
                view.destroy()
                clearSession()
            },
        )
    }
}

private class LoginClient(
    private val onLoading: (Boolean) -> Unit,
    private val onToken: (String?, String) -> Unit,
) : WebViewClient() {
    private var done = false

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url
        if (url.scheme == "https" && EmbeddedLogin.isGoogleLoginHost(url.host)) return false
        // Help or privacy links etc.: hand them to the real browser instead.
        if (url.scheme == "https" || url.scheme == "http") {
            runCatching { view.context.startActivity(Intent(Intent.ACTION_VIEW, url)) }
        }
        return true
    }

    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
        onLoading(true)
        check(view)
    }

    override fun onPageFinished(view: WebView, url: String?) {
        onLoading(false)
        check(view)
    }

    private fun check(view: WebView) {
        if (done) return
        val token = EmbeddedLogin.oauthToken(CookieManager.getInstance().getCookie(EmbeddedLogin.COOKIE_URL)) ?: return
        done = true
        view.evaluateJavascript(EmbeddedLogin.EMAIL_SCRIPT) { result ->
            onToken(EmbeddedLogin.emailFromScript(result), token)
        }
    }
}

private fun clearSession() {
    CookieManager.getInstance().removeAllCookies(null)
    CookieManager.getInstance().flush()
    WebStorage.getInstance().deleteAllData()
}
