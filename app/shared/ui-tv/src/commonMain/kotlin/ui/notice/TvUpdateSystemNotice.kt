/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.network.GitHubDownloadMirrors
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.foundation.HttpClientProvider
import me.him188.ani.app.domain.foundation.get
import me.him188.ani.app.platform.BackgroundRefresh
import me.him188.ani.app.platform.SystemNotification
import me.him188.ani.app.platform.SystemNotifier
import me.him188.ani.app.platform.currentAniBuildConfig
import me.him188.ani.app.ui.update.NewVersion
import me.him188.ani.app.ui.update.UpdateChecker
import me.him188.ani.app.ui.update.UpdatePromptState
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.readText
import me.him188.ani.utils.io.writeText
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import org.koin.mp.KoinPlatform
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/**
 * 应用自己有新版本时发系统通知 (见 docs/contributing/code/notices.md 7.1). 与 [TvSystemNotices] 转发的那几种不同: 前台检查更新的那一层
 * ([UpdatePromptState]) 不在前台时不查, 所以后台刷新时由它自己查、自己发, 不经通知列表.
 *
 * - 后台刷新 ([BackgroundRefresh]) 叫醒时查, 查成之后 [CHECK_INTERVAL] 内不再查; 「系统通知」与「自动检查更新」([enabled]) 都开着才查.
 * - 每个版本只告诉一次: 发过系统通知的、应用在前台时已经列在通知里的, 都算告诉过 ([UpdateNoticeRecord.version], 存在 [file] 里).
 * - 回到应用就撤掉系统通知: 新版本那条在应用的通知里列着 ([TvUpdateNotice]). 点开它打开通知弹窗, 停在那一条 (见 [awaitListed]).
 *
 * @param latest 查最新的可用版本, 没有新的为 null, 连不上抛异常
 */
internal class TvUpdateSystemNotice(
    private val notifier: SystemNotifier,
    private val file: SystemPath,
    private val enabled: suspend () -> Boolean,
    private val latest: suspend () -> NewVersion?,
    private val title: suspend (NewVersion) -> String = { TvUpdateNotice.titleOf(it.name) },
    private val now: () -> Long = ::currentTimeMillis,
) {
    private val lock = Mutex()
    private var record = runCatching { file.readText() }.getOrNull()?.let(UpdateNoticeRecord::decode) ?: UpdateNoticeRecord()

    /** 后台刷新时调: 该查就查, 有没告诉过的新版本就发. 回一句给后台刷新的记录. */
    suspend fun check(): String = lock.withLock {
        when {
            notifier.appActive.value -> return "app active"
            !enabled() -> return "off"
            !record.isDue(now()) -> return "checked recently"
        }
        val version = latest()
        save(record.copy(checkedAt = now()))
        when {
            version == null -> "up to date"
            version.name == record.version -> "${version.name} already told"
            // 查的时候回到了应用: 前台那一层自己查、自己列
            notifier.appActive.value -> "app active"
            else -> {
                withdraw()
                notifier.post(
                    SystemNotification(
                        id = idOf(version.name),
                        title = title(version),
                        body = TvUpdateNotice.summaryOf(version),
                        group = TvUpdateNotice.id,
                        payload = TvUpdateNotice.keyOf(version.name),
                    ),
                )
                save(record.copy(version = version.name))
                "posted ${version.name}"
            }
        }
    }

    /** 应用在前台时: 撤掉系统通知, 列在通知里的那一版记成告诉过. 一直挂着. */
    suspend fun watchForeground(listed: Flow<NewVersion?>) {
        combine(listed, notifier.appActive, ::Pair).collect { (version, active) ->
            if (!active) return@collect
            lock.withLock {
                withdraw()
                if (version != null && version.name != record.version) save(record.copy(version = version.name))
            }
        }
    }

    private fun withdraw() {
        record.version?.let { notifier.remove(listOf(idOf(it))) }
    }

    private fun save(value: UpdateNoticeRecord) {
        record = value
        runCatching { file.writeText(value.encode()) }
    }

    companion object {
        /** 一天查一次; 比一天短一点, 系统每天叫醒的时刻早晚不一时不会隔一天漏一天 */
        val CHECK_INTERVAL = 20.hours

        /** 点开时等应用查到新版本最多这么久 */
        private val LISTED_TIMEOUT = 10.seconds

        private val logger = logger<TvUpdateSystemNotice>()

        /** 每个版本一个 id: 点开过的按 id 记着不再处理第二次 (见 AndroidSystemNotifier.handleIntent) */
        internal fun idOf(version: String): String = "${TvUpdateNotice.id}:$version"

        /** 启动时接上 (见 [TvSystemNotices.start]), 记录存在 [file]. */
        fun start(notifier: SystemNotifier, file: SystemPath, scope: CoroutineScope) {
            val koin = KoinPlatform.getKoin()
            val settings = koin.get<SettingsRepository>()
            val checker by lazy { UpdateChecker(koin.get<HttpClientProvider>().get(), koin.get<GitHubDownloadMirrors>()::sourcesOf) }
            val notice = TvUpdateSystemNotice(
                notifier, file,
                enabled = { TvSystemNotices.enabled.first() && settings.updateSettings.flow.first().autoCheckUpdate },
                latest = { checker.checkLatestVersion(settings.updateSettings.flow.first().releaseClass) },
            )
            // 放在后一段: 查不通时一个个试镜像可能用完这一次叫醒的时间, 不挡着取反馈的回复与发别的通知
            BackgroundRefresh.register(BackgroundRefresh.Job("update", BackgroundRefresh.Stage.Notify) { notice.check() })
            scope.launch { notice.watchForeground(UpdatePromptState.newVersion) }
        }

        /**
         * 点开了 [key] 那条系统通知、要打开通知弹窗之前: 是新版本的就等应用查到、列出来 (冷启动时还在查; 应用在后台待着时让它现在查).
         * 说的就是正在用的这一版 (已经更新过了) 时回 false, 不用打开.
         */
        suspend fun awaitListed(key: String): Boolean {
            val version = TvUpdateNotice.versionOf(key) ?: return true
            if (version == currentAniBuildConfig.versionName) return false
            if (UpdatePromptState.newVersion.value == null) {
                TvNoticeRefresh.appUpdate?.takeIf { !it.isChecking }?.startCheckLatestVersion(null)
            }
            val listed = withTimeoutOrNull(LISTED_TIMEOUT) {
                TvNotices.shown.filterNotNull().first { list -> list.any { it.kind === TvUpdateNotice } }
            }
            if (listed == null) logger.info { "Opened from the system notification of $version, but no new version is listed" }
            return true
        }
    }
}

/**
 * @param checkedAt 后台上次查成的时刻
 * @param version 告诉过用户的最近一个新版本
 */
internal data class UpdateNoticeRecord(val checkedAt: Long = 0, val version: String? = null) {
    /** 该查了没有 (时钟往回调过、记着的时刻在将来时也查) */
    fun isDue(now: Long): Boolean = now - checkedAt !in 0 until TvUpdateSystemNotice.CHECK_INTERVAL.inWholeMilliseconds

    fun encode(): String = "$checkedAt\n${version.orEmpty()}"

    companion object {
        fun decode(text: String): UpdateNoticeRecord? {
            val lines = text.lines()
            return UpdateNoticeRecord(lines[0].toLongOrNull() ?: return null, lines.getOrNull(1)?.takeIf { it.isNotBlank() })
        }
    }
}
