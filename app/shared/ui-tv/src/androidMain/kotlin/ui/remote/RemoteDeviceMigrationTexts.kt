/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

/** 「换电视」(网页 [DEVICE_MIGRATION_SCRIPT] 与 [RemoteDeviceMigration]) 的译文, 格式同 [REMOTE_I18N_TABLE]. */
internal fun deviceMigrationTexts() = listOf(
    // 网页
    RemoteText("换电视", "Move from another TV", "換電視", "換電視"),
    RemoteText(
        "把另一台电视上 Izuko 的用户、收藏与播放记录、设置、数据源和登录信息一次迁移到这台。两台电视需要连接同一个网络，并且都更新到最新版。",
        "Move Izuko's users, collections and playback history, settings, sources and sign-ins from another TV to this one in one go. Both TVs must be on the same network and updated to the latest version.",
        "把另一部電視上 Izuko 的用戶、收藏與播放記錄、設置、數據源和登錄資訊一次遷移到這台。兩部電視需要連接同一個網絡，並且都更新到最新版。",
        "把另一台電視上 Izuko 的使用者、收藏與播放記錄、設定、資料源和登入資訊一次遷移到這台。兩台電視需要連線同一個網路，並且都更新到最新版。",
    ),
    RemoteText(
        "1. 在旧电视的控制台里打开这一页，点「复制本机地址」。",
        "1. Open this page in the old TV's console and tap “Copy this TV's address”.",
        "1. 在舊電視的控制台裡打開這一頁，點「複製本機地址」。",
        "1. 在舊電視的控制台裡開啟這一頁，點「複製本機網址」。",
    ),
    RemoteText(
        "2. 回到新电视的控制台，把地址粘贴到下面，点「读取」。",
        "2. Back in the new TV's console, paste the address below and tap “Read”.",
        "2. 回到新電視的控制台，把地址貼上到下面，點「讀取」。",
        "2. 回到新電視的控制台，把網址貼上到下面，點「讀取」。",
    ),
    RemoteText("复制本机地址", "Copy this TV's address", "複製本機地址", "複製本機網址"),
    RemoteText("旧电视控制台的地址", "Old TV's console address", "舊電視控制台的地址", "舊電視控制台的網址"),
    RemoteText("读取", "Read", "讀取", "讀取"),
    RemoteText("已复制本机地址", "Address copied", "已複製本機地址", "已複製本機網址"),
    RemoteText("请长按下面的地址手动复制", "Long-press the address below to copy it", "請長按下面的地址手動複製", "請長按下面的網址手動複製"),
    RemoteText("正在读取旧电视…", "Reading the old TV…", "正在讀取舊電視…", "正在讀取舊電視…"),
    RemoteText("开始迁移", "Start", "開始遷移", "開始遷移"),
    RemoteText(
        "开始迁移？这台电视的设置会换成旧电视的设置，完成后 Izuko 会重启。",
        "Start moving? This TV's settings will be replaced with the old TV's, and Izuko restarts when it's done.",
        "開始遷移？這台電視的設置會換成舊電視的設置，完成後 Izuko 會重啟。",
        "開始遷移？這台電視的設定會換成舊電視的設定，完成後 Izuko 會重新啟動。",
    ),
    RemoteText(
        "Izuko 重启后，刷新本页就能看到迁移过来的用户。",
        "Once Izuko has restarted, refresh this page to see the users that moved over.",
        "Izuko 重啟後，刷新本頁就能看到遷移過來的用戶。",
        "Izuko 重新啟動後，重新整理本頁就能看到遷移過來的使用者。",
    ),
    RemoteText("正在重启 Izuko，请稍后刷新本页。", "Izuko is restarting. Refresh this page in a moment.", "正在重啟 Izuko，請稍後刷新本頁。", "正在重新啟動 Izuko，請稍後重新整理本頁。"),
    RemoteText("应用更新、日志、性能诊断、设置备份、换电视", "App update, logs, performance diagnostics, settings backup, moving from another TV", "應用更新、日誌、性能診斷、設置備份、換電視", "應用更新、日誌、效能診斷、設定備份、換電視"),

    // 电视回的
    RemoteText("请粘贴旧电视控制台的完整地址", "Paste the old TV's full console address", "請貼上舊電視控制台的完整地址", "請貼上舊電視控制台的完整網址"),
    RemoteText(
        "这是这台电视自己的地址。请在旧电视的控制台中复制它的地址",
        "That's this TV's own address. Copy the address from the old TV's console.",
        "這是這台電視自己的地址。請在舊電視的控制台中複製它的地址",
        "這是這台電視自己的網址。請在舊電視的控制台中複製它的網址",
    ),
    RemoteText("旧电视：Izuko {0}", "Old TV: Izuko {0}", "舊電視：Izuko {0}", "舊電視：Izuko {0}"),
    RemoteText(
        "{0} 个数据源、{1} 个订阅，以及设置、网盘与 PikPak 账号、弹幕屏蔽词会一起迁移",
        "{0} sources and {1} subscriptions move over, along with settings, cloud drive and PikPak accounts, and danmaku filters",
        "{0} 個數據源、{1} 個訂閲，以及設置、網盤與 PikPak 帳號、彈幕屏蔽詞會一起遷移",
        "{0} 個資料源、{1} 個訂閱，以及設定、網盤與 PikPak 帳號、彈幕遮蔽詞會一起遷移",
    ),
    RemoteText(
        "这台电视还没有使用过，旧电视的 1 号用户会成为这台电视的 1 号用户。",
        "Nobody has used this TV yet, so the old TV's user 1 goes straight into this TV's user 1.",
        "這台電視還沒有使用過，舊電視的 1 號用戶會成為這台電視的 1 號用戶。",
        "這台電視還沒有使用過，舊電視的 1 號使用者會成為這台電視的 1 號使用者。",
    ),
    RemoteText(
        "保留这台电视原有的用户和收藏，旧电视的用户会添加为新用户。",
        "This TV's existing users and collections stay as they are; the old TV's users are added as new users.",
        "保留這台電視原有的用戶和收藏，舊電視的用戶會新增為新用戶。",
        "保留這台電視原有的使用者和收藏，舊電視的使用者會新增為新使用者。",
    ),
    RemoteText(
        "这台电视的设置会换成旧电视的设置，两台电视的数据源和订阅会合并。缓存的视频不会迁移。",
        "This TV's settings are replaced with the old TV's; sources and subscriptions from both are merged. Cached videos don't move.",
        "這台電視的設置會換成舊電視的設置，兩部電視的數據源和訂閲會合並。緩存的視頻不會遷移。",
        "這台電視的設定會換成舊電視的設定，兩台電視的資料源和訂閱會合並。快取的影片不會遷移。",
    ),
    RemoteText(
        "迁移完成后，这台电视上的 Izuko 会重启。旧电视上的数据保持不变；如果两台电视继续使用同一个 Bangumi 账号，其中一台过几天可能需要重新登录。",
        "Izuko on this TV restarts when it's done. Nothing changes on the old TV; if you keep using the same Bangumi account on both TVs, one of them may need to sign in again after a few days.",
        "遷移完成後，這台電視上的 Izuko 會重啟。舊電視上的數據保持不變；如果兩部電視繼續使用同一個 Bangumi 帳號，其中一部過幾天可能需要重新登錄。",
        "遷移完成後，這台電視上的 Izuko 會重新啟動。舊電視上的資料保持不變；如果兩台電視繼續使用同一個 Bangumi 帳號，其中一台過幾天可能需要重新登入。",
    ),
    RemoteText("Bangumi，已登录", "Bangumi, signed in", "Bangumi，已登錄", "Bangumi，已登入"),
    RemoteText("Bangumi，没登录", "Bangumi, not signed in", "Bangumi，沒登錄", "Bangumi，沒登入"),
    RemoteText("收藏 {0} 部，播放记录 {1} 条", "{0} collected, {1} playback records", "收藏 {0} 部，播放記錄 {1} 條", "收藏 {0} 部，播放記錄 {1} 條"),
    RemoteText("放进这台的 1 号用户", "into this TV's user 1", "放進這台的 1 號用戶", "放進這台的 1 號使用者"),
    RemoteText("作为新用户加进来", "added as a new user", "作為新用戶加進來", "作為新使用者加進來"),
    RemoteText("正在迁移，请在完成后重试", "A move is in progress. Try again when it's done.", "正在遷移，請在完成後重試", "正在遷移，請在完成後重試"),
    RemoteText("正在导入收藏，请在完成后迁移", "Collections are being imported. Move after that's done.", "正在導入收藏，請在完成後遷移", "正在匯入收藏，請在完成後遷移"),
    RemoteText(
        "电视上没有显示 Izuko。先在电视上打开 Izuko 再试",
        "Izuko isn't showing on the TV. Open Izuko on the TV, then try again.",
        "電視上沒有顯示 Izuko。先在電視上打開 Izuko 再試",
        "電視上沒有顯示 Izuko。先在電視上開啟 Izuko 再試",
    ),
    RemoteText("正在连接旧电视…", "Connecting to the old TV…", "正在連接舊電視…", "正在連線舊電視…"),
    RemoteText("已开始迁移", "Started", "已開始遷移", "已開始遷移"),
    RemoteText("现在无法停止", "It can't be stopped now", "現在無法停止", "現在無法停止"),
    RemoteText("已停止，这台电视上没有任何更改", "Stopped. Nothing on this TV was changed.", "已停止，這台電視上沒有任何更改", "已停止，這台電視上沒有任何更改"),
    RemoteText("正在下载设置和数据源…", "Downloading settings and sources…", "正在下載設置和數據源…", "正在下載設定和資料源…"),
    RemoteText("正在下载「{0}」的数据…", "Downloading {0}'s data…", "正在下載「{0}」的數據…", "正在下載「{0}」的資料…"),
    RemoteText("正在写入…", "Writing…", "正在寫入…", "正在寫入…"),
    RemoteText("迁移完成，正在重启 Izuko", "Done. Restarting Izuko.", "遷移完成，正在重啟 Izuko", "遷移完成，正在重新啟動 Izuko"),
    RemoteText("迁移失败：{0}", "Something went wrong while moving: {0}", "遷移失敗：{0}", "遷移失敗：{0}"),
    RemoteText(
        "旧电视上的 Izuko 版本较新，请先在这台电视的控制台「维护 → 应用更新」中更新",
        "The old TV has a newer Izuko than this one. Update this TV first under “Maintenance → App update” in its console.",
        "舊電視上的 Izuko 版本較新，請先在這台電視的控制台「維護 → 應用更新」中更新",
        "舊電視上的 Izuko 版本較新，請先在這台電視的控制台「維護 → 應用更新」中更新",
    ),
    RemoteText(
        "迁移完成，请在电视上退出 Izuko 后重新打开",
        "Done. Quit Izuko on the TV and open it again.",
        "遷移完成，請在電視上退出 Izuko 後重新打開",
        "遷移完成，請在電視上退出 Izuko 後重新開啟",
    ),
    RemoteText(
        "无法读取旧电视的数据，请把两台电视都更新到最新版后重试",
        "Couldn't read the old TV's data. Update both TVs to the latest version and try again.",
        "無法讀取舊電視的數據，請把兩部電視都更新到最新版後重試",
        "無法讀取舊電視的資料，請把兩台電視都更新到最新版後重試",
    ),
    RemoteText("传输中断，数据不完整，请重试", "The download was cut short by a network hiccup. Try again.", "傳輸中斷，數據不完整，請重試", "傳輸中斷，資料不完整，請重試"),
    RemoteText(
        "无法打开此地址，旧电视控制台的地址可能已改变。请在旧电视的控制台中重新复制",
        "That address doesn't work; the old TV's console address may have changed. Copy it again from the old TV's console.",
        "無法打開此地址，舊電視控制台的地址可能已改變。請在舊電視的控制台中重新複製",
        "無法開啟此網址，舊電視控制台的網址可能已改變。請在舊電視的控制台中重新複製",
    ),
    RemoteText(
        "旧电视上的 Izuko 不支持迁移，请先在它的控制台「维护 → 应用更新」中更新",
        "The old TV's Izuko can't move data yet. Update it first under “Maintenance → App update” in its console.",
        "舊電視上的 Izuko 不支援遷移，請先在它的控制台「維護 → 應用更新」中更新",
        "舊電視上的 Izuko 不支援遷移，請先在它的控制台「維護 → 應用更新」中更新",
    ),
    RemoteText("旧电视返回错误（HTTP {0}），请稍后重试", "The old TV ran into an error (HTTP {0}). Try again later.", "舊電視返回錯誤（HTTP {0}），請稍後重試", "舊電視返回錯誤（HTTP {0}），請稍後重試"),
    RemoteText(
        "无法连接旧电视。请确认两台电视在同一个网络，并且旧电视上已打开 Izuko",
        "Can't reach the old TV. Make sure both TVs are on the same network and Izuko is open on the old TV.",
        "無法連接舊電視。請確認兩部電視在同一個網絡，並且舊電視上已打開 Izuko",
        "無法連線舊電視。請確認兩台電視在同一個網路，並且舊電視上已開啟 Izuko",
    ),
)
