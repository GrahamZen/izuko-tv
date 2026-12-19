/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.facts

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import me.him188.ani.app.data.models.preference.CloudDriveAccount

/**
 * 网盘此刻登录着没有 (订阅照它定查不查那个网盘的源, 见 [QuerySource.signedOut]).
 *
 * @param accounts 网盘的账号 (变了就发); 没有配置这个网盘为 null: 当登录着 (它的源本来就答没有)
 * @param expired 登录过期的网盘 (查询时网盘说要重新登录的, 见 QueryHolds.drivesNeedingLogin)
 */
internal class DriveSignIns(
    private val accounts: (driveId: String) -> Flow<CloudDriveAccount?>,
    private val expired: Flow<Set<String>>,
) {
    /** [driveIds] 里没登录的 (没有账号, 或登录过期) */
    fun signedOut(driveIds: Set<String>): Flow<Set<String>> {
        if (driveIds.isEmpty()) return flowOf(emptySet())
        val missing = combine(driveIds.map { id -> accounts(id).map { account -> id.takeIf { account?.isLoggedIn == false } } }) { it.filterNotNull().toSet() }
        return combine(missing, expired) { without, expired -> without + driveIds.filter { it in expired } }.distinctUntilChanged()
    }

    /** [driveIds] 里有一个登录上了就发一次: 没登录的登上了, 或登录过期的换了登录信息. 收集时已经登录着的不算, 别的网盘的账号变了、登录着的换 Cookie 也不算.
     * 过期的记号去掉了才发: 发的时候 [signedOut] 里已经没有它, 照这一下补查的问得到这个网盘 */
    fun signIns(driveIds: Set<String>): Flow<Unit> = merge(*driveIds.map(::signInsOf).toTypedArray())

    private fun signInsOf(driveId: String): Flow<Unit> = flow {
        // 用不了的那份登录信息: 没登录时是空的, 登录过期时是过期的那份; 登录着为 null
        var unusable: String? = null
        combine(accounts(driveId), expired.map { driveId in it }.distinctUntilChanged()) { account, expired -> account to expired }.collect { (account, expired) ->
            val login = account?.let { "${it.username}\n${it.password}\n${it.cookie}".trim() }.orEmpty()
            val before = unusable
            when {
                account?.isLoggedIn != true -> unusable = if (account == null) null else ""
                expired -> if (before == null) unusable = login
                before != null && login != before -> {
                    unusable = null
                    emit(Unit)
                }
            }
        }
    }
}
