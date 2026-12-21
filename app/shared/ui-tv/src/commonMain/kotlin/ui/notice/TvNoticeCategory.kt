/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_notice_category_announcement
import me.him188.ani.app.ui.lang.tv_notice_category_collection
import me.him188.ani.app.ui.lang.tv_notice_category_download
import me.him188.ani.app.ui.lang.tv_notice_category_feedback
import me.him188.ani.app.ui.lang.tv_notice_category_service
import me.him188.ani.app.ui.lang.tv_notice_category_subscription
import me.him188.ani.app.ui.lang.tv_notice_category_update
import org.jetbrains.compose.resources.StringResource

/**
 * 通知的类别: 列表行左边的图标、右栏标题上面的签. 按处理它要去哪一处分, 图标取应用里同一处已有的 (侧边栏、设置的分类).
 * [tint]: 手机上图标垫的那块圆角方块的颜色 (同 iOS「设置」里各项的彩色方块; 白色图标压在上面, 深浅色主题都用同一个).
 * 加一种通知只要选一个类别, 各平台照类别画; 加一个类别在这里写全这几样.
 */
enum class TvNoticeCategory(val label: StringResource, val icon: ImageVector, val tint: Color) {
    /** 发版后补的通知 */
    Announcement(Lang.tv_notice_category_announcement, Icons.Outlined.Campaign, Color(0xFFFF9500)),

    /** 有新版本 */
    Update(Lang.tv_notice_category_update, Icons.Outlined.Update, Color(0xFF34C759)),

    /** 反馈的回复与处理结果 */
    Feedback(Lang.tv_notice_category_feedback, Icons.Outlined.Feedback, Color(0xFF007AFF)),

    /** 收藏 (如本地收藏待处理) */
    Collection(Lang.tv_notice_category_collection, Icons.Rounded.Star, Color(0xFFFF2D55)),

    /** 服务状态 (如 Bangumi 服务器故障) */
    Service(Lang.tv_notice_category_service, Icons.Rounded.CloudOff, Color(0xFF8E8E93)),

    /** 订阅 (新作已自动订阅、续作公布、收藏改成了联动清单里的状态): 图标同侧边栏的「订阅」 */
    Subscription(Lang.tv_notice_category_subscription, Icons.Rounded.Subscriptions, Color(0xFFAF52DE)),

    /** 下载 (订阅下载遇到的问题、被设备的事挡着): 图标同侧边栏的「下载」 */
    Download(Lang.tv_notice_category_download, Icons.Rounded.DownloadDone, Color(0xFF5856D6)),
}
