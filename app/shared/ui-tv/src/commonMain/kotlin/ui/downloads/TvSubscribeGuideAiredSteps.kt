/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_guide_add_after_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_add
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_add_after
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_add_touch
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_bind_note
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_done_step1
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_done_step2
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_done_step2_touch
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_done_step3
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_done_step4
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_reminders
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_reminders_finished
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_reminders_finished_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_reminders_time
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_reminders_time_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_reminders_tip
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_reminders_tip_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_reminders_touch
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_tracked_how
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_tracked_title
import org.jetbrains.compose.resources.stringResource

/*
 * 订阅引导里播出提醒那条 (产品设计 §15「引导」的播出提醒表): 第 1 页之后只有订阅作品、新集提醒、完成三步, 版式同跟踪版本那两条
 * (TvSubscribeGuideSteps.kt 的 TvGuideStepLayout、TvGuideDoneLayout), 示意图在 TvSubscribeGuideMocks.kt.
 */

/** 播出提醒那条第 [step] 步的内容 (第 1 页三条路线共用, 不在这里) */
@Composable
internal fun TvGuideAiredStepContent(data: TvGuideData, step: TvSubscribeGuideStep, actions: TvGuideActions) {
    when (step) {
        TvSubscribeGuideStep.ADD -> TvGuideAiredAddStep(data, actions)
        TvSubscribeGuideStep.DONE -> TvGuideAiredDoneStep(data, actions)
        else -> TvGuideAiredRemindersStep()
    }
}

/**
 * 订阅作品: 示意图是海报墙上的收藏菜单与订上后的提示 (① 菜单里的「订阅」, ② 提示); 右边一句怎么订、订上以后怎样, 右下提示订阅的收藏状态
 * (在这台设备上改成这些状态时直接订上) 与「导入收藏 ›」. 一按就订上, 不写提示.
 */
@Composable
private fun TvGuideAiredAddStep(data: TvGuideData, actions: TvGuideActions) {
    TvGuideStepLayout(
        mock = { TvGuideAiredSubscribeMock() },
        tip = null,
        sections = listOf(
            // 平板的侧边栏一直列着「订阅」 (见 TvSubscribeFlow.shownInRail)
            TvGuideSection(null, if (LocalTvTouchInputEnabled.current) Lang.tv_subscribe_guide_aired_add_touch else Lang.tv_subscribe_guide_aired_add),
            TvGuideSection(Lang.tv_subscribe_guide_add_after_head, Lang.tv_subscribe_guide_aired_add_after),
        ),
    ) {
        TvGuideSubscribeBindingBox(data, actions, Lang.tv_subscribe_guide_aired_bind_note)
    }
}

/**
 * 新集提醒: 示意图是一页海报墙与右上角「第 N 集已播出」的横幅 (① 横幅, ② 侧边栏「通知」); 右边按播出时间提醒、整部播完时怎样,
 * 右下一块写想等资源出来再提醒或自动下载就去设置里改成「跟踪版本」. 这一步没有设置可改.
 */
@Composable
private fun TvGuideAiredRemindersStep() {
    val touch = LocalTvTouchInputEnabled.current
    TvGuideStepLayout(
        mock = { TvGuideAiredBannerMock() },
        tip = TvGuideTip(Lang.tv_subscribe_guide_aired_reminders_tip_title, Lang.tv_subscribe_guide_aired_reminders_tip),
        sections = listOf(
            TvGuideSection(null, if (touch) Lang.tv_subscribe_guide_aired_reminders_touch else Lang.tv_subscribe_guide_aired_reminders),
            TvGuideSection(Lang.tv_subscribe_guide_aired_reminders_time_head, Lang.tv_subscribe_guide_aired_reminders_time),
            TvGuideSection(Lang.tv_subscribe_guide_aired_reminders_finished_head, Lang.tv_subscribe_guide_aired_reminders_finished),
        ),
    ) {
        TvGuideBox {
            TvGuideBoxTitle(stringResource(Lang.tv_subscribe_guide_aired_tracked_title))
            TvGuideNote(stringResource(Lang.tv_subscribe_guide_aired_tracked_how))
        }
    }
}

/**
 * 完成: 左边四条小结 (平板模式第 2 条换成点按的说法), 右边两张收藏状态清单各一行, 下面「导入收藏 ›」. 不列订阅方式:
 * 要换就退回第 1 页, 或之后去设置里改.
 */
@Composable
private fun TvGuideAiredDoneStep(data: TvGuideData, actions: TvGuideActions) {
    val summary = listOf(
        Lang.tv_subscribe_guide_aired_done_step1,
        if (LocalTvTouchInputEnabled.current) Lang.tv_subscribe_guide_aired_done_step2_touch else Lang.tv_subscribe_guide_aired_done_step2,
        Lang.tv_subscribe_guide_aired_done_step3,
        Lang.tv_subscribe_guide_aired_done_step4,
    )
    TvGuideDoneLayout(summary, extra = null, footer = { TvGuideImportRow(actions) }) {
        TvGuideBindingRows(data, actions)
    }
}
