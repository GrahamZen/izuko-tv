/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import me.him188.ani.app.data.models.preference.AnitorrentConfig
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.models.preference.TorrentPeerConfig
import me.him188.ani.app.data.repository.user.Settings
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.remote_settings_peer_client_rules
import me.him188.ani.app.ui.lang.remote_settings_tracker_subscriptions
import me.him188.ani.app.ui.lang.remote_settings_tracker_subscriptions_description
import me.him188.ani.app.ui.lang.remote_settings_peer_client_rules_description
import me.him188.ani.app.ui.lang.remote_settings_peer_id_rules
import me.him188.ani.app.ui.lang.remote_settings_peer_id_rules_description
import me.him188.ani.app.ui.lang.remote_settings_peer_ip_blacklist
import me.him188.ani.app.ui.lang.remote_settings_peer_ip_blacklist_description
import me.him188.ani.app.ui.lang.remote_settings_peer_ip_rules
import me.him188.ani.app.ui.lang.remote_settings_peer_ip_rules_description
import me.him188.ani.app.ui.lang.settings_media_alliance
import me.him188.ani.app.ui.lang.settings_media_alliance_description
import me.him188.ani.app.ui.lang.settings_media_any
import me.him188.ani.app.ui.lang.settings_media_excluded_alliance
import me.him188.ani.app.ui.lang.settings_media_excluded_alliance_description
import me.him188.ani.app.ui.lang.settings_media_excluded_alliance_none
import me.him188.ani.app.ui.lang.settings_media_excluded_title
import me.him188.ani.app.ui.lang.settings_media_excluded_title_description
import me.him188.ani.app.ui.lang.settings_media_required_title
import me.him188.ani.app.ui.lang.settings_media_required_title_description
import me.him188.ani.app.ui.lang.settings_media_search_concurrency
import me.him188.ani.app.ui.lang.settings_media_search_concurrency_description
import me.him188.ani.app.ui.lang.settings_media_torrent_extra_trackers
import me.him188.ani.app.ui.lang.settings_media_torrent_extra_trackers_dialog_description
import me.him188.ani.utils.ipparser.IpSeqRange
import org.jetbrains.compose.resources.StringResource

/**
 * Web 控制台「设置」里的通用设置项清单: 登记一行 (哪个设置、哪个字段、用设置页的哪条文案), 网页上就有对应的卡片,
 * 不用另写网页代码, 也不用补译文 (标题与说明用设置页的文案, 本来就有各语言).
 *
 * 只登记改了就生效、不用确认的字段 (逐行的格式检查用 [RemoteSettingEditor.Lines] 的 `accepts`); 要测试连接、二次确认、
 * 密码只写不读的 (代理、镜像、PikPak 账号) 在 [RemoteSettings] 里单独写.
 * 字段名写错或改名时 `RemoteSettingsCatalogTest` 会失败.
 */
internal object RemoteSettingsCatalog {
    val items: List<RemoteSettingSpec<*>> = listOf(
        RemoteSettingSpec(
            key = "extraTrackers",
            settings = { anitorrentConfig },
            serializer = AnitorrentConfig.serializer(),
            fieldName = "extraTrackers",
            title = Lang.settings_media_torrent_extra_trackers,
            description = Lang.settings_media_torrent_extra_trackers_dialog_description,
            // BT 下载开始前与内置 tracker 一起添加 (见 AnitorrentEngine)
            editor = RemoteSettingEditor.Lines(accepts = ::isTrackerUrl, invalidMessage = "这一行不像 tracker 地址：{0}"),
            page = RemoteSettingPage.Bt,
        ),
        RemoteSettingSpec(
            key = "trackerSubscriptions",
            settings = { anitorrentConfig },
            serializer = AnitorrentConfig.serializer(),
            fieldName = "trackerSubscriptionUrls",
            title = Lang.remote_settings_tracker_subscriptions,
            description = Lang.remote_settings_tracker_subscriptions_description,
            // 存下就开始拉 (TrackerSubscriptionRepository.keepUpdated 跟着地址走), 每天重拉一次
            editor = RemoteSettingEditor.Lines(accepts = ::isWebUrl, invalidMessage = "这一行不是网址：{0}"),
            status = { RemoteTrackerSubscriptions.status() },
            action = RemoteSettingAction("立即更新") { RemoteTrackerSubscriptions.refresh() },
            page = RemoteSettingPage.Bt,
        ),
        RemoteSettingSpec(
            key = "preferredAlliances",
            settings = { defaultMediaPreference },
            serializer = MediaPreference.serializer(),
            fieldName = "alliancePatterns",
            title = Lang.settings_media_alliance,
            description = Lang.settings_media_alliance_description,
            placeholder = Lang.settings_media_any,
            // 设置页那一条用逗号分隔, 两种都认; 顺序就是优先级
            editor = RemoteSettingEditor.Lines(splitCommas = true),
        ),
        RemoteSettingSpec(
            key = "excludedAlliances",
            settings = { defaultMediaPreference },
            serializer = MediaPreference.serializer(),
            fieldName = "excludedAlliancePatterns",
            title = Lang.settings_media_excluded_alliance,
            description = Lang.settings_media_excluded_alliance_description,
            placeholder = Lang.settings_media_excluded_alliance_none,
            editor = RemoteSettingEditor.Lines(splitCommas = true),
        ),
        RemoteSettingSpec(
            key = "excludedTitles",
            settings = { defaultMediaPreference },
            serializer = MediaPreference.serializer(),
            fieldName = "excludedTitlePatterns",
            title = Lang.settings_media_excluded_title,
            description = Lang.settings_media_excluded_title_description,
            placeholder = Lang.settings_media_excluded_alliance_none,
            editor = RemoteSettingEditor.Lines(splitCommas = true),
        ),
        RemoteSettingSpec(
            key = "requiredTitles",
            settings = { defaultMediaPreference },
            serializer = MediaPreference.serializer(),
            fieldName = "requiredTitlePatterns",
            title = Lang.settings_media_required_title,
            description = Lang.settings_media_required_title_description,
            placeholder = Lang.settings_media_any,
            editor = RemoteSettingEditor.Lines(splitCommas = true),
        ),
        // BT 的 Peer 过滤 (同设置页「Peer 过滤和屏蔽设置」): 规则文字在这里改, 各项开关留在电视上.
        // 黑名单总是生效; 三类本地规则在对应开关打开时才生效 (见 TorrentPeerConfig.createRuleWithEnabled)
        RemoteSettingSpec(
            key = "peerIpBlackList",
            settings = { torrentPeerConfig },
            serializer = TorrentPeerConfig.serializer(),
            fieldName = "ipBlackList",
            title = Lang.remote_settings_peer_ip_blacklist,
            description = Lang.remote_settings_peer_ip_blacklist_description,
            // 黑名单与 IP 规则一样交给 PeerIpFilter 解析, 解析不了的那条不生效
            editor = RemoteSettingEditor.Lines(accepts = ::isIpPattern, invalidMessage = "这一行不是有效的 IP 地址或规则：{0}"),
            page = RemoteSettingPage.Bt,
        ),
        RemoteSettingSpec(
            key = "peerIpRules",
            settings = { torrentPeerConfig },
            serializer = TorrentPeerConfig.serializer(),
            fieldName = "localRule.blockedIpPattern",
            title = Lang.remote_settings_peer_ip_rules,
            description = Lang.remote_settings_peer_ip_rules_description,
            editor = RemoteSettingEditor.Lines(accepts = ::isIpPattern, invalidMessage = "这一行不是有效的 IP 地址或规则：{0}"),
            page = RemoteSettingPage.Bt,
        ),
        RemoteSettingSpec(
            key = "peerIdRules",
            settings = { torrentPeerConfig },
            serializer = TorrentPeerConfig.serializer(),
            fieldName = "localRule.blockedIdRegex",
            title = Lang.remote_settings_peer_id_rules,
            description = Lang.remote_settings_peer_id_rules_description,
            // 规则在建过滤器时直接编译 (PeerIdFilter), 写错的正则不能存进去
            editor = RemoteSettingEditor.Lines(accepts = ::isRegex, invalidMessage = "这一行不是有效的正则表达式：{0}"),
            page = RemoteSettingPage.Bt,
        ),
        RemoteSettingSpec(
            key = "peerClientRules",
            settings = { torrentPeerConfig },
            serializer = TorrentPeerConfig.serializer(),
            fieldName = "localRule.blockedClientRegex",
            title = Lang.remote_settings_peer_client_rules,
            description = Lang.remote_settings_peer_client_rules_description,
            editor = RemoteSettingEditor.Lines(accepts = ::isRegex, invalidMessage = "这一行不是有效的正则表达式：{0}"),
            page = RemoteSettingPage.Bt,
        ),
    )

    /**
     * 只在 debug 包「设置 → 调试」里出现的已有设置项 (见 [RemoteDebugSettings]): 开发时要反复切的设置临时登记在这里, 写法同 [items],
     * 不用去电视设置页一层层找; 用完删掉. key 不能与 [items] 重名.
     */
    val debugItems: List<RemoteSettingSpec<*>> = listOf(
        // 测量用: 脚本经调试区直接改「同时搜索的数据源」, 量各档的开播时间
        RemoteSettingSpec(
            key = "searchConcurrency",
            settings = { mediaSelectorSettings },
            serializer = MediaSelectorSettings.serializer(),
            fieldName = "searchConcurrency",
            title = Lang.settings_media_search_concurrency,
            description = Lang.settings_media_search_concurrency_description,
        ),
    )

    private val TRACKER_SCHEMES = listOf("udp://", "http://", "https://", "ws://", "wss://")

    private fun isTrackerUrl(line: String): Boolean = TRACKER_SCHEMES.any { line.startsWith(it, ignoreCase = true) }

    private fun isWebUrl(line: String): Boolean =
        listOf("http://", "https://").any { line.startsWith(it, ignoreCase = true) && line.length > it.length }

    /** Peer 的 IP 规则: 与过滤时同一个解析器 ([IpSeqRange]) 认得的写法. */
    fun isIpPattern(line: String): Boolean = runCatching { IpSeqRange.parse(line) }.isSuccess

    fun isRegex(line: String): Boolean = runCatching { Regex(line) }.isSuccess
}

/** 网页上怎么改这一项. 不写时按字段类型定 (见 [RemoteSettingSpec.resolvedEditor]). */
internal sealed interface RemoteSettingEditor {
    /** 网页上的类型名, 网页按它画输入框. */
    val type: String

    /**
     * 每行一项的多行输入, [splitCommas] 时逗号也算分隔. 空白项不留, 重复的只留一个.
     * 字段可以是文字列表, 也可以是按行拼起来的一个字符串.
     *
     * @param accepts 每行要满足的格式; 有一行不满足就整次不存, 提示 [invalidMessage] (简体原文, 走网页译文表, `{0}` 是那一行).
     */
    class Lines(
        val splitCommas: Boolean = false,
        val accepts: ((String) -> Boolean)? = null,
        val invalidMessage: String = "格式不对：{0}",
    ) : RemoteSettingEditor {
        override val type: String get() = "lines"
    }

    /** 一行文字. 字段可为 null 时, 留空存 null. */
    data object Text : RemoteSettingEditor {
        override val type: String get() = "text"
    }

    /** 开关, 改了立即保存. */
    data object Toggle : RemoteSettingEditor {
        override val type: String get() = "toggle"
    }

    /** 数字, 可以限定范围. */
    data class Number(val min: Double? = null, val max: Double? = null) : RemoteSettingEditor {
        override val type: String get() = "number"
    }

    /** 枚举下拉, 改了立即保存; [labels] 是各个枚举名对应的设置页文案, 没给的显示枚举名. */
    data class Choice(val labels: Map<String, StringResource> = emptyMap()) : RemoteSettingEditor {
        override val type: String get() = "choice"
    }

    /**
     * 选项现算的下拉 (如缓存位置: 此刻接着哪些盘), 改了立即保存. 字段是可空的文字, 选项值 `null` 在网页上是空串.
     * 只收此刻列出的选项.
     */
    class Options(val options: suspend () -> List<Option>) : RemoteSettingEditor {
        override val type: String get() = "choice"

        class Option(val value: String?, val label: String)
    }
}

/** 设置卡片上的第二个按钮 (如「立即更新」): [label] 是按钮文字 (简体原文, 走网页译文表), 按下运行 [run], 返回给网页的提示. */
internal class RemoteSettingAction(val label: String, val run: suspend () -> String)

/** 清单里的一项在 Web 控制台的哪一页: 设置标签的「播放与弹幕」组, 或数据源标签的 BT 页. */
internal enum class RemoteSettingPage(val id: String) {
    Play("play"),
    Bt("bt"),
}

/**
 * 清单里的一项.
 *
 * @param key 网页与接口里用的名字, 清单里唯一.
 * @param fieldName 数据类里的字段名 (序列化名, 一般就是属性名). 嵌套的字段用 `.` 连起来, 如 `localRule.blockedIpPattern`
 * (中间每一段都要是不可空的数据类, 改的时候只换最里面那个字段).
 */
internal class RemoteSettingSpec<T>(
    val key: String,
    val settings: SettingsRepository.() -> Settings<T>,
    val serializer: KSerializer<T>,
    val fieldName: String,
    val title: StringResource,
    val description: StringResource? = null,
    val placeholder: StringResource? = null,
    val editor: RemoteSettingEditor? = null,
    /** 卡片上输入框下面的一段状态 (如订阅上次拉到多少), 每次给网页清单时现算; null 时不显示. */
    val status: (suspend () -> String?)? = null,
    /** 卡片上「保存」旁边的第二个按钮, 见 [RemoteSettingAction]. */
    val action: RemoteSettingAction? = null,
    /** 存之前看一眼新值 (已按字段类型解析好): 返回一句提示时不存, 网页弹这句 (如片库没有权限时打不开). */
    val check: (suspend (JsonElement) -> String?)? = null,
    /** 存好之后接着做的事 (如打开片库时一并关掉「标记看过后删除缓存」), 返回的一句接在「已保存」后面. */
    val onSaved: (suspend (JsonElement) -> String?)? = null,
    /** 这台设备上有没有这一项 (如片库只在安卓 11 起有): 没有时网页不列, 也不收. 不写时总有. */
    val available: (() -> Boolean)? = null,
    /** 网页上放在哪一页. */
    val page: RemoteSettingPage = RemoteSettingPage.Play,
) {
    val isAvailable: Boolean get() = available?.invoke() != false

    private val path: List<String> get() = fieldName.split('.')

    /** 字段的序列化描述; 没有这个字段, 或中间一段不是不可空的数据类时抛异常. */
    val fieldDescriptor: SerialDescriptor
        get() {
            var descriptor = serializer.descriptor
            path.forEachIndexed { i, name ->
                require(i == 0 || (descriptor.kind == StructureKind.CLASS && !descriptor.isNullable)) {
                    "$key: ${path.take(i).joinToString(".")} 不是不可空的数据类, 改不了它里面的字段"
                }
                val index = descriptor.getElementIndex(name)
                require(index != CompositeDecoder.UNKNOWN_NAME) { "${descriptor.serialName} 没有字段 $name" }
                descriptor = descriptor.getElementDescriptor(index)
            }
            return descriptor
        }

    /** 网页上的输入方式: 写了的先检查与字段类型对得上, 没写的按字段类型定. */
    val resolvedEditor: RemoteSettingEditor
        get() {
            val d = fieldDescriptor
            val inferred = when {
                d.kind == PrimitiveKind.BOOLEAN -> RemoteSettingEditor.Toggle
                d.kind == PrimitiveKind.STRING -> RemoteSettingEditor.Text
                d.kind in NUMBER_KINDS -> RemoteSettingEditor.Number()
                d.kind == SerialKind.ENUM -> RemoteSettingEditor.Choice()
                d.kind == StructureKind.LIST && d.getElementDescriptor(0).kind == PrimitiveKind.STRING -> RemoteSettingEditor.Lines()
                else -> throw IllegalArgumentException("$key: 字段 $fieldName 的类型 ${d.serialName} 网页上没法改")
            }
            val declared = editor ?: return inferred
            if (declared is RemoteSettingEditor.Lines && d.kind == PrimitiveKind.STRING) return declared // 按行拼起来的字符串
            if (declared is RemoteSettingEditor.Options && d.kind == PrimitiveKind.STRING) return declared
            require(declared::class == inferred::class) { "$key: 字段 $fieldName 是 ${d.serialName}, 不能用 ${declared.type} 改" }
            return declared
        }

    /** 当前值里这个字段的 JSON. */
    fun read(value: T): JsonElement {
        var element: JsonElement = RemoteGenericSettings.json.encodeToJsonElement(serializer, value)
        for (name in path) element = (element as? JsonObject)?.get(name) ?: return JsonNull
        return element
    }

    /** 只换掉这个字段, 其余照旧 (嵌套时外层的其他字段也不动). */
    fun write(value: T, element: JsonElement): T {
        val json = RemoteGenericSettings.json
        val fields = json.encodeToJsonElement(serializer, value).jsonObject
        return json.decodeFromJsonElement(serializer, replaceAt(fields, path, element))
    }

    private fun replaceAt(obj: JsonObject, path: List<String>, element: JsonElement): JsonObject {
        val name = path.first()
        val replaced = if (path.size == 1) element else replaceAt(obj.getValue(name).jsonObject, path.drop(1), element)
        return JsonObject(obj + (name to replaced))
    }

    private companion object {
        val NUMBER_KINDS = setOf(
            PrimitiveKind.BYTE, PrimitiveKind.SHORT, PrimitiveKind.INT, PrimitiveKind.LONG,
            PrimitiveKind.FLOAT, PrimitiveKind.DOUBLE,
        )
    }
}

/**
 * [RemoteSettingsCatalog] 的读写: 读出各项给网页 (标题 / 说明 / 输入方式 / 当前值), 网页改了按 key 写回.
 *
 * 不靠反射: 设置都是 @Serializable 的数据类 (DataStore 本来就这么存), 按字段名把当前值编成 JSON、换掉这一个字段再解回去写入.
 */
internal object RemoteGenericSettings {
    /** 带上默认值编码, 解码时字段齐全; 与 DataStore 存的格式无关, 只用来换字段. */
    val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    /** 给网页的清单 ([specs] 默认是正式清单; 调试区传 [RemoteSettingsCatalog.debugItems]). */
    suspend fun describe(repository: SettingsRepository, specs: List<RemoteSettingSpec<*>> = RemoteSettingsCatalog.items): JsonArray {
        val items = specs.filter { it.isAvailable }.map { describe(it, repository) }
        return JsonArray(items)
    }

    private suspend fun <T> describe(spec: RemoteSettingSpec<T>, repository: SettingsRepository): JsonObject {
        val editor = spec.resolvedEditor
        val stored = spec.read(spec.settings(repository).flow.first())
        // 多行一律给网页列表: 按行拼起来存的字符串在这里拆开
        val value = if (editor is RemoteSettingEditor.Lines && stored is JsonPrimitive && stored.isString) {
            JsonArray(splitLines(stored.content, splitCommas = false).map(::JsonPrimitive))
        } else if (editor is RemoteSettingEditor.Options && stored is JsonNull) {
            JsonPrimitive("")
        } else {
            stored
        }
        val title = getStringOffMain(spec.title)
        val description = spec.description?.let { getStringOffMain(it) }
        val placeholder = spec.placeholder?.let { getStringOffMain(it) }
        val choices = when (editor) {
            is RemoteSettingEditor.Choice -> {
                val d = spec.fieldDescriptor
                (0 until d.elementsCount).map { d.getElementName(it) }.map { name ->
                    name to (editor.labels[name]?.let { getStringOffMain(it) } ?: name)
                }
            }

            is RemoteSettingEditor.Options -> editor.options().map { (it.value ?: "") to it.label }
            else -> null
        }
        // 在选项之后算: 现算选项时可能刚重新读过 (如缓存位置重列了一遍盘), 状态要跟它一致
        val status = spec.status?.invoke()
        return buildJsonObject {
            put("key", spec.key)
            put("page", spec.page.id)
            put("title", title)
            description?.let { put("description", it) }
            placeholder?.let { put("placeholder", it) }
            put("editor", editor.type)
            put("value", value)
            status?.let { put("status", it) }
            spec.action?.let { put("action", tr(it.label)) }
            if (editor is RemoteSettingEditor.Number) {
                editor.min?.let { put("min", it) }
                editor.max?.let { put("max", it) }
                // 小数字段: 网页数字框默认只收整数
                if (spec.fieldDescriptor.kind == PrimitiveKind.FLOAT || spec.fieldDescriptor.kind == PrimitiveKind.DOUBLE) put("step", "any")
            }
            if (choices != null) {
                putJsonArray("choices") {
                    for ((name, label) in choices) addJsonObject {
                        put("value", name)
                        put("label", label)
                    }
                }
            }
        }
    }

    /** 网页提交的一项: [raw] 是表单里的原文 (多行 / 文字 / "1"=开 / 数字 / 枚举名), 在 [specs] 里按 key 找. */
    fun set(
        repository: SettingsRepository,
        key: String,
        raw: String,
        specs: List<RemoteSettingSpec<*>> = RemoteSettingsCatalog.items,
    ): JsonObject {
        val spec = specs.firstOrNull { it.key == key && it.isAvailable }
            ?: return result(false, tr("没有这一项设置：{0}", key))
        return runBlocking { setTyped(spec, repository, raw) }
    }

    /** 网页按了这一项的第二个按钮 ([RemoteSettingSpec.action]). */
    fun action(key: String, specs: List<RemoteSettingSpec<*>> = RemoteSettingsCatalog.items): JsonObject {
        val action = specs.firstOrNull { it.key == key && it.isAvailable }?.action
            ?: return result(false, tr("没有这一项设置：{0}", key))
        return result(true, runBlocking { action.run() })
    }

    private suspend fun <T> setTyped(spec: RemoteSettingSpec<T>, repository: SettingsRepository, raw: String): JsonObject {
        val editor = spec.resolvedEditor
        if (editor is RemoteSettingEditor.Options && editor.options().none { (it.value ?: "") == raw }) {
            return result(false, tr("没有这个选项：{0}", raw))
        }
        val element = when (val parsed = parse(spec, raw)) {
            is Parsed.Value -> parsed.element
            is Parsed.Error -> return result(false, parsed.message)
        }
        spec.check?.invoke(element)?.let { return result(false, it) }
        spec.settings(repository).update { spec.write(this, element) }
        val saved = tr("已保存「{0}」", getStringOffMain(spec.title))
        return result(true, spec.onSaved?.invoke(element)?.let { "$saved\n$it" } ?: saved)
    }

    sealed interface Parsed {
        class Value(val element: JsonElement) : Parsed
        class Error(val message: String) : Parsed
    }

    /** 网页提交的原文换成字段的 JSON; 格式不对时给出提示. */
    fun parse(spec: RemoteSettingSpec<*>, raw: String): Parsed {
        val d = spec.fieldDescriptor
        return when (val editor = spec.resolvedEditor) {
            is RemoteSettingEditor.Lines -> {
                val lines = splitLines(raw, editor.splitCommas)
                val bad = editor.accepts?.let { accepts -> lines.firstOrNull { !accepts(it) } }
                when {
                    bad != null -> Parsed.Error(tr(editor.invalidMessage, bad))
                    d.kind == PrimitiveKind.STRING -> Parsed.Value(JsonPrimitive(lines.joinToString("\n")))
                    else -> Parsed.Value(JsonArray(lines.map(::JsonPrimitive)))
                }
            }

            RemoteSettingEditor.Text -> Parsed.Value(if (raw.isEmpty() && d.isNullable) JsonNull else JsonPrimitive(raw))
            RemoteSettingEditor.Toggle -> Parsed.Value(JsonPrimitive(raw == "1" || raw.equals("true", ignoreCase = true)))
            is RemoteSettingEditor.Number -> parseNumber(d, editor, raw.trim())
            is RemoteSettingEditor.Choice -> {
                val names = (0 until d.elementsCount).map { d.getElementName(it) }
                if (raw in names) Parsed.Value(JsonPrimitive(raw)) else Parsed.Error(tr("没有这个选项：{0}", raw))
            }

            // 是不是此刻列出的选项在 setTyped 里查 (要现算选项)
            is RemoteSettingEditor.Options -> Parsed.Value(if (raw.isEmpty()) JsonNull else JsonPrimitive(raw))
        }
    }

    private fun parseNumber(d: SerialDescriptor, editor: RemoteSettingEditor.Number, raw: String): Parsed {
        val integral = d.kind != PrimitiveKind.FLOAT && d.kind != PrimitiveKind.DOUBLE
        val number: kotlin.Number = (if (integral) raw.toLongOrNull() else raw.toDoubleOrNull())
            ?: return Parsed.Error(tr("不是有效的数字：{0}", raw))
        val v = number.toDouble()
        if ((editor.min != null && v < editor.min) || (editor.max != null && v > editor.max)) {
            return Parsed.Error(tr("要在 {0} 到 {1} 之间", editor.min ?: "", editor.max ?: ""))
        }
        return Parsed.Value(JsonPrimitive(number))
    }

    /** 每行一项 ([splitCommas] 时逗号也算), 去掉首尾空白与空项, 重复的只留第一个. */
    fun splitLines(raw: String, splitCommas: Boolean): List<String> {
        val separators = if (splitCommas) charArrayOf('\n', ',', '，') else charArrayOf('\n')
        return raw.split(*separators).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    private fun result(ok: Boolean, message: String): JsonObject = buildJsonObject {
        put("ok", ok)
        put("message", message)
    }
}
