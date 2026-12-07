/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import me.him188.ani.app.data.models.preference.AnitorrentConfig
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.models.preference.TorrentPeerConfig
import me.him188.ani.app.data.models.preference.VideoScaffoldConfig
import me.him188.ani.app.domain.torrent.peer.PeerFilterRule
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_media_alliance
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/**
 * 「设置 → 调试」里登记已有设置项的那一套 ([RemoteSettingSpec] / [RemoteGenericSettings]): 按字段名读写数据类里的一个字段,
 * 按字段类型定网页上的输入方式, 解析网页提交的原文.
 */
class RemoteGenericSettingsTest {
    /**
     * 调试区登记的每一项, 字段都要在数据类里找得到、输入方式与字段类型对得上: 设置的字段改名或换类型时在这里失败,
     * 而不是网页上那一项悄悄失效.
     */
    @Test
    fun `every debug item resolves to a field it can edit`() {
        val keys = RemoteDebugSettings.items.map { it.key }
        assertEquals(keys.distinct(), keys, "key 不能重复")
        for (spec in RemoteDebugSettings.items) {
            spec.resolvedEditor
        }
    }

    @Test
    fun `writing one field keeps the others`() {
        val spec = spec(MediaPreference.serializer(), "excludedAlliancePatterns")
        val before = MediaPreference.PlatformDefault.copy(alliancePatterns = listOf("A"), showWithoutSubtitle = true)

        val after = spec.write(before, JsonArray(listOf(JsonPrimitive("B"), JsonPrimitive("C"))))

        assertEquals(before.copy(excludedAlliancePatterns = listOf("B", "C")), after)
        assertEquals(JsonArray(listOf(JsonPrimitive("B"), JsonPrimitive("C"))), spec.read(after))
    }

    /** 按行拼起来存的一个字符串也能当多行改; 有一行不满足格式就整次不存, 提示里带上那一行 */
    @Test
    fun `lines kept as one string are parsed and checked line by line`() {
        val spec = spec(
            AnitorrentConfig.serializer(), "extraTrackers",
            RemoteSettingEditor.Lines(accepts = { it.startsWith("udp://") }, invalidMessage = "bad line {0}"),
        )

        val ok = RemoteGenericSettings.parse(spec, " udp://a.example:1337/announce \n\nudp://b.example:80\n")
        assertIs<RemoteGenericSettings.Parsed.Value>(ok)
        assertEquals(JsonPrimitive("udp://a.example:1337/announce\nudp://b.example:80"), ok.element)

        val bad = RemoteGenericSettings.parse(spec, "udp://a.example:1337/announce\nnot-a-tracker")
        assertIs<RemoteGenericSettings.Parsed.Error>(bad)
        assertContains(bad.message, "not-a-tracker")
    }

    /** 嵌套字段 (`localRule.xxx`): 只换最里面那个字段, 同一层与外层的其他字段都不动 */
    @Test
    fun `nested field is read and written in place`() {
        val spec = spec(TorrentPeerConfig.serializer(), "localRule.blockedIdRegex")
        val before = TorrentPeerConfig(
            enableIdFilter = true,
            ipBlackList = listOf("1.2.3.4"),
            localRule = PeerFilterRule(listOf("10.0.0.0/8"), listOf("-XL"), listOf("go\\.torrent")),
        )

        assertEquals(JsonArray(listOf(JsonPrimitive("-XL"))), spec.read(before))
        val after = spec.write(before, JsonArray(listOf(JsonPrimitive("-HP[0-9]{4}-"))))

        assertEquals(before.copy(localRule = before.localRule.copy(blockedIdRegex = listOf("-HP[0-9]{4}-"))), after)
        assertIs<RemoteSettingEditor.Lines>(spec.resolvedEditor)
    }

    @Test
    fun `nested path must go through non-null data classes`() {
        assertIs<RemoteSettingEditor.Lines>(spec(TorrentPeerConfig.serializer(), "localRule.blockedIpPattern").resolvedEditor)
        assertFailsWith<IllegalArgumentException> {
            spec(TorrentPeerConfig.serializer(), "localRule.noSuchField").resolvedEditor
        }
        // 中间一段是列表, 不是数据类
        assertFailsWith<IllegalArgumentException> {
            spec(TorrentPeerConfig.serializer(), "ipBlackList.size").resolvedEditor
        }
    }

    @Test
    fun `lines are split by line and optionally by commas`() {
        assertEquals(listOf("a", "b,c", "d"), RemoteGenericSettings.splitLines(" a \n\nb,c\n d \n a", splitCommas = false))
        assertEquals(listOf("a", "b", "c", "d"), RemoteGenericSettings.splitLines("a\nb，c, ,d", splitCommas = true))
        assertEquals(emptyList<String>(), RemoteGenericSettings.splitLines(" \n ,", splitCommas = true))
    }

    @Test
    fun `editor is inferred from the field type`() {
        assertIs<RemoteSettingEditor.Toggle>(spec(MediaSelectorSettings.serializer(), "hideSingleEpisodeForCompleted").resolvedEditor)
        assertIs<RemoteSettingEditor.Choice>(spec(MediaSelectorSettings.serializer(), "preferKind").resolvedEditor)
        assertIs<RemoteSettingEditor.Number>(spec(VideoScaffoldConfig.serializer(), "upNextTipLeadSeconds").resolvedEditor)
        assertIs<RemoteSettingEditor.Text>(spec(MediaPreference.serializer(), "alliance").resolvedEditor)
        assertIs<RemoteSettingEditor.Lines>(spec(MediaPreference.serializer(), "alliancePatterns").resolvedEditor)
    }

    @Test
    fun `mismatched editor or missing field fails`() {
        assertFailsWith<IllegalArgumentException> {
            spec(MediaPreference.serializer(), "noSuchField").resolvedEditor
        }
        assertFailsWith<IllegalArgumentException> {
            spec(MediaPreference.serializer(), "alliancePatterns", RemoteSettingEditor.Toggle).resolvedEditor
        }
    }

    private fun <T> spec(serializer: KSerializer<T>, field: String, editor: RemoteSettingEditor? = null) = RemoteSettingSpec(
        key = field,
        settings = { error("not used") },
        serializer = serializer,
        fieldName = field,
        title = Lang.settings_media_alliance,
        editor = editor,
    )
}
