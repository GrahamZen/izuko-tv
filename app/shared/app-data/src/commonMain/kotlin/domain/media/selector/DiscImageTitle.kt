/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector

/**
 * 标题写着是光盘原盘: BDMV 目录、ISO 镜像 (BDISO / DVDISO)、「原盘」「原碟」. 下下来是整张盘, 认不出哪个文件是哪一集,
 * 播放器不能按集放, 也大得多 (一季上百 GB); 选源器把它归进 [MediaExclusionReason.UnsupportedByPlatformPlayer].
 */
fun isDiscImageTitle(title: String): Boolean = DISC_IMAGE.containsMatchIn(title)

private val DISC_IMAGE = Regex("""\bBDMV\b|\b(?:BD|DVD)?ISO\b|原盘|原碟|原盤""", RegexOption.IGNORE_CASE)
