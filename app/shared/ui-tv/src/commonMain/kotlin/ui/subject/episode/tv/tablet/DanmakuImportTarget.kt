/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import kotlinx.coroutines.CancellationException
import me.him188.ani.app.domain.danmaku.imported.DanmakuImporter
import me.him188.ani.app.domain.danmaku.imported.DanmakuLinkImportResult
import me.him188.ani.app.domain.danmaku.imported.ImportedDanmakuProvider
import me.him188.ani.app.domain.danmaku.imported.ImportedDanmakuStore
import me.him188.ani.app.domain.danmaku.server.DanmakuServerRegistry
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tablet_danmaku_import_done
import me.him188.ani.app.ui.lang.tablet_danmaku_import_done_link
import me.him188.ani.app.ui.lang.tablet_danmaku_import_empty_file
import me.him188.ani.app.ui.lang.tablet_danmaku_import_link_empty
import me.him188.ani.app.ui.lang.tablet_danmaku_import_link_failed
import me.him188.ani.app.ui.lang.tablet_danmaku_import_link_invalid
import me.him188.ani.app.ui.lang.tablet_danmaku_import_link_no_server
import me.him188.ani.app.ui.lang.tablet_danmaku_import_link_timeout
import me.him188.ani.app.ui.lang.tablet_danmaku_import_not_danmaku
import me.him188.ani.app.ui.lang.tablet_danmaku_import_read_failed
import me.him188.ani.app.ui.lang.tablet_danmaku_import_unknown_error
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.danmaku.api.provider.DanmakuProviderId
import me.him188.ani.danmaku.api.provider.Imported

/** 「导入弹幕」弹窗 ([TabletDanmakuImportDialog]) 往哪里导入: 这台设备上的这一集 ([LocalDanmakuImportTarget]), 或遥控着的电视. */
internal interface DanmakuImportTarget {
    /** [canLink]: 有能按链接取弹幕的服务器 */
    class Imports(val canLink: Boolean, val batches: List<Batch>)

    /** 导入过的一批 */
    class Batch(val id: String, val label: String, val count: Int)

    /** 做成了没有, [message] 写在弹窗里 */
    class Outcome(val ok: Boolean, val message: String)

    /** 这一集已导入的; 读不到时 null */
    suspend fun list(): Imports?
    suspend fun importFile(name: String, bytes: ByteArray): Outcome
    suspend fun importLink(link: String): Outcome
    suspend fun delete(id: String): Outcome
}

/** 这台设备上的 [episodeId]: 导入与删除后播放器里这一集的「导入的弹幕」当场换成最新的 (删光时那一项弹幕源随之消失). */
internal class LocalDanmakuImportTarget(private val vm: EpisodeViewModel, private val episodeId: Int) : DanmakuImportTarget {
    private val importer = GlobalKoin.get<DanmakuImporter>()
    private val store = GlobalKoin.get<ImportedDanmakuStore>()
    private val provider = GlobalKoin.get<ImportedDanmakuProvider>()
    private val registry = GlobalKoin.get<DanmakuServerRegistry>()
    private val subjectId = vm.subjectId

    override suspend fun list(): DanmakuImportTarget.Imports = DanmakuImportTarget.Imports(
        canLink = registry.providers().any { it.supportsLinkImport },
        batches = store.list(subjectId, episodeId).map { DanmakuImportTarget.Batch(it.id, it.label, it.count) },
    )

    override suspend fun importFile(name: String, bytes: ByteArray): DanmakuImportTarget.Outcome {
        val batch = try {
            importer.importFile(subjectId, episodeId, name, bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return failed(getStringOffMain(Lang.tablet_danmaku_import_read_failed))
        }
        return when {
            batch == null -> failed(getStringOffMain(Lang.tablet_danmaku_import_not_danmaku))
            batch.count == 0 -> failed(getStringOffMain(Lang.tablet_danmaku_import_empty_file))
            else -> done(getStringOffMain(Lang.tablet_danmaku_import_done, batch.count))
        }
    }

    override suspend fun importLink(link: String): DanmakuImportTarget.Outcome =
        when (val r = importer.importLink(subjectId, episodeId, link)) {
            is DanmakuLinkImportResult.Success -> done(getStringOffMain(Lang.tablet_danmaku_import_done_link, r.batch.count, r.serverName))
            DanmakuLinkImportResult.InvalidLink -> failed(getStringOffMain(Lang.tablet_danmaku_import_link_invalid))
            DanmakuLinkImportResult.NoServer -> failed(getStringOffMain(Lang.tablet_danmaku_import_link_no_server))
            DanmakuLinkImportResult.Empty -> failed(getStringOffMain(Lang.tablet_danmaku_import_link_empty))
            DanmakuLinkImportResult.Timeout -> failed(getStringOffMain(Lang.tablet_danmaku_import_link_timeout))
            is DanmakuLinkImportResult.Failed -> failed(
                getStringOffMain(
                    Lang.tablet_danmaku_import_link_failed,
                    r.message ?: getStringOffMain(Lang.tablet_danmaku_import_unknown_error),
                ),
            )
        }

    override suspend fun delete(id: String): DanmakuImportTarget.Outcome {
        store.remove(subjectId, episodeId, id)
        return done("")
    }

    private suspend fun done(message: String): DanmakuImportTarget.Outcome {
        vm.onMatchingDanmakuComplete(DanmakuProviderId.Imported, provider.results(subjectId, episodeId))
        return DanmakuImportTarget.Outcome(true, message)
    }

    private fun failed(message: String) = DanmakuImportTarget.Outcome(false, message)
}
