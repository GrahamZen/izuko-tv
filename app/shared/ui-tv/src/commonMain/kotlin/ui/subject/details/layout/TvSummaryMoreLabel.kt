/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit

/**
 * 简介末尾的「展开」「收起」: 跟在正文最后一个字后面一起排、一起换行, 但不是正文的字 (用行内内容画, 基线与正文齐) —— 长按选中、
 * 全选、拷贝正文时都不带它. 正文用 [append] 接上它, 画的时候把 [inlineContent] 一起交给 Text.
 */
@Immutable
internal class TvSummaryMoreLabel(private val placeholder: Placeholder, val inlineContent: Map<String, InlineTextContent>) {
    /** [text] 后面空一格接上这几个字 */
    fun append(text: String): AnnotatedString = buildAnnotatedString {
        append(text)
        append(' ')
        // 拷贝时这一处只是个空格
        appendInlineContent(LABEL_ID, " ")
    }

    /**
     * 收着的简介: [text] 后面跟这几个字共 [maxLines] 行; 放不下时从后往前截, 截掉的地方加省略号, 让这几个字正好落在末行.
     * 按 [widthPx] 实排 (二分找能留下的最多字数), 不按字数估: 中日文与英文字宽差一倍.
     */
    fun collapse(measurer: TextMeasurer, text: String, style: TextStyle, widthPx: Int, maxLines: Int): AnnotatedString {
        fun fits(candidate: AnnotatedString) = !measurer.measure(
            candidate,
            style,
            maxLines = maxLines,
            placeholders = listOf(AnnotatedString.Range(placeholder, candidate.length - 1, candidate.length)),
            constraints = Constraints(maxWidth = widthPx),
        ).hasVisualOverflow

        val whole = append(text)
        if (widthPx <= 0 || fits(whole)) return whole
        var low = 0
        var high = text.length
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (fits(append(text.take(mid).trimEnd() + "…"))) low = mid else high = mid - 1
        }
        return append(text.take(low).trimEnd() + "…")
    }
}

/** 这几个字在正文里的行内内容标识 */
private const val LABEL_ID = "more"

/** [text] (「展开」/「收起」) 照正文的字 [style]、颜色 [color] 画的一份 */
@Composable
internal fun rememberTvSummaryMoreLabel(text: String, style: TextStyle, color: Color): TvSummaryMoreLabel {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(text, style, color, measurer, density) {
        // 占的高只到基线 (字身在基线以下的那点照样画出来): 与正文基线对齐, 也不把那一行撑高
        val labelStyle = style.copy(lineHeight = TextUnit.Unspecified)
        val measured = measurer.measure(text, labelStyle, maxLines = 1, softWrap = false)
        val placeholder = with(density) {
            Placeholder(measured.size.width.toSp(), measured.firstBaseline.toSp(), PlaceholderVerticalAlign.AboveBaseline)
        }
        val content = InlineTextContent(placeholder) {
            DisableSelection {
                Text(
                    text,
                    Modifier.wrapContentSize(Alignment.TopStart, unbounded = true),
                    color = color,
                    style = labelStyle,
                    softWrap = false,
                    maxLines = 1,
                    overflow = TextOverflow.Visible,
                )
            }
        }
        TvSummaryMoreLabel(placeholder, mapOf(LABEL_ID to content))
    }
}
