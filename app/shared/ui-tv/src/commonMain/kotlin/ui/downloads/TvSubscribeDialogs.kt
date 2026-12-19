/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.ui.foundation.dialogs.AniDialogSwitch
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_BUTTON_GAP
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_BUTTON_PADDING_H
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_CHIP_MARKED_START
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_CHIP_MARK_SIZE
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_CHIP_OUTLINE_ALPHA
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_CHIP_PADDING
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_CHIP_RADIUS
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_DIALOG_MUTED_ALPHA
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_DIALOG_PADDING_H
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_DIALOG_PADDING_V
import me.him188.ani.app.ui.foundation.tv.tvAmbientMarquee
import me.him188.ani.app.ui.foundation.tvLongPressKey
import me.him188.ani.app.ui.foundation.widgets.AniFocusActionButton
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.aniFocusContainerColor
import me.him188.ani.app.ui.foundation.widgets.aniFocusContentColor
import me.him188.ani.app.ui.foundation.widgets.selectedSemantics
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_headline_reading
import org.jetbrains.compose.resources.stringResource

/**
 * 开着的订阅弹窗 ([TvSubscribeFlow.requests])、取消订阅的确认 ([TvSubscribeFlow.unsubscribing]) 与引导 ([TvSubscribeFlow.onboarding]).
 * 同一时刻只画一层 ([TvSubscribeLayer]; 面板是半透明的, 叠着会透出下面的字): 订阅弹窗只画最上面那一层; 取消订阅的确认、点了「订阅」还在读的转圈
 * ([TvSubscribeFlow.loading])、「同系列作品」里长按一部看的简介 ([TvSubscribeFlow.seriesIntro]) 开着时换掉它. 下面那一层改了的都在它的请求里,
 * 上面关掉时照原样回来. 换层是换窗口 (各层大小不一, 或是去做另一件事), 经 [AniDialogSwitch]: 换的那一次两边都不播动画、不空一下.
 */
@Composable
internal fun TvSubscribeDialogs(flow: TvSubscribeFlow) {
    // 逐部查看 (见 TvSubscribeReview): 在详情页上时自己撤掉窗口、状态留着 (见 TvSubscribeFlow.away)
    TvSubscribeReviewHost(flow)
    if (!flow.away) {
        flow.onboarding?.let { onboarding ->
            val toaster = LocalToaster.current
            TvSubscribeOnboardingDialog(flow.model, onboarding, onShown = flow::onboardingShown) { outcome -> flow.onboardingDone(onboarding, outcome, toaster) }
        }
    }
    // 简介里按了「查看详情」、在详情页上: 收起来的那几层不画, 退回原来那一页时照原样回来; 详情页上新开的照常画 (见 TvSubscribeFlow.parks).
    // 简介只换掉开它的那一层 (那一层已经关掉的不画)
    val layer = tvSubscribeLayerOf(
        flow.requests.map { it.id }, flow.parks, flow.seriesIntro?.parent, flow.unsubscribing?.subjectId, flow.loading?.subjectId,
    )
    // 每一层各是各的 (叠上来的另一部的弹窗不接着用下面那一层记下的焦点、读过的东西); 换走的那一层撤掉前的几帧照它最后的数据画
    AniDialogSwitch(layer) { shown ->
        when (shown) {
            is TvSubscribeLayer.Request ->
                rememberLastOf(flow.requests.firstOrNull { it.id == shown.id })?.let { TvSubscribeDialogContent(flow, it) }

            is TvSubscribeLayer.Loading ->
                rememberLastOf(flow.loading?.takeIf { it.subjectId == shown.subjectId })?.let { TvSubscribeLoadingDialog(it, onDismiss = flow::cancelLoading) }

            is TvSubscribeLayer.Intro ->
                rememberLastOf(flow.seriesIntro?.takeIf { it.parent == shown.parent })?.let { TvSeriesWorkIntroDialog(flow, it) }

            is TvSubscribeLayer.Unsubscribe ->
                rememberLastOf(flow.unsubscribing?.takeIf { it.subjectId == shown.subjectId })?.let { TvUnsubscribeConfirmDialog(flow, it) }
        }
    }
}

/** [value] 最后一次不是 null 时的样子: 换走的那一层 (经 AniDialogSwitch) 数据已经撤了, 撤窗口前的几帧照它画 */
@Composable
internal fun <T : Any> rememberLastOf(value: T?): T? {
    val last = remember { TvSubscribeLastValue<T>() }
    if (value != null) last.value = value
    return last.value
}

/** [rememberLastOf] 记的; 不是快照状态 (每次组合照传进来的更新) */
private class TvSubscribeLastValue<T : Any> {
    var value: T? = null
}

/**
 * 点了「订阅」(「订阅设置」、新作通知的「编辑」)、还在读这部作品播到哪与同系列 ([TvSubscribeFlow.loading]): 订阅弹窗的标题、下面一行转圈写在读,
 * 不能选, 没有主按钮; 读出来换成订阅弹窗. 按返回不开.
 */
@Composable
private fun TvSubscribeLoadingDialog(loading: TvSubscribeLoading, onDismiss: () -> Unit) {
    // 与读出来的订阅弹窗同宽 (见 TvSubscribeDialogContent): 换过去时只长高, 不变宽; 标题同读出来的那一种
    TvSubscribeWaitingDialog(
        tvSubscribeDialogTitle(loading.use, loading.title),
        stringResource(Lang.tv_subscribe_headline_reading),
        TV_SUBSCRIBE_DIALOG_NARROW,
        onDismiss,
    )
}

/** 胶囊是什么: 几档里选一档 / 点开一个弹窗 / 当场做一件事 (后两种描边, 跟选项一眼分得开) */
internal enum class TvSubscribeChipRole {
    /** 几档里的一档: 浅底, 选中的深底 */
    OPTION,

    /** 几档里的一档, 点了先开一个弹窗挑细项 (订阅弹窗「下载」一行的「选择剧集」): 同 [OPTION], 字后面「›」 */
    PICK,

    /**
     * 点开一个弹窗 (自动下载、换版本、版本偏好…): 描边, 字后面「›」(同设置里点开有下一层的行); 选中的不描边, 同选项铺底、打勾
     */
    OPENS,

    /**
     * 当场做一件事、再按一下撤回: 描边; 在做的 (loading) 字前转圈, 做完的 (选中) 同选项铺底、打勾
     */
    ACTION,
}

/**
 * 一个胶囊: 选中的铺 secondaryContainer, 字前打勾 (给了 [order] 时写第几, 类别的先后), 聚焦铺实底 (同菜单的聚焦);
 * [loading] 时打勾的地方转圈. [role] 不是选项时描边 (见 [TvSubscribeChipRole]). 字只一行, 一排放不下时截断 (选了的版本名这类长的).
 * 给了 [maxWidth] 时整颗最宽这么宽, 字放不下的截断, 聚焦时走马灯 (「›」不跟着滚).
 */
@Composable
internal fun TvSubscribeChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    role: TvSubscribeChipRole = TvSubscribeChipRole.OPTION,
    order: Int? = null,
    maxWidth: Dp? = null,
    loading: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val content = LocalContentColor.current
    val scheme = MaterialTheme.colorScheme
    val outlined = role == TvSubscribeChipRole.OPENS || role == TvSubscribeChipRole.ACTION
    val marked = selected && !loading
    // 选中的要一眼看得出 (同一排里选中与没选中的并排): 换色底 + 打勾; 点开 / 当场做的没选中时不铺底, 只描边
    val background = when {
        focused -> aniFocusContainerColor()
        selected -> scheme.secondaryContainer
        outlined -> Color.Transparent
        else -> content.copy(alpha = 0.06f)
    }
    val foreground = when {
        focused -> aniFocusContentColor()
        selected -> scheme.onSecondaryContainer
        else -> content
    }
    val shape = RoundedCornerShape(TV_SUBSCRIBE_CHIP_RADIUS)
    Row(
        modifier
            .then(if (maxWidth != null) Modifier.widthIn(max = maxWidth) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .then(if (outlined && !focused && !selected) Modifier.border(1.dp, content.copy(alpha = TV_SUBSCRIBE_CHIP_OUTLINE_ALPHA), shape) else Modifier)
            .background(background, shape)
            .then(if (onLongClick != null) Modifier.tvLongPressKey(onLongPress = onLongClick, onShortPress = onClick) else Modifier)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .then(if (!outlined || selected) Modifier.selectedSemantics(selected) else Modifier)
            .padding(start = if (marked || loading) TV_SUBSCRIBE_CHIP_MARKED_START else TV_SUBSCRIBE_CHIP_PADDING, end = TV_SUBSCRIBE_CHIP_PADDING, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when {
            loading -> CircularProgressIndicator(Modifier.size(TV_SUBSCRIBE_CHIP_CHECK_SIZE), color = foreground, strokeWidth = 2.dp)
            marked && order != null -> TvOptionOrderBadge(order, focused)
            marked -> Icon(Icons.Rounded.Check, contentDescription = null, Modifier.size(TV_SUBSCRIBE_CHIP_CHECK_SIZE), tint = foreground)
        }
        val arrow = role == TvSubscribeChipRole.OPENS || role == TvSubscribeChipRole.PICK
        val scrolling = maxWidth != null && focused
        Text(
            if (arrow && maxWidth == null) "$label ›" else label,
            Modifier.weight(1f, fill = false).tvAmbientMarquee(enabled = scrolling, iterations = Int.MAX_VALUE),
            color = foreground,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = if (scrolling) TextOverflow.Clip else TextOverflow.Ellipsis,
        )
        if (arrow && maxWidth != null) {
            // 只是装饰: 读屏与调试接口读到的是名字本身
            Text("›", Modifier.clearAndSetSemantics {}, color = foreground, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/**
 * 弹窗里的按钮: 就是应用里弹窗共用的动作按钮 ([AniFocusActionButton]: 胶囊、按文字定宽, 高 40), 字号同小对话框的按钮.
 * 字里有数字的 (「下载 3 集」「完成选择（12 部）」) 照两位数的字留宽 ([tvReservedButtonWidth]): 勾选时数字变了按钮不一下宽一下窄.
 * 同一颗轮流写几种字的 (简介里的「订阅 / 取消订阅」) 把几种字都给 [widthLabels], 照最长的留宽: 换字时整排不挪.
 * [enabled] 为 false 时照样能聚焦 (转好了不跳焦点), 按了没反应. [danger] = 取消订阅、删除这类: 字是错误色, 聚焦时填错误色、字反白.
 */
@Composable
internal fun TvSubscribeButton(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    danger: Boolean = false,
    widthLabels: List<String> = emptyList(),
    onClick: () -> Unit,
) {
    val style = MaterialTheme.typography.labelLarge
    AniFocusActionButton(
        onClick,
        modifier.then(tvReservedButtonWidth(label, widthLabels, style)),
        loading = loading,
        enabled = enabled,
        accentColor = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified,
    ) {
        Text(label, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * 按钮至少留多宽: [label] 与 [widthLabels] 里最宽的那个字宽, 加上按钮左右内边距. 字里的数字都换成两位 (多于两位的照原位数) 的「8」量;
 * 只有 [label]、里面又没有数字的不留 (照字定宽).
 */
@Composable
private fun tvReservedButtonWidth(label: String, widthLabels: List<String>, style: TextStyle): Modifier {
    if (widthLabels.isEmpty() && label.none { it.isDigit() }) return Modifier
    val templates = (listOf(label) + widthLabels).map { text -> text.replace(Regex("[0-9]+")) { "8".repeat(maxOf(2, it.value.length)) } }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val width = remember(templates, style, density) {
        with(density) { templates.maxOf { measurer.measure(it, style).size.width }.toDp() }
    }
    return Modifier.widthIn(min = width + TV_SUBSCRIBE_BUTTON_HORIZONTAL_PADDING * 2)
}

/** 弹窗按钮左右内边距 (同 [AniFocusActionButton]) */
private val TV_SUBSCRIBE_BUTTON_HORIZONTAL_PADDING = TV_NATIVE_BUTTON_PADDING_H

/** 一排按钮之间 (同原生弹窗的按钮组) */
internal val TV_SUBSCRIBE_ACTIONS_GAP = TV_NATIVE_BUTTON_GAP


/** 订阅弹窗里次要的字 (说明、一行底下的小字): 内容色压到这么淡 (同原生弹窗内容) */
internal const val TV_SUBSCRIBE_MUTED_ALPHA = TV_NATIVE_DIALOG_MUTED_ALPHA

/** 次要的字的颜色 (见 [TV_SUBSCRIBE_MUTED_ALPHA]) */
@Composable
@ReadOnlyComposable
internal fun tvSubscribeMutedColor(): Color = LocalContentColor.current.copy(alpha = TV_SUBSCRIBE_MUTED_ALPHA)

/** 订阅弹窗两档宽之窄: 确认、汇总、提醒、居中提示 (一句说明 + 一项一行 + 一排按钮) */
internal val TV_SUBSCRIBE_DIALOG_NARROW = 720.dp

/** 订阅弹窗两档宽之宽: 一行好几颗胶囊或两三列的 (订阅弹窗、版本偏好、批量勾选、选集、版本列表) */
internal val TV_SUBSCRIBE_DIALOG_WIDE = 900.dp

/** 订阅弹窗里内容的内边距 (面板自己的内边距之外, 同原生选项框): 左右 24 (比标题缩进一截), 上下 12 */
internal val TV_SUBSCRIBE_DIALOG_PADDING = PaddingValues(horizontal = TV_NATIVE_DIALOG_PADDING_H, vertical = TV_NATIVE_DIALOG_PADDING_V)

@Composable
internal fun rememberTvSubscribeKindLabels(): Map<SourceCategory, String> {
    val texts = rememberTvSubscribeTexts()
    return remember(texts) { SourceCategory.entries.associateWith { texts.kind(it) } }
}

/**
 * 每一类有几个, 照偏好的类别先后 (偏好里没有的排最后): 版本列表顶上的类别筛选用. [searched] 里的类 (查了的) 一个都没有也列, 记 0 ——
 * 筛选胶囊照查了哪几类出, 不因为一类没查到 (或查不成) 就收掉.
 */
internal fun tvSubscribeKindCounts(
    versions: List<TvSubscribeVersion>,
    prefKinds: List<SourceCategory>?,
    searched: Collection<SourceCategory> = emptyList(),
): List<Pair<SourceCategory, Int>> {
    val counts = versions.groupingBy { it.kind }.eachCount()
    val order = prefKinds ?: SourceCategory.entries
    return (searched.associateWith { 0 } + counts).toList()
        .sortedBy { (kind, _) -> order.indexOf(kind).let { if (it < 0) Int.MAX_VALUE else it } }
}

/**
 * 版本列表里哪几类要说明「查不成」: 列完的那一回这一类一个版本都没列到 ([listed] 里没有), 又有源查不成 (报错、冷却中, 见
 * [TvSubscribeVersions.failedOf]) —— 没有这一类的版本是查不成, 不是没有. 每类给 (类别, 查了几个源, 几个查不成), 照偏好的类别先后 ([prefKinds],
 * 不限时照三类的固定先后). 还没列完过时为空 (头一回列, 数还在变); 重列时照存着的那一回写.
 */
internal fun tvSubscribeUnreachableKinds(
    versions: TvSubscribeVersions,
    listed: List<TvSubscribeVersion>,
    prefKinds: List<SourceCategory>?,
): List<Triple<SourceCategory, Int, Int>> {
    if (versions.listedAtMillis <= 0) return emptyList()
    val present = listed.mapTo(HashSet()) { it.kind }
    val order = prefKinds ?: SourceCategory.entries
    return SourceCategory.entries
        .map { kind -> Triple(kind, versions.totalOf(kind), versions.failedOf(kind)) }
        .filter { (kind, _, failed) -> failed > 0 && kind !in present }
        .sortedBy { (kind) -> order.indexOf(kind).let { if (it < 0) Int.MAX_VALUE else it } }
}

/** 改了偏好过这么久没再改才存 */
internal const val TV_SUBSCRIBE_RULE_SAVE_DELAY = 500L

/** 胶囊的圆角 (同原生弹窗内容的胶囊) */
internal val TV_SUBSCRIBE_CHIP_RADIUS = TV_NATIVE_CHIP_RADIUS

private val TV_SUBSCRIBE_CHIP_PADDING = TV_NATIVE_CHIP_PADDING

/** 带勾 / 先后时左边距收窄, 让勾贴近胶囊左缘 (同应用里别的胶囊) */
private val TV_SUBSCRIBE_CHIP_MARKED_START = TV_NATIVE_CHIP_MARKED_START
private val TV_SUBSCRIBE_CHIP_CHECK_SIZE = TV_NATIVE_CHIP_MARK_SIZE

/** 点开 / 当场做的胶囊的描边多深 */
private const val TV_SUBSCRIBE_CHIP_OUTLINE_ALPHA = TV_NATIVE_CHIP_OUTLINE_ALPHA
