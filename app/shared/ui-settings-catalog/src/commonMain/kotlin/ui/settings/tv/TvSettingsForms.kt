/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.data.models.danmaku.DanmakuRegexFilter
import me.him188.ani.app.data.models.preference.BangumiMirrorHosts
import me.him188.ani.app.data.models.preference.BangumiRouteKind
import me.him188.ani.app.data.models.preference.EndpointSelectionMode
import me.him188.ani.app.data.models.preference.EndpointUrls
import me.him188.ani.app.data.models.preference.PikPakConfig
import me.him188.ani.app.data.network.TmdbImageEndpoints
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.data.repository.player.DanmakuRegexFilterRepository
import me.him188.ani.app.data.repository.torrent.TrackerSubscriptionEntry
import me.him188.ani.app.data.repository.torrent.TrackerSubscriptionRepository
import me.him188.ani.app.data.repository.user.Settings
import me.him188.ani.app.data.repository.user.AccessTokenSession
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.data.repository.user.TokenRepository
import me.him188.ani.app.domain.foundation.BangumiEndpointProvider
import me.him188.ani.app.domain.foundation.BangumiMirrorConsent
import me.him188.ani.app.domain.foundation.HttpClientProvider
import me.him188.ani.app.domain.settings.ProxyTester
import me.him188.ani.app.domain.settings.ServiceConnectionTester.TestState
import me.him188.ani.app.domain.torrent.engines.PikPakEngine
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_media_any
import me.him188.ani.app.ui.lang.settings_media_excluded_alliance_none
import me.him188.ani.app.ui.lang.settings_network_proxy_address
import me.him188.ani.app.ui.lang.settings_network_proxy_custom
import me.him188.ani.app.ui.lang.settings_network_proxy_disabled
import me.him188.ani.app.ui.lang.settings_network_proxy_password
import me.him188.ani.app.ui.lang.settings_network_proxy_system
import me.him188.ani.app.ui.lang.settings_network_proxy_test_failed
import me.him188.ani.app.ui.lang.settings_network_proxy_username
import me.him188.ani.app.ui.lang.settings_pikpak_password
import me.him188.ani.app.ui.lang.settings_pikpak_username
import me.him188.ani.app.ui.lang.settings_pikpak_username_placeholder
import me.him188.ani.app.ui.lang.tv_settings_form_bangumi_cleared
import me.him188.ani.app.ui.lang.tv_settings_form_bangumi_invalid
import me.him188.ani.app.ui.lang.tv_settings_form_bangumi_need_route
import me.him188.ani.app.ui.lang.tv_settings_form_bangumi_only_mirror
import me.him188.ani.app.ui.lang.tv_settings_form_bangumi_saved
import me.him188.ani.app.ui.lang.tv_settings_form_danmaku_rule_added
import me.him188.ani.app.ui.lang.tv_settings_form_danmaku_rule_disabled
import me.him188.ani.app.ui.lang.tv_settings_form_danmaku_rule_duplicate
import me.him188.ani.app.ui.lang.tv_settings_form_danmaku_rule_empty
import me.him188.ani.app.ui.lang.tv_settings_form_danmaku_rule_invalid
import me.him188.ani.app.ui.lang.tv_settings_form_danmaku_rule_placeholder
import me.him188.ani.app.ui.lang.tv_settings_form_danmaku_rule_status
import me.him188.ani.app.ui.lang.tv_settings_form_invalid_ip
import me.him188.ani.app.ui.lang.tv_settings_form_invalid_line
import me.him188.ani.app.ui.lang.tv_settings_form_invalid_regex
import me.him188.ani.app.ui.lang.tv_settings_form_invalid_tracker
import me.him188.ani.app.ui.lang.tv_settings_form_invalid_url
import me.him188.ani.app.ui.lang.tv_settings_form_no_change
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_cleared
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_need_password
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_not_configured
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_saved
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_status_disabled
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_status_no_account
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_status_no_password
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_status_ready
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_status_signed_in
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_test
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_test_failed
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_test_ok
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_timeout
import me.him188.ani.app.ui.lang.tv_settings_form_proxy_cleared
import me.him188.ani.app.ui.lang.tv_settings_form_proxy_invalid
import me.him188.ani.app.ui.lang.tv_settings_form_proxy_saved
import me.him188.ani.app.ui.lang.tv_settings_form_saved
import me.him188.ani.app.ui.lang.tv_settings_form_test_timeout
import me.him188.ani.app.ui.lang.tv_settings_form_tmdb_cleared
import me.him188.ani.app.ui.lang.tv_settings_form_tmdb_invalid
import me.him188.ani.app.ui.lang.tv_settings_form_tmdb_saved
import me.him188.ani.app.ui.lang.tv_settings_form_trackers_empty_list
import me.him188.ani.app.ui.lang.tv_settings_form_trackers_entry
import me.him188.ani.app.ui.lang.tv_settings_form_trackers_entry_failed
import me.him188.ani.app.ui.lang.tv_settings_form_trackers_entry_never
import me.him188.ani.app.ui.lang.tv_settings_form_trackers_entry_stale
import me.him188.ani.app.ui.lang.tv_settings_form_trackers_no_urls
import me.him188.ani.app.ui.lang.tv_settings_form_trackers_refresh
import me.him188.ani.app.ui.lang.tv_settings_form_trackers_total
import me.him188.ani.app.ui.lang.tv_settings_milliseconds
import me.him188.ani.app.ui.lang.tv_settings_proxy_mode
import me.him188.ani.app.ui.lang.tv_settings_proxy_test
import me.him188.ani.app.ui.lang.tv_settings_proxy_test_all_ok
import me.him188.ani.app.ui.lang.tv_settings_proxy_test_some_failed
import me.him188.ani.app.ui.settings.tabs.network.ProxyUIConfig
import me.him188.ani.app.ui.settings.tabs.network.ProxyUIMode
import me.him188.ani.app.ui.settings.tabs.network.toDataSettings
import me.him188.ani.app.ui.settings.tabs.network.toUIConfig
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.torrent.pikpak.PikPakNotConfiguredException
import me.him188.ani.utils.ipparser.IpSeqRange
import me.him188.ani.utils.ktor.ClientProxyConfigValidator
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.Uuid
import org.jetbrains.compose.resources.StringResource
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * 清单里要打字的那几项 (见 [TvSettingsForm]): 读写直接走设置仓库与各自的仓库, 不依赖界面. 触屏页、电视 (控制台的码) 与 Web 控制台
 * 都按这些表单画; 校验与提示一处写.
 *
 * 地址类的表单存好后顺带切过去 (存了代理地址就改用自定义代理, 存了自建镜像就打开那条线路, 存了图片地址就改用它), 清空则切回去:
 * 填地址就是要用它, 不用再去别处切一次.
 */
internal object TvSettingsForms {
    private val logger = logger<TvSettingsForms>()
    private val repository: SettingsRepository get() = GlobalKoin.get()

    // ---- 网络 ----

    /** 自定义代理的地址与账号. 密码只写不读: 留空保持原来的; 用户名清空 = 不要认证 (密码一并去掉). */
    val proxy = TvSettingsForm(
        key = "proxy",
        page = TvFormPage.Network,
        fields = listOf(
            TvFormField.Text("url", tvText(Lang.settings_network_proxy_address), tvText("http://192.168.1.2:7890"), url = true),
            TvFormField.Text("username", tvText(Lang.settings_network_proxy_username)),
            TvFormField.Password("password", tvText(Lang.settings_network_proxy_password)),
        ),
        load = {
            val config = repository.proxySettings.flow.first().toUIConfig()
            TvFormData(
                mapOf("url" to config.manualUrl, "username" to config.manualUsername.orEmpty()),
                secretsSet = if (config.manualPassword.isNullOrEmpty()) emptySet() else setOf("password"),
            )
        },
        save = { v -> saveProxy(v["url"].orEmpty().trim(), v["username"].orEmpty().trim(), v["password"].orEmpty()) },
        actions = listOf(TvFormAction("test", Lang.tv_settings_proxy_test) { testConnections() }),
        choice = TvFormChoice(
            label = tvText(Lang.tv_settings_proxy_mode),
            options = { proxyModes(repository.proxySettings.flow.first().toUIConfig()).map { it.name to proxyModeLabel(it) } },
            current = { repository.proxySettings.flow.first().toUIConfig().mode.name },
            select = { value ->
                repository.proxySettings.update { toUIConfig().copy(mode = ProxyUIMode.valueOf(value)).toDataSettings() }
                tvFormOk(tvText(Lang.tv_settings_form_saved))
            },
        ),
    )

    /** 能选的代理方式: 地址空着时没有「自定义」 (出厂的地址是 `ProxyConfig` 的默认值, 不是空的). 选别的不清地址, 再选回来接着用. */
    fun proxyModes(config: ProxyUIConfig?): List<ProxyUIMode> = buildList {
        add(ProxyUIMode.DISABLED)
        add(ProxyUIMode.SYSTEM)
        if (config != null && (config.manualUrl.isNotBlank() || config.mode == ProxyUIMode.CUSTOM)) add(ProxyUIMode.CUSTOM)
    }

    fun proxyModeLabel(mode: ProxyUIMode): TvText = tvText(
        when (mode) {
            ProxyUIMode.DISABLED -> Lang.settings_network_proxy_disabled
            ProxyUIMode.SYSTEM -> Lang.settings_network_proxy_system
            ProxyUIMode.CUSTOM -> Lang.settings_network_proxy_custom
        },
    )

    private suspend fun saveProxy(url: String, username: String, password: String): TvFormResult {
        val settings = repository.proxySettings
        val old = settings.flow.first().toUIConfig()
        if (url.isEmpty()) {
            val cleared = old.copy(
                mode = if (old.mode == ProxyUIMode.CUSTOM) ProxyUIMode.DISABLED else old.mode,
                manualUrl = "",
                manualUsername = null,
                manualPassword = null,
            )
            settings.set(cleared.toDataSettings())
            return tvFormOk(tvText(Lang.tv_settings_form_proxy_cleared))
        }
        if (!ClientProxyConfigValidator.isValidProxy(url)) return tvFormError(tvText(Lang.tv_settings_form_proxy_invalid))
        val config = ProxyUIConfig(
            mode = ProxyUIMode.CUSTOM,
            manualUrl = url,
            manualUsername = username.ifEmpty { null },
            manualPassword = if (username.isEmpty()) null else password.ifEmpty { old.manualPassword.orEmpty() },
        )
        settings.set(config.toDataSettings())
        return tvFormOk(tvText(Lang.tv_settings_form_proxy_saved))
    }

    /**
     * 测一遍各服务能不能连上 (按当前生效的代理): 起一个一次性的 [ProxyTester], 等全部测完 (每项自带 10~15 秒超时), 取结果后关掉.
     */
    private suspend fun testConnections(): TvFormResult {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val tester = ProxyTester(GlobalKoin.get<HttpClientProvider>(), scope, GlobalKoin.get<TmdbImageService>())
            scope.launch { tester.testRunnerLoop() }
            val results = withTimeoutOrNull(CONNECTION_TEST_TIMEOUT) { tester.testResult.first { it.allCompleted() } }
                ?: return tvFormError(tvText(Lang.tv_settings_form_test_timeout))
            val details = results.idToStateMap.map { (id, state) ->
                val ok = state is TestState.Success
                TvFormDetail(
                    tvText(tvConnectionServiceName(id)),
                    if (state is TestState.Success) {
                        tvText(Lang.tv_settings_milliseconds, state.time.inWholeMilliseconds)
                    } else {
                        tvText(Lang.settings_network_proxy_test_failed)
                    },
                    ok,
                    icon = tvConnectionServiceIcon(id),
                )
            }
            val message = tvText(if (results.anyFailed()) Lang.tv_settings_proxy_test_some_failed else Lang.tv_settings_proxy_test_all_ok)
            return tvFormOk(message, details)
        } finally {
            scope.cancel()
        }
    }

    /** TMDB 背景图的自定义地址: 存好改用它 (并打开背景图), 清空改回自动选择. */
    val tmdbImages = TvSettingsForm(
        key = "tmdbImages",
        page = TvFormPage.Network,
        fields = listOf(TvFormField.Text("custom", null, tvText("https://img.example.com"), url = true)),
        load = { TvFormData(mapOf("custom" to GlobalKoin.get<TmdbImageEndpoints>().selection.flow.first().customBaseUrl)) },
        save = { v ->
            val custom = v["custom"].orEmpty().trim()
            val endpoint = GlobalKoin.get<TmdbImageEndpoints>().selection
            when {
                custom.isEmpty() -> {
                    endpoint.update { copy(mode = if (mode == EndpointSelectionMode.CUSTOM) EndpointSelectionMode.AUTO else mode, customBaseUrl = "") }
                    tvFormOk(tvText(Lang.tv_settings_form_tmdb_cleared))
                }

                // 认不出来的当场拒绝: 存进去也会被当成没填、按自动走, 看不出是自己填错了
                EndpointUrls.normalizeBaseUrl(custom) == null -> tvFormError(tvText(Lang.tv_settings_form_tmdb_invalid))
                else -> {
                    endpoint.update { copy(mode = EndpointSelectionMode.CUSTOM, customBaseUrl = custom) }
                    repository.tmdbImagesDisabled.set(false)
                    tvFormOk(tvText(Lang.tv_settings_form_tmdb_saved))
                }
            }
        },
    )

    /**
     * 自建的 Bangumi 镜像 (根域名): 存好打开「我自己的镜像」这条线路, 清空关掉它. 关了之后一条线路都不剩, 或登录着却只剩第三方镜像
     * (要先问的那种, 见 [BangumiMirrorConsent]) 时不让清, 请他先去线路开关那里改.
     * 地址要能归一成根域名, 认不出来的当场拒绝 —— 存进去也会被当成没开, 在大陆表现为「设置了但一样连不上」.
     */
    val bangumiMirror = TvSettingsForm(
        key = "bangumiMirror",
        page = TvFormPage.Network,
        fields = listOf(TvFormField.Text("root", null, tvText("bangumi.example.com"), url = true)),
        load = { TvFormData(mapOf("root" to repository.bangumiEndpointSettings.flow.first().customBaseUrl)) },
        save = { v ->
            val root = v["root"].orEmpty().trim()
            val settings = repository.bangumiEndpointSettings
            val current = settings.flow.first()
            when {
                root.isEmpty() -> {
                    val target = current.withRoute(BangumiRouteKind.CUSTOM, false).copy(customBaseUrl = "")
                    when {
                        BangumiRouteKind.entries.none { target.isEnabled(it) } -> tvFormError(tvText(Lang.tv_settings_form_bangumi_need_route))
                        BangumiMirrorConsent.check(current, target, bangumiLoggedIn(), GlobalKoin.get<BangumiEndpointProvider>().echAvailable) != null ->
                            tvFormError(tvText(Lang.tv_settings_form_bangumi_only_mirror))

                        else -> {
                            settings.set(target)
                            tvFormOk(tvText(Lang.tv_settings_form_bangumi_cleared))
                        }
                    }
                }

                BangumiMirrorHosts.normalizeMirrorRoot(root) == null -> tvFormError(tvText(Lang.tv_settings_form_bangumi_invalid))
                else -> {
                    settings.set(current.copy(customBaseUrl = root).withRoute(BangumiRouteKind.CUSTOM, true))
                    tvFormOk(tvText(Lang.tv_settings_form_bangumi_saved))
                }
            }
        },
    )

    internal suspend fun bangumiLoggedIn(): Boolean = GlobalKoin.get<TokenRepository>().session.first() is AccessTokenSession

    // ---- 播放器 ----

    /**
     * 添加一条弹幕屏蔽规则 (已有的在清单里逐条开关、删除; 状态里列出已有的, 控制台上看得到). 先校验能编译: 播放器那边编译规则时没有保护,
     * 写错的正则会在弹幕会话里直接抛异常. 普通的词本身就是合法的正则.
     */
    val danmakuRule = TvSettingsForm(
        key = "danmakuRule",
        page = TvFormPage.Play,
        fields = listOf(TvFormField.Text("regex", null, tvText(Lang.tv_settings_form_danmaku_rule_placeholder))),
        load = { TvFormData(mapOf("regex" to "")) },
        save = { v ->
            val regex = v["regex"].orEmpty().trim()
            val rules = GlobalKoin.get<DanmakuRegexFilterRepository>()
            when {
                regex.isEmpty() -> tvFormError(tvText(Lang.tv_settings_form_danmaku_rule_empty))
                runCatching { Regex(regex, RegexOption.IGNORE_CASE) }.isFailure -> tvFormError(tvText(Lang.tv_settings_form_danmaku_rule_invalid))
                rules.flow.first().any { it.regex == regex } -> tvFormError(tvText(Lang.tv_settings_form_danmaku_rule_duplicate))
                else -> {
                    rules.add(DanmakuRegexFilter(id = Uuid.randomString(), name = "", regex = regex, enabled = true))
                    tvFormOk(tvText(Lang.tv_settings_form_danmaku_rule_added))
                }
            }
        },
        status = { danmakuRuleStatus(GlobalKoin.get<DanmakuRegexFilterRepository>().flow.first()) },
    )

    /** 已有的屏蔽规则: 一行一条, 停用的标出来; 没有时不显示. */
    fun danmakuRuleStatus(rules: List<DanmakuRegexFilter>): TvText? {
        if (rules.isEmpty()) return null
        val lines = rules.map { if (it.enabled) tvText(it.regex) else tvText(Lang.tv_settings_form_danmaku_rule_disabled, it.regex) }
        return TvText.Join(listOf(tvText(Lang.tv_settings_form_danmaku_rule_status, rules.size)) + lines, separator = "\n")
    }

    // ---- 观看偏好 ----

    /**
     * 偏好的字幕组: 越靠前优先级越高 (设置页那一条用逗号分隔, 两种都认). 选版本时当正则用 (播放与订阅下载两套都用这一份),
     * 每一条都要编译得过, 有一条不行整次不存, 说是哪一条.
     */
    val preferredAlliances = linesForm(
        key = "preferredAlliances",
        page = TvFormPage.Play,
        settings = { defaultMediaPreference },
        read = { it.alliancePatterns.orEmpty() },
        write = { copy(alliancePatterns = it) },
        placeholder = tvText(Lang.settings_media_any),
        splitCommas = true,
        accepts = ::isRegex,
        invalid = Lang.tv_settings_form_invalid_regex,
    )

    val excludedAlliances = linesForm(
        key = "excludedAlliances",
        page = TvFormPage.Play,
        settings = { defaultMediaPreference },
        read = { it.excludedAlliancePatterns.orEmpty() },
        write = { copy(excludedAlliancePatterns = it) },
        placeholder = tvText(Lang.settings_media_excluded_alliance_none),
        splitCommas = true,
    )

    /** 排除的标题关键词: 标题或线路名匹配到任意一条的不自动选 (见 MediaPreference.excludedTitlePatterns). */
    val excludedTitles = linesForm(
        key = "excludedTitles",
        page = TvFormPage.Play,
        settings = { defaultMediaPreference },
        read = { it.excludedTitlePatterns.orEmpty() },
        write = { copy(excludedTitlePatterns = it) },
        placeholder = tvText(Lang.settings_media_excluded_alliance_none),
        splitCommas = true,
    )

    /** 标题须包含: 写了以后一条都没匹配到的不自动选 (见 MediaPreference.requiredTitlePatterns). */
    val requiredTitles = linesForm(
        key = "requiredTitles",
        page = TvFormPage.Play,
        settings = { defaultMediaPreference },
        read = { it.requiredTitlePatterns.orEmpty() },
        write = { copy(requiredTitlePatterns = it) },
        placeholder = tvText(Lang.settings_media_any),
        splitCommas = true,
    )

    // ---- BT ----

    /** 额外的 tracker: BT 下载开始前与内置 tracker 一起添加 (见 AnitorrentEngine). */
    val extraTrackers = linesForm(
        key = "extraTrackers",
        page = TvFormPage.Bt,
        settings = { anitorrentConfig },
        read = { splitFormLines(it.extraTrackers) },
        write = { copy(extraTrackers = it.joinToString("\n")) },
        accepts = ::isTrackerUrl,
        invalid = Lang.tv_settings_form_invalid_tracker,
    )

    /** tracker 列表的订阅地址: 存下就开始拉 (TrackerSubscriptionRepository.keepUpdated 跟着地址走), 每天重拉一次. */
    val trackerSubscriptions = linesForm(
        key = "trackerSubscriptions",
        page = TvFormPage.Bt,
        settings = { anitorrentConfig },
        read = { splitFormLines(it.trackerSubscriptionUrls) },
        write = { copy(trackerSubscriptionUrls = it.joinToString("\n")) },
        accepts = ::isWebUrl,
        invalid = Lang.tv_settings_form_invalid_url,
        status = { trackerSubscriptionStatus(GlobalKoin.get<TrackerSubscriptionRepository>().entries.first()) },
        actions = listOf(
            TvFormAction("refresh", Lang.tv_settings_form_trackers_refresh) {
                val entries = GlobalKoin.get<TrackerSubscriptionRepository>().refresh(reuseRecent = false)
                if (entries.isEmpty()) {
                    tvFormError(tvText(Lang.tv_settings_form_trackers_no_urls))
                } else {
                    tvFormOk(trackerSubscriptionTotal(entries))
                }
            },
        ),
    )

    // Peer 过滤 (同设置页「Peer 过滤和屏蔽设置」): 规则文字在这里填, 各项开关是清单里的原生行.
    // 黑名单总是生效; 三类本地规则在对应开关打开时才生效 (见 TorrentPeerConfig.createRuleWithEnabled)

    val peerIpBlackList = linesForm(
        key = "peerIpBlackList",
        page = TvFormPage.Bt,
        settings = { torrentPeerConfig },
        read = { it.ipBlackList },
        write = { copy(ipBlackList = it) },
        // 黑名单与 IP 规则一样交给 PeerIpFilter 解析, 解析不了的那条不生效
        accepts = ::isIpPattern,
        invalid = Lang.tv_settings_form_invalid_ip,
    )

    val peerIpRules = linesForm(
        key = "peerIpRules",
        page = TvFormPage.Bt,
        settings = { torrentPeerConfig },
        read = { it.localRule.blockedIpPattern },
        write = { copy(localRule = localRule.copy(blockedIpPattern = it)) },
        accepts = ::isIpPattern,
        invalid = Lang.tv_settings_form_invalid_ip,
    )

    /** 规则在建过滤器时直接编译 (PeerIdFilter), 写错的正则不能存进去. */
    val peerIdRules = linesForm(
        key = "peerIdRules",
        page = TvFormPage.Bt,
        settings = { torrentPeerConfig },
        read = { it.localRule.blockedIdRegex },
        write = { copy(localRule = localRule.copy(blockedIdRegex = it)) },
        accepts = ::isRegex,
        invalid = Lang.tv_settings_form_invalid_regex,
    )

    val peerClientRules = linesForm(
        key = "peerClientRules",
        page = TvFormPage.Bt,
        settings = { torrentPeerConfig },
        read = { it.localRule.blockedClientRegex },
        write = { copy(localRule = localRule.copy(blockedClientRegex = it)) },
        accepts = ::isRegex,
        invalid = Lang.tv_settings_form_invalid_regex,
    )

    /**
     * PikPak 的账号. 密码只写不读: 留空保持原来的. 换账号时一并清掉密码与登录会话, 换密码时清掉会话, 下次用到 PikPak 时引擎按新的
     * 账号密码重新登录 (见 [pikpakCredentials]). 这台设备上没有 PikPak 时不列.
     */
    val pikpak = TvSettingsForm(
        key = "pikpak",
        page = TvFormPage.Bt,
        fields = listOf(
            TvFormField.Text("username", tvText(Lang.settings_pikpak_username), tvText(Lang.settings_pikpak_username_placeholder)),
            TvFormField.Password("password", tvText(Lang.settings_pikpak_password)),
        ),
        load = {
            val config = repository.pikpakConfig.flow.first()
            TvFormData(mapOf("username" to config.username), if (config.password.isEmpty()) emptySet() else setOf("password"))
        },
        save = { v ->
            val settings = repository.pikpakConfig
            val new = pikpakCredentials(settings.flow.first(), v["username"].orEmpty(), v["password"].orEmpty())
            when {
                new == null -> tvFormOk(tvText(Lang.tv_settings_form_no_change))
                else -> {
                    settings.set(new)
                    tvFormOk(
                        tvText(
                            when {
                                new.username.isEmpty() -> Lang.tv_settings_form_pikpak_cleared
                                new.password.isEmpty() -> Lang.tv_settings_form_pikpak_need_password
                                else -> Lang.tv_settings_form_pikpak_saved
                            },
                        ),
                    )
                }
            }
        },
        status = { pikpakStatus(repository.pikpakConfig.flow.first()) },
        actions = listOf(TvFormAction("test", Lang.tv_settings_form_pikpak_test) { testPikPak() }),
        available = { GlobalKoin.getOrNull<PikPakEngine>() != null },
    )

    /** 账号现在怎样: 登录过 / 填好了 (用到时登录) / 还缺密码 / 还没账号; 没打开「启用 PikPak」时再说一句. */
    fun pikpakStatus(config: PikPakConfig): TvText {
        val status = tvText(
            when {
                config.refreshToken.isNotEmpty() -> Lang.tv_settings_form_pikpak_status_signed_in
                config.username.isNotEmpty() && config.password.isNotEmpty() -> Lang.tv_settings_form_pikpak_status_ready
                config.username.isNotEmpty() -> Lang.tv_settings_form_pikpak_status_no_password
                else -> Lang.tv_settings_form_pikpak_status_no_account
            },
        )
        return if (config.enabled) status else tvText(Lang.tv_settings_form_pikpak_status_disabled, status)
    }

    /**
     * 填的用户名 (去掉首尾空白) 与密码换成新的设置; 什么都没变时返回 null.
     * - 换了用户名: 存新用户名与这次填的密码 (没填就是空), 清掉会话; 「旧缓存清理」的回答属于旧账号, 一并清掉. 用户名清空 = 去掉账号.
     * - 用户名没变、填了密码: 换密码并清掉会话.
     * - 用户名没变、密码留空: 不动 (密码框总是空的, 留空不能当成清除).
     */
    fun pikpakCredentials(old: PikPakConfig, username: String, password: String): PikPakConfig? {
        val name = username.trim()
        return when {
            name != old.username -> old.copy(
                username = name,
                password = if (name.isEmpty()) "" else password,
                refreshToken = "",
                legacyNoticeAnswered = false,
            )

            password.isNotEmpty() -> old.copy(password = password, refreshToken = "")
            else -> null
        }
    }

    /** 用当前账号读一次网盘用量 (同设置页「网盘状态」), 顺带确认账号密码能登录. 要开着 PikPak、账号填全才测得了. */
    private suspend fun testPikPak(): TvFormResult {
        val engine = GlobalKoin.getOrNull<PikPakEngine>() ?: return tvFormError(tvText(Lang.tv_settings_form_pikpak_not_configured))
        return try {
            val usage = withTimeoutOrNull(PIKPAK_TEST_TIMEOUT) { Result.success(engine.driveUsage()) }
                ?: return tvFormError(tvText(Lang.tv_settings_form_pikpak_timeout))
            val u = usage.getOrNull() ?: return tvFormError(tvText(Lang.tv_settings_form_pikpak_not_configured))
            val free = (u.accountLimitBytes - u.accountUsedBytes).coerceAtLeast(0L).bytes
            tvFormOk(tvText(Lang.tv_settings_form_pikpak_test_ok, free.toString()))
        } catch (e: CancellationException) {
            throw e
        } catch (_: PikPakNotConfiguredException) {
            tvFormError(tvText(Lang.tv_settings_form_pikpak_not_configured))
        } catch (e: Exception) {
            logger.warn(e) { "PikPak test failed" }
            tvFormError(tvText(Lang.tv_settings_form_pikpak_test_failed, e.message?.takeIf { it.isNotBlank() } ?: e::class.simpleName.orEmpty()))
        }
    }

    /** 清单里全部表单 (控制台与测试按它找). */
    val all: List<TvSettingsForm> by lazy {
        listOf(
            proxy, tmdbImages, bangumiMirror, danmakuRule, preferredAlliances, excludedAlliances, excludedTitles, requiredTitles,
            extraTrackers, trackerSubscriptions, peerIpBlackList, peerIpRules, peerIdRules, peerClientRules, pikpak,
        )
    }

    /**
     * 一行一条的表单 (一个多行输入框): 存时拆成列表 ([splitFormLines]), 有一行不满足 [accepts] 就整次不存, 提示 [invalid] (参数是那一行).
     */
    private fun <T> linesForm(
        key: String,
        page: TvFormPage,
        settings: SettingsRepository.() -> Settings<T>,
        read: (T) -> List<String>,
        write: T.(List<String>) -> T,
        placeholder: TvText? = null,
        splitCommas: Boolean = false,
        accepts: ((String) -> Boolean)? = null,
        invalid: StringResource = Lang.tv_settings_form_invalid_line,
        status: (suspend () -> TvText?)? = null,
        actions: List<TvFormAction> = emptyList(),
    ) = TvSettingsForm(
        key = key,
        page = page,
        fields = listOf(TvFormField.Lines("lines", null, placeholder, splitCommas)),
        load = { TvFormData(mapOf("lines" to read(repository.settings().flow.first()).joinToString("\n"))) },
        save = { v ->
            val lines = splitFormLines(v["lines"].orEmpty(), splitCommas)
            val bad = accepts?.let { ok -> lines.firstOrNull { !ok(it) } }
            val target = repository.settings()
            when {
                bad != null -> tvFormError(tvText(invalid, bad))
                read(target.flow.first()) == lines -> tvFormOk(tvText(Lang.tv_settings_form_no_change))
                else -> {
                    target.update { write(lines) }
                    tvFormOk(tvText(Lang.tv_settings_form_saved))
                }
            }
        },
        status = status,
        actions = actions,
    )

    private val TRACKER_SCHEMES = listOf("udp://", "http://", "https://", "ws://", "wss://")
    private fun isTrackerUrl(line: String): Boolean = TRACKER_SCHEMES.any { line.startsWith(it, ignoreCase = true) }
    private fun isWebUrl(line: String): Boolean =
        listOf("http://", "https://").any { line.startsWith(it, ignoreCase = true) && line.length > it.length }

    /** Peer 的 IP 规则: 与过滤时同一个解析器 ([IpSeqRange]) 认得的写法. */
    fun isIpPattern(line: String): Boolean = runCatching { IpSeqRange.parse(line) }.isSuccess
    fun isRegex(line: String): Boolean = runCatching { Regex(line) }.isSuccess

    private val CONNECTION_TEST_TIMEOUT = 25.seconds

    /** 读用量前可能要先登录 (登录接口限流, 慢的时候十几秒). */
    private val PIKPAK_TEST_TIMEOUT = 30.seconds
}

/**
 * tracker 订阅的状态: 订阅里一共多少个, 各个地址拉到多少、什么时候、没拉成的原因. 没填地址时为 null. [time] 把拉取时间写成字 (测试换掉它).
 */
internal fun trackerSubscriptionStatus(entries: List<TrackerSubscriptionEntry>, time: (Long) -> String = ::trackerFetchTime): TvText? {
    if (entries.isEmpty()) return null
    val lines = entries.map { e ->
        val reason = e.error?.let { if (it == TrackerSubscriptionEntry.EMPTY_LIST) tvText(Lang.tv_settings_form_trackers_empty_list) else tvText(it) }
        when {
            reason == null && e.fetchedAtMillis > 0 -> tvText(Lang.tv_settings_form_trackers_entry, e.url, e.trackers.size, time(e.fetchedAtMillis))
            reason == null -> tvText(Lang.tv_settings_form_trackers_entry_never, e.url)
            e.trackers.isNotEmpty() -> tvText(Lang.tv_settings_form_trackers_entry_stale, e.url, reason, time(e.fetchedAtMillis), e.trackers.size)
            else -> tvText(Lang.tv_settings_form_trackers_entry_failed, e.url, reason)
        }
    }
    return TvText.Join(listOf(trackerSubscriptionTotal(entries)) + lines, separator = "\n")
}

private fun trackerSubscriptionTotal(entries: List<TrackerSubscriptionEntry>): TvText =
    tvText(Lang.tv_settings_form_trackers_total, entries.flatMap { it.trackers }.distinct().size)

/** 拉取时间: 月-日 时:分 (本地时区). */
private fun trackerFetchTime(millis: Long): String {
    val t = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
    fun two(n: Int) = n.toString().padStart(2, '0')
    return "${two(t.month.ordinal + 1)}-${two(t.day)} ${two(t.hour)}:${two(t.minute)}"
}
