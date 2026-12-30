/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.models.preference.BackgroundBehavior
import me.him188.ani.app.data.models.preference.DISPLAY_MODE_FOLLOW_CONTENT
import me.him188.ani.app.data.models.preference.DarkMode
import me.him188.ani.app.data.models.preference.HlsAdFilteringMode
import me.him188.ani.app.data.models.preference.NoticeSoundKind
import me.him188.ani.app.data.models.preference.NsfwMode
import me.him188.ani.app.data.models.preference.SeekPreviewDisplay
import me.him188.ani.app.data.models.preference.SkipOpEdMode
import me.him188.ani.app.data.models.preference.TabletDoubleTap
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.data.models.preference.TvBackdropBlurLevel
import me.him188.ani.app.data.models.preference.TvEpisodeSpecialsPlacement
import me.him188.ani.app.data.models.preference.TvExitBehavior
import me.him188.ani.app.data.models.preference.TvContinueWatching
import me.him188.ani.app.data.models.preference.TvExploreLayout
import me.him188.ani.app.data.models.preference.TvLongPressAction
import me.him188.ani.app.data.models.preference.TvPosterConfirmAction
import me.him188.ani.app.data.models.preference.TvTitleLogoDisplay
import me.him188.ani.app.data.models.preference.TvTitleLogoLanguage
import me.him188.ani.app.data.models.preference.TvVisualEffectsLevel
import me.him188.ani.app.data.models.preference.VideoEnhancementDefaultMode
import me.him188.ani.app.data.models.preference.VideoScaffoldConfig
import me.him188.ani.app.data.repository.player.DanmakuRegexFilterRepository
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.platform.AppRestarter
import me.him188.ani.app.ui.foundation.lan.TvRemoteSettingsBridge
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.lang.touch_danmaku_servers_description
import me.him188.ani.app.ui.lang.touch_danmaku_servers_title
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.SupportedLocales
import me.him188.ani.app.ui.lang.main_screen_page_cache_management
import me.him188.ani.app.ui.lang.main_screen_page_collection
import me.him188.ani.app.ui.lang.main_screen_page_exploration
import me.him188.ani.app.ui.lang.main_screen_page_subscriptions
import me.him188.ani.app.ui.lang.search_tv_remote_reset
import me.him188.ani.app.ui.lang.settings_app_danmaku_refresh_rate
import me.him188.ani.app.ui.lang.settings_app_danmaku_refresh_rate_description
import me.him188.ani.app.ui.lang.settings_app_display_mode_follow_content
import me.him188.ani.app.ui.lang.settings_app_initial_page
import me.him188.ani.app.ui.lang.settings_app_initial_page_description
import me.him188.ani.app.ui.lang.settings_app_language
import me.him188.ani.app.ui.lang.settings_app_language_system
import me.him188.ani.app.ui.lang.settings_app_not_show_done_and_dropped_subjects
import me.him188.ani.app.ui.lang.settings_app_nsfw_blur
import me.him188.ani.app.ui.lang.settings_app_nsfw_content
import me.him188.ani.app.ui.lang.settings_app_nsfw_content_description
import me.him188.ani.app.ui.lang.settings_app_nsfw_display
import me.him188.ani.app.ui.lang.settings_app_nsfw_hide
import me.him188.ani.app.ui.lang.settings_app_search
import me.him188.ani.app.ui.lang.settings_app_subject_title
import me.him188.ani.app.ui.lang.settings_app_use_original_title
import me.him188.ani.app.ui.lang.settings_theme_tv_continue_watching_description
import me.him188.ani.app.ui.lang.settings_theme_tv_continue_watching_doing
import me.him188.ani.app.ui.lang.settings_theme_tv_continue_watching_next_episodes
import me.him188.ani.app.ui.lang.settings_theme_tv_continue_watching_subscriptions
import me.him188.ani.app.ui.lang.settings_theme_tv_continue_watching
import me.him188.ani.app.ui.lang.settings_category_app_ui
import me.him188.ani.app.ui.lang.settings_category_data_playback
import me.him188.ani.app.ui.lang.settings_category_network_storage
import me.him188.ani.app.ui.lang.settings_category_others
import me.him188.ani.app.ui.lang.settings_player
import me.him188.ani.app.ui.lang.settings_player_audio_passthrough
import me.him188.ani.app.ui.lang.settings_player_audio_passthrough_always
import me.him188.ani.app.ui.lang.settings_player_audio_passthrough_auto
import me.him188.ani.app.ui.lang.settings_player_audio_passthrough_description
import me.him188.ani.app.ui.lang.settings_player_audio_passthrough_off
import me.him188.ani.app.ui.lang.settings_player_audio_time_stretch
import me.him188.ani.app.ui.lang.settings_player_audio_time_stretch_description
import me.him188.ani.app.ui.lang.settings_player_auto_mark_done
import me.him188.ani.app.ui.lang.settings_player_background_behavior
import me.him188.ani.app.ui.lang.settings_player_background_behavior_auto_pip
import me.him188.ani.app.ui.lang.settings_player_background_behavior_background_playback
import me.him188.ani.app.ui.lang.settings_player_background_behavior_description
import me.him188.ani.app.ui.lang.settings_player_background_behavior_pause
import me.him188.ani.app.ui.lang.settings_player_auto_play_next
import me.him188.ani.app.ui.lang.settings_player_auto_skip_op_ed
import me.him188.ani.app.ui.lang.settings_player_auto_skip_op_ed_description
import me.him188.ani.app.ui.lang.settings_player_auto_switch_media_on_error
import me.him188.ani.app.ui.lang.settings_player_disk_cache
import me.him188.ani.app.ui.lang.settings_player_disk_cache_description
import me.him188.ani.app.ui.lang.settings_player_enable_regex_filter
import me.him188.ani.app.ui.lang.settings_player_hide_selector_on_select
import me.him188.ani.app.ui.lang.settings_player_hls_ad_filter
import me.him188.ani.app.ui.lang.settings_player_hls_ad_filter_all
import me.him188.ani.app.ui.lang.settings_player_hls_ad_filter_all_description
import me.him188.ani.app.ui.lang.settings_player_hls_ad_filter_off
import me.him188.ani.app.ui.lang.settings_player_hls_ad_filter_off_description
import me.him188.ani.app.ui.lang.settings_player_hls_ad_filter_smart
import me.him188.ani.app.ui.lang.settings_player_hls_ad_filter_smart_description
import me.him188.ani.app.ui.lang.settings_player_hold_start_on_open
import me.him188.ani.app.ui.lang.settings_player_hold_start_on_open_description
import me.him188.ani.app.ui.lang.settings_player_idle_progress_bar
import me.him188.ani.app.ui.lang.settings_player_idle_progress_bar_description
import me.him188.ani.app.ui.lang.settings_player_idle_progress_bar_off
import me.him188.ani.app.ui.lang.settings_player_long_press_fast_forward_speed
import me.him188.ani.app.ui.lang.settings_player_long_press_fast_forward_speed_description
import me.him188.ani.app.ui.lang.settings_player_notice_sound
import me.him188.ani.app.ui.lang.settings_player_notice_sound_alert
import me.him188.ani.app.ui.lang.settings_player_notice_sound_confirm
import me.him188.ani.app.ui.lang.settings_player_notice_sound_delete
import me.him188.ani.app.ui.lang.settings_player_notice_sound_description
import me.him188.ani.app.ui.lang.settings_player_notice_sound_none
import me.him188.ani.app.ui.lang.settings_player_notice_sound_space
import me.him188.ani.app.ui.lang.settings_player_notice_sound_standard
import me.him188.ani.app.ui.lang.settings_player_notice_sound_tick
import me.him188.ani.app.ui.lang.settings_player_op_ed_skip_duration
import me.him188.ani.app.ui.lang.settings_player_op_ed_skip_duration_description
import me.him188.ani.app.ui.lang.settings_player_op_ed_skip_duration_seconds
import me.him188.ani.app.ui.lang.settings_player_pause_on_edit_danmaku
import me.him188.ani.app.ui.lang.settings_player_pause_on_scrub
import me.him188.ani.app.ui.lang.settings_player_pause_on_scrub_description
import me.him188.ani.app.ui.lang.settings_player_seek_preview_display
import me.him188.ani.app.ui.lang.settings_player_seek_preview_display_description
import me.him188.ani.app.ui.lang.settings_player_seek_preview_display_full_screen
import me.him188.ani.app.ui.lang.settings_player_seek_preview_display_off
import me.him188.ani.app.ui.lang.settings_player_seek_preview_display_window
import me.him188.ani.app.ui.lang.settings_player_skip_op_ed_auto
import me.him188.ani.app.ui.lang.settings_player_skip_op_ed_auto_then_manual
import me.him188.ani.app.ui.lang.settings_player_skip_op_ed_manual
import me.him188.ani.app.ui.lang.settings_player_skip_op_ed_off
import me.him188.ani.app.ui.lang.settings_player_start_playback_speed
import me.him188.ani.app.ui.lang.settings_player_start_playback_speed_description
import me.him188.ani.app.ui.lang.settings_player_start_playback_speed_remember
import me.him188.ani.app.ui.lang.settings_player_tablet_double_tap
import me.him188.ani.app.ui.lang.settings_player_tablet_double_tap_description
import me.him188.ani.app.ui.lang.settings_player_tablet_double_tap_play_pause
import me.him188.ani.app.ui.lang.settings_player_tablet_double_tap_side_seek
import me.him188.ani.app.ui.lang.settings_player_tunneled_playback
import me.him188.ani.app.ui.lang.settings_player_tunneled_playback_description
import me.him188.ani.app.ui.lang.settings_player_up_next_tip
import me.him188.ani.app.ui.lang.settings_player_up_next_tip_description
import me.him188.ani.app.ui.lang.settings_player_up_next_tip_off
import me.him188.ani.app.ui.lang.settings_player_up_next_tip_seconds
import me.him188.ani.app.ui.lang.settings_player_video_enhancement_confirm_button
import me.him188.ani.app.ui.lang.settings_player_video_enhancement_confirm_text
import me.him188.ani.app.ui.lang.settings_player_video_enhancement_confirm_title
import me.him188.ani.app.ui.lang.settings_player_video_enhancement_default
import me.him188.ani.app.ui.lang.settings_player_video_enhancement_default_description
import me.him188.ani.app.ui.lang.settings_tab_about
import me.him188.ani.app.ui.lang.settings_tab_account
import me.him188.ani.app.ui.lang.settings_tab_appearance
import me.him188.ani.app.ui.lang.settings_tab_bt
import me.him188.ani.app.ui.lang.settings_tab_debug
import me.him188.ani.app.ui.lang.settings_tab_log
import me.him188.ani.app.ui.lang.settings_tab_media_selector
import me.him188.ani.app.ui.lang.settings_tab_media_source
import me.him188.ani.app.ui.lang.settings_tab_player
import me.him188.ani.app.ui.lang.settings_tab_proxy
import me.him188.ani.app.ui.lang.settings_tab_settings_backup
import me.him188.ani.app.ui.lang.settings_tab_storage
import me.him188.ani.app.ui.lang.settings_tab_subscription
import me.him188.ani.app.ui.lang.settings_tab_theme
import me.him188.ani.app.ui.lang.settings_tab_update
import me.him188.ani.app.ui.lang.settings_theme_dynamic_colors
import me.him188.ani.app.ui.lang.settings_theme_dynamic_colors_description
import me.him188.ani.app.ui.lang.settings_theme_dynamic_subject
import me.him188.ani.app.ui.lang.settings_theme_dynamic_subject_description
import me.him188.ani.app.ui.lang.settings_theme_mode_auto
import me.him188.ani.app.ui.lang.settings_theme_mode_black
import me.him188.ani.app.ui.lang.settings_theme_mode_dark
import me.him188.ani.app.ui.lang.settings_theme_mode_light
import me.him188.ani.app.ui.lang.settings_theme_palette
import me.him188.ani.app.ui.lang.settings_theme_title
import me.him188.ani.app.ui.lang.settings_theme_tv_back_long_press
import me.him188.ani.app.ui.lang.settings_theme_tv_back_long_press_description
import me.him188.ani.app.ui.lang.settings_theme_tv_backdrop_blur
import me.him188.ani.app.ui.lang.settings_theme_tv_backdrop_blur_both
import me.him188.ani.app.ui.lang.settings_theme_tv_backdrop_blur_description
import me.him188.ani.app.ui.lang.settings_theme_tv_backdrop_blur_light
import me.him188.ani.app.ui.lang.settings_theme_tv_backdrop_blur_medium
import me.him188.ani.app.ui.lang.settings_theme_tv_backdrop_blur_none
import me.him188.ani.app.ui.lang.settings_theme_tv_backdrop_blur_pair
import me.him188.ani.app.ui.lang.settings_theme_tv_backdrop_blur_strong
import me.him188.ani.app.ui.lang.settings_theme_tv_episode_specials
import me.him188.ani.app.ui.lang.settings_theme_tv_episode_specials_after_main
import me.him188.ani.app.ui.lang.settings_theme_tv_episode_specials_by_number
import me.him188.ani.app.ui.lang.settings_theme_tv_episode_specials_description
import me.him188.ani.app.ui.lang.settings_theme_tv_episode_specials_hidden
import me.him188.ani.app.ui.lang.settings_theme_tv_episodes
import me.him188.ani.app.ui.lang.settings_theme_tv_exit_behavior
import me.him188.ani.app.ui.lang.settings_theme_tv_exit_behavior_description
import me.him188.ani.app.ui.lang.settings_theme_tv_exit_direct
import me.him188.ani.app.ui.lang.settings_theme_tv_exit_double
import me.him188.ani.app.ui.lang.settings_theme_tv_exit_panel
import me.him188.ani.app.ui.lang.settings_theme_tv_explore_layout
import me.him188.ani.app.ui.lang.settings_theme_tv_explore_layout_description
import me.him188.ani.app.ui.lang.settings_theme_tv_explore_layout_fixed_focus
import me.him188.ani.app.ui.lang.settings_theme_tv_explore_layout_poster_wall
import me.him188.ani.app.ui.lang.settings_theme_tv_hide_navigation_bar
import me.him188.ani.app.ui.lang.settings_theme_tv_hide_navigation_bar_description
import me.him188.ani.app.ui.lang.settings_theme_tv_long_press_none
import me.him188.ani.app.ui.lang.settings_theme_tv_long_press_panel
import me.him188.ani.app.ui.lang.settings_theme_tv_long_press_resume
import me.him188.ani.app.ui.lang.settings_theme_tv_notices_on_launch
import me.him188.ani.app.ui.lang.settings_theme_tv_notices_on_launch_description
import me.him188.ani.app.ui.lang.settings_theme_tv_play_long_press
import me.him188.ani.app.ui.lang.settings_theme_tv_play_long_press_description
import me.him188.ani.app.ui.lang.settings_theme_tv_poster_confirm
import me.him188.ani.app.ui.lang.settings_theme_tv_poster_confirm_description
import me.him188.ani.app.ui.lang.settings_theme_tv_poster_confirm_details
import me.him188.ani.app.ui.lang.settings_theme_tv_poster_confirm_hero
import me.him188.ani.app.ui.lang.settings_theme_tv_poster_confirm_play
import me.him188.ani.app.ui.lang.settings_theme_tv_poster_idle_dim
import me.him188.ani.app.ui.lang.settings_theme_tv_poster_idle_dim_description
import me.him188.ani.app.ui.lang.settings_theme_tv_remote_reset
import me.him188.ani.app.ui.lang.settings_theme_tv_remote_reset_confirm
import me.him188.ani.app.ui.lang.settings_theme_tv_remote_reset_description
import me.him188.ani.app.ui.lang.settings_theme_tv_remote_show_on_launch
import me.him188.ani.app.ui.lang.settings_theme_tv_remote_show_on_launch_description
import me.him188.ani.app.ui.lang.settings_theme_tv_retain_playback_session
import me.him188.ani.app.ui.lang.settings_theme_tv_retain_playback_session_description
import me.him188.ani.app.ui.lang.settings_theme_tv_title_logo
import me.him188.ani.app.ui.lang.settings_theme_tv_title_logo_auto
import me.him188.ani.app.ui.lang.settings_theme_tv_title_logo_description
import me.him188.ani.app.ui.lang.settings_theme_tv_title_logo_language
import me.him188.ani.app.ui.lang.settings_theme_tv_title_logo_language_app
import me.him188.ani.app.ui.lang.settings_theme_tv_title_logo_language_description
import me.him188.ani.app.ui.lang.settings_theme_tv_title_logo_language_original
import me.him188.ani.app.ui.lang.settings_theme_tv_title_logo_off
import me.him188.ani.app.ui.lang.settings_theme_tv_title_logo_original
import me.him188.ani.app.ui.lang.settings_theme_tv_title_logo_text
import me.him188.ani.app.ui.lang.settings_theme_tv_ui_scale
import me.him188.ani.app.ui.lang.settings_theme_tv_ui_scale_description
import me.him188.ani.app.ui.lang.settings_theme_tv_ui_scale_description_ios
import me.him188.ani.app.ui.lang.settings_theme_tv_visual_effects
import me.him188.ani.app.ui.lang.settings_theme_tv_visual_effects_balanced
import me.him188.ani.app.ui.lang.settings_theme_tv_visual_effects_description
import me.him188.ani.app.ui.lang.settings_theme_tv_visual_effects_full
import me.him188.ani.app.ui.lang.settings_theme_tv_visual_effects_smooth
import me.him188.ani.app.ui.lang.settings_tv_use_original_title_description
import me.him188.ani.app.ui.lang.tv_settings_dark_mode
import me.him188.ani.app.ui.lang.tv_settings_dark_mode_description
import me.him188.ani.app.ui.lang.tv_settings_interface_mode
import me.him188.ani.app.ui.lang.tv_settings_interface_mode_confirm
import me.him188.ani.app.ui.lang.tv_settings_interface_mode_description
import me.him188.ani.app.ui.lang.tv_settings_interface_mode_tablet
import me.him188.ani.app.ui.lang.tv_settings_interface_mode_tablet_description
import me.him188.ani.app.ui.lang.tv_settings_interface_mode_tv
import me.him188.ani.app.ui.lang.tv_settings_interface_mode_tv_description
import me.him188.ani.app.ui.lang.tv_settings_palette_color
import me.him188.ani.app.ui.lang.tv_settings_palette_default
import me.him188.ani.app.ui.lang.tv_settings_rerun_onboarding_restart
import me.him188.ani.app.ui.lang.video_player_off
import me.him188.ani.app.ui.lang.video_player_performance
import me.him188.ani.app.ui.lang.video_player_quality
import me.him188.ani.app.ui.theme.DefaultSeedColor
import me.him188.ani.app.ui.theme.themeColorOptions
import me.him188.ani.app.utils.formatSpeedValue
import me.him188.ani.app.videoplayer.audio.AudioPassthroughMode
import me.him188.ani.utils.platform.currentPlatform
import me.him188.ani.utils.platform.isIos
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds

/** 电视设置页用到的几份设置. */
object TvSettingKeys {
    val ui = TvSettingKey.Stored("ui") { it.uiSettings }
    val theme = TvSettingKey.Stored("theme") { it.themeSettings }
    val player = TvSettingKey.Stored("player") { it.videoScaffoldConfig }
    val danmakuFilter = TvSettingKey.Stored("danmakuFilter") { it.danmakuFilterConfig }
    val debug = TvSettingKey.Stored("debug") { it.debugSettings }

    /** 应用语言的 BCP 47 标签 (多个时取第一个); 空 = 跟随系统. 不能在应用里换语言的平台 (iOS) 没有. */
    val language = TvSettingKey.Platform("language") { deps -> appLanguageTag(deps.context) }

    /** 屏幕支持的显示模式 (Android 11 起才能取到; 更早为空). */
    val displayModes = TvSettingKey.Platform("displayModes") { deps -> displayModes(deps.context) }

    /** 只有电视才有的东西 (见 [TvSettingsPlatform]): 用到它的项据此决定显不显示. 做成实时值是为了跟别的实时值一起到 (系统值要等页面接上才读). */
    val platform = TvSettingKey.Live("platform") { deps -> flowOf(deps.platform) }

    /** 有没有触摸屏: 平板 / 手机装了 TV 包才有, 电视没有 (也没有系统栏). */
    val touchscreen = TvSettingKey.Platform("touchscreen") { deps -> hasTouchscreen(deps.context) }

    /** 这一端做得到的事 (见 [TvSettingsCapabilities]): 只对某些平台有意义的项据此显示. */
    val capabilities = TvSettingKey.Platform("capabilities") { _ -> platformSettingsCapabilities }

    /** 有触摸屏时用的是电视模式 (true) 还是平板模式 (false), 见 [TvSettingsPlatform.interfaceMode]; 那一端没有这个选择时不在. */
    val interfaceMode = TvSettingKey.Platform("interfaceMode") { deps -> deps.platform.interfaceMode?.isTvMode(deps.context) }

    /** 画这一页的是触屏版设置页 (见 [TvSettingsTouch]): 电视与触屏入口不同的项据此选. */
    val touchPage = TvSettingKey.Platform("touchPage") { deps -> deps.touch != null }

    /** 画这一页的是手机 (见 [TvSettingsTouch.phone]). */
    val touchPhone = TvSettingKey.Platform("touchPhone") { deps -> deps.touch?.phone == true }

    /** 弹幕正则过滤规则 (逐条). */
    val danmakuRules = TvSettingKey.Live("danmakuRules") { GlobalKoin.get<DanmakuRegexFilterRepository>().flow }

    /** 这台设备上有几个用户: 多于一个时写明每一类设置归谁 (见 [TvSettingsScope]). */
    val userCount = TvSettingKey.Live("userCount") { UserProfiles.registry.state.map { it.profiles.size } }

    /** Web 控制台的地址 (说明栏里「在手机上设置」的二维码用; 没连局域网时没有). */
    val consoleUrl = TvSettingKey.Live("consoleUrl") { deps -> deps.platform.consoleUrl.map { TvConsoleUrl(it) } }
}

/** Web 控制台的地址 (实时值不能是 null, 包一层). */
data class TvConsoleUrl(val url: String?)

/** 一个显示模式: [id] = 0 表示「自动」(不指定). */
data class TvDisplayMode(val id: Int, val refreshRate: Int)

/** 「跟随片源」那一档 (不是屏幕的哪个显示模式, 见 [DISPLAY_MODE_FOLLOW_CONTENT]). */
private val FOLLOW_CONTENT_MODE = TvDisplayMode(DISPLAY_MODE_FOLLOW_CONTENT, 0)

/**
 * 设置页的全部设置 (电视、触屏与 Web 控制台都照它画). 加一项就在对应分类里加一行. 分类与先后同原来的设置页 (左栏分组一样);
 * 要打字才能设的 (地址、账号密码、规则文本) 写成表单 (见 [TvSettingsForm]). 设置备份只有触屏版列 (电视上在控制台里导出导入文件).
 */
val TvSettingsCatalogEntries: List<TvSettingsCategory> = tvSettingsCatalog {
    category(SettingsTab.PROFILE, Lang.settings_tab_account) { accountItems() }

    section(Lang.settings_category_app_ui)
    category(SettingsTab.APPEARANCE, Lang.settings_tab_appearance, scope = TvSettingsScope.DEVICE) { appearanceItems() }
    category(SettingsTab.THEME, Lang.settings_tab_theme, scope = TvSettingsScope.DEVICE) { themeItems() }

    section(Lang.settings_category_data_playback)
    category(SettingsTab.PLAYER, Lang.settings_tab_player, scope = TvSettingsScope.USER) { playerItems() }
    category(SettingsTab.MEDIA_SOURCE, Lang.settings_tab_media_source, scope = TvSettingsScope.DEVICE) { mediaSourceItems() }
    category(SettingsTab.MEDIA_SELECTOR, Lang.settings_tab_media_selector, scope = TvSettingsScope.USER) { mediaSelectorItems() }
    // 有订阅下载 (读得到它的配置) 才列: 没有时这一类一行都没有
    category(
        SettingsTab.SUBSCRIPTION, Lang.settings_tab_subscription,
        visible = { it[subscribeStyleKey] != null },
        scope = TvSettingsScope.DEVICE,
    ) { subscriptionItems() }

    section(Lang.settings_category_network_storage)
    category(SettingsTab.PROXY, Lang.settings_tab_proxy, scope = TvSettingsScope.DEVICE) { networkItems() }
    // 没有本机 BT 引擎的端 (iOS 不查 BT 源, 见 MediaSourceManager): 本机 BT 引擎与 PikPak 都用不上, 整类不列
    category(
        SettingsTab.BT, Lang.settings_tab_bt,
        visible = { it[TvSettingKeys.capabilities]?.torrent == true },
        scope = TvSettingsScope.DEVICE,
    ) {
        ifCapable({ torrent }) { btItems() }
    }
    category(SettingsTab.STORAGE, Lang.settings_tab_storage, scope = TvSettingsScope.DEVICE) { storageItems() }

    section(Lang.settings_category_others)
    category(SettingsTab.UPDATE, Lang.settings_tab_update) { updateItems() }
    category(SettingsTab.LOG, Lang.settings_tab_log) { logItems() }
    category(SettingsTab.ABOUT, Lang.settings_tab_about) { aboutItems() }
    category(SettingsTab.DEBUG, Lang.settings_tab_debug, visible = { it[TvSettingKeys.debug]?.enabled == true }) { debugItems() }
    // 设置备份: 电视上在控制台的「维护」里导出导入文件, 触屏版在这里
    category(SettingsTab.SETTINGS_BACKUP, Lang.settings_tab_settings_backup, visible = { it[TvSettingKeys.touchPage] == true }) { backupItems() }
}

private fun TvSettingsItemsBuilder.appearanceItems() {
    val theme = TvSettingKeys.theme
    val ui = TvSettingKeys.ui
    // 语言排第一, 同上游设置页「外观」的第一项
    choiceOf(
        listOf(TvSettingKeys.language),
        Lang.settings_app_language,
        options = { listOf("") + SupportedLocales.map { it.toLanguageTag() } },
        label = { tag -> if (tag.isEmpty()) tvText(Lang.settings_app_language_system) else tvText(localeName(tag)) },
        read = { it[TvSettingKeys.language] },
        write = { tag ->
            listOf(
                TvSettingsEdit.Run { env -> setAppLanguage(env.context, tag) },
            )
        },
    )
    // 界面缩放紧跟其后 (改了整页重排)
    choice(
        theme, Lang.settings_theme_tv_ui_scale,
        if (currentPlatform().isIos()) Lang.settings_theme_tv_ui_scale_description_ios else Lang.settings_theme_tv_ui_scale_description,
        options = { UI_SCALE_PERCENTS },
        label = { tvText("$it%") },
        read = { (it.effectiveUiScale * 100).roundToInt().roundToStep(UI_SCALE_STEP_PERCENT) },
        write = { copy(uiScale = it / 100f) },
    )
    // 有触摸屏的设备选平板 / 电视模式; 电视没有触摸屏, 不列. 换了要重启 (各页按模式组合, 中途换不干净)
    choiceOf(
        listOf(TvSettingKeys.touchscreen, TvSettingKeys.interfaceMode), Lang.tv_settings_interface_mode,
        Lang.tv_settings_interface_mode_description,
        options = { listOf(false, true) },
        label = { tvMode -> tvText(if (tvMode) Lang.tv_settings_interface_mode_tv else Lang.tv_settings_interface_mode_tablet) },
        optionDescription = { tvMode ->
            tvText(if (tvMode) Lang.tv_settings_interface_mode_tv_description else Lang.tv_settings_interface_mode_tablet_description)
        },
        read = { it[TvSettingKeys.interfaceMode] },
        write = { tvMode ->
            listOf(
                TvSettingsEdit.Run { env ->
                    env.deps.platform.interfaceMode?.setTvMode(env.context, tvMode)
                    GlobalKoin.get<AppRestarter>().restart()
                },
            )
        },
        visible = { it[TvSettingKeys.touchscreen] == true },
        confirm = {
            TvSettingsConfirm(
                title = null,
                text = tvText(Lang.tv_settings_interface_mode_confirm),
                confirmLabel = tvText(Lang.tv_settings_rerun_onboarding_restart),
            )
        },
    )
    toggleOf(
        listOf(theme, TvSettingKeys.touchscreen, TvSettingKeys.interfaceMode), Lang.settings_theme_tv_hide_navigation_bar,
        description = { tvText(Lang.settings_theme_tv_hide_navigation_bar_description) },
        // 只在平板模式下起作用 (电视模式不碰系统栏); 没有模式可选的端 (iOS) 系统栏不归它管, 不列
        visible = { it[TvSettingKeys.touchscreen] == true && it[TvSettingKeys.interfaceMode] == false },
        read = { it[theme]?.tvHideNavigationBar == true },
        write = { on -> listOf(TvSettingsEdit.Update(theme) { it.copy(tvHideNavigationBar = on) }) },
    )
    // 系统返回键退出应用的端才有 (iOS 没有系统返回, 应用也不自己退出; 电脑版关窗口退出)
    ifCapable({ appExit }) {
        choice(
            theme, Lang.settings_theme_tv_exit_behavior, Lang.settings_theme_tv_exit_behavior_description,
            options = { TvExitBehavior.entries },
            label = {
                tvText(
                    when (it) {
                        TvExitBehavior.Direct -> Lang.settings_theme_tv_exit_direct
                        TvExitBehavior.Panel -> Lang.settings_theme_tv_exit_panel
                        TvExitBehavior.DoubleBack -> Lang.settings_theme_tv_exit_double
                    },
                )
            },
            read = { it.exitBehavior },
            // 写 tvExitBehavior 而不是老的布尔: 一旦显式选过, 读取就不再看那个布尔 (见 exitBehavior)
            write = { copy(tvExitBehavior = it) },
        )
    }
    remoteOnly {
        choice(
            theme, Lang.settings_theme_tv_back_long_press, Lang.settings_theme_tv_back_long_press_description,
            // 返回键是精简遥控器唯一够得到面板的入口, 所以三档全给 (含「不做任何事」)
            options = { TvLongPressAction.entries },
            label = { tvText(longPressLabel(it)) },
            read = { it.tvBackLongPress },
            write = { copy(tvBackLongPress = it) },
        )
        choice(
            theme, Lang.settings_theme_tv_play_long_press, Lang.settings_theme_tv_play_long_press_description,
            // 播放键不给「不做任何事」: 那样这个手势就彻底空了
            options = { TvLongPressAction.entries.filter { it != TvLongPressAction.None } },
            label = { tvText(longPressLabel(it)) },
            read = { it.tvPlayLongPress },
            write = { copy(tvPlayLongPress = it) },
        )
    }
    toggleOf(
        listOf(theme, TvSettingKeys.touchPhone), Lang.settings_theme_tv_remote_show_on_launch,
        description = { tvText(Lang.settings_theme_tv_remote_show_on_launch_description) },
        // 没有 Web 控制台的端不列; 手机上不弹 (控制台从动作面板打开), 也不列
        visible = { hasConsole(it) && it[TvSettingKeys.touchPhone] != true },
        read = { it[theme]?.tvRemoteShowOnLaunch ?: false },
        write = { on -> listOf(TvSettingsEdit.Update(theme) { it.copy(tvRemoteShowOnLaunch = on) }) },
    )
    toggle(
        theme, Lang.settings_theme_tv_notices_on_launch, Lang.settings_theme_tv_notices_on_launch_description,
        read = { it.tvNoticesOnLaunch },
        write = { copy(tvNoticesOnLaunch = it) },
    )
    systemNotificationsItem()
    backgroundRunningItem()
    copiedLinksItem()
    run(
        Lang.settings_theme_tv_remote_reset, Lang.settings_theme_tv_remote_reset_description,
        confirm = TvSettingsConfirm(
            title = null,
            text = tvText(Lang.settings_theme_tv_remote_reset_confirm),
            confirmLabel = tvText(Lang.search_tv_remote_reset),
        ),
        visible = { TvRemoteSettingsBridge.resetAddress != null },
    ) { TvRemoteSettingsBridge.resetAddress?.invoke() }
    // 管所有页面与 Web 控制台 (见 SubjectNsfw / NsfwPolicy); 存在 searchSettings 里是沿用的字段位置
    choice(
        ui, Lang.settings_app_nsfw_content, Lang.settings_app_nsfw_content_description,
        options = { NsfwMode.entries },
        label = {
            tvText(
                when (it) {
                    NsfwMode.HIDE -> Lang.settings_app_nsfw_hide
                    NsfwMode.BLUR -> Lang.settings_app_nsfw_blur
                    NsfwMode.DISPLAY -> Lang.settings_app_nsfw_display
                },
            )
        },
        read = { it.searchSettings.nsfwMode },
        write = { copy(searchSettings = searchSettings.copy(nsfwMode = it)) },
    )
    choice(
        ui, Lang.settings_app_initial_page, Lang.settings_app_initial_page_description,
        // 电视上多一页「订阅」(见 TvSubscriptionsPage)
        options = { MainScreenPage.entries },
        label = {
            tvText(
                when (it) {
                    MainScreenPage.Exploration -> Lang.main_screen_page_exploration
                    MainScreenPage.Collection -> Lang.main_screen_page_collection
                    MainScreenPage.CacheManagement -> Lang.main_screen_page_cache_management
                    MainScreenPage.Subscriptions -> Lang.main_screen_page_subscriptions
                },
            )
        },
        read = { it.mainSceneInitialPage },
        write = { copy(mainSceneInitialPage = it) },
    )

    header(Lang.settings_app_search)
    toggle(
        ui, Lang.settings_app_not_show_done_and_dropped_subjects,
        read = { it.searchSettings.ignoreDoneAndDroppedSubjects },
        write = { copy(searchSettings = searchSettings.copy(ignoreDoneAndDroppedSubjects = it)) },
    )

    header(Lang.settings_app_subject_title)
    toggle(
        ui, Lang.settings_app_use_original_title, Lang.settings_tv_use_original_title_description,
        read = { it.subjectAppearance.useOriginalTitle },
        write = { copy(subjectAppearance = subjectAppearance.copy(useOriginalTitle = it)) },
    )

    header(Lang.settings_theme_tv_episodes)
    choice(
        theme, Lang.settings_theme_tv_episode_specials, Lang.settings_theme_tv_episode_specials_description,
        options = { TvEpisodeSpecialsPlacement.entries },
        label = {
            tvText(
                when (it) {
                    TvEpisodeSpecialsPlacement.Hidden -> Lang.settings_theme_tv_episode_specials_hidden
                    TvEpisodeSpecialsPlacement.AfterMain -> Lang.settings_theme_tv_episode_specials_after_main
                    TvEpisodeSpecialsPlacement.ByNumber -> Lang.settings_theme_tv_episode_specials_by_number
                },
            )
        },
        read = { it.tvEpisodeSpecials },
        write = { copy(tvEpisodeSpecials = it) },
    )
}

private fun TvSettingsItemsBuilder.themeItems() {
    val theme = TvSettingKeys.theme
    header(Lang.settings_theme_title)
    // 电视上深色与纯黑合成一项: 纯黑只在深色下起作用, 单拎一个开关时三种组合里有一种是空的. 触屏上是预览图加一行「深色背景」
    remoteOnly {
        choice(
            theme, Lang.tv_settings_dark_mode, Lang.tv_settings_dark_mode_description,
            options = { DARK_MODES },
            label = {
                tvText(
                    when (it) {
                        TvDarkModeOption.Light -> Lang.settings_theme_mode_light
                        TvDarkModeOption.Dark -> Lang.settings_theme_mode_dark
                        TvDarkModeOption.Black -> Lang.settings_theme_mode_black
                        TvDarkModeOption.Auto -> Lang.settings_theme_mode_auto
                    },
                )
            },
            read = { it.darkModeOption() },
            // 浅色与自动不改 useBlackBackground (自动在系统深色时照它画)
            write = {
                when (it) {
                    TvDarkModeOption.Light -> copy(darkMode = DarkMode.LIGHT)
                    TvDarkModeOption.Dark -> copy(darkMode = DarkMode.DARK, useBlackBackground = false)
                    TvDarkModeOption.Black -> copy(darkMode = DarkMode.DARK, useBlackBackground = true)
                    TvDarkModeOption.Auto -> copy(darkMode = DarkMode.AUTO)
                }
            },
        )
    }
    touchDarkModeItems()
    if (dynamicColorSupported) {
        toggle(
            theme, Lang.settings_theme_dynamic_colors, Lang.settings_theme_dynamic_colors_description,
            read = { it.useDynamicTheme },
            write = { copy(useDynamicTheme = it) },
        )
    }
    toggle(
        theme, Lang.settings_theme_dynamic_subject, Lang.settings_theme_dynamic_subject_description,
        read = { it.useDynamicSubjectPageTheme },
        write = { copy(useDynamicSubjectPageTheme = it) },
    )
    // 卡片上按确定 / 点一下做什么可选的端才有 (电脑版点卡片的行为是固定的)
    ifCapable({ posterConfirm }) {
        choice(
            theme, Lang.settings_theme_tv_poster_confirm, Lang.settings_theme_tv_poster_confirm_description,
            options = { TvPosterConfirmAction.entries },
            label = {
                tvText(
                    when (it) {
                        TvPosterConfirmAction.Hero -> Lang.settings_theme_tv_poster_confirm_hero
                        TvPosterConfirmAction.Play -> Lang.settings_theme_tv_poster_confirm_play
                        TvPosterConfirmAction.Details -> Lang.settings_theme_tv_poster_confirm_details
                    },
                )
            },
            read = { it.tvPosterConfirm },
            write = { copy(tvPosterConfirm = it) },
        )
    }
    remoteOnly {
        choice(
            theme, Lang.settings_theme_tv_explore_layout, Lang.settings_theme_tv_explore_layout_description,
            options = { TvExploreLayout.entries },
            label = {
                tvText(
                    when (it) {
                        TvExploreLayout.PosterWall -> Lang.settings_theme_tv_explore_layout_poster_wall
                        TvExploreLayout.FixedFocus -> Lang.settings_theme_tv_explore_layout_fixed_focus
                    },
                )
            },
            read = { it.tvExploreLayout },
            write = { copy(tvExploreLayout = it) },
        )
        toggle(
            theme, Lang.settings_theme_tv_poster_idle_dim, Lang.settings_theme_tv_poster_idle_dim_description,
            read = { it.tvPosterIdleDim },
            write = { copy(tvPosterIdleDim = it) },
        )
    }
    choice(
        theme, Lang.settings_theme_tv_continue_watching, Lang.settings_theme_tv_continue_watching_description,
        options = { TvContinueWatching.entries },
        label = {
            tvText(
                when (it) {
                    TvContinueWatching.Doing -> Lang.settings_theme_tv_continue_watching_doing
                    TvContinueWatching.Subscriptions -> Lang.settings_theme_tv_continue_watching_subscriptions
                    TvContinueWatching.NextEpisodes -> Lang.settings_theme_tv_continue_watching_next_episodes
                },
            )
        },
        read = { it.tvContinueWatching },
        write = { copy(tvContinueWatching = it) },
    )
    // 海报墙与详情页两处按搭配一起选; 存着的搭配不在预设里 (以前分开选过) 时也列在最后, 不改它就一直是它.
    // 触屏版设置页不给带「不模糊」的搭配: 平板版的 hero 与详情页一直铺模糊底, 选了不模糊也按中 / 强档画
    choiceOf(
        listOf(theme, TvSettingKeys.touchPage), Lang.settings_theme_tv_backdrop_blur, Lang.settings_theme_tv_backdrop_blur_description,
        options = { values ->
            val combos = if (values[TvSettingKeys.touchPage] == true) TV_BACKDROP_BLUR_COMBOS.filter { it.blursBoth() } else TV_BACKDROP_BLUR_COMBOS
            val current = values[theme]?.backdropBlurCombo()
            if (current == null || current in combos) combos else combos + current
        },
        label = { it.label() },
        read = { it[theme]?.backdropBlurCombo() },
        write = { combo ->
            listOf(TvSettingsEdit.Update(theme) { it.copy(tvWallBackdropBlur = combo.wall, tvDetailsBackdropBlur = combo.details) })
        },
    )
    choice(
        theme, Lang.settings_theme_tv_title_logo, Lang.settings_theme_tv_title_logo_description,
        options = { TvTitleLogoDisplay.entries },
        label = {
            tvText(
                when (it) {
                    TvTitleLogoDisplay.Auto -> Lang.settings_theme_tv_title_logo_auto
                    TvTitleLogoDisplay.TextWhenUnreadable -> Lang.settings_theme_tv_title_logo_text
                    TvTitleLogoDisplay.Original -> Lang.settings_theme_tv_title_logo_original
                    TvTitleLogoDisplay.Off -> Lang.settings_theme_tv_title_logo_off
                },
            )
        },
        read = { it.tvTitleLogoDisplay },
        write = { copy(tvTitleLogoDisplay = it) },
    )
    choice(
        theme, Lang.settings_theme_tv_title_logo_language, Lang.settings_theme_tv_title_logo_language_description,
        options = { TvTitleLogoLanguage.entries },
        label = {
            tvText(
                when (it) {
                    TvTitleLogoLanguage.Original -> Lang.settings_theme_tv_title_logo_language_original
                    TvTitleLogoLanguage.AppLanguage -> Lang.settings_theme_tv_title_logo_language_app
                },
            )
        },
        read = { it.tvTitleLogoLanguage },
        write = { copy(tvTitleLogoLanguage = it) },
        visible = { it.tvTitleLogoDisplay != TvTitleLogoDisplay.Off },
    )
    // 写 tvVisualEffects 而不是老的布尔: 一旦显式选过, 读取就不再看那个布尔
    choice(
        theme, Lang.settings_theme_tv_visual_effects, Lang.settings_theme_tv_visual_effects_description,
        options = { TvVisualEffectsLevel.entries },
        label = {
            tvText(
                when (it) {
                    TvVisualEffectsLevel.Smooth -> Lang.settings_theme_tv_visual_effects_smooth
                    TvVisualEffectsLevel.Balanced -> Lang.settings_theme_tv_visual_effects_balanced
                    TvVisualEffectsLevel.Full -> Lang.settings_theme_tv_visual_effects_full
                },
            )
        },
        read = { it.visualEffects },
        write = { copy(tvVisualEffects = it) },
    )
    // 调色板: 选了就不再用动态取色 (同原来的色块)
    choice(
        theme, Lang.settings_theme_palette,
        options = { PALETTE },
        label = { color ->
            // 默认色单独叫「默认」, 其余按先后编号 (不把默认色那一格算进去)
            val index = PALETTE.filter { it != DefaultSeedColor.value }.indexOf(color)
            if (color == DefaultSeedColor.value) tvText(Lang.tv_settings_palette_default) else tvText(Lang.tv_settings_palette_color, index + 1)
        },
        read = { it.seedColorValue.takeUnless { _ -> it.useDynamicTheme } },
        write = { copy(seedColorValue = it, useDynamicTheme = false) },
        swatch = { Color(it).toArgb() },
        panel = TvChoicePanel.Swatches,
    )
}

/** 默认画质增强. [askFirst] 时选「关闭」以外的档位先问 (见 [TvVideoEnhancementSupport.Risky]); 改回「关闭」直接写. */
private fun TvSettingsItemsBuilder.videoEnhancementItem(askFirst: Boolean) {
    choice(
        TvSettingKeys.player, Lang.settings_player_video_enhancement_default, Lang.settings_player_video_enhancement_default_description,
        options = { listOf(VideoEnhancementDefaultMode.PERFORMANCE, VideoEnhancementDefaultMode.QUALITY, VideoEnhancementDefaultMode.OFF) },
        label = {
            tvText(
                when (it) {
                    VideoEnhancementDefaultMode.OFF -> Lang.video_player_off
                    VideoEnhancementDefaultMode.PERFORMANCE -> Lang.video_player_performance
                    VideoEnhancementDefaultMode.QUALITY -> Lang.video_player_quality
                },
            )
        },
        read = { it.videoEnhancementDefaultMode },
        write = { copy(videoEnhancementDefaultMode = it) },
        confirm = { mode ->
            if (!askFirst || mode == VideoEnhancementDefaultMode.OFF) {
                null
            } else {
                TvSettingsConfirm(
                    title = tvText(Lang.settings_player_video_enhancement_confirm_title),
                    text = tvText(Lang.settings_player_video_enhancement_confirm_text),
                    confirmLabel = tvText(Lang.settings_player_video_enhancement_confirm_button),
                    destructive = true,
                )
            }
        },
    )
}

private fun TvSettingsItemsBuilder.playerItems() {
    val player = TvSettingKeys.player
    val theme = TvSettingKeys.theme
    header(Lang.settings_player)
    sharedByUsers {
        ifCapable({ videoEnhancement == TvVideoEnhancementSupport.Risky }) { videoEnhancementItem(askFirst = true) }
        ifCapable({ videoEnhancement == TvVideoEnhancementSupport.Safe }) { videoEnhancementItem(askFirst = false) }
        ifCapable({ retainPlaybackSession }) {
            toggle(
                theme, Lang.settings_theme_tv_retain_playback_session, Lang.settings_theme_tv_retain_playback_session_description,
                read = { it.tvRetainPlaybackSession },
                write = { copy(tvRetainPlaybackSession = it) },
            )
        }
    }
    toggle(
        TvSettingKeys.danmakuFilter, Lang.settings_player_enable_regex_filter,
        read = { it.enableRegexFilter },
        write = { copy(enableRegexFilter = it) },
    )
    toggle(
        player, Lang.settings_player_pause_on_edit_danmaku,
        read = { it.pauseVideoOnEditDanmaku },
        write = { copy(pauseVideoOnEditDanmaku = it) },
    )
    toggle(player, Lang.settings_player_auto_mark_done, read = { it.autoMarkDone }, write = { copy(autoMarkDone = it) })
    toggle(
        player, Lang.settings_player_hide_selector_on_select,
        read = { it.hideSelectorOnSelect },
        write = { copy(hideSelectorOnSelect = it) },
    )
    toggle(player, Lang.settings_player_auto_play_next, read = { it.autoPlayNext }, write = { copy(autoPlayNext = it) })
    // 只有触屏 (平板模式与 iPad) 的播放页接了的三项, 电视不列: 打开一集时先停在剧照上 (见 PlaybackStartHold);
    // 离开应用时进系统小窗接着播还是暂停 (电视一律暂停; 「后台只听声音」那一档没实现, 不列);
    // 双击画面两侧快退快进 (同 YouTube) 还是只播放和暂停 (同哔哩哔哩)
    touchPlayerOnly {
        toggle(
            player, Lang.settings_player_hold_start_on_open, Lang.settings_player_hold_start_on_open_description,
            read = { it.holdStartOnOpen },
            write = { copy(holdStartOnOpen = it) },
        )
        ifCapable({ backgroundBehavior }) {
            choice(
                player, Lang.settings_player_background_behavior, Lang.settings_player_background_behavior_description,
                options = { listOf(BackgroundBehavior.AUTO_PICTURE_IN_PICTURE, BackgroundBehavior.PAUSE) },
                label = {
                    tvText(
                        when (it) {
                            BackgroundBehavior.AUTO_PICTURE_IN_PICTURE -> Lang.settings_player_background_behavior_auto_pip
                            BackgroundBehavior.PAUSE -> Lang.settings_player_background_behavior_pause
                            BackgroundBehavior.BACKGROUND_PLAYBACK -> Lang.settings_player_background_behavior_background_playback
                        },
                    )
                },
                read = { it.backgroundBehavior },
                write = { copy(backgroundBehavior = it) },
            )
        }
        ifCapable({ doubleTap }) {
            choice(
                player, Lang.settings_player_tablet_double_tap, Lang.settings_player_tablet_double_tap_description,
                options = { TabletDoubleTap.entries },
                label = {
                    tvText(
                        when (it) {
                            TabletDoubleTap.SIDE_SEEK -> Lang.settings_player_tablet_double_tap_side_seek
                            TabletDoubleTap.PLAY_PAUSE -> Lang.settings_player_tablet_double_tap_play_pause
                        },
                    )
                },
                read = { it.tabletDoubleTap },
                write = { copy(tabletDoubleTap = it) },
            )
        }
    }
    // 最左一档 = 不显示, 往右依次 2~8dp; 写的时候顺手把旧开关置真 (从此这一项说了算)
    choice(
        player, Lang.settings_player_idle_progress_bar, Lang.settings_player_idle_progress_bar_description,
        options = { listOf(0) + VideoScaffoldConfig.IDLE_PROGRESS_BAR_HEIGHT_RANGE.toList() },
        label = { if (it <= 0) tvText(Lang.settings_player_idle_progress_bar_off) else tvText("$it dp") },
        read = { it.effectiveIdleProgressBarHeightDp },
        write = { copy(showIdleProgressBar = true, idleProgressBarHeightDp = it) },
    )
    choice(
        player, Lang.settings_player_up_next_tip, Lang.settings_player_up_next_tip_description,
        options = {
            val range = VideoScaffoldConfig.UP_NEXT_TIP_LEAD_SECONDS_RANGE
            (range.first..range.last step VideoScaffoldConfig.UP_NEXT_TIP_LEAD_SECONDS_STEP).toList()
        },
        label = { if (it <= 0) tvText(Lang.settings_player_up_next_tip_off) else tvText(Lang.settings_player_up_next_tip_seconds, it) },
        read = { it.upNextTipLeadSeconds },
        write = { copy(upNextTipLeadSeconds = it) },
    )
    choice(
        player, Lang.settings_player_auto_skip_op_ed, Lang.settings_player_auto_skip_op_ed_description,
        options = { SkipOpEdMode.entries },
        label = {
            tvText(
                when (it) {
                    SkipOpEdMode.AUTO -> Lang.settings_player_skip_op_ed_auto
                    SkipOpEdMode.AUTO_THEN_MANUAL -> Lang.settings_player_skip_op_ed_auto_then_manual
                    SkipOpEdMode.MANUAL -> Lang.settings_player_skip_op_ed_manual
                    SkipOpEdMode.OFF -> Lang.settings_player_skip_op_ed_off
                },
            )
        },
        read = { it.effectiveSkipOpEdMode },
        write = { copy(skipOpEdMode = it) },
    )
    choice(
        player, Lang.settings_player_op_ed_skip_duration, Lang.settings_player_op_ed_skip_duration_description,
        options = { listOf(80, 85, 90) },
        label = { tvText(Lang.settings_player_op_ed_skip_duration_seconds, it) },
        read = { it.opEdSkipDuration.inWholeSeconds.toInt() },
        write = { copy(opEdSkipDuration = it.seconds) },
    )
    toggle(
        player, Lang.settings_player_auto_switch_media_on_error,
        read = { it.autoSwitchMediaOnPlayerError },
        write = { copy(autoSwitchMediaOnPlayerError = it) },
    )
    sharedByUsers {
        toggle(
            player, Lang.settings_player_audio_time_stretch, Lang.settings_player_audio_time_stretch_description,
            read = { it.enableHighQualityAudioTimeStretch },
            write = { copy(enableHighQualityAudioTimeStretch = it) },
        )
        toggle(
            player, Lang.settings_player_disk_cache, Lang.settings_player_disk_cache_description,
            read = { it.enablePlaybackDiskCache },
            write = { copy(enablePlaybackDiskCache = it) },
        )
        // 安卓播放器的选项 (声音直通功放、隧道播放), 别的端的播放器没有
        ifCapable({ audioOutput }) {
            choice(
                player, Lang.settings_player_audio_passthrough, Lang.settings_player_audio_passthrough_description,
                options = { AudioPassthroughMode.entries },
                label = {
                    tvText(
                        when (it) {
                            AudioPassthroughMode.AUTO -> Lang.settings_player_audio_passthrough_auto
                            AudioPassthroughMode.ALWAYS -> Lang.settings_player_audio_passthrough_always
                            AudioPassthroughMode.OFF -> Lang.settings_player_audio_passthrough_off
                        },
                    )
                },
                read = { it.audioPassthrough },
                write = { copy(audioPassthrough = it) },
            )
            toggle(
                player, Lang.settings_player_tunneled_playback, Lang.settings_player_tunneled_playback_description,
                read = { it.tunneledPlayback },
                write = { copy(tunneledPlayback = it) },
            )
        }
    }
    choice(
        player, Lang.settings_player_hls_ad_filter,
        options = { HlsAdFilteringMode.entries },
        label = {
            tvText(
                when (it) {
                    HlsAdFilteringMode.ALL -> Lang.settings_player_hls_ad_filter_all
                    HlsAdFilteringMode.SMART -> Lang.settings_player_hls_ad_filter_smart
                    HlsAdFilteringMode.OFF -> Lang.settings_player_hls_ad_filter_off
                },
            )
        },
        optionDescription = {
            tvText(
                when (it) {
                    HlsAdFilteringMode.ALL -> Lang.settings_player_hls_ad_filter_all_description
                    HlsAdFilteringMode.SMART -> Lang.settings_player_hls_ad_filter_smart_description
                    HlsAdFilteringMode.OFF -> Lang.settings_player_hls_ad_filter_off_description
                },
            )
        },
        read = { it.effectiveHlsAdFilteringMode },
        write = { copy(hlsAdFilteringMode = it) },
    )
    // 拖动预览画面: 不开 / 全屏 / 小画面. 存的是「显示画面预览」开关加画在哪 (SeekPreviewDisplay), 两个合成一项
    choice(
        player, Lang.settings_player_seek_preview_display, Lang.settings_player_seek_preview_display_description,
        options = { SeekPreviewChoice.entries },
        label = {
            tvText(
                when (it) {
                    SeekPreviewChoice.OFF -> Lang.settings_player_seek_preview_display_off
                    SeekPreviewChoice.FULL_SCREEN -> Lang.settings_player_seek_preview_display_full_screen
                    SeekPreviewChoice.WINDOW -> Lang.settings_player_seek_preview_display_window
                },
            )
        },
        read = {
            when {
                !it.enableFramePreview -> SeekPreviewChoice.OFF
                it.seekPreviewDisplay == SeekPreviewDisplay.FULL_SCREEN -> SeekPreviewChoice.FULL_SCREEN
                else -> SeekPreviewChoice.WINDOW
            }
        },
        write = {
            when (it) {
                SeekPreviewChoice.OFF -> copy(enableFramePreview = false)
                SeekPreviewChoice.FULL_SCREEN -> copy(enableFramePreview = true, seekPreviewDisplay = SeekPreviewDisplay.FULL_SCREEN)
                SeekPreviewChoice.WINDOW -> copy(enableFramePreview = true, seekPreviewDisplay = SeekPreviewDisplay.WINDOW)
            }
        },
    )
    toggle(
        player, Lang.settings_player_pause_on_scrub, Lang.settings_player_pause_on_scrub_description,
        read = { it.pauseVideoOnScrub },
        write = { copy(pauseVideoOnScrub = it) },
    )
    // 进播放器时的倍速: 第一档 = 记住上次 (在播放器里调过的倍速跨剧集、重启保持), 往后是固定的起始倍速 (单位 0.01x)
    choice(
        player, Lang.settings_player_start_playback_speed, Lang.settings_player_start_playback_speed_description,
        options = { listOf(0) + SPEED_HUNDREDTHS },
        label = { if (it == 0) tvText(Lang.settings_player_start_playback_speed_remember) else tvText(speedLabel(it)) },
        read = { if (it.rememberPlaybackSpeed) 0 else speedHundredths(it.playbackSpeed) },
        write = { if (it == 0) copy(rememberPlaybackSpeed = true) else copy(rememberPlaybackSpeed = false, playbackSpeed = it / 100f) },
    )
    ifCapable({ holdFastForward }) {
        choice(
            player, Lang.settings_player_long_press_fast_forward_speed, Lang.settings_player_long_press_fast_forward_speed_description,
            options = { SPEED_HUNDREDTHS },
            label = { tvText(speedLabel(it)) },
            read = { speedHundredths(it.fastForwardSpeed) },
            write = { copy(fastForwardSpeed = it / 100f) },
        )
    }
    sharedByUsers {
        // 播放时屏幕刷新率 (DisplayModeEffect): 第一档自动 = 不指定, 第二档跟随片源 (ContentFrameRateEffect); 其余是屏幕支持的显示模式
        choiceOf(
            listOf(player, TvSettingKeys.displayModes),
            Lang.settings_app_danmaku_refresh_rate, Lang.settings_app_danmaku_refresh_rate_description,
            options = { values -> listOf(TvDisplayMode(0, 0), FOLLOW_CONTENT_MODE) + values[TvSettingKeys.displayModes].orEmpty() },
            label = {
                when (it.id) {
                    0 -> tvText(Lang.settings_theme_mode_auto)
                    DISPLAY_MODE_FOLLOW_CONTENT -> tvText(Lang.settings_app_display_mode_follow_content)
                    else -> tvText(it.refreshRate.toString())
                }
            },
            read = { values ->
                val id = values[player]?.displayModeId ?: return@choiceOf null
                if (id == DISPLAY_MODE_FOLLOW_CONTENT) return@choiceOf FOLLOW_CONTENT_MODE
                values[TvSettingKeys.displayModes]?.firstOrNull { it.id == id } ?: TvDisplayMode(0, 0)
            },
            write = { mode -> listOf(TvSettingsEdit.Update(player) { it.copy(displayModeId = mode.id) }) },
            visible = { !it[TvSettingKeys.displayModes].isNullOrEmpty() },
        )
        // 选完立刻响一次: 这些都是系统按键音, 光看名字听不出是什么
        choice(
            theme, Lang.settings_player_notice_sound, Lang.settings_player_notice_sound_description,
            options = { NoticeSoundKind.entries },
            label = {
                tvText(
                    when (it) {
                        NoticeSoundKind.None -> Lang.settings_player_notice_sound_none
                        NoticeSoundKind.Confirm -> Lang.settings_player_notice_sound_confirm
                        NoticeSoundKind.Standard -> Lang.settings_player_notice_sound_standard
                        NoticeSoundKind.Alert -> Lang.settings_player_notice_sound_alert
                        NoticeSoundKind.Tick -> Lang.settings_player_notice_sound_tick
                        NoticeSoundKind.Delete -> Lang.settings_player_notice_sound_delete
                        NoticeSoundKind.Space -> Lang.settings_player_notice_sound_space
                    },
                )
            },
            read = { it.tvNoticeSound },
            write = { copy(tvNoticeSound = it) },
            after = { kind -> TvSettingsEdit.Run { env -> env.playNoticeSound(kind) } },
        )
    }

    sharedByUsers {
        // 弹幕服务器 (添加 / 测试 / 启停 / 删除): 电视上在 Web 控制台里管, 触屏版开弹窗 (见 TouchDanmakuServersDialog)
        run(
            Lang.touch_danmaku_servers_title, Lang.touch_danmaku_servers_description,
            keys = listOf(TvSettingKeys.touchPage), chevron = true,
            visible = { it[TvSettingKeys.touchPage] == true },
        ) { env -> env.show(TvSettingsOverlay.Dialog { dismiss -> TouchDanmakuServersDialog(dismiss) }) }
    }
    danmakuRuleItems()
}

/** [block] 里的项只在这一端做得到 [can] 时列 (见 [TvSettingsCapabilities]). */
private fun TvSettingsItemsBuilder.ifCapable(can: TvSettingsCapabilities.() -> Boolean, block: TvSettingsItemsBuilder.() -> Unit) =
    showWhen(listOf(TvSettingKeys.capabilities), { it[TvSettingKeys.capabilities]?.can() == true }, block)

/** 只在触屏版设置页 (平板模式与 iPad) 列的播放器项 (系统小窗只接在触屏的播放页上). */
private fun TvSettingsItemsBuilder.touchPlayerOnly(block: TvSettingsItemsBuilder.() -> Unit) =
    showWhen(listOf(TvSettingKeys.touchPage), { it[TvSettingKeys.touchPage] == true }, block)

/**
 * 只在用遥控器时起作用的项 (长按键、探索页固定焦点、停手压暗): 触屏版设置页 (平板模式与 iPad) 不列 ——
 * 平板上手指按不出长按键, 海报墙按触屏的规矩走 (探索页一直是海报墙版式, 停手计时只由按键触发).
 */
private fun TvSettingsItemsBuilder.remoteOnly(block: TvSettingsItemsBuilder.() -> Unit) =
    showWhen(listOf(TvSettingKeys.touchPage), { it[TvSettingKeys.touchPage] != true }, block)

// ---- 档位与选项名 ----

private const val UI_SCALE_STEP_PERCENT = 10

/** 界面缩放的档位 (百分比): 50%~250%, 每档 10%. */
private val UI_SCALE_PERCENTS: List<Int> =
    ((ThemeSettings.UI_SCALE_MIN * 100).roundToInt()..(ThemeSettings.UI_SCALE_MAX * 100).roundToInt() step UI_SCALE_STEP_PERCENT).toList()

private fun Int.roundToStep(step: Int): Int = ((this + step / 2) / step) * step

/** 倍速档位 (单位 0.01x): 播放器支持的全范围, 每档 0.25x. */
private val SPEED_HUNDREDTHS: List<Int> =
    ((VideoScaffoldConfig.MIN_SUPPORTED_PLAYBACK_SPEED * 100).roundToInt()..(VideoScaffoldConfig.MAX_SUPPORTED_PLAYBACK_SPEED * 100).roundToInt() step 25)
        .toList()

private fun speedHundredths(speed: Float): Int = ((speed * 100 / 25f).roundToInt() * 25)
    .coerceIn(SPEED_HUNDREDTHS.first(), SPEED_HUNDREDTHS.last())

private fun speedLabel(hundredths: Int): String = "${(hundredths / 100f).formatSpeedValue()}x"

private fun longPressLabel(action: TvLongPressAction) = when (action) {
    TvLongPressAction.Panel -> Lang.settings_theme_tv_long_press_panel
    TvLongPressAction.Resume -> Lang.settings_theme_tv_long_press_resume
    TvLongPressAction.None -> Lang.settings_theme_tv_long_press_none
}

/** 语言用它自己的写法, 在哪种界面语言下都认得出 (同原来设置页的 renderLocale). */
private fun localeName(tag: String): String = when (tag) {
    "en" -> "English"
    "zh-CN" -> "简体中文"
    "zh-HK" -> "繁體中文(香港)"
    "zh-TW" -> "正體中文"
    else -> tag
}

private enum class TvDarkModeOption { Light, Dark, Black, Auto }

private val DARK_MODES = TvDarkModeOption.entries

private fun ThemeSettings.darkModeOption(): TvDarkModeOption = when (darkMode) {
    DarkMode.LIGHT -> TvDarkModeOption.Light
    DarkMode.DARK -> if (useBlackBackground) TvDarkModeOption.Black else TvDarkModeOption.Dark
    DarkMode.AUTO -> TvDarkModeOption.Auto
}

private val PALETTE: List<ULong> get() = AniThemeDefaults.themeColorOptions.map { it.value }

/** 模糊背景的一种搭配: 海报墙 (连新番时间表) 那一档 [wall] 与详情页那一档 [details]. */
private data class TvBackdropBlurCombo(val wall: TvBackdropBlurLevel, val details: TvBackdropBlurLevel) {
    /** 两处都铺模糊 (哪处都没选不模糊). */
    fun blursBoth(): Boolean = wall != TvBackdropBlurLevel.None && details != TvBackdropBlurLevel.None

    fun label(): TvText = when {
        wall == TvBackdropBlurLevel.None && details == TvBackdropBlurLevel.None -> tvText(Lang.settings_theme_tv_backdrop_blur_none)
        wall == details -> tvText(Lang.settings_theme_tv_backdrop_blur_both, tvText(wall.labelRes))
        else -> tvText(Lang.settings_theme_tv_backdrop_blur_pair, tvText(wall.labelRes), tvText(details.labelRes))
    }
}

private fun ThemeSettings.backdropBlurCombo() = TvBackdropBlurCombo(tvWallBackdropBlur, tvDetailsBackdropBlur)

/** 设置里给的搭配: 不模糊 / 海报墙重、详情页轻 (默认) / 海报墙中、详情页轻 / 都轻 / 都中 / 都重. */
private val TV_BACKDROP_BLUR_COMBOS = listOf(
    TvBackdropBlurCombo(TvBackdropBlurLevel.None, TvBackdropBlurLevel.None),
    TvBackdropBlurCombo(TvBackdropBlurLevel.Strong, TvBackdropBlurLevel.Light),
    TvBackdropBlurCombo(TvBackdropBlurLevel.Medium, TvBackdropBlurLevel.Light),
    TvBackdropBlurCombo(TvBackdropBlurLevel.Light, TvBackdropBlurLevel.Light),
    TvBackdropBlurCombo(TvBackdropBlurLevel.Medium, TvBackdropBlurLevel.Medium),
    TvBackdropBlurCombo(TvBackdropBlurLevel.Strong, TvBackdropBlurLevel.Strong),
)

private val TvBackdropBlurLevel.labelRes
    get() = when (this) {
        TvBackdropBlurLevel.None -> Lang.settings_theme_tv_backdrop_blur_none
        TvBackdropBlurLevel.Light -> Lang.settings_theme_tv_backdrop_blur_light
        TvBackdropBlurLevel.Medium -> Lang.settings_theme_tv_backdrop_blur_medium
        TvBackdropBlurLevel.Strong -> Lang.settings_theme_tv_backdrop_blur_strong
    }

/** 设置页「拖动预览画面」的三档, 按显示顺序. */
private enum class SeekPreviewChoice { OFF, FULL_SCREEN, WINDOW }
