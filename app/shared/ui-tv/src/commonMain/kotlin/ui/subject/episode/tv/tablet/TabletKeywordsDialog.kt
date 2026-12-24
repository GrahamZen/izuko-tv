/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.widgets.AniAlertDialog
import me.him188.ani.app.ui.foundation.widgets.AniTextButton
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_source_keywords_episode
import me.him188.ani.app.ui.lang.touch_source_keywords_episode_both
import me.him188.ani.app.ui.lang.touch_source_keywords_reset
import me.him188.ani.app.ui.lang.tv_source_cancel
import me.him188.ani.app.ui.lang.tv_source_confirm
import me.him188.ani.app.ui.lang.tv_source_keywords
import me.him188.ani.app.ui.lang.tv_source_keywords_hint
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaFetchRequest
import org.jetbrains.compose.resources.stringResource

/**
 * 搜索用的名字与集数. [sort] 是整个系列里的序号, [ep] 是这一季里的序号 (没有时为空): 第二季接着第一季数的番两个不一样, 对上哪个都算这一集.
 */
internal data class TabletSearchTerms(val names: List<String>, val sort: String, val ep: String) {
    /**
     * 照输入框里的 ([namesText] 一行一个名字, [episodeText] 是集数) 改; 什么都没变时为 null.
     * 名字全删光、集数留空的照旧. 集数改了就只找改成的那一个数.
     */
    fun edited(namesText: String, episodeText: String): TabletSearchTerms? {
        val names = namesText.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct().ifEmpty { this.names }
        // iOS 的数字键盘按地区可能只有逗号
        val episode = episodeText.trim().replace(',', '.').trimEnd('.')
        val episodeChanged = episode.isNotEmpty() && EpisodeSort(episode) != EpisodeSort(sort)
        val result = TabletSearchTerms(names, if (episodeChanged) episode else sort, if (episodeChanged) episode else ep)
        return result.takeIf { it != this }
    }

    companion object {
        fun of(request: MediaFetchRequest) =
            TabletSearchTerms(request.subjectNames, request.episodeSort.toString(), request.episodeEp?.toString().orEmpty())
    }
}

/** 换上 [terms] 的名字与集数, 其余照旧. */
internal fun MediaFetchRequest.withTerms(terms: TabletSearchTerms): MediaFetchRequest {
    val current = TabletSearchTerms.of(this)
    return copy(
        subjectNames = terms.names,
        episodeSort = if (terms.sort == current.sort) episodeSort else EpisodeSort(terms.sort),
        episodeEp = if (terms.ep == current.ep) episodeEp else EpisodeSort(terms.ep),
    )
}

/**
 * 触屏播放页的「修改搜索词」: 一行一个名字, 下面是集数 (资源站编的号与 Bangumi 对不上时改). 本机与遥控电视共用.
 * [onReset] 非 null 时多一颗「恢复默认」(名字与集数一起). 什么都没改时按确定只关窗.
 */
@Composable
internal fun TabletKeywordsDialog(
    terms: TabletSearchTerms,
    onSubmit: (TabletSearchTerms) -> Unit,
    onReset: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var names by remember { mutableStateOf(terms.names.joinToString("\n")) }
    var episode by remember { mutableStateOf(terms.sort) }
    AniAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Lang.tv_source_keywords)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = names,
                    onValueChange = { names = it },
                    minLines = 3,
                    maxLines = 6,
                    supportingText = { Text(stringResource(Lang.tv_source_keywords_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                val seasonEpisode = terms.ep.takeIf { it.isNotEmpty() && it != terms.sort && episode == terms.sort }
                OutlinedTextField(
                    value = episode,
                    onValueChange = { episode = it },
                    singleLine = true,
                    label = { Text(stringResource(Lang.touch_source_keywords_episode)) },
                    supportingText = seasonEpisode?.let { { Text(stringResource(Lang.touch_source_keywords_episode_both, it)) } },
                    // SP 这类集号带字母
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (EpisodeSort(terms.sort) is EpisodeSort.Normal) KeyboardType.Decimal else KeyboardType.Text,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (onReset != null) {
                    AniTextButton(
                        onClick = {
                            onDismiss()
                            onReset()
                        },
                    ) { Text(stringResource(Lang.touch_source_keywords_reset)) }
                }
            }
        },
        confirmButton = {
            AniTextButton(
                onClick = {
                    onDismiss()
                    terms.edited(names, episode)?.let(onSubmit)
                },
            ) { Text(stringResource(Lang.tv_source_confirm)) }
        },
        dismissButton = { AniTextButton(onClick = onDismiss) { Text(stringResource(Lang.tv_source_cancel)) } },
    )
}
