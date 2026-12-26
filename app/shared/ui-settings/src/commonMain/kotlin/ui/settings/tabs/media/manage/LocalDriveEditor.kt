/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveProtocol
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveRegistry
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveService
import me.him188.ani.app.domain.mediasource.clouddrive.WebDav
import me.him188.ani.app.domain.mediasource.clouddrive.WebDavSources
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_settings_webdav_url_invalid
import me.him188.ani.app.ui.lang.webdav_manage_deleted
import me.him188.ani.app.ui.lang.webdav_manage_folder_added
import me.him188.ani.app.ui.lang.webdav_manage_folder_already
import me.him188.ani.app.ui.lang.webdav_manage_folder_removed
import me.him188.ani.app.ui.lang.webdav_manage_logged_out
import me.him188.ani.app.ui.lang.webdav_manage_not_found
import me.him188.ani.app.ui.lang.webdav_manage_saved
import me.him188.ani.app.ui.lang.webdav_manage_saved_login_failed
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.time.Duration.Companion.seconds

/**
 * 改自己加的 WebDAV 服务器或本地文件夹: 名字与地址、媒体文件夹、往下找几层、退出登录、删除. 改的是它的数据源 ([WebDavSources]),
 * 改完等网盘列表换上新的那份. 同一时刻只做一件 ([busy]).
 */
@Stable
internal class LocalDriveEditor(
    val service: CloudDriveService,
    private val manager: MediaSourceManager,
    private val registry: CloudDriveRegistry,
    private val scope: CoroutineScope,
    private val toast: (String) -> Unit,
) {
    /** 此刻的协议. 网盘列表换协议时沿用同一个服务对象, 不会重发列表, 所以改完记在这里 */
    var protocol: CloudDriveProtocol by mutableStateOf(service.protocol)
        private set

    var busy: Boolean by mutableStateOf(false)
        private set

    fun addFolder(fid: String) = run {
        if (fid in protocol.library.folders) return@run toast(getStringOffMain(Lang.webdav_manage_folder_already))
        if (updateFolders { it + fid }) toast(getStringOffMain(Lang.webdav_manage_folder_added))
    }

    fun removeFolder(fid: String) = run {
        if (updateFolders { it - fid }) toast(getStringOffMain(Lang.webdav_manage_folder_removed))
    }

    fun setDepth(depth: Int) = run { update { it.copy(library = it.library.copy(depth = depth)) } }

    /** 改名字与地址 (本地文件夹没有地址); 改了 WebDAV 向服务器核对一次, 地址或账号不对时当场说. 存下了调 [onSaved]. */
    fun save(name: String, url: String?, onSaved: () -> Unit) = run {
        val updated = try {
            update { p ->
                val renamed = p.copy(name = name.trim().ifEmpty { p.name })
                if (url.isNullOrBlank()) renamed else WebDavSources.withServer(renamed, url.trim())
            }
        } catch (_: IllegalArgumentException) {
            return@run toast(getStringOffMain(Lang.touch_settings_webdav_url_invalid))
        }
        if (!updated) return@run
        onSaved()
        val problem = if (protocol.isWebDav) loginProblem() else null
        toast(if (problem == null) getStringOffMain(Lang.webdav_manage_saved) else getStringOffMain(Lang.webdav_manage_saved_login_failed, problem))
    }

    fun logout() = run {
        service.logout()
        toast(getStringOffMain(Lang.webdav_manage_logged_out))
    }

    fun delete() = run {
        service.logout()
        WebDavSources.remove(manager, service.driveId)
        toast(getStringOffMain(Lang.webdav_manage_deleted, protocol.name))
    }

    fun folderPath(fid: String): String = if (protocol.isLocalFolder) service.localFolderPathOf(fid) else WebDav.displayPath(protocol, fid)

    private suspend fun loginProblem(): String? = try {
        service.listForPicking(service.rootFolderId)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: e::class.simpleName.orEmpty()
    }

    private suspend fun updateFolders(transform: (List<String>) -> List<String>): Boolean =
        update { it.copy(library = it.library.copy(folders = transform(it.library.folders).distinct())) }

    /** 找不到它的数据源时提示并返回 false */
    private suspend fun update(transform: (CloudDriveProtocol) -> CloudDriveProtocol): Boolean {
        var expected: CloudDriveProtocol? = null
        if (!WebDavSources.update(manager, service.driveId) { transform(it).also { new -> expected = new } }) {
            toast(getStringOffMain(Lang.webdav_manage_not_found))
            return false
        }
        val applied = withTimeoutOrNull(APPLY_TIMEOUT) {
            while (registry.drives.value?.firstOrNull { it.driveId == service.driveId }?.protocol != expected) delay(100)
        }
        if (applied == null) logger.warn { "Drive ${service.driveId} did not get its new protocol in $APPLY_TIMEOUT" }
        expected?.let { protocol = it }
        return true
    }

    private fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } finally {
                busy = false
            }
        }
    }

    private companion object {
        val APPLY_TIMEOUT = 5.seconds
        val logger = logger<LocalDriveEditor>()
    }
}
