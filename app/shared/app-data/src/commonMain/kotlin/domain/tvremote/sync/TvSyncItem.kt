/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import me.him188.ani.app.domain.tvremote.TvSyncIdentity

/*
 * 手机与电视之间同步设置一类的内容 (docs/contributing/code/tv-sync.md「观看数据以外的内容」): 能勾选的几项、两边传的数据。
 * 每一项拆成一条一条 (一条屏蔽词、一个数据源、一组设置…), 每条带着「什么时候改成这样的」, 传到哪台都是它; 手机读来电视的, 与自己的合并 (见 mergeTvSync),
 * 要改的各写各的。电视只管读出来、照手机说的写。
 */

/**
 * 能勾选的同步内容; [code] 是存盘与传输用的名字, [defaultOn] = 第一次打开那一页时勾着,
 * [shared] = 一台设备上的几个用户共用一份 (别的每人一份, 见 docs/contributing/code/user-profiles.md)
 */
enum class TvSyncItem(val code: String, val defaultOn: Boolean = true, val shared: Boolean = false) {
    /** 播放记录, 本地用户的收藏与评分 */
    HISTORY("history"),

    /** 订了哪几部作品; 订阅会自动下载的设备上默认不同步 (见 TvSyncItems.choice) */
    SUBSCRIPTIONS("subscriptions"),
    DANMAKU("danmaku"),

    /** 数据源、弹幕服务器、自己添加的分享 */
    MEDIA_SOURCES("sources", shared = true),
    MEDIA_PREFERENCE("preference"),
    SUBJECT_CHOICES("subjects"),
    PLAYBACK("playback"),
    DRIVE_ACCOUNTS("drives", defaultOn = false, shared = true),
    ;

    companion object {
        /** 第一次打开那一页时勾着的 */
        val defaults: Set<TvSyncItem> = entries.filterTo(LinkedHashSet()) { it.defaultOn }

        /** 观看数据: 走 `api/sync` (见 TvSyncData), 还没开启过也同步; 别的走 `api/sync/items` */
        val watching: Set<TvSyncItem> = setOf(HISTORY, SUBSCRIPTIONS)

        fun ofCodes(codes: Collection<String>): Set<TvSyncItem> = entries.filterTo(LinkedHashSet()) { it.code in codes }
    }
}

/**
 * 一条内容此刻的样子。
 *
 * @property value 内容; 删掉了的是 [JsonNull]
 * @property at 什么时候改成这样的 (改它的那台设备的钟, 比那台上次看到的总要晚); [NEVER_SYNCED] = 这台设备加入同步之前就是这样, 不知道什么时候改的;
 *   [SETTLED] = 两台设备对过, 之后没改过
 * @property untouched 与应用的默认一样, 而且没改过: 另一边改过的话照另一边的
 * @property extra 写的时候要用、但不算「内容变了」的附带数据 (如会自己轮换的登录 Cookie)
 */
@Serializable
data class TvSyncEntry(
    val value: JsonElement = JsonNull,
    val at: Long = NEVER_SYNCED,
    val untouched: Boolean = false,
    val extra: JsonElement? = null,
) {
    val gone: Boolean get() = value is JsonNull

    companion object {
        const val NEVER_SYNCED = 0L
        const val SETTLED = 1L
    }
}

/**
 * 照合并结果写一条; [seenAt] = 合并时看到的那一边的 [TvSyncEntry.at], 写的时候已经不是它 (那边刚又改了) 就跳过, 下一次再合。
 * [forget] = 拿掉这一条, 但不记成删掉 (它是别的账号留在这台设备上的, 这个账号没有删过它)
 */
@Serializable
data class TvSyncWrite(val entry: TvSyncEntry, val seenAt: Long, val forget: Boolean = false)

/** 各项的内容: 项的 [TvSyncItem.code] → 条的键 → 内容 */
typealias TvSyncContents = Map<String, Map<String, TvSyncEntry>>

/** 接口的路径; 请求放在表单字段 `data` 里 (同 `api/sync`) */
const val TV_SYNC_ITEMS_PATH = "api/sync/items"

/**
 * 手机发给电视的, 一次同步先读后写: 没有 [write] 时是读 (回 [items] 那几项的全部内容); 有时照它写, 写完记下 [account] 与
 * 合过的是哪几项 [merged]。[identity] 对不上时什么都不做。
 *
 * @property account 手机上记着的 ([TvSyncAccount]; 写的时候是两边取齐的)
 * @property items 手机上勾着的 ([TvSyncItem.code]); null = 手机上还没选过, 照账号的 [TvSyncAccount.chosen]
 */
@Serializable
data class TvSyncItemsRequest(
    val identity: TvSyncIdentity,
    val account: TvSyncAccount? = null,
    val items: List<String>? = null,
    val write: Map<String, Map<String, TvSyncWrite>>? = null,
    val merged: List<String> = emptyList(),
)

/**
 * 电视回的: 电视上记着的 [account]、手机要的那几项 [items] (电视上的版本不认识的项没有)、其中哪几项此刻是别的账号留下的 [foreign]、
 * 要了但归电视上另一个用户、不能同步的 [others]、对面不是电视而是手机或平板时那台上没勾选的 [declined] ([items] 里都没有它们)、
 * 这几项最后一次变的时刻 [changedAt] (电视的钟, 同 `api/notice` 的 `itemsAt`)。
 * 对不上时 [ok] 为 false, [reason] 同 `api/sync`。
 */
@Serializable
data class TvSyncItemsResponse(
    val ok: Boolean,
    val reason: String? = null,
    val account: TvSyncAccount? = null,
    val items: TvSyncContents = emptyMap(),
    val foreign: List<String> = emptyList(),
    val others: List<String> = emptyList(),
    val declined: List<String> = emptyList(),
    val changedAt: Long = 0,
)
