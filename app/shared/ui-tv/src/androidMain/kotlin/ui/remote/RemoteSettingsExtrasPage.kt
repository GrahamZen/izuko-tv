/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

/** 勾选那一页的样式 */
internal val SETTINGS_EXTRAS_STYLE = """
.bk h3 { margin: 14px 0 6px; font-size: 13px; color: var(--p); }
.bk h4 { margin: 8px 0 2px 34px; font-size: 12px; color: var(--p); }
.bk-group { border-top: 1px solid var(--line2); border-bottom: 1px solid var(--line2); }
.bk-src { display: flex; align-items: center; }
.bk-src > .bk-row { flex: 1; min-width: 0; }
.bk-row { display: flex; align-items: center; gap: 12px; padding: 9px 0; cursor: pointer; }
.bk-row.sub { padding: 6px 0 6px 34px; }
.bk-row input { flex: none; width: 20px; height: 20px; margin: 0; accent-color: var(--p); }
.bk-row span { min-width: 0; overflow-wrap: anywhere; }
.bk-row b { font-size: 15px; font-weight: 500; }
.bk-row.sub b { font-size: 14px; }
.bk-row small { display: block; color: var(--mute); font-size: 12px; margin-top: 2px; }
.bk-row.bad b, .bk-row small.bad { color: var(--err); }
.bk-more { flex: none; background: none; color: var(--p); font-size: 13px; padding: 12px 0 12px 12px; }
.bk .primary:disabled { opacity: .45; }
""".trimIndent()

/**
 * 「维护 → 设置备份」卡片 (`#set-backup`, 接口见 [RemoteSettingsBackup]): 点「导出」「导入」后卡片换成勾选的那一页 (内容与文案都由接口给),
 * 数据源能展开逐条勾。导出的文件由手机存下; 导入时选中的文件原文先发给电视认一遍, 勾好再连勾选一起发。
 */
internal val SETTINGS_EXTRAS_SCRIPT = """
(function () {
  var bkBox = document.getElementById('set-backup');
  if (!bkBox) return;
  // 勾选那一页: 接口给的内容 d, 文件原文 text (导出时没有), 勾着的项 items、数据源 sources (编号 → true)、del = 删除其他, open = 展开着
  var bk = null;
  function paintHome() {
    bk = null;
    bkBox.innerHTML = '<div class="card set-card"><div class="set-title">' + T('设置备份') + '</div>' +
      '<p class="hint">' + T('把播放记录、订阅、数据源和应用设置等内容导出成文件存在手机上，重装或换电视后再导入。') + '</p>' +
      '<div class="row"><button type="button" class="ghost" data-bk="export">' + T('导出') + '</button>' +
      '<button type="button" class="ghost" data-bk="import">' + T('导入') + '</button></div></div>';
  }
  function start(d, text, name) {
    if (!d.ok) { toast(d.message); return; }
    bk = { d: d, text: text, name: name, items: {}, sources: {}, del: false, open: false };
    d.sections.forEach(function (s) { s.items.forEach(function (x) { bk.items[x.id] = x.on; }); });
    allSources().forEach(function (x) { bk.sources[x.id] = true; });
    paintPick();
  }
  function allSources() {
    return [].concat.apply([], bk.d.sources.sections.map(function (s) { return s.rows; }));
  }
  function chosenSources() {
    return allSources().filter(function (x) { return bk.items.sources && bk.sources[x.id]; });
  }
  function hasLogin() {
    return (bk.d.login || []).some(function (id) { return bk.items[id]; }) || chosenSources().some(function (x) { return x.login; });
  }
  function box(kind, id, on, name, note, warning, bad) {
    return '<label class="bk-row' + (kind === 'item' ? '' : ' sub') + (bad ? ' bad' : '') + '"><input type="checkbox" data-bk-' + kind + '="' + esc(id) + '"' + (on ? ' checked' : '') + '>' +
      '<span><b>' + esc(name) + '</b>' + (note ? '<small>' + esc(note) + '</small>' : '') + (warning ? '<small class="bad">' + esc(warning) + '</small>' : '') + '</span></label>';
  }
  function sourcesHtml(x) {
    var s = bk.d.sources, all = allSources().length, n = chosenSources().length;
    var note = bk.open || (n && n < all) ? s.chosen.replace('{0}', n).replace('{1}', all) : x.note;
    var h = '<div class="bk-src">' + box('item', x.id, n && n === all, x.title, note, bk.del ? s.others.deletes : '') +
      '<button type="button" class="bk-more" data-bk="open" aria-expanded="' + bk.open + '">' + (bk.open ? T('收起') : T('展开')) + '</button></div>';
    if (!bk.open) return h;
    s.sections.forEach(function (g) {
      h += '<h4>' + esc(g.title) + '</h4>' + g.rows.map(function (r) { return box('source', r.id, bk.items.sources && bk.sources[r.id], r.name, r.note); }).join('');
    });
    if (s.others) h += '<h4>' + esc(s.others.title) + '</h4>' + box('delete', '1', bk.del, s.others.name, s.others.note, '', true);
    return h;
  }
  function paintPick() {
    var d = bk.d, importing = bk.text != null;
    var from = importing ? '<p class="hint">' + esc(bk.name) +
      (d.at ? '<br>' + T('{0} 从「{1}」导出', esc(new Date(d.at).toLocaleString()), esc(d.device)) : '') + '</p>' : '';
    bkBox.innerHTML = '<div class="card set-card bk"><div class="set-title">' + (importing ? T('从文件导入') : T('导出到文件')) + '</div>' + from +
      d.sections.map(function (s) {
        return (s.title ? '<h3>' + esc(s.title) + '</h3>' : '') + '<div class="bk-group">' + s.items.map(function (x) {
          return x.id === 'sources' ? sourcesHtml(x) : box('item', x.id, bk.items[x.id], x.title, x.note, x.warning);
        }).join('') + '</div>';
      }).join('') +
      [d.missingFolders, d.missing].map(function (t) { return t ? '<p class="hint">' + esc(t) + '</p>' : ''; }).join('') +
      '<p class="hint bad" data-bk-warning>' + esc(d.warning) + '</p>' +
      '<div class="row"><button type="button" class="ghost" data-bk="cancel">' + T('取消') + '</button>' +
      '<button type="button" class="primary" data-bk="go">' + (importing ? T('导入') : T('导出')) + '</button></div></div>';
    // 只勾了一部分: 半勾, 再点一下全勾 (同应用里)
    var src = bkBox.querySelector('[data-bk-item="sources"]'), n = chosenSources().length;
    if (src) src.indeterminate = n > 0 && n < allSources().length;
    bkBox.querySelector('[data-bk-warning]').hidden = !importing && !hasLogin();
    bkBox.querySelector('[data-bk="go"]').disabled = !Object.keys(bk.items).some(function (id) { return bk.items[id]; });
  }
  bkBox.addEventListener('change', function (e) {
    var t = e.target, id;
    if (!bk) return;
    if ((id = t.getAttribute('data-bk-item'))) {
      bk.items[id] = t.checked;
      if (id === 'sources') {
        allSources().forEach(function (x) { bk.sources[x.id] = t.checked; });
        if (!t.checked) bk.del = false;
      }
    } else if ((id = t.getAttribute('data-bk-source'))) {
      if (!bk.items.sources) allSources().forEach(function (x) { bk.sources[x.id] = false; });
      bk.sources[id] = t.checked;
      bk.items.sources = allSources().some(function (x) { return bk.sources[x.id]; });
      if (!bk.items.sources) bk.del = false;
    } else if (t.hasAttribute('data-bk-delete')) {
      bk.del = t.checked && bk.items.sources;
    } else {
      return;
    }
    paintPick();
  });
  function pick() {
    var all = allSources(), chosen = chosenSources();
    return {
      items: Object.keys(bk.items).filter(function (id) { return bk.items[id]; }),
      sources: chosen.length === all.length ? null : chosen.map(function (x) { return x.id; }),
      deleteOthers: bk.del
    };
  }
  function ymd() {
    var d = new Date();
    return '' + d.getFullYear() + ('0' + (d.getMonth() + 1)).slice(-2) + ('0' + d.getDate()).slice(-2);
  }
  function startExport(b) {
    b.disabled = true;
    getJson('api/settings/backup/list', 20000).then(function (d) { b.disabled = false; start(d, null, ''); })
      .catch(function () { b.disabled = false; fail(); });
  }
  function exportNow(b) {
    b.disabled = true;
    post('api/settings/backup/export', { pick: JSON.stringify(pick()) }).then(function (d) {
      b.disabled = false;
      if (!d.ok) { toast(d.message); return; }
      var a = document.createElement('a');
      a.href = URL.createObjectURL(new Blob([d.content], { type: 'application/json' }));
      a.download = 'izuko-settings-' + ymd() + '.json';
      document.body.appendChild(a);
      a.click();
      a.remove();
      setTimeout(function () { URL.revokeObjectURL(a.href); }, 30000);
      toast(T('已导出设置备份'));
      paintHome();
    }).catch(function () { b.disabled = false; fail(); });
  }
  // 选文件要在点击里直接调起 (手机浏览器只认用户手势)
  function pickFile(b) {
    var input = document.createElement('input');
    input.type = 'file';
    input.accept = '.json,application/json,text/plain';
    input.addEventListener('change', function () {
      var f = input.files && input.files[0];
      if (!f) return;
      var reader = new FileReader();
      reader.onload = function () { openFile(b, String(reader.result || ''), f.name); };
      reader.onerror = function () { toast(T('读不了这个文件')); };
      reader.readAsText(f);
    });
    input.click();
  }
  function send(path, type, body) {
    return fetchT(path, { method: 'POST', headers: { 'Content-Type': type + ';charset=UTF-8' }, body: body }, 60000).then(function (r) {
      if (r.status === 413) return { ok: false, message: T('文件太大，不像设置备份') };
      if (!r.ok) throw new Error('HTTP ' + r.status);
      return r.json();
    });
  }
  function openFile(b, text, name) {
    b.disabled = true;
    send('api/settings/backup/open', 'text/plain', text).then(function (d) { b.disabled = false; start(d, text, name); })
      .catch(function () { b.disabled = false; fail(); });
  }
  function importNow(b) {
    b.disabled = true;
    send('api/settings/backup/import', 'application/json', JSON.stringify({ pick: pick(), content: bk.text })).then(function (r) {
      toast(r.message, r.ok ? 0 : 6000);
      paintHome();
      // 设置与 Bangumi 登录状态都可能变了
      if (window.loadSettings) window.loadSettings();
      if (window.loadAccount) window.loadAccount();
    }).catch(function () { b.disabled = false; fail(); });
  }
  bkBox.addEventListener('click', function (e) {
    var b = e.target.closest('[data-bk]');
    if (!b || b.disabled) return;
    var act = b.getAttribute('data-bk');
    if (act === 'export') startExport(b);
    else if (act === 'import') pickFile(b);
    else if (act === 'cancel') paintHome();
    else if (act === 'open') { bk.open = !bk.open; paintPick(); }
    else if (bk.text == null) exportNow(b);
    else importNow(b);
  });
  paintHome();
})();
""".trimIndent()
