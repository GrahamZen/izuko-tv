/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.network

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class SealedNoticesAssetTest {
    // GitHub 接口 releases/tags/{tag} 的回应, 删到只剩用得上的几项外加几项不认识的
    private val release = """
        {
          "id": 9001, "tag_name": "notices", "name": "应用内通知", "prerelease": false,
          "assets": [
            {"id": 3141, "name": "other.txt", "size": 9, "download_count": 1, "updated_at": "2026-11-20T10:00:00Z"},
            {"id": 2718, "name": "notices.txt", "size": 43, "download_count": 3848, "updated_at": "2026-11-22T04:50:13Z",
             "uploader": {"login": "someone"}, "browser_download_url": "https://github.com/x/y/releases/download/notices/notices.txt"}
          ]
        }
    """.trimIndent()

    private val uploadedAt = Instant.parse("2026-11-22T04:50:13Z").toEpochMilliseconds()

    @Test
    fun `the asset is found by name with its id and upload time`() {
        assertEquals(
            SealedNoticesAsset.Published("2718@2026-11-22T04:50:13Z", uploadedAt),
            SealedNoticesAsset.parse(release, "notices.txt"),
        )
    }

    @Test
    fun `a release without the asset has no notices`() {
        assertEquals(SealedNoticesAsset.NotPublished, SealedNoticesAsset.parse(release, "missing.txt"))
        assertEquals(SealedNoticesAsset.NotPublished, SealedNoticesAsset.parse("""{"tag_name": "notices", "assets": []}""", "notices.txt"))
    }

    @Test
    fun `an unreadable reply is not taken as an answer`() {
        assertFailsWith<Exception> { SealedNoticesAsset.parse("<html>rate limited</html>", "notices.txt") }
    }

    @Test
    fun `the same asset as the saved one is not downloaded again`() {
        val asset = SealedNoticesAsset.Published("2718@2026-11-22T04:50:13Z", uploadedAt)
        assertEquals(SealedNoticesAsset.Step.Keep, SealedNoticesAsset.step(asset, "2718@2026-11-22T04:50:13Z"))
    }

    @Test
    fun `a changed asset or nothing saved is downloaded`() {
        val asset = SealedNoticesAsset.Published("2719@2026-11-27T08:00:00Z", uploadedAt)
        assertEquals(SealedNoticesAsset.Step.Download, SealedNoticesAsset.step(asset, "2718@2026-11-22T04:50:13Z"))
        assertEquals(SealedNoticesAsset.Step.Download, SealedNoticesAsset.step(asset, null))
    }

    @Test
    fun `when the release info is unavailable the asset is downloaded as before`() {
        assertEquals(SealedNoticesAsset.Step.Download, SealedNoticesAsset.step(null, "2718@2026-11-22T04:50:13Z"))
        assertEquals(SealedNoticesAsset.Step.Download, SealedNoticesAsset.step(null, null))
    }

    @Test
    fun `no release clears the notices`() {
        assertEquals(SealedNoticesAsset.Step.Clear, SealedNoticesAsset.step(SealedNoticesAsset.NotPublished, "2718@2026-11-22T04:50:13Z"))
    }

    @Test
    fun `a just uploaded asset is not remembered so the next check downloads again`() {
        val asset = SealedNoticesAsset.Published("2718@2026-11-22T04:50:13Z", uploadedAt)
        assertNull(SealedNoticesAsset.remember(asset, uploadedAt + 30.seconds.inWholeMilliseconds))
        assertEquals("2718@2026-11-22T04:50:13Z", SealedNoticesAsset.remember(asset, uploadedAt + 2.minutes.inWholeMilliseconds))
    }

    @Test
    fun `nothing is remembered when the release info was unavailable or there is no release`() {
        assertNull(SealedNoticesAsset.remember(null, uploadedAt + 60.minutes.inWholeMilliseconds))
        assertNull(SealedNoticesAsset.remember(SealedNoticesAsset.NotPublished, uploadedAt))
    }
}
