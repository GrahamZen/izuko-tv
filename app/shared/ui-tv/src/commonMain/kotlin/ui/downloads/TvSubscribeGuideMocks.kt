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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.ui.foundation.theme.LocalAniSurfacePalette
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.cache_episode_download_failed
import me.him188.ani.app.ui.lang.cache_episode_downloading
import me.him188.ani.app.ui.lang.main_screen_page_subscriptions
import me.him188.ani.app.ui.lang.playback_history_episode_label
import me.him188.ani.app.ui.lang.settings_subscribe_mode_auto_desc
import me.him188.ani.app.ui.lang.tv_notice_banner_hint_quick
import me.him188.ani.app.ui.lang.tv_notice_banner_hint_quick_touch
import me.him188.ani.app.ui.lang.tv_notice_pending_collections_count
import me.him188.ani.app.ui.lang.tv_notice_subscribe_new_episode
import me.him188.ani.app.ui.lang.tv_notice_subscribe_new_episode_aired_title
import me.him188.ani.app.ui.lang.tv_notice_subscribe_review
import me.him188.ani.app.ui.lang.tv_notice_subscribe_review_each
import me.him188.ani.app.ui.lang.tv_notice_subscribe_review_seen_all
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_outside
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_downloads_after
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_playable_after
import me.him188.ani.app.ui.lang.tv_subscribe_action_play
import me.him188.ani.app.ui.lang.tv_subscribe_ago_now
import me.him188.ani.app.ui.lang.tv_subscribe_aired_all
import me.him188.ani.app.ui.lang.tv_subscribe_cancel
import me.him188.ani.app.ui.lang.tv_subscribe_card_airing
import me.him188.ani.app.ui.lang.tv_subscribe_card_waiting
import me.him188.ani.app.ui.lang.tv_subscribe_change
import me.him188.ani.app.ui.lang.tv_subscribe_confirm_title
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_sentence_new_works_on
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_series_hint
import me.him188.ani.app.ui.lang.tv_subscribe_dl_button
import me.him188.ani.app.ui.lang.tv_subscribe_guide_notice_tab
import me.him188.ani.app.ui.lang.tv_subscribe_guide_sample_apothecary
import me.him188.ani.app.ui.lang.tv_subscribe_guide_sample_frieren
import me.him188.ani.app.ui.lang.tv_subscribe_guide_sample_rezero
import me.him188.ani.app.ui.lang.tv_subscribe_guide_sample_rezero_series
import me.him188.ani.app.ui.lang.tv_subscribe_guide_sample_spy
import me.him188.ani.app.ui.lang.tv_subscribe_guide_sample_version_apothecary
import me.him188.ani.app.ui.lang.tv_subscribe_guide_sample_version_frieren
import me.him188.ani.app.ui.lang.tv_subscribe_guide_sample_version_rezero
import me.him188.ani.app.ui.lang.tv_subscribe_headline_airing_open
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_caption
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_check
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_row
import me.him188.ani.app.ui.lang.tv_subscribe_play
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_tab_download
import me.him188.ani.app.ui.lang.tv_subscribe_remind_choose_episode
import me.him188.ani.app.ui.lang.tv_subscribe_remind_late
import me.him188.ani.app.ui.lang.tv_subscribe_review_dialog_save
import me.him188.ani.app.ui.lang.tv_subscribe_review_dialog_version_row
import me.him188.ani.app.ui.lang.tv_subscribe_review_note
import me.him188.ani.app.ui.lang.tv_subscribe_series_row
import me.him188.ani.app.ui.lang.tv_subscribe_stage_done
import me.him188.ani.app.ui.lang.tv_subscribe_stage_late
import me.him188.ani.app.ui.lang.tv_subscribe_stage_waiting
import me.him188.ani.app.ui.lang.tv_subscribe_subscribe
import me.him188.ani.app.ui.lang.tv_subscribe_tab_airing
import me.him188.ani.app.ui.lang.tv_subscribe_tab_finished
import me.him188.ani.app.ui.lang.tv_subscribe_tab_new_works
import me.him188.ani.app.ui.lang.tv_subscribe_tab_upcoming
import me.him188.ani.app.ui.lang.tv_subscribe_toast_aired
import me.him188.ani.app.ui.lang.tv_subscribe_toast_subscribed_named
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_delete_check
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_note_keep
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_series_new_works_check
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_stops
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_title
import me.him188.ani.app.ui.lang.tv_subscribe_versions_subscribed_tag
import me.him188.ani.app.ui.lang.tv_subscribe_watched
import me.him188.ani.app.ui.settings.tv.subscribeBindingLabel
import me.him188.ani.app.ui.settings.tv.subscribeDownloadModeLabel
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/*
 * 订阅引导各步左边的示意图 (产品设计 §15「引导」): 照真界面画的小样, 470×264 (设计稿的 px = 这里的 dp, 整页按屏幕缩放, 见 TvSubscribeOnboarding.kt).
 * 作品、字幕组是写死的例子 (tv_subscribe_guide_sample_*), 界面上的字用真界面那几条文案. 标号 ①②③ ([TvGuideCallout]) 挂在它说的那个东西旁边,
 * 同一页的提示与右边说明里写同样的标号.
 */

/** 示意图的配色: 照主题取, 深浅色各自看得清 */
@Immutable
internal class TvGuideMockColors(
    /** 弹窗后面压暗的屏幕 */
    val frame: Color,
    val panel: Color,
    val chip: Color,
    val chipSelected: Color,
    val onChipSelected: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val divider: Color,
    /** 订阅页、空着的占位块 */
    val page: Color,
    val placeholder: Color,
    /** 提醒里黄底的那一句 */
    val warn: Color,
    val posterA: Color,
    val posterB: Color,
)

@Composable
internal fun rememberTvGuideMockColors(): TvGuideMockColors {
    val scheme = MaterialTheme.colorScheme
    return TvGuideMockColors(
        frame = lerp(scheme.surface, scheme.onSurface, 0.34f),
        panel = scheme.surfaceContainerHigh,
        chip = scheme.surfaceContainerHighest,
        chipSelected = scheme.secondaryContainer,
        onChipSelected = scheme.onSecondaryContainer,
        text = scheme.onSurface,
        muted = scheme.onSurfaceVariant,
        accent = scheme.primary,
        onAccent = scheme.onPrimary,
        divider = scheme.outlineVariant,
        page = scheme.surfaceContainer,
        placeholder = lerp(scheme.surface, scheme.onSurface, 0.46f),
        warn = scheme.tertiaryContainer,
        posterA = scheme.primaryContainer,
        posterB = scheme.tertiaryContainer,
    )
}

/** 标号的底色 (深浅色一样, 跟主题色不撞) */
internal val TV_GUIDE_CALLOUT_COLOR = Color(0xFFD9480F)

/** 示意图上的一个标号: 橙底白字的小圆, 外面一圈底色 */
@Composable
internal fun TvGuideCallout(number: Int, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(20.dp)
            .background(MaterialTheme.colorScheme.surface, CircleShape)
            .padding(2.dp)
            .background(TV_GUIDE_CALLOUT_COLOR, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(number.toString(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, lineHeight = 11.sp)
    }
}

/** [content] 旁边挂标号 [number]: 摆在 [alignment] 那一边, 再挪 [dx] / [dy] (可以出到 [content] 外面) */
@Composable
private fun Callout(number: Int, alignment: Alignment, dx: Dp = 0.dp, dy: Dp = 0.dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier) {
        content()
        TvGuideCallout(number, Modifier.align(alignment).offset(dx, dy))
    }
}

/**
 * 放示意图的地方: 示意图照 470×264 排, 整张按给的宽高等比缩放 (字与间距一起缩, 换一份 [LocalDensity]), 靠左上.
 * 字号不跟系统的字体缩放 (小样照真界面的比例画).
 */
@Composable
internal fun TvGuideMockStage(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.TopStart) {
        val scale = minOf(maxWidth / TV_GUIDE_MOCK_WIDTH, maxHeight / TV_GUIDE_MOCK_HEIGHT)
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density * scale, 1f)) { content() }
    }
}

/** 示意图的框: 470×264 圆角, 底色 [color] */
@Composable
private fun MockFrame(color: Color, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.size(TV_GUIDE_MOCK_WIDTH, TV_GUIDE_MOCK_HEIGHT).clip(RoundedCornerShape(12.dp)).background(color), content = content)
}

/** 示意图里的一段字: 一行, 放不下截尾 */
@Composable
private fun MockText(
    text: String,
    size: TextUnit,
    color: Color,
    modifier: Modifier = Modifier,
    bold: Boolean = false,
    maxLines: Int = 1,
    align: TextAlign? = null,
) {
    Text(
        text, modifier, color = color, fontSize = size, lineHeight = size * 1.35f, fontWeight = if (bold) FontWeight.Bold else null,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis, textAlign = align,
    )
}

/** 示意图里的一颗胶囊: 底色 [background] (null = 描边), 字 [size] */
@Composable
private fun MockPill(
    text: String,
    background: Color?,
    textColor: Color,
    size: TextUnit,
    modifier: Modifier = Modifier,
    horizontal: Dp = 10.dp,
    vertical: Dp = 3.dp,
    border: Color? = null,
    ring: Color? = null,
) {
    val shape = RoundedCornerShape(50)
    var m = modifier
    if (ring != null) m = m.border(2.5.dp, ring, shape).padding(2.5.dp)
    if (background != null) m = m.background(background, shape)
    if (border != null) m = m.border(1.dp, border, shape)
    Box(m.padding(horizontal = horizontal, vertical = vertical)) {
        MockText(text, size, textColor)
    }
}

@Composable
private fun MockDivider(colors: TvGuideMockColors, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(colors.divider))
}

/** 弹窗在示意图里的那块: [left] / [top] 处, 宽 [width] */
@Composable
private fun MockDialog(
    colors: TvGuideMockColors,
    left: Dp,
    top: Dp,
    width: Dp,
    gap: Dp,
    padding: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier.offset(left, top).width(width).background(colors.panel, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = padding),
        verticalArrangement = Arrangement.spacedBy(gap),
        content = content,
    )
}

/** 一行: 左边定宽的字 [label], 右边 [content] */
@Composable
private fun MockLabeledRow(label: String, labelWidth: Dp, colors: TvGuideMockColors, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        MockText(label, 10.sp, colors.muted, Modifier.width(labelWidth))
        Spacer(Modifier.width(10.dp))
        content()
    }
}

/** 例子里那几部作品的名字与版本 */
@Immutable
private class TvGuideSamples(
    val rezero: String,
    val apothecary: String,
    val frieren: String,
    val spy: String,
    val rezeroVersion: String,
    val apothecaryVersion: String,
    val frierenVersion: String,
)

@Composable
private fun rememberTvGuideSamples(): TvGuideSamples = TvGuideSamples(
    rezero = stringResource(Lang.tv_subscribe_guide_sample_rezero),
    apothecary = stringResource(Lang.tv_subscribe_guide_sample_apothecary),
    frieren = stringResource(Lang.tv_subscribe_guide_sample_frieren),
    spy = stringResource(Lang.tv_subscribe_guide_sample_spy),
    rezeroVersion = stringResource(Lang.tv_subscribe_guide_sample_version_rezero),
    apothecaryVersion = stringResource(Lang.tv_subscribe_guide_sample_version_apothecary),
    frierenVersion = stringResource(Lang.tv_subscribe_guide_sample_version_frieren),
)

/** 「自动 · BT · 版本名」(订阅版本那一行的写法) */
@Composable
private fun sampleVersionLine(kind: SourceCategory, version: String): String =
    listOf(stringResource(tvSubscribeVersionModeLabel(VersionMode.AUTO)), rememberTvSubscribeKindLabels()[kind].orEmpty(), version).joinToString(" · ")

/** 第 2 步: 订阅弹窗. ① 同系列作品, ② 新作通知, ③「订阅」(焦点在它上面) */
@Composable
internal fun TvGuideSubscribeDialogMock(reviewNote: StringResource = Lang.tv_subscribe_review_note) {
    val colors = rememberTvGuideMockColors()
    val samples = rememberTvGuideSamples()
    MockFrame(colors.frame) {
        Box(Modifier.offset(14.dp, 14.dp).size(150.dp, 10.dp).background(colors.placeholder, RoundedCornerShape(5.dp)))
        Row(Modifier.offset(14.dp, 232.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(4) { Box(Modifier.size(52.dp, 24.dp).background(colors.placeholder, RoundedCornerShape(6.dp))) }
        }
        MockDialog(colors, 30.dp, 34.dp, 410.dp, gap = 6.dp) {
            Column {
                MockText(stringResource(Lang.tv_subscribe_confirm_title, samples.rezero), 14.sp, colors.text, bold = true)
                MockText(stringResource(Lang.tv_subscribe_headline_airing_open, 6), 9.5.sp, colors.muted)
            }
            Callout(1, Alignment.CenterEnd, dx = 26.dp) {
                MockLabeledRow(stringResource(Lang.tv_subscribe_series_row), 62.dp, colors) {
                    val works = stringResource(Lang.tv_subscribe_guide_sample_rezero_series).split('|')
                    Box(Modifier.width(306.dp).clip(RoundedCornerShape(6.dp))) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            for (work in works) {
                                Box(Modifier.background(colors.chip, RoundedCornerShape(6.dp)).padding(horizontal = 9.dp, vertical = 3.dp)) {
                                    Text(work, color = colors.text, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                        // 放不下的那头渐隐
                        Box(
                            Modifier.align(Alignment.CenterEnd).width(36.dp).height(20.dp)
                                .background(Brush.horizontalGradient(listOf(colors.panel.copy(alpha = 0f), colors.panel))),
                        )
                    }
                }
            }
            MockText(stringResource(Lang.tv_subscribe_dialog_series_hint), 8.5.sp, colors.muted, Modifier.padding(start = 72.dp))
            MockLabeledRow(stringResource(Lang.tv_subscribe_new_works_row), 62.dp, colors) {
                Callout(2, Alignment.CenterEnd, dx = 26.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(11.dp).background(colors.accent, RoundedCornerShape(2.dp)))
                        Spacer(Modifier.width(5.dp))
                        MockText(stringResource(Lang.tv_subscribe_new_works_check), 10.sp, colors.text)
                    }
                }
            }
            MockText(stringResource(Lang.tv_subscribe_new_works_caption), 8.5.sp, colors.muted, Modifier.padding(start = 72.dp))
            MockDivider(colors)
            Row(verticalAlignment = Alignment.CenterVertically) {
                MockText(
                    stringResource(Lang.tv_subscribe_dialog_sentence_new_works_on) + stringResource(reviewNote),
                    8.5.sp, colors.muted, Modifier.weight(1f), maxLines = 2,
                )
                Spacer(Modifier.width(10.dp))
                Callout(3, Alignment.CenterEnd, dx = 18.dp) {
                    MockPill(
                        stringResource(Lang.tv_subscribe_subscribe), colors.accent, colors.onAccent, 11.sp,
                        horizontal = 16.dp, vertical = 5.dp, ring = colors.text,
                    )
                }
            }
        }
    }
}

/** 通知中心那一块: 左边通知列表 ([items], 第一条选中), 中间一条竖线, 右边 [detail] */
@Composable
private fun MockNoticeCenter(
    colors: TvGuideMockColors,
    items: List<Pair<String, String>>,
    listWidth: Dp,
    itemCallout: Int? = null,
    detail: @Composable ColumnScope.() -> Unit,
) {
    MockFrame(colors.frame) {
        Row(
            Modifier.padding(14.dp).fillMaxSize().background(colors.panel, RoundedCornerShape(12.dp)).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.width(listWidth), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MockPill(stringResource(Lang.tv_subscribe_guide_notice_tab), colors.muted, colors.panel, 9.sp, horizontal = 8.dp, vertical = 2.dp)
                items.forEachIndexed { index, (title, subtitle) ->
                    val selected = index == 0
                    val item = @Composable {
                        Column(
                            Modifier.fillMaxWidth().background(if (selected) colors.accent else colors.chip, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                        ) {
                            MockText(title, 10.sp, if (selected) colors.onAccent else colors.text, bold = true)
                            MockText(subtitle, 8.5.sp, if (selected) colors.onAccent.copy(alpha = 0.8f) else colors.muted)
                        }
                    }
                    if (index == 1 && itemCallout != null) Callout(itemCallout, Alignment.CenterEnd, dx = 10.dp) { item() } else item()
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(colors.divider))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp), content = detail)
        }
    }
}

/** 「订阅 · 刚刚」 */
@Composable
private fun noticeSourceLine(): String = stringResource(Lang.main_screen_page_subscriptions) + " · " + stringResource(Lang.tv_subscribe_ago_now)

/** 第 3 步 (只在线播放): 通知里的「N 部作品已有版本」. ① 版本那一行, ②「全部标为已读」, ③「逐部查看」 */
@Composable
internal fun TvGuideVersionsNoticeMock() {
    val colors = rememberTvGuideMockColors()
    val samples = rememberTvGuideSamples()
    val off = stringResource(subscribeDownloadModeLabel(DownloadMode.OFF))
    val title = stringResource(Lang.tv_notice_subscribe_review, 3)
    MockNoticeCenter(
        colors,
        listOf(title to samples.rezero, stringResource(Lang.tv_notice_subscribe_new_episode, "49") to samples.spy),
        listWidth = 160.dp,
    ) {
        MockText(noticeSourceLine(), 9.sp, colors.muted)
        MockText(title, 14.sp, colors.text, bold = true)
        val works = listOf(
            samples.rezero to sampleVersionLine(SourceCategory.BT, samples.rezeroVersion),
            samples.apothecary to sampleVersionLine(SourceCategory.BT, samples.apothecaryVersion),
            samples.frieren to sampleVersionLine(SourceCategory.WEB, samples.frierenVersion),
        )
        works.forEachIndexed { index, (name, version) ->
            val work = @Composable {
                Column(Modifier.fillMaxWidth().padding(end = 18.dp)) {
                    MockText(name, 10.sp, colors.text, bold = true)
                    MockText("$version · $off", 8.5.sp, colors.muted)
                }
            }
            if (index == 0) Callout(1, Alignment.CenterEnd, dx = 4.dp) { work() } else work()
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Callout(3, Alignment.TopEnd, dx = 6.dp, dy = (-14).dp) {
                MockPill(stringResource(Lang.tv_notice_subscribe_review_each), colors.chip, colors.text, 9.5.sp, vertical = 4.dp)
            }
            Callout(2, Alignment.TopEnd, dx = 6.dp, dy = (-14).dp) {
                MockPill(stringResource(Lang.tv_notice_subscribe_review_seen_all), colors.chip, colors.text, 9.5.sp, vertical = 4.dp)
            }
        }
    }
}

/** 第 3 步 (需要自动下载): 逐部查看的一部. ① 版本, ② 选集, ③「保存」 */
@Composable
internal fun TvGuideReviewMock() {
    val colors = rememberTvGuideMockColors()
    val samples = rememberTvGuideSamples()
    MockFrame(colors.frame) {
        MockDialog(colors, 30.dp, 22.dp, 410.dp, gap = 8.dp) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    MockText(samples.rezero, 13.sp, colors.text, bold = true)
                    MockText(stringResource(Lang.tv_subscribe_headline_airing_open, 6), 9.5.sp, colors.muted)
                }
                Spacer(Modifier.width(8.dp))
                MockPill(stringResource(Lang.tv_notice_pending_collections_count, 3) + " ›", null, colors.text, 9.5.sp, horizontal = 9.dp, vertical = 2.dp, border = colors.divider)
            }
            MockLabeledRow(stringResource(Lang.tv_subscribe_review_dialog_version_row), 40.dp, colors) {
                Callout(1, Alignment.CenterEnd, dx = 24.dp) {
                    MockPill(sampleVersionLine(SourceCategory.BT, samples.rezeroVersion) + " ›", null, colors.text, 10.sp, border = colors.divider)
                }
            }
            MockLabeledRow(stringResource(Lang.tv_subscribe_prefs_tab_download), 40.dp, colors) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MockPill(stringResource(subscribeDownloadModeLabel(DownloadMode.OFF)), colors.chip, colors.text, 10.sp)
                    MockPill("✓ " + stringResource(subscribeDownloadModeLabel(DownloadMode.AUTO)), colors.chipSelected, colors.onChipSelected, 10.sp)
                }
            }
            Row(Modifier.padding(start = 50.dp)) {
                Callout(2, Alignment.CenterEnd, dx = 24.dp) {
                    MockPill(stringResource(Lang.tv_subscribe_aired_all, 5) + " ›", colors.chip, colors.text, 10.sp)
                }
            }
            MockText(stringResource(Lang.settings_subscribe_mode_auto_desc), 8.5.sp, colors.muted, Modifier.padding(start = 50.dp))
            MockDivider(colors)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                    Box(Modifier.size(16.dp, 4.dp).background(colors.text, RoundedCornerShape(2.dp)))
                    repeat(2) { Box(Modifier.size(4.dp).background(colors.muted, CircleShape)) }
                }
                MockPill(stringResource(Lang.tv_subscribe_unsubscribe), colors.chip, colors.text, 10.sp, horizontal = 12.dp, vertical = 4.dp)
                Spacer(Modifier.width(8.dp))
                Callout(3, Alignment.CenterEnd, dx = 22.dp) {
                    MockPill(stringResource(Lang.tv_subscribe_review_dialog_save), colors.accent, colors.onAccent, 10.sp, horizontal = 14.dp, vertical = 4.dp)
                }
            }
        }
    }
}

/**
 * 新集横幅, 照真横幅画 (通知中心的 TvNoticeBanner): 底色同首页没聚焦的按钮 ([dark] 那档; null = 照主题), 左边方形封面 [thumb];
 * 第一行作品名 [title], 第二行这一集怎样了 (「第 N 集已更新」, [aired] 时「第 N 集已播出」) 后面接淡一档的按键提示, 放不下时截的是按键提示.
 * 宽跟着字走, 至多 [maxWidth].
 */
@Composable
private fun MockBanner(
    episode: String,
    title: String,
    thumb: Color,
    maxWidth: Dp,
    modifier: Modifier = Modifier,
    dark: Boolean? = null,
    aired: Boolean = false,
) {
    val isDark = dark ?: (MaterialTheme.colorScheme.surface.luminance() < 0.5f)
    val text = if (isDark) Color.White else MaterialTheme.colorScheme.onSurface
    val muted = if (isDark) TV_GUIDE_MOCK_BANNER_SECONDARY_DARK else MaterialTheme.colorScheme.onSurfaceVariant
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier.widthIn(max = maxWidth).shadow(5.dp, shape, clip = false).background(LocalAniSurfacePalette.current.tones(isDark).let { if (isDark) it.platter else it.raised }, shape)
            .padding(7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.size(26.dp).background(thumb, RoundedCornerShape(5.dp)))
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            MockText(title, 10.sp, text, bold = true)
            val event = stringResource(if (aired) Lang.tv_notice_subscribe_new_episode_aired_title else Lang.tv_notice_subscribe_new_episode, episode)
            val hint = if (LocalTvTouchInputEnabled.current) Lang.tv_notice_banner_hint_quick_touch else Lang.tv_notice_banner_hint_quick
            Row {
                MockText(event, 8.sp, text)
                MockText(" · " + stringResource(hint, stringResource(Lang.tv_subscribe_action_play)), 8.sp, muted, Modifier.weight(1f, fill = false))
            }
        }
    }
}

/** 深色横幅上第二行的灰 (同真横幅) */
private val TV_GUIDE_MOCK_BANNER_SECONDARY_DARK = Color(0xFFB9B9BD)

/** 侧边栏上带红底数字的一格 (订阅、通知) */
@Composable
private fun MockRailCount(colors: TvGuideMockColors, count: String) {
    Box(Modifier.size(14.dp).background(colors.text, RoundedCornerShape(3.dp))) {
        Box(
            Modifier.offset(8.dp, (-7).dp).size(13.dp).background(MaterialTheme.colorScheme.error, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(count, color = MaterialTheme.colorScheme.onError, fontSize = 8.sp, lineHeight = 8.sp)
        }
    }
}

/** 第 4 步 (只在线播放): 订阅页与新集横幅. ① 海报下的更新进度, ② 横幅, ③ 侧边栏的数字 */
@Composable
internal fun TvGuideSubscriptionsPageMock(aired: Boolean = false) {
    val colors = rememberTvGuideMockColors()
    val samples = rememberTvGuideSamples()
    MockFrame(colors.page) {
        Row(Modifier.offset(44.dp, 12.dp).background(colors.chip, RoundedCornerShape(50)).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            MockPill(stringResource(Lang.tv_subscribe_tab_airing) + " 2", colors.muted, colors.panel, 9.5.sp)
            MockPill(stringResource(Lang.tv_subscribe_tab_upcoming) + " 1", null, colors.text, 9.5.sp)
            MockPill(stringResource(Lang.tv_subscribe_tab_finished) + " 2", null, colors.text, 9.5.sp)
            MockPill(stringResource(Lang.tv_subscribe_tab_new_works) + " 1", null, colors.text, 9.5.sp)
        }
        Row(Modifier.offset(44.dp, 48.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.width(96.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.size(96.dp, 134.dp).border(2.dp, colors.text, RoundedCornerShape(8.dp)).padding(2.dp).background(colors.posterA, RoundedCornerShape(6.dp))) {
                    Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(16.dp).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
                        Text("1", color = Color(0xFF111111), fontSize = 9.sp, lineHeight = 9.sp)
                    }
                }
                MockText(samples.rezero, 10.sp, colors.text, bold = true)
                Callout(1, Alignment.CenterEnd, dx = 22.dp) {
                    MockText(stringResource(Lang.tv_subscribe_card_airing, "84"), 9.sp, colors.muted, Modifier.widthIn(max = 96.dp))
                }
            }
            Column(Modifier.width(96.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.size(96.dp, 134.dp).background(colors.posterB, RoundedCornerShape(8.dp)))
                MockText(samples.apothecary, 10.sp, colors.text, bold = true)
                MockText(stringResource(Lang.tv_subscribe_card_waiting, "59"), 9.sp, colors.muted)
            }
        }
        // 侧边栏: 第四格是「订阅」, 带红底数字 (画在海报后面: 标号 ③ 伸到海报上不被盖住)
        Column(Modifier.offset(10.dp, 40.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(3) { Box(Modifier.size(14.dp).background(colors.placeholder, CircleShape)) }
            Callout(3, Alignment.CenterEnd, dx = 26.dp) { MockRailCount(colors, "1") }
            Box(Modifier.size(14.dp).background(colors.placeholder, CircleShape))
        }
        Callout(2, Alignment.CenterStart, dx = (-14).dp, modifier = Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 12.dp)) {
            MockBanner("84", samples.rezero, thumb = colors.posterB, maxWidth = 230.dp, aired = aired)
        }
    }
}

/** 第 4 步 (需要自动下载): 订阅详情与新集横幅 (订阅详情是深色页, 两种主题都照它画). ① 横幅, ② 各集进度, ③「下载管理」 */
@Composable
internal fun TvGuideSubscriptionDetailsMock() {
    val samples = rememberTvGuideSamples()
    val text = Color(0xFFEEF0F2)
    val muted = Color(0xFFB3B9C0)
    val button = Color(0xFF444B53)
    val row = Color(0xFF383E45)
    val done = Color(0xFF9FD3A8)
    MockFrame(Color(0xFF2B3036)) {
        Column(Modifier.offset(18.dp, 16.dp).width(270.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MockText(samples.rezero, 13.sp, text, bold = true)
            MockText(
                listOf(rememberTvSubscribeKindLabels()[SourceCategory.BT].orEmpty(), samples.rezeroVersion, stringResource(subscribeDownloadModeLabel(DownloadMode.AUTO)))
                    .joinToString(" · "),
                9.5.sp, muted,
            )
        }
        Row(Modifier.offset(18.dp, 58.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MockPill("▶ " + stringResource(Lang.tv_subscribe_play, "83"), text, Color(0xFF1C2026), 9.5.sp)
            MockPill(stringResource(Lang.tv_subscribe_versions_subscribed_tag), button, text, 9.5.sp)
            Callout(3, Alignment.CenterEnd, dx = 24.dp) {
                MockPill(stringResource(Lang.tv_subscribe_dl_button), button, text, 9.5.sp)
            }
        }
        Callout(2, Alignment.CenterEnd, dx = 26.dp, modifier = Modifier.offset(18.dp, 92.dp)) {
            Column(Modifier.width(300.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val episodes = listOf(
                    "82" to (stringResource(Lang.tv_subscribe_stage_done) + " · " + stringResource(Lang.tv_subscribe_watched) to done),
                    "83" to (stringResource(Lang.tv_subscribe_stage_done) to done),
                    "84" to (stringResource(Lang.cache_episode_downloading) + " 72%" to Color(0xFFC7CDD3)),
                    "85" to (stringResource(Lang.tv_subscribe_stage_waiting) to Color(0xFF8F969E)),
                )
                for ((episode, state) in episodes) {
                    Row(Modifier.fillMaxWidth().background(row, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 5.dp)) {
                        MockText(stringResource(Lang.playback_history_episode_label, episode), 10.sp, Color(0xFFDFE3E7), Modifier.weight(1f))
                        MockText(state.first, 10.sp, state.second)
                    }
                }
            }
        }
        Callout(1, Alignment.TopStart, dx = (-10).dp, dy = (-6).dp, modifier = Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 14.dp)) {
            MockBanner("83", samples.rezero, thumb = Color(0xFF5C6670), maxWidth = 170.dp, dark = true)
        }
    }
}

/**
 * 第 5 步: 通知里的更新延迟提醒. 只在线播放: ① 提醒的说明, ② 只为这一集换资源, ③ 换整部的版本;
 * 需要自动下载 ([download]): ① 不符合偏好的说明 (断更只通知的 [waitsForVersion] 写等当前版本更新后自动下载), ② 手动为这一集选资源, ③ 下载失败的那一条.
 */
@Composable
internal fun TvGuideLateNoticeMock(download: Boolean, waitsForVersion: Boolean) {
    val colors = rememberTvGuideMockColors()
    val samples = rememberTvGuideSamples()
    val episode = if (download) "85" else "84"
    val title = stringResource(Lang.tv_subscribe_remind_late, episode)
    val second = if (download) {
        stringResource(Lang.cache_episode_download_failed) + " · " + stringResource(Lang.playback_history_episode_label, "57") to samples.apothecary
    } else {
        stringResource(Lang.tv_notice_subscribe_new_episode, "49") to samples.spy
    }
    MockNoticeCenter(colors, listOf(title to samples.rezero, second), listWidth = 150.dp, itemCallout = 3.takeIf { download }) {
        MockText(noticeSourceLine(), 9.sp, colors.muted)
        MockText(title, 13.sp, colors.text, bold = true)
        MockText(samples.rezero, 9.sp, colors.muted)
        MockText(stringResource(Lang.playback_history_episode_label, episode), 10.5.sp, colors.text, Modifier.padding(top = 2.dp), bold = true)
        MockText(stringResource(Lang.tv_subscribe_stage_late), 9.sp, colors.text)
        if (!waitsForVersion) {
            Callout(1, Alignment.CenterEnd, dx = 4.dp) {
                MockText(
                    stringResource(Lang.tv_notice_subscribe_stuck_outside, episode), 9.sp, colors.text,
                    Modifier.padding(end = 22.dp).background(colors.warn, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                    maxLines = 2,
                )
            }
        } else {
            Callout(1, Alignment.CenterEnd, dx = 4.dp) {
                val after = if (download) Lang.tv_notice_subscribe_stuck_downloads_after else Lang.tv_notice_subscribe_stuck_playable_after
                MockText(stringResource(after), 9.sp, colors.text, Modifier.fillMaxWidth().padding(end = 22.dp))
            }
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Callout(2, Alignment.TopEnd, dx = 6.dp, dy = (-14).dp) {
                MockPill(stringResource(Lang.tv_subscribe_remind_choose_episode, episode), colors.chip, colors.text, 9.5.sp, vertical = 4.dp)
            }
            val change = @Composable { MockPill(stringResource(Lang.tv_subscribe_change), colors.chip, colors.text, 9.5.sp, vertical = 4.dp) }
            if (download) change() else Callout(3, Alignment.TopEnd, dx = 6.dp, dy = (-14).dp) { change() }
        }
    }
}

/** 第 6 步: 取消订阅的确认. ① 同系列一起取消, ② 一并删除已下载的, ③「取消订阅」(焦点在它上面) */
@Composable
internal fun TvGuideUnsubscribeMock() {
    val colors = rememberTvGuideMockColors()
    val samples = rememberTvGuideSamples()
    MockFrame(colors.frame) {
        MockDialog(colors, 30.dp, 24.dp, 410.dp, gap = 7.dp, padding = 14.dp) {
            MockText(stringResource(Lang.tv_subscribe_unsubscribe_title, samples.rezero), 13.sp, colors.text, bold = true, maxLines = 2)
            MockText(stringResource(Lang.tv_subscribe_unsubscribe_stops, 1), 9.5.sp, colors.muted)
            val checks = listOf(
                stringResource(Lang.tv_subscribe_unsubscribe_series_new_works_check, 1),
                pluralStringResource(Res.plurals.tv_subscribe_unsubscribe_delete_check, 5, 5, "1.2 GB"),
            )
            checks.forEachIndexed { index, label ->
                Callout(index + 1, Alignment.CenterEnd, dx = 24.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).border(1.5.dp, colors.muted, RoundedCornerShape(3.dp)))
                        Spacer(Modifier.width(7.dp))
                        MockText(label, 10.sp, colors.text)
                    }
                }
            }
            MockText(stringResource(Lang.tv_subscribe_unsubscribe_note_keep), 9.sp, colors.muted)
            MockDivider(colors, Modifier.padding(top = 2.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                MockPill(stringResource(Lang.tv_subscribe_cancel), colors.chip, colors.text, 11.sp, horizontal = 16.dp, vertical = 5.dp)
                Callout(3, Alignment.CenterEnd, dx = 18.dp) {
                    MockPill(stringResource(Lang.tv_subscribe_unsubscribe), colors.accent, colors.onAccent, 11.sp, horizontal = 16.dp, vertical = 5.dp, ring = colors.text)
                }
            }
        }
    }
}

/** 播出提醒第 2 步: 海报墙上长按开的收藏菜单与订上后的提示. ① 菜单里的「订阅」(焦点在它上面), ② 提示 */
@Composable
internal fun TvGuideAiredSubscribeMock() {
    val colors = rememberTvGuideMockColors()
    val samples = rememberTvGuideSamples()
    MockFrame(colors.frame) {
        Box(Modifier.offset(14.dp, 14.dp).size(150.dp, 10.dp).background(colors.placeholder, RoundedCornerShape(5.dp)))
        Row(Modifier.offset(14.dp, 40.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(5) { index ->
                val poster = Modifier.size(74.dp, 106.dp)
                if (index == 1) {
                    Box(poster.border(2.dp, colors.text, RoundedCornerShape(8.dp)).padding(2.dp).background(colors.posterA, RoundedCornerShape(6.dp)))
                } else {
                    Box(poster.background(colors.placeholder, RoundedCornerShape(8.dp)))
                }
            }
        }
        Row(Modifier.offset(14.dp, 156.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(5) { Box(Modifier.size(74.dp, 96.dp).background(colors.placeholder, RoundedCornerShape(8.dp))) }
        }
        // 收藏菜单: 最上面「订阅」(焦点在它上面), 下面几个收藏状态
        val menuShape = RoundedCornerShape(10.dp)
        Column(
            Modifier.offset(182.dp, 40.dp).width(118.dp).shadow(6.dp, menuShape, clip = false).background(colors.panel, menuShape).padding(5.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Callout(1, Alignment.CenterEnd, dx = 24.dp) {
                Box(Modifier.width(108.dp).background(colors.accent, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                    MockText(stringResource(Lang.tv_subscribe_subscribe), 10.sp, colors.onAccent)
                }
            }
            for (type in TV_GUIDE_MOCK_MENU_TYPES) {
                MockText(stringResource(subscribeBindingLabel(type)), 10.sp, colors.text, Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
        // 订上后的提示 (底下居中)
        Callout(2, Alignment.CenterStart, dx = (-14).dp, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp)) {
            MockText(
                stringResource(Lang.tv_subscribe_toast_subscribed_named, samples.frieren, stringResource(Lang.tv_subscribe_toast_aired)), 9.sp, Color.White,
                Modifier.background(TV_GUIDE_MOCK_TOAST, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
    }
}

/** 示意图里收藏菜单列的几个收藏状态 */
private val TV_GUIDE_MOCK_MENU_TYPES = listOf(
    UnifiedCollectionType.WISH, UnifiedCollectionType.DOING, UnifiedCollectionType.DONE, UnifiedCollectionType.ON_HOLD, UnifiedCollectionType.DROPPED,
)

/** 示意图里提示条的底色 */
private val TV_GUIDE_MOCK_TOAST = Color(0xFF2C2F35)

/** 播出提醒第 3 步: 一页海报墙与右上角的新集横幅. ① 横幅「第 N 集已播出」, ② 侧边栏「通知」上的数字 */
@Composable
internal fun TvGuideAiredBannerMock() {
    val colors = rememberTvGuideMockColors()
    val samples = rememberTvGuideSamples()
    MockFrame(colors.page) {
        Box(Modifier.offset(50.dp, 60.dp).size(150.dp, 12.dp).background(colors.placeholder, RoundedCornerShape(6.dp)))
        Box(Modifier.offset(50.dp, 84.dp).size(230.dp, 8.dp).background(colors.placeholder, RoundedCornerShape(4.dp)))
        Row(Modifier.offset(50.dp, 160.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(5) { Box(Modifier.size(70.dp, 92.dp).background(colors.placeholder, RoundedCornerShape(8.dp))) }
        }
        // 侧边栏: 第二格是「通知」, 带红底数字 (画在页面后面: 标号 ② 伸到页面上不被盖住)
        Column(Modifier.offset(10.dp, 56.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(14.dp).background(colors.placeholder, CircleShape))
            Callout(2, Alignment.CenterEnd, dx = 26.dp) { MockRailCount(colors, "1") }
            repeat(3) { Box(Modifier.size(14.dp).background(colors.placeholder, CircleShape)) }
        }
        Callout(1, Alignment.CenterStart, dx = (-14).dp, modifier = Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 12.dp)) {
            MockBanner("5", samples.frieren, thumb = colors.posterA, maxWidth = 250.dp, aired = true)
        }
    }
}

/** 示意图多大 (设计稿的 px) */
internal val TV_GUIDE_MOCK_WIDTH = 470.dp
internal val TV_GUIDE_MOCK_HEIGHT = 264.dp
