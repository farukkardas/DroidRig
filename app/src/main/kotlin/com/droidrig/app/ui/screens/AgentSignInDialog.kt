package com.droidrig.app.ui.screens

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.doOnLayout
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import com.droidrig.app.antigravity.AgentSignIn
import com.droidrig.app.ui.i18n.LocalAppStrings
import com.droidrig.app.ui.state.MainIntent

/** Only the agent's local welcome page runs here. Google authentication always
 * runs in the system browser, with the agent handling its own loopback callback.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun AgentSignInDialog(
    page: AgentSignIn,
    openBrowser: (String) -> Unit,
    onIntent: (MainIntent) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current by rememberUpdatedState(page)
    val launch by rememberUpdatedState(openBrowser)
    fun launchExternal(url: String): Boolean = try {
        launch(url)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
    LaunchedEffect(page, lifecycle) {
        val url = page.authorization ?: return@LaunchedEffect
        lifecycle.withResumed {
            onIntent(MainIntent.AgentBrowserResult(page, launchExternal(url.toASCIIString())))
        }
    }
    val cancel = { onIntent(MainIntent.CancelOAuthSignIn) }
    Dialog(onDismissRequest = cancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface {
            Column(Modifier.fillMaxSize()) {
                TextButton(onClick = cancel, modifier = Modifier.align(Alignment.End)) {
                    Text(LocalAppStrings.current.cancel)
                }
                key(page.onboarding) {
                    AndroidView(
                        modifier = Modifier.weight(1f).fillMaxSize(),
                        factory = { context ->
                            WebView(context).apply {
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
                                settings.domStorageEnabled = true
                                settings.javaScriptEnabled = true
                                // The welcome page uses percentage heights. A wrap-content
                                // WebView can give it a zero-height viewport on Android.
                                layoutParams = android.view.ViewGroup.LayoutParams(
                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                settings.useWideViewPort = true
                                isFocusableInTouchMode = true
                                post { requestFocus() }
                                settings.loadWithOverviewMode = true
                                val failed = {
                                    onIntent(MainIntent.AgentBrowserResult(current, false))
                                }
                                val external: (String) -> Unit = { link ->
                                    val url = AgentSignIn.externalLink(link)
                                    if (isAttachedToWindow && (url == null || !launchExternal(url))) failed()
                                }
                                settings.setSupportMultipleWindows(true)
                                webChromeClient = WelcomeLinks(external)
                                webViewClient = WelcomeClient(page.onboarding.port, external, failed)
                                doOnLayout { loadUrl(page.onboarding.toASCIIString()) }
                            }
                        },
                        onRelease = { it.stopLoading(); it.destroy() },
                    )
                }
            }
        }
    }
}

/** Antigravity uses target="_blank" for Verify. Resolve the tapped anchor
 * without creating an embedded browser for Google's account pages. */
private class WelcomeLinks(private val external: (String) -> Unit) : WebChromeClient() {
    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
        if (!isUserGesture) return false
        val tapped = view.hitTestResult.extra
        val handler = Handler(Looper.getMainLooper()) { message ->
            if (view.isAttachedToWindow) external(message.data.getString("url") ?: tapped.orEmpty())
            true
        }
        view.requestFocusNodeHref(handler.obtainMessage())
        return false
    }
}

private class WelcomeClient(
    private val port: Int,
    private val external: (String) -> Unit,
    private val failed: () -> Unit,
) : WebViewClient() {
    private fun local(request: WebResourceRequest) = with(request.url) {
        scheme == "http" && encodedAuthority == "127.0.0.1:$port"
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (local(request)) return false
        if (request.isForMainFrame && request.hasGesture()) external(request.url.toString())
        return true
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
        if (local(request)) null else WebResourceResponse("text/plain", "UTF-8", null)

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) failed()
    }

    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, error: WebResourceResponse) {
        if (request.isForMainFrame) failed()
    }
}
