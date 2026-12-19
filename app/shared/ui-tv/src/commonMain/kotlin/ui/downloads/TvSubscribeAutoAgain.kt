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
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_failed
import me.him188.ani.app.ui.lang.tv_subscribe_toast_repick_aired
import me.him188.ani.app.ui.lang.tv_subscribe_toast_repick_missing
import me.him188.ani.app.ui.lang.tv_subscribe_toast_repicked
import me.him188.ani.app.ui.lang.tv_subscribe_toast_repicking
import me.him188.ani.app.ui.lang.tv_subscribe_toast_version_auto
import org.jetbrains.compose.resources.StringResource

/**
 * 版本列表里按「自动」(订阅详情与下载管理开的版本列表、「暂时没有版本」通知的「选择版本…」三处共用): [pinned] (指定着) 的改回自动
 * ([TvSubscribeModel.setVersion]; 自动挑的那一路不动, 只是不再用指定的); 已经是自动的 (有版本、还没有版本、查完没有都算) 照此刻的偏好重挑
 * (R9, [TvSubscribeModel.repickAuto]). 返回存上了没有与要说的那一句 ([tvSubscribeUnpinToast] / [tvSubscribeRepickToast]).
 */
internal suspend fun tvSubscribeAutoAgain(subjectId: Int, title: String, pinned: Boolean, model: TvSubscribeModel): TvSubscribeAutoAgain {
    if (pinned) {
        val saved = model.setVersion(subjectId, VersionChoice.Auto)
        return TvSubscribeAutoAgain(saved, tvSubscribeUnpinToast(saved).text())
    }
    // 照「播出后」通知的: 不在后台选版本, 重挑不会动, 照实说
    if (model.snapshot.value?.of(subjectId)?.airedOnly == true) return TvSubscribeAutoAgain(true, getStringOffMain(Lang.tv_subscribe_toast_repick_aired))
    val result = model.repickAuto(subjectId)
    return TvSubscribeAutoAgain(result != null, tvSubscribeRepickToast(result, title).text())
}

/** [tvSubscribeAutoAgain] 的结果: 存上了没有 [saved], 提示 [message] */
internal class TvSubscribeAutoAgain(val saved: Boolean, val message: String)

/** 指定的改回自动: 存上了说改回自动, 没存上说暂时无法保存 */
internal fun tvSubscribeUnpinToast(saved: Boolean): Pair<StringResource, List<Any>> =
    (if (saved) Lang.tv_subscribe_toast_version_auto else Lang.tv_subscribe_review_toast_failed) to emptyList()

/**
 * 已经是自动时再按「自动」的结果 [result] 写成哪一句: 挑定了说挑到哪一路 (没变也说, 去掉番名 [title]), 挑不出说暂无符合当前偏好的、找到后自动选择,
 * 一时挑不定说完成后自动生效, 写不进 (null) 说暂时无法保存.
 */
internal fun tvSubscribeRepickToast(result: RepickResult?, title: String): Pair<StringResource, List<Any>> = when (result) {
    is RepickResult.Picked -> Lang.tv_subscribe_toast_repicked to listOf(tvSubscribeShortVersionLabel(result.version.label, listOf(title)))
    is RepickResult.Missing -> Lang.tv_subscribe_toast_repick_missing to emptyList()
    RepickResult.Picking -> Lang.tv_subscribe_toast_repicking to emptyList()
    null -> Lang.tv_subscribe_review_toast_failed to emptyList()
}

private suspend fun Pair<StringResource, List<Any>>.text(): String = getStringOffMain(first, *second.toTypedArray())
