/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

/*
 * Web 控制台在手机 App 里内嵌打开 (App 的「Web 控制台」那一页, 地址带 `embed=app`, 见 ui-tv 的 TouchPhoneWebConsolePage):
 *
 * - 顶上的标题行 (「Izuko TV 控制台」、通知铃铛、反馈、使用说明那颗 ?) 由 App 自己那一行代替 (App 那一行的反馈与 ? 点的就是这两颗, 藏着照样点得到;
 *   App 的反馈有没有红点也是读这颗的). 铃铛 App 那一行不放: 电视的通知在 App 的「电视」面板里看,
 *   「电视上的二维码仍在显示」那一条由 App 自己的横幅代替, 这里都不画;
 * - 配色照 App: 地址里的 `scheme` (dark / light) 定深浅, `palette` (逗号隔开的 `变量名:RRGGBB`, 变量名同 STYLE 里那组, 不带 `--`)
 *   直接盖在根元素上 (行内样式, 压过默认的两套与跟电视主题色生成的那份); 给了 `bg` 时顺带把渐隐用的 `--fade` 换成它的透明版。
 *   不认得的名字、不是六位十六进制的值不用。
 *
 * 别的 (底部标签、各页) 原样。**脚本里不写 `$`** (Kotlin 原始字符串, 同 RemoteControlPage)。
 */

/** 放在 `<head>` 里: 首屏就按内嵌的样子排、照 App 的配色画 (不先画一下默认的再换)。 */
internal val EMBED_HEAD_SCRIPT = """
(function () {
  var q = location.search;
  if (!/[?&]embed=app\b/.test(q)) return;
  var root = document.documentElement;
  root.classList.add('embed-app');
  var scheme = /[?&]scheme=(dark|light)\b/.exec(q);
  if (scheme) root.setAttribute('data-theme', scheme[1]);
  var palette = /[?&]palette=([^&#]*)/.exec(q);
  if (!palette) return;
  decodeURIComponent(palette[1]).split(',').forEach(function (entry) {
    var i = entry.indexOf(':');
    if (i < 0) return;
    var name = entry.slice(0, i), hex = entry.slice(i + 1);
    var nameOk = /^[a-z0-9-]+/.exec(name), hexOk = /^[0-9a-fA-F]{6}/.exec(hex);
    if (!nameOk || nameOk[0] !== name || !hexOk || hex.length !== 6) return;
    root.style.setProperty('--' + name, '#' + hex);
    if (name === 'bg') {
      root.style.setProperty('--fade', 'rgba(' + parseInt(hex.slice(0, 2), 16) + ',' + parseInt(hex.slice(2, 4), 16) + ',' + parseInt(hex.slice(4, 6), 16) + ',0)');
    }
  });
})();
""".trimIndent()

internal val EMBED_STYLE = """
.embed-app body > header, .embed-app #ld-bar { display: none !important; }
""".trimIndent()
