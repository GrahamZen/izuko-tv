/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds

/** 说明里的一段 (同电视上通知弹窗右栏的一段, 见 ui-tv 的 TvNoticeParagraph); [tone] 是电视给的颜色名, null = 普通字 */
data class TvRemoteNoticeParagraph(
    val text: String,
    val title: String? = null,
    val bullet: Boolean = false,
    val tone: String? = null,
)

/** 一个操作 (同电视上的一颗按钮): [label] 是按钮上的字, [how] 是在这台设备上怎么做, null = 只能在电视上做 */
data class TvRemoteNoticeAction(val label: String, val how: How?) {
    /** 同 ui-tv 的 TvNoticePairedAction */
    sealed interface How {
        /** 播这一集 (开着「播放到电视」时播在电视上) */
        data class Play(val subjectId: Int, val episodeId: Int) : How

        /** 打开这部作品的详情页 */
        data class Details(val subjectId: Int) : How

        /** 看这一集的介绍卡 */
        data class EpisodeIntro(val subjectId: Int, val episodeId: Int) : How

        /** 电视当场做完 ([TvRemoteNotices.runOnTv]) */
        data object RunOnTv : How
    }
}

/** 说明里的外部链接 */
data class TvRemoteNoticeLink(val text: String, val url: String)

/** 「新剧集更新了」那一条里, 这部作品 [subjectId] 没看的几集 [episodeIds] (集号 [sorts], 照集的先后) 电视上都下好了 */
data class TvReadyEpisodes(val subjectId: Int, val episodeIds: List<Int>, val sorts: List<String>)

/**
 * 电视上的一条通知 (`api/notices` 里的一项, 见 ui-tv 的 RemoteNotices).
 *
 * @property kind 种类 id, 同电视上的 TvNoticeKind.id
 * @property category 类别的名字 (TvNoticeCategory), 图标照它画
 * @property atMillis 电视记的时间
 * @property seen 看过 (列出来过); [read] 读过 (内容显示出来过), 同电视上的两步
 * @property bubbles 电视上这一条弹不弹横幅; 手机上的横幅跟着它
 * @property coverSubjectId 说的是哪一部作品 (说的不是哪一部的没有), [covers] 是它的封面的几个地址, 都是同一张
 * @property body 说明; 只有标题与摘要的为空
 * @property consoleHref 控制台里能处理它的那一页 (不带 `#`, 如 `settings/maintain`)
 * @property actions 电视上这一条的操作 (先后同电视)
 * @property ready 新剧集那一条: 这几集电视上都下好了, 点了就能在电视上播; 没下好的、别的种类为 null
 */
data class TvRemoteNotice(
    val key: String,
    val kind: String,
    val title: String,
    val atMillis: Long,
    val category: String? = null,
    val summary: String? = null,
    val seen: Boolean = false,
    val read: Boolean = false,
    val pending: Boolean = false,
    val bubbles: Boolean = true,
    val coverSubjectId: Int? = null,
    val covers: List<String> = emptyList(),
    val blurCover: Boolean = false,
    val subject: String? = null,
    val body: List<TvRemoteNoticeParagraph> = emptyList(),
    val link: TvRemoteNoticeLink? = null,
    val consoleHref: String? = null,
    val actions: List<TvRemoteNoticeAction> = emptyList(),
    val ready: TvReadyEpisodes? = null,
) {
    /** 只有电视知道的事 (电视上的下载、挑版本、电视自己的更新…): 手机上记数字、弹横幅的只有这些, 手机自己也会通知的 ([ON_PHONE_TOO]) 只列出来 */
    val tvOnly: Boolean get() = kind !in ON_PHONE_TOO

    /** 应用开着时新来了弹不弹横幅: 只有电视知道的事, 与电视下好了的新剧集 (手机自己只知道播出了) */
    val popsUpHere: Boolean get() = bubbles && (tvOnly || ready != null)

    /** 没有说明、控制台里有它的一页 (电视上提交的反馈有了回复): 点了直接去那一页 ([consoleHref]), 不先翻到说明 */
    val opensConsole: Boolean get() = body.isEmpty() && consoleHref != null

    /** 键与时间: 同一条时间变晚了算新的一条 (同电视上的 tvNoticeBubbleKey) */
    val version: String get() = "$key@$atMillis"

    companion object {
        /** 手机自己也会发的种类: 订阅与收藏两边同步着, 服务状态与公告两边各查各的. 反馈不在内: 哪台设备上提交的只有那台收得到回复 */
        private val ON_PHONE_TOO = setOf(
            "subscription.newEpisode",
            "subscription.newWorks",
            "subscription.collection",
            "bangumi.outage",
            "bangumi.recovered",
            "release.notice",
        )

        /** 读 `api/notices` 的回包; [resolve] 把里面的相对地址 (电视转发的封面) 放到这台电视下 */
        internal fun parseList(json: JsonObject, resolve: (String) -> String): List<TvRemoteNotice> =
            (json["items"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { item -> parse(item, resolve) } }

        private fun parse(json: JsonObject, resolve: (String) -> String): TvRemoteNotice? {
            val key = json.text("key") ?: return null
            return TvRemoteNotice(
                key = key,
                kind = json.text("kind") ?: return null,
                title = json.text("text") ?: return null,
                atMillis = (json["at"] as? JsonPrimitive)?.longOrNull ?: 0L,
                category = json.text("cat"),
                summary = json.text("sub"),
                seen = json.flag("seen") == true,
                read = json.flag("fresh") != true,
                pending = json.flag("pending") == true,
                bubbles = json.flag("bubble") != false,
                coverSubjectId = (json["sid"] as? JsonPrimitive)?.intOrNull,
                covers = (json["cover"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.map(resolve),
                blurCover = json.flag("blur") == true,
                subject = json.text("subject"),
                body = (json["body"] as? JsonArray).orEmpty().mapNotNull { block ->
                    val paragraph = block as? JsonObject ?: return@mapNotNull null
                    TvRemoteNoticeParagraph(
                        text = paragraph.text("t") ?: return@mapNotNull null,
                        title = paragraph.text("h"),
                        bullet = paragraph.flag("b") == true,
                        tone = paragraph.text("c"),
                    )
                },
                link = (json["link"] as? JsonObject)?.let { link ->
                    val url = link.text("u") ?: return@let null
                    TvRemoteNoticeLink(link.text("t") ?: url, url)
                },
                consoleHref = json.text("href")?.removePrefix("#")?.ifBlank { null },
                actions = (json["acts"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::parseAction) },
                ready = (json["ready"] as? JsonObject)?.let(::parseReady),
            )
        }

        private fun parseReady(json: JsonObject): TvReadyEpisodes? {
            val episodes = (json["eps"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.intOrNull }.ifEmpty { return null }
            return TvReadyEpisodes(
                subjectId = (json["sid"] as? JsonPrimitive)?.intOrNull ?: return null,
                episodeIds = episodes,
                sorts = (json["sorts"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
            )
        }

        private fun parseAction(json: JsonObject): TvRemoteNoticeAction? {
            fun int(key: String) = (json[key] as? JsonPrimitive)?.intOrNull
            val subjectId = int("sid")
            val episodeId = int("ep")
            val how = when (json.text("do")) {
                "play" -> if (subjectId != null && episodeId != null) TvRemoteNoticeAction.How.Play(subjectId, episodeId) else null
                "intro" -> if (subjectId != null && episodeId != null) TvRemoteNoticeAction.How.EpisodeIntro(subjectId, episodeId) else null
                "details" -> subjectId?.let(TvRemoteNoticeAction.How::Details)
                "run" -> TvRemoteNoticeAction.How.RunOnTv
                else -> null
            }
            return TvRemoteNoticeAction(json.text("l") ?: return null, how)
        }

        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.ifBlank { null }
        private fun JsonObject.flag(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    }
}

/** 读到的一份列表, 是电视上用户 [user] 的 (同 [TvAppState.user]) */
internal class TvRemoteNoticeList(val user: String?, val items: List<TvRemoteNotice>)

/** 电视通知的几个请求 (测试里换成假的); [root] 是控制台地址 */
internal interface TvRemoteNoticesApi {
    /** 读不到时 null */
    suspend fun list(root: String): TvRemoteNoticeList?

    /** 告诉电视这几条在手机上看过了 ([read] = 说明也看了) */
    suspend fun mark(root: String, keys: Collection<String>, read: Boolean)

    suspend fun open(root: String, key: String): TvRemoteResult

    /** 让电视当场做这一条的操作 [label] */
    suspend fun act(root: String, key: String, label: String): TvRemoteResult
}

private class ConsoleNoticesApi(private val console: (root: String) -> TvRemoteConsole) : TvRemoteNoticesApi {
    override suspend fun list(root: String): TvRemoteNoticeList? {
        val console = console(root)
        val json = console.getJson("$PATH_NOTICES?all=1") ?: return null
        return TvRemoteNoticeList((json["user"] as? JsonPrimitive)?.contentOrNull, TvRemoteNotice.parseList(json, console::resolve))
    }

    override suspend fun mark(root: String, keys: Collection<String>, read: Boolean) {
        // 不带 only 时电视把它们都记成读过
        val only = if (read) emptyArray() else arrayOf("only" to "seen")
        console(root).post(PATH_NOTICES_SEEN, *keys.map { "key" to it }.toTypedArray(), *only)
    }

    override suspend fun open(root: String, key: String): TvRemoteResult = console(root).post(PATH_NOTICES_OPEN, "key" to key)

    override suspend fun act(root: String, key: String, label: String): TvRemoteResult =
        console(root).post(PATH_NOTICES_ACT, "key" to key, "action" to label)

    private companion object {
        /** 同 ui-tv 的 RemoteNotices */
        const val PATH_NOTICES = "api/notices"
        const val PATH_NOTICES_SEEN = "api/notices/seen"
        const val PATH_NOTICES_OPEN = "api/notices/open"
        const val PATH_NOTICES_ACT = "api/notices/act"
    }
}

/**
 * 连着的那台电视上的通知 (docs/contributing/code/notices.md「配对的手机与平板」): 手机读电视状态 ([TvRemoteLink.appState], 有界面在看时每 3 秒一次) 时
 * 看它带的标记 ([TvAppState.noticesMarker]), 变了才取整份列表. 应用在后台、没有界面在看时由 ui-tv 的 TvReadyNotices 隔一会儿读一遍 ([refresh]).
 *
 * 手机上不存: 列表与看没看过都是电视那边的, 这里只照着此刻连着的这一台. 换了电视、电视上换了用户、断开时清空重来, 几台电视的不会混在一起.
 *
 * 看过、读过的当场在这里算上 (不等电视), 同时告诉电视: 电视不再为它们弹横幅.
 *
 * 电视上是不是同一个人要问过才知道 (同步那边问, 刚连上、刚换到一台时要一小会儿): 问清以前不记数字、不弹横幅, 看过的先记着, 是同一个人再告诉电视.
 */
class TvRemoteNotices internal constructor(
    root: Flow<String?>,
    polled: Flow<TvAppState>,
    /** 电视上此刻是不是别的用户, null = 还没问清 ([TvRemoteSync.otherUser]) */
    otherUser: Flow<Boolean?>,
    private val api: TvRemoteNoticesApi,
    private val scope: CoroutineScope,
    /** 还没问清 [otherUser] 而现在就要知道: 请同步那边别等重试的间隔 ([TvRemoteSync.retryIfUnreachable]) */
    private val askUser: () -> Unit = {},
) {
    constructor(link: TvRemoteLink, sync: TvRemoteSync, scope: CoroutineScope) : this(
        root = link.target.map { it?.root },
        polled = link.polledAppStates,
        otherUser = sync.otherUser,
        api = ConsoleNoticesApi(link::console),
        scope = scope,
        askUser = sync::retryIfUnreachable,
    )

    private val listed = MutableStateFlow<List<TvRemoteNotice>?>(null)

    /** 在这台手机上看过、读过的 ([TvRemoteNotice.version]): 电视还没记上时照样算 */
    private val seenHere = MutableStateFlow<Set<String>>(emptySet())
    private val readHere = MutableStateFlow<Set<String>>(emptySet())

    /** 连着以后新来的、还没在手机上弹过的 */
    private val fresh = MutableStateFlow<List<String>>(emptyList())

    private val currentRoot = MutableStateFlow<String?>(null)

    /** 电视上此刻是哪个用户, 照最近一次读到的 */
    @Volatile
    private var user: String? = null

    /** 电视上此刻是别的用户: 那是别人的通知, 照样列, 但不记数字、不弹横幅, 也不替那个人标看过. null = 还没问清 */
    private val othersNotices = otherUser.stateIn(scope, SharingStarted.Eagerly, null)

    /** 电视上列着的通知: 还没处理的在前, 再按时间新的在前; null = 没连电视或还没读到 */
    val items: StateFlow<List<TvRemoteNotice>?> = combine(listed, seenHere, readHere, othersNotices) { list, seen, read, other ->
        list?.map { notice ->
            // 别人的通知: 只照电视记的
            val readNow = notice.read || (other != true && notice.version in read)
            notice.copy(read = readNow, seen = notice.seen || readNow || (other != true && notice.version in seen))
        }?.sortedWith(compareBy<TvRemoteNotice> { !it.pending }.thenByDescending { it.atMillis })
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** 电视上下好了、还没看的新剧集 ([TvRemoteNotice.ready]); null = 没读到, 或还没问清、不是同一个人的 */
    val ready: StateFlow<List<TvRemoteNotice>?> = combine(items, othersNotices) { list, other ->
        if (other != false) null else list?.filter { it.ready != null }
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, null)

    /** 「电视」按钮上的数字: 只有电视知道的 ([TvRemoteNotice.tvOnly]) 里没看过的有几条 */
    val unseenCount: StateFlow<Int> = combine(items, othersNotices) { list, other ->
        if (other != false) 0 else list.orEmpty().count { it.tvOnly && !it.seen }
    }.stateIn(scope, SharingStarted.Eagerly, 0)

    /** 要弹横幅的那几条: 开着手机时电视上新来的、手机自己不会说的 ([TvRemoteNotice.popsUpHere]), 还没看过. 弹过 ([dismissArrivals]) 或看过了就没了 */
    val arrivals: StateFlow<List<TvRemoteNotice>> = combine(items, fresh, othersNotices) { list, fresh, other ->
        if (other != false) emptyList() else list.orEmpty().filter { it.version in fresh && !it.seen }
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        scope.launch {
            root.distinctUntilChanged().collectLatest { root ->
                currentRoot.value = root
                user = null
                clear()
                if (root != null) follow(root, polled)
            }
        }
    }

    private fun clear() {
        listed.value = null
        fresh.value = emptyList()
        seenHere.value = emptySet()
        readHere.value = emptySet()
    }

    private suspend fun follow(root: String, polled: Flow<TvAppState>) {
        var marker: String? = null
        // 第一次读到的只记下: 打开应用时不为已有的弹横幅 (同网页控制台)
        var known: Set<String>? = null
        polled.collect { state ->
            if (state.user != user) {
                user = state.user
                marker = null
                known = null
                clear()
            }
            if (state.noticesMarker == null || state.noticesMarker == marker) return@collect
            val list = api.list(root)?.items ?: return@collect
            marker = state.noticesMarker
            listed.value = list
            val candidates = list.filter { it.popsUpHere }.map { it.version }
            known?.let { before -> fresh.update { it + candidates.filter { version -> version !in before } } }
            known = known.orEmpty() + candidates
        }
    }

    /**
     * 当场读一遍 (应用在后台、没有界面在轮询时用), 回电视上下好了的新剧集 (同 [ready]).
     * 没连电视、连不上、还没问清电视上是不是同一个人、不是同一个人时为 null, 什么都不动.
     */
    suspend fun refresh(): List<TvRemoteNotice>? {
        val root = withTimeoutOrNull(ROOT_TIMEOUT) { currentRoot.filterNotNull().first() } ?: return null
        if (othersNotices.value == null) askUser()
        if (withTimeoutOrNull(ASK_USER_TIMEOUT) { othersNotices.filterNotNull().first() } != false) return null
        val answer = api.list(root) ?: return null
        // 问清之后电视上换了用户: 是别人的
        val asked = user
        if (currentRoot.value != root || (asked != null && answer.user != asked)) return null
        user = answer.user
        listed.value = answer.items
        return answer.items.filter { it.ready != null }.map { if (it.version in seenHere.value) it.copy(seen = true) else it }
    }

    /** 列出来了 (打开了「电视」面板): 都算看过, 数字与横幅没了 */
    fun markSeen() {
        if (othersNotices.value == true) return
        val unseen = items.value.orEmpty().filter { !it.seen && it.version !in seenHere.value }
        if (unseen.isEmpty()) return
        seenHere.update { seen -> seen + unseen.map { it.version } }
        tell(unseen.map { it.key }, read = false)
    }

    /** 看了这一条的说明 */
    fun markRead(key: String) {
        if (othersNotices.value == true) return
        val notice = items.value.orEmpty().firstOrNull { it.key == key && !it.read && it.version !in readHere.value } ?: return
        readHere.update { it + notice.version }
        tell(listOf(key), read = true)
    }

    private fun tell(keys: List<String>, read: Boolean) {
        val root = currentRoot.value ?: return
        scope.launch {
            // 还没问清电视上是不是同一个人时等着; 等的时候换到了别的电视就算了
            val mine = combine(othersNotices, currentRoot) { other, now -> if (now != root) false else other?.not() }.filterNotNull().first()
            if (mine) api.mark(root, keys, read)
        }
    }

    /** 横幅弹过了 (点了、划走了、自己收起了) */
    fun dismissArrivals() {
        fresh.value = emptyList()
    }

    /** 在电视上打开通知弹窗、停在这一条; 没连电视时 null */
    suspend fun openOnTv(key: String): TvRemoteResult? = currentRoot.value?.let { api.open(it, key) }

    /** 让电视当场做这一条的操作 [action] ([TvRemoteNoticeAction.How.RunOnTv]), 回电视弹的那句提示 (没有时空); 没连电视时 null */
    suspend fun runOnTv(key: String, action: TvRemoteNoticeAction): TvRemoteResult? = currentRoot.value?.let { api.act(it, key, action.label) }

    private companion object {
        /** 刚起来的进程里, 连着哪台电视是从文件里读的 */
        val ROOT_TIMEOUT = 5.seconds

        /** 同步那边问一次电视上是不是同一个人 */
        val ASK_USER_TIMEOUT = 10.seconds
    }
}
