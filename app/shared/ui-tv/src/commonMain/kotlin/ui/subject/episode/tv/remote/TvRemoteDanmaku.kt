/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.domain.tvremote.TvRemoteResult
import me.him188.ani.app.ui.danmaku.DanmakuEditorState
import me.him188.ani.app.ui.foundation.widgets.Toaster

/**
 * 遥控模式下画面底下那颗发弹幕: 发给电视 (电视按它此刻的进度、用它匹配的弹幕库发, 发出去马上画在电视上), 手机自己不发
 * (手机不画弹幕, 匹配的弹幕库也不一定跟电视的是同一个). 发的时候先清空输入框 (连点只发一次), 没发出去弹原因, 框里还空着就把那句放回去
 * (等的这一会儿又输了新的就不盖掉).
 * @return 发出去了
 */
internal suspend fun DanmakuEditorState.sendToTv(player: TvRemotePlayer, text: String, toaster: Toaster, failedText: String): Boolean {
    this.text = ""
    val failure = when (val result = player.console.sendDanmaku(text)) {
        is TvRemoteResult.Ok -> return true
        is TvRemoteResult.Rejected -> result.message.ifBlank { failedText }
        TvRemoteResult.Unreachable -> failedText
    }
    if (this.text.isEmpty()) this.text = text
    toaster.toast(failure)
    return false
}
