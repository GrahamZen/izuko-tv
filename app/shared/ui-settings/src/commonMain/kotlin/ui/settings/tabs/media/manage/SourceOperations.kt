/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveRegistry
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveService
import me.him188.ani.app.domain.mediasource.codec.MediaSourceCodecManager
import me.him188.ani.app.domain.mediasource.codec.serializeSubscriptionToString
import me.him188.ani.app.domain.mediasource.instance.MediaSourceSave
import me.him188.ani.app.ui.settings.tabs.media.source.MediaSourcePresentation
import me.him188.ani.app.ui.settings.tabs.media.source.MediaSourcesUsingNewSettings
import me.him188.ani.utils.platform.Uuid

/** 数据源管理里要写库的动作: 各做各的, 不互相取消, 离开页面也做完 ([scope] 是界面之外的). */
internal class SourceOperations(
    private val manager: MediaSourceManager,
    private val codecs: MediaSourceCodecManager,
    private val registry: CloudDriveRegistry,
    private val scope: CoroutineScope,
) {
    fun setEnabled(ids: List<String>, enabled: Boolean) {
        if (ids.isNotEmpty()) scope.launch { manager.setEnabled(ids, enabled) }
    }

    suspend fun reorder(ids: List<String>) = manager.partiallyReorderInstances(ids)

    /** 删掉; 自己加的 WebDAV 先退出登录, 不留着账号. */
    fun delete(sources: List<MediaSourcePresentation>) {
        scope.launch {
            for (source in sources) driveOf(source)?.takeIf { it.protocol.isUserAdded }?.logout()
            manager.removeInstances(sources.map { it.instanceId })
        }
    }

    /** 有自己的编辑页, 或有要填的几项; 没有的打开了也是空的 */
    fun canConfigure(source: MediaSourcePresentation): Boolean =
        source.factoryId in MediaSourcesUsingNewSettings || source.parameters.list.isNotEmpty()

    /** 订阅来的复制成自己添加的才能改; 只给有编辑页的那几种 (复制了就是为了改) */
    fun canCopy(source: MediaSourcePresentation): Boolean =
        source.ownerSubscriptionId != null && source.factoryId in MediaSourcesUsingNewSettings

    /** 照 [source] 此刻的配置添加一份自己的, 返回它的编号 */
    suspend fun copy(source: MediaSourcePresentation): String {
        val id = Uuid.randomString()
        manager.addInstance(id, id, source.factoryId, source.instance.config.copy(subscriptionId = null, idInSubscription = null))
        return id
    }

    fun canExport(source: MediaSourcePresentation): Boolean = source.instance.config.serializedArguments != null

    /** 导出成「导入配置或规则」认的一段; 只能含 [canExport] 的 */
    fun export(sources: List<MediaSourcePresentation>): String = codecs.serializeSubscriptionToString(
        sources.map { MediaSourceSave(it.instanceId, it.mediaSourceId, it.factoryId, it.isEnabled, it.instance.config) },
    )

    private fun driveOf(source: MediaSourcePresentation): CloudDriveService? =
        registry.drives.value?.firstOrNull { source.belongsTo(it) }
}

internal val MediaSourcePresentation.isDriveSource: Boolean get() = factoryId == CloudDriveMediaSource.FactoryId

/** 是不是网盘 [drive] 的数据源 */
internal fun MediaSourcePresentation.belongsTo(drive: CloudDriveService): Boolean =
    isDriveSource && mediaSourceId == drive.protocol.driveMediaSourceId
