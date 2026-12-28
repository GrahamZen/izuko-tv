/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import me.him188.ani.app.domain.mediasource.clouddrive.DriveFile
import me.him188.ani.app.domain.tvremote.TvRemoteConsole
import me.him188.ani.app.domain.tvremote.TvRemoteResult
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tablet_drive_pick
import me.him188.ani.app.ui.lang.tablet_drive_pick_detach
import me.him188.ani.app.ui.lang.tablet_drive_pick_folder_note
import me.him188.ani.app.ui.lang.tablet_drive_pick_forget
import me.him188.ani.app.ui.lang.tablet_drive_pick_not_logged_in
import me.him188.ani.app.ui.lang.tablet_drive_pick_subtitle_note
import me.him188.ani.app.ui.lang.tablet_drive_share_add
import me.him188.ani.app.ui.lang.touch_phone_remote_unreachable_short
import me.him188.ani.app.ui.settings.tabs.media.DriveBrowserSource
import me.him188.ani.app.ui.settings.tabs.media.rememberDriveBrowserState
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletAddedShareRow
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletDrivePickFrame
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletPickRow
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletShareAddFrame
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletShareFileRow
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletShareOutcomeView
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletSourceTextAction
import org.jetbrains.compose.resources.stringResource

/**
 * 遥控模式选源面板操作行里的「添加网盘分享」与「从网盘选择」: 同本机那两颗与那两个弹窗的界面 (TabletShareAddFrame / TabletDrivePickFrame),
 * 做的是电视那边的 —— 电视的网盘、加到电视上的分享、电视播放页的选源 (同网页版控制台播放器页那两块: `api/player/shares`、`api/player/drive`).
 * 有没有这两颗照电视的网盘 ([content] = `api/player` 的整份状态, 其中 `drives`: 能加分享的、能搜或能列目录的).
 * @param page 手机播放页是哪部番的哪一集 (TvRemotePlayer.pageFields), 跟每个操作一起发: 电视此刻不在这一集就不动
 * @param onChanged 电视那边的选源可能变了 (加了分享、指定了位置), 面板马上再读一次
 */
@Composable
internal fun TvRemoteDriveSourceActions(
    console: TvRemoteConsole,
    page: () -> Array<Pair<String, String>>,
    content: JsonObject?,
    onChanged: () -> Unit,
) {
    val drives = content.array("drives").mapNotNull { it as? JsonObject }
    val canShare = drives.any { it.bool("shares") }
    val pickDrives = drives.filter { it.bool("pick") }.map { it.string("id") to it.string("name") }
    val episode = (content?.get("request") as? JsonObject)?.string("sort")?.ifBlank { null }
    var sharing by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    if (canShare) TabletSourceTextAction(Icons.Rounded.AddLink, stringResource(Lang.tablet_drive_share_add)) { sharing = true }
    if (pickDrives.isNotEmpty()) TabletSourceTextAction(Icons.Rounded.FolderOpen, stringResource(Lang.tablet_drive_pick)) { picking = true }
    if (sharing) TvRemoteShareAddDialog(console, page, onChanged, onDismissRequest = { sharing = false })
    if (picking && pickDrives.isNotEmpty()) {
        var driveId by remember { mutableStateOf(pickDrives.first().first) }
        val current = pickDrives.firstOrNull { it.first == driveId } ?: pickDrives.first()
        key(current.first) {
            TvRemoteDrivePickDialog(console, page, pickDrives, current, episode, onSwitchDrive = { driveId = it }, onChanged, onDismissRequest = { picking = false })
        }
    }
}

/**
 * 「添加网盘分享」加到电视上: 电视按它的网盘认出链接、打开分享对剧集、记到这部番名下并让它的选源列表重查 (`api/player/shares/add`);
 * 一集都没认出时列出分享里的视频, 点一个让电视当作这一集播 (`api/player/shares/play`). 下面是电视上这部番已添加的分享, 能删.
 */
@Composable
private fun TvRemoteShareAddDialog(
    console: TvRemoteConsole,
    page: () -> Array<Pair<String, String>>,
    onChanged: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val unreachable = stringResource(Lang.touch_phone_remote_unreachable_short, console.host)
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var outcomes by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var shares by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var sharesVersion by remember { mutableIntStateOf(0) }

    LaunchedEffect(sharesVersion) {
        console.getJson(PATH_SHARES)?.let { o -> shares = o.array("shares").mapNotNull { it as? JsonObject } }
    }

    fun launch(block: suspend () -> Unit) {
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

    /** 发一个操作, 弹电视给的那句 (做成了也弹: 电视说这次做了什么) */
    fun act(path: String, vararg fields: Pair<String, String>) = launch {
        val result = console.post(path, *fields, *page(), timeout = TvRemoteConsole.SLOW_TIMEOUT)
        result.messageOr(unreachable).takeIf { it.isNotBlank() }?.let { toaster.toast(it) }
        sharesVersion++
        onChanged()
    }

    fun add() = launch {
        // 发的是这一刻框里的字; 等电视的这一会儿又粘了新的, 做完只清掉发过的那份
        val sent = text
        when (val result = console.post(PATH_SHARES_ADD, "text" to sent, *page(), timeout = TvRemoteConsole.SLOW_TIMEOUT)) {
            is TvRemoteResult.Ok -> {
                outcomes = result.body.array("results").mapNotNull { it as? JsonObject }
                message = result.body.string("message")
                if (text == sent) text = ""
                sharesVersion++
                onChanged()
            }

            is TvRemoteResult.Rejected -> {
                outcomes = result.body.array("results").mapNotNull { it as? JsonObject }
                message = result.message
            }

            TvRemoteResult.Unreachable -> message = unreachable
        }
    }

    TabletShareAddFrame(
        text = text,
        onTextChange = { text = it },
        busy = busy,
        message = message,
        outcomes = outcomes.map { outcome ->
            // 当前这一集认出来了电视给它 (current), 没认出给全部视频 (files) 让人挑
            val files = outcome.array("current").ifEmpty { outcome.array("files") }.mapNotNull { it as? JsonObject }
            TabletShareOutcomeView(
                title = outcome.string("title").ifBlank { outcome.string("shareId") },
                message = outcome.string("message"),
                ok = outcome.bool("ok"),
                files = files.map { file ->
                    TabletShareFileRow(
                        name = file.string("name"),
                        meta = file.string("meta"),
                        onPlay = {
                            act(
                                PATH_SHARES_PLAY,
                                "drive" to outcome.string("drive"),
                                "share" to outcome.string("shareId"),
                                "fid" to file.string("fid"),
                            )
                        },
                    )
                },
                moreFiles = (outcome["moreFiles"] as? JsonPrimitive)?.intOrNull ?: 0,
            )
        },
        shares = shares.map { share ->
            TabletAddedShareRow(
                title = share.string("title"),
                note = share.string("note").ifBlank { null },
                driveName = share.string("driveName"),
                onDelete = { act(PATH_SHARES_DELETE, "drive" to share.string("drive"), "id" to share.string("id")) },
            )
        },
        onAdd = ::add,
        onDismissRequest = onDismissRequest,
    )
}

/**
 * 「从网盘选择」挑的是电视的网盘: 搜索与一层层列目录经电视 (`api/player/drive/search`、`/list`), 指定文件夹 / 文件、挂字幕、忘掉都让电视做
 * (`api/player/drive/folder`、`/play`、`/subtitle`、`/forget`、`/unsubtitle`), 顶上已记下的位置照电视 (`api/player/drive`).
 */
@Composable
private fun TvRemoteDrivePickDialog(
    console: TvRemoteConsole,
    page: () -> Array<Pair<String, String>>,
    drives: List<Pair<String, String>>,
    drive: Pair<String, String>,
    episode: String?,
    onSwitchDrive: (String) -> Unit,
    onChanged: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val (driveId, driveName) = drive
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val unreachable = stringResource(Lang.touch_phone_remote_unreachable_short, console.host)
    var info by remember { mutableStateOf<JsonObject?>(null) }
    var infoVersion by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val source = remember(console, driveId) { TvRemoteDriveBrowserSource(console, driveId, unreachable) }
    val state = rememberDriveBrowserState(source)

    LaunchedEffect(infoVersion) {
        console.getJson(PATH_DRIVE, "drive" to driveId, timeout = TvRemoteConsole.SLOW_TIMEOUT)?.let { info = it }
    }

    fun act(path: String, fid: String) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val result = console.post(path, "drive" to driveId, "fid" to fid, *page(), timeout = TvRemoteConsole.SLOW_TIMEOUT)
                result.messageOr(unreachable).takeIf { it.isNotBlank() }?.let { toaster.toast(it) }
                infoVersion++
                onChanged()
            } finally {
                busy = false
            }
        }
    }

    val i = info
    val remembered = buildList {
        val forgetLabel = stringResource(Lang.tablet_drive_pick_forget)
        for (folder in i.array("folders").mapNotNull { it as? JsonObject }) {
            val fid = folder.string("fid")
            add(TabletPickRow(stringResource(Lang.tablet_drive_pick_folder_note, folder.string("name")), forgetLabel) { act(PATH_DRIVE_FORGET, fid) })
        }
        for (file in i.array("files").mapNotNull { it as? JsonObject }) {
            val fid = file.string("fid")
            // 电视写好了「当作第 N 集」
            val text = listOf(file.string("name"), file.string("meta")).filter { it.isNotBlank() }.joinToString(" · ")
            add(TabletPickRow(text, forgetLabel) { act(PATH_DRIVE_FORGET, fid) })
        }
        val detachLabel = stringResource(Lang.tablet_drive_pick_detach)
        for (subtitle in i.array("subtitles").mapNotNull { it as? JsonObject }) {
            val fid = subtitle.string("fid")
            add(TabletPickRow(stringResource(Lang.tablet_drive_pick_subtitle_note, subtitle.string("name")), detachLabel) { act(PATH_DRIVE_UNSUBTITLE, fid) })
        }
    }
    TabletDrivePickFrame(
        state = state,
        episode = episode,
        drives = drives,
        driveId = driveId,
        onSwitchDrive = onSwitchDrive,
        notLoggedIn = if (i?.bool("loggedIn") == false) stringResource(Lang.tablet_drive_pick_not_logged_in, driveName) else null,
        remembered = remembered,
        canSearch = i?.bool("canSearch") == true,
        initialKeyword = i?.string("keyword").orEmpty(),
        names = i.array("names").mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
        busy = busy,
        canAttach = i?.bool("canAttach") == true,
        // 电视只列文件夹、视频与字幕
        isSubtitle = { !it.dir && !it.isVideo },
        meta = { source.metaOf(it.fid) },
        onPlay = { file, _ -> act(PATH_DRIVE_PLAY, file.fid) },
        onPickFolder = { act(PATH_DRIVE_FOLDER, it.fid) },
        onAttach = { act(PATH_DRIVE_SUBTITLE, it.fid) },
        onDismissRequest = onDismissRequest,
    )
}

/**
 * 电视那边网盘的目录 (从网盘挑的列表): 根目录是空 id (电视换成网盘的根), 每项的说明 (认出的集、大小) 是电视写好的, 记在 [metaOf].
 * 电视做不了 (没登录等) 时把电视给的原因当作失败.
 */
private class TvRemoteDriveBrowserSource(
    private val console: TvRemoteConsole,
    private val driveId: String,
    private val unreachable: String,
) : DriveBrowserSource {
    override val key: String get() = "tv/$driveId"
    override val rootFolderId: String get() = ""

    private val meta = HashMap<String, String>()

    fun metaOf(fid: String): String? = meta[fid]?.ifBlank { null }

    override suspend fun list(folderId: String): List<DriveFile> =
        items(console.getJson(PATH_DRIVE_LIST, "drive" to driveId, "fid" to folderId, timeout = TvRemoteConsole.SLOW_TIMEOUT))

    override suspend fun search(keyword: String): List<DriveFile> =
        items(console.getJson(PATH_DRIVE_SEARCH, "drive" to driveId, "q" to keyword, timeout = TvRemoteConsole.SLOW_TIMEOUT))

    private fun items(o: JsonObject?): List<DriveFile> {
        o ?: throw IllegalStateException(unreachable)
        if (!o.bool("ok")) throw IllegalStateException(o.string("message"))
        return o.array("items").mapNotNull { e ->
            val item = e as? JsonObject ?: return@mapNotNull null
            val fid = item.string("fid")
            meta[fid] = item.string("meta")
            val dir = item.bool("dir")
            DriveFile(fid = fid, fileName = item.string("name"), dir = dir, isVideo = !dir && !item.bool("sub"))
        }
    }
}

private fun TvRemoteResult.messageOr(unreachable: String): String = when (this) {
    is TvRemoteResult.Ok -> body.string("message")
    is TvRemoteResult.Rejected -> message
    TvRemoteResult.Unreachable -> unreachable
}

private fun JsonObject?.array(key: String): JsonArray = this?.get(key) as? JsonArray ?: JsonArray(emptyList())

private const val PATH_SHARES = "api/player/shares"
private const val PATH_SHARES_ADD = "api/player/shares/add"
private const val PATH_SHARES_DELETE = "api/player/shares/delete"
private const val PATH_SHARES_PLAY = "api/player/shares/play"
private const val PATH_DRIVE = "api/player/drive"
private const val PATH_DRIVE_SEARCH = "api/player/drive/search"
private const val PATH_DRIVE_LIST = "api/player/drive/list"
private const val PATH_DRIVE_PLAY = "api/player/drive/play"
private const val PATH_DRIVE_FOLDER = "api/player/drive/folder"
private const val PATH_DRIVE_FORGET = "api/player/drive/forget"
private const val PATH_DRIVE_SUBTITLE = "api/player/drive/subtitle"
private const val PATH_DRIVE_UNSUBTITLE = "api/player/drive/unsubtitle"
