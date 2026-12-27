/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.richtext

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import me.him188.ani.utils.bbcode.BBCode
import me.him188.ani.utils.bbcode.RichElement
import me.him188.ani.utils.bbcode.RichText

/**
 * 一段写着 BBCode 的简介 (Bangumi 上角色、人物的简介) 拆成一整段字: [text] 里没有记号, [styles] 是加粗、倾斜这些, [masks] 是剧透遮罩盖着的几段 (挨着的并成一段).
 *
 * 整段排成一块字, 才能按行数折叠、整段选中; 按块排、带图带引用的 (评论) 用 [toUIRichElements]. 表情写它的代号, 图片不写.
 */
class BBCodeSummary internal constructor(
    val text: String,
    val styles: List<AnnotatedString.Range<SpanStyle>>,
    val masks: List<IntRange>,
) {
    /** 第 [offset] 个字在哪一段遮罩里 ([masks] 的下标), 不在遮罩里为 null */
    fun maskAt(offset: Int): Int? = masks.indexOfFirst { offset in it }.takeIf { it >= 0 }

    /** 排出来的字: [isHidden] 的那几段遮罩字与底都是 [maskColor], 看不出写了什么 */
    fun toAnnotatedString(maskColor: Color, isHidden: (mask: Int) -> Boolean): AnnotatedString = buildAnnotatedString {
        append(text)
        styles.forEach { addStyle(it.item, it.start, it.end) }
        masks.forEachIndexed { index, range ->
            if (isHidden(index)) addStyle(SpanStyle(color = maskColor, background = maskColor), range.first, range.last + 1)
        }
    }

    /** 只能写字的地方 (系统的长按预览) 用: 遮罩盖着的几段换成 [MASK_BLOCK], 不露出原文 */
    fun textWithMasksCovered(): String {
        if (masks.isEmpty()) return text
        var from = 0
        return buildString {
            masks.forEach { range ->
                append(text, from, range.first)
                append(MASK_BLOCK)
                from = range.last + 1
            }
            append(text, from, text.length)
        }
    }

    companion object {
        const val MASK_BLOCK = "████"
    }
}

/** 解析 [code]; 解析不了时原样当一段普通的字 */
fun parseBBCodeSummary(code: String): BBCodeSummary {
    val plain = BBCodeSummary(code, emptyList(), emptyList())
    if ('[' !in code) return plain
    val parsed = try {
        BBCode.parse(code)
    } catch (_: Exception) {
        return plain
    }
    return SummaryBuilder().apply { append(parsed) }.build()
}

private class SummaryBuilder {
    private val text = StringBuilder()
    private val styles = mutableListOf<AnnotatedString.Range<SpanStyle>>()
    private val masks = mutableListOf<IntRange>()

    fun append(richText: RichText) {
        richText.elements.forEach { element ->
            when (element) {
                is RichElement.Text -> append(element)
                is RichElement.Quote -> append(element.contents)
                is RichElement.BangumiSticker -> text.append("(bgm").append(element.id).append(')')
                is RichElement.Kanmoji -> text.append(element.id)
                is RichElement.Image -> {}
            }
        }
    }

    private fun append(element: RichElement.Text) {
        if (element.value.isEmpty()) return
        val start = text.length
        text.append(element.value)
        element.spanStyle()?.let { styles += AnnotatedString.Range(it, start, text.length) }
        if (element.mask) {
            val previous = masks.lastOrNull()?.takeIf { it.last + 1 == start }
            if (previous != null) masks.removeAt(masks.lastIndex)
            masks += (previous?.first ?: start)..<text.length
        }
    }

    fun build() = BBCodeSummary(text.toString(), styles, masks)
}

private fun RichElement.Text.spanStyle(): SpanStyle? {
    if (!bold && !italic && !underline && !strikethrough) return null
    return SpanStyle(
        fontWeight = FontWeight.Bold.takeIf { bold },
        fontStyle = FontStyle.Italic.takeIf { italic },
        textDecoration = TextDecoration.combine(
            listOfNotNull(TextDecoration.Underline.takeIf { underline }, TextDecoration.LineThrough.takeIf { strikethrough }),
        ),
    )
}
