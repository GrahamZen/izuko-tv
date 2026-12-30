/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android.activity

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import me.him188.ani.app.platform.TabletMode
import me.him188.ani.app.ui.foundation.theme.AniSurfacePalette

/**
 * 窗口底色 (用户主题的外壳底色, 见 `AniThemeDefaults.shellBackgroundColor`) 的同步镜像.
 *
 * 真值要等主题设置 (DataStore) 读出来、界面组合时才知道, 而窗口一建好就要有底色: 应用画出第一帧之前, 以及界面留空的地方,
 * 露出来的都是它. 所以每次颜色变了往 SharedPreferences 抄一份, [MainActivity.onCreate] 同步读这份先铺上;
 * 电视上从没抄过 (首次安装) 时是清单主题的纯黑 (`Theme.Izuko`).
 *
 * 系统浅色与深色时各记一份: 应用主题跟随系统时两份不同, 系统切换过深浅之后的那次启动也用得上对的那一份.
 */
internal object WindowBackgroundMirror {
    private const val PREFERENCES_NAME = "ani_window_background"

    /** 系统是浅色时的 (电视上恒为浅色) */
    private const val KEY_COLOR = "color"

    /** 系统是深色时的 */
    private const val KEY_COLOR_NIGHT = "color_night"

    /**
     * 上次记下的颜色 (ARGB); 没有时为 `null`.
     * 手机与平板 (见 [TabletMode]) 默认跟随系统, 系统此刻的那一份没记过时 (首次安装, 或系统第一次换成这种深浅) 按系统的深浅给默认主题的页面底色.
     */
    fun read(context: Context): Int? = runCatching {
        val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        val key = keyFor(context)
        when {
            key in preferences -> preferences.getInt(key, 0)
            TabletMode.on -> (AniSurfacePalette.Touch.tones(dark = key == KEY_COLOR_NIGHT).page ?: Color.Black).toArgb()
            KEY_COLOR in preferences -> preferences.getInt(KEY_COLOR, 0)
            else -> null
        }
    }.getOrNull()

    /** [followsSystem] = 应用主题跟随系统: 只记系统此刻的那一份; 否则两份一样. */
    fun write(context: Context, color: Int, followsSystem: Boolean) {
        runCatching {
            context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
                .edit()
                .apply { (if (followsSystem) listOf(keyFor(context)) else listOf(KEY_COLOR, KEY_COLOR_NIGHT)).forEach { putInt(it, color) } }
                .apply()
        }
    }

    private fun keyFor(context: Context): String {
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        return if (night) KEY_COLOR_NIGHT else KEY_COLOR
    }
}
