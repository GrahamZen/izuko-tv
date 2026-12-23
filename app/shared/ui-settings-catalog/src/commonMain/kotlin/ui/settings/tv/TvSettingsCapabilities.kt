/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

/**
 * 这一端做得到的事: 只对某些平台有意义的设置项按它显示 (见 [TvSettingKeys.capabilities]), 清单里不按平台名判断.
 * 各平台在 [platformSettingsCapabilities] 里给; 新平台接进来时逐项填自己做得到的.
 *
 * 只在设置页里用、靠一个开关就能说清的放这里. 底层要有实现才能用的 (加密直连、系统通知、重启应用) 看 Koin 里有没有那个实现,
 * 只有电视版才有的入口 (控制台、首次引导、性能诊断) 看 [TvSettingsPlatform].
 */
data class TvSettingsCapabilities(
    /** 本机有 BT 引擎 (BT 源、边下边播、BT 缓存): 没有时整个「BT」分类不列. */
    val torrent: Boolean,
    /** 应用由系统返回键退出: 可以选按返回时直接退、出面板还是要按两次. */
    val appExit: Boolean,
    /** 播放器能把声音直通功放、能隧道播放 (安卓的播放器). */
    val audioOutput: Boolean,
    /** 播放时按住 (长按键 / 长按画面) 临时快进: 可以选快进的倍速. */
    val holdFastForward: Boolean,
    /** 播放页双击画面: 可以选两侧快退快进还是播放 / 暂停. */
    val doubleTap: Boolean,
    /** 离开应用时播放页能进系统小窗: 可以选进小窗还是暂停. */
    val backgroundBehavior: Boolean,
    /** 离开播放页时可以把这一集留着 (回来接着播): 只有一个播放会话的端; 按标签各自播放的端没有这一项. */
    val retainPlaybackSession: Boolean,
    /** 在海报卡片上按确定 / 点一下做什么可选 (进 hero、直接播放、进详情). */
    val posterConfirm: Boolean,
    /** 播放时的画质增强能不能用: 可以选默认开哪一档. */
    val videoEnhancement: TvVideoEnhancementSupport,
)

/** 这一端的画质增强 (见 [TvSettingsCapabilities.videoEnhancement]). */
enum class TvVideoEnhancementSupport {
    /** 用不了, 不列这一项. */
    None,

    /** 能开, 但有的设备上会黑屏有声、画面卡住或解码失败连着换源: 打开前先问一句. */
    Risky,

    /** 能开, 开不起来时自动退回原画: 选了就开. */
    Safe,
}
