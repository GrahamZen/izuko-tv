/*
 * Copyright (C) 2024-2025 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.resolver

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.media.player.data.MediaDataProvider
import me.him188.ani.app.domain.media.resolver.WebViewVideoExtractor.Instruction
import me.him188.ani.app.domain.mediasource.web.captcha.WebSessionManager
import me.him188.ani.app.domain.player.toLogText
import me.him188.ani.app.domain.settings.ProxyProvider
import me.him188.ani.app.platform.LocalContext
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.matcher.MediaSourceWebVideoMatcherLoader
import me.him188.ani.datasources.api.matcher.WebVideoDirectResolver
import me.him188.ani.datasources.api.matcher.WebVideoMatcher
import me.him188.ani.datasources.api.matcher.WebVideoMatcherContext
import me.him188.ani.datasources.api.matcher.WebViewConfig
import me.him188.ani.datasources.api.matcher.sniffTimeoutMillis
import me.him188.ani.datasources.api.matcher.videoOrNull
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentSkipListSet


/**
 * 用 WebView 加载网站, 拦截 WebView 加载资源, 用各数据源提供的 [WebVideoMatcher]
 *
 * @param appContext 没有界面挂着 ([ComposeContent]) 时建 WebView 用的 Context: 常驻服务在后台拉起、界面一次都没开过的进程里
 *   (后台建下载、后台换地址) 也能嗅探. WebView 照旧在主线程建、不加进窗口. 为 null 时没有界面就解析不了
 */
class AndroidWebMediaResolver(
    private val matcherLoader: MediaSourceWebVideoMatcherLoader,
    private val settingsRepository: SettingsRepository,
    private val webSessionManager: WebSessionManager,
    private val proxyProvider: ProxyProvider,
    private val appContext: Context? = null,
) : MediaResolver {
    private companion object {
        private val logger = logger<AndroidWebMediaResolver>()
    }

    private val matchersFromClasspath by lazy {
        java.util.ServiceLoader.load(WebVideoMatcher::class.java, this::class.java.classLoader).filterNotNull()
    }

    // API 签发地址的网页视频由 ApiVideoMediaResolver 解析, 不打开页面
    override fun supports(media: Media): Boolean =
        (media.download as? ResourceLocation.WebVideo)?.isResolvedByApi == false

    private var attached: Context? = null

    /**
     * 当前挂载点的个数.
     *
     * 同一个 resolver 可能被同时挂在多处 (播放页的组合, 以及"退出播放页后保留播放会话"时替它
     * 挂着的应用根部), 而这两处的销毁顺序不定 —— 只置 null 的话, 先走的那处会把仍然有效的挂载
     * 一起抹掉, 表现为后台解析全部 "WebVideoSourceResolver not attached".
     */
    private var attachCount = 0

    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    override fun ComposeContent() {
        super.ComposeContent()

        val context = LocalContext.current
        DisposableEffect(true) {
            attachCount++
            attached = context
            // 带上实例标识: 每个播放会话都有自己的 resolver (Koin 里是 factory), 只看计数分不清
            // 是"新实例第一次挂上"还是"同一个实例又挂了一处"
            logger.info { "Attached, count=$attachCount, resolver=${hashCode().toString(16)}" }
            onDispose {
                attachCount--
                if (attachCount == 0) {
                    attached = null
                }
                logger.info { "Detached, count=$attachCount, resolver=${hashCode().toString(16)}" }
            }
        }
    }

    override suspend fun resolve(media: Media, episode: EpisodeMetadata): MediaDataProvider<*> {
        if (!supports(media)) throw UnsupportedMediaException(media)

        val matchersFromMediaSource = matcherLoader.loadMatchers(media.mediaSourceId)
        val allMatchers = matchersFromMediaSource + matchersFromClasspath

        val context = WebVideoMatcherContext(media)
        fun match(url: String): WebVideoMatcher.MatchResult? {
            return allMatchers
                .asSequence()
                .map { matcher ->
                    matcher.match(url, context)
                }
                .firstOrNull { it !is WebVideoMatcher.MatchResult.Continue }
        }

        // 先试直连取流: 配了的源根本不用开 WebView.
        // 必须赶在下面碰 WebView 之前 —— WebViewProxy.apply 取 ProxyController 就会初始化 WebView,
        // 而这条路存在的意义正是给那些系统 WebView 跑不动现代站点 JS 的机器用的.
        for (matcher in allMatchers) {
            if (matcher !is WebVideoDirectResolver) continue
            val direct = matcher.resolveDirectly(media.download.uri, context) ?: continue
            return HttpStreamingMediaDataProvider(
                direct.m3u8Url,
                media.originalTitle,
                direct.headers,
                media.extraFiles.toMediampMediaExtraFiles(),
            )
        }
        // 要嗅探了: 手上有不用嗅探的资源时改选它, 这次解析随之取消
        WebViewDeferral.beforeSniff(media)

        val config = allMatchers.fold(WebViewConfig.Empty) { acc, matcher ->
            matcher.patchConfig(acc)
        }
        logger.info { "Final config: ${config.toLogText()}" }
        val timeoutMillis = allMatchers.sniffTimeoutMillis(settingsRepository.videoResolverSettings.flow.first().effectiveResourceExtractionTimeoutMillis)
        // WebView 的代理是进程级的, 每次解析前按当前设置更新一次 (必须在主线程设, 且要赶在加载之前)
        val proxyConfig = proxyProvider.proxy.first()
        withContext(Dispatchers.Main) { WebViewProxy.apply(proxyConfig) }

        val resourceMatcher = { url: String ->
            when (match(url)) {
                WebVideoMatcher.MatchResult.Continue -> Instruction.Continue
                WebVideoMatcher.MatchResult.LoadPage -> Instruction.LoadPage
                is WebVideoMatcher.MatchResult.Matched -> Instruction.FoundResource
                null -> Instruction.Continue
            }
        }

        val webVideo = (
            webSessionManager.extractVideoResource(
                pageUrl = media.download.uri,
                userAgent = config.userAgent,
                timeoutMillis = timeoutMillis,
                resourceMatcher = resourceMatcher,
            ) ?: run {
                // 新开 WebView 嗅探这一轮最多等 timeoutMillis, 加载提示据此倒数
                reportResolveAttempt(timeoutMillis)
                AndroidWebViewVideoExtractor(timeoutMillis).getVideoResourceUrl(
                    attached ?: appContext?.also { logger.info { "No UI attached, sniffing with the application context" } }
                    ?: throw IllegalStateException("WebVideoSourceResolver not attached"),
                    media.download.uri,
                    config,
                    resourceMatcher,
                ) ?: throw MediaResolutionException(ResolutionFailures.FETCH_TIMEOUT) // 等满也没嗅到视频: 报超时 (加载提示刚倒数完), 不是没找到文件
            }
            )?.let { resource ->
            allMatchers.firstNotNullOfOrNull { matcher ->
                matcher.match(resource.url, context).videoOrNull
            }
        } ?: throw MediaResolutionException(ResolutionFailures.NO_MATCHING_RESOURCE)
        return HttpStreamingMediaDataProvider(
            webVideo.m3u8Url,
            media.originalTitle,
            webVideo.headers,
            media.extraFiles.toMediampMediaExtraFiles(),
        )
    }
}

class AndroidWebViewVideoExtractor(
    private val timeoutMillis: Long = WebViewVideoExtractor.DEFAULT_TIMEOUT,
) : WebViewVideoExtractor {
    private companion object {
        private val logger = logger<AndroidWebViewVideoExtractor>()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override suspend fun getVideoResourceUrl(
        context: Context,
        pageUrl: String,
        config: WebViewConfig,
        resourceMatcher: (String) -> Instruction,
    ): WebResource? {
        // WebView requires same thread
//        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
        return withContext(Dispatchers.Main) {
            val deferred = CompletableDeferred<WebResource>()
            val loadedNestedUrls = ConcurrentSkipListSet<String>()

            runCatching {
                for (string in config.cookies) {
                    CookieManager.getInstance().setCookie(pageUrl, string)
                }
            }.onFailure { exception ->
                logger.error("Failed to set cookie", exception)
            }

            /**
             * @return if the url has been consumed
             */
            fun handleUrl(webView: WebView, url: String): Boolean {
                val matched = resourceMatcher(url)
                when (matched) {
                    Instruction.Continue -> return false
                    Instruction.FoundResource -> {
                        deferred.complete(WebResource(url))
                        return true
                    }

                    Instruction.LoadPage -> {
                        logger.info { "WebView loading nested page: $url" }
                        launch(Dispatchers.Main) {
                            if (webView.url == url) return@launch // avoid infinite loop
                            if (!loadedNestedUrls.add(url)) return@launch
                            logger.info { "WebView navigating to new url: $url" }
                            webView.loadUrl(url)
//                            createWebView(context, deferred, ::handleUrl).loadUrl(url)
                        }
                        return false
                    }
                }
            }

            loadedNestedUrls.add(pageUrl)
            createWebView(context, config.userAgent, deferred, ::handleUrl).loadUrl(pageUrl)

            //            webView.webChromeClient = object : WebChromeClient() {
            //                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
            //                    consoleMessage ?: return false
            //                    val message = consoleMessage.message() ?: return false
            //                    // HTTPS 页面加载 HTTP 的视频时会有日志
            //                    for (matchResult in consoleMessageUrlRegex.findAll(message)) {
            //                        val url = matchResult.value.removeSurrounding("'")
            //                        logger.info { "WebView console get url: $url" }
            //                        handleUrl(url)
            //                    }
            //                    return false
            //                }
            //            }

            try {
                withTimeoutOrNull(timeoutMillis) {
                    deferred.await()
                }
            } finally {
                deferred.cancel()
            }
        }
//        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @OptIn(DelicateCoroutinesApi::class)
    private fun createWebView(
        context: Context,
        userAgent: String?,
        deferred: CompletableDeferred<WebResource>,
        handleUrl: (WebView, String) -> Boolean,
    ): WebView = WebView(context).apply {
        val webView = this
        deferred.invokeOnCompletion {
            GlobalScope.launch(Dispatchers.Main.immediate) {
                webView.destroy()
            }
        }
        webView.settings.javaScriptEnabled = true
        webView.settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        webView.settings.domStorageEnabled = true
        userAgent?.let { webView.settings.userAgentString = it }
        webView.webViewClient = object : WebViewClient() {
            /**
             * 不处理的话, 渲染进程一没 (系统为腾内存把它杀掉, 或它自己崩溃) WebView 会把整个应用一起结束.
             * 这次解析按没找到资源收场, 由 [deferred] 的收尾把 WebView 销毁.
             */
            @RequiresApi(Build.VERSION_CODES.O)
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                logger.warn { "WebView render process gone (crashed=${detail.didCrash()}), giving up this resolution" }
                deferred.completeExceptionally(MediaResolutionException(ResolutionFailures.NO_MATCHING_RESOURCE))
                return true
            }

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                val url = request.url ?: return super.shouldInterceptRequest(view, request)
                if (handleUrl(view, url.toString())) {
                    logger.info { "Found video resource via shouldInterceptRequest: $url" }
                    // 拦截, 以防资源只能加载一次
                    return WebResourceResponse(
                        "text/plain",
                        "UTF-8", 500,
                        "Internal Server Error",
                        mapOf(),
                        ByteArrayInputStream(ByteArray(0)),
                    )
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onLoadResource(view: WebView, url: String) {
                if (handleUrl(view, url)) {
                    logger.info { "Found video resource via onLoadResource: $url" }
                }
                super.onLoadResource(view, url)
            }
        }
    }
}
