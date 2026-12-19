/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import me.him188.ani.app.data.persistent.JsonUserDataFile
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * 整台电视的订阅 (产品设计规则 13): 订阅着的作品 (从订上那一刻起整台一份, 所有用户档看到的一样) 与跟着它们的. 只属于一个用户档的
 * (收藏联动看到的、收藏通知、留着的新剧集通知) 在 [SubscriptionProfileState].
 *
 * @property subjects 订阅着的作品 → 记着的 ([Subscription]: R1、R2、R5、R5a、R6、R7)
 * @property selections 订阅着的每一部 → 版本那一份 ([SubjectSelection]: R3、R4、R9)
 * @property settings 订阅的设置 ([SubscriptionSettings])
 * @property bindings 收藏联动的两张清单
 * @property newWorks 开着的新作通知 (一个系列一份, 按开的先后; 见 [NewWorksWatch])
 * @property ended 在整机上取消了的订阅 ([Ended]: 什么时候、那时用的那一路)
 * @property imports 要订而还没办完的 (导入、批量订阅排着的队, [PendingImport]; 见 [SubscriptionImports])
 */
@Serializable
data class SubscriptionStoreState(
    val subjects: Map<Int, Subscription> = emptyMap(),
    val selections: Map<Int, SubjectSelection> = emptyMap(),
    val settings: SubscriptionSettings = SubscriptionSettings(),
    val bindings: SubscriptionBindings = SubscriptionBindings(),
    val newWorks: List<NewWorksWatch> = emptyList(),
    /** 你关掉的系列的新作通知 (见 [NewWorksOff]); 不在这里也没开着的系列算没定过 */
    val newWorksOff: List<NewWorksOff> = emptyList(),
    val ended: Map<Int, Ended> = emptyMap(),
    val imports: List<PendingImport> = emptyList(),
    /**
     * E15 换电视导出时才带上: 旧电视导出那一刻还在的、这一次订阅自己下好的那几集 (作品 → 分集). 新电视上只把它们记「要」重下; 没带 (null) 的一集都不重下.
     * 平时存的为 null
     */
    val exportedOwnFinished: Map<Int, Set<Int>>? = null,
)

/**
 * 一次写变了的: 哪几部 [subjects] (订上、取消、版本、下载计划、结论……; 只改了设置、清单、新作通知的为空), 谁写的 [origin].
 * 只当叫醒: 收的人照最新的记录重算, 不照它的内容办.
 */
data class SubscriptionRecordChange(val subjects: Set<Int>, val origin: SubscriptionOrigin)

/**
 * 订阅记录存在的一份文件: 读 (没有为 null; 读出 IO 错也为 null, 那时 [readFailed]), 写 (写不进为 false). 实际都是 main 的 [JsonUserDataFile]
 * ([recordFileOf]: 读不懂的改名留着, 读出 IO 错的读成以前不写). 隔这一层是为了单测用内存里的: Windows 上 [JsonUserDataFile] 写完 .tmp 再替换偶尔 AccessDenied、被吞掉
 * (见它的 write), 订阅的单测一条里连着写很多次, 用真文件时不稳.
 */
internal interface RecordFile<T> {
    suspend fun read(): T?
    suspend fun write(value: T): Boolean

    /** 上一次 [read] 读出了 IO 错 (返回的 null 不是「没有文件」, 文件原样留着) */
    val readFailed: Boolean
}

/** 存在 [file] 里 */
internal fun <T> recordFileOf(file: JsonUserDataFile<T>): RecordFile<T> = object : RecordFile<T> {
    override suspend fun read(): T? = file.read()
    override suspend fun write(value: T): Boolean = file.write(value)
    override val readFailed: Boolean get() = file.readFailed
}

/**
 * 订阅记录的存与改. 两份文件 ([RecordFile]) —— 整机的 [SubscriptionStoreState] ([DEVICE_FILE_NAME], 数据目录顶层) 与当前用户档的 [SubscriptionProfileState]
 * ([SubscriptionProfileState.FILE_NAME] 加用户后缀) —— 在一把锁里读写.
 *
 * 一次写 ([write]): 锁里读两份 → 照给的纯决定改 → [SubscriptionsState.normalized] → 没变就不写、不发; 变了先写整机的再写这个档的
 * (整机的写不进时这一次什么都不改), 锁外发一条变更 ([changes]). 写开始以后连着做完 (调用的界面中途关了也不停在一半).
 * 读出 IO 错时 ([readFailed]) 给的两层是空的、不写, 隔一会儿再读.
 */
class SubscriptionRecordStore internal constructor(
    private val deviceFile: RecordFile<SubscriptionStoreState>,
    private val profileFile: RecordFile<SubscriptionProfileState>,
    private val clock: () -> Long,
) {
    private val lock = Mutex()
    private val loaded = MutableStateFlow<SubscriptionsState?>(null)
    private val changeFlow = MutableSharedFlow<SubscriptionRecordChange>(
        extraBufferCapacity = CHANGE_BUFFER,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** 两层, 第一次收集时读文件, 之后每次改动发一次 */
    val flow: Flow<SubscriptionsState> = flow {
        state()
        emitAll(loaded.filterNotNull())
    }

    /** 每次写变了发一条 (锁外; 缓冲满了丢旧的) */
    val changes: Flow<SubscriptionRecordChange> = changeFlow.asSharedFlow()

    /** 上一次读文件读出 IO 错的时刻 (两份里有一份; 见 [readFailed]); 读成了为 null. 只在锁里改 */
    @Volatile
    private var failedAt: Long? = null

    /**
     * 上一次读文件读出了 IO 错 (两份里有一份; 文件原样留着): 这时给的两层当没有, 不是真的没有 —— 读的人不照它做会删东西的事 (撤回下载请求等),
     * 也不写 ([write] 什么都不改). 隔 [REREAD_AFTER] 以后 [state] 再读一次, 读成了照常.
     */
    val readFailed: Boolean get() = failedAt != null

    /** 此刻的两层 (还没读时读一次; 上一次读出 IO 错、隔了 [REREAD_AFTER] 的再读一次) */
    suspend fun state(): SubscriptionsState = loaded.value?.takeUnless { rereadDue() } ?: lock.withLock { load() }

    /** 已经读进来的 (不读文件、不等); 还没读过为 null */
    fun peek(): SubscriptionsState? = loaded.value

    /** 反馈的日志里附上的订阅记录: 此刻整机的与当前用户档的两份, 照存进文件的样子各写一行 JSON */
    suspend fun feedbackText(): String {
        val state = state()
        return "# device\n" + FEEDBACK_JSON.encodeToString(SubscriptionStoreState.serializer(), state.device) +
            "\n# profile\n" + FEEDBACK_JSON.encodeToString(SubscriptionProfileState.serializer(), state.profile)
    }

    private fun rereadDue(): Boolean = failedAt?.let { clock() - it >= REREAD_AFTER.inWholeMilliseconds } == true

    /**
     * 一次写的结果: 写之前的 [before] 与之后的 [after] (写不进的那一份照旧); [written] = 都写进去了 (没变的也算);
     * [deviceWritten] = 整机那一份写进去了 (没变的也算; 订阅着的作品、版本、下载计划、设置都在这一份里)
     */
    class Written(val before: SubscriptionsState, val after: SubscriptionsState, val written: Boolean, val deviceWritten: Boolean = written)

    /** 照 [decide] (锁内读到的两层与此刻 → 改完的) 写一次, 记成 [origin] 写的 */
    suspend fun write(origin: SubscriptionOrigin, decide: (SubscriptionsState, now: Long) -> SubscriptionsState): Written {
        val result = withContext(NonCancellable) { lock.withLock { writeLocked(decide) } }
        if (result.after != result.before) changeFlow.tryEmit(SubscriptionRecordChange(changedSubjects(result.before, result.after), origin))
        return result
    }

    private suspend fun writeLocked(decide: (SubscriptionsState, now: Long) -> SubscriptionsState): Written {
        val before = load()
        if (failedAt != null) {
            // 没读出来: 照空的改了写回去就是拿空的盖掉原来的
            logger.warn { "Subscriptions: the records did not read, nothing written" }
            return Written(before, before, written = false)
        }
        val next = decide(before, clock()).normalized()
        if (next == before) return Written(before, before, true)
        if (next.device != before.device && !deviceFile.write(next.device)) {
            logger.warn { "Subscriptions: writing the subscriptions failed, nothing changed" }
            return Written(before, before, false)
        }
        val profileWritten = next.profile == before.profile || profileFile.write(next.profile)
        if (!profileWritten) logger.warn { "Subscriptions: writing the records of the profile failed" }
        val after = if (profileWritten) next else next.copy(profile = before.profile)
        loaded.value = after
        return Written(before, after, profileWritten, deviceWritten = true)
    }

    private suspend fun load(): SubscriptionsState {
        loaded.value?.takeUnless { rereadDue() }?.let { return it }
        val device = deviceFile.read()
        val profile = profileFile.read()
        val failed = deviceFile.readFailed || profileFile.readFailed
        if (failed) logger.warn { "Subscriptions: reading the records failed, reading again in $REREAD_AFTER" }
        else if (failedAt != null) logger.info { "Subscriptions: the records read again" }
        failedAt = if (failed) clock() else null
        val state = SubscriptionsState(device = device ?: SubscriptionStoreState(), profile = profile ?: SubscriptionProfileState())
        loaded.value = state
        return state
    }

    /** 两层之间变了的作品: 订阅着的样子、版本那一份变了 */
    private fun changedSubjects(before: SubscriptionsState, after: SubscriptionsState): Set<Int> =
        (before.subjects.keys + after.subjects.keys).filterTo(HashSet()) {
            before.subjects[it] != after.subjects[it] || before.device.selections[it] != after.device.selections[it]
        }

    companion object {
        const val DEVICE_FILE_NAME = "subscription_store.json"

        /** [feedbackText] 用: 默认值也写出来, 看记录时不用对着代码猜 */
        private val FEEDBACK_JSON = Json { encodeDefaults = true }

        /** 变更缓冲几条: 收的人只当叫醒, 满了丢旧的 */
        private const val CHANGE_BUFFER = 64

        /** 读出 IO 错以后隔多久再读 */
        val REREAD_AFTER: Duration = 1.minutes
        private val logger = logger<SubscriptionRecordStore>()
    }
}
