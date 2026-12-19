/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android.tv

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import me.him188.ani.R
import me.him188.ani.android.activity.MainActivity
import me.him188.ani.app.domain.subscription.schedule.TorrentServiceRevive
import me.him188.ani.app.domain.torrent.service.AniTorrentService
import me.him188.ani.app.domain.torrent.service.TorrentServiceStartGate
import me.him188.ani.app.ui.remote.TvBackgroundServices
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 订阅要着 BT 服务却一直没连上时 (见 app-data 的 `reviveBtWhileStuck`) 再起一次 BT 服务.
 *
 * BT 服务在独立进程里, 应用在后台时只能用 `startForegroundService` 起, 进程冷启动超过 10 秒没变成前台服务就被系统杀掉;
 * 应用这边的连接在等服务起来的那条广播, 等不到会照自己的节奏再起几次 (`TorrentServiceStartupRetry`), 起满就只等着; 这里在订阅要着 BT 时
 * 再用 `startService` 起 (没有 10 秒的死线), 两边经同一道门 (`TorrentServiceStartGate`), 不叠着起:
 * 服务起来时发出那条广播, 等着的连接收到后接着绑上. 只在 [TvBackgroundServices.startsBtServiceNow] 允许时起
 * (界面在前台, 或安卓 11 及以下而常驻服务在跑); 系统照样不让时什么都不做, 等下一次.
 */
internal class AndroidTorrentServiceRevive(private val context: Context) : TorrentServiceRevive {
    override fun revive(): Boolean {
        val foreground = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        if (!TvBackgroundServices.startsBtServiceNow(Build.VERSION.SDK_INT, RemoteKeepAliveService.running, foreground)) return false
        // 连接那边等启动广播超时也会再起 (TorrentServiceStartupRetry): 同一道门, 刚起过的不叠着起
        if (!TorrentServiceStartGate.Shared.tryClaim(System.currentTimeMillis())) return false
        return try {
            context.startService(torrentServiceIntent(context)) != null
        } catch (e: IllegalStateException) {
            logger.info { "Torrent service revive refused in the background: $e" }
            false
        } catch (e: SecurityException) {
            logger.info { "Torrent service revive refused: $e" }
            false
        }
    }

    private companion object {
        val logger = logger<AndroidTorrentServiceRevive>()
    }
}

/** 起 BT 服务的 Intent: 同应用自己起它时一样带上通知的文字、图标与点通知打开的界面 */
private fun torrentServiceIntent(context: Context): Intent =
    Intent(context, AniTorrentService.actualServiceClass).apply {
        putExtra("app_name", R.string.app_name)
        putExtra("app_service_title_text_idle", R.string.app_service_title_text_idle)
        putExtra("app_service_title_text_working", R.string.app_service_title_text_working)
        putExtra("app_service_content_text", R.string.app_service_content_text)
        putExtra("app_service_stop_text", R.string.app_service_stop_text)
        putExtra("app_icon", R.mipmap.ic_launcher)
        putExtra("open_activity_intent", Intent(context, MainActivity::class.java))
    }

private val reviveInstalled = AtomicBoolean(false)

/** 把 [AndroidTorrentServiceRevive] 经 Koin 交给订阅 (订阅用到时才取); 常驻服务起来、界面起来时各调一次, 重复调没有副作用 */
internal fun installTorrentServiceRevive(context: Context) {
    if (reviveInstalled.getAndSet(true)) return
    val app = context.applicationContext
    loadKoinModules(module { single<TorrentServiceRevive> { AndroidTorrentServiceRevive(app) } })
}
