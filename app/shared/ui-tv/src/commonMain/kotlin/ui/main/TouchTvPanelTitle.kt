/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.widgets.platformBackIcon
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.subject_details_tv_feedback
import me.him188.ani.app.ui.lang.touch_phone_tv_title
import me.him188.ani.app.ui.lang.touch_tv_notices_title
import me.him188.ani.app.ui.lang.tv_rail_back
import org.jetbrains.compose.resources.stringResource

/**
 * 「电视」面板 (见 [TouchPhoneTvPage]) 的标题行: 第一页写「电视」, 右边「反馈」(写这台电视的反馈, 进它的 Web 控制台「设置」里的那一组);
 * 翻到通知时左边是「←」, 写「电视的通知」. 几页一样高, 翻页时内容不上下跳.
 *
 * @param onBack null = 第一页
 * @param onFeedback null = 没连电视, 不放「反馈」
 */
@Composable
internal fun TouchTvPanelTitle(onBack: (() -> Unit)?, onFeedback: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().heightIn(min = TITLE_ROW), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) {
            Icon(platformBackIcon(Icons.AutoMirrored.Rounded.ArrowBack), contentDescription = stringResource(Lang.tv_rail_back))
        }
        Text(
            stringResource(if (onBack == null) Lang.touch_phone_tv_title else Lang.touch_tv_notices_title),
            Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (onBack == null && onFeedback != null) TextButton(onClick = onFeedback) {
            Icon(Icons.Rounded.Feedback, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(Lang.subject_details_tv_feedback))
        }
    }
}

/** 控制台「设置」里的反馈那一组 (`NavRoutes.TvWebConsole` 的 page) */
internal const val TV_CONSOLE_FEEDBACK_PAGE = "settings/feedback"

/** 标题行的高 (「←」按钮的点按区) */
private val TITLE_ROW = 48.dp
