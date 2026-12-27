package com.calculator.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.net.URLEncoder

/**
 * A browser inside Calculatory. Its history, cookies and sign-ins live in this app's own storage,
 * so nothing opened here shows up in Chrome or any other browser on the phone.
 */
object PrivateBrowser {
    const val HOME = "https://www.google.com"

    /** Turns what was typed in the address bar into a URL: a web address, or a Google search. */
    fun urlFor(input: String): String {
        val text = input.trim()
        if (text.isEmpty()) return HOME
        if (!text.contains(' ')) Links.normalize(text)?.let { return it }
        return "https://www.google.com/search?q=" + URLEncoder.encode(text, "UTF-8")
    }

    /** Erases cookies, sign-ins, site storage, cache and saved form data. */
    fun clearData(context: Context) {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        @Suppress("DEPRECATION")
        WebViewDatabase.getInstance(context).clearFormData()
        WebViewDatabase.getInstance(context).clearHttpAuthUsernamePassword()
        WebView(context).apply { clearCache(true); destroy() }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PrivateBrowserScreen(vm: AppViewModel, startUrl: String, bg: Color, card: Color, accent: Color, textColor: Color, textDim: Color) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var address by remember { mutableStateOf(startUrl) }
    var editing by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var fullScreenView by remember { mutableStateOf<View?>(null) }
    var fullScreenCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    val webView = remember {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.setSupportMultipleWindows(false)
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url
                    val scheme = url.scheme?.lowercase()
                    if (scheme == "http" || scheme == "https") return false
                    // Links that would open another app (YouTube, Play Store...) stay here when the page
                    // gives a web fallback; otherwise they're blocked, so nothing leaves the private browser
                    if (scheme == "intent") {
                        val fallback = runCatching {
                            Intent.parseUri(url.toString(), Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url")
                        }.getOrNull()
                        if (fallback != null && (fallback.startsWith("https://") || fallback.startsWith("http://"))) {
                            view.loadUrl(fallback)
                            return true
                        }
                    }
                    vm.showAlert("Opening other apps is blocked in the private browser")
                    return true
                }

                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                    if (!editing) address = url
                }

                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                    if (!editing) address = url
                    vm.browsing = url // so a screen rotation reopens this page
                    canGoBack = view.canGoBack()
                    canGoForward = view.canGoForward()
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    progress = newProgress / 100f
                }

                // Full-screen video (YouTube's full-screen button and the like)
                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                    fullScreenView = view
                    fullScreenCallback = callback
                }

                override fun onHideCustomView() {
                    fullScreenView = null
                    fullScreenCallback = null
                }
            }
            setDownloadListener { _, _, _, _, _ ->
                vm.showAlert("Downloads are turned off in the private browser", danger = true)
            }
            loadUrl(startUrl)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            CookieManager.getInstance().flush()
            webView.stopLoading()
            webView.destroy()
        }
    }

    BackHandler {
        when {
            fullScreenView != null -> fullScreenCallback?.onCustomViewHidden()
            webView.canGoBack() -> webView.goBack()
            else -> vm.closeBrowser()
        }
    }

    fullScreenView?.let { view ->
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize().background(Color.Black))
        return
    }

    Column(Modifier.fillMaxSize().background(bg).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = vm::closeBrowser) { Text("✕", color = textColor, fontSize = 18.sp) }
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                singleLine = true,
                placeholder = { Text("Search or type a web address") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    webView.loadUrl(PrivateBrowser.urlFor(address))
                    focus.clearFocus()
                }),
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = textColor),
                modifier = Modifier.weight(1f).onFocusChanged {
                    editing = it.isFocused
                    if (!it.isFocused) address = webView.url ?: address
                }
            )
            TextButton(onClick = {
                val url = webView.url ?: return@TextButton
                vm.addLink(webView.title.orEmpty(), url)?.let { vm.showAlert(it, danger = true) }
                    ?: vm.showAlert("Saved to Apps")
            }) { Text("☆", color = textColor, fontSize = 20.sp) }
        }
        if (progress < 1f) {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(2.dp), color = accent)
        }
        vm.alert?.let { alert ->
            Text(
                alert.text, color = Color.White, fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth().background(if (alert.danger) Color(0xFFC42B1C) else card).padding(8.dp)
            )
            androidx.compose.runtime.LaunchedEffect(alert.id) {
                kotlinx.coroutines.delay(3000)
                vm.clearAlert(alert.id)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
        }
        Row(Modifier.fillMaxWidth().background(card).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { webView.goBack() }, enabled = canGoBack) { Text("◀", fontSize = 18.sp, color = if (canGoBack) textColor else textDim) }
            TextButton(onClick = { webView.goForward() }, enabled = canGoForward) { Text("▶", fontSize = 18.sp, color = if (canGoForward) textColor else textDim) }
            TextButton(onClick = { webView.reload() }) { Text("⟳", fontSize = 20.sp, color = textColor) }
            TextButton(onClick = { webView.loadUrl(PrivateBrowser.HOME) }) { Text("⌂", fontSize = 20.sp, color = textColor) }
            Text(
                "🔒 Private: not saved in Chrome", color = textDim, fontSize = 12.sp,
                modifier = Modifier.weight(1f).padding(start = 6.dp)
            )
        }
    }
}
