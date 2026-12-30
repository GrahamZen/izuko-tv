/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import me.him188.ani.app.data.persistent.JsonFileCache
import me.him188.ani.app.domain.foundation.GitHubFileSources
import me.him188.ani.app.domain.foundation.RemoteFetch
import me.him188.ani.app.domain.foundation.RepoFile
import me.him188.ani.app.domain.foundation.RepoFileStamp
import me.him188.ani.app.domain.foundation.RepoFileSync
import me.him188.ani.app.domain.foundation.RepoFileUpdates
import me.him188.ani.app.platform.RemoteAppConfig
import me.him188.ani.app.platform.currentAniBuildConfig
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.hours

/**
 * 加密的应用配置的最新一份 (交流群、弹弹 play 凭据、TMDB token, 见 [RemoteAppConfig]): 本仓库清单分支上的 `app-config.txt`
 * (密文, 格式见 [SealedText]), 用编进包里的钥匙 ([appConfigKey][me.him188.ani.app.platform.AniBuildConfig.appConfigKey]) 解开后
 * 交给 [RemoteAppConfig.remote]. 要换哪一项只改那份密文, 不用发版.
 *
 * - 启动时先把存下的那份交出去, 再问它变了没有, 变了才取 (什么时候问见 [RepoFileSync]). 接口问不了的设备每 [DIRECT_INTERVAL] 直接取一次
 *   —— 换掉的凭据尽快送到正在用的电视;
 * - 都取不到、取到的解不开 (钥匙换过、文件坏了) 就接着用存下的或编包时内置的;
 * - 包里没有钥匙 (没配的构建) 时什么都不做.
 */
class RemoteAppConfigRepository(
    /** 存最近一次取到的密文 (丢了只是再取一次). */
    file: SystemPath,
    updates: RepoFileUpdates,
    scope: CoroutineScope,
    private val key: String = currentAniBuildConfig.appConfigKey,
    private val repository: String = currentAniBuildConfig.projectRepository,
) {
    private val logger = logger<RemoteAppConfigRepository>()
    private val cache = JsonFileCache(file, SavedAppConfig.serializer())
    private val sync = CompletableDeferred<RepoFileSync<String>?>()

    /** 现在用着的那份来自文件的哪一版; 没有存下的、或存下的解不开为 null (马上取). */
    @Volatile
    private var stamp: RepoFileStamp? = null

    /** 存下的那份密文. */
    @Volatile
    private var token: String = ""

    init {
        if (key.isNotEmpty()) {
            scope.launch {
                // 先交出存下的那份, 再开始取: 反过来的话新取到的可能被后交的旧的盖掉
                cache.read()?.let { saved ->
                    token = saved.token
                    if (publish(saved.token)) stamp = saved.stamp
                }
                sync.complete(
                    RepoFileSync(
                        name = PATH,
                        file = { RepoFile(repository, PATH, GitHubFileSources.LISTS_BRANCH) },
                        updates = updates,
                        scope = scope,
                        directEvery = DIRECT_INTERVAL,
                        held = { stamp },
                        // 能用包里的钥匙解开才算
                        accept = { candidate ->
                            candidate.bytes.decodeToString().trim().takeIf { SealedAppConfig.open(it, key) != null } ?: RemoteFetch.reject("cannot open")
                        },
                        store = ::store,
                    ),
                )
            }
        } else {
            sync.complete(null)
        }
    }

    /** 现在就问一次 (通知中心的「刷新」); 确认是最新的 (或这个构建没有钥匙、不用取) 为 true. */
    suspend fun refreshNow(): Boolean = sync.await()?.refreshNow() ?: true

    private fun publish(token: String): Boolean {
        val config = SealedAppConfig.open(token, key)
        if (config == null) {
            logger.warn { "app config: saved copy can't be opened with the bundled key, keeping the bundled values" }
            return false
        }
        RemoteAppConfig.remote.value = config
        return true
    }

    /** 存下并交出去; [fetched] 为 null = 没变, 只更新记录. */
    private suspend fun store(fetched: String?, stamp: RepoFileStamp) {
        val current = fetched ?: token
        cache.write(SavedAppConfig(current, stamp))
        token = current
        this.stamp = stamp
        if (fetched != null) {
            publish(fetched)
            logger.info { "app config updated" }
        }
    }

    private companion object {
        const val PATH = "app-config.txt"
        val DIRECT_INTERVAL = 1.hours
    }
}

@Serializable
private class SavedAppConfig(
    val token: String,
    val stamp: RepoFileStamp? = null,
)

/** 应用配置的明文是逐行的 `名字=值`; 密文格式见 [SealedText]. */
internal object SealedAppConfig {
    /** 解开 [token] 得到各项; 格式不对、钥匙不对、被改过时为 `null`. */
    fun open(token: String, key: String): Map<String, String>? =
        SealedText.open(token, key, SealedText.Purpose.APP_CONFIG)?.let { SealedText.lines(it).toMap() }
}
