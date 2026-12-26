/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import kotlinx.coroutines.flow.first
import me.him188.ani.app.data.models.preference.BangumiEndpointSettings
import me.him188.ani.app.data.models.preference.BangumiRouteKind
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.foundation.BangumiEndpointProvider
import me.him188.ani.app.domain.foundation.BangumiMirrorConsent
import me.him188.ani.app.domain.foundation.BangumiMirrorListRepository
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_network_bangumi_custom
import me.him188.ani.app.ui.lang.settings_network_bangumi_mirror_credentials
import me.him188.ani.app.ui.lang.settings_network_bangumi_mirror_credentials_off_confirm
import me.him188.ani.app.ui.lang.settings_network_bangumi_mirror_credentials_off_message
import me.him188.ani.app.ui.lang.settings_network_bangumi_mirror_credentials_off_title
import me.him188.ani.app.ui.lang.settings_network_bangumi_mirror_credentials_on
import me.him188.ani.app.ui.lang.settings_network_bangumi_mirror_credentials_risk_confirm
import me.him188.ani.app.ui.lang.settings_network_bangumi_mirror_credentials_risk_message
import me.him188.ani.app.ui.lang.settings_network_bangumi_mirror_credentials_risk_title
import me.him188.ani.app.ui.lang.settings_network_bangumi_no_login_notice
import me.him188.ani.app.ui.lang.settings_network_bangumi_route_custom_description
import me.him188.ani.app.ui.lang.settings_network_bangumi_route_ech
import me.him188.ani.app.ui.lang.settings_network_bangumi_route_ech_description
import me.him188.ani.app.ui.lang.settings_network_bangumi_route_mirrors
import me.him188.ani.app.ui.lang.settings_network_bangumi_route_mirrors_description
import me.him188.ani.app.ui.lang.settings_network_bangumi_route_origin
import me.him188.ani.app.ui.lang.settings_network_bangumi_route_origin_description
import me.him188.ani.app.ui.lang.tv_settings_bangumi_custom_hint
import me.him188.ani.app.ui.lang.tv_settings_paragraphs
import org.jetbrains.compose.resources.StringResource

/** 画「Bangumi 连接方式」那一组开关要看的: 存着的设置、现在的镜像清单、登录了没有、这台设备能不能加密直连. */
data class BangumiRouteState(
    val settings: BangumiEndpointSettings,
    val mirrors: List<String>,
    val loggedIn: Boolean,
    val echAvailable: Boolean,
) {
    companion object {
        /** 现读一份 (设置页之外用, 如 Web 控制台). */
        suspend fun read(): BangumiRouteState = BangumiRouteState(
            settings = GlobalKoin.get<SettingsRepository>().bangumiEndpointSettings.flow.first(),
            mirrors = GlobalKoin.get<BangumiMirrorListRepository>().mirrors.first(),
            loggedIn = TvSettingsForms.bangumiLoggedIn(),
            echAvailable = GlobalKoin.get<BangumiEndpointProvider>().echAvailable,
        )
    }
}

/**
 * 「Bangumi 连接方式」那一组里的开关: 四条线路按尝试的先后排 (见 [BangumiRouteKind]), 加上只管第三方镜像的「登录与收藏同步也经过镜像」.
 * 名字、说明、什么时候列出来、拨之前要问什么都在这里, 设置清单 (电视与触屏) 与 Web 控制台 (ui-tv 的 RemoteBangumiRoutes) 照它画.
 *
 * [id] 是控制台接口里认它的名字; [route] 为 null = 不是线路.
 */
enum class BangumiRouteSwitch(val id: String, val route: BangumiRouteKind?, val title: StringResource) {
    ORIGIN(BangumiRouteKind.ORIGIN.id, BangumiRouteKind.ORIGIN, Lang.settings_network_bangumi_route_origin),
    CUSTOM(BangumiRouteKind.CUSTOM.id, BangumiRouteKind.CUSTOM, Lang.settings_network_bangumi_custom),
    ECH(BangumiRouteKind.ECH.id, BangumiRouteKind.ECH, Lang.settings_network_bangumi_route_ech),
    MIRRORS(BangumiRouteKind.MIRRORS.id, BangumiRouteKind.MIRRORS, Lang.settings_network_bangumi_route_mirrors),
    CREDENTIALS("credentials", null, Lang.settings_network_bangumi_mirror_credentials);

    /** 自建的要先填好地址 ([TvSettingsForms.bangumiMirror]), 加密直连要这台设备支持, 凭证那一项只在开着第三方镜像时有意义. */
    fun isVisible(state: BangumiRouteState): Boolean = when (this) {
        ORIGIN, MIRRORS -> true
        CUSTOM -> state.settings.customRoot != null
        ECH -> state.echAvailable
        CREDENTIALS -> state.settings.isEnabled(BangumiRouteKind.MIRRORS)
    }

    fun isOn(settings: BangumiEndpointSettings): Boolean =
        if (route == null) settings.allowCredentialsViaMirror else settings.isEnabled(route)

    fun turned(settings: BangumiEndpointSettings, on: Boolean): BangumiEndpointSettings =
        if (route == null) settings.copy(allowCredentialsViaMirror = on) else settings.withRoute(route, on)

    fun description(state: BangumiRouteState): TvText = when (this) {
        ORIGIN -> tvText(Lang.settings_network_bangumi_route_origin_description)
        CUSTOM -> tvText(Lang.settings_network_bangumi_route_custom_description, state.settings.customRoot.orEmpty())
        ECH -> tvText(Lang.settings_network_bangumi_route_ech_description)
        MIRRORS -> {
            val mirrors = tvText(Lang.settings_network_bangumi_route_mirrors_description, tvListText(state.mirrors.map { tvText(it) }))
            if (state.settings.customRoot != null) mirrors
            else tvText(Lang.tv_settings_paragraphs, mirrors, tvText(Lang.tv_settings_bangumi_custom_hint))
        }

        CREDENTIALS -> tvText(
            if (state.settings.allowCredentialsViaMirror) Lang.settings_network_bangumi_mirror_credentials_on
            else Lang.settings_network_bangumi_no_login_notice,
        )
    }

    /** 凭证那一项拨之前要确认的: 打开先了解风险; 关掉时已登录且只剩镜像, 先提醒后果. 线路不在这里问 (见 [needsMirrorConsent]). */
    fun confirm(state: BangumiRouteState, on: Boolean): TvSettingsConfirm? = when {
        this != CREDENTIALS -> null
        on -> TvSettingsConfirm(
            title = tvText(Lang.settings_network_bangumi_mirror_credentials_risk_title),
            text = tvText(Lang.settings_network_bangumi_mirror_credentials_risk_message),
            confirmLabel = tvText(Lang.settings_network_bangumi_mirror_credentials_risk_confirm),
            destructive = true,
        )

        asksMirrorConsent(state, on) -> TvSettingsConfirm(
            title = tvText(Lang.settings_network_bangumi_mirror_credentials_off_title),
            text = tvText(Lang.settings_network_bangumi_mirror_credentials_off_message),
            confirmLabel = tvText(Lang.settings_network_bangumi_mirror_credentials_off_confirm),
        )

        else -> null
    }

    /** 拨这条线路会让登录着的人只剩第三方镜像: 先让他选允许凭证经过镜像 / 退出登录 / 不改 (见 [BangumiMirrorConsent]). */
    fun needsMirrorConsent(state: BangumiRouteState, on: Boolean): Boolean = route != null && asksMirrorConsent(state, on)

    private fun asksMirrorConsent(state: BangumiRouteState, on: Boolean): Boolean =
        BangumiMirrorConsent.check(state.settings, turned(state.settings, on), state.loggedIn, state.echAvailable) != null
}
