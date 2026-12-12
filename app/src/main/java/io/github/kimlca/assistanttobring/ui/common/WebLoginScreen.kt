package io.github.kimlca.assistanttobring.ui.common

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
import io.github.kimlca.assistanttobring.R

/**
 * A provider's own login page inside the app. [inspect] sees every navigation
 * (before it loads, when it starts, when it finishes) and returns true once
 * the login result is in hand; the navigation that triggered it is not loaded.
 * Cookies and web storage are wiped before and after, so no session stays in
 * the app. JavaScript is on (login pages need it); there is no JS bridge.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginScreen(
    title: String,
    startUrl: String,
    isAllowedHost: (String?) -> Boolean,
    inspect: (view: WebView, url: String?) -> Boolean,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    prepareCookies: (CookieManager) -> Unit = {},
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
                title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
            TextButton(onClick = onCancel) { Text(stringResource(R.string.login_cancel)) }
        }
        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { context ->
                clearWebSession()
                val cookies = CookieManager.getInstance()
                cookies.setAcceptCookie(true)
                prepareCookies(cookies)
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    cookies.setAcceptThirdPartyCookies(this, true)
                    webViewClient = LoginClient(isAllowedHost, inspect) { loading = it }
                    loadUrl(startUrl)
                    webView = this
                }
            },
            onRelease = { view ->
                view.stopLoading()
                view.destroy()
                clearWebSession()
            },
        )
    }
}

private class LoginClient(
    private val isAllowedHost: (String?) -> Boolean,
    private val inspect: (WebView, String?) -> Boolean,
    private val onLoading: (Boolean) -> Unit,
) : WebViewClient() {
    private var done = false

    private fun check(view: WebView, url: String?): Boolean {
        if (!done && inspect(view, url)) done = true
        return done
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (check(view, request.url.toString())) return true
        val url = request.url
        if (url.scheme == "https" && isAllowedHost(url.host)) return false
        // Help or privacy links etc.: hand them to the real browser instead.
        if (url.scheme == "https" || url.scheme == "http") {
            runCatching { view.context.startActivity(Intent(Intent.ACTION_VIEW, url)) }
        }
        return true
    }

    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
        onLoading(true)
        if (check(view, url)) view.stopLoading()
    }

    override fun onPageFinished(view: WebView, url: String?) {
        onLoading(false)
        check(view, url)
    }
}

/** Removes all WebView cookies and web storage of the app. */
fun clearWebSession() {
    CookieManager.getInstance().removeAllCookies(null)
    CookieManager.getInstance().flush()
    WebStorage.getInstance().deleteAllData()
}
