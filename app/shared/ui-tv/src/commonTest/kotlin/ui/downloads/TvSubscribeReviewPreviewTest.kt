/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind.DOWNLOAD
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind.PLAYBACK
import me.him188.ani.app.domain.subscription.schedule.VersionPreview
import me.him188.ani.app.domain.subscription.schedule.VersionPreviewState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 逐部查看里切自动下载 / 不下载: 换了一套 (下载的是下载那套, 不下载的是播放那套) 而存了会照它重挑时「版本」一行照那一套预览 (同保存, J1.2:
 * 自动的只在还没看过时重挑; 指定的改回自动照存下的那一套重挑); 指定的、没换的、存过一次看过了的照记着的.
 * 预览还在算 (新订上、列表还没就绪、选源器还没准备好) 时写在选, 不写记着的; 只有这一集没有能挑的才照记着的写.
 */
class TvSubscribeReviewPreviewTest {
    private val ani = testPicked("ANi 1080P", "bt")
    private val giri = testPicked("girigiri", "web")

    /** 一打开不下载、此刻用播放那套、自动挑了 girigiri */
    private val details = TvSubscribeReviewDetails(
        "A", TvSubscribeHeadline.Unknown, TvSubscribeOptions(finished = false, hasAired = true), TvDownloadPick.Off,
        TvSubscribeReviewVersions(VersionMode.AUTO, auto = giri), kind = PLAYBACK,
    )

    @Test
    fun `choosing to download previews the download set and going back does not`() {
        assertNull(tvSubscribeReviewPreviewKind(null, details), "没动: 照记着的")
        val downloading = TvSubscribeReviewEdit(null, TvDownloadPick(true))
        assertEquals(DOWNLOAD, tvSubscribeReviewDraftKind(downloading, details))
        assertEquals(DOWNLOAD, tvSubscribeReviewPreviewKind(downloading, details))
        assertNull(tvSubscribeReviewPreviewKind(TvSubscribeReviewEdit(null, TvDownloadPick.Off), details))
    }

    @Test
    fun `a pinned version is not previewed`() {
        val pinned = TvSubscribeReviewEdit(VersionChoice.Pinned(ani.lineage, ani.label), TvDownloadPick(true))
        assertNull(tvSubscribeReviewPreviewKind(pinned, details), "指定的什么都不动")
        // 还没有版本的那一部: 照弹窗里选的下载算那一套
        val waiting = details.copy(versions = TvSubscribeReviewVersions(VersionMode.AUTO, miss = VersionMiss(1)), kind = DOWNLOAD)
        assertEquals(PLAYBACK, tvSubscribeReviewDraftKind(TvSubscribeReviewEdit(null, TvDownloadPick.Off), waiting))
        assertEquals(DOWNLOAD, tvSubscribeReviewDraftKind(null, waiting.copy(initialDownload = TvDownloadPick(true))))
    }

    @Test
    fun `a preview computed beforehand shows at once when switching`() {
        // 读好这一部时就照另一套 (下载那套) 算好了: 切成下载当场写它
        assertEquals(DOWNLOAD, tvSubscribeReviewOtherKind(details))
        val previews = mapOf((1 to DOWNLOAD) to VersionPreviewState.Ready(VersionPreview(ani, null)))
        val downloading = TvSubscribeReviewEdit(null, TvDownloadPick(true))
        assertEquals(
            TvSubscribeReviewVersionLine.Showing(TvSubscribeReviewRoute.Using(ani, pinned = false)),
            tvSubscribeReviewVersionLineOf(1, downloading, details, previews),
        )
        // 没切: 照记着的写, 不看算好的
        assertEquals(
            TvSubscribeReviewVersionLine.Showing(TvSubscribeReviewRoute.Using(giri, pinned = false)),
            tvSubscribeReviewVersionLineOf(1, null, details, previews),
        )
    }

    @Test
    fun `switching before the preview is ready says it is choosing`() {
        val downloading = TvSubscribeReviewEdit(null, TvDownloadPick(true))
        assertEquals(TvSubscribeReviewVersionLine.Choosing, tvSubscribeReviewVersionLineOf(1, downloading, details, emptyMap()))
        // 这一集没有能挑的 (没播出、读不到): 照记着的写
        assertEquals(
            TvSubscribeReviewVersionLine.Showing(TvSubscribeReviewRoute.Using(giri, pinned = false)),
            tvSubscribeReviewVersionLineOf(1, downloading, details, mapOf((1 to DOWNLOAD) to VersionPreviewState.NoEpisode)),
        )
        // 不知道此刻用哪一套的不预览
        assertEquals(
            TvSubscribeReviewVersionLine.Showing(TvSubscribeReviewRoute.Using(giri, pinned = false)),
            tvSubscribeReviewVersionLineOf(1, downloading, details.copy(kind = null), emptyMap()),
        )
        assertNull(tvSubscribeReviewOtherKind(details.copy(kind = null)))
    }

    @Test
    fun `choosing auto again previews the set in use and saving counts as a change`() {
        // 已是自动 (播放那套挑了 girigiri), 版本列表里又主动选「自动」: 同一套也照它预览 (存了照此刻的偏好重挑), 不写记着的
        val again = TvSubscribeReviewEdit(VersionChoice.Auto, null)
        assertNull(tvSubscribeReviewPreviewKind(again, details), "没主动重选: 照记着的")
        assertEquals(PLAYBACK, tvSubscribeReviewPreviewKind(again, details, repick = true))
        val ready = mapOf((1 to PLAYBACK) to VersionPreviewState.Ready(VersionPreview(ani, null)))
        assertEquals(
            TvSubscribeReviewVersionLine.Showing(TvSubscribeReviewRoute.Using(ani, pinned = false)),
            tvSubscribeReviewVersionLineOf(1, again, details, ready, repick = true),
        )
        // 存过、样子没变: 主动重选了还没存算改了 (按了要交一次)
        val saved = tvSubscribeReviewSavedOf(again, details)
        assertEquals(TvSubscribeReviewSaveState.SAVED, tvSubscribeReviewSaveStateOf(saved, again, details))
        assertEquals(TvSubscribeReviewSaveState.CHANGED, tvSubscribeReviewSaveStateOf(saved, again, details, repick = true))
    }

    @Test
    fun `a preview whose episode cannot be read yet says versions cannot be looked for yet`() {
        // 审查第 28 条: 分集表读得出, 这一集的查询资料一时读不出 (没准备好, 1 分钟后再读): 不再一直写「正在选择版本」, 也不写记着的
        val downloading = TvSubscribeReviewEdit(null, TvDownloadPick(true))
        val notReady = mapOf((1 to DOWNLOAD) to VersionPreviewState.NotReady(retryAtMillis = 60_000))
        val line = tvSubscribeReviewVersionLineOf(1, downloading, details, notReady)
        assertEquals(TvSubscribeReviewVersionLine.Unavailable, line)
        assertNull(tvSubscribeReviewPickRoute(line), "版本列表里不标当前版本")
        // 资料读得出了、预览接着算出来: 换上算出的
        val ready = mapOf((1 to DOWNLOAD) to VersionPreviewState.Ready(VersionPreview(ani, null)))
        assertEquals(TvSubscribeReviewVersionLine.Showing(TvSubscribeReviewRoute.Using(ani, pinned = false)), tvSubscribeReviewVersionLineOf(1, downloading, details, ready))
    }

    @Test
    fun `while the preview is still being worked out the recorded version is not shown`() {
        // 新订上、列表还没就绪: 在算, 写在选, 不写记着的 girigiri
        val downloading = TvSubscribeReviewEdit(null, TvDownloadPick(true))
        val pending = mapOf((1 to DOWNLOAD) to VersionPreviewState.Pending)
        assertEquals(TvSubscribeReviewVersionLine.Choosing, tvSubscribeReviewVersionLineOf(1, downloading, details, pending))
        // 就绪后换上算出的
        val ready = mapOf((1 to DOWNLOAD) to VersionPreviewState.Ready(VersionPreview(ani, null)))
        assertEquals(TvSubscribeReviewVersionLine.Showing(TvSubscribeReviewRoute.Using(ani, pinned = false)), tvSubscribeReviewVersionLineOf(1, downloading, details, ready))
        // 算完了挑不出: 写差在哪, 也不写记着的
        val miss = VersionMiss(1, others = 2)
        val none = mapOf((1 to DOWNLOAD) to VersionPreviewState.Ready(VersionPreview(null, miss)))
        assertEquals(TvSubscribeReviewVersionLine.Showing(TvSubscribeReviewRoute.Missing(miss)), tvSubscribeReviewVersionLineOf(1, downloading, details, none))
    }

    @Test
    fun `after saving once switching the download still previews the new set`() {
        // 原样存过一次 (看过了, 不在「已查到版本」里了), 回到它再切成下载: 自动的照样照下载那套重挑, 写算好的 ANi
        val downloading = TvSubscribeReviewEdit(null, TvDownloadPick(true))
        val previews = mapOf((1 to DOWNLOAD) to VersionPreviewState.Ready(VersionPreview(ani, null)))
        assertEquals(DOWNLOAD, tvSubscribeReviewPreviewKind(downloading, details))
        assertEquals(
            TvSubscribeReviewVersionLine.Showing(TvSubscribeReviewRoute.Using(ani, pinned = false)),
            tvSubscribeReviewVersionLineOf(1, downloading, details, previews),
        )
        // 存的时候交的版本没动 (null): 保存只改下载, 自动的由领域层照新那一套重挑
        assertNull(tvSubscribeReviewChoiceOf(downloading, details).first)
    }

    @Test
    fun `choosing auto again previews the set of the chosen download`() {
        // 此刻就是自动的, 弹窗里指定过又改回自动并切成下载: 照下载那套重挑
        val back = TvSubscribeReviewEdit(VersionChoice.Auto, TvDownloadPick(true))
        assertEquals(DOWNLOAD, tvSubscribeReviewPreviewKind(back, details))
        // 下载开关没换: 照记着的
        assertNull(tvSubscribeReviewPreviewKind(TvSubscribeReviewEdit(VersionChoice.Auto, TvDownloadPick.Off), details))

        // 此刻是指定的, 弹窗里改回自动并切成下载: 存了以后照下载那套重挑 (J1.1)
        val pinnedNow = details.copy(versions = TvSubscribeReviewVersions(VersionMode.PINNED, pinned = giri))
        assertEquals(DOWNLOAD, tvSubscribeReviewPreviewKind(back, pinnedNow))
        // 还没改回自动的照指定的写
        assertNull(tvSubscribeReviewPreviewKind(TvSubscribeReviewEdit(null, TvDownloadPick(true)), pinnedNow))
    }

    @Test
    fun `the version list opened from the button follows the set and the version the button shows`() {
        // 切成下载: 版本列表照下载那套, 当前版本标那一颗写的 (照下载那套预览出的 ANi), 不是记着的 girigiri
        val downloading = TvSubscribeReviewEdit(null, TvDownloadPick(true))
        val ready = mapOf((1 to DOWNLOAD) to VersionPreviewState.Ready(VersionPreview(ani, null)))
        assertEquals(DOWNLOAD, tvSubscribeReviewDraftKind(downloading, details))
        assertEquals(ani, tvSubscribeReviewPickRoute(tvSubscribeReviewVersionLineOf(1, downloading, details, ready)))
        // 还在算: 不标当前版本; 没切的照记着的、照播放那套
        assertNull(tvSubscribeReviewPickRoute(tvSubscribeReviewVersionLineOf(1, downloading, details, emptyMap())))
        assertEquals(PLAYBACK, tvSubscribeReviewDraftKind(null, details))
        assertEquals(giri, tvSubscribeReviewPickRoute(tvSubscribeReviewVersionLineOf(1, null, details, ready)))
        // 预览挑不出: 没有当前版本
        val none = mapOf((1 to DOWNLOAD) to VersionPreviewState.Ready(VersionPreview(null, VersionMiss(1))))
        assertNull(tvSubscribeReviewPickRoute(tvSubscribeReviewVersionLineOf(1, downloading, details, none)))
    }

    @Test
    fun `the version button shortens only a finished search with nothing matching`() {
        // 查完了没有符合偏好的: 只写「暂无符合偏好的版本」, 为什么在版本列表里看
        assertTrue(tvSubscribeReviewMissIsShort(VersionMiss(1, others = 2)))
        // 还没首播在等的、暂时查不了的 (版本列表里看不到为什么)、还没查过的照写全
        assertFalse(tvSubscribeReviewMissIsShort(VersionMiss(1, waiting = true)))
        assertFalse(tvSubscribeReviewMissIsShort(VersionMiss(1, reason = MissReason.NO_EPISODES)))
        assertFalse(tvSubscribeReviewMissIsShort(null))
    }

    @Test
    fun `the preview writes the version it would pick or why there is none`() {
        assertEquals(TvSubscribeReviewRoute.Using(ani, pinned = false), tvSubscribeReviewPreviewRoute(VersionPreview(ani, null)))
        val miss = VersionMiss(1, others = 2)
        assertEquals(TvSubscribeReviewRoute.Missing(miss), tvSubscribeReviewPreviewRoute(VersionPreview(null, miss)))
    }
}
