/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector

import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.persistent.DataStoreJson
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 「数据源类型的先后」: 已发布版本的设置怎么推、只存一份、只选列表里的类别、按先后挑 */
class KindOrderTest {
    private val context = MediaSelectorContext.EmptyForPreview.copy(
        sourceCategories = mapOf("bt" to SourceCategory.BT, "web" to SourceCategory.WEB, "drive" to SourceCategory.DRIVE),
    )

    private fun media(
        id: String,
        sourceId: String,
        kind: MediaSourceKind,
        resolution: String = "1080P",
        episodeRange: EpisodeRange = EpisodeRange.single(EpisodeSort(1)),
    ): Media = createTestDefaultMedia(
        mediaId = id,
        mediaSourceId = sourceId,
        originalUrl = "https://example.com/$id",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$id"),
        originalTitle = "[组] 番 01 [$resolution]",
        publishedTime = 0,
        properties = createTestMediaProperties(resolution = resolution, alliance = "组"),
        episodeRange = episodeRange,
        location = MediaSourceLocation.Online,
        kind = kind,
    )

    private fun included(media: Media) = MaybeExcludedMedia.Included(
        media,
        MatchMetadata(MatchMetadata.SubjectMatchKind.EXACT, MatchMetadata.EpisodeMatchKind.SORT, 100),
    )

    private val bt = media("bt-1", "bt", MediaSourceKind.BitTorrent)
    private val web = media("web-1", "web", MediaSourceKind.WEB)
    private val drive = media("drive-1", "drive", MediaSourceKind.WEB)

    private fun pick(settings: MediaSelectorSettings, vararg candidates: Media, finished: Boolean = false): Media? =
        MediaSelectionDecider.findByPreference(
            candidates.map(::included), MediaPreference.PlatformDefault, listOf("组"), context.copy(subjectFinished = finished), settings,
        )

    private fun decode(json: String) = DataStoreJson.decodeFromString(MediaSelectorSettings.serializer(), json)

    @Test
    fun `new users start with online then BT then cloud drives`() {
        assertEquals(listOf(SourceCategory.WEB, SourceCategory.BT, SourceCategory.DRIVE), MediaSelectorSettings.Default.effectiveKindOrder)
        assertEquals(MediaSourceKind.WEB, MediaSelectorSettings.Default.preferKind)
    }

    @Test
    fun `settings saved by released versions derive the order from the preferred kind`() {
        // 选了的那一类在前, 其余照新用户的相对顺序
        assertEquals(
            listOf(SourceCategory.BT, SourceCategory.WEB, SourceCategory.DRIVE),
            decode("""{"preferKind":"BitTorrent"}""").effectiveKindOrder,
        )
        assertEquals(
            listOf(SourceCategory.WEB, SourceCategory.BT, SourceCategory.DRIVE),
            decode("""{"preferKind":"WEB"}""").effectiveKindOrder,
        )
        // 「旧用户不 prefer」: 没存这一项, 不限
        decode("""{"preferSeasons":true}""").let {
            assertEquals(emptyList(), it.effectiveKindOrder)
            assertNull(it.preferKind)
        }
    }

    @Test
    fun `only the order is stored once it is changed`() {
        val changed = decode("""{"preferKind":"BitTorrent"}""").withKindOrder(listOf(SourceCategory.DRIVE, SourceCategory.BT, SourceCategory.DRIVE))
        assertEquals(listOf(SourceCategory.DRIVE, SourceCategory.BT), changed.effectiveKindOrder)
        // 网盘的源是在线类型: 选源器里按在线源等
        assertEquals(MediaSourceKind.WEB, changed.preferKind)
        val json = DataStoreJson.encodeToString(MediaSelectorSettings.serializer(), changed)
        assertFalse("preferKind" in json, json)
        assertEquals(changed, decode(json))

        val none = MediaSelectorSettings.Default.withKindOrder(emptyList())
        assertEquals(emptyList(), decode(DataStoreJson.encodeToString(MediaSelectorSettings.serializer(), none)).effectiveKindOrder)
        assertNull(none.preferKind)
    }

    @Test
    fun `moving a category first keeps the rest of the order`() {
        assertEquals(
            listOf(SourceCategory.BT, SourceCategory.DRIVE, SourceCategory.WEB),
            KindOrder.movedFirst(listOf(SourceCategory.DRIVE, SourceCategory.BT, SourceCategory.WEB), SourceCategory.BT),
        )
        assertEquals(
            listOf(SourceCategory.BT, SourceCategory.WEB, SourceCategory.DRIVE),
            KindOrder.movedFirst(emptyList(), SourceCategory.BT),
        )
    }

    @Test
    fun `categories come from the context and fall back to the media kind`() {
        assertEquals(SourceCategory.DRIVE, KindOrder.categoryOf(drive, context))
        assertEquals(SourceCategory.BT, KindOrder.categoryOf(bt, context))
        // 上下文不知道各源的类别 (测试、预览): 按资源的类型认, 网盘认成在线
        val unknown = context.copy(sourceCategories = null)
        assertEquals(SourceCategory.WEB, KindOrder.categoryOf(drive, unknown))
        assertEquals(SourceCategory.BT, KindOrder.categoryOf(bt, unknown))
        // 上下文里没有的源 (设备上的文件夹) 与本机缓存不归类, 不受限制
        val local = media("local-1", "local-folder", MediaSourceKind.WEB)
        assertNull(KindOrder.categoryOf(local, context))
        assertTrue(KindOrder.allows(local, MediaSelectorSettings.Default.withKindOrder(listOf(SourceCategory.BT)), context))
        val cache = media("cache-1", "bt", MediaSourceKind.LocalCache)
        assertTrue(KindOrder.allows(cache, MediaSelectorSettings.Default.withKindOrder(listOf(SourceCategory.WEB)), context))
    }

    @Test
    fun `a category left out of the order is never picked automatically`() {
        val btOnly = MediaSelectorSettings.Default.withKindOrder(listOf(SourceCategory.BT))
        assertFalse(KindOrder.allows(web, btOnly, context))
        assertNull(pick(btOnly, web, drive))
        assertEquals(bt, pick(btOnly, web, drive, bt))
        // 不限: 都能选
        assertTrue(KindOrder.allows(web, MediaSelectorSettings.Default.withKindOrder(emptyList()), context))
    }

    @Test
    fun `categories are tried in order`() {
        val order = { categories: List<SourceCategory> -> MediaSelectorSettings.Default.withKindOrder(categories) }
        assertEquals(drive, pick(order(listOf(SourceCategory.DRIVE, SourceCategory.BT, SourceCategory.WEB)), web, bt, drive))
        assertEquals(bt, pick(order(listOf(SourceCategory.BT, SourceCategory.DRIVE)), web, drive, bt))
        assertEquals(web, pick(order(listOf(SourceCategory.WEB, SourceCategory.BT, SourceCategory.DRIVE)), bt, drive, web))
        // 前一类里没有合偏好的 (分辨率不在偏好里), 换下一类
        val lowBt = media("bt-480", "bt", MediaSourceKind.BitTorrent, resolution = "480P")
        assertEquals(web, pick(order(listOf(SourceCategory.BT, SourceCategory.WEB)), lowBt, web))
    }

    @Test
    fun `the first category ignores season packs as before`() {
        val single = media("bt-single", "bt", MediaSourceKind.BitTorrent)
        val pack = media("bt-pack", "bt", MediaSourceKind.BitTorrent, episodeRange = EpisodeRange.season(1))
        val settings = MediaSelectorSettings.Default.withKindOrder(listOf(SourceCategory.BT, SourceCategory.WEB)).copy(preferSeasons = true)
        assertEquals(single, pick(settings, single, pack, web, finished = true))
    }

    @Test
    fun `season packs are picked only when nothing in the first category matches the preference`() {
        val lowBt = media("bt-480", "bt", MediaSourceKind.BitTorrent, resolution = "480P")
        val driveSingle = media("drive-single", "drive", MediaSourceKind.WEB)
        val drivePack = media("drive-pack", "drive", MediaSourceKind.WEB, episodeRange = EpisodeRange.season(1))
        val settings = MediaSelectorSettings.Default.withKindOrder(listOf(SourceCategory.BT, SourceCategory.DRIVE)).copy(preferSeasons = true)
        assertEquals(drivePack, pick(settings, lowBt, driveSingle, drivePack, finished = true))
        // 没完结: 不挑季度全集, 照先后轮到网盘的单集
        assertEquals(driveSingle, pick(settings, lowBt, driveSingle, drivePack, finished = false))
    }

    @Test
    fun `with BT then cloud drives and online unchecked the drive is picked when BT has nothing and online is never touched`() {
        // 芙莉莲第 1 集: BT 上只有不在偏好里的 480P, 网盘与在线都有 1080P
        val bt480 = media("dmhy.frieren-480", "bt", MediaSourceKind.BitTorrent, resolution = "480P")
        val driveEpisode = media("drive.frieren-01", "drive", MediaSourceKind.WEB)
        val girigiri = media("girigiri.frieren-01", "web", MediaSourceKind.WEB)
        val settings = MediaSelectorSettings.Default.withKindOrder(listOf(SourceCategory.BT, SourceCategory.DRIVE))
        assertEquals(driveEpisode, pick(settings, girigiri, bt480, driveEpisode))
        // 网盘也没有: 不挑在线, 只剩 BT 那一条
        assertEquals(bt480, pick(settings, girigiri, bt480))
    }
}
