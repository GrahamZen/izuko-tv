/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveQrLoginState
import me.him188.ani.app.domain.mediasource.clouddrive.DriveMobileOpen
import me.him188.ani.app.domain.tvremote.TvRemoteConsole
import me.him188.ani.app.domain.tvremote.TvRemoteResult
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_source_exclude_tv_failed
import me.him188.ani.app.ui.lang.tv_source_exclude_tv_outdated
import me.him188.ani.app.ui.lang.tv_source_exclude_tv_unreachable
import me.him188.ani.app.ui.lang.tv_source_keywords
import me.him188.ani.app.ui.lang.tv_source_keywords_hint
import me.him188.ani.app.ui.lang.tv_source_keywords_reset
import me.him188.ani.app.ui.settings.tabs.media.CloudDriveQrLoginDialog
import me.him188.ani.app.ui.settings.tv.splitFormLines
import me.him188.ani.app.ui.subject.episode.tv.source.TvSourceTextInputDialog
import me.him188.ani.app.ui.subject.episode.tv.source.alliancePattern
import me.him188.ani.utils.platform.currentTimeMillis
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * 遥控模式选源面板的「改搜索词」: 同本机那个弹窗 (一行一个名字), 名字取电视此刻的查询条件 (`api/player` 的 `request`),
 * 改好发给电视 (`api/player/request`, 第一行是主搜索名, 集数照旧); 电视用的不是默认条件时多一颗「恢复 Bangumi 名称」(`reset=1`).
 * 电视还没给查询条件 (还在加载、旧版电视) 时不弹.
 */
@Composable
internal fun TvRemoteKeywordsDialog(
    content: JsonObject?,
    send: (path: String, fields: Array<Pair<String, String>>) -> Unit,
    onDismiss: () -> Unit,
) {
    val request = content?.get("request") as? JsonObject
    if (request == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val primary = request.string("primary")
    val names = (listOf(primary) + (request["others"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
        .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val isDefault = (content["requestIsDefault"] as? JsonPrimitive)?.booleanOrNull != false
    TvSourceTextInputDialog(
        title = stringResource(Lang.tv_source_keywords),
        initial = names.joinToString("\n"),
        multiline = true,
        hint = stringResource(Lang.tv_source_keywords_hint),
        resetLabel = stringResource(Lang.tv_source_keywords_reset),
        onReset = if (isDefault) null else {
            {
                onDismiss()
                send(PATH_REQUEST, arrayOf("reset" to "1"))
            }
        },
        onConfirm = { text ->
            onDismiss()
            val edited = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (edited.isNotEmpty() && edited != names) {
                send(
                    PATH_REQUEST,
                    arrayOf(
                        "primary" to edited.first(),
                        "others" to edited.drop(1).joinToString("\n"),
                        "sort" to request.string("sort"),
                        "ep" to request.string("ep"),
                    ),
                )
            }
        },
        onDismiss = onDismiss,
    )
}

/**
 * 遥控模式选源面板里登录电视的网盘 (胶囊写「未登录」的那些): 扫码登录的网盘让电视开一轮扫码 (`api/drive/qr/start`), 每秒读电视的网盘状态
 * (`api/drives` 里这个网盘的 `qr`), 用设置页同一个扫码弹窗画 —— 码可以用别的手机上的网盘 App 扫, 也可以点码在这台手机上唤起网盘 App 确认.
 * 登录成功后 [onLoggedIn] (让这些源重新查), 停一下让人看到「已登录」再关; 关窗时让电视停掉这一轮.
 * 账号密码登录的网盘直接打开电视控制台数据源标签的本地页 (同电视上那个登录窗给的码).
 */
@Composable
internal fun TvRemoteDriveLoginDialog(console: TvRemoteConsole, driveId: String, onLoggedIn: () -> Unit, onDismiss: () -> Unit) {
    var drive by remember(driveId) { mutableStateOf<JsonObject?>(null) }
    var state by remember(driveId) { mutableStateOf<CloudDriveQrLoginState>(CloudDriveQrLoginState.Loading) }
    // 过期 / 失败后按「刷新」再开一轮
    var attempt by remember(driveId) { mutableIntStateOf(0) }
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val currentOnLoggedIn by rememberUpdatedState(onLoggedIn)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    fun close() {
        scope.launch { withContext(NonCancellable) { console.post(PATH_QR_CANCEL, "drive" to driveId) } }
        onDismiss()
    }
    fun update(d: JsonObject) {
        drive = d
        val next = d.qrState()
        val previous = state
        // 同一张码不重算过期时刻 (每次按电视给的剩余时长算, 倒计时会来回跳)
        val sameCode = next is CloudDriveQrLoginState.WaitingForScan && previous is CloudDriveQrLoginState.WaitingForScan &&
            next.qrContent == previous.qrContent
        if (!sameCode) state = next
    }
    LaunchedEffect(console, driveId, attempt) {
        val found = findDrive(console, driveId)
        if (found == null) {
            currentOnDismiss()
            return@LaunchedEffect
        }
        if (found.bool("supportsPassword") || !found.bool("supportsQr")) {
            uriHandler.openUri(console.root + CONSOLE_DRIVE_PAGE)
            currentOnDismiss()
            return@LaunchedEffect
        }
        drive = found
        state = CloudDriveQrLoginState.Loading
        val started = console.post(PATH_QR_START, "drive" to driveId)
        if (started !is TvRemoteResult.Ok) {
            currentOnDismiss()
            return@LaunchedEffect
        }
        started.body.driveOf(driveId)?.let(::update)
        while (true) {
            delay(QR_POLL_INTERVAL)
            findDrive(console, driveId)?.let(::update)
            if (state is CloudDriveQrLoginState.Success) {
                currentOnLoggedIn()
                delay(SUCCESS_LINGER)
                currentOnDismiss()
                return@LaunchedEffect
            }
        }
    }
    val d = drive ?: return
    val name = d.string("name")
    CloudDriveQrLoginDialog(
        state = state,
        driveName = name,
        appName = d.string("appName").ifBlank { name },
        mobileOpen = (d["mobileOpen"] as? JsonObject)?.let {
            DriveMobileOpen(android = it.string("android"), ios = it.string("ios"), inAppUserAgent = it.string("inAppUserAgent"))
        },
        onRefresh = { attempt++ },
        onDismiss = ::close,
    )
}

/**
 * 把字幕组加进电视设置里的「排除的字幕组」(同本机长按菜单里那一项, 改的是电视的设置): 读电视设置里的那张表单
 * (`api/settings` 的 `forms` 里 key 为 `excludedAlliances` 的, 一个一行一条的输入框), 没有这一条就加在末尾, 经 `api/settings/form/save` 存回去
 * (已有的照留). 回 null = 加上了 (或本来就有); 否则是要提示的原因: 电视给的, 或读不到这张表单 (电视太旧)、连不上、电视没存下时的一句.
 */
internal suspend fun excludeAllianceOnTv(console: TvRemoteConsole, alliance: String): String? {
    val settings = console.getJson(PATH_SETTINGS) ?: return getStringOffMain(Lang.tv_source_exclude_tv_unreachable)
    val form = (settings["forms"] as? JsonArray)?.firstOrNull { (it as? JsonObject)?.string("key") == EXCLUDED_ALLIANCES } as? JsonObject
    val field = (form?.get("fields") as? JsonArray)?.firstOrNull { (it as? JsonObject)?.string("id") == FORM_LINES } as? JsonObject
        ?: return getStringOffMain(Lang.tv_source_exclude_tv_outdated)
    val current = splitFormLines(field.string("value"), splitCommas = true)
    val pattern = alliancePattern(alliance)
    if (pattern in current) return null
    val lines = (current + pattern).joinToString("\n")
    return when (val result = console.post(PATH_FORM_SAVE, "form" to EXCLUDED_ALLIANCES, FORM_LINES to lines)) {
        is TvRemoteResult.Ok -> null
        is TvRemoteResult.Rejected -> result.message.ifBlank { getStringOffMain(Lang.tv_source_exclude_tv_failed) }
        TvRemoteResult.Unreachable -> getStringOffMain(Lang.tv_source_exclude_tv_unreachable)
    }
}

private suspend fun findDrive(console: TvRemoteConsole, driveId: String): JsonObject? = console.getJson(PATH_DRIVES)?.driveOf(driveId)

private fun JsonObject.driveOf(driveId: String): JsonObject? =
    (this["drives"] as? JsonArray)?.firstOrNull { (it as? JsonObject)?.string("id") == driveId } as? JsonObject

/** 电视给的这一轮扫码到了哪一步 (写法见电视那边的 RemoteCloudDrive.driveJson); 还没开出来时是 [CloudDriveQrLoginState.Loading]. */
private fun JsonObject.qrState(): CloudDriveQrLoginState {
    val qr = this["qr"] as? JsonObject ?: return CloudDriveQrLoginState.Loading
    return when (qr.string("state")) {
        "waiting" -> CloudDriveQrLoginState.WaitingForScan(
            qrContent = qr.string("link"),
            // 电视给的是还剩多久, 手机与电视的钟不一定对得上
            expiresAtMillis = currentTimeMillis() + ((qr["expiresIn"] as? JsonPrimitive)?.longOrNull ?: 0L),
        )

        "confirmed" -> CloudDriveQrLoginState.Confirmed
        "success" -> CloudDriveQrLoginState.Success(string("nickname"))
        "expired" -> CloudDriveQrLoginState.Expired
        "failed" -> CloudDriveQrLoginState.Failed(qr.string("message"))
        else -> CloudDriveQrLoginState.Loading
    }
}

private const val PATH_REQUEST = "api/player/request"
private const val PATH_DRIVES = "api/drives"
private const val PATH_QR_START = "api/drive/qr/start"
private const val PATH_QR_CANCEL = "api/drive/qr/cancel"
private const val PATH_SETTINGS = "api/settings"
private const val PATH_FORM_SAVE = "api/settings/form/save"
private const val EXCLUDED_ALLIANCES = "excludedAlliances"

/** 一行一条的表单里那个输入框 (同 ui-settings-catalog 的 TvSettingsForms.linesForm) */
private const val FORM_LINES = "lines"

/** 电视控制台里网盘登录所在的那一页 (数据源标签的本地页) */
private const val CONSOLE_DRIVE_PAGE = "#sources/local"

/** 电视控制台的数据源标签 (同本机面板的「数据源设置」) */
internal const val CONSOLE_SOURCES_PAGE = "#sources"

private val QR_POLL_INTERVAL = 1.seconds
private val SUCCESS_LINGER = 1500.milliseconds
