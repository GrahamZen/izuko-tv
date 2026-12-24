/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_network_bangumi_endpoint
import me.him188.ani.app.ui.lang.settings_network_bangumi_endpoint_description
import me.him188.ani.app.ui.lang.settings_network_bangumi_mirror_credentials_cancel
import me.him188.ani.app.ui.lang.settings_network_bangumi_mirror_switch_allow
import me.him188.ani.app.ui.lang.settings_network_bangumi_mirror_switch_logout
import me.him188.ani.app.ui.lang.settings_network_bangumi_mirror_switch_message
import me.him188.ani.app.ui.lang.settings_network_bangumi_mirror_switch_title
import me.him188.ani.app.ui.lang.tv_settings_form_saved
import me.him188.ani.app.ui.settings.tv.BangumiRouteState
import me.him188.ani.app.ui.settings.tv.BangumiRouteSwitch
import me.him188.ani.app.ui.settings.tv.TvText
import me.him188.ani.app.ui.settings.tv.resolveTvText
import me.him188.ani.app.ui.settings.tv.tvText
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.koin.mp.KoinPlatform

/**
 * Web 控制台「设置 → 网络」的「Bangumi 连接方式」卡片: 每条线路一个勾, 加上「登录与收藏同步也经过镜像」, 勾了就生效. 连不上 Bangumi 的人
 * 多半正拿着手机在控制台登录, 要当场能改. 名字、说明与要问的话取自 [BangumiRouteSwitch], 与电视设置页同一份; 自建镜像的地址是旁边那张表单
 * ([RemoteSettingsForms]).
 *
 * `api/settings/bangumi/routes`: GET 给这张卡片; POST 改一项 (`key`、`on`). 改之前要先问的 (允许凭证经过镜像、登录着却只剩镜像) 不改,
 * 回 `ask`, 带上选中的 `answer` 再提交一次才改. 每次都回这张卡片现在的样子 (`card`).
 */
internal object RemoteBangumiRoutes {
    const val PATH = "api/settings/bangumi/routes"

    private const val ANSWER_CONFIRM = "confirm"
    private const val ANSWER_ALLOW = "allow"
    private const val ANSWER_LOGOUT = "logout"

    private val logger = logger<RemoteBangumiRoutes>()

    private val settings get() = KoinPlatform.getKoin().get<SettingsRepository>().bangumiEndpointSettings

    fun handle(request: LanHttpRequest): JsonObject = runBlocking {
        if (request.method == "POST") change(request.formFields()) else card(BangumiRouteState.read())
    }

    private suspend fun change(fields: Map<String, String>): JsonObject {
        val state = BangumiRouteState.read()
        val key = fields["key"].orEmpty()
        val on = fields["on"] == "1"
        val switch = BangumiRouteSwitch.entries.firstOrNull { it.id == key && it.isVisible(state) }
            ?: return reply(false, tr("没有这一项设置：{0}", key))
        return when (val outcome = decide(state, switch, on, fields["answer"].orEmpty())) {
            Outcome.LastRoute -> reply(false, tr("至少保留一条线路：请先打开其他线路，再关闭这一条"))
            is Outcome.Ask -> reply(false, "", ask = describe(outcome.question))
            is Outcome.Save -> {
                if (outcome.logout) {
                    val loggedOut = RemoteAccount.logout()
                    if (loggedOut["ok"] != JsonPrimitive(true)) return loggedOut
                }
                settings.update {
                    val target = switch.turned(this, on)
                    if (outcome.allowCredentials) target.copy(allowCredentialsViaMirror = true) else target
                }
                logger.info { "Remote control set Bangumi route $key=$on: allowCredentials=${outcome.allowCredentials}, logout=${outcome.logout}" }
                reply(true, resolveTvText(tvText(Lang.tv_settings_form_saved)))
            }
        }
    }

    /** 改一项的结果: 存 (顺带允许凭证经过镜像, 或先退出登录), 先问一句, 或关的是最后一条能用的线路 (不许). */
    internal sealed interface Outcome {
        data class Save(val allowCredentials: Boolean = false, val logout: Boolean = false) : Outcome

        data class Ask(val question: Question) : Outcome

        data object LastRoute : Outcome
    }

    /** 弹给用户的一句: 各个选择的 `answer` 与名字, [danger] 的那个用红字. */
    internal data class Question(val title: TvText?, val text: TvText, val choices: List<Pair<String, TvText>>, val danger: String? = null)

    /** [answer] 是网页上弹窗里选的那一个; 空 = 还没问过. 问的不是这一句的答案不算数. */
    internal fun decide(state: BangumiRouteState, switch: BangumiRouteSwitch, on: Boolean, answer: String): Outcome {
        val after = state.copy(settings = switch.turned(state.settings, on))
        val usable = BangumiRouteSwitch.entries.filter { it.route != null && it.isVisible(after) && it.isOn(after.settings) }
        if (usable.isEmpty()) return Outcome.LastRoute
        if (switch.needsMirrorConsent(state, on)) {
            return when (answer) {
                ANSWER_ALLOW -> Outcome.Save(allowCredentials = true)
                ANSWER_LOGOUT -> Outcome.Save(logout = true)
                else -> Outcome.Ask(MIRROR_CONSENT)
            }
        }
        val confirm = switch.confirm(state, on)
        if (confirm == null || answer == ANSWER_CONFIRM) return Outcome.Save()
        return Outcome.Ask(
            Question(
                confirm.title, confirm.text, listOf(ANSWER_CONFIRM to confirm.confirmLabel),
                danger = ANSWER_CONFIRM.takeIf { confirm.destructive },
            ),
        )
    }

    /** 登录着改成只剩第三方镜像: 同电视上的 MirrorSwitchConsentDialog. */
    private val MIRROR_CONSENT = Question(
        tvText(Lang.settings_network_bangumi_mirror_switch_title),
        tvText(Lang.settings_network_bangumi_mirror_switch_message),
        listOf(
            ANSWER_ALLOW to tvText(Lang.settings_network_bangumi_mirror_switch_allow),
            ANSWER_LOGOUT to tvText(Lang.settings_network_bangumi_mirror_switch_logout),
        ),
    )

    private suspend fun card(state: BangumiRouteState): JsonObject {
        // 挂起调用都放在 buildJsonObject 外面 (它的构建块不是协程)
        val title = resolveTvText(tvText(Lang.settings_network_bangumi_endpoint))
        val description = resolveTvText(tvText(Lang.settings_network_bangumi_endpoint_description))
        val items = BangumiRouteSwitch.entries.filter { it.isVisible(state) }
            .map { Triple(it, resolveTvText(tvText(it.title)), resolveTvText(it.description(state))) }
        return buildJsonObject {
            put("title", title)
            put("description", description)
            putJsonArray("items") {
                for ((switch, name, text) in items) addJsonObject {
                    put("key", switch.id)
                    put("title", name)
                    put("description", text)
                    put("on", switch.isOn(state.settings))
                }
            }
        }
    }

    private suspend fun describe(question: Question): JsonObject {
        val title = question.title?.let { resolveTvText(it) }
        val text = resolveTvText(question.text)
        val choices = question.choices.map { (answer, label) -> answer to resolveTvText(label) }
        val cancel = resolveTvText(tvText(Lang.settings_network_bangumi_mirror_credentials_cancel))
        return buildJsonObject {
            title?.let { put("title", it) }
            put("text", text)
            putJsonArray("choices") {
                for ((answer, label) in choices) addJsonObject {
                    put("answer", answer)
                    put("label", label)
                    if (answer == question.danger) put("danger", true)
                }
            }
            put("cancel", cancel)
        }
    }

    private suspend fun reply(ok: Boolean, message: String, ask: JsonObject? = null): JsonObject {
        val card = card(BangumiRouteState.read())
        return buildJsonObject {
            put("ok", ok)
            put("message", message)
            ask?.let { put("ask", it) }
            put("card", card)
        }
    }
}

/**
 * 「Bangumi 连接方式」卡片 (`#set-bangumi`, 接口见 [RemoteBangumiRoutes]): 勾了就提交, 按电视回的样子重画 —— 没改成 (要先问、最后一条线路)
 * 时勾自己回去. 读: 进设置标签、存了表单 (自建镜像的地址会多出或去掉一条线路)、电视上改了线路时.
 */
internal val BANGUMI_ROUTES_SCRIPT = """
(function () {
  var box = document.getElementById('set-bangumi');
  if (!box) return;
  function hint(s) { return s ? '<p class="hint">' + esc(s).replace(/\n+/g, '<br>') + '</p>' : ''; }
  function render(c) {
    if (!c || !c.items) return;
    box.innerHTML = '<div class="card set-card"><div class="set-title">' + esc(c.title) + '</div>' + hint(c.description) +
      c.items.map(function (x) {
        // 凭证那一项只管上面的社区镜像, 往里缩一格
        return '<div' + (x.key === 'credentials' ? ' style="margin-left:22px"' : '') + '><label class="toggle"><input type="checkbox" data-bgm-route="' +
          esc(x.key) + '"' + (x.on ? ' checked' : '') + '>' + esc(x.title) + '</label>' + hint(x.description) + '</div>';
      }).join('') + '</div>';
  }
  function load() { getJson('${RemoteBangumiRoutes.PATH}').then(render).catch(function () {}); }
  window.loadBangumiRoutes = load;
  function send(key, on, answer) {
    [].forEach.call(box.querySelectorAll('input'), function (i) { i.disabled = true; });
    post('${RemoteBangumiRoutes.PATH}', { key: key, on: on ? '1' : '', answer: answer }).then(function (r) {
      if (r.card) render(r.card); else load();
      if (r.ask) { ask(r.ask, function (a) { send(key, on, a); }); return; }
      if (r.message) toast(r.message);
      if (r.ok && window.loadAccount) window.loadAccount();
    }).catch(function () { load(); fail(); });
  }
  // 要先问的一句: 说明分段, 几个选择竖排, 最后是取消; 点外面也算取消
  function ask(q, choose) {
    var old = document.getElementById('login-dlg');
    if (old) old.remove();
    var d = document.createElement('div');
    d.id = 'login-dlg';
    d.innerHTML = '<div class="link-dlg-box" role="dialog" aria-modal="true">' + (q.title ? '<div class="link-dlg-t">' + esc(q.title) + '</div>' : '') +
      q.text.split(/\n+/).map(function (p) { return '<p class="dlg-p">' + esc(p) + '</p>'; }).join('') +
      '<div class="dlg-acts">' + q.choices.map(function (c) {
        return '<button type="button" class="ghost" data-answer="' + esc(c.answer) + '"' + (c.danger ? ' style="color:var(--err)"' : '') + '>' + esc(c.label) + '</button>';
      }).join('') + '<button type="button" class="primary" data-answer="">' + esc(q.cancel) + '</button></div></div>';
    d.addEventListener('click', function (e) {
      var b = e.target.closest('[data-answer]');
      if (!b && e.target !== d) return;
      d.remove();
      var a = b ? b.getAttribute('data-answer') : '';
      if (a) choose(a);
    });
    document.body.appendChild(d);
  }
  box.addEventListener('change', function (e) {
    var key = e.target.getAttribute('data-bgm-route');
    if (key) send(key, e.target.checked, '');
  });
})();
""".trimIndent()

/** 服务端回的那一句 (译文表见 [REMOTE_I18N_TABLE]); 卡片上的字由服务端按电视的语言给, 不走译文表. */
internal fun bangumiRoutesTexts() = listOf(
    RemoteText(
        "至少保留一条线路：请先打开其他线路，再关闭这一条",
        "At least one route must stay on. Turn on another route before turning this one off.",
        "至少保留一條線路：請先打開其他線路，再關閉這一條",
        "至少保留一條線路：請先開啟其他線路，再關閉這一條",
    ),
)
