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
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.json.JSONObject

private val logger = logger("TvWebConsoleView")

/**
 * 安卓: WebView。同一台电视的地址在视图里开, 别的交给系统浏览器; 下载 (附件) 交给系统浏览器, 网页里现生成的文件 (blob: 导出的备份、截图)
 * 由应用接住、让用户挑存在哪 (见 [SAVE_BLOB_DOWNLOADS]); 选文件用系统的文件选择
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
    // 网页要存的文件 (导出的设置备份、用户数据、截图: 网页里现生成的 blob, 系统浏览器读不到), 等用户挑好存在哪
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val pendingSave = remember { arrayOfNulls<ByteArray>(1) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { target ->
        val bytes = pendingSave[0]
        pendingSave[0] = null
        if (target == null || bytes == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            runCatching { resolver.openOutputStream(target)?.use { it.write(bytes) } }
                .onFailure { logger.warn("Failed to save a file from the web console", it) }
        }
    }
    val saveBridge = remember {
        ConsoleSaveBridge { name, bytes ->
            pendingSave[0] = bytes
            saver.launch(name)
        }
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
                        view.evaluateJavascript(SAVE_BLOB_DOWNLOADS, null)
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
                addJavascriptInterface(saveBridge, SAVE_BRIDGE)
                setDownloadListener { downloadUrl, _, contentDisposition, mimeType, _ ->
                    if (downloadUrl.startsWith("blob:")) {
                        // 不是经 a.click() 来的 blob 下载 (那一路在网页里就接走了, 见 SAVE_BLOB_DOWNLOADS): 按下载的说明猜个文件名, 照样读出来存
                        val name = URLUtil.guessFileName(downloadUrl, contentDisposition, mimeType)
                        evaluateJavascript("window.__izukoSaveBlob(${JSONObject.quote(downloadUrl)}, ${JSONObject.quote(name)})", null)
                    } else {
                        openExternally(context, Uri.parse(downloadUrl))
                    }
                }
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

/** 网页把读出来的文件交回应用的接口名 (见 [SAVE_BLOB_DOWNLOADS]) */
private const val SAVE_BRIDGE = "IzukoSave"

/**
 * 每次页面加载完注入: 控制台导出 (设置备份、用户数据、截图) 是现生成 blob、挂到带 download 的链接上点一下; WebView 把下载交给系统浏览器,
 * 浏览器读不到这个页面里的 blob。这里接住那一下点击, 把 blob 读成 base64 连同文件名交给 [SAVE_BRIDGE], 应用里让用户挑存在哪。
 * `__izukoSaveBlob` 也给下载回调用 (不是经 click() 来的 blob 下载)。
 */
private val SAVE_BLOB_DOWNLOADS = """
    (function () {
      if (window.__izukoSaveBlob) return;
      window.__izukoSaveBlob = function (url, name) {
        fetch(url).then(function (r) { return r.blob(); }).then(function (b) {
          var reader = new FileReader();
          reader.onload = function () {
            var s = String(reader.result);
            $SAVE_BRIDGE.save(name, s.substring(s.indexOf(',') + 1));
          };
          reader.readAsDataURL(b);
        });
      };
      var click = HTMLAnchorElement.prototype.click;
      HTMLAnchorElement.prototype.click = function () {
        if (this.download && this.href && this.href.indexOf('blob:') === 0) {
          window.__izukoSaveBlob(this.href, this.download);
          return;
        }
        return click.apply(this, arguments);
      };
    })();
""".trimIndent()

/** 网页交回来的文件 (JavaBridge 线程上来), 切回主线程交给 [onSave]: 文件名与内容 */
private class ConsoleSaveBridge(private val onSave: (name: String, bytes: ByteArray) -> Unit) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun save(name: String, base64: String) {
        val bytes = runCatching { Base64.decode(base64, Base64.DEFAULT) }.getOrNull() ?: return
        main.post { onSave(name, bytes) }
    }
}
