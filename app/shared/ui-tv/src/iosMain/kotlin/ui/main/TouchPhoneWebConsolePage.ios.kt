/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_web_console_file_failed
import me.him188.ani.app.ui.lang.touch_phone_web_console_file_not_saved
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.jetbrains.compose.resources.stringResource
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSNumber
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLResponse
import platform.Foundation.NSUUID
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.WebKit.WKDownload
import platform.WebKit.WKDownloadDelegateProtocol
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKNavigationResponse
import platform.WebKit.WKNavigationResponsePolicy
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebpagePreferences
import platform.darwin.NSObject

private val logger = logger("TvWebConsoleView")

/**
 * iOS: WKWebView。同一台电视的地址在视图里开 (网页要另开窗口的也在这里开), 别的交给系统浏览器; 服务器给的下载 (附件、显示不了的) 交给系统浏览器;
 * 网页自己生成的文件 (导出设置、用户档、截图: 点带 download 的链接) 由 [WebConsoleDownloads] 接住、弹系统的「存储到文件」;
 * 选文件 WKWebView 自己会弹系统的选择; 视频在页面里播。左缘右滑归应用的返回 (不开 WKWebView 自己的前进后退手势)。
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun TvWebConsoleView(url: String, controller: TvWebConsoleController, modifier: Modifier) {
    val consoleHost = remember(url) { NSURL.URLWithString(url)?.let { it.host to it.port } }
    val presenter = LocalUIViewController.current
    val toaster = LocalToaster.current
    val notSaved = stringResource(Lang.touch_phone_web_console_file_not_saved)
    val failed = stringResource(Lang.touch_phone_web_console_file_failed)
    val downloads = remember { WebConsoleDownloads() }
    SideEffect {
        downloads.present = { picker ->
            var top: UIViewController = presenter
            while (true) top = top.presentedViewController ?: break
            top.presentViewController(picker, animated = true, completion = null)
        }
        downloads.onNotSaved = { toaster.toast(notSaved) }
        downloads.onFailed = { toaster.toast(failed) }
    }
    val delegate = remember(url) { WebConsoleNavigationDelegate(consoleHost, controller, downloads) }
    val webView = remember(url) {
        val configuration = WKWebViewConfiguration().apply { allowsInlineMediaPlayback = true }
        WKWebView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0), configuration = configuration).apply {
            navigationDelegate = delegate
            NSURL.URLWithString(url)?.let { loadRequest(NSURLRequest.requestWithURL(it)) }
        }
    }
    DisposableEffect(webView) {
        val host = object : TvWebConsoleController.Host {
            override fun canGoBack(): Boolean = webView.canGoBack
            override fun goBack() {
                webView.goBack()
            }

            override fun reload() {
                webView.reload()
            }

            override fun evaluate(script: String) {
                webView.evaluateJavaScript(script, completionHandler = null)
            }
        }
        controller.attach(host)
        onDispose {
            controller.detach(host)
            webView.stopLoading()
            webView.navigationDelegate = null
        }
    }
    UIKitView(factory = { webView }, modifier = modifier)
}

private class WebConsoleNavigationDelegate(
    /** 控制台的 (主机, 端口) */
    private val consoleHost: Pair<String?, NSNumber?>?,
    private val controller: TvWebConsoleController,
    private val downloads: WebConsoleDownloads,
) : NSObject(), WKNavigationDelegateProtocol {
    override fun webView(
        webView: WKWebView,
        decidePolicyForNavigationAction: WKNavigationAction,
        decisionHandler: (WKNavigationActionPolicy) -> Unit,
    ) {
        decisionHandler(policyFor(webView, decidePolicyForNavigationAction))
    }

    override fun webView(
        webView: WKWebView,
        decidePolicyForNavigationAction: WKNavigationAction,
        preferences: WKWebpagePreferences,
        decisionHandler: (WKNavigationActionPolicy, WKWebpagePreferences?) -> Unit,
    ) {
        decisionHandler(policyFor(webView, decidePolicyForNavigationAction), preferences)
    }

    override fun webView(
        webView: WKWebView,
        decidePolicyForNavigationResponse: WKNavigationResponse,
        decisionHandler: (WKNavigationResponsePolicy) -> Unit,
    ) {
        val response = decidePolicyForNavigationResponse.response
        val disposition = (response as? NSHTTPURLResponse)?.valueForHTTPHeaderField("Content-Disposition")
        val attachment = disposition?.contains("attachment", ignoreCase = true) == true
        if (attachment || !decidePolicyForNavigationResponse.canShowMIMEType) {
            response.URL?.let { openExternally(it) }
            decisionHandler(WKNavigationResponsePolicy.WKNavigationResponsePolicyCancel)
        } else {
            decisionHandler(WKNavigationResponsePolicy.WKNavigationResponsePolicyAllow)
        }
    }

    override fun webView(webView: WKWebView, navigationAction: WKNavigationAction, didBecomeDownload: WKDownload) {
        didBecomeDownload.delegate = downloads
    }

    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, didStartProvisionalNavigation: WKNavigation?) {
        controller.loading = true
    }

    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, didFinishNavigation: WKNavigation?) {
        controller.loading = false
    }

    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, didFailNavigation: WKNavigation?, withError: NSError) {
        controller.loading = false
    }

    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, didFailProvisionalNavigation: WKNavigation?, withError: NSError) {
        controller.loading = false
    }

    /** 别的主机交给系统浏览器; 网页要另开窗口的 (target=_blank) 在这个视图里开。 */
    private fun policyFor(webView: WKWebView, action: WKNavigationAction): WKNavigationActionPolicy {
        val target = action.request.URL ?: return WKNavigationActionPolicy.WKNavigationActionPolicyAllow
        val scheme = target.scheme
        if ((scheme == "http" || scheme == "https") && (target.host to target.port) != consoleHost) {
            openExternally(target)
            return WKNavigationActionPolicy.WKNavigationActionPolicyCancel
        }
        // 网页自己生成的文件 (blob: 链接带 download): 当下载接住, 见 [WebConsoleDownloads]
        if (action.shouldPerformDownload) return WKNavigationActionPolicy.WKNavigationActionPolicyDownload
        if (action.targetFrame == null) {
            webView.loadRequest(action.request)
            return WKNavigationActionPolicy.WKNavigationActionPolicyCancel
        }
        return WKNavigationActionPolicy.WKNavigationActionPolicyAllow
    }
}

/** 交给系统浏览器 (外链、要下载的)。 */
private fun openExternally(url: NSURL) {
    logger.info { "Opening outside the app: ${url.scheme}://${url.host}" }
    UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any?>(), completionHandler = null)
}

/**
 * 控制台网页里生成的文件 (导出设置备份、用户档、截图: 网页点一个带 download 的 blob: 链接): WKWebView 不会自己存, 这里当下载接住,
 * 下到临时目录, 再弹系统的「存储到文件」让用户挑地方存。没存 (取消) 或下载失败时提示一句 —— 网页在点下去那一刻就说了「已导出」。
 */
@OptIn(ExperimentalForeignApi::class)
private class WebConsoleDownloads : NSObject(), WKDownloadDelegateProtocol, UIDocumentPickerDelegateProtocol {
    var present: (UIViewController) -> Unit = {}
    var onNotSaved: () -> Unit = {}
    var onFailed: () -> Unit = {}

    // 各个下载存到哪 (系统只在开始时问一次)
    private val destinations = mutableMapOf<WKDownload, NSURL>()

    override fun download(
        download: WKDownload,
        decideDestinationUsingResponse: NSURLResponse,
        suggestedFilename: String,
        completionHandler: (NSURL?) -> Unit,
    ) {
        // 每次一个新目录: 同名文件不冲突, 存完的留在临时目录由系统清
        val dir = NSTemporaryDirectory() + "web-console-downloads/" + NSUUID().UUIDString
        NSFileManager.defaultManager.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)
        val file = NSURL.fileURLWithPath("$dir/${suggestedFilename.ifBlank { "download" }}")
        destinations[download] = file
        completionHandler(file)
    }

    override fun downloadDidFinish(download: WKDownload) {
        val file = destinations.remove(download) ?: return onFailed()
        logger.info { "Web console download finished: ${file.lastPathComponent}" }
        val picker = UIDocumentPickerViewController(forExportingURLs = listOf(file), asCopy = true)
        picker.delegate = this
        present(picker)
    }

    override fun download(download: WKDownload, didFailWithError: NSError, resumeData: NSData?) {
        destinations.remove(download)
        logger.info { "Web console download failed: ${didFailWithError.localizedDescription}" }
        onFailed()
    }

    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        logger.info { "Web console download saved (${didPickDocumentsAtURLs.size})" }
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        logger.info { "Web console download not saved: picker cancelled" }
        onNotSaved()
    }
}
