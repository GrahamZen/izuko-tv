/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

/**
 * 电视与手机之间在局域网里互相找到的约定 (电视那边见 ui-tv 的 TvRemoteDiscovery 与 RemotePairing, 设计见 docs/contributing/code/tv-rediscovery.md):
 * 电视在局域网里广播 [SERVICE_TYPE], TXT 里写设备编号 [KEY_ID]、名字 [KEY_NAME]、此刻的 IP [KEY_IP] 与端口 [KEY_PORT];
 * 控制台另有一个不带 token 的身份查询 [PATH_WHOAMI], 回 `{"app": "izuko", "id": 编号}`。两处都不带 token。
 * iPhone 与 iPad 没有 Web 控制台, 只开着给别的设备同步用的几个接口 (见 ui-tv 的 SyncOnlyServer): 广播、身份查询与 `api/notice` 里都写着
 * [KEY_KIND] = [KIND_SYNC], 连上的设备不当它是能播放、能打开控制台的电视。
 *
 * 第一次连接 (配对码, 见 [TvPairingBook]), 三个接口都不带 token:
 * - [PATH_PAIR] (`client`、`device`, 登着 Bangumi 时带 `account_id`、`account_name`; 带 `cancel=1` 是撤回): 电视上整屏显示配对码,
 *   回 `{"request": 编号}` 或 `{"state": "busy"}`;
 * - [PATH_PAIR_CODE] (`request`、`code`): 交手机上输的码, 回 `{"state": …}`: `allowed` 带控制台的 `token`; `wrong` 码不对;
 *   `wait` 刚输错过、[KEY_RETRY_AFTER] 毫秒后再交; 请求已经没了时是它的结局 (`denied` / `expired` / `unknown`);
 * - [PATH_PAIR_RESULT] (`request`): 手机隔一会儿问一次请求还在不在, 回 `{"state": …}` (见 [TvPairingState]), 还在等时带上 `away`
 *   (电视上的 Izuko 不在前台, 配对码看不到)。
 */
object TvRemoteDiscoveryProtocol {
    const val SERVICE_TYPE = "_izuko._tcp"
    const val PATH_WHOAMI = "izuko-whoami"
    const val KEY_APP = "app"
    const val APP = "izuko"
    const val KEY_ID = "id"
    const val KEY_NAME = "name"
    const val KEY_IP = "ip"
    const val KEY_PORT = "port"
    const val KEY_KIND = "kind"
    const val KIND_SYNC = "sync"

    const val PATH_PAIR = "izuko-pair"
    const val PATH_PAIR_CODE = "izuko-pair-code"
    const val PATH_PAIR_RESULT = "izuko-pair-result"
    const val PARAM_CLIENT = "client"
    const val PARAM_DEVICE = "device"
    const val PARAM_ACCOUNT_ID = "account_id"
    const val PARAM_ACCOUNT_NAME = "account_name"
    const val PARAM_CANCEL = "cancel"
    const val PARAM_REQUEST = "request"
    const val PARAM_CODE = "code"
    const val KEY_REQUEST = "request"
    const val KEY_STATE = "state"
    const val KEY_TOKEN = "token"
    const val KEY_AWAY = "away"
    const val KEY_RETRY_AFTER = "retryAfter"
    const val STATE_BUSY = "busy"
    const val STATE_WRONG = "wrong"
    const val STATE_WAIT = "wait"
}
