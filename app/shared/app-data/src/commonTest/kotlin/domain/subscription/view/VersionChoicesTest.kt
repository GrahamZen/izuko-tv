/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.view

import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.continuation.WebSourceLineage
import me.him188.ani.app.domain.media.continuation.encodedKey
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.selection.Version
import me.him188.ani.app.domain.media.selection.VersionStanding
import me.him188.ani.app.domain.media.selection.category
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.schedule.LocalRoute
import me.him188.ani.app.domain.subscription.schedule.VersionListView
import me.him188.ani.app.domain.subscription.schedule.VersionRow
import me.him188.ani.app.domain.subscription.schedule.withLocal
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 版本列表每行的结论: 偏好那几样照选源服务的分组, 记录那几样 (正在用、指定、当前版本找不到、上次使用) 由 view 加 */
class VersionChoicesTest {
    private fun bt(alliance: String) = TorrentLineage("dmhy", null, alliance, "1080P", listOf("CHS"))
    private fun web(channel: String) = WebSourceLineage("web", "孤独摇滚", channel)

    private fun row(
        lineage: PlaybackLineage,
        standing: VersionStanding = VersionStanding.PREFERRED,
        kindListed: Boolean = true,
        excludedBy: MediaExclusionReason? = null,
        faster: Boolean = false,
    ): VersionRow {
        val media = createTestDefaultMedia(
            mediaId = lineage.encodedKey(),
            mediaSourceId = lineage.mediaSourceId,
            originalUrl = "https://example.com",
            download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:0"),
            originalTitle = "孤独摇滚 02",
            publishedTime = 0,
            properties = createTestMediaProperties(),
            episodeRange = null,
            location = MediaSourceLocation.Online,
            kind = if (lineage.category == SourceCategory.BT) MediaSourceKind.BitTorrent else MediaSourceKind.WEB,
        )
        val version = Version(
            lineage = lineage,
            key = lineage.encodedKey(),
            name = lineage.encodedKey(),
            category = lineage.category,
            mediaSourceId = lineage.mediaSourceId,
            tier = null,
            media = listOf(media),
            best = media,
            standing = standing,
            excludedBy = excludedBy,
            kindListed = kindListed,
            episodeSizeBytes = null,
            batch = false,
            latestEpisode = null,
            occurrences = 1,
        )
        return VersionRow(version, delayMillis = null, faster = faster)
    }

    private fun inUse(lineage: PlaybackLineage, mode: VersionMode = VersionMode.AUTO) =
        VersionInUse(PickedVersion(lineage, "用着的"), mode)

    private val VersionChoices.matchedKeys get() = matched.map { it.key }

    @Test
    fun `each row takes its fit from the selection service`() {
        val preferred = row(bt("喵萌"))
        val otherKind = row(web("线路1"), VersionStanding.NOT_PREFERRED, kindListed = false)
        val notPreferred = row(bt("低清组"), VersionStanding.NOT_PREFERRED, kindListed = true)
        val excluded = row(bt("不要组"), VersionStanding.EXCLUDED, excludedBy = MediaExclusionReason.ExcludedAlliance)
        val choices = versionChoicesOf(listOf(otherKind, notPreferred, excluded, preferred), inUse = null)

        assertNull(choices.current)
        // 偏好以外的类别接在满足偏好的后面, 不折进不满足的
        assertEquals(listOf(preferred.version.key, otherKind.version.key), choices.matchedKeys)
        assertEquals(listOf(VersionFit.PREFERRED, VersionFit.OTHER_KIND), choices.matched.map { it.fit })
        assertEquals(listOf(VersionFit.NOT_PREFERRED), choices.below.map { it.fit })
        assertEquals(listOf(VersionFit.EXCLUDED), choices.excluded.map { it.fit })
        assertEquals(MediaExclusionReason.ExcludedAlliance, choices.excluded.single().row?.version?.excludedBy)
    }

    @Test
    fun `the version in use leads the list and tells how it was set`() {
        val auto = row(bt("喵萌"))
        val other = row(bt("桜都"))
        val choices = versionChoicesOf(listOf(other, auto), inUse(bt("喵萌")))
        assertEquals(auto.version.key, choices.current?.key)
        assertEquals(VersionUse.AUTO, choices.current?.use)
        assertEquals(listOf(other.version.key), choices.matchedKeys)

        val pinned = versionChoicesOf(listOf(other, auto), inUse(bt("桜都"), VersionMode.PINNED))
        assertEquals(other.version.key, pinned.current?.key)
        assertEquals(VersionUse.PINNED, pinned.current?.use)
    }

    @Test
    fun `a version in use that misses the preference keeps its own fit`() {
        val low = row(bt("低清组"), VersionStanding.NOT_PREFERRED)
        val choices = versionChoicesOf(listOf(row(bt("喵萌")), low), inUse(bt("低清组"), VersionMode.PINNED))
        assertEquals(VersionFit.NOT_PREFERRED, choices.current?.fit)
        assertTrue(choices.below.isEmpty())
    }

    @Test
    fun `a version in use that is not listed this time is added from the record`() {
        val choices = versionChoicesOf(listOf(row(bt("桜都"))), inUse(bt("喵萌")))
        val current = choices.current!!
        assertTrue(current.missing)
        assertNull(current.fit)
        assertEquals(bt("喵萌").encodedKey(), current.key)
        assertEquals(SourceCategory.BT, current.category)
        assertEquals(VersionUse.AUTO, current.use)
    }

    @Test
    fun `picking for one episode does not add the missing version in use`() {
        val choices = versionChoicesOf(listOf(row(bt("桜都"))), inUse(bt("喵萌")), addMissing = false)
        assertNull(choices.current)
        assertEquals(1, choices.matched.size)
    }

    @Test
    fun `the version used before unsubscribing is marked where it is listed`() {
        val a = row(bt("喵萌"))
        val b = row(bt("桜都"))
        val outside = row(web("线路1"), VersionStanding.NOT_PREFERRED, kindListed = false)
        val choices = versionChoicesOf(listOf(a, b, outside), inUse = null, formerKey = b.version.key)
        assertEquals(listOf(a.version.key, b.version.key, outside.version.key), choices.matchedKeys)
        assertEquals(listOf(false, true, false), choices.matched.map { it.former })
    }

    @Test
    fun `an excluded version in use still leads the list`() {
        val excluded = row(bt("不要组"), VersionStanding.EXCLUDED, excludedBy = MediaExclusionReason.ExcludedAlliance)
        val choices = versionChoicesOf(listOf(row(bt("喵萌")), excluded), inUse(bt("不要组"), VersionMode.PINNED))
        assertEquals(excluded.version.key, choices.current?.key)
        assertEquals(VersionFit.EXCLUDED, choices.current?.fit)
        assertTrue(choices.excluded.isEmpty())
    }

    @Test
    fun `without a version in use the groups keep the list order`() {
        val a = row(bt("喵萌"))
        val low = row(bt("低清组"), VersionStanding.NOT_PREFERRED)
        val drive = row(web("线路1"))
        val choices = versionChoicesOf(listOf(a, low, drive), inUse = null)
        assertNull(choices.current)
        assertEquals(listOf(a.version.key, drive.version.key), choices.matchedKeys)
        assertEquals(listOf(low.version.key), choices.below.map { it.key })
        assertTrue(versionChoicesOf(emptyList(), inUse = null).isEmpty)
    }

    @Test
    fun `A198 the local route is offered on top apart from the groups and keeps its own place`() {
        val other = row(bt("喵萌"))
        val low = row(bt("低清组"), VersionStanding.NOT_PREFERRED)
        val excluded = row(bt("别的作品"), VersionStanding.EXCLUDED, excludedBy = MediaExclusionReason.SubjectNameMismatch)
        val current = inUse(web("线路1"), VersionMode.PINNED)

        val choices = versionChoicesOf(listOf(other, low), current, local = low)
        assertEquals(low, choices.local?.row)
        assertEquals(VersionFit.of(low.version), choices.local?.fit, "带它对偏好的结论")
        // 它照常在自己的那一组里 (不挪到最前、不并进别的组)
        assertEquals(listOf(other.version.key), choices.matchedKeys)
        assertEquals(listOf(low.version.key), choices.below.map { it.key })
        assertEquals(3, choices.all.size, "类别签照常数: 正在用的、喵萌、低清组")
        // 顶上那一行不跟类别签走
        assertEquals(choices.local, choices.ofCategory(SourceCategory.WEB).local)
        // 被排除的也给, 能不能指定照它自己的
        val only = versionChoicesOf(listOf(excluded), current, local = excluded)
        assertFalse(only.isEmpty)
        assertFalse(only.local!!.row!!.version.pinnable)
        // 对照: 正在用的就是它时不另给; 本机没有这部的剧集时没有
        val same = versionChoicesOf(listOf(low), inUse(low.version.lineage), local = low)
        assertNull(same.local)
        assertEquals(low, same.current?.row)
        assertNull(versionChoicesOf(listOf(other, low), current).local)
    }

    @Test
    fun `A198 the local route takes the listed row of its key and the rows stay as listed`() {
        val here = row(bt("桜都"))
        val pinned = row(bt("桜都").copy(mediaSourceId = "mikan"))
        val local = LocalRoute(1, here.version, setOf(1002))
        val view = VersionListView(1, null, listOf(pinned, here)).withLocal(local)
        assertEquals(listOf(pinned, here), view.rows, "行不动、不并成一行")
        assertEquals(here, view.local)
        // 那一行写本机下好了几集
        assertEquals(1, view.localEpisodes)
        assertEquals(3, view.withLocal(local.copy(episodeIds = setOf(1001, 1002, 1003))).localEpisodes)
        val choices = versionChoicesOf(view.rows, inUse(pinned.version.lineage, VersionMode.PINNED), local = view.local)
        assertEquals(pinned.version.key, choices.current?.key)
        assertFalse(choices.current!!.missing)
        assertNull(choices.local, "正在用的就是同一组, 只是换了个站")
        // 没列到它: 照本机那几份建; 本机没有了: 不带
        assertEquals(here.version.key, VersionListView(1, null, listOf(pinned)).withLocal(local).local?.version?.key)
        assertNull(view.withLocal(null).local)
        assertEquals(0, view.withLocal(null).localEpisodes)
    }

    @Test
    fun `A198 the local route is not offered when the version in use is the same route on another site`() {
        val local = row(bt("桜都").copy(mediaSourceId = "mikan"))
        val here = row(bt("桜都"))
        // 正在用的列到了, 或这次没列到 (照记录补的): 同组同规格跨站是同一路 (T4)
        for (rows in listOf(listOf(here), emptyList())) for (mode in VersionMode.entries) {
            assertNull(versionChoicesOf(rows, inUse(here.version.lineage, mode), local = local).local, "$mode ${rows.size}")
        }
        // 对照: 同组别的分辨率、别的组、在线的、还没有版本时照给
        val others = listOf(bt("桜都").copy(resolution = "720P"), bt("喵萌"), web("线路1"))
        for (other in others) assertEquals(local, versionChoicesOf(listOf(here), inUse(other), local = local).local?.row, "$other")
        assertEquals(local, versionChoicesOf(listOf(here), inUse = null, local = local).local?.row)
    }

    @Test
    fun `A99 a merged local route keeps its site and the representative pin restriction`() {
        val here = row(bt("桜都"))
        val away = row(bt("桜都").copy(mediaSourceId = "mikan"), VersionStanding.EXCLUDED, excludedBy = MediaExclusionReason.FromSeriesSeason)
        val merged = away.copy(version = away.version.copy(mergedKeys = setOf(here.version.key)))
        val view = VersionListView(1, null, listOf(merged)).withLocal(LocalRoute(1, here.version, setOf(1002)))
        assertEquals(here.version.key, view.local!!.version.key)
        assertFalse(view.local!!.version.pinnable)
        assertEquals(MediaExclusionReason.FromSeriesSeason, view.local!!.version.excludedBy)
        assertEquals(listOf(merged), view.rows)
    }

    @Test
    fun `filtering by category keeps each group`() {
        val torrent = row(bt("喵萌"))
        val online = row(web("线路1"))
        val excludedWeb = row(web("线路2"), VersionStanding.EXCLUDED)
        val choices = versionChoicesOf(listOf(torrent, online, excludedWeb), inUse(bt("喵萌")))
        val webOnly = choices.ofCategory(SourceCategory.WEB)
        assertNull(webOnly.current)
        assertEquals(listOf(online.version.key), webOnly.matchedKeys)
        assertEquals(listOf(excludedWeb.version.key), webOnly.excluded.map { it.key })
        assertEquals(choices, choices.ofCategory(null))
    }

    @Test
    fun `faster is carried from the row`() {
        val choices = versionChoicesOf(listOf(row(bt("喵萌")), row(bt("桜都"), faster = true)), inUse(bt("喵萌")))
        assertFalse(choices.current!!.faster)
        assertTrue(choices.matched.single().faster)
    }
}
