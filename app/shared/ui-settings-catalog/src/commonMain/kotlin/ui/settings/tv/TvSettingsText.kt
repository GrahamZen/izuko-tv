/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import androidx.compose.runtime.Immutable
import me.him188.ani.app.ui.foundation.getPluralStringOffMain
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.StringResource

/**
 * 设置清单里的一段文字: 文案资源 (可带参数) 或现成的字. 清单与页面模型只认它, 换成字的那一步在 [TvTextResolver] —— 模型是纯函数,
 * 不碰挂起的资源读取.
 */
@Immutable
sealed interface TvText {
    /** 文案资源; [args] 按位置填进 `%1$s` / `%1$d`, 可以是字、数字或另一段 [TvText]. */
    data class Res(val res: StringResource, val args: List<Any> = emptyList()) : TvText

    /** 分单复数的文案资源: 照 [quantity] 选这种语言的写法 (英文 1 与其余不同), [args] 同 [Res]. */
    data class Plural(val res: PluralStringResource, val quantity: Int, val args: List<Any> = emptyList()) : TvText

    data class Plain(val text: String) : TvText

    /** 几段字接起来, 中间夹 [separator] (如反馈详情: 状态行与一条条回复). 并列的几项用 [tvListText]. */
    data class Join(val parts: List<TvText>, val separator: TvText) : TvText {
        constructor(parts: List<TvText>, separator: String) : this(parts, Plain(separator))
    }
}

fun tvText(res: StringResource, vararg args: Any): TvText = TvText.Res(res, args.toList())

fun tvText(text: String): TvText = TvText.Plain(text)

/** 并列的几项: 中间照界面语言写「、」或「, 」. */
fun tvListText(parts: List<TvText>): TvText = TvText.Join(parts, tvText(Lang.list_separator))

fun tvPluralText(res: PluralStringResource, quantity: Int, vararg args: Any): TvText = TvText.Plural(res, quantity, args.toList())

/**
 * 把 [TvText] 换成字. 文案模板由 [template] 给, 分单复数的由 [plural] 按数量给 (页面状态里是读过的资源缓存); 没有的记进 [missing] /
 * [missingPlurals] 并先给空字 —— 调用方读完缺的那些再建一次 (见 TvSettingsState).
 */
class TvTextResolver(
    private val plural: (PluralStringResource, Int) -> String? = { _, _ -> null },
    private val template: (StringResource) -> String?,
) {
    val missing: MutableSet<StringResource> = LinkedHashSet()
    val missingPlurals: MutableSet<Pair<PluralStringResource, Int>> = LinkedHashSet()

    fun resolve(text: TvText): String = when (text) {
        is TvText.Plain -> text.text
        is TvText.Res -> {
            val t = template(text.res)
            if (t == null) {
                missing += text.res
                ""
            } else {
                formatTvTemplate(unescapeQuotes(t), text.args.map { arg -> if (arg is TvText) resolve(arg) else arg.toString() })
            }
        }

        is TvText.Plural -> {
            val t = plural(text.res, text.quantity)
            if (t == null) {
                missingPlurals += text.res to text.quantity
                ""
            } else {
                formatTvTemplate(unescapeQuotes(t), text.args.map { arg -> if (arg is TvText) resolve(arg) else arg.toString() })
            }
        }

        is TvText.Join -> text.parts.joinToString(resolve(text.separator)) { resolve(it) }
    }
}

/** 在协程里把 [TvText] 换成字 (页面模型之外用: 弹提示、控制台给网页的字), 按当前语言读文案. */
suspend fun resolveTvText(text: TvText): String = when (text) {
    is TvText.Plain -> text.text
    is TvText.Res -> formatTvTemplate(
        unescapeQuotes(getStringOffMain(text.res)),
        text.args.map { arg -> if (arg is TvText) resolveTvText(arg) else arg.toString() },
    )

    is TvText.Plural -> formatTvTemplate(
        unescapeQuotes(getPluralStringOffMain(text.res, text.quantity)),
        text.args.map { arg -> if (arg is TvText) resolveTvText(arg) else arg.toString() },
    )

    is TvText.Join -> text.parts.map { resolveTvText(it) }.joinToString(resolveTvText(text.separator))
}

/** 按位置 (`%1$s` / `%2$d`) 或顺序 (`%s` / `%d`) 填参数, `%%` 是百分号; 同 Compose 资源的格式. */
fun formatTvTemplate(template: String, args: List<String>): String {
    if (args.isEmpty() && '%' !in template) return template
    var next = 0
    return PLACEHOLDER.replace(template) { match ->
        val index = match.groupValues[1]
        when {
            match.value == "%%" -> "%"
            index.isNotEmpty() -> args.getOrNull(index.toInt() - 1) ?: match.value
            else -> args.getOrNull(next++) ?: match.value
        }
    }
}

private val PLACEHOLDER = Regex("""%%|%(?:(\d+)\$)?[sd]""")

/**
 * 文案里安卓资源写法的引号转义 (`\'` / `\"`, 上游的英文文案有) 换回引号: Compose 资源只处理 `\n` / `\t` / `\u`, 这两种原样留着.
 */
internal fun unescapeQuotes(template: String): String =
    if ('\\' !in template) template else template.replace("\\'", "'").replace("\\\"", "\"")
