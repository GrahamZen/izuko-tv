/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.datasources.api.topic.titles

/**
 * 标题写的是 BD 分卷: 有 `Vol.7`、`Vol 7`、`Volume 7` 这样的卷号 (大小写不论; 「Vol.1-9」「Vol.1-Vol.2」「Vol.01_09」这样的几卷同样算).
 * 一卷是一两张蓝光盘, 收的是其中几集, 不是一整季. 标题解析 ([LabelFirstRawTitleParser]) 认集数前去掉卷号 ([withoutVolumeNumbers]),
 * 也不按「有 BD 没集数就是季度全集」认它; 标题里另写了集数范围的 (「Vol.7 [25-28]」) 照那个范围.
 */
fun isVolumeTitle(title: String): Boolean = VOLUMES.containsMatchIn(title)

/** 去掉卷号 (连着几卷的整段): 「Vol 7」的 7 不是第 7 集, 「Vol.1-9」也不是第 1~9 集 */
internal fun String.withoutVolumeNumbers(): String = VOLUMES.replace(this, " ")

private const val VOLUME = """vol(?:ume)?[ ._]*\d+"""

/**
 * 一卷或连着的几卷 (「Vol.1-9」「Vol.01_09」「Vol.3-Vol.4」「Vol.1 + Vol.2」); 前面连着字母的不算 (「Revolution 2」「Evolve」).
 * 隔着空格的「Vol 2 - 07」是第 2 卷的第 07 集: 只有紧挨着的数字、或者又写了 Vol 的才算卷号.
 */
private val VOLUMES = Regex("""(?<![A-Za-z])$VOLUME(?:[-~_]\d+|\s*[-~_+&]\s*$VOLUME)*""", RegexOption.IGNORE_CASE)
