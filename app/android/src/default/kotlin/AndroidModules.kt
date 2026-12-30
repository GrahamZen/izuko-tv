/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android

import android.content.Intent
import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.annotation.ChecksSdkIntAtLeast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.Path
import me.him188.ani.android.navigation.AndroidBrowserNavigator
import me.him188.ani.android.provider.ExternalContentProviderFactoryImpl
import me.him188.ani.app.data.persistent.database.DeviceAniDatabase
import me.him188.ani.app.data.repository.torrent.TrackerSubscriptionRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.foundation.HttpClientProvider
import me.him188.ani.app.domain.foundation.ScopedHttpClientUserAgent
import me.him188.ani.app.domain.foundation.get
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.cache.engine.AlwaysUseTorrentEngineAccess
import me.him188.ani.app.domain.media.cache.engine.HttpMediaCacheEngine
import me.him188.ani.app.domain.media.cache.engine.TorrentEngineAccess
import me.him188.ani.app.domain.media.cache.engine.TorrentMediaCacheEngine
import me.him188.ani.app.domain.media.cache.engine.torrentPlaybackSaveDirs
import me.him188.ani.app.domain.media.cache.library.AndroidMediaLibraryAccess
import me.him188.ani.app.domain.media.cache.library.MediaLibraryAccess
import me.him188.ani.app.domain.media.cache.location.AndroidMediaCacheLocations
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocations
import me.him188.ani.app.domain.media.cache.storage.MediaSaveDirProvider
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.mediasource.clouddrive.AndroidLocalFolderAccess
import me.him188.ani.app.domain.mediasource.clouddrive.LocalFolderAccess
import me.him188.ani.app.domain.media.resolver.AndroidWebMediaResolver
import me.him188.ani.app.domain.media.resolver.ApiVideoMediaResolver
import me.him188.ani.app.domain.media.resolver.HttpStreamingMediaResolver
import me.him188.ani.app.domain.media.resolver.LocalFileMediaResolver
import me.him188.ani.app.domain.media.resolver.MediaResolver
import me.him188.ani.app.domain.media.resolver.CloudDriveMediaResolver
import me.him188.ani.app.domain.mediasource.web.AndroidOnnxImageCaptchaRecognizer
import me.him188.ani.app.domain.mediasource.web.captcha.AndroidCaptchaBrowserFactory
import me.him188.ani.app.domain.mediasource.web.captcha.CaptchaBrowserFactory
import me.him188.ani.app.domain.mediasource.web.captcha.ImageCaptchaRecognizer
import me.him188.ani.app.domain.mediasource.web.captcha.WebSessionManager
import me.him188.ani.app.domain.player.recordingFailures
import me.him188.ani.app.domain.settings.ProxyProvider
import me.him188.ani.app.domain.torrent.DefaultTorrentManager
import me.him188.ani.app.domain.torrent.IRemoteAniTorrentEngine
import me.him188.ani.app.domain.torrent.LocalAnitorrentEngineFactory
import me.him188.ani.app.domain.torrent.RemoteAnitorrentEngineFactory
import me.him188.ani.app.domain.torrent.engines.PikPakEngine
import me.him188.ani.app.domain.torrent.TorrentManager
import me.him188.ani.app.domain.torrent.service.AniTorrentService
import me.him188.ani.app.domain.torrent.service.TorrentServiceConnection
import me.him188.ani.app.domain.torrent.service.TorrentServiceConnectionManager
import me.him188.ani.app.domain.tvremote.TvDownloadsMediaResolver
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.navigation.BrowserNavigator
import me.him188.ani.app.platform.AndroidContextFiles
import me.him188.ani.app.platform.AniComponentActivity
import me.him188.ani.app.platform.AppTerminator
import me.him188.ani.app.platform.ContextMP
import me.him188.ani.app.platform.files
import me.him188.ani.app.platform.findActivity
import me.him188.ani.app.platform.torrentMediaResolvers
import me.him188.ani.app.tools.update.AndroidUpdateInstaller
import me.him188.ani.app.tools.update.UpdateInstaller
import me.him188.ani.app.ui.exprovider.ExternalContentProviderFactory
import me.him188.ani.utils.httpdownloader.HttpDownloader
import me.him188.ani.utils.io.absolutePath
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.isDirectory
import me.him188.ani.utils.io.list
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import java.io.File
import kotlin.concurrent.thread
import kotlin.system.exitProcess
import me.him188.ani.android.activity.AndroidAppRestarter
import me.him188.ani.app.platform.AppRestarter

/**
 * BT 引擎是否跑在 `:torrent_service` 独立进程里.
 *
 * 独立进程方案依赖 API 27 的 [android.os.SharedMemory] (AIDL 里传 piece 状态与 torrent 元数据)
 * 与 API 26 的 `Context.startForegroundService`, 两者在更低版本上都不存在.
 * 因此 27 以下退回到进程内引擎 ([LocalAnitorrentEngineFactory], 桌面端一直用的那条路):
 * 功能一致, 代价是应用进程被杀时下载不再保活.
 *
 * 27 及以上走的仍是原来的远程引擎, 行为与本改动之前完全一致.
 */
@get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.O_MR1)
val supportsTorrentServiceProcess: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1

/**
 * 手机 flavor 专属绑定; 与 TV 共用的绑定见交集源集 `src/main` 的 [getCommonAndroidModules].
 */
fun getAndroidModules(
    serviceConnectionManager: TorrentServiceConnectionManager,
    coroutineScope: CoroutineScope,
) = module {
    single<BrowserNavigator> { AndroidBrowserNavigator() }
    single<CaptchaBrowserFactory> { AndroidCaptchaBrowserFactory(androidContext()) }
    single<ImageCaptchaRecognizer> { AndroidOnnxImageCaptchaRecognizer() }

    single<TorrentEngineAccess> {
        if (supportsTorrentServiceProcess) serviceConnectionManager else AlwaysUseTorrentEngineAccess
    }
    single<TorrentServiceConnection<IRemoteAniTorrentEngine>> { serviceConnectionManager.connection }

    single<MediaSaveDirProvider> {
        val context = androidContext()
        val defaultBaseMediaCacheDir = context.files.defaultMediaCacheBaseDir.absolutePath

        // 如果外部目录没 mounted, 那也要使用内部目录
        val saveDir = if (!defaultBaseMediaCacheDir.startsWith(context.filesDir.absolutePath) &&
            Environment.getExternalStorageState(File(defaultBaseMediaCacheDir)) == Environment.MEDIA_MOUNTED
        ) {
            defaultBaseMediaCacheDir
        } else {
            (context.files as AndroidContextFiles).fallbackInternalBaseMediaCacheDir.absolutePath
        }

        object : MediaSaveDirProvider {
            override val saveDir: String = saveDir
        }
    }

    single<TorrentManager> {
        val context = androidContext()
        val logger = logger<TorrentManager>()

        val legacyInternalPath = context.filesDir.resolve(TorrentMediaCacheEngine.LEGACY_MEDIA_CACHE_DIR).absolutePath
        val oldCacheDir = Path(legacyInternalPath).resolve("api").inSystem

        if (oldCacheDir.exists() && oldCacheDir.isDirectory()) {
            val piecesDir = oldCacheDir.resolve("pieces")
            if (piecesDir.exists() && piecesDir.isDirectory() && piecesDir.list().isNotEmpty()) {
                Toast.makeText(context, "旧 BT 引擎的缓存已不被支持，请重新缓存", Toast.LENGTH_LONG).show()
            }
            thread(name = "DeleteOldCaches") {
                try {
                    oldCacheDir.deleteRecursively()
                } catch (ex: Exception) {
                    logger.warn(ex) { "Failed to delete old caches in $oldCacheDir" }
                }
            }
        }

        val saveDir = get<MediaSaveDirProvider>().saveDir
        logger.info { "TorrentManager base save directory: $saveDir" }

        DefaultTorrentManager.create(
            coroutineScope.coroutineContext,
            get(),
            client = get<HttpClientProvider>().get(ScopedHttpClientUserAgent.ANI),
            get(),
            get(),
            baseSaveDir = { Path(saveDir).inSystem },
            if (supportsTorrentServiceProcess) {
                RemoteAnitorrentEngineFactory(get(), get(), get<ProxyProvider>().proxy)
            } else {
                LocalAnitorrentEngineFactory
            },
            pikpak = get<PikPakEngine>(),
            trackerSubscriptions = get<TrackerSubscriptionRepository>().trackers,
        )
    }

    single<HttpMediaCacheEngine> {
        val logger = logger<TorrentManager>()
        val saveDir = get<MediaSaveDirProvider>().saveDir
            .let { Path(it).resolve(HttpMediaCacheEngine.MEDIA_CACHE_DIR) }
        logger.info { "HttpMediaCacheEngine base save directory: $saveDir" }

        HttpMediaCacheEngine(
            dao = get<DeviceAniDatabase>().database.httpCacheDownloadStateDao(),
            mediaSourceId = MediaDownloadManager.LOCAL_FS_MEDIA_SOURCE_ID,
            downloader = get<HttpDownloader>(),
            saveDir = saveDir,
            mediaResolver = get<MediaResolver>(),
            locations = get(),
        )
    }
    single<MediaLibraryAccess> { AndroidMediaLibraryAccess(androidContext()) }
    single<LocalFolderAccess> { AndroidLocalFolderAccess(androidContext(), get()) }
    single<MediaCacheLocations> {
        AndroidMediaCacheLocations(
            androidContext(),
            primaryRoot = Path(get<MediaSaveDirProvider>().saveDir).inSystem,
            selectedLocation = get<SettingsRepository>().mediaCacheSettings.flow.map { it.defaultLocation },
            scope = coroutineScope,
        ).also { it.start() }
    }

    factory<MediaResolver> {
        MediaResolver.from(
            listOf<MediaResolver>(CloudDriveMediaResolver(get()), TvDownloadsMediaResolver(get<TvRemoteLink>()))
                .plus(torrentMediaResolvers(get<TorrentManager>().engines, get(), torrentPlaybackSaveDirs { get<MediaDownloadManager>() }))
                .plus(LocalFileMediaResolver())
                .plus(HttpStreamingMediaResolver())
                .plus(ApiVideoMediaResolver(get<MediaSourceManager>().apiVideoResolverLoader))
                .plus(
                    AndroidWebMediaResolver(
                        get<MediaSourceManager>().webVideoMatcherLoader,
                        get<SettingsRepository>(),
                        get<WebSessionManager>(),
                        get<ProxyProvider>(),
                        appContext = androidContext(),
                    ),
                ),
        ).recordingFailures()
    }
    single<UpdateInstaller> { AndroidUpdateInstaller(androidContext()) }

    // 换用户 = 重启进程 (见 UserProfiles)
    single<AppRestarter> { AndroidAppRestarter(androidContext()) }
    single<AppTerminator> {
        object : AppTerminator {
            override fun exitApp(context: ContextMP, status: Int): Nothing {
                runBlocking(Dispatchers.Main.immediate) {
                    (context.findActivity() as? AniComponentActivity)?.finishAffinity()
                    if (supportsTorrentServiceProcess) {
                        // 27 以下 BT 引擎在应用进程内, 没有独立服务要停
                        context.startService(
                            Intent(context, AniTorrentService.actualServiceClass)
                                .apply { putExtra("stopService", true) },
                        )
                    }
                    exitProcess(status)
                }
            }
        }
    }

    single<ExternalContentProviderFactory> {
        ExternalContentProviderFactoryImpl(get())
    }
}
