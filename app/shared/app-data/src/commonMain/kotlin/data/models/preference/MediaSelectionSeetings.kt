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
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import me.him188.ani.app.domain.media.selector.KindOrder
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.datasources.api.source.MediaSourceKind
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/**
 * 数据源选择器 (播放页面点击 "数据源" 按钮弹出的) 的设置
 * @see MediaPreference
 */
@Serializable
@Immutable
data class MediaSelectorSettings
@Deprecated("Use Default instead", level = DeprecationLevel.ERROR)
constructor(
    /**
     * 即使数据源禁用, 也在选择器中以灰色显示, 方便临时启用
     */
    val showDisabled: Boolean = true,
    /**
     * 完结后隐藏单集资源
     */
    val hideSingleEpisodeForCompleted: Boolean = true,
    /**
     * 优先选择季度全集资源
     */
    val preferSeasons: Boolean = true,
    /**
     * 优先选择季度全集资源
     * @since 3.2.0-beta04
     */
    val autoEnableLastSelected: Boolean = true,
    /**
     * 已发布版本存的「优先选择数据源类型」, 只在 [kindOrder] 没存过时用来推出先后 ([KindOrder.fromLegacy]); 新的设置不写它.
     * @since 3.5
     */
    @SerialName("preferKind")
    val legacyPreferKind: MediaSourceKind? = null,
    /**
     * 快速选择在线数据源 [MediaSourceKind.WEB]
     * @since 4.1
     */
    val fastSelectWebKind: Boolean = true,
    /**
     * 给 low tier 源加载的宽容时间, 在这个时间内只接受 low tier 加载完成, 
     * 就算 high tier 比 low tier 率先加载完成也不选择.
     * 超过这个时间就放开 tier 限制，从精确匹配资源中按有效 tier 选择。
     * 累计 15 秒后才允许模糊匹配兜底，精确匹配始终优先。计时在记忆源落空后开始。
     * 所有 WEB 源都已结束时不再等待, 直接做出到时后的同一选择.
     * 无限等待只接受低 tier 精确匹配，不进入后续阶段。
     * @since 4.1
     */
    val fastSelectWebLowTierToleranceDuration: Duration = 5.seconds, // 注意, 这是 'enum'. 查看 UI 代码以确定有哪些值可以选.
    /**
     * 使用随应用交付的离线 ONNX 模型自动识别并通过在线数据源的图片验证码.
     * 关闭后遇到图片验证码将直接进入需要用户手动处理的流程.
     *
     * 注意: iOS 上没有交互式验证码填写入口, 关闭后将没有兜底手段, 因此设置界面在 iOS 上不暴露该开关,
     * 该平台恒为默认值 (开启).
     * @since 4.9
     */
    val enableImageCaptchaAutoSolve: Boolean = true,
    /**
     * Web 源播放 session 搜索缓存的有效期, 用于切换剧集或短暂退出后重新进入播放页时复用搜索结果.
     * 实际生效值为此值与数据源配置中定义的值的较小者. 为 0 时禁用缓存.
     */
    val webSearchCacheTtl: Duration = 6.hours, // 注意, 这是 'enum'. 查看 UI 代码以确定有哪些值可以选.
    /**
     * 手动查找页的「记住选择」开关: 点选剧集播放时是否写浏览记忆, 之后每集按记住的位置自动选择.
     * @since 6.2
     */
    val rememberManualSelection: Boolean = true,
    /**
     * 「完整搜索」: 开始播放后还没查完的数据源怎么办 (见 [FullSearchMode]). null = 没选过, 按设备定 (见 [effectiveFullSearchMode]).
     */
    val fullSearchMode: FullSearchMode? = null,
    /**
     * 「同时搜索的数据源」: 同时在查的数据源最多几个, 0 = 不限. 吃不消时应用会自动往下调一级并告知 (见 `SearchConcurrency`).
     */
    val searchConcurrency: Int = 0,
    /**
     * 订阅更新时把这个订阅的数据源排回订阅里的顺序. 关闭 (默认) 时保留用户自己调过的顺序, 新加的源排在最后;
     * 数据源的配置照常随订阅更新, 启用 / 停用一直保留 (见 `MediaSourceSubscriptionUpdater`).
     */
    val restoreSubscriptionOrder: Boolean = false,
    /**
     * 「数据源类型的先后」(见 [KindOrder]): 自动选源只选列表里的类别, 按先后一类一类挑; 空列表为不限.
     * 为 null 是已发布版本的设置, 照 [legacyPreferKind] 推 (见 [effectiveKindOrder]).
     */
    val kindOrder: List<SourceCategory>? = null,
    @Suppress("PropertyName") @Transient val _placeholder: Int = 0,
) {
    /** 生效的「数据源类型的先后」, 空列表为不限 */
    val effectiveKindOrder: List<SourceCategory>
        get() = kindOrder ?: KindOrder.fromLegacy(legacyPreferKind)

    /**
     * 先后里第一类的 [MediaSourceKind] (网盘的源是 [MediaSourceKind.WEB]); 不限为 null.
     * 选源器里「先等哪一类查完」「在线源的截止时间」与在线源那几项设置照它.
     */
    val preferKind: MediaSourceKind?
        get() = effectiveKindOrder.firstOrNull()?.mediaSourceKind

    /** 改「数据源类型的先后」([order] 为空 = 不限) */
    fun withKindOrder(order: List<SourceCategory>): MediaSelectorSettings =
        copy(kindOrder = order.distinct(), legacyPreferKind = null)

    companion object {

        // 新用户会使用的默认设置
        @Stable
        @Suppress("DEPRECATION_ERROR")
        val Default = MediaSelectorSettings(
            kindOrder = KindOrder.DEFAULT, // 新用户
        )

        /**
         * 用于测试, 显示所有 media
         */
        @Stable
        @Suppress("DEPRECATION_ERROR")
        val AllVisible = Default.copy(
            hideSingleEpisodeForCompleted = false,
        )
    }
}