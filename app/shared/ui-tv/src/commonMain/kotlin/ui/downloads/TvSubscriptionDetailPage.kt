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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.navigation.SubjectDetailPlaceholder
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground
import me.him188.ani.app.ui.foundation.navigation.OnReturnToForeground
import me.him188.ani.app.ui.foundation.tv.TvPosterWallScaled
import me.him188.ani.app.ui.main.TvPosterWallPreviewPage
import me.him188.ani.app.ui.subject.collection.TvTabWallListItems
import me.him188.ani.app.ui.subject.collection.TvTabWallPage
import me.him188.ani.utils.platform.currentTimeMillis

/**
 * 一部作品的订阅详情, 单独一页 (详情页收藏钮菜单里的「订阅详情」进它, 见 [TvSubscribeFlow.openDetail]): 就是订阅页里卡片上按确定进的那个订阅详情
 * (放送、版本、一排按钮与每集一行的列表, 见 [TvSubscribeWall]), 只有这一部 —— 一面只有一张卡、一进来就在订阅详情里的海报墙.
 * 按返回离开这一页 ([onBack]); 在里面取消了订阅也离开.
 */
@Composable
fun TvSubscriptionDetailPage(subjectId: Int, onBack: () -> Unit, modifier: Modifier = Modifier) {
    // 海报墙大小 (动作面板): 卡片按它缩放 (同订阅页)
    TvPosterWallScaled { TvSubscriptionDetailContent(subjectId, onBack, modifier) }
}

/** 这部作品的条目读过了 ([info] 可能就是没有) */
private class TvSubscriptionDetailInfo(val info: SubjectCollectionInfo?)

@Composable
private fun TvSubscriptionDetailContent(subjectId: Int, onBack: () -> Unit, modifier: Modifier) {
    // 用主界面那一份订阅数据 (订阅、引擎状态、名字封面当场就有); 没有时自己建一份
    val model = LocalTvSubscribeFlow.current?.model ?: viewModel { TvSubscribePageViewModel() }.model
    val scope = rememberCoroutineScope()
    val navigator = LocalNavigator.current
    val saved by model.snapshot.collectAsState()
    // 本地有条目的先照它画: 没有分集时去取的那一下 (至多几秒) 不空着等, 取到了换上; 本地一点都没有的等取完 (至多几秒) 再画
    val read by produceState<TvSubscriptionDetailInfo?>(null, subjectId) {
        val local = model.infoOf(subjectId)
        if (local != null) value = TvSubscriptionDetailInfo(local)
        if (local == null || local.episodes.isEmpty()) value = TvSubscriptionDetailInfo(model.infoFetched(subjectId) ?: local)
    }
    val live = remember(saved, read) {
        val base = saved ?: return@remember null
        // 订阅着、条目也读出来了的 (收藏菜单里进来的就是): 当场就画, 不等再读一遍条目 (等的那一下页面是空的, 先黑一下)
        if (subjectId in base.subscriptions && base.subjects[subjectId]?.info != null) return@remember base
        base.with(subjectId, (read ?: return@remember null).info)
    }
    // 离开这一页 (取消订阅后当场离开、进了别的页) 时照离开前那一份画, 见 TvKeptWhileAway; 这一页自己开的弹窗不算离开 (照返回栈认), 弹窗里改的当场画
    val foreground = LocalPageIsForeground.current
    val kept = remember { TvKeptWhileAway<TvSubscribeSnapshot>() }
    val snapshot = kept.of(live, foreground.value)
    val card = remember(snapshot) { snapshot?.let { tvSubscribeDetailCard(it, subjectId) } }
    val cards = card?.let(::listOf)
    val state = rememberTvSubscribePageState(heroOnly = true)
    val currentCards by rememberUpdatedState(cards)
    val items = remember { TvTabWallListItems { currentCards } }
    val openDetails: (TvSubscribeCard) -> Unit = { opened ->
        navigator.navigateSubjectDetails(opened.subjectId, SubjectDetailPlaceholder(opened.subjectId, name = opened.title, coverUrl = opened.imageUrl.orEmpty()))
    }
    OnReturnToForeground("subscription-detail") { model.reloadSubjects() }

    TvTabWallPage(
        nativeState = state.grid,
        tabs = TV_SUBSCRIPTION_DETAIL_TABS,
        gridTab = { TV_SUBSCRIPTION_DETAIL_TAB },
        showGridTab = {},
        gridKeyOf = { 0 },
        counts = { currentCards?.size },
        label = { "" },
        items = items,
        subjectIdOf = { it.subjectId },
        onOpen = openDetails,
        // 播放键同订阅详情里的「播放」(见 tvSubscribePlayTarget); 还没有能播的集进详情页
        onPlay = { played ->
            val target = snapshot?.of(played.subjectId)?.let { subscribed ->
                tvSubscribePlayTarget(
                    TvSubscribeHeroInput(subscribed, model.steadyDownloadsOf(played.subjectId).value.orEmpty(), currentTimeMillis(), TimeZone.currentSystemDefault()),
                )
            }
            if (target != null) navigator.navigateEpisodeDetails(played.subjectId, target.episodeId) else openDetails(played)
        },
        onRefresh = { scope.launch { model.reloadSubjects() } },
        page = "subscription-detail",
        wallScalePage = TvPosterWallPreviewPage.COLLECTION,
        modifier = modifier,
        // 订阅详情里焦点在按钮上 (海报不落焦点); 从列表那一行开播离开的回到那一行 (行键用掉就清)
        heroLanding = {
            val row = state.heroRow
            state.heroRow = null
            state.panel?.focusLanding(row)
        },
        hideTabsInHero = true,
        confirmPlays = false,
        heroOnly = onBack,
    ) {
        TvSubscribeWall(this, TV_SUBSCRIPTION_DETAIL_TAB, state, model, cards, cards, cards, empty = false, onLeaveHero = onBack, snapshot = snapshot)
    }
}

/**
 * 单独一页的订阅详情的那张卡: [subjectId] 在 [snapshot] 里的名字与封面 ([snapshot] 里要有它, 见 [TvSubscribeSnapshot.with]).
 * 卡片墙在这一页看不见, 只用它的海报与名字.
 */
internal fun tvSubscribeDetailCard(snapshot: TvSubscribeSnapshot, subjectId: Int): TvSubscribeCard {
    val subject = snapshot.subjects[subjectId]
    return TvSubscribeCard(
        subjectId = subjectId,
        title = subject?.title.orEmpty(),
        imageUrl = subject?.imageUrl,
        tab = TV_SUBSCRIPTION_DETAIL_TAB,
    )
}

/** 这一页的海报墙只有一格 (标签栏在订阅详情里藏着, 这一格叫什么不显示) */
private val TV_SUBSCRIPTION_DETAIL_TAB = TvSubscribeTab.Airing
private val TV_SUBSCRIPTION_DETAIL_TABS = listOf(TV_SUBSCRIPTION_DETAIL_TAB)

/**
 * 页面不在前台时 (离开这一页的退场那一下、被别的页盖着) 照最后在前台时的那一份画: 在前台时照最新的、记下; 不在前台时给记下的那一份
 * (还没记过时照最新的). 取消订阅后当场离开这一页, 命令在退场淡出时才写进去: 照最新的画, 按钮、提醒行在淡出的这一下没了, 焦点被挤走.
 */
internal class TvKeptWhileAway<T : Any> {
    private var last: T? = null

    /** 此刻画哪一份: [live] 是最新的, [foreground] 是这一页在不在前台 */
    fun of(live: T?, foreground: Boolean): T? {
        val kept = last
        if (!foreground && kept != null) return kept
        if (foreground) last = live
        return live
    }
}
