/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import me.him188.ani.app.data.repository.player.DanmakuRegexFilterRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.koin.mp.KoinPlatform

/**
 * Web 控制台「设置 → 播放与弹幕」的「弹幕屏蔽词」卡片: 总开关, 已有的规则逐条启停与删除 (与电视设置页「弹幕正则过滤器管理」同一份数据).
 * 改了即生效, 正在播的那一集马上按新规则重新过滤. 加一条走设置清单里的表单 (`api/settings/form/save`, `form` = [ADD_FORM]), 校验在那边.
 *
 * `api/settings/danmaku/rules`: GET 给开关与各条规则; POST 改 (`op` = `enable` 总开关 / `toggle` 一条 / `delete` 一条), 回改完的样子.
 */
internal object RemoteDanmakuRules {
    const val PATH = "api/settings/danmaku/rules"

    /** 加规则的那张表单 (TvSettingsForms.danmakuRule): 它的输入框画在这张卡片里, 不另成一张. */
    const val ADD_FORM = "danmakuRule"

    private val logger = logger<RemoteDanmakuRules>()

    private val filterConfig get() = KoinPlatform.getKoin().get<SettingsRepository>().danmakuFilterConfig
    private val rules: DanmakuRegexFilterRepository get() = KoinPlatform.getKoin().get()

    fun handle(request: LanHttpRequest): JsonObject = runBlocking {
        if (request.method == "POST") change(request.formFields()) else reply(true, "")
    }

    private suspend fun change(fields: Map<String, String>): JsonObject {
        val op = fields["op"].orEmpty()
        val on = fields["on"] == "1"
        if (op == "enable") {
            filterConfig.update { copy(enableRegexFilter = on) }
            logger.info { "Remote control set danmaku filter enabled=$on" }
            return reply(true, if (on) tr("已启用弹幕屏蔽") else tr("已关闭弹幕屏蔽"))
        }
        // 仓库按整个对象相等来删、来换: 用刚读出来的那份, 网页上的可能已经过时
        val rule = rules.flow.first().find { it.id == fields["id"] } ?: return reply(false, tr("找不到这条屏蔽词"))
        return when (op) {
            "toggle" -> {
                rules.update(rule.id, rule.copy(enabled = on))
                reply(true, "")
            }

            "delete" -> {
                rules.remove(rule)
                reply(true, tr("已删除"))
            }

            else -> reply(false, tr("没有这一项设置：{0}", op))
        }
    }

    private suspend fun reply(ok: Boolean, message: String): JsonObject {
        val enabled = filterConfig.flow.first().enableRegexFilter
        val list = rules.flow.first()
        return buildJsonObject {
            put("ok", ok)
            put("message", message)
            put("enabled", enabled)
            putJsonArray("rules") {
                for (rule in list) addJsonObject {
                    put("id", rule.id)
                    put("regex", rule.regex)
                    // 从别处导入的规则才有名字
                    if (rule.name.isNotBlank()) put("name", rule.name)
                    put("on", rule.enabled)
                }
            }
        }
    }
}

/** 「弹幕屏蔽词」卡片 (`#set-dmrules`, 接口见 [RemoteDanmakuRules]). 进设置标签时读; 改完按电视回的样子重画, 没加成的字留在框里. */
internal val DANMAKU_RULES_SCRIPT = """
(function () {
  var box = document.getElementById('set-dmrules');
  if (!box) return;
  function render(d) {
    var typed = box.querySelector('input[name=regex]');
    typed = typed ? typed.value : '';
    box.innerHTML = '<div class="card set-card"><div class="set-title">' + T('弹幕屏蔽词') + '</div>' +
      '<label class="toggle"><input type="checkbox" data-dmr="enable"' + (d.enabled ? ' checked' : '') + '>' + T('启用屏蔽（关掉后下面的规则都不生效）') + '</label>' +
      (d.rules.length ? '<div class="dmr-list">' + d.rules.map(function (x) {
        return '<div class="dmr-item"><label><input type="checkbox" data-dmr="toggle" data-id="' + esc(x.id) + '"' + (x.on ? ' checked' : '') + '>' +
          '<span><code>' + esc(x.regex) + '</code>' + (x.name ? '<small>' + esc(x.name) + '</small>' : '') + '</span></label>' +
          '<button type="button" class="sub-del icb" data-dmr="delete" data-id="' + esc(x.id) + '" data-name="' + esc(x.name || x.regex) +
          '" aria-label="' + T('删除') + '" title="' + T('删除') + '">' + window.ICONS.trash + '</button></div>';
      }).join('') + '</div>' : '<p class="hint">' + T('还没有屏蔽词') + '</p>') +
      '<form class="sub-add"><input type="text" name="regex" autocomplete="off" autocapitalize="off" spellcheck="false" placeholder="' + T('要屏蔽的词，支持正则') + '">' +
      '<button type="submit" class="primary">' + T('添加') + '</button></form>' +
      '<p class="hint">' + T('改完立即生效，正在播放的弹幕会马上按新规则重新过滤。') + '</p></div>';
    box.querySelector('input[name=regex]').value = typed;
  }
  function load() { return getJson('${RemoteDanmakuRules.PATH}').then(render).catch(function () {}); }
  window.loadDanmakuRules = load;
  function change(data) {
    post('${RemoteDanmakuRules.PATH}', data).then(function (r) {
      if (r.rules) render(r); else load();
      if (r.message) toast(r.message);
    }).catch(function () { load(); fail(); });
  }
  box.addEventListener('change', function (e) {
    var op = e.target.getAttribute('data-dmr');
    if (op) change({ op: op, id: e.target.getAttribute('data-id') || '', on: e.target.checked ? '1' : '' });
  });
  box.addEventListener('click', function (e) {
    var b = e.target.closest('[data-dmr="delete"]');
    if (b && confirm(T('删除「{0}」？', b.getAttribute('data-name')))) change({ op: 'delete', id: b.getAttribute('data-id') });
  });
  box.addEventListener('submit', function (e) {
    e.preventDefault();
    var input = e.target.elements.regex, b = e.target.querySelector('button');
    b.disabled = true;
    post('api/settings/form/save', { form: '${RemoteDanmakuRules.ADD_FORM}', regex: input.value }).then(function (r) {
      b.disabled = false;
      if (r.message) toast(r.message);
      if (r.ok) { input.value = ''; load(); }
    }).catch(function () { b.disabled = false; fail(); });
  });
})();
""".trimIndent()

internal val DANMAKU_RULES_STYLE = """
/* 「弹幕屏蔽词」里的一条规则: 勾 + 规则原文 (有名字的写在下面), 右边删除 */
.dmr-list { margin-top: 12px; }
.dmr-item { display: flex; align-items: center; gap: 10px; border-top: 1px solid var(--line); padding: 8px 0; }
.dmr-item label { flex: 1; min-width: 0; display: flex; align-items: center; gap: 6px; }
.dmr-item span { min-width: 0; }
.dmr-item code { display: block; word-break: break-all; font-size: 13px; }
.dmr-item small { display: block; font-size: 12px; color: var(--mute); }
""".trimIndent()

/** 卡片上与服务端回的字 (译文表见 [REMOTE_I18N_TABLE]); 「删除」「添加」这类别处也用的在大表里. */
internal fun danmakuRulesTexts() = listOf(
    RemoteText("启用屏蔽（关掉后下面的规则都不生效）", "Enable filtering (when off, none of the rules below apply)", "啟用屏蔽（關掉後下面的規則都不生效）", "啟用遮蔽（關掉後下面的規則都不生效）"),
    RemoteText("还没有屏蔽词", "No filters yet", "還沒有屏蔽詞", "還沒有遮蔽詞"),
    RemoteText("要屏蔽的词，支持正则", "Word to block (regex supported)", "要屏蔽的詞，支持正則", "要遮蔽的詞，支援正則"),
    RemoteText(
        "改完立即生效，正在播放的弹幕会马上按新规则重新过滤。",
        "Changes apply immediately; the danmaku on screen is refiltered with the new rules right away.",
        "改完立即生效，正在播放的彈幕會馬上按新規則重新過濾。",
        "改完立即生效，正在播放的彈幕會馬上按新規則重新過濾。",
    ),
    RemoteText("已启用弹幕屏蔽", "Danmaku filter on", "已啟用彈幕屏蔽", "已啟用彈幕遮蔽"),
    RemoteText("已关闭弹幕屏蔽", "Danmaku filter off", "已關閉彈幕屏蔽", "已關閉彈幕遮蔽"),
    RemoteText("找不到这条屏蔽词", "Filter not found", "找不到這條屏蔽詞", "找不到這條遮蔽詞"),
)
