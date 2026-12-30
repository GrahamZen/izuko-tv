/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import me.him188.ani.app.data.persistent.JsonFileCache
import me.him188.ani.app.data.persistent.JsonUserDataFile
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.tvremote.TvSyncIdentity
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** 账本里的一条: 上次看到的内容的印记 ([TvSyncPart.printOf])、什么时候改成那样的 (同 [TvSyncEntry.at])、是不是删掉了 */
@Serializable
internal data class TvSyncStamp(val print: String = "", val at: Long = 0, val gone: Boolean = false)

/** 一本账存在哪: 账本, 与换账号时收起来的别的账号的内容 */
class TvSyncItemsFiles(val ledger: SystemPath, val shelf: SystemPath)

/**
 * @property owner 这本账里的内容归谁; null = 没同步过
 * @property account 那个账号的说明 (只在每人一份的那本里); null = 还没开启过
 * @property chosen 这台设备上勾着哪几项 ([TvSyncItem.code]; 只在每人一份的那本里); null = 还没选过
 * @property foreign 这几项此刻的内容是上一个账号留下的 (换过账号): 碰上这个账号的别的设备时整项换掉
 * @property items 各项的账本
 */
@Serializable
internal data class TvSyncItemsLedger(
    val owner: TvSyncOwner? = null,
    val account: TvSyncAccount? = null,
    val chosen: List<String>? = null,
    val foreign: Set<String> = emptySet(),
    val items: Map<String, Map<String, TvSyncStamp>> = emptyMap(),
)

/** 换到别的账号时收起来的上一个账号的内容 */
@Serializable
internal data class TvSyncShelved(val account: TvSyncAccount? = null, val chosen: List<String>? = null, val contents: TvSyncContents = emptyMap())

/**
 * 观看数据以外的同步内容 (docs/contributing/code/tv-sync.md), 手机与电视两边都用它: 从各项 ([TvSyncPart]) 读出每一条, 与账本比出哪几条在这台上改过、
 * 什么时候改的 ([export]), 照合并结果写 ([apply])。
 *
 * 内容跟着账号走 ([account]), 同步哪几项每台设备各选各的 ([chosen])。多数内容这台设备上的每个用户各有一份, 账本 ([own]) 也是;
 * 几个用户共用的几项 ([TvSyncItem.shared]) 另记一本 ([device]), 只归最先开启同步的那个用户。读写之前先 [claim]。
 * 一项第一次被读时把那一刻的内容记成底子, 从那时起跟着它变 (应用没开时改的, 下次启动比出来); 没同步过的项什么都不做。
 */
class TvSyncItems(
    ownFiles: TvSyncItemsFiles,
    deviceFiles: TvSyncItemsFiles,
    createParts: () -> List<TvSyncPart>,
    private val scope: CoroutineScope,
    /** 这台设备上有哪几个用户档 */
    private val profiles: () -> Set<Int> = { UserProfiles.registry.state.value.profiles.mapTo(HashSet()) { it.id } },
    private val clock: () -> Long = { currentTimeMillis() },
    /** 这台设备还没选过时, 订阅同步不同步 (见 [choice]) */
    private val subscriptionsByDefault: suspend () -> Boolean = { true },
    /** 这台设备照账号里已有的勾选加入了同步 (见 [choice]), 设置因此变了: 告诉用户 */
    private val onJoined: () -> Unit = {},
    /** 启动后过这么久才开始跟 (要读一遍各处的设置, 不跟启动抢) */
    startDelay: Duration = 10.seconds,
) {
    private val logger = logger<TvSyncItems>()
    private val own = Book(ownFiles)
    private val device = Book(deviceFiles)
    private val parts: Map<String, TvSyncPart> by lazy { createParts().associateBy { it.item.code } }
    private val lock = Mutex()
    private val following = HashSet<String>()

    private val _changedAt = MutableStateFlow(0L)

    /** 同步过的内容最后一次变的时刻 (这台的钟, 自己改的、同步写进来的都算); 启动后没变过是 0。电视在 `api/notice` 里给手机 */
    val changedAt: StateFlow<Long> = _changedAt.asStateFlow()

    private val _account = MutableStateFlow<TvSyncAccount?>(null)

    /** 这个账号的说明; null = 还没开启过 (或还没读出来, 见 [claim]) */
    val account: StateFlow<TvSyncAccount?> = _account.asStateFlow()

    private val _chosen = MutableStateFlow<Set<TvSyncItem>?>(null)

    /** 这台设备上勾着哪几项; null = 还没选过 (或还没读出来) */
    val chosen: StateFlow<Set<TvSyncItem>?> = _chosen.asStateFlow()

    private val _answeredAt = MutableStateFlow<Long?>(null)

    /** 最近一次有别的设备连过来同步成了的时刻 (见 TvSyncResponder); 应用打开以后还没有为 null */
    val answeredAt: StateFlow<Long?> = _answeredAt.asStateFlow()

    fun markAnswered(atMillis: Long) {
        _answeredAt.value = atMillis
    }

    /** 照账号里已有的勾选加入了, 还没有内容因此变过 */
    private var joining = false

    private val _changedHere = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** 同步过的内容在这台上改了 (同步写进来的不算) */
    val changedHere: SharedFlow<Unit> = _changedHere.asSharedFlow()

    init {
        scope.launch {
            // 勾选先读出来: 界面要用
            lock.withLock { own.ledger() }
            delay(startDelay)
            lock.withLock { listOf(own, device).flatMap { it.ledger().items.keys }.forEach(::follow) }
        }
    }

    fun partOf(item: TvSyncItem): TvSyncPart? = parts[item.code]

    /** [item] 此刻的全部内容 ([TvSyncPart.readWhole]), 不看账本: 设置备份用 */
    suspend fun readDirectly(item: TvSyncItem): Map<String, TvSyncLocal> = lock.withLock { parts[item.code]?.readWhole().orEmpty() }

    /** 写 [item] 里的 [entries], 不经合并: 导入设置备份用. 账本之后比出来, 当成在这台上改的, 会同步到别的设备 */
    suspend fun writeDirectly(item: TvSyncItem, entries: Map<String, TvSyncEntry>) = lock.withLock {
        withContext(NonCancellable) { parts[item.code]?.write(entries) }
    }

    /**
     * 这台设备此刻的用户是 [identity]。返回哪几项归这台设备上的另一个用户, 不能同步 (只会是几个用户共用的, 见 [TvSyncItem.shared]);
     * null = 这次没弄成 (上一个账号的内容没存下来), 都先不同步。
     * 同一个用户档换了 Bangumi 账号时, 把上一个账号的内容收起来 (登录回去时放回来), 不带进新账号。
     *
     * @param begin 要同步了, 还没有主人就归他; false = 只是登录了, 没同步过的不管
     */
    suspend fun claim(identity: TvSyncIdentity, begin: Boolean = true): Set<TvSyncItem>? = lock.withLock {
        when (claimLocked(own, identity.owner, begin)) {
            TvSyncClaim.FAILED -> null
            // 每人一份的那本跟着用户档, 不会是别人的
            TvSyncClaim.MINE, TvSyncClaim.OTHERS -> when (claimLocked(device, identity.owner, begin)) {
                TvSyncClaim.FAILED -> null
                TvSyncClaim.MINE -> emptySet()
                TvSyncClaim.OTHERS -> TvSyncItem.entries.filterTo(LinkedHashSet()) { it.shared }
            }
        }
    }

    private suspend fun claimLocked(book: Book, owner: TvSyncOwner, begin: Boolean): TvSyncClaim {
        val ledger = book.ledger()
        val before = ledger.owner
        when {
            before == null -> if (begin) book.save(ledger.copy(owner = owner))
            before.key == owner.key -> {}
            // 那个用户已经删掉的, 内容留给现在的用户, 当成没同步过
            before.profileId != owner.profileId -> if (before.profileId in profiles()) return TvSyncClaim.OTHERS else book.save(TvSyncItemsLedger(owner))
            before.bangumi && owner.bangumi ->
                return if (withContext(NonCancellable) { switchLocked(book, ledger, before, owner) }) TvSyncClaim.MINE else TvSyncClaim.FAILED
            // 本地用户改了名字、改成了 Bangumi 用户: 还是那个人
            else -> book.save(ledger.copy(owner = owner))
        }
        return TvSyncClaim.MINE
    }

    private suspend fun switchLocked(book: Book, ledger: TvSyncItemsLedger, before: TvSyncOwner, owner: TvSyncOwner): Boolean {
        val shelf = book.shelf
        val shelved = shelf.read().orEmpty()
        val contents = ledger.items.keys.mapNotNull { parts[it] }.associate { it.item.code to exportLocked(it) }
        // 没收成就先不动 (下次再来), 不然上一个账号的内容就没了
        if (shelf.readFailed || !shelf.write(shelved + (before.key to TvSyncShelved(ledger.account, ledger.chosen, contents)))) return false
        val returning = shelved[owner.key]
        book.save(TvSyncItemsLedger(owner, returning?.account, returning?.chosen, foreign = ledger.items.keys))
        logger.info { "TV sync: the account on this device changed, ${contents.keys} set aside${if (returning == null) "" else ", ${returning.contents.keys} put back"}" }
        if (returning != null) {
            for ((code, saved) in returning.contents) {
                val part = parts[code] ?: continue
                applyLocked(part, mergeTvSync(part, phone = exportLocked(part), tv = saved, foreign = TvSyncSide.PHONE, now = clock()).toPhone)
            }
            book.save(book.ledger().let { it.copy(foreign = it.foreign - returning.contents.keys) })
            shelf.write(shelf.read().orEmpty() - owner.key)
        }
        markChanged()
        return true
    }

    /** 这台设备改成同步 [items] 这几项; 别的设备上选过的不变, 之后加入的新设备照它勾上 ([TvSyncAccount.chosen]) */
    suspend fun choose(items: Set<TvSyncItem>) = lock.withLock {
        val ledger = own.ledger()
        val now = clock()
        val account = (ledger.account ?: TvSyncAccount(since = now, chosen = emptyList(), chosenAt = 0)).choosing(items, now)
        own.save(ledger.copy(account = account, chosen = account.chosen))
        joining = false
        markChanged()
    }

    /**
     * 这台设备同步哪几项, 还没选过时照账号 [account] 里已有的加入, 记成这台的勾选; 账号也没开启过时是观看数据, 不记。
     * 两种没选过的, 订阅都先看 [subscriptionsByDefault]。
     */
    suspend fun choice(account: TvSyncAccount? = this.account.value): Set<TvSyncItem> = lock.withLock {
        val ledger = own.ledger()
        ledger.chosen?.let { return@withLock TvSyncItem.ofCodes(it) }
        if (account == null) return@withLock startingWith(TvSyncItem.watching)
        val items = startingWith(account.items)
        own.save(ledger.copy(chosen = account.chosen.filter { code -> code != TvSyncItem.SUBSCRIPTIONS.code || TvSyncItem.SUBSCRIPTIONS in items }))
        joining = true
        logger.info { "TV sync: joined the account with ${items.map { it.code }}" }
        items
    }

    /** 打开勾选那一页时勾着哪几项: 选过的照选的, 没选过的照账号里已有的 (没有就是 [TvSyncItem.defaults]) */
    suspend fun choiceToStartWith(): Set<TvSyncItem> = lock.withLock {
        val ledger = own.ledger()
        ledger.chosen?.let(TvSyncItem::ofCodes) ?: startingWith(ledger.account?.items ?: TvSyncItem.defaults)
    }

    private suspend fun startingWith(items: Set<TvSyncItem>): Set<TvSyncItem> =
        if (TvSyncItem.SUBSCRIPTIONS in items && !subscriptionsByDefault()) items - TvSyncItem.SUBSCRIPTIONS else items

    /** 与另一台设备对过了 [codes] 这几项: 记下两边取齐的 [account] */
    suspend fun settle(account: TvSyncAccount, codes: Collection<String>) = lock.withLock {
        joining = false
        for (book in listOf(own, device)) {
            val ledger = book.ledger()
            val next = ledger.copy(
                account = if (book === own) joined(ledger.account, account) else null,
                foreign = ledger.foreign - codes.toSet(),
            )
            if (next == ledger) continue
            book.save(next)
            // 账号的说明变了也算变: 连着这台的别的设备要来取
            if (next.account != ledger.account) markChanged()
        }
    }

    /** 哪几项此刻的内容是上一个账号留下的 */
    suspend fun foreign(): Set<String> = lock.withLock { own.ledger().foreign + device.ledger().foreign }

    /** [codes] 这几项此刻的内容; 不认识的项没有 */
    suspend fun export(codes: Collection<String>): TvSyncContents = lock.withLock {
        codes.mapNotNull { parts[it] }.associate { it.item.code to exportLocked(it) }
    }

    private suspend fun exportLocked(part: TvSyncPart): Map<String, TvSyncEntry> {
        val current = part.read()
        val stamps = restampLocked(part, current)
        follow(part.item.code)
        return stamps.mapValues { (key, stamp) ->
            val local = current[key]
            if (local == null) {
                TvSyncEntry(at = stamp.at)
            } else {
                TvSyncEntry(local.value, stamp.at, untouched = local.isDefault && stamp.at <= TvSyncEntry.SETTLED, extra = local.extra)
            }
        }
    }

    /** 照合并结果写; 返回写了几条 (只记时刻的不算) */
    suspend fun apply(writes: Map<String, Map<String, TvSyncWrite>>): Int = lock.withLock {
        // 写了内容就要接着记账本: 停在中间的话, 写进来的会被当成在这台上改的
        withContext(NonCancellable) {
            writes.entries.sumOf { (code, entries) -> parts[code]?.let { applyLocked(it, entries) } ?: 0 }
        }.also { written ->
            if (written > 0 && joining) {
                joining = false
                onJoined()
            }
        }
    }

    private suspend fun applyLocked(part: TvSyncPart, writes: Map<String, TvSyncWrite>): Int {
        if (writes.isEmpty()) return 0
        val before = part.read()
        val stamps = restampLocked(part, before)
        val accepted = writes.filter { (key, write) -> (stamps[key]?.at ?: TvSyncEntry.NEVER_SYNCED) == write.seenAt }
        val changing = accepted.filter { (key, write) ->
            val mine = before[key]
            if (write.entry.gone) mine != null else mine == null || !part.same(key, mine.value, write.entry.value)
        }
        if (changing.isNotEmpty()) {
            try {
                part.write(changing.mapValues { it.value.entry })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn(e) { "TV sync: writing ${part.item.code} failed" }
            }
        }
        val after = if (changing.isEmpty()) before else part.read()
        val done = accepted.filterKeys { key ->
            key !in changing || (after[key]?.value?.let { part.printOf(key, it) } != before[key]?.value?.let { part.printOf(key, it) })
        }
        val next = stamps.toMutableMap()
        for ((key, local) in after) {
            // 没点名写却跟着变了的 (如删掉订阅时它的数据源) 是这次同步带来的, 不算在这台上改的: 只换印记
            next[key] = TvSyncStamp(part.printOf(key, local.value), done[key]?.entry?.at ?: stamps[key]?.at ?: TvSyncEntry.NEVER_SYNCED)
        }
        for (key in stamps.keys + done.filterValues { it.entry.gone }.keys - after.keys) {
            if (part.removalOf(key) == TvSyncRemoval.IGNORE || done[key]?.forget == true) next -= key
            else next[key] = TvSyncStamp(at = done[key]?.entry?.at ?: stamps.getValue(key).at, gone = true)
        }
        saveLocked(part, next)
        if (changing.isNotEmpty()) markChanged()
        val written = done.keys.count { it in changing }
        logger.info { "TV sync: ${part.item.code} took $written of ${changing.size} changes" }
        return written
    }

    /** 照 [current] 更新账本, 返回更新后的那一项; 有变了的就记下时刻 */
    private suspend fun restampLocked(part: TvSyncPart, current: Map<String, TvSyncLocal>): Map<String, TvSyncStamp> {
        val code = part.item.code
        val before = bookOf(part).ledger().items[code]
        val after = restamped(part, before, current, clock())
        if (after != before) saveLocked(part, after)
        if (before != null && after.any { (key, stamp) -> stamp.at != before[key]?.at }) markChanged()
        return after
    }

    private fun markChanged() {
        _changedAt.value = maxOf(clock(), _changedAt.value + 1)
    }

    /** 跟着这一项变 (第一下就是此刻的内容, 与账本比出没开时改的) */
    @OptIn(FlowPreview::class)
    private fun follow(code: String) {
        val part = parts[code] ?: return
        if (!following.add(code)) return
        scope.launch {
            part.changes.debounce(CHANGE_SETTLE).collect {
                try {
                    val changed = lock.withLock {
                        val before = _changedAt.value
                        restampLocked(part, part.read())
                        _changedAt.value != before
                    }
                    if (changed) _changedHere.tryEmit(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.warn(e) { "TV sync: reading $code failed" }
                }
            }
        }
    }

    private fun bookOf(part: TvSyncPart): Book = if (part.item.shared) device else own

    private suspend fun saveLocked(part: TvSyncPart, stamps: Map<String, TvSyncStamp>) {
        val book = bookOf(part)
        book.save(book.ledger().let { it.copy(items = it.items + (part.item.code to stamps)) })
    }

    /** 一本账; 读写都在 [lock] 里 */
    private inner class Book(files: TvSyncItemsFiles) {
        private val cache = JsonFileCache(files.ledger, TvSyncItemsLedger.serializer())
        val shelf = JsonUserDataFile(files.shelf, MapSerializer(String.serializer(), TvSyncShelved.serializer()))
        private var loaded: TvSyncItemsLedger? = null

        suspend fun ledger(): TvSyncItemsLedger = loaded ?: (cache.read() ?: TvSyncItemsLedger()).also(::show)

        suspend fun save(next: TvSyncItemsLedger) {
            show(next)
            cache.write(next)
        }

        private fun show(ledger: TvSyncItemsLedger) {
            loaded = ledger
            if (this === own) {
                _account.value = ledger.account
                _chosen.value = ledger.chosen?.let(TvSyncItem::ofCodes)
            }
        }
    }

    private enum class TvSyncClaim { MINE, OTHERS, FAILED }

    companion object {
        /** 每人一份的那本账 (文件名按用户另起) */
        const val FILE_NAME = "tv-sync-items.json"
        const val SHELF_FILE_NAME = "tv-sync-items-shelf.json"

        /** 几个用户共用的那几项的账 */
        const val DEVICE_FILE_NAME = "tv-sync-shared-items.json"
        const val DEVICE_SHELF_FILE_NAME = "tv-sync-shared-items-shelf.json"

        /** 连着改几下 (拖滑块、批量启停) 合成一次 */
        private val CHANGE_SETTLE = 1.seconds
    }
}

/**
 * 账本 [before] 照此刻的内容 [current] 更新成的样子; [before] 为 null = 第一次读, 都记成「不知道什么时候改的」([TvSyncEntry.NEVER_SYNCED])。
 * 之后变了的、新出现的记 [now] (数据自己记着修改时刻的照它), 没有了的记成删掉 (照 [TvSyncPart.removalOf])。
 */
internal fun restamped(
    part: TvSyncPart,
    before: Map<String, TvSyncStamp>?,
    current: Map<String, TvSyncLocal>,
    now: Long,
): Map<String, TvSyncStamp> {
    val after = LinkedHashMap<String, TvSyncStamp>()
    for ((key, local) in current) {
        val old = before?.get(key)
        val print = part.printOf(key, local.value)
        val at = when {
            old == null -> local.at ?: if (before == null || local.isDefault) TvSyncEntry.NEVER_SYNCED else now
            old.gone || part.changedSince(key, old.print, local.value) -> maxOf(local.at ?: now, old.at + 1)
            else -> old.at
        }
        after[key] = TvSyncStamp(print, at)
    }
    for ((key, old) in before.orEmpty()) {
        if (key in current || part.removalOf(key) == TvSyncRemoval.IGNORE) continue
        after[key] = if (old.gone) old else TvSyncStamp(at = maxOf(now, old.at + 1), gone = true)
    }
    return after
}
