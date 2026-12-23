/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.playback

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import me.him188.ani.app.platform.Context
import me.him188.ani.app.domain.player.VideoLoadingState

/**
 * 被保留在后台的那个播放会话是哪一集.
 *
 * 分两层:
 *
 * - **身份** ([subjectId] / [episodeId]): 入口按钮拿它导航回播放页, 宿主也拿它认"要播的正是
 *   某个会话此刻在播的那一集". **认会话只能比这两个字段**, 不能比整个对象 —— 展示字段是
 *   随条目信息加载才补上的, 拿一个刚构造的空壳去 `==` 现有会话必然不等, 于是每次回播放页都会
 *   把热好的会话销毁重建, 而且不报错 (保留会话整个功能静默失效). 用 [isSameEpisodeAs].
 * - **展示** ([subjectTitle] / [coverUrl] / [episodeSort]): 给入口面板显示"后台在播什么"用的
 *   (见 TV 的快捷菜单). 原先刻意不带这些, 理由是"要等条目信息加载" —— 那条对**保留会话**不
 *   成立: 会话的 ViewModel 就活在内存里, 用户能走到入口的时候它早加载完了, 宿主只是顺着
 *   已有的那条 flow 多取两个值, 不产生任何额外请求.
 *
 * 展示字段可能为空 (刚建会话、条目信息还没到的那一小会儿), 显示端要能接受空值.
 */
@Immutable
data class RetainedPlaybackSessionInfo(
    val subjectId: Int,
    val episodeId: Int,
    val subjectTitle: String = "",
    /** 番的原名, 开了「显示原名」时显示; 空 = 还不知道. */
    val subjectOriginalTitle: String = "",
    val coverUrl: String = "",
    /** 集号 (如 "12", "20.5"); 空 = 还不知道. */
    val episodeSort: String = "",
) {
    /** 是不是同一集 —— **只比身份字段**, 见类文档. */
    fun isSameEpisodeAs(subjectId: Int, episodeId: Int): Boolean =
        this.subjectId == subjectId && this.episodeId == episodeId
}

/**
 * 后台会话的播放进度.
 *
 * **故意不放进 [RetainedPlaybackSessionInfo]**: 那个对象被侧边栏"正在播放"条目等路径读着,
 * 而进度每秒变一次 —— 混在一起会让那些与进度无关的读者每秒重组一次. 单独一个状态, 只有
 * 动作面板在读, 面板不开就没人订阅.
 *
 * 实际上它基本是静止的: 退出播放页会把会话按暂停 (跟随房主那种情形除外).
 */
@Immutable
data class PlaybackProgress(
    val positionMillis: Long,
    /** 总时长; 0 = 还不知道 (容器头没读完). */
    val durationMillis: Long,
)

/**
 * 后台会话此刻正在播放的那条**缓存**是哪一条.
 *
 * 用途只有一个: 缓存页在删除确认框里多提示一句"这一集正在播放". 删掉正在播的缓存不会当场
 * 出事 —— 播放器手上那个文件句柄在文件被删之后依然有效, 画面照常走; 但下一次拖进度条就会
 * 落到错误的偏移上, 变成一句没头没尾的"未知错误" (真因见 `SwitchMediaOnPlayerErrorExtension`
 * 里 `observeCacheDeletedAndHandle` 的注释). 删除本身是允许的, 只是得让用户知道会发生什么.
 *
 * **三个字段缺一不可**: 合集资源 (一个种子覆盖多集) 的各集缓存共用同一个 `origin.mediaId`,
 * 同一集也可能同时有 BT 和 WEB 两条缓存 —— 只比其中一两个都会把提示挂到不相干的行上.
 */
@Immutable
data class PlayingCacheInfo(
    val subjectId: Int,
    val episodeId: Int,
    /** 缓存来源 [me.him188.ani.datasources.api.Media] 的 mediaId (不是 `CachedMedia.mediaId`). */
    val originMediaId: String,
) {
    fun matches(subjectId: Int, episodeId: Int, originMediaId: String?): Boolean =
        this.subjectId == subjectId && this.episodeId == episodeId && this.originMediaId == originMediaId
}

/**
 * 后台会话此刻处在哪一步.
 *
 * 入口面板拿它当"正在播放"那行小字显示 (成品文案见 `playbackSessionStatusText`): 慢的源要十几秒,
 * 中途还可能自动换源、最后卡在需要手选 —— 用户退出播放页正是为了不干等, 这行字让他**打开面板的
 * 那一刻**就知道进行到哪了, 而不是只能等一声就绪提示 (或者等不到).
 *
 * 与 `RetainedPlaybackNotice` 同源但性质不同: 那个是**事件** (只在后台、只发一次、要响铃),
 * 这个是**状态** (随时可读, 前后台都更新). 两套判据一致, 见 holder 里 `statusOf` 与 `problemOf`.
 */
@Immutable
sealed interface PlaybackSessionStatus {
    /**
     * 地址还没交给播放器, 走到了 [stage] 这一步.
     *
     * 搜数据源这一步 [sourcesTotal] > 0: 参与搜索的 [sourcesTotal] 个源里查完了 [sourcesFinished] 个,
     * 通过筛选的资源 [found] 条. 其余几步这三个数都是 0.
     */
    data class Preparing(
        val stage: PlaybackPreparingStage = PlaybackPreparingStage.SearchingSources,
        val sourcesFinished: Int = 0,
        val sourcesTotal: Int = 0,
        val found: Int = 0,
    ) : PlaybackSessionStatus

    /** 地址已经交给播放器, 在缓冲首帧. */
    data object Buffering : PlaybackSessionStatus

    /** 缓冲够了, 回去就能看. */
    data object Ready : PlaybackSessionStatus

    /** 查完了但没有自动选中 (偏好不是 WEB 时不自动选), 在等用户自己挑. */
    data object NeedsSelection : PlaybackSessionStatus

    /** 所有数据源都查完了, 没有可播放的结果. */
    data object NoMedia : PlaybackSessionStatus

    /** 流解析出来了但播放器打不开 (常见于 web 源嗅探到的地址失效). */
    data object PlayerError : PlaybackSessionStatus

    /** 解析数据源失败; [cause] 决定显示哪一句原因. */
    data class LoadFailed(val cause: VideoLoadingState.Failed) : PlaybackSessionStatus

    /**
     * 会话接的是电视 (手机遥控电视, 画面在电视上), 电视那边在 [step] 这一步. 电视在这一集上查源、缓冲、出问题时不用它,
     * 照电视报的那一步给上面几种; 见 TvRemoteSessionStatus.
     */
    data class OnTv(val step: TvPlaybackStep, val host: String = "", val title: String = "") : PlaybackSessionStatus
}

/** [PlaybackSessionStatus.OnTv] 的几步. */
enum class TvPlaybackStep {
    /** 连不上电视 ([PlaybackSessionStatus.OnTv.host] 是它的 `IP:端口`, 别的几步不带). */
    Unreachable,

    /** 叫电视播这一集了, 电视还没换过来. */
    Starting,

    /** 电视在播这一集 (播着或暂停着). */
    Playing,

    /** 电视上按返回退出了播放页, 这一集留在电视的后台会话里. */
    LeftPlayer,

    /** 电视在播别的 ([PlaybackSessionStatus.OnTv.title] 是它在播的番名), 或什么也没在播 (title 为空). */
    OtherContent,

    /** 电视上的 Izuko 太旧, 没有手机遥控用的接口. */
    Outdated,
}

/**
 * [PlaybackSessionStatus.Preparing] 走到了哪一步, 与播放画面上转圈时那行字的分法一一对应:
 * 面板上说的与点进去画面上写的是同一件事.
 */
enum class PlaybackPreparingStage {
    /** 还在搜数据源, 或查完了在等自动选中. */
    SearchingSources,

    /** 系统没网, 恢复后接着放. */
    WaitingForNetwork,

    /** 选中的是 BT 资源, 在等 BT 服务起来 (第一次要十几秒). */
    StartingBtService,

    /** 选好了, 在解析播放地址. */
    ResolvingSource,

    /** 地址解析出来了, 在打开视频. */
    PreparingVideo,

    /** BT 资源在取种子信息. */
    FetchingTorrentInfo,

    /** BT 资源只有磁力链接 (只有 btih, 没有种子文件、没有 tracker), 在从 BT 网络取种子信息. */
    FetchingTorrentInfoFromMagnet,
}

/**
 * 后台保留着的播放会话的入口把手.
 *
 * 会话本体 (播放器 + 整条起播流水线) 挂在应用根部一个应用级 ViewModel 上, 退出播放页不销毁;
 * 而"回到会话"的入口按钮散落在各页面里 (遥控器形态是侧边栏的"正在播放"条目). 入口经本把手
 * 判断该不该显示、结束会话, 导航则由入口自己按 [RetainedPlaybackSessionInfo] 发起 ——
 * 入口**绝不自己去持有会话**, 那样会造出第二个播放器.
 *
 * 只在开了 `AniUiBehavior.retainPlaybackSession` 的形态下有非空的 [session]; 其余形态拿到的是
 * [None], 入口自然不渲染.
 */
@Stable
interface PlaybackSessionEntry {
    /** 当前保留着的会话; `null` = 没有 (没进过播放页, 或已被结束/被新的会话替换后又结束). */
    val session: RetainedPlaybackSessionInfo?

    /** 会话的播放进度; `null` = 还不知道 (刚建会话/没有会话). 见 [PlaybackProgress]. */
    val progress: PlaybackProgress?

    /** 会话进行到哪一步了; `null` = 没有会话. 见 [PlaybackSessionStatus]. */
    val status: PlaybackSessionStatus?

    /** 会话正在播的那条缓存; `null` = 没在播缓存 (在线源), 或没有会话. 见 [PlayingCacheInfo]. */
    val playingCache: PlayingCacheInfo? get() = null

    /**
     * 会话的播放器是播着 (true) 还是停着 (false), 照播放器的 playWhenReady (同小窗上的播放键); `null` = 没有会话.
     * 手机底栏上面那条正在播放 (TouchPhoneNowPlayingAccessory) 据此画播放 / 暂停.
     */
    val playing: Boolean? get() = null

    /** 播着就暂停, 停着就接着播 (同小窗上的播放键); 没有会话时什么都不做. */
    fun togglePause() {}

    /**
     * 结束会话: 销毁播放器与整条流水线.
     *
     * 必须有这个出口 —— 否则会话会一直活着 (占着解码器与缓冲), 用户只能靠再点开另一集来替换它.
     */
    fun close()

    /**
     * **不进播放页, 直接在后台把某一集起起来**: 建会话 + 建它的 ViewModel, 整条"搜数据源 → 选源 →
     * 起播"的流水线就跑起来了, 就绪时照常提示 (与退出播放页留下的那种会话完全同源, 之后进播放页
     * 拿回的就是这一个).
     *
     * 它是这套机制的另一半: 原先只能"进去等着它加载, 或者进去了再退出来等", 而慢的源要十几秒 ——
     * 现在可以在动作面板上一键让它先热起来, 人继续浏览.
     *
     * 已经有会话在播这一集时什么都不做 (返回 true); 播别的则**替换**掉 (同"只留一个会话"那条规矩).
     *
     * @param start 起来之后播不播, 见 [BackgroundStart]
     * @return false = 这个形态不支持 (没有保留会话的机制, 见 [None])
     */
    fun startInBackground(subjectId: Int, episodeId: Int, context: Context, start: BackgroundStart = BackgroundStart.Prepare): Boolean

    /** 不保留会话的形态 (手机 / 桌面) 用的空实现. */
    object None : PlaybackSessionEntry {
        override val session: RetainedPlaybackSessionInfo? get() = null
        override val progress: PlaybackProgress? get() = null
        override val status: PlaybackSessionStatus? get() = null
        override fun close() {}
        override fun startInBackground(subjectId: Int, episodeId: Int, context: Context, start: BackgroundStart): Boolean = false
    }
}

/** [PlaybackSessionEntry.startInBackground] 起来之后播不播. */
enum class BackgroundStart {
    /** 照会话的规矩: 看得见 (手机上小窗在) 就装好就播, 看不见就停着装 (动作面板的「在后台准备」、跟着电视换番) */
    Prepare,

    /** 要播 (手机常驻条上的播放键、长按菜单的「后台播放」): 收起过的小窗回来; 接电视的电视停在这一集上时也叫它播 */
    Play,

    /** 装好停着 (切换「播放到电视」之前停着的那个会话按新模式重建时) */
    Paused,

    /**
     * 跟着电视 (开着「播放到电视」而手机上没有会话时, 电视上本来就有播放器): 只读电视、不叫电视做任何事,
     * 应用内小窗不因它弹出来 (常驻条、动作面板照电视写), 手机上按了播放或进过播放页之后照常
     */
    Follow,
}

/**
 * 由 AniAppContent 在应用根部 provide (NavHost 与入口按钮都在里面).
 *
 * 默认 [PlaybackSessionEntry.None]: 预览与测试里没有宿主, 入口按钮自然不渲染, 不必到处判空.
 */
val LocalPlaybackSessionEntry = compositionLocalOf<PlaybackSessionEntry> { PlaybackSessionEntry.None }
