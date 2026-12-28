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
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_settings_move_hint
import me.him188.ani.app.ui.lang.tv_settings_off
import me.him188.ani.app.ui.lang.tv_settings_on
import me.him188.ani.app.ui.lang.tv_settings_scope_device
import me.him188.ani.app.ui.lang.tv_settings_scope_shared_item
import me.him188.ani.app.ui.lang.tv_settings_scope_user
import me.him188.ani.app.ui.lang.tv_settings_sorter_hint

/**
 * 停在哪: 左栏选中的分类 ([categoryId], 即 [TvSettingsCategory.id]), 中栏一层层进了哪些项 ([drill], 从外到里的设置项 id:
 * 前面的是组, 最后一个可以是组、单选或排序). 空 = 分类本身.
 */
data class TvSettingsNav(val categoryId: String? = null, val drill: List<String> = emptyList())

enum class TvSettingsRowKind {
    /** 左栏的分类. */
    Category,

    /** 左栏的分组小标题 / 中栏的组标题 (不可聚焦). */
    Header,

    /** 中栏的设置项. */
    Item,

    /** 进一层后的选项. */
    Option,
}

/**
 * 一行. [value] 是行尾的字 (当前值 / 开关), [chevron] = 行尾画 › (确定进一层或去别处), [checked] = 选项是当前值 (行尾打勾),
 * [swatch] = 字前面画的色块 (ARGB, 调色板). [moveGroup] 非空 = 可以长按确定挪顺序, 只在同一组的相邻行之间挪.
 * [toggle] 是开关的当前值 (null = 不是开关; 触屏上画成开关, 遥控器上看 [value]).
 * [form] = 要打字的一项 ([TvSettingItem.Form]): 触屏上点了弹表单 (不画控制台的码), 遥控器上照常在说明栏画码.
 * [icon] / [status] = 行首的小图标与行尾的状态 (见 [TvIcon] / [TvRowStatus]), 只有触屏页画.
 * [note] = 一屏最上面的一句说明 (不是组标题, 触屏页画成小字).
 * [panel] 非空时触屏页不进一层, 就地画出 [options] (选项行, 点了同进一层后点它); 电视页不看这两个.
 */
@Immutable
data class TvSettingsRow(
    val id: String,
    val kind: TvSettingsRowKind,
    val title: String,
    val value: String = "",
    val chevron: Boolean = false,
    val checked: Boolean = false,
    val swatch: Int? = null,
    val moveGroup: String? = null,
    val toggle: Boolean? = null,
    val form: Boolean = false,
    val icon: TvIcon? = null,
    val status: TvRowStatus? = null,
    val note: Boolean = false,
    val panel: TvChoicePanel? = null,
    val options: List<TvSettingsRow> = emptyList(),
) {
    val focusable: Boolean get() = kind != TvSettingsRowKind.Header
}

/** 中栏的一屏. [key] 变了就是换了一屏 (视图据此复位滚动与焦点); [title] 是进一层后顶上的小标题; [focusId] = 进来时落在哪一行. */
@Immutable
data class TvSettingsScreen(
    val key: String,
    val title: String?,
    val rows: List<TvSettingsRow>,
    val focusId: String?,
)

/**
 * 说明栏: 焦点所在那一行的标题与说明, 有的还画一个二维码 ([qr]), 标题上面画一张图 ([image]), 说明下面一串气泡 ([bubbles], 如反馈的会话).
 */
@Immutable
data class TvSettingsInfo(
    val title: String,
    val body: String,
    val qr: TvSettingsQr? = null,
    val image: TvImage? = null,
    val bubbles: List<TvSettingsBubble> = emptyList(),
)

/** 说明栏里的一个气泡 (字已换好, 见 [TvBubble]). */
@Immutable
data class TvSettingsBubble(val meta: String, val text: String, val mine: Boolean)

/** 说明栏的二维码 (字已换好, 见 [TvQr]): [content] 为 null 时不画码, 只写 [status]; [console] / [link] 见 [TvQr]. */
@Immutable
data class TvSettingsQr(
    val content: String?,
    val caption: String,
    val status: String,
    val console: String? = null,
    val link: Boolean = false,
)

@Immutable
data class TvSettingsContent(
    val rail: List<TvSettingsRow>,
    /** 左栏选中的分类那一行的 id. */
    val railKey: String?,
    val right: TvSettingsScreen,
    /** 按行 id 查说明 (中栏各行). */
    val info: Map<String, TvSettingsInfo>,
    /** 挪顺序时说明栏写的. */
    val moveHint: String = "",
)

/**
 * [categoryId] 那一类的页面: 已经是它就是自己; 它的内容还没建好 (文案要现读, 见 [TvSettingsState.content]) 时先给只有标题的空页,
 * 左栏照旧. 左栏里没有这一类 (不显示) 时也是自己.
 */
internal fun TvSettingsContent.atCategory(categoryId: String?): TvSettingsContent {
    val key = TvSettingsRowIds.category(categoryId ?: return this)
    if (key == railKey || rail.none { it.id == key }) return this
    return TvSettingsContent(rail, railKey = key, right = TvSettingsScreen(key, title = null, rows = emptyList(), focusId = null), info = emptyMap())
}

object TvSettingsRowIds {
    fun category(id: String) = "cat:$id"
    fun option(itemId: String, index: Int) = "opt:$itemId:$index"

    /** [TvSettingItem.Entries] 里的一行 ([key] 见 [TvSettingsEntry.key]). */
    fun entry(itemId: String, key: String) = "ent:$itemId:$key"

    /** [TvSettingItem.Sorter] 进一层后的一个选项. */
    fun sorted(itemId: String, key: String) = "srt:$itemId:$key"

    /** 选项行 id 拆回 (设置项 id, 下标); 不是选项行为 null. */
    fun parseOption(rowId: String): Pair<String, Int>? {
        val (itemId, rest) = split(rowId, "opt:") ?: return null
        return itemId to (rest.toIntOrNull() ?: return null)
    }

    /** 拆回 (设置项 id, 行的 key). */
    fun parseEntry(rowId: String): Pair<String, String>? = split(rowId, "ent:")

    fun parseSorted(rowId: String): Pair<String, String>? = split(rowId, "srt:")

    fun parseCategory(rowId: String): String? = rowId.takeIf { it.startsWith("cat:") }?.removePrefix("cat:")

    /** 设置项 id 里没有冒号 (`分类.序号`), 第一个冒号后面整段都是 key (key 里可以有冒号). */
    private fun split(rowId: String, prefix: String): Pair<String, String>? {
        if (!rowId.startsWith(prefix)) return null
        val rest = rowId.removePrefix(prefix)
        val sep = rest.indexOf(':')
        if (sep < 0) return null
        return rest.substring(0, sep) to rest.substring(sep + 1)
    }
}

/** 左栏选中的分类: [TvSettingsNav.categoryId] 指的那一类还在 (看得见) 就是它, 否则第一个有设置项的分类. */
fun selectedTvSettingsCategory(catalog: List<TvSettingsCategory>, values: TvSettingsValues, nav: TvSettingsNav): TvSettingsCategory? {
    val visible = catalog.filter { it.visible(values) }
    return visible.firstOrNull { it.id == nav.categoryId } ?: visible.firstOrNull()
}

/** 清单里 id 为 [id] 的设置项 (组里的也找). */
fun findTvSettingItem(catalog: List<TvSettingsCategory>, id: String): TvSettingItem? =
    catalog.asSequence().flatMap { it.items }.flatMap { it.flatten() }.firstOrNull { it.id == id }

/** 锚点为 [anchor] 的那一行 (只找各分类最外一层, 见 [TvSettingItem.anchor]): 分类 id 与行 id; 没有为 null. */
fun findTvSettingRow(catalog: List<TvSettingsCategory>, anchor: String): Pair<String, String>? = catalog.firstNotNullOfOrNull { category ->
    category.items.firstOrNull { it.anchor == anchor }?.let { category.id to it.id }
}

/** 设置项要的那几份值都读到了、且这时该显示. */
fun TvSettingItem.shown(values: TvSettingsValues): Boolean = keys.all { values.has(it) } && visible(values)

/**
 * 按清单与此刻的值建出整页: 左栏 (分组小标题 + 分类), 中栏 (分类下的设置项, 或进了某一项后的选项), 说明栏的内容.
 * 纯函数: 字由 [resolver] 给, 缺的模板它会记下来 (见 [TvTextResolver]).
 */
fun buildTvSettingsPage(
    catalog: List<TvSettingsCategory>,
    values: TvSettingsValues,
    nav: TvSettingsNav,
    resolver: TvTextResolver,
): TvSettingsContent {
    val selected = selectedTvSettingsCategory(catalog, values, nav)
    val info = HashMap<String, TvSettingsInfo>()

    val rail = buildList {
        catalog.filter { it.visible(values) }.forEachIndexed { index, category ->
            category.section?.let { add(TvSettingsRow("sec:$index", TvSettingsRowKind.Header, resolver.resolve(it))) }
            add(TvSettingsRow(TvSettingsRowIds.category(category.id), TvSettingsRowKind.Category, resolver.resolve(category.title)))
        }
    }

    val right = when {
        selected == null -> TvSettingsScreen("empty", null, emptyList(), null)

        else -> {
            // 顺着 drill 一层层往里走: 走不通 (那一项没了 / 这时不显示) 就停在走得到的那一层
            var key = TvSettingsRowIds.category(selected.id)
            var items: List<TvSettingItem> = selected.items
            var group: TvSettingItem.Group? = null
            var leaf: TvSettingItem? = null
            for (id in nav.drill) {
                val item = items.firstOrNull { it.id == id }?.takeIf { it.shown(values) } ?: break
                if (item is TvSettingItem.Group) {
                    key += "/" + item.id
                    items = item.items
                    group = item
                } else {
                    if (item is TvSettingItem.Choice<*> || item is TvSettingItem.Sorter) leaf = item
                    break
                }
            }
            when (leaf) {
                is TvSettingItem.Choice<*> -> optionsScreen(key, leaf, values, resolver, info)
                is TvSettingItem.Sorter -> sorterScreen(key, leaf, values, resolver, info)
                else -> itemsScreen(key, group?.title?.let(resolver::resolve), items, values, resolver, info, scope = selected.scope.takeIf { group == null })
            }
        }
    }

    return TvSettingsContent(
        rail = rail,
        railKey = selected?.let { TvSettingsRowIds.category(it.id) },
        right = right,
        info = info,
        moveHint = resolver.resolve(tvText(Lang.tv_settings_move_hint)),
    )
}

/** 一列设置项 (分类本身, 或进了一组: [title] 是组名). */
private fun itemsScreen(
    key: String,
    title: String?,
    items: List<TvSettingItem>,
    values: TvSettingsValues,
    resolver: TvTextResolver,
    info: MutableMap<String, TvSettingsInfo>,
    scope: TvSettingsScope?,
): TvSettingsScreen {
    val severalUsers = (values[TvSettingKeys.userCount] ?: 1) > 1
    // 先按项出行, 再放组标题: 组标题下面一行都没有 (项都不显示、列表是空的) 就不出
    val groups = items.filter { it.shown(values) }.map { item -> item to itemRows(item, values, resolver, info) }
    val rows = ArrayList<TvSettingsRow>()
    if (severalUsers && scope != null) {
        val text = if (scope == TvSettingsScope.USER) Lang.tv_settings_scope_user else Lang.tv_settings_scope_device
        rows += TvSettingsRow("scope", TvSettingsRowKind.Header, resolver.resolve(tvText(text)), note = true)
    }
    groups.forEachIndexed { index, (item, itemRows) ->
        if (item is TvSettingItem.Header) {
            val hasContent = groups.drop(index + 1).takeWhile { it.first !is TvSettingItem.Header }.any { it.second.isNotEmpty() }
            if (hasContent) rows += TvSettingsRow(item.id, TvSettingsRowKind.Header, resolver.resolve(item.title))
        } else {
            rows += itemRows
            if (severalUsers && item.sharedByUsers) {
                val shared = resolver.resolve(tvText(Lang.tv_settings_scope_shared_item))
                for (row in itemRows) info[row.id]?.let { info[row.id] = it.copy(body = if (it.body.isEmpty()) shared else it.body + "\n" + shared) }
            }
        }
    }
    return TvSettingsScreen(
        key = key,
        title = title,
        rows = rows,
        focusId = rows.firstOrNull { it.focusable }?.id,
    )
}

/** 一项在中栏出的行 (组标题另放, 这里不出). */
private fun itemRows(
    item: TvSettingItem,
    values: TvSettingsValues,
    resolver: TvTextResolver,
    info: MutableMap<String, TvSettingsInfo>,
): List<TvSettingsRow> = when (item) {
    is TvSettingItem.Header -> emptyList()

    is TvSettingItem.Toggle -> {
        val on = item.read(values)
        info[item.id] = itemInfo(item.title, item.description(values), resolver, item.qr?.invoke(values))
        listOf(
            TvSettingsRow(
                item.id, TvSettingsRowKind.Item, resolver.resolve(item.title),
                value = resolver.resolve(tvOnOff(on)),
                toggle = on,
            ),
        )
    }

    is TvSettingItem.Choice<*> -> {
        info[item.id] = itemInfo(item.title, item.description(values), resolver, item.qr?.invoke(values))
        listOf(
            TvSettingsRow(
                item.id, TvSettingsRowKind.Item, resolver.resolve(item.title),
                value = item.currentLabel(values)?.let { resolver.resolve(it) }.orEmpty(),
                chevron = true,
                panel = item.panel,
                options = if (item.panel == null) emptyList() else optionRows(item, values, resolver),
            ),
        )
    }

    is TvSettingItem.Action -> {
        info[item.id] = itemInfo(item.title, item.description(values), resolver, item.qr?.invoke(values), item.image)
        listOf(
            TvSettingsRow(
                item.id, TvSettingsRowKind.Item, resolver.resolve(item.title),
                value = item.value(values)?.let { resolver.resolve(it) }.orEmpty(),
                chevron = item.chevron,
            ),
        )
    }

    is TvSettingItem.Entries<*> -> {
        val movable = item.move != null
        item.rows(values).map { entry ->
            val id = TvSettingsRowIds.entry(item.id, entry.key)
            info[id] = itemInfo(entry.title, entry.description, resolver, entry.qr, entry.image, entry.bubbles)
            TvSettingsRow(
                id, TvSettingsRowKind.Item, resolver.resolve(entry.title),
                value = entry.value?.let { resolver.resolve(it) }.orEmpty(),
                moveGroup = if (movable) item.id else null,
                icon = entry.icon,
                status = entry.status,
            )
        }
    }

    is TvSettingItem.Sorter -> {
        info[item.id] = itemInfo(item.title, item.description(values), resolver, item.qr?.invoke(values))
        listOf(
            TvSettingsRow(
                item.id, TvSettingsRowKind.Item, resolver.resolve(item.title),
                value = resolver.resolve(item.summary(values)),
                chevron = true,
            ),
        )
    }

    is TvSettingItem.Group -> {
        info[item.id] = itemInfo(item.title, item.description(values), resolver, item.qr?.invoke(values))
        listOf(
            TvSettingsRow(
                item.id, TvSettingsRowKind.Item, resolver.resolve(item.title),
                value = item.value(values)?.let { resolver.resolve(it) }.orEmpty(),
                chevron = true,
            ),
        )
    }

    is TvSettingItem.Form -> {
        info[item.id] = itemInfo(item.title, item.description(values), resolver, item.qr?.invoke(values))
        listOf(
            TvSettingsRow(
                item.id, TvSettingsRowKind.Item, resolver.resolve(item.title),
                value = item.value(values)?.let { resolver.resolve(it) }.orEmpty(),
                form = true,
            ),
        )
    }
}

/** 进了单选: [parentKey] 是它所在那一屏的 key. */
private fun optionsScreen(
    parentKey: String,
    item: TvSettingItem.Choice<*>,
    values: TvSettingsValues,
    resolver: TvTextResolver,
    info: MutableMap<String, TvSettingsInfo>,
): TvSettingsScreen {
    val descriptions = item.optionDescriptions(values)
    val itemDescription = item.description(values)
    val rows = optionRows(item, values, resolver)
    item.optionLabels(values).forEachIndexed { index, label ->
        info[rows[index].id] = itemInfo(label.takeIf { descriptions[index] != null } ?: item.title, descriptions[index] ?: itemDescription, resolver)
    }
    return TvSettingsScreen(
        key = parentKey + "/" + item.id,
        title = resolver.resolve(item.title),
        rows = rows,
        focusId = (rows.firstOrNull { it.checked } ?: rows.firstOrNull())?.id,
    )
}

/** 单选的全部选项, 当前值打勾: 进一层后的那几行, 也是触屏页就地画的那几个 ([TvSettingsRow.options]). */
private fun optionRows(item: TvSettingItem.Choice<*>, values: TvSettingsValues, resolver: TvTextResolver): List<TvSettingsRow> {
    val current = item.currentIndex(values)
    val swatches = item.optionSwatches(values)
    return item.optionLabels(values).mapIndexed { index, label ->
        TvSettingsRow(
            TvSettingsRowIds.option(item.id, index), TvSettingsRowKind.Option, resolver.resolve(label),
            checked = index == current,
            swatch = swatches.getOrNull(index),
        )
    }
}

/** 排序进一层: 全部选项按当前顺序, 选中的打勾; 都可以长按挪. */
private fun sorterScreen(
    parentKey: String,
    item: TvSettingItem.Sorter,
    values: TvSettingsValues,
    resolver: TvTextResolver,
    info: MutableMap<String, TvSettingsInfo>,
): TvSettingsScreen {
    val hint = tvText(Lang.tv_settings_sorter_hint)
    val rows = item.options(values).map { (key, selected) ->
        val id = TvSettingsRowIds.sorted(item.id, key)
        info[id] = itemInfo(item.title, hint, resolver)
        TvSettingsRow(
            id, TvSettingsRowKind.Option, resolver.resolve(item.labelOf(key)),
            checked = selected,
            moveGroup = item.id,
        )
    }
    return TvSettingsScreen(
        key = parentKey + "/" + item.id,
        title = resolver.resolve(item.title),
        rows = rows,
        focusId = rows.firstOrNull()?.id,
    )
}

internal fun tvOnOff(on: Boolean): TvText = tvText(if (on) Lang.tv_settings_on else Lang.tv_settings_off)

private fun itemInfo(
    title: TvText,
    description: TvText?,
    resolver: TvTextResolver,
    qr: TvQr? = null,
    image: TvImage? = null,
    bubbles: List<TvBubble> = emptyList(),
) = TvSettingsInfo(
    resolver.resolve(title),
    description?.let { resolver.resolve(it) }.orEmpty(),
    qr?.let {
        TvSettingsQr(it.content, it.caption?.let(resolver::resolve).orEmpty(), it.status?.let(resolver::resolve).orEmpty(), it.console, it.link)
    },
    image,
    bubbles.map { TvSettingsBubble(resolver.resolve(it.meta), it.text?.let(resolver::resolve).orEmpty(), it.mine) },
)
