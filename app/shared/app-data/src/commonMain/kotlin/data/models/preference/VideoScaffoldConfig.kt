/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.models.preference

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import me.him188.ani.app.videoplayer.audio.AudioPassthroughMode
import me.him188.ani.utils.platform.annotations.SerializationOnly
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@Immutable
@Serializable
enum class FullscreenSwitchMode {
    /**
     * 在小屏 (竖屏) 模式下也在右下角总是显示全屏按钮.
     */
    ALWAYS_SHOW_FLOATING,

    /**
     * 在小屏 (竖屏) 模式下也在右下角显示全屏按钮, 但在五秒后自动隐藏
     */
    AUTO_HIDE_FLOATING,

    /**
     * 仅在控制器显示时才有全屏按钮.
     */
    ONLY_IN_CONTROLLER
}

/**
 * 拿 OP/ED 怎么办 (见 [VideoScaffoldConfig.effectiveSkipOpEdMode]).
 *
 * @since 6.0.5
 */
@Immutable
@Serializable
enum class SkipOpEdMode {
    /** 到点自动跳过; 跳之前给一颗"取消跳过"的按钮, 来得及反悔. */
    AUTO,

    /**
     * 到点自动跳过, 但**取消之后仍然给一颗"跳过"按钮**, 直到这一段 OP/ED 放完.
     *
     * 与 [AUTO] 的差别只在取消之后: [AUTO] 按了取消这一段就彻底没声了, 想跳只能自己拖进度条;
     * 本档相当于"取消一次就临时退回 [MANUAL]", 听了两句想起来这首歌其实听过了, 还能补跳。
     *
     * 顺带覆盖另一种"没跳成": 倍速播放时位置采样窗口可能被整段迈过去 (见 PlayerSkipOpEdState
     * 里的 SKIP_TRIGGER_OVERSHOOT_MILLIS), 自动跳不成的那一次, 本档也还有按钮兜着.
     *
     * @since 6.0.5
     */
    AUTO_THEN_MANUAL,

    /** 不自动跳, 只在 OP/ED 期间给一颗"跳过"的按钮, 按不按由人决定. */
    MANUAL,

    /** 两种按钮都不出现, 也不会自动跳. */
    OFF,
}

@Serializable
enum class VideoEnhancementDefaultMode {
    OFF,
    PERFORMANCE,
    QUALITY,
}

/**
 * 播放中用户离开应用（上滑回桌面/锁屏等）时的行为.
 *
 * @see VideoScaffoldConfig.backgroundBehavior
 */
@Serializable
enum class BackgroundBehavior {
    /**
     * 上滑回桌面时自动进入系统画中画小窗继续播放 (仅移动端).
     */
    AUTO_PICTURE_IN_PICTURE,

    /**
     * 退到后台时暂停播放 (原有行为).
     */
    PAUSE,

    /**
     * 退到后台时继续播放 (只听声音).
     *
     * 注意: 尚未实现, 仅为设置 schema 预留. Android 需要前台服务与媒体通知 (单独立项), iOS 依赖音频后台模式.
     */
    BACKGROUND_PLAYBACK,
}

/**
 * 对哪些数据源过滤 HLS 插播广告 (`HlsManifestFilter`).
 *
 * 过滤要在起播前探测播放列表各段的时间戳, 可能含广告的播放列表因此晚 1-4 秒开播, 最多 8 秒.
 * 多数数据源没有插播广告, 不值得每次都等, 所以默认只对订阅标记过的数据源过滤.
 *
 * @see VideoScaffoldConfig.hlsAdFilteringMode
 */
@Serializable
enum class HlsAdFilteringMode {
    /**
     * 所有数据源都过滤.
     */
    ALL,

    /**
     * 只过滤订阅标记为可能含插播广告的数据源 (`MediaSourceTags.HLS_ADS`).
     */
    SMART,

    OFF,
}

/**
 * 剧集评论 (章节吐槽箱) 的排序. bangumi 的接口一次给全部评论、不带排序参数, 排序在客户端做.
 * 网页上是按楼层 (时间正序) 排; 倒序、按贴贴数、按回复数是常见的网页增强脚本给的另外几种.
 */
@Serializable
enum class EpisodeCommentSort {
    /** 最早的在前 (楼层顺序). */
    TIME_ASCENDING,

    /** 最新的在前. */
    TIME_DESCENDING,

    /** 贴贴 (表情回应) 人数最多的在前. */
    MOST_REACTIONS,

    /** 楼中回复最多的在前. */
    MOST_REPLIES,
}

@Serializable
@Immutable
data class VideoScaffoldConfig @SerializationOnly constructor(
    // TODO: 这个名字可能不好 
    /**
     * 在小屏 (竖屏) 模式下也在右下角显示全屏按钮.
     */
    val fullscreenSwitchMode: FullscreenSwitchMode = FullscreenSwitchMode.ALWAYS_SHOW_FLOATING,
    /**
     * 悬浮或拖动播放进度条时显示视频帧预览.
     */
    val enableFramePreview: Boolean = true,
    /** 进入播放器时使用的默认超分档位. */
    val videoEnhancementDefaultMode: VideoEnhancementDefaultMode = VideoEnhancementDefaultMode.OFF,
    /**
     * 在编辑弹幕时暂停视频.
     * @since 3.2.0-beta01
     */
    val pauseVideoOnEditDanmaku: Boolean = true,
    /**
     * 电视上拖动进度条选位置 (遥控器长按左右键 / 进度条上按左右, 或触屏拖动) 时暂停播放.
     * 关掉则边播边选, 按确认键才跳过去. 规则见 ui-tv 的 `TvScrubPlayback`.
     */
    val pauseVideoOnScrub: Boolean = true,
    /** 电视上拖动预览的画面画在哪, 见 [SeekPreviewDisplay]. */
    val seekPreviewDisplay: SeekPreviewDisplay = SeekPreviewDisplay.WINDOW,
    /**
     * 在观看到 90% 进度后, 自动标记看过
     */
    val autoMarkDone: Boolean = true,
    /**
     * 在点击选择剧集后, 立即隐藏 media selector
     */
    val hideSelectorOnSelect: Boolean = false,
    /**
     * 触屏上 (平板模式、iPad 的共享版播放器) 选中数据源后关掉选源面板; 遥控器形态读 [hideSelectorOnSelect].
     * 两边各存一份, 默认值不同: 触屏那边面板只有右上角关闭按钮一个出口, 默认选完即关; 电视上返回键就是固定出口, 默认留着接着换.
     */
    val touchHideSelectorOnSelect: Boolean = true,
    /**
     * 横屏时自动全屏
     */
    val autoFullscreenOnLandscapeMode: Boolean = false,
    /**
     * 设备半折叠时使用悬停布局.
     */
    val enableFoldableHoverMode: Boolean = true,
    /**
     * 自动连播
     */
    val autoPlayNext: Boolean = true,
    /**
     * 跳过 OP 和 ED.
     *
     * 6.0.5 起由三档的 [skipOpEdMode] 取代, 本字段只为**读旧配置**保留 (见 [effectiveSkipOpEdMode]);
     * 新代码一律读 [effectiveSkipOpEdMode], 写 [skipOpEdMode].
     */
    val autoSkipOpEd: Boolean = true,
    /**
     * 拿 OP/ED 怎么办; null = 还没选过新选项, 按旧开关 [autoSkipOpEd] 换算 (见 [effectiveSkipOpEdMode]).
     *
     * 不直接把 [autoSkipOpEd] 改成枚举: 配置是 JSON 存的, 改类型会让老配置里那个布尔值读不出来,
     * 关掉过自动跳过的人升级后会被悄悄打开.
     *
     * @since 6.0.5
     */
    val skipOpEdMode: SkipOpEdMode? = null,
    /**
     * 跳过 OP 和 ED 的时长. UI 仅提供 80, 85 和 90 秒三个选项.
     */
    val opEdSkipDuration: Duration = 85.seconds,
    /**
     * 播放器组件全部隐藏时, 在屏幕最底缘显示一条极细的播放进度. 电视端专有.
     *
     * 纯画面态下没有任何东西告诉用户"播到哪儿了", 而唤出控制层就会遮住画面 —— 这一条贴在边缘
     * 上, 不占画面也不用按键. 与 Netflix / B 站电视端同一个做法.
     *
     * 6.0.6-alpha02 起开关并进了 [idleProgressBarHeightDp] 的 0 档, 本字段只为**读旧配置**保留
     * (关过它的人升级后仍是关的, 见 [effectiveIdleProgressBarHeightDp]); 新代码一律读那个.
     *
     * @since 6.0.6
     */
    val showIdleProgressBar: Boolean = true,
    /**
     * 上面那条进度条的粗细 (dp), 见 [IDLE_PROGRESS_BAR_HEIGHT_RANGE]; **0 = 不显示**. 电视端专有.
     *
     * 做成可调是因为"看得见"与"不打扰"的那条线**由屏幕尺寸与观看距离决定**, 开发时定不了:
     * 55 寸三米开外看 2dp 已经很淡, 而近距离小屏上它就够明显了.
     *
     * @since 6.0.6
     */
    val idleProgressBarHeightDp: Int = IDLE_PROGRESS_BAR_HEIGHT_RANGE.first,
    /**
     * 片尾「接下来播放」提前多少秒进入倒计时; 0 = 不提示. 电视端专有.
     *
     * 提示本身在**片尾 (ED) 放完**那一刻就出现 (有 ED 标记时), 但在最后这些秒之前不倒计时 ——
     * 还想看次回预告的人不该被催, 想直接走的人按一下确认就走. 没有 ED 标记的集数则到点才
     * 出现, 出现即倒计时.
     *
     * 取 20 秒: Netflix 15 / Kodi 30 之间.
     *
     * @since 6.0.5
     */
    val upNextTipLeadSeconds: Int = 20,
    /**
     * 在播放器错误时自动切换视频源
     */
    val autoSwitchMediaOnPlayerError: Boolean = true,
    /**
     * 在 Android 上使用高质量 WSOLA 处理非 1x 速度的音频.
     */
    val enableHighQualityAudioTimeStretch: Boolean = true,
    /**
     * 「边下边播」: Android 上在线播放时把下过的数据存在本机 (见 video-player 的 `PlaybackDiskCache`):
     * 往回拖、重看时从盘上读, 拖动预览下载过的位置马上出画面. 关着时不存, 拖动预览每个位置都要先下载.
     * 每打开一个视频时读一次.
     */
    val enablePlaybackDiskCache: Boolean = false,
    /** 杜比、DTS 这类音轨要不要直通, 见 [AudioPassthroughMode]. 每次选音轨时读. */
    val audioPassthrough: AudioPassthroughMode = AudioPassthroughMode.AUTO,
    /**
     * 隧道播放: Android 上视频解码器把画面直接送硬件视频层, 不经系统合成 (见 video-player 的 `TunneledPlayback`).
     * 开着时拖动预览一律画在全屏上 (见 [seekPreviewOnFullScreen]). 播放中改了当场生效.
     */
    val tunneledPlayback: Boolean = false,
    /**
     * 6.2 的 HLS 插播广告过滤开关, 由 [hlsAdFilteringMode] 取代, 只在迁移时读取 (见 [effectiveHlsAdFilteringMode]).
     *
     * 5.7 至 6.1 的同类开关是默认关闭的 `enableExperimentalHlsSegmentFiltering`, 不读取.
     *
     * @since 6.2
     */
    val enableHlsAdFiltering: Boolean = true,
    /**
     * 对哪些数据源过滤 HLS 插播广告. `null` 表示用户没有选过, 实际生效的值见 [effectiveHlsAdFilteringMode].
     *
     * @since 6.3
     */
    val hlsAdFilteringMode: HlsAdFilteringMode? = null,
    /**
     * 用于在安卓上设置屏幕刷新率, 解决某些设备会自动限制刷新率的问题 (三星).
     *
     * 0 为不设置 (使用系统默认).
     *
     * @since 4.8
     */
    val displayModeId: Int = 0,
    /**
     * 长按期间使用的播放速度. 是绝对速度, 不是相对当前倍速的倍率.
     *
     * @since 4.9
     */
    val fastForwardSpeed: Float = 2.5f, // 3 倍弹幕会跳, 所以慢点, see #1524
    /**
     * 播放倍速. 语义取决于 [rememberPlaybackSpeed]:
     *
     * - [rememberPlaybackSpeed] 为 `true` 时, 这是**全局常驻倍速**: 播放器内的调整会写回这里,
     *   跨剧集、条目和应用重启保持.
     * - [rememberPlaybackSpeed] 为 `false` 时, 这是**默认倍速**: 只作为每次进入播放器的起始值,
     *   播放器内的调整不会写回, 退出播放器后即丢弃.
     *
     * 始终位于 [minPlaybackSpeed]..[maxPlaybackSpeed] 范围内; 量化由 UI 层 (SteppedSlider) 保证.
     *
     * @since 5.8
     */
    val playbackSpeed: Float = 1f,
    /**
     * 是否记住播放器内的倍速调整. 见 [playbackSpeed].
     *
     * @since 6.0
     */
    val rememberPlaybackSpeed: Boolean = true,
    /**
     * 用户可调倍速范围的下界.
     *
     * @since 5.8
     */
    val minPlaybackSpeed: Float = 0.5f,
    /**
     * 用户可调倍速范围的上界.
     *
     * @since 5.8
     */
    val maxPlaybackSpeed: Float = 2.5f,
    /**
     * 播放器的音量.
     *
     * 在 Desktop 和 iOS 使用, Android 总是使用系统音量.
     *
     * @since 4.11
     */
    val playerVolume: PlayerVolume = PlayerVolume(1f, false),
    /**
     * 播放中用户离开应用时的行为. 见 [BackgroundBehavior].
     *
     * @since 5.0
     */
    val backgroundBehavior: BackgroundBehavior = BackgroundBehavior.AUTO_PICTURE_IN_PICTURE,
    /**
     * TV: 播放器控制层两行 (胶囊行 / 图标行) 的自定义版式 —— 顺序与显隐. 电视端专有.
     *
     * 那两行上摆着十几个功能, 而各人用得上的完全不是同一批: 不看弹幕的人嫌前几颗碍事,
     * 常换源的人希望它排在第一颗. 默认版式 (见 [TvPlayerChromeItem] 的声明顺序) 只是个合理的起点,
     * 这里让用户自己排, 而且可以排**几套**换着用 (见 [TvPlayerChromePresets]); 改的地方是
     * 播放器里长按控制层上的按钮打开的「自定义播放器按钮」(`TvPlayerChromeLayoutPage`;
     * 评论胶囊的长按是排序菜单, 这一页在菜单末项).
     *
     * @since 6.0.7
     */
    val tvPlayerChrome: TvPlayerChromePresets = TvPlayerChromePresets.Default,
    /**
     * TV: 播放器评论面板 (本集吐槽箱) 的排序, 在评论胶囊的长按菜单里换.
     */
    val episodeCommentSort: EpisodeCommentSort = EpisodeCommentSort.TIME_ASCENDING,
    /**
     * 平板模式: 打开一集时先停在剧照上, 点播放键才开始; 数据源照常查找、选好的资源照常打开 (见 PlaybackStartHold). 电视上不起作用.
     */
    val holdStartOnOpen: Boolean = false,
    /**
     * 平板模式: 双击画面做什么 (见 [TabletDoubleTap]). 电视上不起作用.
     */
    val tabletDoubleTap: TabletDoubleTap = TabletDoubleTap.SIDE_SEEK,
    // WARNING: if you add new property here, review Companion properties.
    @Suppress("PropertyName") @Transient val _placeholder: Int = 0,
) {
    /**
     * 实际生效的 [hlsAdFilteringMode]. 用户没有选过时, 在 6.2 关闭了过滤 ([enableHlsAdFiltering]) 的保持关闭,
     * 其余使用 [HlsAdFilteringMode.SMART].
     */
    val effectiveHlsAdFilteringMode: HlsAdFilteringMode
        get() = hlsAdFilteringMode
            ?: if (enableHlsAdFiltering) HlsAdFilteringMode.SMART else HlsAdFilteringMode.OFF

    /**
     * 应用新的可调倍速范围，并将依赖该范围的值限制在其中。
     */
    fun withPlaybackSpeedRange(
        range: ClosedFloatingPointRange<Float>,
    ): VideoScaffoldConfig {
        require(range.endInclusive - range.start >= MIN_PLAYBACK_SPEED_RANGE_WIDTH) {
            "Playback speed range must span at least $MIN_PLAYBACK_SPEED_RANGE_WIDTH, but was $range"
        }
        return copy(
            minPlaybackSpeed = range.start,
            maxPlaybackSpeed = range.endInclusive,
            playbackSpeed = playbackSpeed.coerceIn(range),
            fastForwardSpeed = fastForwardSpeed.coerceIn(range),
        )
    }

    companion object {
        /**
         * 播放器统一支持的硬范围下界.
         */
        const val MIN_SUPPORTED_PLAYBACK_SPEED: Float = 0.25f

        /**
         * 播放器统一支持的硬范围上界.
         */
        const val MAX_SUPPORTED_PLAYBACK_SPEED: Float = 4.0f

        /** 用户可调倍速范围的最小宽度，即一个档位。 */
        const val MIN_PLAYBACK_SPEED_RANGE_WIDTH: Float = 0.25f

        /**
         * 将 RangeSlider 的候选值规范化为至少一个档位宽的合法范围。
         */
        fun normalizePlaybackSpeedRange(
            range: ClosedFloatingPointRange<Float>,
            previousRange: ClosedFloatingPointRange<Float>? = null,
        ): ClosedFloatingPointRange<Float> {
            val start = range.start.coerceIn(MIN_SUPPORTED_PLAYBACK_SPEED, MAX_SUPPORTED_PLAYBACK_SPEED)
            val end = range.endInclusive.coerceIn(MIN_SUPPORTED_PLAYBACK_SPEED, MAX_SUPPORTED_PLAYBACK_SPEED)
            if (end - start >= MIN_PLAYBACK_SPEED_RANGE_WIDTH) return start..end

            // RangeSlider 允许两个 thumb 重合。此时依据前一帧的值判断被拖动的一端，
            // 固定另一端，避免左 thumb 向右拖时把整个最小范围一起向右推。
            if (previousRange != null) {
                if (start > previousRange.start) {
                    return (end - MIN_PLAYBACK_SPEED_RANGE_WIDTH).coerceAtLeast(MIN_SUPPORTED_PLAYBACK_SPEED)..end
                }
                if (end < previousRange.endInclusive) {
                    return start..(start + MIN_PLAYBACK_SPEED_RANGE_WIDTH).coerceAtMost(MAX_SUPPORTED_PLAYBACK_SPEED)
                }
            }

            val adjustedEnd = (start + MIN_PLAYBACK_SPEED_RANGE_WIDTH).coerceAtMost(MAX_SUPPORTED_PLAYBACK_SPEED)
            return if (adjustedEnd - start >= MIN_PLAYBACK_SPEED_RANGE_WIDTH) {
                start..adjustedEnd
            } else {
                (end - MIN_PLAYBACK_SPEED_RANGE_WIDTH).coerceAtLeast(MIN_SUPPORTED_PLAYBACK_SPEED)..end
            }
        }

        /**
         * 纯画面态那条贴底进度条**显示时**的粗细可选范围 (dp), 见 [idleProgressBarHeightDp];
         * 不显示是另外的 0 档, 1dp 刻意不给.
         *
         * 下限 2dp = 1080p 电视上 4px: 再细 (1dp) 在亮画面上基本看不出来, 等于白给一档.
         * 上限 8dp: 到这儿它已经是"屏幕底下有条进度条"而不是"画面边缘的一道刻度"了,
         * 再粗就开始吃画面 —— 而这条东西存在的前提就是不打扰观看.
         */
        val IDLE_PROGRESS_BAR_HEIGHT_RANGE = 2..8

        /**
         * 片尾倒计时可选的秒数范围, 见 [upNextTipLeadSeconds]. 0 = 关掉这一档提示.
         *
         * 上限 30 秒: 对齐同类应用的最长档 —— 商业流媒体 (Netflix/Disney+/Prime) 一律 10~15 秒,
         * 自建那一类 (Jellyfin/Emby, Kodi 的 Up Next 插件) 才到 30 秒. 再往上就没有参照物了,
         * 而且倒数太久本身就是在催人.
         */
        val UP_NEXT_TIP_LEAD_SECONDS_RANGE = 0..30

        /** 倒计时秒数的步进: 遥控器上一次左右键跳一格, 太细会按到手酸. */
        const val UP_NEXT_TIP_LEAD_SECONDS_STEP = 5

        @OptIn(SerializationOnly::class)
        @Stable
        val Default = VideoScaffoldConfig()

        @OptIn(SerializationOnly::class)
        val AllDisabled = VideoScaffoldConfig(
            fullscreenSwitchMode = FullscreenSwitchMode.ONLY_IN_CONTROLLER,
            enableFramePreview = false,
            videoEnhancementDefaultMode = VideoEnhancementDefaultMode.OFF,
            pauseVideoOnEditDanmaku = false,
            pauseVideoOnScrub = false,
            autoMarkDone = false,
            hideSelectorOnSelect = false,
            touchHideSelectorOnSelect = false,
            autoFullscreenOnLandscapeMode = false,
            enableFoldableHoverMode = false,
            autoPlayNext = false,
            autoSkipOpEd = false,
            skipOpEdMode = SkipOpEdMode.OFF,
            upNextTipLeadSeconds = 0,
            showIdleProgressBar = false,
            autoSwitchMediaOnPlayerError = false,
            enableHighQualityAudioTimeStretch = false,
            hlsAdFilteringMode = HlsAdFilteringMode.OFF,
            backgroundBehavior = BackgroundBehavior.PAUSE,
        )
    }

    /**
     * 实际生效的 OP/ED 处理方式: 选过新选项就用它, 没选过则按旧版那个布尔开关换算.
     *
     * 计算属性而不是构造参数: 它不参与序列化, 也就不会把"没选过"这个信息写没了.
     */
    val effectiveSkipOpEdMode: SkipOpEdMode
        get() = skipOpEdMode ?: if (autoSkipOpEd) SkipOpEdMode.AUTO else SkipOpEdMode.OFF

    /**
     * 纯画面态那条贴底进度条实际的粗细 (dp); 0 = 不显示.
     *
     * 旧开关 [showIdleProgressBar] 关着就是 0 —— 否则 6.0.5 / 6.0.6-alpha01 里关掉过它的人升级后
     * 会被悄悄打开. 设置页一动滑块就把旧开关置真, 从那以后 [idleProgressBarHeightDp] (含 0 档) 说了算.
     */
    val effectiveIdleProgressBarHeightDp: Int
        get() = if (showIdleProgressBar) idleProgressBarHeightDp else 0

    @Serializable
    data class PlayerVolume(val level: Float, val mute: Boolean)
}
