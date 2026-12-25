package io.github.richardyusan.a7znext.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.logic.HelpScreen
import java.io.ByteArrayInputStream

private const val HELP_HOST = "https://help.a7znext/"

// WebView can draw outside of its area, so it needs clipToBounds()

/** Web pages without scripts, network and access to files */
@SuppressLint("SetJavaScriptEnabled")
private fun newWebView(context: Context, scripts: Boolean, load: (String) -> WebResourceResponse?, onPage: (WebView) -> Unit) = WebView(context).apply {
    settings.javaScriptEnabled = scripts
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.builtInZoomControls = true
    settings.displayZoomControls = false
    settings.useWideViewPort = true
    webViewClient = object : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            load(request.url.toString()) ?: WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (request.url.toString().startsWith(HELP_HOST)) return false
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, request.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return true
        }

        override fun onPageFinished(view: WebView, url: String?) = onPage(view)
        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = onPage(view)
    }
}

private fun hex(c: Color) = "#%06X".format(c.toArgb() and 0xFFFFFF)

@Composable
fun HelpUi(d: HelpScreen) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var canBack by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    val l = look
    BackHandler(canBack) { web?.goBack() }
    ScreenFrame(Lang[Ids.HELP] + if (title.isEmpty()) "" else " : $title", d::back) {
        val style = "body{background:${hex(l.window)};color:${hex(l.text)};font-size:16px;line-height:1.45;margin:0 16px 24px}a,a:visited{color:${hex(l.accent)}}" +
            "h1{font-size:22px}h2{font-size:19px}h3{font-size:17px}h1,h2,h3{color:${hex(l.text)};background:none}" +
            "table{border-collapse:collapse;display:block;overflow-x:auto;max-width:100%}td,th{border:1px solid ${hex(l.border)};padding:6px;background:none}" +
            "pre,code{white-space:pre-wrap;background:${hex(l.card)};border-radius:6px;color:${hex(l.text)}}pre{padding:8px}img{max-width:100%}"
        AndroidView({ context ->
            newWebView(context, false, { url ->
                val path = url.removePrefix(HELP_HOST).substringBefore('#').substringBefore('?')
                if (!url.startsWith(HELP_HOST) || ".." in path) null
                else if (path.endsWith("style.css")) WebResourceResponse("text/css", "utf-8", ByteArrayInputStream(style.toByteArray()))
                else runCatching {
                    val data = context.assets.open("Help/$path").use { it.readBytes() }
                    val body = if (path.endsWith(".htm")) data.decodeToString().replaceFirst(
                        Regex("(?i)</head>"), "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"></head>",
                    ).toByteArray() else data
                    WebResourceResponse(if (path.endsWith(".htm")) "text/html" else "image/*", "utf-8", ByteArrayInputStream(body))
                }.getOrNull()
            }) { canBack = it.canGoBack(); title = it.title?.takeIf { s -> "://" !in s } ?: "" }.apply {
                setBackgroundColor(l.window.toArgb())
                loadUrl(HELP_HOST + d.topic)
                web = this
            }
        }, Modifier.fillMaxWidth().weight(1f).clipToBounds(), onRelease = { it.destroy() })
    }
}

/** Preview of HTML and SVG files of the notepad */
@Composable
fun PreviewUi(html: String, modifier: Modifier) {
    AndroidView({ context ->
        newWebView(context, true, { url -> if (url.startsWith("data:")) null else WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))) }) { }.apply {
            settings.blockNetworkLoads = true
        }
    }, modifier.fillMaxSize().clipToBounds(), onRelease = { it.destroy() }) { it.loadDataWithBaseURL(null, html, "text/html", "utf-8", null) }
}
