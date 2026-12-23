/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

/**
 * iPhone、iPad 上「全部订阅」那一页整个由 Swift 画 (系统的导航栏、列表与搜索: 往下拉出来的搜索框、左右滑、长按预览、编辑模式的选择圆圈、「⋯」的系统菜单都是系统的),
 * Kotlin 这边把内容整份推过去、接住要做的事; 页面嵌在页面导航那一页里 (ui-tv 的 TouchSubscriptionListNative)。
 * 只有 iOS 有 ([platformSubscriptionList] 非 null, Swift 起来时设); 别处为 null, 照旧用 Compose 画的那一页。
 */
interface PlatformSubscriptionList {
    /** 建一页 (固定的字 [strings]), 要做的事报给 [listener] */
    fun makePage(strings: PlatformSubscriptionListStrings, listener: PlatformSubscriptionListListener): PlatformSubscriptionListPage
}

/** 建出来的一页 */
interface PlatformSubscriptionListPage {
    /** 嵌进页面导航的那个 UIViewController */
    val controller: Any

    /** 此刻的内容 (整份; 有变化就再推一次, 列表按差异更新) */
    fun setContent(content: PlatformSubscriptionListContent)

    /** 页面的底色 ([argb]: Color.toArgb 的整数), 同应用里别的卡片页; 没给过时是系统的页面底 */
    fun setPageBackground(argb: Int)

    /** 底下要让开多高 (pt): 手机上是底栏连同常驻条, 末行才滚得出来 */
    fun setBottomInset(points: Double)

    /** 进出多选 (返回手势先退出多选; 平常由页面自己的按钮进出) */
    fun setEditing(editing: Boolean)

    /** 点了状态栏: 列表滚回最上面 */
    fun scrollToTop()
}

/** 页面上要 Kotlin 做的事 */
interface PlatformSubscriptionListListener {
    /** 导航栏左边的返回 */
    fun onBack()

    /** 点了一行或它的预览: 进这一部的详情 */
    fun onOpen(subjectId: Int)

    /** 取消订阅这几部: 多选后批量的页面已经问过 ([confirmed]), 左滑一部的没有 */
    fun onUnsubscribe(subjectIds: List<Int>, confirmed: Boolean)

    /** 下拉刷新: 刷完调 [done] */
    fun onRefresh(done: PlatformSubscriptionListDone)

    /** 「通知已关闭」上点了「去设置打开」 */
    fun onOpenNotificationSettings()

    /** 进出了多选 */
    fun onEditingChanged(editing: Boolean)
}

/** 下拉刷新做完了 */
interface PlatformSubscriptionListDone {
    fun onDone()
}

/**
 * 一行: 订着的一部 ([subjectId]), 番名 [title], 第二行 [detail] (下一集什么时候 / 已完结 · 共 N 集), 有没看的集时 [unwatched] (「3 集未看」),
 * 封面 [coverUrl] (按行里的大小取的小图), 要打码时 [obscured]; [menuKey] 是它在卡片菜单里的编号 (PhoneCardMenuSource 的 key: 菜单、预览、拖出去都照它取);
 * [searchNames] 是搜索框认的名字 (中文名、原名、别名), 在这一页里就地筛; [downloadingOnTv] 电视上开着它的自动下载 (多选取消前要写明)。
 */
class PlatformSubscriptionListRow(
    val subjectId: Int,
    val title: String,
    val detail: String,
    val unwatched: String?,
    val coverUrl: String,
    val obscured: Boolean,
    val menuKey: String,
    val searchNames: List<String>,
    val downloadingOnTv: Boolean,
)

/** 一组 (连载中 / 已完结): [key] 认这一组, [title] 组名 */
class PlatformSubscriptionListSection(
    val key: String,
    val title: String,
    val rows: List<PlatformSubscriptionListRow>,
)

/** 「通知已关闭」那一条: 标题、说明、按钮 */
class PlatformSubscriptionListNotice(
    val title: String,
    val body: String,
    val button: String,
)

/**
 * 这一页此刻的样子: 标题 [title] (导航栏的标题), 几组 [sections], 最后一段说明 [footer]; 一部都没订时 [sections] 为空, 显示 [emptyTitle] 与 [footer]。
 * 系统里这个应用的通知关着时 [notificationsOff] 有值。
 */
class PlatformSubscriptionListContent(
    val title: String,
    val sections: List<PlatformSubscriptionListSection>,
    val footer: String,
    val emptyTitle: String,
    val notificationsOff: PlatformSubscriptionListNotice?,
)

/**
 * 页面上固定的字 (按界面语言): 左滑的「取消订阅」[unsubscribe]、右滑的「播放」[play]、「⋯」的读屏名 [more]、批量取消前问的那句 —— 一部时 [confirmOne] (番名处写 `{}`)、
 * 几部时 [confirmMany] (部数处写 `{}`), 下面的说明 [confirmBody] 与 [cancel], 所选的里有电视上开着自动下载的时说明后面接一段:
 * 只选了一部时 [confirmOnTv], 几部时 [confirmSomeOnTv] (其中有几部的部数处写 `{}`); 多选时标题的「已选择 {} 部」[selected];
 * 导航栏按钮的读屏名: 返回 [back]、进多选 [select]、退出多选 [exitSelection]、全选 [selectAll]。搜索框与「无结果」的字是系统的。
 */
class PlatformSubscriptionListStrings(
    val unsubscribe: String,
    val play: String,
    val more: String,
    val confirmOne: String,
    val confirmMany: String,
    val confirmBody: String,
    val confirmOnTv: String,
    val confirmSomeOnTv: String,
    val cancel: String,
    val selected: String,
    val back: String,
    val select: String,
    val exitSelection: String,
    val selectAll: String,
)

/** iOS 起来时由 Swift 设; 别处为 null */
var platformSubscriptionList: PlatformSubscriptionList? = null
