/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.download

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import me.him188.ani.app.domain.media.cache.engine.MediaStats
import me.him188.ani.app.tools.toProgress
import me.him188.ani.app.ui.download.components.DownloadItem
import me.him188.ani.app.ui.download.components.DownloadStatus
import me.him188.ani.app.ui.download.components.SubjectDownloadGroup
import me.him188.ani.app.ui.download.components.createTestDownloadItem
import me.him188.ani.app.ui.download.subject.EpisodeDownloadItem
import me.him188.ani.app.ui.download.subject.SubjectDownloadActions
import me.him188.ani.app.ui.download.subject.SubjectDownloadsContent
import me.him188.ani.app.ui.download.subject.SubjectDownloadsUiState
import me.him188.ani.app.ui.download.subject.buildSubjectDownloadItems
import me.him188.ani.app.ui.foundation.AniUiBehavior
import me.him188.ani.app.ui.foundation.LONG_CLICK_DURATION_MILLIS
import me.him188.ani.app.ui.foundation.LONG_PRESS_MIN_HOLD
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.cache_episode_pause_download
import me.him188.ani.app.ui.lang.cache_episode_resume_download
import me.him188.ani.app.ui.lang.cache_management_play
import me.him188.ani.app.ui.lang.cache_management_select_all
import me.him188.ani.app.ui.lang.cache_management_selected_count
import me.him188.ani.app.ui.lang.cache_subject_delete
import me.him188.ani.app.ui.mediafetch.MediaSourceInfoProvider
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.platform.annotations.TestOnly
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/**
 * 缓存总页电视版的两栏焦点 ([TvDownloadPanes]): 左边一块可聚焦的方块代替侧边栏, 内容区是一个焦点组, 同主壳.
 */
@OptIn(TestOnly::class, InternalComposeUiApi::class)
class TvDownloadPanesTest {
    private val finishedA = createTestDownloadItem(3, subjectName = "Group A", subjectId = 1, episodeId = 103, progress = 1f.toProgress())
    private val pausedA = createTestDownloadItem(4, subjectName = "Group A", subjectId = 1, episodeId = 104, initialState = DownloadStatus.PAUSED)
    private val downloadingB = createTestDownloadItem(1, subjectName = "Group B", subjectId = 2, episodeId = 201, initialState = DownloadStatus.IN_PROGRESS)

    private val groupA = SubjectDownloadGroup(1, "Group A", listOf(finishedA, pausedA), UnifiedCollectionType.DOING)
    private val groupB = SubjectDownloadGroup(2, "Group B", listOf(downloadingB), UnifiedCollectionType.DOING)

    /** 只缓存了靠后的一集: 右栏的第一条下载行在屏幕外. */
    private val finishedC = createTestDownloadItem(28, subjectName = "Group C", subjectId = 3, episodeId = 328, progress = 1f.toProgress())
    private val groupC = SubjectDownloadGroup(3, "Group C", listOf(finishedC), UnifiedCollectionType.DOING)

    private val episodes = mapOf(
        1 to (1..4).map { episode(100 + it, it) },
        2 to (1..2).map { episode(200 + it, it) },
        3 to (1..30).map { episode(300 + it, it) },
    )

    private fun episode(id: Int, sort: Int) =
        EpisodeDownloadItem(id, EpisodeSort(sort), "Episode $sort", UnifiedCollectionType.WISH, hasPublished = true)

    private val content = FocusRequester()
    private val shell = FocusRequester()
    private var shellHasFocus by mutableStateOf(false)
    private lateinit var focusManager: FocusManager
    private var shownSubject by mutableStateOf<Int?>(null)
    private val played = mutableListOf<DownloadItem>()
    private val resumed = mutableListOf<String>()

    private var pageState by mutableStateOf(DownloadManagementUiState.Placeholder)

    private fun AniComposeUiTest.setPage(groups: List<SubjectDownloadGroup> = listOf(groupA, groupB)) {
        pageState = DownloadManagementUiState(MediaStats.Unspecified, groups)
        setPageContent()
        // 侧边栏按右 = 对内容区焦点组 requestFocus (见 TvMainScreenLayout)
        runOnIdle { content.requestFocus() }
        waitForIdle()
    }

    /**
     * @param bringIntoViewSpec 页面所在处框架的 bring-into-view 规则; null = 桌面默认
     * @param pageSize 整页 (含代替侧边栏的方块) 的大小; null = 铺满测试窗口
     */
    private fun AniComposeUiTest.setPageContent(bringIntoViewSpec: BringIntoViewSpec? = null, pageSize: DpSize? = null) {
        setContent {
            focusManager = LocalFocusManager.current
            ProvideCompositionLocalsForPreview {
                CompositionLocalProvider(
                    LocalAniUiBehavior provides AniUiBehavior(focusDrivenNavigation = true),
                    LocalBringIntoViewSpec provides (bringIntoViewSpec ?: LocalBringIntoViewSpec.current),
                ) {
                    // 同主壳 (TvMainScreenLayout): 进壳的焦点先送进内容区, 送不进时照默认落到最左边的侧边栏
                    Row(
                        (if (pageSize != null) Modifier.size(pageSize) else Modifier.fillMaxSize())
                            .focusRequester(shell)
                            .onFocusChanged { shellHasFocus = it.hasFocus }
                            .focusProperties { onEnter = { content.requestFocus() } }
                            .focusGroup(),
                    ) {
                        Box(Modifier.size(48.dp).testTag("rail").focusable())
                        Box(Modifier.weight(1f).focusRequester(content).focusGroup()) {
                            DownloadManagementScreen(
                                state = pageState,
                                selfInfo = null,
                                onPlay = {}, onResume = {}, onPause = {}, onViewDetail = {}, onDelete = {}, onClickLogin = {},
                                detailPaneContent = { group, selection ->
                                    SideEffect { shownSubject = group?.subjectId }
                                    if (group != null) {
                                        SubjectDownloadsContent(
                                            state = SubjectDownloadsUiState(
                                                items = buildSubjectDownloadItems(episodes[group.subjectId].orEmpty(), group.entries),
                                                downloads = group.entries,
                                                episodesLoading = false,
                                                downloadsLoading = false,
                                            ),
                                            selection = selection,
                                            actions = SubjectDownloadActions(
                                                download = {}, cancelRequest = {}, pause = {}, resume = { resumed += it },
                                                delete = {}, pauseAll = {}, resumeAll = {}, reload = {},
                                            ),
                                            sourceInfoProvider = MediaSourceInfoProvider(getSourceInfoFlow = { flowOf(null) }),
                                            onPlay = { played += it },
                                            onViewDetail = null,
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * 同 Android: 方向键没人接就按方向移动焦点 (桌面上方向键本身不移动焦点).
     */
    private fun AniComposeUiTest.press(key: Key) {
        val consumed = onRoot().performKeyPress(KeyEvent(key, KeyEventType.KeyDown))
        val direction = when (key) {
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionDown -> FocusDirection.Down
            Key.DirectionLeft -> FocusDirection.Left
            Key.DirectionRight -> FocusDirection.Right
            else -> null
        }
        if (!consumed && direction != null) runOnIdle { focusManager.moveFocus(direction) }
        onRoot().performKeyPress(KeyEvent(key, KeyEventType.KeyUp))
    }

    private fun text(resource: StringResource) = runBlocking { getString(resource) }

    /** 卡片左边空白处的颜色: 卡的底色, 持焦时叠着焦点态层. */
    private fun AniComposeUiTest.cardColor(title: String): Color {
        val image = onNodeWithText(title).captureToImage()
        return image.toPixelMap()[8, image.height / 2]
    }

    private fun assertSameColor(expected: Color, actual: Color, message: String) {
        val diff = maxOf(abs(expected.red - actual.red), abs(expected.green - actual.green), abs(expected.blue - actual.blue))
        assertTrue(diff < 3f / 255, "$message: $expected vs $actual")
    }

    @Test
    fun `entering the page focuses the viewed group card`() = runAniComposeUiTest {
        setPage()
        onNodeWithText("Group A").assertIsFocused()
    }

    @Test
    fun `entering before the list loads waits for the first card`() = runAniComposeUiTest {
        setPageContent()
        mainClock.autoAdvance = false
        runOnIdle { content.requestFocus() }
        mainClock.advanceTimeBy(100)
        // 没有先落到右上角或筛选栏的按钮上
        onAllNodes(isFocused()).assertCountEquals(0)
        runOnIdle { pageState = DownloadManagementUiState(MediaStats.Unspecified, listOf(groupA, groupB)) }
        mainClock.advanceTimeBy(100)
        onNodeWithText("Group A").assertIsFocused()
    }

    @Test
    fun `while the list loads the focus waits inside the page and never visits the side rail`() = runAniComposeUiTest {
        setPageContent()
        mainClock.autoAdvance = false
        runOnIdle { content.requestFocus() }
        // 列表加载了好一阵: 焦点停在页面里看不见的占位上, 侧边栏一次都没拿到焦点, 页面里也没有哪一项亮着.
        // 全局兜底照常在跑 (哪都没有焦点时把焦点送进壳), 它一直没有出手的理由
        repeat(30) {
            mainClock.advanceTimeBy(100)
            if (!shellHasFocus) runOnIdle { shell.requestFocus() }
            onNodeWithTag("rail").assertIsNotFocused()
            onAllNodes(isFocused()).assertCountEquals(0)
        }
        runOnIdle { pageState = DownloadManagementUiState(MediaStats.Unspecified, listOf(groupA, groupB)) }
        mainClock.advanceTimeBy(200)
        onNodeWithText("Group A").assertIsFocused()
    }

    @Test
    fun `pressing left while the list loads goes to the side rail and stays there`() = runAniComposeUiTest {
        setPageContent()
        mainClock.autoAdvance = false
        runOnIdle { content.requestFocus() }
        mainClock.advanceTimeBy(300)
        press(Key.DirectionLeft)
        mainClock.advanceTimeBy(100)
        onNodeWithTag("rail").assertIsFocused()
        runOnIdle { pageState = DownloadManagementUiState(MediaStats.Unspecified, listOf(groupA, groupB)) }
        mainClock.advanceTimeBy(300)
        onNodeWithTag("rail").assertIsFocused()
        onNodeWithText("Group A").assertIsNotFocused()
    }

    @Test
    fun `a list that loads empty moves the focus from the placeholder to where the page puts it`() = runAniComposeUiTest {
        setPageContent()
        mainClock.autoAdvance = false
        runOnIdle { content.requestFocus() }
        mainClock.advanceTimeBy(300)
        // 加载完了一部都没有: 焦点照页面本来的落点 (页面里的某一项), 不留在看不见的占位上, 也不去侧边栏
        runOnIdle { pageState = DownloadManagementUiState(MediaStats.Unspecified, emptyList()) }
        mainClock.advanceTimeBy(300)
        onNodeWithTag("rail").assertIsNotFocused()
        onAllNodes(isFocused()).assertCountEquals(1)
    }

    /** 加载时占位卡左边空白处的颜色. */
    private fun AniComposeUiTest.loadingCardColor(): Color {
        val image = onNodeWithTag(TV_DOWNLOAD_LOADING_CARD_TAG).captureToImage()
        return image.toPixelMap()[8, image.height / 2]
    }

    /** 同 Android: 确定键没人接时框架把它当「进入」移动焦点. */
    private fun AniComposeUiTest.pressConfirm() {
        val consumed = onRoot().performKeyPress(KeyEvent(Key.DirectionCenter, KeyEventType.KeyDown))
        if (!consumed) runOnIdle { focusManager.moveFocus(FocusDirection.Enter) }
        onRoot().performKeyPress(KeyEvent(Key.DirectionCenter, KeyEventType.KeyUp))
    }

    @Test
    fun `while the list loads the placeholder card shows the waiting focus`() = runAniComposeUiTest {
        setPageContent()
        mainClock.autoAdvance = false
        runOnIdle { content.requestFocus() }
        mainClock.advanceTimeBy(1000)
        val waiting = loadingCardColor()
        press(Key.DirectionLeft)
        mainClock.advanceTimeBy(1000)
        onNodeWithTag("rail").assertIsFocused()
        val idle = loadingCardColor()
        assertNotEquals(idle, waiting, "the placeholder card looks focused only while the focus waits on it")

        runOnIdle { pageState = DownloadManagementUiState(MediaStats.Unspecified, listOf(groupA, groupB)) }
        mainClock.advanceTimeBy(1000)
        onNodeWithTag(TV_DOWNLOAD_LOADING_CARD_TAG).assertDoesNotExist()
        // 焦点在侧边栏: 左栏正在看的那一部铺选中色 (不叠焦点态层), 另一部是普通卡
        assertSameColor(waiting, cardColor("Group A"), "waiting placeholder card vs the viewed card")
        assertSameColor(idle, cardColor("Group B"), "idle placeholder card vs a plain card")
    }

    @Test
    fun `confirm and arrow keys while the list loads keep the focus waiting for the first card`() = runAniComposeUiTest {
        setPageContent()
        mainClock.autoAdvance = false
        runOnIdle { content.requestFocus() }
        mainClock.advanceTimeBy(300)
        pressConfirm()
        press(Key.DirectionUp)
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        mainClock.advanceTimeBy(300)
        onAllNodes(isFocused()).assertCountEquals(0)
        onNodeWithTag("rail").assertIsNotFocused()
        runOnIdle { pageState = DownloadManagementUiState(MediaStats.Unspecified, listOf(groupA, groupB)) }
        mainClock.advanceTimeBy(300)
        onNodeWithText("Group A").assertIsFocused()
    }

    @Test
    fun `the detail pane follows list focus only after it rests`() = runAniComposeUiTest {
        setPage()
        runOnIdle { assertEquals(1, shownSubject) }
        mainClock.autoAdvance = false
        press(Key.DirectionDown)
        onNodeWithText("Group B").assertIsFocused()
        mainClock.advanceTimeBy(TV_DOWNLOAD_FOLLOW_DELAY.inWholeMilliseconds / 2)
        assertEquals(1, shownSubject)
        mainClock.advanceTimeBy(TV_DOWNLOAD_FOLLOW_DELAY.inWholeMilliseconds)
        assertEquals(2, shownSubject)
    }

    @Test
    fun `the selected color moves with list focus before the detail pane follows`() = runAniComposeUiTest {
        setPage()
        mainClock.autoAdvance = false
        press(Key.DirectionDown)
        mainClock.advanceTimeBy(TV_DOWNLOAD_FOLLOW_DELAY.inWholeMilliseconds * 9 / 10)
        assertEquals(1, shownSubject)
        val focusedBefore = cardColor("Group B")
        val previousBefore = cardColor("Group A")
        mainClock.advanceTimeBy(1_000)
        assertEquals(2, shownSubject)
        assertSameColor(cardColor("Group B"), focusedBefore, "the focused card turns selected only after the detail pane follows")
        assertSameColor(cardColor("Group A"), previousBefore, "the previous card stays selected until the detail pane follows")
        // 焦点进了右栏, 底色留在右栏正在看的那一部
        press(Key.DirectionRight)
        mainClock.advanceTimeBy(1_000)
        assertNotEquals(cardColor("Group A"), cardColor("Group B"))
    }

    @Test
    fun `moving down a long list comes to rest with the focused card in view`() = runAniComposeUiTest {
        val groups = (1..12).map { i ->
            val item = createTestDownloadItem(
                1000 + i, subjectName = "Long $i", subjectId = 100 + i, episodeId = 1000 + i, progress = 1f.toProgress(),
            )
            SubjectDownloadGroup(100 + i, "Long $i", listOf(item), UnifiedCollectionType.DOING)
        }
        pageState = DownloadManagementUiState(MediaStats.Unspecified, groups)
        setPageContent(AndroidTvPivotSpec, TV_SCREEN)
        runOnIdle { content.requestFocus() }
        waitForIdle()
        val firstAtTop = onNodeWithText("Long 1").getBoundsInRoot()
        mainClock.autoAdvance = false
        fun assertRestsInView(i: Int) {
            val card = onNodeWithText("Long $i")
            card.assertIsFocused()
            mainClock.advanceTimeBy(1_500)
            val rested = card.getBoundsInRoot()
            mainClock.advanceTimeBy(300)
            assertEquals(rested, card.getBoundsInRoot(), "the list keeps scrolling with card $i focused")
            assertTrue(rested.top >= 0.dp && rested.bottom <= TV_SCREEN.height, "focused card $i at $rested is off screen")
        }
        for (i in 2..groups.size) {
            press(Key.DirectionDown)
            assertRestsInView(i)
        }
        for (i in groups.size - 1 downTo 1) {
            press(Key.DirectionUp)
            assertRestsInView(i)
        }
        // 回到第一部时列表回顶, 总体统计露出来
        assertEquals(firstAtTop, onNodeWithText("Long 1").getBoundsInRoot())
    }

    @Test
    fun `right on a card focuses its first cached episode`() = runAniComposeUiTest {
        setPage()
        press(Key.DirectionRight)
        waitForIdle()
        onNodeWithContentDescription(text(Lang.cache_management_play)).assertIsFocused()
    }

    @Test
    fun `right scrolls the detail to a cached episode further down`() = runAniComposeUiTest {
        setPage(listOf(groupC))
        onNodeWithContentDescription(text(Lang.cache_management_play)).assertDoesNotExist()
        press(Key.DirectionRight)
        waitForIdle()
        onNodeWithContentDescription(text(Lang.cache_management_play)).assertIsFocused()
    }

    @Test
    fun `right before the list rests switches the detail then focuses its episode`() = runAniComposeUiTest {
        setPage()
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        waitForIdle()
        assertEquals(2, shownSubject)
        onNodeWithContentDescription(text(Lang.cache_episode_pause_download)).assertIsFocused()
    }

    @Test
    fun `left from the detail returns to the viewed group card`() = runAniComposeUiTest {
        setPage()
        press(Key.DirectionRight)
        waitForIdle()
        press(Key.DirectionDown)
        onNodeWithContentDescription(text(Lang.cache_episode_resume_download)).assertIsFocused()
        press(Key.DirectionLeft)
        waitForIdle()
        onNodeWithText("Group A").assertIsFocused()
        assertEquals(1, shownSubject)
    }

    @Test
    fun `right returns to the episode last focused in that subject`() = runAniComposeUiTest {
        setPage()
        press(Key.DirectionRight)
        waitForIdle()
        press(Key.DirectionDown)
        press(Key.DirectionLeft)
        waitForIdle()
        press(Key.DirectionRight)
        waitForIdle()
        onNodeWithContentDescription(text(Lang.cache_episode_resume_download)).assertIsFocused()
    }

    @Test
    fun `confirm runs the primary action and holding it opens the menu`() = runAniComposeUiTest {
        setPage()
        press(Key.DirectionRight)
        waitForIdle()
        onNodeWithContentDescription(text(Lang.cache_management_play)).assertIsFocused()
        press(Key.DirectionCenter)
        runOnIdle { assertEquals(listOf(finishedA.id), played.map { it.id }) }

        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        runOnIdle { assertEquals(listOf(pausedA.id), resumed) }

        // 按住: 第二发 KeyDown 且距按下够久才算长按 (见 tvLongPressKey)
        onRoot().performKeyPress(KeyEvent(Key.DirectionCenter, KeyEventType.KeyDown))
        Thread.sleep(LONG_PRESS_MIN_HOLD.inWholeMilliseconds + 100)
        onRoot().performKeyPress(KeyEvent(Key.DirectionCenter, KeyEventType.KeyDown))
        // 菜单已经弹出, 抬起落在菜单的窗口上
        onAllNodes(isRoot()).onLast().performKeyPress(KeyEvent(Key.DirectionCenter, KeyEventType.KeyUp))
        waitForIdle()
        onNodeWithText(text(Lang.cache_subject_delete)).assertExists()
        // 按钮已经是「继续」, 菜单里只剩按钮上没有的
        onNodeWithText(text(Lang.cache_episode_resume_download)).assertDoesNotExist()
        onNodeWithText(text(Lang.cache_management_play)).assertExists()
        // 长按那一次的余波不会点中菜单项, 也不会再触发一次主操作
        runOnIdle { assertEquals(listOf(pausedA.id), resumed) }
    }

    @Test
    fun `holding a group selects just that group and keeps the focus on it`() = runAniComposeUiTest {
        setPage()
        onNodeWithText("Group A").assertIsFocused()
        mainClock.autoAdvance = false
        onRoot().performKeyPress(KeyEvent(Key.DirectionCenter, KeyEventType.KeyDown))
        mainClock.advanceTimeBy(LONG_CLICK_DURATION_MILLIS + 100)
        // 松手落在此刻持焦的那一项上: 焦点被挪到右上角「选择所有」的话会把全部都选上
        onRoot().performKeyPress(KeyEvent(Key.DirectionCenter, KeyEventType.KeyUp))
        mainClock.autoAdvance = true
        waitForIdle()
        onNodeWithText(runBlocking { getString(Lang.cache_management_selected_count, groupA.entries.size) }).assertExists()
        onNodeWithText("Group A").assertIsFocused()
        onNodeWithContentDescription(text(Lang.cache_management_select_all)).assertIsNotFocused()
    }

    private companion object {
        /** 1080p 电视 (密度 2) 的屏幕. */
        val TV_SCREEN = DpSize(960.dp, 540.dp)

        /** 安卓电视上框架默认的 bring-into-view (androidx 的 PivotBringIntoViewSpec): 焦点项的上沿滚到视口 30% 处. */
        val AndroidTvPivotSpec = object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val target = 0.3f * containerSize
                val leading = if (size <= containerSize && containerSize - target < size) containerSize - size else target
                return offset - leading
            }
        }
    }
}
