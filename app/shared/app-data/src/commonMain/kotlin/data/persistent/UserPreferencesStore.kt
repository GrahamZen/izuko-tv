/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.persistent

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.byteArrayPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.him188.ani.app.domain.profile.UserProfile

/**
 * 几个用户共用一个文件的 Preferences ([store]) 里 [profile] 自己的那部分: 键存成 [UserProfile.keyPrefix] 加原来的键, 读写都看不到别人的.
 * 1 号用户的键没有前缀, 直接用 [store] (见 [of]).
 */
internal class UserPreferencesStore private constructor(
    private val store: DataStore<Preferences>,
    private val prefix: String,
) : DataStore<Preferences> {
    override val data: Flow<Preferences> = store.data.map { it.ownedBy(prefix) }.distinctUntilChanged()

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        store.updateData { all ->
            val next = transform(all.ownedBy(prefix))
            all.toMutablePreferences().apply {
                removeAllOf(prefix)
                for ((key, value) in next.asMap()) setNamed(prefix + key.name, value)
            }
        }.ownedBy(prefix)

    companion object {
        fun of(store: DataStore<Preferences>, profile: UserProfile): DataStore<Preferences> =
            if (profile.isPrimary) store else UserPreferencesStore(store, profile.keyPrefix)
    }
}

/** 键以 [prefix] 开头的那几条, 键去掉它 */
internal fun Preferences.ownedBy(prefix: String): Preferences = mutablePreferencesOf().also { own ->
    for ((key, value) in asMap()) if (key.name.startsWith(prefix)) own.setNamed(key.name.removePrefix(prefix), value)
}

/** 去掉键以 [prefix] 开头的那几条 */
internal fun MutablePreferences.removeAllOf(prefix: String) {
    asMap().keys.filter { it.name.startsWith(prefix) }.forEach { remove(it) }
}

/** 按名字写一条; [value] 是从另一份 [Preferences] 读出来的 (类型就那几种) */
@Suppress("UNCHECKED_CAST")
internal fun MutablePreferences.setNamed(name: String, value: Any) {
    when (value) {
        is String -> set(stringPreferencesKey(name), value)
        is Boolean -> set(booleanPreferencesKey(name), value)
        is Int -> set(intPreferencesKey(name), value)
        is Long -> set(longPreferencesKey(name), value)
        is Float -> set(floatPreferencesKey(name), value)
        is Double -> set(doublePreferencesKey(name), value)
        is Set<*> -> set(stringSetPreferencesKey(name), value as Set<String>)
        is ByteArray -> set(byteArrayPreferencesKey(name), value)
    }
}
