/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import me.him188.ani.app.domain.media.TranscodedPlaybacks
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.mediaselect.summary.MediaSelectorSourceSummary
import me.him188.ani.app.ui.mediaselect.summary.MediaSelectorSummary
import me.him188.ani.app.ui.mediaselect.summary.MediaSelectorSummaryCard
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletControlSizes
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletSourceButton
import me.him188.ani.app.videoplayer.ui.PlayerStatsOverlay
import me.him188.ani.app.videoplayer.ui.PlayerStatsSnapshot
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** 手机、平板播放页上的「转码」: 数据源卡片、全屏时的数据源按钮、「播放信息」 */
class TranscodedPlaybackLabelUiTest {
    private val summary = MediaSelectorSummary.Selected(
        MediaSelectorSourceSummary("Drive", sourceIconUrl = ""), "Show - 01.mkv", isPerfectMatch = true, mediaId = MEDIA_ID,
    )

    @AfterTest
    fun reset() = TranscodedPlaybacks.record(MEDIA_ID, transcoded = false)

    @Test
    fun `the source card follows what the last resolve gave`() = runAniComposeUiTest {
        setContent {
            ProvideCompositionLocalsForPreview {
                MediaSelectorSummaryCard(summary.withTranscodedMark(), onClickManualSelect = {})
            }
        }
        onNodeWithText("Drive", useUnmergedTree = true).assertIsDisplayed()

        TranscodedPlaybacks.record(MEDIA_ID, transcoded = true)
        waitForIdle()
        onNodeWithText("Drive · Transcoded", useUnmergedTree = true).assertIsDisplayed()

        TranscodedPlaybacks.record(MEDIA_ID, transcoded = false)
        waitForIdle()
        onNodeWithText("Drive", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("Drive · Transcoded", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `a long source name on the button does not push the mark out`() = runAniComposeUiTest {
        val name = "A very long source name that never fits into the button"
        setContent {
            ProvideCompositionLocalsForPreview {
                Row(Modifier.width(600.dp)) {
                    TabletSourceButton(MediaSelectorSourceSummary(name, ""), transcoded = true, TabletControlSizes.Phone, onClick = {})
                }
            }
        }
        val label = onNodeWithText(name, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val mark = onNodeWithText("Transcoded", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(label.width <= 180.dp)
        assertTrue(mark.left >= label.right)
        assertTrue(mark.width > 40.dp)
    }

    @Test
    fun `the button says nothing about an original file`() = runAniComposeUiTest {
        setContent {
            ProvideCompositionLocalsForPreview {
                TabletSourceButton(MediaSelectorSourceSummary("Drive", ""), transcoded = false, TabletControlSizes.Phone, onClick = {})
            }
        }
        onNodeWithText("Drive", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("Transcoded", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `playback info shows the extra rows`() = runAniComposeUiTest {
        setContent { PlayerStatsOverlay(STATS, extraRows = listOf("File" to "Transcoded by the drive")) }
        onNodeWithText("File", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("Transcoded by the drive", useUnmergedTree = true).assertIsDisplayed()
    }

    private companion object {
        const val MEDIA_ID = "transcoded-label-test"

        val STATS = PlayerStatsSnapshot(
            backend = "test", playbackState = "Ready", title = null, positionMillis = 0, durationMillis = 1000, playbackSpeed = null,
            resolution = null, frameRate = null, videoCodec = null, videoBitrate = null, audioCodec = null, audioBitrate = null,
            audioSampleRate = null, audioChannels = null, realtimeInputBitrate = null, realtimeDemuxBitrate = null,
            decodedVideoFrames = null, decodedAudioFrames = null, droppedVideoFrames = null, droppedAudioBuffers = null,
        )
    }
}
