/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.dialogs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

/*
 * 弹窗里开弹窗: 同一件事的下一步、面板大小也兼容的, 在同一个弹窗里换页 (不经这里); 去做另一件事、或下一步的面板大小跟这一个明显不兼容的
 * 换一个窗口, 换的那一次两边都不播窗口动画, 新窗口画出第一帧再藏起旧的面板、随后撤掉旧窗口 —— 压暗一直在, 看着就是面板直接换了,
 * 不会一暗一亮、不会两段动画、中间不空一下. 返回 (换回原来那一个) 同样. 第一次打开、最后关掉照常有动画.
 * 宿主用 [AniDialogSwitch] 列此刻开着哪一个; 各个弹窗外壳在窗口内容的最外层套 [DialogWindowSwitchScope].
 */

/**
 * 一次换: 换走的那一个窗口登记怎么藏起它的面板 ([hideLeaving]: 窗口与压暗留着, 只是面板不画), 换进来的画出第一帧后照它藏起 ([hide]),
 * 免得两个面板叠着多露几帧 (旧的被新窗口的压暗压着, 像一层暗影). 套在外面一层还没换完的那一次里时 ([parent]), 连外面换走的一起藏.
 */
@Stable
class DialogSwitchHandoff internal constructor(private val parent: DialogSwitchHandoff? = null) {
    internal var hideLeaving: (() -> Unit)? = null

    /** 藏起换走的面板: 这一次的, 与外面那一层同时在换的 */
    internal fun hide() {
        hideLeaving?.invoke()
        parent?.hide()
    }
}

/** [AniDialogSwitch] 里一个弹窗窗口此刻的角色 (见 [DialogWindowSwitchScope]) */
@Stable
sealed interface DialogSwitchRole {
    /** 平常: 窗口照它自己的动画开、关 */
    data object Normal : DialogSwitchRole

    /** 换进来的: 不播进场动画, 画出第一帧后藏起换走的面板 ([handoff]), 再报 [onShown] (宿主这时撤掉换走的那一个) */
    class Entering(val handoff: DialogSwitchHandoff, val onShown: () -> Unit) : DialogSwitchRole

    /** 换走的: 留到换进来的画出来 (那时面板先藏起, 照 [handoff]), 撤的时候不播退场动画 */
    class Leaving(val handoff: DialogSwitchHandoff) : DialogSwitchRole
}

/** 包着这一段的 [AniDialogSwitch] 给它的角色; 不在 [AniDialogSwitch] 里为 [DialogSwitchRole.Normal] */
val LocalDialogSwitchRole = staticCompositionLocalOf<DialogSwitchRole> { DialogSwitchRole.Normal }

/**
 * 弹窗外壳 (包 [androidx.compose.ui.window.Dialog] 的那些) 在窗口内容的最外层调: 照 [LocalDialogSwitchRole] 改这个窗口的动画, 换进来的画出第一帧时报一声
 * (见 [DialogSwitchRole]). 里面的内容再开的弹窗照平常 (角色只管这一个窗口).
 */
@Composable
fun DialogWindowSwitchScope(content: @Composable () -> Unit) {
    DialogWindowSwitchTransition(LocalDialogSwitchRole.current)
    CompositionLocalProvider(LocalDialogSwitchRole provides DialogSwitchRole.Normal, content = content)
}

/**
 * [Dialog] 套上 [DialogWindowSwitchScope]: 自己包 [Dialog] 的弹窗外壳都用它, 放在 [AniDialogSwitch] 里换窗口时不播动画.
 */
@Composable
fun AniDialog(onDismissRequest: () -> Unit, properties: DialogProperties = DialogProperties(), content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        DialogWindowSwitchScope(content)
    }
}

/**
 * 照 [role] 改当前弹窗窗口的动画 ([DialogSwitchRole.Entering] / [DialogSwitchRole.Leaving] 不播, [DialogSwitchRole.Normal] 照窗口原来的);
 * [DialogSwitchRole.Leaving] 时登记怎么藏起这个窗口的面板, [DialogSwitchRole.Entering] 时窗口画出第一帧后照它藏起换走的, 再报
 * [DialogSwitchRole.Entering.onShown]. 在 Dialog 的内容里调 (同 [DialogWindowDimAmount]).
 */
@Composable
internal expect fun DialogWindowSwitchTransition(role: DialogSwitchRole)

/**
 * 弹窗换弹窗的宿主: 此刻开着 [current] 那一个 ([content] 画它, 里面是一个弹窗窗口; null = 都不开). [current] 从一个换成另一个时两个窗口都留着:
 * 新的不播进场动画、画出第一帧后撤掉旧的, 旧的撤的时候不播退场动画; 从没有到有、从有到没有照常. 返回 (换回原来那一个) 同样是一次换.
 * 新的迟迟画不出来 (内容没开窗口、外壳没套 [DialogWindowSwitchScope]) 时等 [DIALOG_SWITCH_TIMEOUT] 也撤掉旧的.
 * [current] 按相等认是不是同一个 (同一个不算换). 放在外面一层 [AniDialogSwitch] 的一个里面时 (如通知中心换成的确认弹窗, 它自己又在几页之间换),
 * 这一层没在换的时候开着的那个照外面那一层给的角色 (外面换进来、换走的是它); 外面那一次还没换完这一层就换了 (换进来的那个还没画出来又换成了别的),
 * 这一层换进来的那个画出来时连外面那一次一起办完 (藏起外面换走的面板、报外面画出来了), 不等外面超时.
 * [content] 给的每一个都要当场开窗口: 先不开窗口的 (等一会儿才出的转圈) 别交进来, 那时 [current] 给 null, 换走的照旧留着直到新的画出来.
 */
@Composable
fun <K : Any> AniDialogSwitch(current: K?, content: @Composable (K) -> Unit) {
    val outer = LocalDialogSwitchRole.current
    val state = remember { DialogSwitchState<K>() }
    val leaving = state.update(current, outer)
    if (leaving != null && current != null) {
        val switch = state.switch
        LaunchedEffect(switch) {
            delay(DIALOG_SWITCH_TIMEOUT)
            state.settle(switch)
        }
    }
    // 换走的在前、换进来的在后 (后开的窗口在上面); 按 key 认, 撤掉旧的时新的不重开
    for (item in listOfNotNull(leaving, current)) {
        key(item) {
            val role = when {
                item == leaving -> state.leavingRole()
                leaving != null -> state.entering()
                else -> outer
            }
            CompositionLocalProvider(LocalDialogSwitchRole provides role) {
                content(item)
            }
        }
    }
}

/**
 * [AniDialogSwitch] 的状态: 开着的那一个与换走、还留着的那一个. 换的那一下要在同一次组合里就留住旧的 (不然它的窗口当场关掉), 所以在组合里照
 * 宿主给的同步算 ([update]); 撤掉旧的 ([settle]) 从窗口回调来, 经 [settledSwitch] 让宿主重组. 每换一次记一个序号 [switch], 撤的只认这一次的.
 */
internal class DialogSwitchState<K : Any> {
    private var shown: K? = null
    private var leaving: K? = null
    private var handoff = DialogSwitchHandoff()
    private var outerEntering: DialogSwitchRole.Entering? = null
    private var enteringRole: DialogSwitchRole.Entering? = null
    private var leavingRole: DialogSwitchRole.Leaving? = null

    /** 第几次换 (开、关也算一次) */
    var switch: Int = 0
        private set

    /** 撤掉了换走的那一次换的序号 */
    private var settledSwitch by mutableIntStateOf(0)

    /** 宿主此刻要开 [current]: 从一个换成另一个记下换走的那一个 (之前还没撤掉的换走的直接撤). 返回还留着的换走的那一个. 在组合里调 */
    fun update(current: K?, outer: DialogSwitchRole = DialogSwitchRole.Normal): K? {
        if (current != shown) {
            leaving = if (shown != null && current != null) shown else null
            shown = current
            switch++
            // 外面那一层这一次还没换完: 这一次换进来的画出来时连它一起办 (见 AniDialogSwitch)
            outerEntering = outer as? DialogSwitchRole.Entering
            handoff = DialogSwitchHandoff(parent = outerEntering?.handoff)
            enteringRole = null
            leavingRole = null
        }
        if (settledSwitch == switch) leaving = null
        return leaving
    }

    /** 这一次换进来的那一个的角色 (同一次换给同一个, 免得窗口反复重设) */
    fun entering(): DialogSwitchRole.Entering {
        enteringRole?.let { return it }
        val switch = switch
        val outer = outerEntering
        return DialogSwitchRole.Entering(handoff) {
            settle(switch)
            outer?.onShown()
        }.also { enteringRole = it }
    }

    /** 这一次换走的那一个的角色 */
    fun leavingRole(): DialogSwitchRole.Leaving = leavingRole ?: DialogSwitchRole.Leaving(handoff).also { leavingRole = it }

    /** 第 [switch] 次换进来的画出来了 (或等够了): 还是这一次的就撤掉换走的 */
    fun settle(switch: Int) {
        if (switch == this.switch) settledSwitch = switch
    }
}

/** 换进来的窗口最多等它画出来这么久, 过了照样撤掉换走的 */
internal val DIALOG_SWITCH_TIMEOUT = 1.seconds
