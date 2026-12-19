/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.SubscribeConfirms
import me.him188.ani.app.domain.subscription.SubscribeDefaults

/*
 * 订阅调试接口 (`api/debug/subscribe...`) 的表单: 解析与校验, 以及打开哪一支流程.
 * 值不对的抛 [IllegalArgumentException] (说明哪一项不对), 接口回 `ok:false` 与这句话, 什么都不改.
 */

/** 开关: `1` / `true` 为开, `0` / `false` 为关 (不分大小写); 没给为 null */
internal fun remoteFlag(value: String?): Boolean? = when (value?.trim()?.lowercase()) {
    null -> null
    "1", "true" -> true
    "0", "false" -> false
    else -> throw IllegalArgumentException("开关只认 1 / 0 / true / false: $value")
}

/**
 * 一栏关键字: 按换行与逗号切开, 写成 `/…/` 的正则整个算一项 (里面的逗号不切, 如 `/S0[12]{1,2}/`); 去掉首尾空白与空项.
 */
internal fun remoteKeywords(text: String): List<String> {
    val items = mutableListOf<String>()
    val current = StringBuilder()
    var inRegex = false
    var escaped = false
    fun flush() {
        current.toString().trim().takeIf { it.isNotEmpty() }?.let { items += it }
        current.clear()
        inRegex = false
        escaped = false
    }
    for (char in text) {
        when {
            char == '\n' -> flush()
            char == ',' && !inRegex -> flush()
            else -> {
                // 一项以 / 开头就是正则, 到下一个没转义的 / 为止
                when {
                    escaped -> escaped = false
                    inRegex && char == '\\' -> escaped = true
                    char == '/' && current.isBlank() -> inRegex = true
                    char == '/' && inRegex -> inRegex = false
                }
                current.append(char)
            }
        }
    }
    flush()
    return items
}

/** 一类作品的默认设置 ([DownloadMode]): `off` / `auto` (不分大小写), 别的字不认. 没给为 null. */
internal fun remoteDownloadModeOf(name: String, value: String?): DownloadMode? {
    value ?: return null
    return DownloadMode.entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) }
        ?: throw IllegalArgumentException("$name 只认 ${DownloadMode.entries.joinToString(" / ") { it.name.lowercase() }}: $value")
}

/**
 * 表单里默认设置怎么改: 连载中那一类 `unfinished.mode=off|auto` (不下载 / 自动下载), 已完结那一类 `finished.mode`;
 * 没给的不变, 都没给为 null (不改).
 */
internal fun remoteDefaultsChange(form: Map<String, String>): ((SubscribeDefaults) -> SubscribeDefaults)? {
    val changes = listOf(false, true).mapNotNull { finished ->
        val key = if (finished) "finished.mode" else "unfinished.mode"
        remoteDownloadModeOf(key, form[key])?.let { finished to it }
    }.ifEmpty { return null }
    return { current -> changes.fold(current) { defaults, (finished, mode) -> defaults.with(finished, mode) } }
}

/**
 * `api/debug/subscribe/set` 里「操作前确认」那几项怎么改: [all] (`confirm`) 几类一起, [unsubscribe] / [delete]
 * (`confirm.unsubscribe` / `confirm.delete`) 各管一类, 同时给了的单类的盖过 [all]; 都没给为 null (不改).
 */
internal fun remoteConfirmsChange(
    all: Boolean?,
    unsubscribe: Boolean?,
    delete: Boolean?,
): ((SubscribeConfirms) -> SubscribeConfirms)? {
    if (all == null && unsubscribe == null && delete == null) return null
    return { current ->
        val base = when (all) {
            true -> SubscribeConfirms.All
            false -> SubscribeConfirms.None
            null -> current
        }
        base.copy(
            unsubscribe = unsubscribe ?: base.unsubscribe,
            delete = delete ?: base.delete,
        )
    }
}

/** `api/debug/subscribe/open` 打开哪一支 */
internal sealed interface RemoteSubscribeOpen {
    /** 点「订阅」(`subscribe`): 弹订阅弹窗 */
    data class Subscribe(val subjectId: Int) : RemoteSubscribeOpen

    /** 取消订阅 (`unsubscribe`): 确认照设置 */
    data class Unsubscribe(val subjectId: Int) : RemoteSubscribeOpen

    /** 订阅详情那一页 (详情页收藏钮菜单里的「订阅详情」) */
    data class Detail(val subjectId: Int) : RemoteSubscribeOpen

    /** 订阅详情的「下载管理」(下载弹窗) */
    data class Downloads(val subjectId: Int) : RemoteSubscribeOpen

    /** 订阅详情的「订阅设置」*/
    data class Settings(val subjectId: Int) : RemoteSubscribeOpen

    /** 不弹窗订上 (系统主屏上的添加) */
    data class ByDefault(val subjectId: Int) : RemoteSubscribeOpen

    /** 引导 (订阅页空页的「开始使用」) */
    data object Onboarding : RemoteSubscribeOpen
    data class Rejected(val message: String) : RemoteSubscribeOpen
}

/**
 * `api/debug/subscribe/open` 的表单打开哪一支, 同电视上的入口: 这部作品没订阅时菜单里是「订阅」(`subscribe`), 订阅着时「订阅」打勾
 * (再点是取消订阅 `unsubscribe`) 并多「订阅详情」(`detail`: 订阅详情那一页) ([subscribed] = 订阅着); 不弹窗订上 (`default`) 同系统主屏上的添加.
 * 订阅详情的下载弹窗 (`downloads`)、订阅设置 (`settings`) 订没订阅都能开. 打不开的给出原因 ([RemoteSubscribeOpen.Rejected]).
 */
internal fun remoteSubscribeOpenOf(form: Map<String, String>, subscribed: Boolean): RemoteSubscribeOpen {
    val subjectId = form["subject"]?.toIntOrNull()
    val what = form["what"].orEmpty()
    if (what != "onboarding" && subjectId == null) return RemoteSubscribeOpen.Rejected("要给 subject")
    val action = when (what) {
        "subscribe", "unsubscribe", "detail" -> what
        "default" -> return if (subscribed) RemoteSubscribeOpen.Rejected("$subjectId 已经订阅着") else RemoteSubscribeOpen.ByDefault(checkNotNull(subjectId))
        "downloads" -> return RemoteSubscribeOpen.Downloads(checkNotNull(subjectId))
        "settings" -> return RemoteSubscribeOpen.Settings(checkNotNull(subjectId))
        "onboarding" -> return RemoteSubscribeOpen.Onboarding

        else -> return RemoteSubscribeOpen.Rejected("what 只认 subscribe / unsubscribe / detail / downloads / settings / default / onboarding: $what")
    }
    checkNotNull(subjectId)
    return when {
        action == "subscribe" && subscribed -> RemoteSubscribeOpen.Rejected("$subjectId 已经订阅着: 菜单里「订阅」打着勾")
        action != "subscribe" && !subscribed -> RemoteSubscribeOpen.Rejected("$subjectId 没有订阅: 菜单里只有「订阅」")
        action == "subscribe" -> RemoteSubscribeOpen.Subscribe(subjectId)
        action == "detail" -> RemoteSubscribeOpen.Detail(subjectId)
        else -> RemoteSubscribeOpen.Unsubscribe(subjectId)
    }
}
