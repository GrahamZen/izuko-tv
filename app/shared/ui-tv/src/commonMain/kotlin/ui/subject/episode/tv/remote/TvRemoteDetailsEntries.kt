/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.LocalPlatform
import me.him188.ani.app.ui.foundation.session.TV_IOS_BACK_CIRCLE
import me.him188.ani.app.ui.foundation.session.TV_IOS_BACK_MATERIAL_ALPHA
import me.him188.ani.app.ui.foundation.session.TV_IOS_BACK_PRESSED_ALPHA
import me.him188.ani.app.ui.foundation.session.TV_IOS_BACK_TOUCH
import me.him188.ani.app.ui.foundation.session.TV_RAIL_BACK_TOP
import me.him188.ani.app.ui.foundation.session.TV_RAIL_ITEM_SIZE
import me.him188.ani.app.ui.foundation.session.TV_TOUCH_BACK_START
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_details_play_on_tv
import me.him188.ani.app.ui.lang.touch_phone_details_play_on_tv_episode
import me.him188.ani.app.ui.lang.touch_phone_remote_title
import me.him188.ani.app.ui.main.TouchPhoneTvPage
import me.him188.ani.app.ui.subject.episode.list.EpisodeListItem
import me.him188.ani.app.ui.subject.renderEpAndSort
import me.him188.ani.utils.platform.isIos
import org.jetbrains.compose.resources.stringResource

/**
 * 手机详情页右上角的「播放到电视」, 与左上角的返回对称 (同一行、同样大小; iOS 上同样是圆形半透明底, 安卓上同样只有图标):
 * 绑定过电视才有 (没用过电视的不多出一颗, 第一台照旧从「我的」→「电视」添加); 点了开「电视」面板 (TouchPhoneTvPage),
 * 开着「播放到电视」时图标换成亮着的那颗 (主题色)。见 docs/contributing/code/tv-remote.md「播放页上的其它入口」。
 */
@Composable
internal fun TvRemoteDetailsCastButton(modifier: Modifier = Modifier) {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val known by link.known.collectAsState()
    val target by link.target.collectAsState()
    if (known.isEmpty()) return
    var tvPage by remember { mutableStateOf(false) }
    if (tvPage) TouchPhoneTvPage(onDismiss = { tvPage = false })
    val casting = target?.enabled == true
    val label = stringResource(Lang.touch_phone_remote_title)
    val interaction = remember { MutableInteractionSource() }
    val ios = LocalPlatform.current.isIos()
    // 点按区: iOS 上 44 见方 (圆比安卓的图标方块大出去的那几点落在留白里, 圆心与安卓版同一点), 安卓上就是图标方块
    val inset = if (ios) (TV_IOS_BACK_TOUCH - TV_RAIL_ITEM_SIZE) / 2 else 0.dp
    Box(
        modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .padding(end = TV_TOUCH_BACK_START - inset, top = TV_RAIL_BACK_TOP - inset)
            .size(if (ios) TV_IOS_BACK_TOUCH else TV_RAIL_ITEM_SIZE)
            .focusProperties { canFocus = false }
            .then(
                if (ios) Modifier.clickable(interaction, indication = null, onClickLabel = label) { tvPage = true }
                else Modifier.clip(CircleShape).clickable(onClickLabel = label) { tvPage = true },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val tint = if (casting) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        val icon = if (casting) Icons.Rounded.CastConnected else Icons.Rounded.Cast
        if (ios) {
            val pressed by interaction.collectIsPressedAsState()
            Box(
                Modifier
                    .size(TV_IOS_BACK_CIRCLE)
                    .graphicsLayer { alpha = if (pressed) TV_IOS_BACK_PRESSED_ALPHA else 1f }
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = TV_IOS_BACK_MATERIAL_ALPHA)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, Modifier.size(TV_DETAILS_CAST_GLYPH_IOS), tint = tint)
            }
        } else {
            Icon(icon, contentDescription = null, Modifier.size(TV_DETAILS_CAST_GLYPH), tint = tint)
        }
    }
}

/**
 * 详情页播放键开着「播放到电视」时的文字: 「在电视上播放 N」(N 是要播的那一集, 写法同「继续观看 N」), 要播的那一集不在分集列表里时
 * 「在电视上播放」; 没开时 null (照原来写)。开着时也不写本机看到哪、不铺看过的那截: 电视按它自己的记录接着播。
 */
@Composable
internal fun rememberTvRemotePlayLabel(episodeIdToPlay: Int?, episodes: List<EpisodeListItem>): String? {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val target by link.target.collectAsState()
    if (target?.enabled != true) return null
    val episode = episodeIdToPlay?.let { id -> episodes.firstOrNull { it.episodeId == id } }
    return if (episode != null) {
        stringResource(Lang.touch_phone_details_play_on_tv_episode, renderEpAndSort(episode.ep, episode.sort))
    } else {
        stringResource(Lang.touch_phone_details_play_on_tv)
    }
}

/** 安卓上的字形大小, 同左上角返回的图标 (侧边栏图标方块里的字形)。 */
private val TV_DETAILS_CAST_GLYPH = 20.dp

/** iOS 圆底里的字形大小: 投屏图标比返回的尖角满, 比它略大一点才显得一样重。 */
private val TV_DETAILS_CAST_GLYPH_IOS = 20.dp
