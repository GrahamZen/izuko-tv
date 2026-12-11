/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

private val logger = logger("TvWebConsoleView")

/**
 * 安卓: WebView。同一台电视的地址在视图里开, 别的交给系统浏览器; 下载 (附件) 交给系统浏览器; 选文件用系统的文件选择
 * (网页给的是扩展名不是类型时按任意文件挑)。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal actual fun TvWebConsoleView(url: String, controller: TvWebConsoleController, modifier: Modifier) {
    val consoleHost = remember(url) { Uri.parse(url).let { it.host to it.port } }
    val background = MaterialTheme.colorScheme.background
    // 网页在等的选文件回调 (同一时刻只有一个)
    val pendingFiles = remember { arrayOfNulls<ValueCallback<Array<Uri>>>(1) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        pendingFiles[0]?.onReceiveValue(uris.toTypedArray())
        pendingFiles[0] = null
    }
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                // 网页出来之前垫页面的底色 (不先白一下)
                setBackgroundColor(background.toArgb())
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val target = request.url
                        if (target.host to target.port == consoleHost) return false
                        openExternally(context, target)
                        return true
                    }

                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                        controller.loading = true
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        controller.loading = false
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onShowFileChooser(
                        webView: WebView,
                        filePathCallback: ValueCallback<Array<Uri>>,
                        fileChooserParams: FileChooserParams,
                    ): Boolean {
                        pendingFiles[0]?.onReceiveValue(null)
                        pendingFiles[0] = filePathCallback
                        val type = fileChooserParams.acceptTypes.firstOrNull { it.contains('/') } ?: "*/*"
                        picker.launch(type)
                        return true
                    }
                }
                setDownloadListener { downloadUrl, _, _, _, _ -> openExternally(context, Uri.parse(downloadUrl)) }
                val web = this
                val host = object : TvWebConsoleController.Host {
                    override fun canGoBack(): Boolean = web.canGoBack()
                    override fun goBack() = web.goBack()
                    override fun reload() = web.reload()
                    override fun evaluate(script: String) = web.evaluateJavascript(script, null)
                }
                tag = host
                controller.attach(host)
                loadUrl(url)
            }
        },
        modifier = modifier,
        onRelease = { view ->
            (view.tag as? TvWebConsoleController.Host)?.let { controller.detach(it) }
            pendingFiles[0]?.onReceiveValue(null)
            pendingFiles[0] = null
            view.destroy()
        },
    )
}

/** 交给系统浏览器 (外链、要下载的); 没有能打开的应用时记一行。 */
private fun openExternally(context: Context, uri: Uri) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        logger.info { "Nothing can open ${uri.scheme}://${uri.host}: ${e::class.simpleName}" }
    }
}
