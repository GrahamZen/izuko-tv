/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.platform.SystemNotification
import me.him188.ani.app.platform.SystemNotificationAuthorization
import me.him188.ani.app.platform.SystemNotifier
import me.him188.ani.app.ui.update.Changelog
import me.him188.ani.app.ui.update.NewVersion
import me.him188.ani.utils.io.SystemPaths
import me.him188.ani.utils.io.createTempDirectory
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.resolve
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours

/** 应用自己的新版本什么时候发系统通知、发几次、什么时候撤 ([TvUpdateSystemNotice]). */
class TvUpdateSystemNoticeTest {
    private val dir = SystemPaths.createTempDirectory("update-notice-test")
    private val notifier = FakeNotifier()
    private var enabled = true
    private var latest: NewVersion? = version("1.1.0")
    private var failure: Exception? = null
    private var checks = 0
    private var now = 1_000_000_000_000L

    @AfterTest
    fun cleanup() = dir.deleteRecursively()

    /** 新起一个进程: 从文件里读记录 */
    private fun launchApp() = TvUpdateSystemNotice(
        notifier, dir.resolve("update-notice.txt"),
        enabled = { enabled },
        latest = {
            checks++
            failure?.let { throw it }
            latest
        },
        title = { "New Version ${it.name}" },
        now = { now },
    )

    private fun version(name: String) = NewVersion(
        name, listOf(Changelog(name, "", "## 本次更新\n\n- 第一项：说明\n- 第二项")), emptyList(), "",
    )

    @Test
    fun `a new version is posted once even after the process restarts`() = runTest {
        assertEquals("posted 1.1.0", launchApp().check())
        val posted = notifier.shown.single()
        assertEquals("New Version 1.1.0", posted.title)
        assertEquals("第一项", posted.body)
        assertEquals("1.1.0", TvUpdateNotice.versionOf(posted.payload))

        now += 24.hours.inWholeMilliseconds
        assertEquals("1.1.0 already told", launchApp().check())
        assertEquals(1, notifier.postCount)
        assertEquals(2, checks)
    }

    @Test
    fun `it is checked about once a day and again soon after a failure`() = runTest {
        latest = null
        val notice = launchApp()
        failure = IllegalStateException("offline")
        assertFailsWith<IllegalStateException> { notice.check() }
        failure = null
        assertEquals("up to date", notice.check())
        now += 19.hours.inWholeMilliseconds
        assertEquals("checked recently", notice.check())
        assertEquals("checked recently", launchApp().check())
        now += 2.hours.inWholeMilliseconds
        assertEquals("up to date", notice.check())
        // 时钟往回调过
        now -= 100.hours.inWholeMilliseconds
        assertEquals("up to date", notice.check())
        assertEquals(4, checks)
    }

    @Test
    fun `a newer version replaces the one still shown`() = runTest {
        launchApp().check()
        latest = version("1.2.0")
        now += 24.hours.inWholeMilliseconds
        assertEquals("posted 1.2.0", launchApp().check())
        assertEquals(listOf("New Version 1.2.0"), notifier.shown.map { it.title })
    }

    @Test
    fun `nothing is checked while the app is in use or the settings are off`() = runTest {
        notifier.appActive.value = true
        assertEquals("app active", launchApp().check())
        notifier.appActive.value = false
        enabled = false
        assertEquals("off", launchApp().check())
        assertEquals(0, checks)
    }

    @Test
    fun `opening the app withdraws it and a version listed there is not posted later`() = runTest {
        val notice = launchApp()
        val listed = MutableStateFlow<NewVersion?>(null)
        backgroundScope.launch { notice.watchForeground(listed) }
        runCurrent()
        notice.check()
        assertEquals(1, notifier.shown.size)

        notifier.appActive.value = true
        runCurrent()
        assertEquals(emptyList(), notifier.shown)
        listed.value = version("1.2.0")
        runCurrent()
        notifier.appActive.value = false
        runCurrent()

        latest = version("1.2.0")
        now += 24.hours.inWholeMilliseconds
        assertEquals("1.2.0 already told", notice.check())
        assertEquals(emptyList(), notifier.shown)
    }

    @Test
    fun `the record survives encoding`() {
        for (record in listOf(UpdateNoticeRecord(), UpdateNoticeRecord(5), UpdateNoticeRecord(7, "1.1.0-alpha04"))) {
            assertEquals(record, UpdateNoticeRecord.decode(record.encode()))
        }
        assertNull(UpdateNoticeRecord.decode(""))
    }

    private class FakeNotifier : SystemNotifier {
        var shown = listOf<SystemNotification>()
        var postCount = 0

        override suspend fun authorization() = SystemNotificationAuthorization.Granted
        override suspend fun requestAuthorization() = true
        override fun post(notification: SystemNotification) {
            postCount++
            shown = shown.filter { it.id != notification.id } + notification
        }

        override fun remove(ids: Collection<String>) {
            shown = shown.filter { it.id !in ids }
        }

        override val opened: Flow<String> = MutableSharedFlow()
        override val appActive = MutableStateFlow(false)
    }
}
