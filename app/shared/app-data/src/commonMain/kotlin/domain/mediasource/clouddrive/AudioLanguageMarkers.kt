/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.clouddrive

/**
 * 网盘资源的标题去掉说音轨的标记, 换成空格, 再交给标题解析认字幕语言 (分享与自己网盘建资源时各一处).
 * 只影响解析出的字幕语言; 资源的原标题照原文存, 界面、版本名、按路径认部都看原标题.
 *
 * 认的标记: 「英日双语」「日英双语」「国日双语」「粤日双语」「国粤双语」、单独的「双语」「国语」「粤语」、「双音轨」「多音轨」、
 * 「DUAL」「Dual Audio」「Multi Audio」(含繁体写法). 这些标记里的「日」「英」「粤」说的是配音, 标题解析会把它们当成字幕语言.
 * 带简、繁、中的照旧是字幕: 「简日双语」「繁日双语」「中日双语」「简体双语」. 标记前面挨着汉字的
 * (「简日双语」里的「日双语」、「代理商粵語」里的「粵語」)、后面接着「字」的 (「英日双语字幕」「粤语字幕」) 都不算.
 *
 * BT 标题不经这里: BT 标题里这样写的双语多半说的是字幕, 照默认的标题解析.
 */
internal fun String.withoutAudioMarkers(): String = AUDIO_MARKERS.replace(this, " ")

private const val AUDIO_LANGUAGE = "[国國粤粵日英韩韓]"

private val AUDIO_MARKERS = Regex(
    "(?<![一-鿿])(?:$AUDIO_LANGUAGE{1,3}[双雙][语語]|[双雙国國粤粵][语語]|[双雙多]音[轨軌])(?!字)" +
            """|(?<![A-Za-z])(?:dual(?:[ ._-]?audio)?|multi[ ._-]?audio)(?![A-Za-z])""",
    RegexOption.IGNORE_CASE,
)
