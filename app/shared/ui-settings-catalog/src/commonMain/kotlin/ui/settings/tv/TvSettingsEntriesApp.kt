/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import androidx.compose.ui.platform.UriHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.him188.ani.app.data.models.preference.ProxyConfig
import me.him188.ani.app.data.network.protocol.ReleaseClass
import me.him188.ani.app.data.repository.player.DanmakuRegexFilterRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.data.repository.user.UserRepository
import me.him188.ani.app.domain.foundation.BangumiEndpointProvider
import me.him188.ani.app.domain.foundation.BangumiLoginPath
import me.him188.ani.app.domain.session.SessionManager
import me.him188.ani.app.domain.session.auth.BangumiOAuthManager
import me.him188.ani.app.domain.settings.ProxyProvider
import me.him188.ani.app.domain.settings.unreachableProxyOf
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.platform.MeteredNetworkDetector
import me.him188.ani.app.platform.currentAniBuildConfig
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.login_paired_device_qr
import me.him188.ani.app.ui.lang.login_paired_device_title
import me.him188.ani.app.ui.lang.login_paired_device_tv
import me.him188.ani.app.ui.lang.touch_profile_export
import me.him188.ani.app.ui.lang.touch_profile_export_description
import me.him188.ani.app.ui.lang.touch_profile_import
import me.him188.ani.app.ui.lang.touch_profile_import_description
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.oauth_bangumi_help_activation_failed
import me.him188.ani.app.ui.lang.oauth_bangumi_help_activation_failed_content
import me.him188.ani.app.ui.lang.oauth_bangumi_help_bangumi_desc
import me.him188.ani.app.ui.lang.oauth_bangumi_help_bangumi_desc_content
import me.him188.ani.app.ui.lang.oauth_bangumi_help_cant_receive_email
import me.him188.ani.app.ui.lang.oauth_bangumi_help_cant_receive_email_content
import me.him188.ani.app.ui.lang.oauth_bangumi_help_register_choose
import me.him188.ani.app.ui.lang.oauth_bangumi_help_register_choose_content
import me.him188.ani.app.ui.lang.oauth_bangumi_help_title
import me.him188.ani.app.ui.lang.oauth_bangumi_help_website_blocked
import me.him188.ani.app.ui.lang.oauth_bangumi_help_website_blocked_content
import me.him188.ani.app.ui.lang.oauth_bangumi_help_wrong_captcha
import me.him188.ani.app.ui.lang.oauth_bangumi_help_wrong_captcha_content
import me.him188.ani.app.ui.lang.oauth_bangumi_stage_exchanging
import me.him188.ani.app.ui.lang.oauth_bangumi_via_ech
import me.him188.ani.app.ui.lang.oauth_bangumi_via_mirror
import me.him188.ani.app.ui.lang.profile_pending_hint
import me.him188.ani.app.ui.lang.search_tv_remote_unavailable
import me.him188.ani.app.ui.lang.settings_account_choose_profile_on_launch
import me.him188.ani.app.ui.lang.settings_account_choose_profile_on_launch_description
import me.him188.ani.app.ui.lang.settings_account_clear_records
import me.him188.ani.app.ui.lang.settings_account_clear_records_description
import me.him188.ani.app.ui.lang.settings_account_convert_bangumi
import me.him188.ani.app.ui.lang.settings_account_convert_bangumi_description
import me.him188.ani.app.ui.lang.settings_account_convert_local
import me.him188.ani.app.ui.lang.settings_account_convert_local_description
import me.him188.ani.app.ui.lang.settings_account_local_description
import me.him188.ani.app.ui.lang.settings_account_local_title
import me.him188.ani.app.ui.lang.settings_account_logout
import me.him188.ani.app.ui.lang.settings_account_pending_local
import me.him188.ani.app.ui.lang.settings_account_pending_local_value
import me.him188.ani.app.ui.lang.settings_account_profile_nickname
import me.him188.ani.app.ui.lang.settings_account_profile_not_set
import me.him188.ani.app.ui.lang.settings_account_profile_user_id
import me.him188.ani.app.ui.lang.settings_danmaku_confirm
import me.him188.ani.app.ui.lang.settings_danmaku_regex_filter_group
import me.him188.ani.app.ui.lang.settings_debug_logged_out
import me.him188.ani.app.ui.lang.settings_debug_logout
import me.him188.ani.app.ui.lang.settings_debug_metered_network
import me.him188.ani.app.ui.lang.settings_debug_mode
import me.him188.ani.app.ui.lang.settings_debug_mode_description
import me.him188.ani.app.ui.lang.settings_debug_show_all_episodes
import me.him188.ani.app.ui.lang.settings_debug_show_all_episodes_description
import me.him188.ani.app.ui.lang.settings_log_export_file
import me.him188.ani.app.ui.lang.settings_log_file_not_found
import me.him188.ani.app.ui.lang.settings_log_send_to_phone
import me.him188.ani.app.ui.lang.settings_log_send_to_phone_failed
import me.him188.ani.app.ui.lang.settings_log_send_to_phone_no_network
import me.him188.ani.app.ui.lang.settings_storage_backup_op_backup_error
import me.him188.ani.app.ui.lang.settings_storage_backup_op_export_file
import me.him188.ani.app.ui.lang.settings_storage_backup_op_export_file_description
import me.him188.ani.app.ui.lang.settings_storage_backup_op_export_file_done
import me.him188.ani.app.ui.lang.settings_storage_backup_op_import_file
import me.him188.ani.app.ui.lang.settings_storage_backup_op_import_file_description
import me.him188.ani.app.ui.lang.settings_storage_backup_op_import_file_invalid
import me.him188.ani.app.ui.lang.settings_storage_backup_op_restore_succees
import me.him188.ani.app.ui.lang.settings_storage_backup_op_restore_warning
import me.him188.ani.app.ui.lang.settings_update_auto_check
import me.him188.ani.app.ui.lang.settings_update_auto_check_description
import me.him188.ani.app.ui.lang.settings_update_auto_download
import me.him188.ani.app.ui.lang.settings_update_auto_download_description
import me.him188.ani.app.ui.lang.settings_update_check
import me.him188.ani.app.ui.lang.settings_update_check_failed
import me.him188.ani.app.ui.lang.settings_update_checking
import me.him188.ani.app.ui.lang.settings_update_checking_mirror
import me.him188.ani.app.ui.lang.settings_update_current_version
import me.him188.ani.app.ui.lang.settings_update_new_version
import me.him188.ani.app.ui.lang.settings_update_popup_downloading
import me.him188.ani.app.ui.lang.settings_update_popup_installing
import me.him188.ani.app.ui.lang.settings_update_type
import me.him188.ani.app.ui.lang.settings_update_type_stable_short
import me.him188.ani.app.ui.lang.settings_update_up_to_date
import me.him188.ani.app.ui.lang.settings_update_view_changelog
import me.him188.ani.app.ui.lang.touch_settings_login
import me.him188.ani.app.ui.lang.touch_settings_login_description
import me.him188.ani.app.ui.lang.tv_perf_diag_dialog_hint
import me.him188.ani.app.ui.lang.tv_perf_diag_latest
import me.him188.ani.app.ui.lang.tv_perf_diag_none
import me.him188.ani.app.ui.lang.tv_perf_diag_title
import me.him188.ani.app.ui.lang.tv_profile_switch
import me.him188.ani.app.ui.lang.tv_settings_account_bangumi
import me.him188.ani.app.ui.lang.tv_settings_bangumi_account_header
import me.him188.ani.app.ui.lang.tv_settings_danmaku_rule_delete_confirm
import me.him188.ani.app.ui.lang.tv_settings_danmaku_rule_hint
import me.him188.ani.app.ui.lang.tv_settings_danmaku_rules_add
import me.him188.ani.app.ui.lang.tv_settings_danmaku_rules_add_description
import me.him188.ani.app.ui.lang.tv_settings_danmaku_rules_delete
import me.him188.ani.app.ui.lang.tv_settings_debug_console
import me.him188.ani.app.ui.lang.tv_settings_debug_console_copied
import me.him188.ani.app.ui.lang.tv_settings_debug_console_description
import me.him188.ani.app.ui.lang.tv_settings_debug_console_off
import me.him188.ani.app.ui.lang.tv_settings_debug_crash
import me.him188.ani.app.ui.lang.tv_settings_debug_refresh_failed
import me.him188.ani.app.ui.lang.tv_settings_debug_refresh_ok
import me.him188.ani.app.ui.lang.tv_settings_debug_refresh_session
import me.him188.ani.app.ui.lang.tv_settings_delete
import me.him188.ani.app.ui.lang.tv_settings_log_export_description
import me.him188.ani.app.ui.lang.tv_settings_log_send_description
import me.him188.ani.app.ui.lang.tv_settings_login_failed
import me.him188.ani.app.ui.lang.tv_settings_login_failed_short
import me.him188.ani.app.ui.lang.tv_settings_login_header
import me.him188.ani.app.ui.lang.tv_settings_login_on_tv
import me.him188.ani.app.ui.lang.tv_settings_login_on_tv_description
import me.him188.ani.app.ui.lang.tv_settings_login_proxy_hint
import me.him188.ani.app.ui.lang.tv_settings_login_proxy_status
import me.him188.ani.app.ui.lang.tv_settings_login_qr
import me.him188.ani.app.ui.lang.tv_settings_login_qr_caption
import me.him188.ani.app.ui.lang.tv_settings_login_qr_description
import me.him188.ani.app.ui.lang.tv_settings_login_relay_unsupported
import me.him188.ani.app.ui.lang.tv_settings_login_success
import me.him188.ani.app.ui.lang.tv_settings_paragraphs
import me.him188.ani.app.ui.lang.tv_settings_profile_header
import me.him188.ani.app.ui.lang.tv_settings_qr_preparing
import me.him188.ani.app.ui.lang.tv_settings_switch_profile_description
import me.him188.ani.app.ui.lang.tv_settings_update_download_failed
import me.him188.ani.app.ui.lang.tv_settings_update_downloaded
import me.him188.ani.app.ui.lang.tv_settings_update_new_hint
import me.him188.ani.app.ui.lang.tv_settings_update_type_stable_description
import me.him188.ani.app.ui.lang.tv_settings_update_type_test
import me.him188.ani.app.ui.lang.tv_settings_update_type_test_description
import me.him188.ani.app.ui.lang.tv_settings_update_whats_new
import me.him188.ani.app.ui.lang.tv_settings_update_whats_new_description
import me.him188.ani.app.ui.settings.account.TouchProfileImportDialog
import me.him188.ani.app.ui.settings.account.exportCurrentProfileToFile
import me.him188.ani.app.ui.settings.tabs.AniHelperDestination
import me.him188.ani.app.ui.settings.tabs.log.LogLanShareState
import me.him188.ani.app.ui.settings.tabs.media.pickSettingsBackupFile
import me.him188.ani.app.ui.settings.tabs.media.saveSettingsBackupFile
import me.him188.ani.app.ui.update.AppUpdatePresentation
import me.him188.ani.app.ui.update.AppUpdateState
import me.him188.ani.app.ui.update.UpdateCheckProgress
import me.him188.ani.app.ui.update.UpdatePromptState
import kotlin.time.Duration.Companion.milliseconds

/** 账号、更新、日志、关于、调试用到的几份值. */
internal object TvAppSettingKeys {
    val account = TvSettingKey.Live("account") { deps -> deps.profile.stateFlow }
    val oauth = TvSettingKey.Live("oauth") { GlobalKoin.get<BangumiOAuthManager>().state }
    val loginRelay = TvSettingKey.Live("loginRelay") { deps -> deps.loginRelay }

    /** 此刻实际在用的代理 (跟随系统时是探到的那个): 登录失败时据此分辨是不是连不上代理. */
    val proxy = TvSettingKey.Live("effectiveProxy") { GlobalKoin.get<ProxyProvider>().proxy.map { TvEffectiveProxy(it) } }

    /** 怎么登录 (见 [BangumiLoginPath]): 不是 [BangumiLoginPath.BROWSER] 时授权走不通, 到控制台里登录. */
    val loginPath = TvSettingKey.Live("loginPath") { GlobalKoin.get<BangumiEndpointProvider>().loginPath }
    val update = TvSettingKey.Stored("update") { it.updateSettings }
    val updatePresentation = TvSettingKey.Live("updatePresentation") { deps -> deps.appUpdate.presentationFlow }
    val updateChecked = TvSettingKey.Live("updateChecked") { deps -> deps.updateChecked }
    val metered = TvSettingKey.Live("metered") { GlobalKoin.get<MeteredNetworkDetector>().isMeteredNetworkFlow }

    /** 「扫码传到手机」的服务此刻的样子 (焦点在那一行时才起). */
    val logShare = TvSettingKey.Live("logShare") { deps -> deps.logShare.map { TvLogShare(it) } }

    /** 最近一次性能诊断的结论 (没有时为 null). 没有性能诊断的设备上一直没有值 (那一行不显示). */
    val perfLatest = TvSettingKey.Live("perfLatest") { deps ->
        deps.platform.perfLatest?.map { TvOptionalText(it?.let(::tvText)) } ?: emptyFlow()
    }

    /** 性能诊断此刻在做什么 (录制时每半秒更新剩余秒数). */
    val perfStatus = TvSettingKey.Live("perfStatus") { deps -> deps.platform.perfStatus?.map { TvOptionalText(it) } ?: emptyFlow() }

    /** debug 包调试接口的地址; 没有调试接口的端一直没有值 (那一行不显示). */
    val debugConsoleUrl = TvSettingKey.Live("debugConsoleUrl") { deps ->
        deps.platform.debugConsole?.url?.map { TvConsoleUrl(it) } ?: emptyFlow()
    }
}

/** 可能没有的一段字 (实时值不能是 null). */
data class TvOptionalText(val text: TvText?)

/** 「扫码传到手机」的服务; null = 没起 (实时值不能是 null, 包一层). */
internal data class TvLogShare(val state: LogLanShareState?)

// ---- 账号 ----

/**
 * 账号 (主页点头像就到这一页), 从上到下: 用户 (切换用户、改成本地 / Bangumi 用户这些, 放最前面免得被下面的长列表挤到看不到) →
 * Bangumi 登录 (没登录或登录失效时是登录入口: 扫码登录、在电视上登录; 登录着是你是谁、退出登录) →
 * 注册与登录的常见问题 (没登录时, 在最下面). 多用户的增删改在选人页与手机控制台里. 通知与我的反馈在侧边栏的「通知」里.
 */
internal fun TvSettingsItemsBuilder.accountItems() {
    val account = TvAppSettingKeys.account
    val keys = listOf(account)
    fun TvSettingsValues.isLocal() = this[account]?.selfInfo?.isLocalProfile == true
    fun TvSettingsValues.nickname() = this[account]?.selfInfo?.selfInfo?.nickname?.takeIf { it.isNotBlank() }?.let { tvText(it) }
        ?: tvText(Lang.settings_account_profile_not_set)

    // ---- 用户 ----
    header(Lang.tv_settings_profile_header, visible = { it[account]?.canSwitchProfile == true })
    // 打开选人页 (同主页头像浮出的「切换用户」); 平板模式不给
    run(
        Lang.tv_profile_switch, Lang.tv_settings_switch_profile_description, keys = keys + TvSettingKeys.platform + TvSettingKeys.touchPage,
        visible = { it[account]?.canSwitchProfile == true && it[TvSettingKeys.platform]?.showProfilePicker != null && it[TvSettingKeys.touchPage] != true },
    ) { env -> env.deps.platform.showProfilePicker?.invoke() }
    // 本地用户的名字 (个人资料用名字当昵称)
    action(Lang.settings_account_profile_nickname, keys = keys, visible = { it.isLocal() }, value = { it.nickname() }) { emptyList() }
    action(
        Lang.settings_account_local_title, Lang.settings_account_local_description, keys = keys,
        visible = { it.isLocal() },
    ) { emptyList() }
    run(
        Lang.settings_account_convert_bangumi, Lang.settings_account_convert_bangumi_description, keys = keys,
        visible = { it.isLocal() && it[account]?.canConvertToBangumi == true },
    ) { env -> env.show(TvSettingsOverlay.Dialog { dismiss -> TvConvertToBangumiDialog(env.deps.profile, dismiss) }) }
    run(
        Lang.settings_account_convert_local, Lang.settings_account_convert_local_description, keys = keys,
        visible = { !it.isLocal() && it[account]?.canConvertToLocal == true },
    ) { env -> env.show(TvSettingsOverlay.Dialog { dismiss -> TvConvertToLocalDialog(env.deps.profile, dismiss) }) }
    // 本地用户改成 Bangumi 用户后还没登录: 之前的本地收藏还在, 登录后再选合并还是删除
    action(
        Lang.settings_account_pending_local, keys = keys,
        value = { v -> tvText(Lang.settings_account_pending_local_value, v[account]?.pendingLocalCollections ?: 0) },
        details = { v -> tvText(Lang.profile_pending_hint, v[account]?.pendingLocalCollections ?: 0) },
        visible = { (it[account]?.pendingLocalCollections ?: 0) > 0 },
    ) { emptyList() }
    run(
        Lang.settings_account_clear_records, Lang.settings_account_clear_records_description, keys = keys,
        visible = { it.isLocal() },
    ) { env -> env.show(TvSettingsOverlay.Dialog { dismiss -> TvClearRecordsDialog(env.deps.profile, dismiss) }) }
    // 本地用户导出成文件 / 从文件导入 (见 TouchProfileArchive): 电视上在 Web 控制台里做, 触屏版在这里
    run(
        Lang.touch_profile_export, Lang.touch_profile_export_description, keys = listOf(account, TvSettingKeys.touchPage),
        visible = { it.isLocal() && it[TvSettingKeys.touchPage] == true },
    ) { env -> exportCurrentProfileToFile(env.toast) }
    run(
        Lang.touch_profile_import, Lang.touch_profile_import_description, keys = listOf(account, TvSettingKeys.touchPage), chevron = true,
        visible = { it.isLocal() && it[TvSettingKeys.touchPage] == true },
    ) { env -> env.show(TvSettingsOverlay.Dialog { dismiss -> TouchProfileImportDialog(dismiss) }) }
    // 整台电视一份, 不跟着当前用户; 两个以上用户时才有. 触屏版不给多用户的设置
    toggleOf(
        keys + TvSettingKeys.touchPage, Lang.settings_account_choose_profile_on_launch,
        description = { tvText(Lang.settings_account_choose_profile_on_launch_description) },
        visible = { it[account]?.chooseProfileOnLaunch != null && it[TvSettingKeys.touchPage] != true },
        read = { it[account]?.chooseProfileOnLaunch == true },
        write = { on -> listOf(TvSettingsEdit.Run { env -> env.deps.profile.setChooseProfileOnLaunch(on) }) },
    )

    // ---- Bangumi 登录 ----
    loginItems()
    header(Lang.tv_settings_bangumi_account_header, visible = { !it.isLocal() && !it.needsLogin() })
    action(
        Lang.settings_account_profile_nickname, keys = keys,
        visible = { !it.isLocal() && !it.needsLogin() },
        value = { it.nickname() },
    ) { emptyList() }
    action(
        Lang.tv_settings_account_bangumi, keys = keys,
        value = { v ->
            v[account]?.selfInfo?.selfInfo?.bangumiUsername?.let { tvText(it) } ?: tvText(Lang.settings_account_profile_not_set)
        },
        visible = { !it.isLocal() && !it.needsLogin() },
    ) { emptyList() }
    action(
        Lang.settings_account_profile_user_id, keys = keys,
        value = { v -> v[account]?.selfInfo?.selfInfo?.id?.let { tvText(it.toString()) } ?: tvText(Lang.settings_account_profile_not_set) },
        visible = { !it.isLocal() && !it.needsLogin() },
    ) { emptyList() }
    run(
        Lang.settings_account_logout, keys = keys,
        visible = { !it.isLocal() && it[account]?.selfInfo?.isSessionValid == true },
    ) { env -> env.show(TvSettingsOverlay.Dialog { dismiss -> TvLogoutDialog(env.deps.profile, dismiss) }) }

    // ---- 注册与登录的常见问题 (没登录时, 最下面) ----
    loginHelpItems()
}

/** 是 Bangumi 用户 (不是本地用户) 而且没登录 / 登录失效了. */
private fun TvSettingsValues.needsLogin(): Boolean {
    val info = this[TvAppSettingKeys.account]?.selfInfo ?: return false
    return !info.isLocalProfile && info.isSessionValid == false
}

/** [config] 为 null = 没用代理. */
internal data class TvEffectiveProxy(val config: ProxyConfig?)

/** 登录 Bangumi (没登录时, 在账号那一类「用户」那几行下面). */
private fun TvSettingsItemsBuilder.loginItems() {
    val account = TvAppSettingKeys.account
    val oauth = TvAppSettingKeys.oauth
    val relay = TvAppSettingKeys.loginRelay
    val path = TvAppSettingKeys.loginPath
    val touchPage = TvSettingKeys.touchPage
    val keys = listOf(account, oauth, relay, path, touchPage)
    header(Lang.tv_settings_login_header, visible = { it.needsLogin() })
    // 有整页的登录页时 (触屏) 只给这一行: 那一页按线路给授权、账号密码或个人令牌
    run(
        Lang.touch_settings_login, Lang.touch_settings_login_description, keys = keys, chevron = true,
        visible = { it.needsLogin() && it[touchPage] == true },
    ) { env -> env.deps.touch?.openBangumiLogin() }
    // 焦点停上去就发起一次经 Worker 中转的授权, 授权页地址画成二维码; 离开不取消 (手机上可能正授权到一半), 确定换一张
    action(
        Lang.tv_settings_login_qr, keys = keys + TvAppSettingKeys.proxy + TvSettingKeys.platform,
        value = { v -> loginStatus(v[oauth]) },
        // 说明只写怎么做 (码占了说明栏一大块, 长了会被截掉); 连不上代理时写怎么办
        details = { v ->
            when {
                v[path] == BangumiLoginPath.PERSONAL_TOKEN -> tvText(Lang.oauth_bangumi_via_mirror)
                v[path] == BangumiLoginPath.TV_WEB_LOGIN -> tvText(Lang.oauth_bangumi_via_ech)
                unreachableProxy(v) != null -> tvText(Lang.tv_settings_login_proxy_hint)
                else -> tvText(Lang.tv_settings_login_qr_description)
            }
        },
        visible = { it.needsLogin() && it[touchPage] != true && it[TvSettingKeys.platform]?.startRelayLogin != null },
        qr = { v -> loginQr(v) },
        whileFocused = { env -> ensureLoginRelay(env) },
    ) { listOf(TvSettingsEdit.Run { env -> startLoginRelay(env) }) }
    run(
        Lang.tv_settings_login_on_tv, Lang.tv_settings_login_on_tv_description, keys = keys,
        visible = { v ->
            v.needsLogin() && v[touchPage] != true && v[path] == BangumiLoginPath.BROWSER &&
                GlobalKoin.get<BangumiOAuthManager>().inAppBrowserSupported
        },
    ) {
        val manager = GlobalKoin.get<BangumiOAuthManager>()
        manager.resetIfFinished()
        manager.startInAppBrowser()
    }
    // 在手机或平板上操作, 这一行给出连接这台电视的码与怎么做; 触屏的在登录页里 (见 PairedDeviceLogin)
    action(
        Lang.login_paired_device_title, Lang.login_paired_device_tv, keys = keys + TvSettingKeys.consoleUrl,
        visible = { it.needsLogin() && it[touchPage] != true && it[path] != BangumiLoginPath.PERSONAL_TOKEN },
        qr = { v -> consoleQr(v, "")?.copy(caption = tvText(Lang.login_paired_device_qr)) },
    ) { emptyList() }
}

/** 注册与登录的常见问题 (没登录时, 在账号页最下面). */
private fun TvSettingsItemsBuilder.loginHelpItems() {
    val keys = listOf(TvAppSettingKeys.account)
    header(Lang.oauth_bangumi_help_title, visible = { it.needsLogin() })
    for ((question, answer) in LOGIN_HELP) {
        action(question, answer, keys = keys, visible = { it.needsLogin() }) { emptyList() }
    }
}

/** 注册与登录的常见问题 (同原来授权页的「帮助」): 标题是问题, 说明栏是回答. */
private val LOGIN_HELP = listOf(
    Lang.oauth_bangumi_help_bangumi_desc to Lang.oauth_bangumi_help_bangumi_desc_content,
    Lang.oauth_bangumi_help_register_choose to Lang.oauth_bangumi_help_register_choose_content,
    Lang.oauth_bangumi_help_wrong_captcha to Lang.oauth_bangumi_help_wrong_captcha_content,
    Lang.oauth_bangumi_help_cant_receive_email to Lang.oauth_bangumi_help_cant_receive_email_content,
    Lang.oauth_bangumi_help_activation_failed to Lang.oauth_bangumi_help_activation_failed_content,
    Lang.oauth_bangumi_help_website_blocked to Lang.oauth_bangumi_help_website_blocked_content,
)

private fun loginStatus(state: BangumiOAuthManager.State?): TvText? = when (state) {
    BangumiOAuthManager.State.Exchanging -> tvText(Lang.oauth_bangumi_stage_exchanging)
    is BangumiOAuthManager.State.Failed -> tvText(Lang.tv_settings_login_failed_short)
    else -> null
}

private fun loginQr(v: TvSettingsValues): TvQr? {
    // 不走官方 / 自建时授权走不通: 码换成控制台的账号页 (加密直连填账号密码, 镜像用个人令牌)
    if (v[TvAppSettingKeys.loginPath] != BangumiLoginPath.BROWSER) return consoleQr(v, "#settings/account")
    val relay = v[TvAppSettingKeys.loginRelay] ?: TvLoginRelay()
    relay.problem?.let { return TvQr(null, status = it) }
    return when (val state = v[TvAppSettingKeys.oauth]) {
        BangumiOAuthManager.State.Exchanging -> TvQr(null, status = tvText(Lang.oauth_bangumi_stage_exchanging))
        BangumiOAuthManager.State.Success -> TvQr(null, status = tvText(Lang.tv_settings_login_success))
        is BangumiOAuthManager.State.Failed ->
            TvQr(null, status = unreachableProxy(v)?.let { tvText(Lang.tv_settings_login_proxy_status, it) } ?: tvText(Lang.tv_settings_login_failed))
        is BangumiOAuthManager.State.Authorizing ->
            if (relay.url != null && state.url == relay.url) TvQr(relay.url, caption = tvText(Lang.tv_settings_login_qr_caption))
            else TvQr(null, status = tvText(Lang.tv_settings_qr_preparing))

        else -> TvQr(null, status = tvText(Lang.tv_settings_qr_preparing))
    }
}

/** 登录没成功是因为连不上代理时, 那个代理的地址 (见 unreachableProxyOf). */
private fun unreachableProxy(v: TvSettingsValues): String? {
    val failed = v[TvAppSettingKeys.oauth] as? BangumiOAuthManager.State.Failed ?: return null
    return unreachableProxyOf(failed.cause, v[TvAppSettingKeys.proxy]?.config)
}

/** 焦点到了扫码登录那一行: 这一页发起的授权还在等着就接着用那张码, 否则发起一次. */
private fun ensureLoginRelay(env: TvSettingsEnv) {
    val state = GlobalKoin.get<BangumiOAuthManager>().state.value
    val current = env.deps.loginRelay.value.url
    if (state is BangumiOAuthManager.State.Exchanging) return
    if (current != null && state is BangumiOAuthManager.State.Authorizing && state.url == current) return
    startLoginRelay(env)
}

/** 发起一次经 Worker 中转的授权 (见 [TvSettingsPlatform.startRelayLogin]), 授权页地址或起不了的原因放进 [TvSettingsDeps.loginRelay]. */
private fun startLoginRelay(env: TvSettingsEnv) {
    if (GlobalKoin.get<BangumiEndpointProvider>().loginPath.value != BangumiLoginPath.BROWSER) return
    val startRelay = env.deps.platform.startRelayLogin ?: return
    env.deps.loginRelay.value = when (val start = startRelay()) {
        is TvRelayLoginStart.Ready -> TvLoginRelay(start.url)
        TvRelayLoginStart.Unsupported -> TvLoginRelay(problem = tvText(Lang.tv_settings_login_relay_unsupported))
        TvRelayLoginStart.NoLan -> TvLoginRelay(problem = tvText(Lang.search_tv_remote_unavailable))
    }
}

// ---- 设置备份 (只有触屏版列) ----

/** 导出成文件 / 从文件导入 (内容同控制台导出的那份, 剪贴板里的备份存成文本文件也能导入); 导入会覆盖现在的设置, 先问一句. */
internal fun TvSettingsItemsBuilder.backupItems() {
    run(Lang.settings_storage_backup_op_export_file, Lang.settings_storage_backup_op_export_file_description) { env ->
        val saved = try {
            saveSettingsBackupFile(env.deps.settings.cacheDirectoryGroupState.onGetBackupData())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            env.toast(getStringOffMain(Lang.settings_storage_backup_op_backup_error))
            return@run
        }
        if (saved) env.toast(getStringOffMain(Lang.settings_storage_backup_op_export_file_done))
    }
    run(
        Lang.settings_storage_backup_op_import_file, Lang.settings_storage_backup_op_import_file_description,
        confirm = TvSettingsConfirm(
            title = tvText(Lang.settings_storage_backup_op_import_file),
            text = tvText(Lang.settings_storage_backup_op_restore_warning),
            confirmLabel = tvText(Lang.settings_danmaku_confirm),
            destructive = true,
        ),
    ) { env ->
        val restored = try {
            val content = pickSettingsBackupFile() ?: return@run
            content.isNotBlank() && env.deps.settings.cacheDirectoryGroupState.onRestoreSettings(content)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        env.toast(
            getStringOffMain(if (restored) Lang.settings_storage_backup_op_restore_succees else Lang.settings_storage_backup_op_import_file_invalid),
        )
    }
}

// ---- 弹幕过滤规则 (播放器那一类的末尾) ----

/** 规则逐条开关、删除; 新规则要打字 (表单, 见 [TvSettingsForms.danmakuRule]). */
internal fun TvSettingsItemsBuilder.danmakuRuleItems() {
    val rules = TvSettingKeys.danmakuRules
    header(Lang.settings_danmaku_regex_filter_group)
    form(Lang.tv_settings_danmaku_rules_add, Lang.tv_settings_danmaku_rules_add_description, TvSettingsForms.danmakuRule)
    entries(
        listOf(rules),
        entries = { it[rules].orEmpty() },
        key = { it.id },
        title = { tvText(it.name.ifBlank { it.regex }) },
        value = { _, rule -> tvOnOff(rule.enabled) },
        description = { _, rule -> tvText(Lang.tv_settings_danmaku_rule_hint, rule.regex) },
    ) { rule ->
        listOf(
            TvSettingsEdit.Run {
                val repository = GlobalKoin.get<DanmakuRegexFilterRepository>()
                val current = repository.flow.first().find { it.id == rule.id } ?: return@Run
                repository.update(rule.id, current.copy(enabled = !current.enabled))
            },
        )
    }
    choiceOf(
        listOf(rules), Lang.tv_settings_danmaku_rules_delete,
        options = { it[rules].orEmpty() },
        label = { tvText(it.name.ifBlank { it.regex }) },
        read = { null },
        write = { rule ->
            listOf(
                TvSettingsEdit.Run {
                    // 仓库按整个对象相等来删: 用刚读出来的那份
                    val repository = GlobalKoin.get<DanmakuRegexFilterRepository>()
                    repository.flow.first().find { it.id == rule.id }?.let { repository.remove(it) }
                },
            )
        },
        visible = { !it[rules].isNullOrEmpty() },
        confirm = { rule ->
            TvSettingsConfirm(
                title = null,
                text = tvText(Lang.tv_settings_danmaku_rule_delete_confirm, rule.name.ifBlank { rule.regex }),
                confirmLabel = tvText(Lang.tv_settings_delete),
                destructive = true,
            )
        },
    )
}

// ---- 更新 ----

/**
 * 软件更新. 「检查更新」那一行: 按确定先查 (不管之前查到过什么, 见 [tvUpdateRowStep]), 结果写在行尾; 查到了再按一下同通知里的「自动更新」
 * (交给界面最外层那一份: 开始下载、看进度或安装, 见 UpdatePromptState.requestDownload).
 * 下载总在应用内 (电视上没有浏览器, 「应用内下载」不列), 下完自动安装.
 * 下载的进度、取消、重试与安装在动作面板顶上 (开始下载时弹一次), 这一行只写「正在下载更新」, 按确定打开动作面板, 不重复进度.
 */
internal fun TvSettingsItemsBuilder.updateItems() {
    val update = TvAppSettingKeys.update
    val presentation = TvAppSettingKeys.updatePresentation
    action(Lang.settings_update_current_version, value = { tvText(currentAniBuildConfig.versionName) }) { emptyList() }
    run(
        Lang.tv_settings_update_whats_new, Lang.tv_settings_update_whats_new_description,
        keys = listOf(TvSettingKeys.platform),
        visible = { it[TvSettingKeys.platform]?.whatsNewPage != null },
    ) { env ->
        val page = env.deps.platform.whatsNewPage ?: return@run
        env.show(TvSettingsOverlay.Dialog { dismiss -> page(dismiss) })
    }
    val checked = TvAppSettingKeys.updateChecked
    fun TvSettingsValues.checked() = this[checked]?.isFor(this[update]?.releaseClass) == true
    action(
        Lang.settings_update_check, keys = listOf(presentation, update, checked),
        value = { v -> v[presentation]?.let { updateStatus(it, v.checked()) } },
        details = { v -> v[presentation]?.let { updateDetails(it, v.checked()) } },
    ) { v ->
        val p = v[presentation] ?: return@action emptyList()
        val step = tvUpdateRowStep(p, v.checked())
        if (step == TvUpdateRowStep.None) return@action emptyList()
        val releaseClass = v[update]?.releaseClass
        listOf(TvSettingsEdit.Run { env -> onUpdateRowClicked(env, p, step, releaseClass) })
    }
    toggle(
        update, Lang.settings_update_auto_check, Lang.settings_update_auto_check_description,
        read = { it.autoCheckUpdate },
        write = { copy(autoCheckUpdate = it) },
    )
    toggle(
        update, Lang.settings_update_auto_download, Lang.settings_update_auto_download_description,
        read = { it.autoDownloadUpdate },
        write = { copy(autoDownloadUpdate = it) },
    )
    // 本项目只发测试版 (版本号带 alpha, 归为 ALPHA) 与正式版: 两档. 以前选过 BETA / RC 的按正式版显示 (不发 beta, 两者收到的一样)
    choice(
        update, Lang.settings_update_type,
        options = { listOf(ReleaseClass.ALPHA, ReleaseClass.STABLE) },
        label = { if (it == ReleaseClass.ALPHA) tvText(Lang.tv_settings_update_type_test) else tvText(Lang.settings_update_type_stable_short) },
        read = { if (it.releaseClass == ReleaseClass.ALPHA) ReleaseClass.ALPHA else ReleaseClass.STABLE },
        write = { copy(releaseClass = it) },
        optionDescription = {
            if (it == ReleaseClass.ALPHA) tvText(Lang.tv_settings_update_type_test_description)
            else tvText(Lang.tv_settings_update_type_stable_description)
        },
    )
    link(Lang.settings_update_view_changelog) { AniHelperDestination.RELEASE_PREFIX + currentAniBuildConfig.versionName }
}

/** [checked]: 这次进设置后按此刻的更新类型查成过; 没有时不写查到什么 (那是别的时候、也许是另一个更新类型查到的). */
private fun updateStatus(p: AppUpdatePresentation, checked: Boolean): TvText? {
    val state = p.state
    return when {
        p.isCheckingUpdate -> (p.checkProgress as? UpdateCheckProgress.Mirror)
            ?.let { tvText(Lang.settings_update_checking_mirror, it.index, it.total) }
            ?: tvText(Lang.settings_update_checking)

        state is AppUpdateState.Downloading -> tvText(Lang.settings_update_popup_downloading)
        state is AppUpdateState.Installing -> tvText(Lang.settings_update_popup_installing)
        p.checkUpdateError != null -> tvText(Lang.settings_update_check_failed)
        !checked -> null
        state is AppUpdateState.Downloaded -> tvText(Lang.tv_settings_update_downloaded)
        state is AppUpdateState.DownloadFailed -> tvText(Lang.tv_settings_update_download_failed)
        state is AppUpdateState.HasNewVersion -> tvText(Lang.settings_update_new_version, state.version.name)
        state is AppUpdateState.AlreadyUpToDate -> tvText(Lang.settings_update_up_to_date)
        else -> null
    }
}

/** 有新版本时说明栏写它的主要改动. */
private fun updateDetails(p: AppUpdatePresentation, checked: Boolean): TvText? {
    if (!checked) return null
    val version = (p.state as? AppUpdateState.HasNewVersion)?.version ?: return null
    val changes = version.majorChanges.joinToString("\n") { "· $it" }
    return tvText(Lang.tv_settings_update_new_hint, changes)
}

private fun onUpdateRowClicked(env: TvSettingsEnv, p: AppUpdatePresentation, step: TvUpdateRowStep, releaseClass: ReleaseClass?) {
    val viewModel = env.deps.appUpdate
    when (step) {
        TvUpdateRowStep.None -> {}
        TvUpdateRowStep.Update -> p.newVersion?.let { UpdatePromptState.requestDownload(it.name) }
        TvUpdateRowStep.Check -> {
            val checked = env.deps.updateChecked
            checked.value = TvUpdateChecked(null)
            viewModel.startCheckLatestVersion(env.uriHandler(), manual = true)
            // 查完 (呈现也换成了这次的结果) 才算查过, 免得查的这会儿拿上一次的结果当下一步. 另起协程等: 设置里的操作一个做完才做下一个
            tvSettingsWriteScope.launch {
                do delay(100.milliseconds) while (viewModel.isChecking)
                val result = viewModel.presentationFlow.first { !it.isCheckingUpdate }
                if (result.checkUpdateError == null) checked.value = TvUpdateChecked(releaseClass)
            }
        }
    }
}

/** 打开链接 (没有浏览器时弹二维码, 见 [TvSettingsEnv.browser]). */
private fun TvSettingsEnv.uriHandler(): UriHandler = object : UriHandler {
    override fun openUri(uri: String) {
        browser.openBrowser(context, uri)
    }
}

// ---- 日志 ----

/**
 * 日志: 扫码传到手机 (焦点停在那一行就起服务, 说明栏画码, 离开就停)、导出到 U 盘之类的位置、性能诊断 (说明栏画控制台「维护」页的码).
 */
internal fun TvSettingsItemsBuilder.logItems() {
    val logShare = TvAppSettingKeys.logShare
    action(
        Lang.settings_log_send_to_phone, Lang.tv_settings_log_send_description, keys = listOf(logShare),
        visible = { logShareSupported },
        qr = { v -> logShareQr(v[logShare]?.state) },
        whileFocused = { env ->
            try {
                runLogShare(env.context) { env.deps.logShare.value = it }
            } finally {
                env.deps.logShare.value = null
            }
        },
    ) { emptyList() }
    run(Lang.settings_log_export_file, Lang.tv_settings_log_export_description, visible = { logExportSupported }) { env ->
        if (!currentLogFileExists(env.context)) {
            env.toast(getStringOffMain(Lang.settings_log_file_not_found))
        } else {
            // 系统选择器开着时要一直留在组合里 (结果才收得到), 导完再关
            env.show(TvSettingsOverlay.Dialog { dismiss -> LogExport(onDone = dismiss) })
        }
    }
    val perf = TvAppSettingKeys.perfStatus
    val latest = TvAppSettingKeys.perfLatest
    action(
        Lang.tv_perf_diag_title, keys = listOf(perf, latest),
        value = { it[perf]?.text },
        details = { v ->
            val last = v[latest]?.text?.let { tvText(Lang.tv_perf_diag_latest, it) } ?: tvText(Lang.tv_perf_diag_none)
            tvText(Lang.tv_settings_paragraphs, tvText(Lang.tv_perf_diag_dialog_hint), last)
        },
        // 网页按地址里的 #settings/maintain 直接停在「维护」那一组
        qr = { consoleQr(it, "#settings/maintain") },
    ) { emptyList() }
}

private fun logShareQr(state: LogLanShareState?): TvQr = when (state) {
    null, LogLanShareState.Starting -> TvQr(null, status = tvText(Lang.tv_settings_qr_preparing))
    LogLanShareState.NoNetwork -> TvQr(null, status = tvText(Lang.settings_log_send_to_phone_no_network))
    LogLanShareState.Failed -> TvQr(null, status = tvText(Lang.settings_log_send_to_phone_failed))
    // 地址也印出来: 扫不了码 (相机没网络权限之类) 还能手敲
    is LogLanShareState.Ready -> TvQr(state.url, caption = tvText(state.url))
}

// ---- 调试 (调试模式下才有) ----

internal fun TvSettingsItemsBuilder.debugItems() {
    val debug = TvSettingKeys.debug
    toggle(debug, Lang.settings_debug_mode, Lang.settings_debug_mode_description, read = { it.enabled }, write = { copy(enabled = it) })
    val consoleUrl = TvAppSettingKeys.debugConsoleUrl
    action(
        Lang.tv_settings_debug_console,
        keys = listOf(consoleUrl),
        details = { values ->
            values[consoleUrl]?.url?.let { tvText(Lang.tv_settings_debug_console_description, it) }
                ?: tvText(Lang.tv_settings_debug_console_off)
        },
    ) { values ->
        val url = values[consoleUrl]?.url ?: return@action emptyList()
        listOf(
            TvSettingsEdit.Run { env ->
                env.deps.platform.debugConsole?.copy(url)
                env.toast(getStringOffMain(Lang.tv_settings_debug_console_copied))
            },
        )
    }
    toggle(
        debug, Lang.settings_debug_show_all_episodes, Lang.settings_debug_show_all_episodes_description,
        read = { it.showAllEpisodes },
        write = { copy(showAllEpisodes = it) },
    )
    val metered = TvAppSettingKeys.metered
    action(Lang.settings_debug_metered_network, keys = listOf(metered), value = { it[metered]?.let(::tvOnOff) }) { emptyList() }
    run(Lang.settings_debug_logout) { env ->
        GlobalKoin.get<UserRepository>().clearSelfInfo()
        env.toast(getStringOffMain(Lang.settings_debug_logged_out))
    }
    // 直连之后 token 只活 7 天, 续期平时六天才跑一次: 这里当场跑一遍 (成功会把轮换后的新 token 写回, 与自动续期同一条代码)
    run(Lang.tv_settings_debug_refresh_session) { env ->
        val result = runCatching { GlobalKoin.get<SessionManager>().refreshSession() }
        env.toast(
            result.fold(
                onSuccess = { getStringOffMain(Lang.tv_settings_debug_refresh_ok) },
                onFailure = { getStringOffMain(Lang.tv_settings_debug_refresh_failed, "${it::class.simpleName} ${it.message}") },
            ),
        )
    }
    eraseAllDataItem()
    // 抛在主线程的下一轮, 不被写设置的出错处理接住
    run(Lang.tv_settings_debug_crash) { crashOnMainThread(TvManualCrashException()) }
}

private class TvManualCrashException : Throwable("Manual crash for testing")

/**
 * 电视上没有浏览器: 应用更新一律在应用内下载 (设置页不列「应用内下载」). 以前关掉过的 (存着关) 在这里打开, 否则更新只会弹二维码.
 * TV 根组合启动时调一次.
 */
suspend fun ensureTvInAppUpdateDownload() {
    GlobalKoin.get<SettingsRepository>().updateSettings.update { if (inAppDownload) this else copy(inAppDownload = true) }
}
