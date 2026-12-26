/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.dp
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.session.TV_IOS_BACK_CIRCLE
import me.him188.ani.app.ui.foundation.session.TV_IOS_BACK_TOUCH
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_details_play_on_tv
import me.him188.ani.app.ui.lang.touch_phone_details_play_on_tv_episode
import me.him188.ani.app.ui.lang.touch_phone_remote_title
import me.him188.ani.app.ui.main.TouchPhoneGlassCircle
import me.him188.ani.app.ui.main.TouchPhoneTvPage
import me.him188.ani.app.ui.subject.episode.list.EpisodeListItem
import me.him188.ani.app.ui.subject.renderEpAndSort
import org.jetbrains.compose.resources.stringResource

/**
 * 手机详情页右上角的「播放到电视」, 与左上角的返回同一行、同样大小 (同底栏的玻璃圆钮, 见 TouchPhoneGlassCircle; 摆在哪由调用方定, 右边挨着「更多」):
 * 绑定过电视才有 (没用过电视的不多出一颗, 第一台从头像旁边的「电视」添加); 点了开「电视」面板 (TouchPhoneTvPage),
 * 开着「播放到电视」时图标换成亮着的那颗 (主题色)。见 docs/contributing/code/tv-remote.md「播放页上的其它入口」。
 */
@Composable
internal fun TvRemoteDetailsCastButton(modifier: Modifier = Modifier) {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val known by link.known.collectAsState()
    val target by link.target.collectAsState()
    // 只能同步的 iPhone、iPad 不算
    if (known.all { it.syncOnly }) return
    var tvPage by remember { mutableStateOf(false) }
    if (tvPage) TouchPhoneTvPage(onDismiss = { tvPage = false })
    val casting = target?.enabled == true
    val label = stringResource(Lang.touch_phone_remote_title)
    // 圆 38、点按区 44 (同左上角的返回)
    TouchPhoneGlassCircle(
        onClick = { tvPage = true },
        modifier = modifier.focusProperties { canFocus = false },
        size = TV_IOS_BACK_CIRCLE,
        touchSize = TV_IOS_BACK_TOUCH,
        onClickLabel = label,
    ) {
        Icon(
            if (casting) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
            contentDescription = null,
            Modifier.size(TV_DETAILS_CAST_GLYPH),
            // 开着「播放到电视」时亮着 (主题色), 否则同玻璃上的字形色
            tint = if (casting) MaterialTheme.colorScheme.primary else LocalContentColor.current,
        )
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

/** 玻璃圆钮里的字形大小: 投屏图标比返回的尖角满, 比它略大一点才显得一样重。 */
private val TV_DETAILS_CAST_GLYPH = 20.dp
