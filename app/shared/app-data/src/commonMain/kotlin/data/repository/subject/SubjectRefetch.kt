/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.subject

import kotlinx.coroutines.CancellationException

/**
 * 不看新不新鲜, 重取 [key]: 同一个 key 已经有一次在取的就接着等它, 不另发 (见 [StaleKeyedFetcher]). 等来的那一次没带回要的
 * (只取了别的部分、分集没取成、开始于登录以前) 或失败了, 才自己取一次 [fetch].
 *
 * @param arrived 从调用的那一刻起, 要的那几样重新取到过没有
 * @return 取成了 (等来的也算); 自己取的那次抛出的原样往外抛
 */
internal suspend fun <K> StaleKeyedFetcher<K>.joinOrFetch(
    key: K,
    arrived: suspend () -> Boolean,
    fetch: suspend () -> Boolean,
): Boolean {
    while (true) {
        var mine = false
        var fetched = false
        try {
            fetchIfStale(key, isFresh = arrived) {
                mine = true
                fetched = fetch()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (mine) throw e
            continue
        }
        if (mine) return fetched
        if (arrived()) return true
    }
}

/** 这时比 [before] 那会儿重新取到过没有: 分集要, [withSubject] 时条目也要. 跨登录取回来的 (记 0) 不算 */
internal fun CollectionFetchedAt?.renewedSince(before: CollectionFetchedAt?, withSubject: Boolean): Boolean {
    if (this == null) return false
    val episodes = episodesMillis != null && episodesMillis > 0 && episodesMillis != before?.episodesMillis
    val subject = subjectMillis > 0 && subjectMillis != before?.subjectMillis
    return episodes && (subject || !withSubject)
}
