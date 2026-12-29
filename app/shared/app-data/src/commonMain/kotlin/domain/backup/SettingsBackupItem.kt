/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.backup

import kotlinx.serialization.Serializable

/**
 * 设置备份里能勾选的内容 (docs/contributing/code/settings-backup.md); 名字与内容同手机、电视之间同步的 (`TvSyncItem`),
 * 另加 [SETTINGS] 与 [BANGUMI_LOGIN]。[code] 是文件与接口里用的名字, 先后是界面上列出来的先后。
 */
enum class SettingsBackupItem(val code: String, val effect: Effect) {
    /** 播放记录 (不含收藏与评分, 本地用户另有「导出收藏与播放记录」) */
    HISTORY("history", Effect.MERGE),

    /** 订了哪几部作品 */
    SUBSCRIPTIONS("subscriptions", Effect.MERGE),

    /** 弹幕屏蔽词与各弹幕来源的开关 */
    DANMAKU("danmaku", Effect.MERGE),

    /** 数据源、弹幕服务器、自己添加的分享; 能逐条勾 (见 [SettingsBackupSource]) */
    MEDIA_SOURCES("sources", Effect.MERGE),
    SUBJECT_CHOICES("subjects", Effect.MERGE),

    /** 别的项以外的全部应用设置 (见 [SettingsBackupSettings]) */
    SETTINGS("settings", Effect.REPLACE),
    MEDIA_PREFERENCE("preference", Effect.REPLACE),
    PLAYBACK("playback", Effect.REPLACE),
    DRIVE_ACCOUNTS("drives", Effect.LOGIN),
    BANGUMI_LOGIN("bangumi", Effect.LOGIN),
    ;

    /** 导入时怎么办 */
    enum class Effect {
        /** 只添加和更新, 文件里没有的留着 */
        MERGE,

        /** 换成文件里的 */
        REPLACE,

        /** 登录信息: 换成文件里的; 默认不勾 */
        LOGIN,
    }

    companion object {
        fun ofCodes(codes: Collection<String>): Set<SettingsBackupItem> = entries.filterTo(LinkedHashSet()) { it.code in codes }
    }
}

/**
 * 导出或导入哪些。
 *
 * @property sources 勾着哪几条数据源 ([SettingsBackupSource.id]); null = 全部. 只在勾了 [SettingsBackupItem.MEDIA_SOURCES] 时看它
 * @property deleteOtherSources 导入时删除这台设备上有、文件里没有的数据源 ([OpenedSettingsBackup.othersHere])
 */
data class SettingsBackupPick(
    val items: Set<SettingsBackupItem>,
    val sources: Set<String>? = null,
    val deleteOtherSources: Boolean = false,
)

/**
 * 能单独勾选的一条数据源。
 *
 * @property id 在勾选里用的名字 ([SettingsBackupPick.sources])
 * @property name 界面上叫什么
 * @property detail 名字以外写出来的地址; 没有为空
 * @property count 数据源订阅里有几个数据源、分享有几个; 别的是 0
 * @property hasLogin 里面填着账号密码一类的
 */
data class SettingsBackupSource(
    val id: String,
    val kind: Kind,
    val name: String,
    val detail: String = "",
    val count: Int = 0,
    val hasLogin: Boolean = false,
) {
    enum class Kind {
        /** 数据源订阅, 连同它带来的数据源 */
        SUBSCRIPTION,

        /** 自己添加的与自带的数据源 */
        CUSTOM,
        DANMAKU_SERVER,

        /** 自己给作品添加的分享, 合成一条 */
        SHARES,
    }
}

/** 备份是哪个用户导出的: 播放记录与订阅是这个用户的 */
@Serializable
data class SettingsBackupUser(val local: Boolean, val bangumiId: Int? = null, val name: String = "") {
    /** 两份记录是不是同一个人的 (本地用户没有编号, 只能照名字认) */
    fun isSameAs(other: SettingsBackupUser): Boolean =
        local == other.local && if (local) name == other.name else bangumiId == other.bangumiId
}
