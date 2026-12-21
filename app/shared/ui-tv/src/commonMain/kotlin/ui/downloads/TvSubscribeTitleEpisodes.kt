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
import androidx.compose.runtime.Immutable
import me.him188.ani.app.domain.media.selection.TitleEpisodes
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.media_selector_item_volume_episodes_unknown
import me.him188.ani.app.ui.lang.tv_subscribe_episode
import me.him188.ani.app.ui.lang.tv_subscribe_title_episodes_pack
import me.him188.ani.app.ui.lang.tv_subscribe_title_episodes_whole_season
import org.jetbrains.compose.resources.stringResource

/*
 * 单集资源列表 (更换资源… / 选择资源…) 一行名字下面那一行: 资源标题里认出的集数 ([TitleEpisodes], 领域层照标题算, 不联网).
 * 种子信息还没取到时就照它写; 长按开的详情里再取种子, 写实际匹配到的文件 (见 TvSubscribeEpisodeFiles.kt).
 */

/** 名字下面那一行的几种字 (都已换成字): 单集「第 %1$s 集」[single]、合集「合集 · 第 %1$s–%2$s 集」[pack]、整季没写几集 [wholeSeason]、看不出 [unknown] */
@Immutable
internal class TvTitleEpisodeTexts(
    val single: String,
    val pack: String,
    val wholeSeason: String,
    val unknown: String,
)

@Composable
internal fun rememberTvTitleEpisodeTexts(): TvTitleEpisodeTexts = TvTitleEpisodeTexts(
    single = stringResource(Lang.tv_subscribe_episode, "%1\$s"),
    pack = stringResource(Lang.tv_subscribe_title_episodes_pack, "%1\$s", "%2\$s"),
    wholeSeason = stringResource(Lang.tv_subscribe_title_episodes_whole_season),
    unknown = stringResource(Lang.media_selector_item_volume_episodes_unknown),
)

/**
 * 标题里认出的集数 [episodes] 写成名字下面那一行: 单集写标题上的集号 (「第 02 集」, 对上的是这部哪一集不另写); 合集写范围; 整季包写合集、
 * 未标明集数; 看不出写未标明集数. 只有特典的不写 (这一集的列表里本来不列).
 */
internal fun tvTitleEpisodesText(episodes: TitleEpisodes, texts: TvTitleEpisodeTexts): String = when (episodes) {
    is TitleEpisodes.Single -> tvFill(texts.single, episodes.number.toString())
    is TitleEpisodes.Pack -> tvFill(texts.pack, episodes.first.toString(), episodes.last.toString())
    is TitleEpisodes.WholeSeason -> texts.wholeSeason
    is TitleEpisodes.Specials -> ""
    TitleEpisodes.Unknown -> texts.unknown
}
