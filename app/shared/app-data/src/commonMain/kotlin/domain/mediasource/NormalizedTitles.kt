/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * [MediaListFilters.removeSpecials] 算过的结果 (同一个原文、同一组开关结果一样): 选源时一部的几千条标题、条目的几个名字要跟每条资源反复比,
 * 每比一次就重新规范化一遍 (几条正则, 安卓上每条都要开一个匹配器); 记下来, 同一个标题只算一次. 全局一份, 几个线程一起用 (订阅分组、播放选源);
 * 至多 [CAPACITY] 条, 最久没用的先清. 算的时候不拿锁, 只在查、记的时候拿.
 */
internal object NormalizedTitles {
    private const val CAPACITY = 8192

    private val lock = SynchronizedObject()

    /** 键: 开关 (一个字符) + 原文; 最久没用的在前 */
    private val cache = LinkedHashMap<String, String>()

    private fun keyOf(string: String, removeWhitespace: Boolean, replaceNumbers: Boolean, removeMarkers: Boolean): String {
        val flags = (if (removeWhitespace) 1 else 0) or (if (replaceNumbers) 2 else 0) or (if (removeMarkers) 4 else 0)
        return ('0' + flags) + string
    }

    /** 记着的结果; 没记过为 null */
    fun cached(string: String, removeWhitespace: Boolean, replaceNumbers: Boolean, removeMarkers: Boolean): String? {
        val key = keyOf(string, removeWhitespace, replaceNumbers, removeMarkers)
        return synchronized(lock) { cache.remove(key)?.also { cache[key] = it } }
    }

    /** 记下算好的 [result] */
    fun put(string: String, removeWhitespace: Boolean, replaceNumbers: Boolean, removeMarkers: Boolean, result: String) {
        val key = keyOf(string, removeWhitespace, replaceNumbers, removeMarkers)
        synchronized(lock) {
            cache[key] = result
            if (cache.size > CAPACITY) cache.remove(cache.keys.first())
        }
    }

    /** 中文数字与罗马数字替换 ([MediaListFilters] 的 allNumbersRegex) 能不能有匹配: 那几个写法都含这几个字里的至少一个 */
    fun mayHaveNumbers(string: String): Boolean = string.any { it in NUMBER_CHARS }

    private const val NUMBER_CHARS = "XIV十九八七六五四三二一"
}
