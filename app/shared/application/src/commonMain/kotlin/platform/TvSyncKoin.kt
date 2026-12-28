/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.him188.ani.app.data.persistent.dataStores
import me.him188.ani.app.data.repository.user.AccessTokenSession
import me.him188.ani.app.data.repository.user.TokenRepository
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.mediasource.clouddrive.ensureAddedShareMediaSource
import me.him188.ani.app.domain.mediasource.subscription.MediaSourceSubscriptionUpdater
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.session.auth.BangumiPairedDeviceLogin
import me.him188.ani.app.domain.settings.SettingAdjustment
import me.him188.ani.app.domain.settings.SettingAdjustments
import me.him188.ani.app.domain.subscription.SubscriptionSync
import me.him188.ani.app.domain.tvremote.TvSyncAccountFollower
import me.him188.ani.app.domain.tvremote.TvSyncLedger
import me.him188.ani.app.domain.tvremote.TvSyncLoginAccount
import me.him188.ani.app.domain.tvremote.TvSyncStore
import me.him188.ani.app.domain.tvremote.sync.TvSyncItems
import me.him188.ani.app.domain.tvremote.sync.TvSyncItemsFiles
import me.him188.ani.app.domain.tvremote.sync.tvSyncParts
import me.him188.ani.app.platform.Context
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.resolve
import org.koin.core.module.Module

/**
 * 手机与电视同步 (docs/contributing/code/tv-sync.md), 两边都要的: 读写本机这个用户的观看数据 ([TvSyncStore], 账本按用户一份, 见 [tvSyncLedgerFile])
 * 与别的内容 ([TvSyncItems], 几个用户共用的几项另记一本账), 以及跟着登录的账号换 ([TvSyncAccountFollower])。
 */
internal fun Module.tvSync(getContext: () -> Context, coroutineScope: CoroutineScope) {
    single<TvSyncItems> {
        val koin = getKoin()
        TvSyncItems(
            ownFiles = tvSyncItemsFiles(getContext(), UserProfiles.current),
            deviceFiles = getContext().files.dataDir.let {
                TvSyncItemsFiles(it.resolve(TvSyncItems.DEVICE_FILE_NAME), it.resolve(TvSyncItems.DEVICE_SHELF_FILE_NAME))
            },
            createParts = {
                tvSyncParts(
                    settings = koin.get(),
                    danmakuRules = koin.get(),
                    danmakuServers = koin.get(),
                    instances = koin.get(),
                    subscriptions = koin.get(),
                    subjectPreferences = getContext().dataStores.userSubjectPreferencesStore,
                    manualBrowseMemories = getContext().dataStores.manualBrowseMemoryStore,
                    lineages = koin.get(),
                    onSubscriptionAdded = { coroutineScope.launch { koin.get<MediaSourceSubscriptionUpdater>().updateAllOutdated() } },
                    sourceNames = { koin.get<MediaSourceManager>().allInstances.first().associate { it.instanceId to it.source.info.displayName } },
                    ensureShareSource = { driveId -> ensureAddedShareMediaSource(koin.get(), driveId) },
                )
            },
            scope = coroutineScope,
            subscriptionsByDefault = { koin.get<SubscriptionSync>().onByDefault() },
            onJoined = { koin.get<SettingAdjustments>().notify(SettingAdjustment.SyncedWithAccount) },
        )
    }
    single<TvSyncStore> {
        TvSyncStore(
            database = get(),
            history = get(),
            subjects = get(),
            users = get(),
            ledger = TvSyncLedger(tvSyncLedgerFile(getContext(), UserProfiles.current)),
            shelfFile = tvSyncShelfFile(getContext(), UserProfiles.current),
            subscriptions = get(),
            hasSession = getKoin().let { koin -> { koin.get<TokenRepository>().session.first() is AccessTokenSession } },
        )
    }
    // 一方没登录时用另一方的账号帮忙登录 (见 TvSyncLogin)
    single<TvSyncLoginAccount> { BangumiPairedDeviceLogin(get(), get(), get(), get(), get(), get()) }
    // 登录了别的账号就把上一个账号的收起来, 不等到同步: 等的那一会儿新账号记的会被一起收走
    single<TvSyncAccountFollower>(createdAtStart = true) {
        val koin = getKoin()
        TvSyncAccountFollower(store = { koin.get() }, items = { koin.get() }, scope = coroutineScope)
    }
}

/** 这个用户的同步账本: 数据目录的 `tv-sync.json` (多用户时文件名按用户另起, 见 [TvSyncLedger]); 删用户时一起删. */
internal fun tvSyncLedgerFile(context: Context, profile: UserProfile): SystemPath =
    context.files.dataDir.resolve(profile.scopedFileName("tv-sync.json"))

/** 这个用户档换过 Bangumi 账号时, 别的账号收起来的播放记录与订阅 (见 [TvSyncStore.claim]); 删用户时一起删. */
internal fun tvSyncShelfFile(context: Context, profile: UserProfile): SystemPath =
    context.files.dataDir.resolve(profile.scopedFileName(TvSyncStore.SHELF_FILE_NAME))

/** 这个用户观看数据以外的同步账本与收起来的别的账号的内容 (每人一份的那几项, 见 [TvSyncItems]); 删用户时一起删. */
internal fun tvSyncItemsFiles(context: Context, profile: UserProfile): TvSyncItemsFiles = context.files.dataDir.let {
    TvSyncItemsFiles(it.resolve(profile.scopedFileName(TvSyncItems.FILE_NAME)), it.resolve(profile.scopedFileName(TvSyncItems.SHELF_FILE_NAME)))
}
