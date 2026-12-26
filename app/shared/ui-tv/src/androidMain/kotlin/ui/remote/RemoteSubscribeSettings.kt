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
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.NewEpisodeNoticeTiming
import me.him188.ani.app.domain.subscription.NoDownloadNotice
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.schedule.SubscriptionVersionPreferences
import me.him188.ani.app.ui.downloads.TV_SUBSCRIBE_SUBTITLE_LANGUAGES
import me.him188.ani.app.ui.downloads.withSubtitle
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_media_subtitle_language
import me.him188.ani.app.ui.lang.settings_subscribe_finished_description
import me.him188.ani.app.ui.lang.settings_subscribe_unfinished_description
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_subtitles_info
import me.him188.ani.app.ui.settings.tv.subscribeDefaultClassLabel
import me.him188.ani.app.ui.settings.tv.subscribeDownloadModeDescription
import me.him188.ani.app.ui.settings.tv.subscribeDownloadModeLabel
import me.him188.ani.app.ui.settings.tv.subscribeDownloadModes
import org.koin.mp.KoinPlatform

/**
 * 「设置 → 订阅」(`#set-subscribe`): 只放会反复改的与只能在这里改的 —— 两类作品的默认设置 (不下载 / 自动下载), 加上版本偏好里的字幕语言与要打字的
 * 标题包含 / 排除 (两套: 播放的就是开播选源那一份偏好, 不下载的订阅也照它; 下载的是订阅自己的那一份, 下载的订阅照它, 见 [SubscriptionVersionPreferences]).
 * 同电视上的设置「订阅」是同一份 (整机一份); 设一次就不动的 (收藏联动、操作前确认、通知时间、断更等待时间、BT 下载停滞时限) 只在电视上改.
 *
 * - `GET api/subscribe-settings`: 整机的
 *   `defaults` (`unfinished` (连载中) / `finished`: 那一类的二选一 OFF / AUTO)、
 *   `newEpisodeNotice` (「新集通知时间」: DOWNLOADED / DOWNLOAD_STARTED)、`noDownloadNotice` (「不下载作品的新集通知」: FOUND / AIRED) —— 这两项网页上不列, 给测试脚本读写;
 *   各项的名字、说明 (`texts`) 与各档的字 (`modes`: 二选一的字与说明 `d`, 照电视的语言);
 *   版本偏好的「包含」「排除」关键词与字幕语言的先后 (`subtitles`: id 的列表, 空 = 不限; 能选的几种与名字在 `subtitleLanguages`):
 *   播放那套 (`rule`)、下载那套 (`downloadRule`, 多一个 `custom`: 改过、存了自己的; false = 跟着播放那套、BT、网盘在前).
 * - `POST api/subscribe-settings/defaults kind=unfinished|finished mode=OFF|AUTO`: 改一类的默认设置.
 * - `POST api/subscribe-settings/new-episode-notice timing=DOWNLOADED|DOWNLOAD_STARTED`: 改「新集通知时间」.
 * - `POST api/subscribe-settings/no-download-notice notice=FOUND|AIRED`: 改「不下载作品的新集通知」.
 * - `POST api/subscribe-settings/rule include exclude [set=download]`: 版本偏好的包含 / 排除关键词 (每行一个; 不给 set 写播放那套, 即开播选源那一份偏好;
 *   `set=download` 写下载那套, 之后不再跟着播放那套). `POST api/subscribe-settings/rule set=download reset=1`: 下载那套恢复默认.
 * - `POST api/subscribe-settings/subtitle id on [set=download]`: 选上 (加在最后) 或去掉一种字幕语言 (同电视的版本偏好弹窗, 见 [withSubtitle]); `set` 同上.
 * 改完都回整份 (同 GET), 网页照它重画.
 * 点进这一组时读 (`openSetGroup`); 按地址落进这一组 (停在这一组时刷新、书签) 时开页切完标签读一次.
 */
internal object RemoteSubscribeSettings {
    private val reads: SubscriptionReads get() = KoinPlatform.getKoin().get()
    private val commands: SubscriptionCommands get() = KoinPlatform.getKoin().get()
    private val settings: SettingsRepository get() = KoinPlatform.getKoin().get()
    private val versionPrefs: SubscriptionVersionPreferences get() = KoinPlatform.getKoin().get()

    fun handle(request: LanHttpRequest): JsonObject? {
        val post = request.method == "POST"
        return when (request.path) {
            "api/subscribe-settings" -> runBlocking { state() }
            "api/subscribe-settings/defaults" -> if (post) defaults(request) else null
            "api/subscribe-settings/new-episode-notice" -> if (post) newEpisodeNotice(request) else null
            "api/subscribe-settings/no-download-notice" -> if (post) noDownloadNotice(request) else null
            "api/subscribe-settings/rule" -> if (post) rule(request) else null
            "api/subscribe-settings/subtitle" -> if (post) subtitle(request) else null
            else -> null
        }
    }

    private fun Map<String, String>.flag(key: String): Boolean? = this[key]?.trim()?.lowercase()?.let {
        when (it) {
            "true", "1", "on" -> true
            "false", "0", "off" -> false
            else -> throw IllegalArgumentException("$key: $it")
        }
    }

    private inline fun <reified E : Enum<E>> Map<String, String>.choice(key: String): E? =
        this[key]?.let { value -> enumValues<E>().firstOrNull { it.name.equals(value.trim(), ignoreCase = true) } ?: throw IllegalArgumentException("$key: $value") }

    /** 改一项: 参数不认得时回「未能保存设置」, 改完回整份 */
    private fun change(request: LanHttpRequest, block: suspend (Map<String, String>) -> Unit): JsonObject = runBlocking {
        val form = request.formFields()
        try {
            block(form)
        } catch (_: IllegalArgumentException) {
            return@runBlocking failed(tr("未能保存设置，请重试"))
        }
        state()
    }

    private fun defaults(request: LanHttpRequest) = change(request) { form ->
        val finished = when (form["kind"]?.trim()?.lowercase()) {
            "unfinished" -> false
            "finished" -> true
            else -> throw IllegalArgumentException("kind")
        }
        val mode = form.choice<DownloadMode>("mode") ?: return@change
        commands.updateDefaults { current ->
            current.with(finished, mode)
        }
    }

    /** 「新集通知时间」; 不认得、没记下回「未能保存设置」, 设成原来那个值照成功 */
    private fun newEpisodeNotice(request: LanHttpRequest): JsonObject = runBlocking {
        val timing = runCatching { request.formFields().choice<NewEpisodeNoticeTiming>("timing") }.getOrNull() ?: return@runBlocking failed(tr("未能保存设置，请重试"))
        if (!updateSettings { it.copy(newEpisodeNoticeTiming = timing) }) return@runBlocking failed(tr("未能保存设置，请重试"))
        state()
    }

    /** 「不下载作品的新集通知」; 不认得、没记下回「未能保存设置」, 设成原来那个值照成功 */
    private fun noDownloadNotice(request: LanHttpRequest): JsonObject = runBlocking {
        val notice = runCatching { request.formFields().choice<NoDownloadNotice>("notice") }.getOrNull() ?: return@runBlocking failed(tr("未能保存设置，请重试"))
        if (!updateSettings { it.copy(noDownloadNotice = notice) }) return@runBlocking failed(tr("未能保存设置，请重试"))
        state()
    }

    /** 改订阅设置的一项: 没变照成功, 改了没记下为失败 (见 [remoteUpdateSubscriptionSettings]) */
    private suspend fun updateSettings(transform: (SubscriptionSettings) -> SubscriptionSettings): Boolean =
        remoteUpdateSubscriptionSettings(reads.settingsFlow.first(), transform) { commands.updateSettings(it) }

    private fun rule(request: LanHttpRequest): JsonObject = runBlocking {
        val form = request.formFields()
        fun lines(key: String): List<String>? = form[key]?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()
        fun MediaPreference.withKeywords(): MediaPreference = copy(
            requiredTitlePatterns = lines("include") ?: requiredTitlePatterns,
            excludedTitlePatterns = lines("exclude") ?: excludedTitlePatterns,
        )
        when (form["set"]?.trim()?.lowercase()) {
            null, "", "playback" -> settings.defaultMediaPreference.update { withKeywords() }
            "download" -> if (form.flag("reset") == true) versionPrefs.resetDownload() else versionPrefs.updateDownload(preference = { it.withKeywords() })
            else -> return@runBlocking failed(tr("未能保存设置，请重试"))
        }
        state()
    }

    private fun subtitle(request: LanHttpRequest) = change(request) { form ->
        val id = form["id"]?.trim()?.takeIf { id -> TV_SUBSCRIBE_SUBTITLE_LANGUAGES.any { it.first == id } } ?: throw IllegalArgumentException("id")
        val on = form.flag("on") ?: throw IllegalArgumentException("on")
        when (form["set"]?.trim()?.lowercase()) {
            null, "", "playback" -> settings.defaultMediaPreference.update { copy(fallbackSubtitleLanguageIds = fallbackSubtitleLanguageIds.withSubtitle(id, on)) }
            "download" -> versionPrefs.updateDownload(preference = { it.copy(fallbackSubtitleLanguageIds = it.fallbackSubtitleLanguageIds.withSubtitle(id, on)) })
            else -> throw IllegalArgumentException("set")
        }
    }

    private fun failed(message: String): JsonObject = buildJsonObject {
        put("ok", false)
        put("message", message)
    }

    private suspend fun state(): JsonObject {
        val defaults = reads.defaultsFlow.first()
        val preference = settings.defaultMediaPreference.flow.first()
        val download = versionPrefs.download.first()
        val stored = reads.settingsFlow.first()
        // 字先在协程里取好 (照电视的语言), 再拼 JSON
        val texts = listOf(
            "unfinished" to subscribeDefaultClassLabel(false), "unfinishedDesc" to Lang.settings_subscribe_unfinished_description,
            "finished" to subscribeDefaultClassLabel(true), "finishedDesc" to Lang.settings_subscribe_finished_description,
            "subtitles" to Lang.settings_media_subtitle_language, "subtitlesDesc" to Lang.tv_subscribe_prefs_subtitles_info,
        ).map { (key, res) -> key to getStringOffMain(res) }
        val modes = subscribeDownloadModes.map { Triple(it.name, getStringOffMain(subscribeDownloadModeLabel(it)), getStringOffMain(subscribeDownloadModeDescription(it))) }
        val subtitleLabels = TV_SUBSCRIBE_SUBTITLE_LANGUAGES.map { (id, label) -> id to getStringOffMain(label) }
        fun JsonArrayBuilder.options(options: List<Pair<String, String>>) {
            for ((value, label) in options) {
                addJsonObject {
                    put("v", value)
                    put("l", label)
                }
            }
        }
        return buildJsonObject {
            put("ok", true)
            putJsonObject("defaults") {
                put("unfinished", defaults.airing.name)
                put("finished", defaults.finished.name)
            }
            put("newEpisodeNotice", stored.newEpisodeNoticeTiming.name)
            put("noDownloadNotice", stored.noDownloadNotice.name)
            putJsonObject("texts") { for ((key, text) in texts) put(key, text) }
            putJsonArray("modes") {
                for ((value, label, description) in modes) {
                    addJsonObject {
                        put("v", value)
                        put("l", label)
                        put("d", description)
                    }
                }
            }
            putJsonArray("subtitleLanguages") { options(subtitleLabels) }
            putJsonObject("rule") {
                putJsonArray("include") { preference.requiredTitlePatterns.orEmpty().forEach { add(it) } }
                putJsonArray("exclude") { preference.excludedTitlePatterns.orEmpty().forEach { add(it) } }
                putJsonArray("subtitles") { preference.fallbackSubtitleLanguageIds.orEmpty().forEach { add(it) } }
            }
            putJsonObject("downloadRule") {
                putJsonArray("include") { download.preference.requiredTitlePatterns.orEmpty().forEach { add(it) } }
                putJsonArray("exclude") { download.preference.excludedTitlePatterns.orEmpty().forEach { add(it) } }
                putJsonArray("subtitles") { download.preference.fallbackSubtitleLanguageIds.orEmpty().forEach { add(it) } }
                put("custom", download.custom)
            }
        }
    }
}

/**
 * 控制台改订阅设置的一项: 照 [transform] 改此刻的 [current]. 改完跟现在一样 (设成原来那个值) 不写、算成功; 不一样才交给 [write]
 * (领域层返回改了没有), 没改成 (写不进) 为失败. 领域层「没变」「写不进」都回 false, 只有先比过才分得开.
 */
internal suspend fun remoteUpdateSubscriptionSettings(
    current: SubscriptionSettings,
    transform: (SubscriptionSettings) -> SubscriptionSettings,
    write: suspend ((SubscriptionSettings) -> SubscriptionSettings) -> Boolean,
): Boolean = transform(current) == current || write(transform)

/** 设置标签分类列表里「订阅」那一行. */
internal const val SUBSCRIBE_SET_ROW =
    """<button type="button" class="set-nav-row" data-group="subscribe"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z"/></svg><span class="set-nav-txt"><b>订阅</b><small>默认设置与版本偏好</small><small class="set-nav-note" hidden></small></span><span class="set-nav-go">›</span></button>"""

/** 「订阅」那一组的容器, 卡片由 [SUBSCRIBE_SETTINGS_SCRIPT] 画 (进这一组时读, 见 SETTINGS_SCRIPT 的 openSetGroup). */
internal const val SUBSCRIBE_SET_GROUP =
    "<div class=\"set-group\" data-group=\"subscribe\" hidden>\n<h2 class=\"set-group-h\">订阅</h2>\n<div id=\"set-subscribe\"></div>\n</div>"

/**
 * 「订阅」一组的卡片: 两类作品的默认设置 (各一张: 不下载 / 自动下载一个下拉框, 下面写选着那档的后果);
 * 版本偏好两张 (播放那套, 也用于不下载的订阅; 下载那套, 只在订阅里用, 写跟没跟随播放那套, 改过的有「重置」): 字幕语言几个勾选 (勾上的标先后,
 * 后勾的排在后面; 都不勾为不限), 包含 / 排除每行一个、「保存」存.
 * 下拉框、勾选改了当场存. 名字、说明与各档的字由电视照它的语言给
 * (`api/subscribe-settings` 里的 texts 与各档的列表).
 */
internal val SUBSCRIBE_SETTINGS_SCRIPT = """
(function () {
  var box = document.getElementById('set-subscribe');
  if (!box) return;
  document.head.insertAdjacentHTML('beforeend', '<style>' +
    '.sc-sel select { width: 100%; box-sizing: border-box; font-size: 14px; padding: 7px 8px; border-radius: 10px; border: 1px solid var(--line); background: var(--field); color: inherit; }' +
    '.sc-check { display: flex; gap: 8px; align-items: center; font-size: 15px; margin: 6px 0; }' +
    '.sc-sub { font-size: 14px; opacity: .8; margin: 10px 0 4px; }' +
    '.sp-kw textarea { width: 100%; box-sizing: border-box; min-height: 72px; font-size: 14px; padding: 8px 10px; border-radius: 10px; border: 1px solid var(--line); background: var(--field); color: inherit; }' +
    '</style>');
  function select(attrs, options, value) {
    return '<label class="f sc-sel"><select ' + attrs + '>' + options.map(function (o) {
      return '<option value="' + esc(o.v) + '"' + (o.v === value ? ' selected' : '') + '>' + esc(o.l) + '</option>';
    }).join('') + '</select></label>';
  }
  function check(attrs, label, on) {
    return '<label class="sc-check"><input type="checkbox" ' + attrs + (on ? ' checked' : '') + '>' + esc(label) + '</label>';
  }
  function kindCard(d, kind) {
    var t = d.texts, mode = d.defaults[kind];
    var picked = d.modes.filter(function (o) { return o.v === mode; })[0];
    return '<div class="card set-card"><div class="set-title">' + esc(t[kind]) + '</div><p class="hint">' + esc(t[kind + 'Desc']) + '</p>' +
      select('data-kind="' + kind + '"', d.modes, mode) +
      (picked ? '<p class="hint">' + esc(picked.d) + '</p>' : '') +
      '</div>';
  }
  function render(d) {
    if (!d || !d.ok) { if (d && d.message) toast(d.message); return; }
    box.innerHTML = kindCard(d, 'unfinished') + kindCard(d, 'finished') +
      ruleCard(d, d.rule, '', T('播放'), T('适用于播放和未开启自动下载的订阅。')) +
      ruleCard(d, d.downloadRule, 'download', T('下载'),
        T('适用于已开启自动下载的订阅。') + ' ' + (d.downloadRule.custom ? T('已单独设置。') : T('默认与「播放」相同，但 BT、网盘优先。')));
  }
  function subtitleChecks(d, rule, set) {
    return '<div class="sc-sub">' + esc(d.texts.subtitles) + '</div>' +
      d.subtitleLanguages.map(function (o) {
        var order = rule.subtitles.indexOf(o.v);
        return check('data-subtitle="' + esc(o.v) + '" data-subtitle-set="' + set + '"', (order >= 0 ? (order + 1) + ' · ' : '') + o.l, order >= 0);
      }).join('') +
      '<p class="hint">' + esc(d.texts.subtitlesDesc) + '</p>';
  }
  function ruleCard(d, rule, set, name, scope) {
    return '<form class="card set-card sp-kw" data-set="' + set + '"><div class="set-title">' + T('版本偏好') + ' · ' + esc(name) + '</div>' +
      '<p class="hint">' + esc(scope) + '</p>' +
      subtitleChecks(d, rule, set) +
      '<div class="sc-sub">' + T('字幕组和关键词') + '</div>' +
      '<p class="hint">' + T('按标题或字幕组筛选。每行一项，留空不限。只需匹配一项「包含」条件。「排除」优先。支持正则表达式，无需加斜杠。') + '</p>' +
      '<label class="f"><span>' + T('包含') + '</span><textarea name="include" autocapitalize="off" spellcheck="false">' + esc(rule.include.join('\n')) + '</textarea></label>' +
      '<label class="f"><span>' + T('排除') + '</span><textarea name="exclude" autocapitalize="off" spellcheck="false">' + esc(rule.exclude.join('\n')) + '</textarea></label>' +
      '<div class="row"><button type="submit" class="primary">' + T('保存关键词') + '</button>' +
      (set && rule.custom ? '<button type="button" data-reset="' + set + '">' + T('重置下载版本偏好') + '</button>' : '') + '</div></form>';
  }
  function send(path, body, okText) {
    return post(path, body).then(function (r) {
      if (!r.ok) { toast(r.message || T('未能保存设置，请重试')); load(); return; }
      render(r);
      if (okText) toast(okText);
    }).catch(fail);
  }
  function load() { getJson('api/subscribe-settings').then(render).catch(failRead); }
  window.loadSubscribeSettings = load;
  box.addEventListener('change', function (e) {
    var el = e.target, saved = T('已保存');
    if (el.hasAttribute('data-kind')) {
      send('api/subscribe-settings/defaults', { kind: el.getAttribute('data-kind'), mode: el.value }, saved);
    } else if (el.hasAttribute('data-subtitle')) {
      var body = { id: el.getAttribute('data-subtitle'), on: el.checked }, set = el.getAttribute('data-subtitle-set');
      if (set) body.set = set;
      send('api/subscribe-settings/subtitle', body, saved);
    }
  });
  box.addEventListener('submit', function (e) {
    e.preventDefault();
    var body = new FormData(e.target), set = e.target.getAttribute('data-set');
    if (set) body.append('set', set);
    send('api/subscribe-settings/rule', body, T('已保存'));
  });
  box.addEventListener('click', function (e) {
    var el = e.target.closest ? e.target.closest('[data-reset]') : null;
    if (!el) return;
    send('api/subscribe-settings/rule', { set: el.getAttribute('data-reset'), reset: 1 }, T('已重置下载版本偏好'));
  });
})();
""".trimIndent()

/** 「订阅」一组网页上的字 (名字、说明、各档的字由电视照语言给, 见 [RemoteSubscribeSettings]) */
internal fun subscribeSettingsTexts(): List<RemoteText> = listOf(
    RemoteText(
        "默认设置与版本偏好",
        "Defaults and version preferences",
        "預設設定與版本偏好",
        "預設設定與版本偏好",
    ),
    RemoteText("版本偏好", "Version preferences", "版本偏好", "版本偏好"),
    RemoteText("字幕组和关键词", "Groups and keywords", "字幕組和關鍵詞", "字幕組和關鍵字"),
    RemoteText(
        "按标题或字幕组筛选。每行一项，留空不限。只需匹配一项「包含」条件。「排除」优先。支持正则表达式，无需加斜杠。",
        "Filter by title or group. One per line; empty means any. Matching one Include line is enough, and Exclude wins. Regular expressions work as is, without slashes.",
        "按標題或字幕組篩選。每行一項，留空不限。只需符合一項「包含」條件。「排除」優先。支援正規表達式，無需加斜線。",
        "依標題或字幕組篩選。每行一項，留空不限。只需符合一項「包含」條件。「排除」優先。支援正規表示式，無需加斜線。",
    ),
    RemoteText("包含", "Include", "包含", "包含"),
    RemoteText("连载中", "Airing", "連載中", "連載中"),
    RemoteText("已完结", "Finished", "已完結", "已完結"),
    RemoteText(
        "订阅连载中的作品和播放时选择资源都使用这一份。",
        "Used for airing subscriptions and for picking releases during playback.",
        "訂閱連載中的作品和播放時選擇資源都使用這一份。",
        "訂閱連載中的作品和播放時選擇資源都使用這一份。",
    ),
    RemoteText("已单独设置。", "Set separately.", "已單獨設定。", "已單獨設定。"),
    RemoteText("保存关键词", "Save keywords", "儲存關鍵詞", "儲存關鍵字"),
    RemoteText("重置下载版本偏好", "Reset download version preferences", "重設下載版本偏好", "重設下載版本偏好"),
    RemoteText("已重置下载版本偏好", "Download version preferences reset", "已重設下載版本偏好", "已重設下載版本偏好"),
    RemoteText("排除", "Exclude", "排除", "排除"),
    RemoteText("未能保存设置，请重试", "Couldn’t save the setting. Try again.", "未能儲存設定，請重試", "未能儲存設定，請重試"),
)
