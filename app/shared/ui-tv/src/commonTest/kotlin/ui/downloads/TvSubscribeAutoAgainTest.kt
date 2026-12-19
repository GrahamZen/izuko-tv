/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.subscription.RepickResult
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_failed
import me.him188.ani.app.ui.lang.tv_subscribe_toast_repick_missing
import me.him188.ani.app.ui.lang.tv_subscribe_toast_repicked
import me.him188.ani.app.ui.lang.tv_subscribe_toast_repicking
import me.him188.ani.app.ui.lang.tv_subscribe_toast_version_auto
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 版本列表里再按「自动」([tvSubscribeAutoAgain], 订阅详情 / 下载管理开的版本列表、「暂时没有版本」的「选择版本…」三处共用):
 * 指定的改回自动; 已经是自动的 (有版本、还没有版本、查完没有都算) 照此刻的偏好重挑, 结果照现有那几句说.
 */
class TvSubscribeAutoAgainTest {
    @Test
    fun `repicking an auto version answers with the existing sentences`() {
        assertEquals(
            Lang.tv_subscribe_toast_repicked to listOf<Any>("Group A"),
            tvSubscribeRepickToast(RepickResult.Picked(testPicked("Group A")), title = "作品"),
        )
        // 暂无匹配 (还没有版本) 时再按也是重挑: 挑不出说找到后自动选择, 一时挑不定说完成后自动生效
        assertEquals(Lang.tv_subscribe_toast_repick_missing to emptyList<Any>(), tvSubscribeRepickToast(RepickResult.Missing(null), title = "作品"))
        assertEquals(Lang.tv_subscribe_toast_repicking to emptyList<Any>(), tvSubscribeRepickToast(RepickResult.Picking, title = "作品"))
        // 写不进、这一部不订了
        assertEquals(Lang.tv_subscribe_review_toast_failed to emptyList<Any>(), tvSubscribeRepickToast(null, title = "作品"))
    }

    @Test
    fun `pressing auto on a pinned version switches back to auto`() {
        assertEquals(Lang.tv_subscribe_toast_version_auto to emptyList<Any>(), tvSubscribeUnpinToast(saved = true))
        assertEquals(Lang.tv_subscribe_review_toast_failed to emptyList<Any>(), tvSubscribeUnpinToast(saved = false))
    }
}
