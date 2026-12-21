/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import me.him188.ani.app.domain.subscription.NewWorksWatch
import me.him188.ani.app.ui.foundation.tv.nativeview.TvGridPageExtension

/*
 * 订阅详情 (hero 态) 挂在网格页上的信息、按钮与列表: 页面 (TvSubscribePage) 经这里的接口与入口接它, 视图在安卓那边
 * (TvSubscribePanelExtension、TvSubscribeHeroPanel.kt、TvSubscribeNewWorksHero.kt).
 */

/** 订阅详情挂在网格页上的扩展 (安卓是 [TvSubscribePanelExtension]): 页面经它接「列表里翻过这一格的头」与返回本页的落点. */
internal interface TvSubscribePanel : TvGridPageExtension {
    /** 列表里翻过这一格的头 (-1 往左、1 往右): 页面换到旁边有番的那一格 */
    var onFlipPastEnd: ((Int) -> Unit)?

    /**
     * 返回本页时的落点: 上次从列表里行键是 [row] 的那一行离开的回到那一行; 列表还没排出来时先落按钮, 排出来时还停在按钮上就挪过去.
     * 没有 [row] 时落按钮. 不在 hero 态时什么都不做, 返回 false.
     */
    fun focusLanding(row: String?): Boolean
}

/** hero 态卡右边的几颗按钮 */
internal enum class TvSubscribeButton {
    /** 播放第 N 集 */
    PLAY,

    /** 订阅版本: 开版本列表 (下不下载的订阅都有; 版本要处理时带点) */
    VERSION,

    /** 下载: 开下载弹窗 (自动下载新剧集、下哪些集) */
    DOWNLOAD,

    /** 进作品详情页 */
    DETAILS,

    /** 订阅设置: 开订阅设置 (同系列、新作通知) */
    SETTINGS,

    /** 取消订阅 */
    UNSUBSCRIBE;

    /** 取消这类动作: 图标与名字用错误色 */
    val danger: Boolean get() = this == UNSUBSCRIBE
}

/**
 * hero 态那张海报的封面顶离页面顶 (聚焦放大往上伸出的那截也在屏内): 页面给网格页的海报顶 (TvNativeGridPageView.heroPosterTopPx /
 * rowsHeroPosterTopPx) 与扩展里信息、按钮的位置都按它.
 */
internal val TV_SUBSCRIBE_HERO_CARD_TOP = 32.dp

/**
 * 订阅详情的扩展 (见 [TvSubscribePanel]): 样子跟着主题与模糊背景开关, 海报多大同卡片墙上的卡 ([tvSubscribeHeroCardSize]: 卡宽、封面高).
 * [lastButton] = 上次聚焦的那颗按钮 (跨导航保存, 从详情页、播放器返回回到它), [onButtonFocused] 记下; 从列表那一行开播离开时 [onLeaveFromRow] 记下行键.
 */
@Composable
internal expect fun rememberTvSubscribePanel(
    lastButton: () -> TvSubscribeButton,
    onButtonFocused: (TvSubscribeButton) -> Unit,
    onLeaveFromRow: (String) -> Unit,
): TvSubscribePanel

/**
 * 订阅详情的内容 (产品设计「订阅详情」): 卡 ([card]) 右边的信息与按钮、下面的统计与每集一行的列表, 都跟着这一部当场换 (下载在模型里常开着, 换番当场就有).
 * 按钮 (播放、作品详情总有, 别的订阅着就有): 播放进剧集页, 下载开这一页的下载弹窗 ([TvSubscribeHeroDialog.Downloads]: 新剧集、版本与已播出的各集;
 * 版本要处理时那颗带点), 订阅设置开订阅流程那一层的弹窗 ([TvSubscribeFlow.openSettings]: 同系列与新作通知), 作品详情进详情页, 取消订阅走 [TvSubscribeFlow.unsubscribe]
 * (办完叫 [onUnsubscribed]). 列表的动作: 本机有或已播出的播放, 还没播出的与长按开这一集的详情,
 * 最上面的提醒行: 这一部要处理的打开通知中心那一条 (在右栏处理), 自动下载暂停的去能解决它的那一页. 换番时列表滚回顶.
 */
@Composable
internal expect fun TvSubscribeHeroContent(
    extension: TvSubscribePanel,
    card: TvSubscribeCard?,
    snapshot: TvSubscribeSnapshot?,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    onUnsubscribed: () -> Unit,
    onOpenDetails: () -> Unit,
)

/**
 * 新作通知的详情 (产品设计「新作通知」): 订阅页「等待开播」里它的卡上按确定进的 hero 态, 复用订阅详情的扩展 ([TvSubscribePanel]).
 * - 卡右边: 「「X」系列新作通知」, 「范围」(系列主线上以后公布的作品, 不分类型; 只通知、不自动订阅), 下面一行哪天开的、通知过几部;
 * - 按钮: 第一颗带字的那颗是「编辑」(开那个系列的订阅弹窗: 同系列作品一起订 / 取消、新作通知开不开, 主按钮「保存」,
 *   见 [TvSubscribeFlow.openNewWorksSeries]), 再是「关闭新作通知」(不确认, 弹提示); 订阅详情的别的按钮这里藏起来.
 *   在编辑里去掉勾或按了关闭, 这一份没了就离开详情 ([onClosed], 只叫一次);
 * - 下面是通知过的新作, 新发现的在前, 每部一行写名字、播到哪、订没订着: 按一部 —— 订着的进它的详情页, 没订的开它的订阅弹窗.
 *   还没有时写一句说明.
 */
@Composable
internal expect fun TvSubscribeNewWorksHeroContent(
    extension: TvSubscribePanel,
    card: TvSubscribeCard,
    cardWatch: NewWorksWatch,
    model: TvSubscribeModel,
    onClosed: () -> Unit,
)
