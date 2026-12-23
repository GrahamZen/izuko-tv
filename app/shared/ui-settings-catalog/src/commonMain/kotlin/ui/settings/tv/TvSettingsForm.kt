/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import androidx.compose.runtime.Immutable
import org.jetbrains.compose.resources.StringResource

/**
 * **要打字的设置** (地址、账号密码、一行一条的规则) 写成一张表单: 几个输入框, 加上不依赖界面的读写 (直接读写设置仓库). 三处照它画:
 * - 触屏设置页 (平板、iPad、手机): 点这一行弹出表单 (见 TouchSettingsFormDialog);
 * - 电视设置页: 说明栏画 Web 控制台那一页的码 ([page]), 在手机上填;
 * - Web 控制台: 按它画一张卡片 (见 ui-tv 的 RemoteSettingsForms).
 *
 * 加一项要打字的设置 = 写一张表单, 用 [TvSettingsItemsBuilder.form] 挂进清单. 表单只装要打字的: 同一组里的开关与单选
 * 仍是清单里的原生行, 在电视与触屏页上直接改. 要在手机上当场改的, 控制台另外画: 跟着一张表单的单选写成 [TvSettingsForm.choice] (代理方式),
 * Bangumi 各条线路与弹幕屏蔽规则各有一张卡片 (ui-tv 的 RemoteBangumiRoutes、RemoteDanmakuRules).
 *
 * 读写都在调用方的协程里跑 (电视与触屏页在界面协程, 控制台在请求线程), 读写本身挂起; 出错 (格式不对) 时整次不存, [TvFormResult] 说哪里不对.
 */
class TvSettingsForm(
    /** 控制台接口与网页里认它的名字, 全清单唯一. */
    val key: String,
    /** 在控制台的哪一页 (电视上的码打开的就是那一页). */
    val page: TvFormPage,
    val fields: List<TvFormField>,
    /** 各输入框此刻的值. */
    val load: suspend () -> TvFormData,
    /** 存: 先校验, 不对就整次不存. 参数按 [TvFormField.id] 给输入框里的字 (原样, 没去空白). */
    val save: suspend (Map<String, String>) -> TvFormResult,
    /** 输入框下面现算的一段 (如订阅上次拉到多少); 给 null 时不写. */
    val status: (suspend () -> TvText?)? = null,
    /** 「保存」旁边的按钮 (如测试连接、立即更新), 都按存好的值做. */
    val actions: List<TvFormAction> = emptyList(),
    /** 跟着这张表单的单选, 只有控制台画 (见 [TvFormChoice]). */
    val choice: TvFormChoice? = null,
    /** 这台设备上有没有这一项 (如 PikPak 只在有它的平台): 没有时三处都不列. */
    val available: () -> Boolean = { true },
)

/** 表单在 Web 控制台的哪一页: 设置标签里的一组, 或数据源标签的 BT 页. [fragment] 是控制台地址里的 `#` 段. */
enum class TvFormPage(val id: String, val fragment: String) {
    Play("play", "#settings/play"),
    Network("network", "#settings/network"),
    Bt("bt", "#sources/bt"),
}

/** 表单里的一个输入框. [label] 为 null = 只有这一个框, 不另写名字 (表单的标题就是它). */
sealed class TvFormField(val id: String, val label: TvText?, val placeholder: TvText?) {
    /** 一行字. [url] = 填的是网址或地址 (网址键盘, 不自动纠错). */
    class Text(id: String, label: TvText?, placeholder: TvText? = null, val url: Boolean = false) : TvFormField(id, label, placeholder)

    /** 密码: 只写不读 —— 不回显, 留空 = 不改 (存过的给 [TvFormData.secretsSet], 输入框里提示「已设置，留空则不改」). */
    class Password(id: String, label: TvText?) : TvFormField(id, label, null)

    /** 一行一条的多行输入 ([splitCommas] 时逗号也算分隔, 见 [splitFormLines]). */
    class Lines(id: String, label: TvText?, placeholder: TvText? = null, val splitCommas: Boolean = false) : TvFormField(id, label, placeholder)
}

/** 表单此刻的值: [values] 按输入框 id (多行的一行一条用换行接起来; 密码不给), [secretsSet] 是存过的密码框. */
@Immutable
class TvFormData(val values: Map<String, String>, val secretsSet: Set<String> = emptySet())

/** 表单上「保存」旁边的一颗按钮. [key] 是控制台接口里认它的名字. */
class TvFormAction(val key: String, val label: StringResource, val run: suspend () -> TvFormResult)

/**
 * 跟着一张表单的单选 (如代理方式: 用不用填好的地址). 控制台画在输入框上面, 点了就生效, 不用按保存; 电视与触屏页上它是清单里自己的一行.
 * [options] 是此刻能选的 (值与名字), [current] 是选着的那个值, [select] 改成 [options] 里的一个.
 */
class TvFormChoice(
    val label: TvText,
    val options: suspend () -> List<Pair<String, TvText>>,
    val current: suspend () -> String,
    val select: suspend (String) -> TvFormResult,
)

/** 存或按了按钮的结果: [message] 给人看的一句; [details] 是一条条明细 (如测试连接各服务的结果). */
@Immutable
class TvFormResult(val ok: Boolean, val message: TvText?, val details: List<TvFormDetail> = emptyList())

/** 结果里的一条明细: 名字、结果, [ok] = 这一条成了; [icon] 画在名字左边 (如测试连接里各项服务的标志, 控制台不画). */
@Immutable
class TvFormDetail(val name: TvText, val value: TvText, val ok: Boolean, val icon: TvIcon? = null)

fun tvFormOk(message: TvText?, details: List<TvFormDetail> = emptyList()): TvFormResult = TvFormResult(true, message, details)

fun tvFormError(message: TvText): TvFormResult = TvFormResult(false, message)

/** 一行一条的输入拆成列表: 去掉首尾空白与空行, 重复的只留第一个; [splitCommas] 时中英文逗号也算分隔. */
fun splitFormLines(raw: String, splitCommas: Boolean = false): List<String> {
    val separators = if (splitCommas) charArrayOf('\n', ',', '，') else charArrayOf('\n')
    return raw.split(*separators).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}
