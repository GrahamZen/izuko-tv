/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

/**
 * 系统剪贴板里别的应用复制的链接 (见 ui-tv 的 TouchCopiedLinkHost). 读内容时系统会告诉用户 (安卓 12 起弹一句, iOS 16 起问允不允许粘贴),
 * 所以先问 [stamp] 与有没有链接, 这两样系统不提示.
 */
interface CopiedLinkSource {
    /** 剪贴板换一次内容就变的标记; 是空的、此刻不让看、是应用自己复制的时为 null */
    fun stamp(): String?

    /** 可能有链接时读出文字交给 [callback]; 没有链接、读不到、用户不允许时交 null. 主线程上调与回调 */
    fun readIfLink(callback: CopiedTextCallback)
}

fun interface CopiedTextCallback {
    fun onText(text: String?)
}

/** iOS 的由 Swift 在建 Compose 页面之前设好 (ExternalLinks.swift 的 CopiedLinkReader); 别的平台是 null */
var iosCopiedLinkSource: CopiedLinkSource? = null
