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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.UIKit.UIApplication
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
 * iOS: WKWebView。同一台电视的地址在视图里开 (网页要另开窗口的也在这里开), 别的交给系统浏览器; 下载 (附件、显示不了的) 交给系统浏览器;
 * 选文件 WKWebView 自己会弹系统的选择; 视频在页面里播。左缘右滑归应用的返回 (不开 WKWebView 自己的前进后退手势)。
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun TvWebConsoleView(url: String, controller: TvWebConsoleController, modifier: Modifier) {
    val consoleHost = remember(url) { NSURL.URLWithString(url)?.let { it.host to it.port } }
    val delegate = remember(url) { WebConsoleNavigationDelegate(consoleHost, controller) }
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
