package io.github.kimlca.assistanttobring.ui.alexa

import android.webkit.CookieManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.alexa.auth.AmazonDevice
import io.github.kimlca.assistanttobring.alexa.auth.AmazonLogin
import io.github.kimlca.assistanttobring.alexa.auth.CookieJar
import io.github.kimlca.assistanttobring.ui.common.WebLoginScreen
import io.github.kimlca.assistanttobring.ui.common.clearWebSession

/**
 * Amazon's sign-in page as the Alexa app opens it. When Amazon redirects to
 * its landing page with an authorization code, the page is not loaded;
 * [onCode] gets the code and the amazon.com cookies of the login.
 */
@Composable
fun AmazonLoginScreen(
    url: String,
    device: AmazonDevice,
    onCode: (code: String, cookies: CookieJar) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val origin = "https://www.${AmazonLogin.BASE}"
    WebLoginScreen(
        title = stringResource(R.string.amazon_login_title),
        startUrl = url,
        isAllowedHost = AmazonLogin::isAmazonHost,
        prepareCookies = { cookies ->
            // The Alexa app brings these two cookies along; Amazon expects them.
            cookies.setCookie(origin, "frc=${device.frc}; Domain=.${AmazonLogin.BASE}; Path=/; Secure")
            cookies.setCookie(origin, "map-md=${device.mapMd}; Domain=.${AmazonLogin.BASE}; Path=/; Secure")
        },
        inspect = { _, pageUrl ->
            val code = AmazonLogin.authorizationCode(pageUrl)
            if (code != null) {
                val cookies = CookieJar.parse(CookieManager.getInstance().getCookie(origin))
                clearWebSession()
                onCode(code, cookies)
            }
            code != null
        },
        onCancel = onCancel,
        modifier = modifier,
    )
}
