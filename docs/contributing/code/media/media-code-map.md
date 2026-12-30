# Media 框架代码地图

本文档是 [Media 框架](../media-framework.md)的代码级索引：把概念映射到具体的类、函数和调用链。
适合在需要修改数据源、资源选择或播放相关代码时快速定位入口点。

> [!NOTE]
> 本文档由 AI 生成（2026-07，类名与调用链已对照代码核对）。代码演进后可能过时，发现不一致请以源码为准并更新本文。

## 术语与核心类型

请在代码和讨论中精确使用以下术语：

- `MediaSource` = 资源提供商。它只负责根据 `MediaFetchRequest` 查询一个条目的全部 `Media`，
  不按当前剧集裁剪。见 `datasource/api/src/commonMain/kotlin/source/MediaSource.kt`。
- `Media` = 数据源返回的一个可播放/可缓存资源，携带 `download`、`episodeRange`、`properties`、
  `kind` 等属性。见 `datasource/api/src/commonMain/kotlin/Media.kt`。
- `MediaSourceFactory` = 数据源类型/模板。它根据 `MediaSourceConfig` 创建具体的 `MediaSource` 实例。
- `MediaSourceInstance` = `MediaSource` + `MediaSourceConfig` + 启用状态。持久化为 `MediaSourceSave`。
- `MediaSourceSubscription` = 远程数据源列表的订阅更新规则，不是可播放的数据源实例。

## 核心组件与职责

- `MediaDownloadManager`（`app/shared/app-data/.../domain/media/download/MediaDownloadManager.kt`）
  聚合各存储的持久化视频下载，为每条记录维持稳定的 `MediaDownload` 实例（共享的进度快照与互斥的操作槽），
  提供快照观察、剧集下载状态、默认存储选择、创建与删除入口。添加下载的选源会话 `DownloadRequestSession`
  与批量操作 `DownloadOperations` 建立在它之上，详见 [下载管理](media-downloads.md)。
- `DownloadSupervisor`（`app/shared/app-data/.../domain/media/download/supervisor/`）收要下载的人（订阅）的请求，排队（`DownloadQueue`）、建，
  按份停、删，下好后替掉旧的；给出每条请求的结果、每一份的归属（请求与归属存 `download_requests.json`，`DownloadRequests`）、在不在、
  问题（`DownloadProblems`）与整机的挡，
  详见 [下载管理 · 下载监督](media-downloads.md#下载监督)。
- `MediaSourceManagerImpl`（`app/shared/app-data/.../domain/media/fetch/MediaSourceManager.kt`）
  加载所有 factory，从 `MediaSourceInstanceRepository` 恢复持久化的实例，注入本地缓存数据源，
  创建真正的 `MediaSourceInstance`。
- `MediaSourceInstanceRepository` 存储本地数据源实例；`MediaSourceSubscriptionRepository` 存储订阅规则。
- `MediaSourceCodecManager` 编解码导出的数据源定义。目前注册的 codec 有 `RssMediaSourceCodec`、
  `SelectorMediaSourceCodec` 和 `JsonApiMediaSourceCodec`。
- `MediaSourceSubscriptionUpdater` 下载订阅内容，按 `subscriptionId` 与现有实例 diff，
  然后增/改/删/重排数据源实例。
- `MediaSourceSubscriptionRequesterImpl` 先直接拉取订阅 JSON，失败后回退到
  `SubscriptionsAniApi.proxy(...)`。

## 重要的通用数据源实现

- `SelectorMediaSource`（`app/shared/app-data/.../domain/mediasource/web/SelectorMediaSource.kt`）：
  通用 HTML/CSS-selector 网页数据源。
- `JsonApiMediaSource`（`app/shared/app-data/.../domain/mediasource/jsonapi/JsonApiMediaSource.kt`）：
  通用 JSON 接口数据源，`JsonApiMediaSourceEngine` 负责按模板构造请求与 JSONPath 解析。
- `RssMediaSource`（`app/shared/app-data/.../domain/mediasource/rss/RssMediaSource.kt`）：
  通用 RSS BitTorrent 数据源。
- 本地缓存以数据源形式暴露：`MediaCacheStorageSource`
  （`app/shared/app-data/.../domain/media/cache/storage/MediaCacheStorage.kt`）。

### 搜索计划 (非 BT 数据源共用)

- `SubjectSearchPlan`（`app/shared/app-data/.../domain/mediasource/search/SubjectSearchPlan.kt`）：由请求建，
  `keywords(KeywordStyle)` 给关键词链 (按标题原样找的站点用 `KeywordStyle.literal`)，`identify` / `foundOwn` / `pagesToOpen` 认网页类站点上的条目是不是这一部
  (同选择器的名字规则在同文件的 `SelectorNameRules`)；网页、规则、JSON API、直连 API、网盘数据源都从这里取。整套步骤见[数据源搜索](media-search.md)。
  名字的几种写法在同包的 `TitleForms`。
- 全部动画的名字表 (同包)：`AnimeNameIndex` (名字 → 条目, 建在 `SeriesGraphTable` 上)、`TitleParts` (一段名字里写的作品名)、
  `AnimeNames` (网页认部取表的入口, app 启动时接到 `SeriesGraphTableRepository.loaded`)。
- 认部 (同包)：`TitleIdentity` (一段名字点名了哪一部; 网盘的分享标题与路径、网页的条目名 `rejectsPageTitle` 都经它, `TitleIdentities` 按条目缓存)、
  `TitleOccurrences` (名字原样出现的样子: 后面接着别的标题、短名字是否单独成词)、`KnownWorks` (系列以外认得的作品)。
- 只有原名的条目在中文译名站点上的页 (同包)：`TranslatedPages` (中文名的判断、条目页标题与按地址记下的标题, `nameAfterPageTitles` 按标题再认);
  开这种页由 `pagesToOpen(openTranslated = true)` 决定, 网页选择器源 (`SelectorMediaSource.loadPage`) 与规则源 (`RuleMediaSource.searchOnline`, 标题取自 `RuleEngine.detailPage`) 打开后按标题认。
- 网盘认部认集 (`domain/mediasource/clouddrive/`)：`DrivePathAttribution` (视频的路径点名哪一部)、
  `DriveSubjectSeason` (条目按第几季找)、`DriveEpisodeResolver` (视频是哪一集)、`DriveSeriesParts` (系列名与副标题)，
  由 `DriveSubjectMatcher.matchEpisodes` 串起来, 见[数据源搜索](media-search.md)。
- 请求里认部用的名字 `MediaFetchNameHints`（`datasource/api/.../source/MediaFetchNameHints.kt`）由 `fetchNameHintsOf`
  （`domain/media/fetch/FetchNameHints.kt`）与 `withRegionalNames` 填；「系列名 第N季」由 `seriesSeasons` / `withSeasonNames`
  （`data/network/SeriesSeasonNames.kt`）从系列索引推出，选择器的条目信息经 `withSeasonAliases` 带上同一组。
  接在本篇后面编号的 OVA 的本篇 `MediaFetchHostWork` 由 `findHostWork`（`data/network/HostWorks.kt`）随系列索引算出；
  认本篇的页 `isHostPage`（`domain/mediasource/search/HostWorkPages.kt`），页上挑本条目的集在 `asEpisodesOf`
  （`domain/mediasource/web/OvaEpisodes.kt`），选择器收下它们在 `claimsAsHostWorkEpisode`（`domain/media/selector/filter/HostWorkEpisodes.kt`）。
- `SiteSearchMemory`（同包）：站点回应跨条目共用的内存记忆，挂在 `SelectorMediaSourceEpisodeCacheRepository.siteMemory`。

### Selector 数据源查询/解析管线

1. `SelectorMediaSource.fetch(...)`：关键词链（搜索计划 + `keywordSearchChain`）
2. `DefaultSelectorMediaSourceEngine.search(...)`
3. `searchSubjects(...)`
4. `selectSubjects(...)`
5. `doHttpGet(...)` 请求条目页面
6. `selectEpisodes(...)`
7. `selectMedia(...)`

注意：

- `selectMedia(...)` 产出的 `DefaultMedia` 带有 `download = ResourceLocation.WebVideo(...)`。
- `SelectorMediaSource` 实现了 `MediaSource` 的浏览方法（`searchSubjects` / `browseSubject` / `createMedia`，
  类型见 `datasource/api/.../source/Browse.kt`）：只列出站点内容，不做匹配；`fetch` 是其上的自动模式，
  由 `searchConfig.autoMatch` 控制，见 [MediaSource](media-source.md#selectormediasource)。
  浏览方法的调用方是手动查找（`ManualBrowseState`）与浏览记忆回放（`ReplayBrowseMemoryUseCase`），
  见下文[选源界面](#选源界面)。
- `SelectorMediaSource.matcher` 提供数据源专属的 `WebVideoMatcher`，供之后播放时提取 URL 使用。

### JSON API 数据源查询/解析管线

1. `JsonApiMediaSource.fetch(...)`：关键字链（搜索计划 + `keywordSearchChain`，与 Selector 源共用）
2. `searchSubjectsOnline(...)`：搜索阶段请求，`JsonApiMediaSourceEngine.parseSubjects(...)`
3. 只对可能是这一部的条目（站点给的 Bangumi 编号先认，再按名字：`pagesToOpenBySiteBangumiId`）`loadChannels(...)`：剧集阶段请求，`parseChannels(...)` 按线路格式展开
4. `selectMedia(...)` 按集号筛选，`createMedia(...)` 产出 `download = ResourceLocation.WebVideo(..., apiParameters)`
5. 播放时 `JsonApiMediaSource.resolveApiVideo(...)`：播放阶段请求，`parseVideo(...)` 按线路挑候选；剧集列表自带地址的站点改为重取列表读这一集的地址

浏览方法（`searchSubjects` / `browseSubject` / `createMedia`）走同样的请求与解析，不做匹配。

### RSS 数据源查询/解析管线

1. `RssMediaSource.fetch(...)`
2. `startSearch(...)`
3. `DefaultRssMediaSourceEngine.search(...)`
4. 拉取 XML 并用 `RssParser` 解析
5. `convertItemToMedia(...)`

## 播放页在播哪一集

路由（`NavRoutes.EpisodeDetail`）只写进播放页时那一集，页面里换集（选集、自动连播、跟着电视）就地换、不导航。返回栈里的每个播放页
由 `PlayerPageState` 记着自己在播哪一集与用的哪个会话，被别的页盖住再回来时：

- 会话还在（`RetainedPlaybackSessionHolder.episodeOf`）就以它此刻的一集为准：盖住的时候会话可能自己换了集；
- 又点开了路由写的那一集（比如从下载页点播放）就回到它，会话与 ViewModel 重新取（`reopened`）。压进去的路由与原来的相等，
  导航当成还是原来那一页，所以每次点开由 `EpisodePageRequests` 记一个编号，页面照编号认出来。

## 单个剧集的播放时序

1. `EpisodeSession.fetchSelectFlow` 由 `CreateMediaFetchSelectBundleFlowUseCaseImpl` 创建。
2. 它根据条目信息、条目的全部剧集和当前剧集构建 `MediaFetchRequest`。
3. 播放页的 `EpisodeFetchSelectPlayState` 持有条目级的 `SubjectMediaFetchSessions`：
   条目级请求相同（`isSameSubjectQuery`）时切集复用同一个 `MediaFetchSession`，只重建选择器，
   并对失败或被中途取消的数据源重试一次，本地缓存源每次都重查（`restartLocalCaches`，会话建好以后才下完的集也能选到）；
   否则通过 `MediaSourceManager.createFetchFetchSession(...)`
   创建新会话。会话由播放页作用域持续订阅，不随剧集作用域取消。
4. `MediaSourceMediaFetcher` 并发调用每个启用实例的 `instance.source.fetch(...)`，
   合并进 `cumulativeResults`。
5. `DefaultMediaSelector` 对查询到的 `Media` 过滤（先按当前剧集）、排序、选择。
6. `SourceSelectionExtension` 在同一协程里先看缓存（`EpisodeCacheSelection`：下完的先播，没下完的看设置）与配对的电视上下好的（`selectTvDownload`），
   再顺着播放线索找（`PlaybackLineageSelection`，见[选源](media-selector.md#播放线索)），找到就不往下走；
   再做浏览记忆回放（缓存拿不准而缓存该先播时跳过）：调用 `ReplayBrowseMemoryUseCase`，按 `ManualBrowseMemoryRepository`
   里该条目的记忆 `browseSubject` 记住的条目、在记住的线路里按位置找目标集，`createMedia` 后 `select`，
   并更新记忆。命中则不进入第 7 步。
7. `MediaSelectorAutoSelectUseCaseImpl` 准备配置并启用上次使用的源，调用
   `MediaAutoSelector.select`；后者统一处理缓存、记忆源、WEB 两段超时或 BT 完成条件，
   离开记忆源阶段时调用 `MediaFetchSession.resumePausedSources`（开播后被暂停的源，切集或换源时才会遇到）；
   记忆源自己被暂停时先只放开它、在记忆源阶段等它的结果。
   本机与局域网的媒体库（Emby、Jellyfin）还在查时先不选在线资源，最多等 5 秒（同包 `LanSourceWait`，数据源的位置经 `MediaSourceFetchResult.location` 带出）。
8. `EpisodeFetchSelectPlayState.LoadMediaOnSelectExtension` 监听 `mediaSelector.selected` 并调用
   `PlayerSession.loadMedia(...)`。
9. `PlayerSession.loadMedia(...)` 通过 `MediaResolver.resolve(...)` 解析，打开得到的
   `MediaDataProvider`，然后调用 `player.setMediaData(...)`，播放器直接在起播位置打开。
   要「装好就播」时先问 `startHold`（平板模式的「打开时先不播放」，`PlaybackStartHold`：只停打开时的那一集，等用户点播放），
   再问 `startGate`（电视保留会话不在眼前时停着装，`PlaybackStartGate`）；说不播的照样打开、缓冲，停在起播位置，由回答的一方之后起播。
   Android 上 `LibassExoPlayerMediampPlayer` 给本机文件（`file://`，本地缓存与本地文件资源）套 `BufferedReadDataSource` 读缓冲：
   mkv 提取器解析元素头时一次只读一两个字节，`FileDataSource` 每次读都是一次系统调用。
   它拦截后重建的媒体用 `OpeningLoadErrorPolicy`：打开期间（`setMediaData` 返回前）读取出错只重试一次，
   重试也不会好的（401 / 403 / 404 / 410、域名解析不出）不重试，坏链接约一秒内报打开失败、自动选源接着换下一个；
   打开之后按 Media3 默认重试 3 次、逐次多等。重试间隔一律用 Media3 默认的：
   加载器只在等下一次重试的间隙里留着错误让播放器报出来，间隔为 0 时坏链接会被一直重试（设备测试 `OpeningFailFastTest`）。
   开关是 `DevSwitches.openFailFast`。
   播放中卡住缓冲时 `RebufferDiagnostics`（挂在播放器上的 `AnalyticsListener`）往日志写两行 `[Rebuffer]`：卡住那一刻的缓冲余量、
   最近 30 秒实收与最慢请求、片源码率、网络（Wi-Fi 信号与协商速率），恢复时卡了多久、期间整机与本 app 各收了多少；
   开播、拖动、换媒体后的第一次缓冲不算。平时只在内存里记取数据记录，查系统信息与写日志都在后台线程。
   实收按播放器实际从网络读到的字节算：播放器的测速器换成 `DeliveredBytesMeter`，所有数据源读到的字节都经它按秒累计
   （网盘直链一次打开读到文件尾，测速采样要等读完才报）。
   网盘直链（解析器给了并发提示）的视频由 `ParallelRangeDataSource` 分块并发下载，播放与推迟读的字体附件共用这个文件的总长；
   外挂字幕不是这个文件，单连接直接下（共用总长会按视频的长度分块去要字幕，一个字节也拿不到）。
   知道总长时分块请求在第一次读的时候才一起发出：播放器读完文件尾的索引常先在正文开头打开、紧接着又跳到观看进度，这一次一个字节都不读。
   下载节点由 `RangeHttpClient.kt` 里的 `FailoverDns` 挑：连不上过的节点、所在网段先避开，改用公共 DNS 给的；关掉读取时被取消的请求不算连不上。
   网盘偶尔把个别连接压到每秒十几 KB（同一段换个新连接就正常），读取按顺序要块，就会卡在这一块上、其余连接闲着：
   `ParallelRangeReader` 在最前面那块上累计等满 2 秒后，把速度不到窗口里各块此刻速度中位数 1/8 的连接断开，从下到的地方换新连接接着下（每块最多 3 次）。
   只跟此刻的别的块比：所有连接一起变慢（非会员本来就慢，或网络变差）时不换，免得几十个连接一起重连。
   网盘直链的缓冲策略是 `ThrottledSourceLoadControl`：开播 / 跳转后攒够 5 秒才播，播放中卡住后攒够 10 秒，
   同一个媒体每多卡一次翻倍（最多 60 秒）；在等这些门槛时它报出要攒多少，电视播放页的 `TvThrottledBufferHint` 据此说明原因。
   所有源往前的缓冲不足 5 秒时都不管字节上限照读：往回保留的 30 秒与往前的缓冲共用字节上限，本地文件的上限只有约 33 MB，
   码率高的段落光往回保留的就占满，不这样就会卡住且不跳转解不开。
9. 自动选定资源与播放器时钟开始走时，`PauseMediaFetchWhilePlayingExtension` 暂停仍在查询的数据源
   （`MediaFetchSession.pauseSearching` / `MediaSourceFetchResult.pause`，状态 `MediaSourceFetchState.Paused`），
   `ObserveWebMediaSourcePreferenceExtension` 把正在播的 Web 源记为本条目的记忆源，
   `PlaybackLineageExtension` 按规则记下或保留本条目的播放线索。
   `EpisodeViewModel` 管选源面板开关（`onMediaSelectorShown` / `onMediaSelectorHidden`）与「完整搜索」
   （`setFullMediaSearch`，手机控制中心经 `TvRemoteControl` 的 `api/player/full-search`）；
   播放失败换源（`PlayerLoadErrorHandler.handleError`）也会放开暂停的数据源。
   自动选中的资源打开后，播放器给的时长与这一集（Bangumi 记的时长，`EpisodeInfo.durationSeconds`，存在 `episode_collection`）
   差得离谱时（`EpisodeDurations`：短于 0.4 倍或长于 2.5 倍）`observeEpisodeDurationMismatch` 换一条：
   这是同名的剧场版、真人电影或总集篇，不算播放失败，只排除这一条与同一个源里同名的其它线路，先在同一个源里挑（`MediaAutoSelector` 的 `preferredSourceId`）。
10. 媒体的轨道出来时，Android 播放器（`LibassExoPlayerMediampPlayer` 里的 `PreferredTrackSelector`）问
    `PreferredTracksExtension` 设置的 `SubjectTrackChooser` 选哪条字幕与音轨（规则见 `TrackChoicePolicy`：
    字幕跟界面语言，音轨日语原声优先，这部番手动换过的按语言沿用、同一语言有好几条时先认同名的那条，存在 `EpisodePreferencesRepository.trackChoiceFlow`）。
    轨道的语言从轨道名与容器里的语言码认（`TrackLanguage`）。mediamp 的 ExoPlayer 后端只下发字幕的选择，
    音轨的选择由 `PreferredTrackSelector` 设成 ExoPlayer 的 override。设备自己解不了、HDMI 也接不出直通的音频
    （多数盒子上的 TrueHD、DTS）由 FFmpeg 软解成 PCM：`FfmpegAudioFallback` 在 ExoPlayer 构建前换上打开了扩展渲染器的
    渲染器工厂，FFmpeg 排在系统解码器后面。软解库是 media3 的 FFmpeg 扩展：Java 类原样放在 video-player 的
    `src/androidMain/java/androidx/media3/decoder/ffmpeg/`，`libffmpegJNI.so` 由 `native/media3-ffmpeg/build.sh` 编（只含音频解码器，
    给 TrueHD 补了声道布局，FFmpeg 6.x 没有它解不了 TrueHD）。override 不看设备能不能解，
    所以连 FFmpeg 也放不了的音轨记成 `TrackCandidate.isPlayable = false`，选音轨时不选；
    它们也经 `AudioTrackSupport` 交给选音轨的界面（电视底栏 `TvAudioSwitcher`、手机控制中心）注明并拦下，切过去会报错并被自动换源换掉整个资源。
    iOS 的音轨由应用补上（mediamp 的 AVKit 后端没有轨道功能）：`IosAudioTracks` 直接管 AVPlayerItem，经 `AttachedAudioTracks` 接到同一套选择与同一个「音轨」按钮，
    取的地方用 `selectableAudioTracks` / `trackChooserHost`。有的 mp4 把几条音轨写成各自独立又都启用，AVPlayer 会一起放出来，这种只留选中的那条，其余停用并把音量归零。
    网盘文件名写着 `.mp4`、里面是 mkv 的，本机代理开播前读开头时认出来，记进 `DisguisedContainers`（同一个分享里同一套文件名的其他集也算）再解析一次拿转码流；
    只有杜比视界的（`MediaAvFeatures.isDolbyVisionOnly`）转码后发紫发绿，不放转码流，报不支持该文件类型、自动换源，选源列表里按「不支持播放」排除。
    播放器报错是因为设备放不了某种编码格式时，`UnsupportedFormat` 从渲染器异常里认出是音频还是画面、哪种格式，
    加载提示据此写成「这台电视放不了…」（H.264 的 10-bit、4:2:2、4:4:4 规格写进名字，如「H.264 10-bit 1080p」）。
    这几种 H.264 规格硬件解码器基本都解不了，有的设备照样解、不报错，只输出一片片错位的色块：
    `UndecodableProfileGuardingVideoRenderer`（`PassthroughGatedRenderersFactory` 换上的系统解码器视频渲染器）在没有解码器声明支持时
    不开解码器，解码器初始化报错，之后同样提示并自动换源。日志 `[VideoDecoder]` 在每次开解码器时记下格式与各解码器认不认它，
    每个进程第一次建播放器时列出本机全部视频解码器声明的最大尺寸、10-bit 与否和 profile。音轨全都放不了时播放器不选音轨、照常放画面，不报错，
    `AudioTrackSupport.allAudioUnplayable` 让电视弹提示请用户手动换源（`TvUnplayableAudioNotice`）。
    mkv 里的 FLAC 轨由 `SubtitleFixingMkvExtractor` 按 CodecPrivate 里 STREAMINFO 的最大帧长补上解码器输入缓冲大小（`MkvFlacInputSize`）：
    media3 读 mkv 时不设，系统 FLAC 解码器按默认 32 KiB 开，多声道的一帧放不下，每帧都被跳过，一直没声音。
    mkv 里按 VfW 兼容方式（`V_MS/VFW/FOURCC`）封的 XviD、DivX、H.264 等画面也在这里照 media3 读 AVI 的认法改成 `video/mp4v-es` / `video/avc`（`MkvFourCcVideo`）：
    media3 读 mkv 时把它们认成未知格式，画面轨选不上，只有声音和字幕。
    画面格式设备根本没有解码器时（老芯片上的 AV1、DivX 3、解析时认不出的格式），ExoPlayer 本来不选这条画面轨、只放声音；
    视频渲染器在 supportsFormat 里把它报成超出能力照样选上（`UnplayableVideoTrack`），开解码器时报错，同样提示放不了并自动换源。
    mkv 里 media3 整条丢掉的画面轨（RealVideo、MPEG-1 等）留成未知格式，未知格式在编码串里记下原来的 FourCC 或 CodecID（`MkvUnknownVideo`），
    提示里由 `UnsupportedFormat` 写出格式名。
    出错是设备的解码器出了事、片源本身没问题时不换源：系统收回解码器（`RESOURCES_RECLAIMED`）、取缩略图的解码器把它抢走、
    应用在后台（如屏保）时解码器被收走而回前台接回画面才发现（MediaCodec 的「valid only at Executing states」）、
    画面离开时解码器挂在占位输出面上坏了（`OffScreenDecoderException`，有的联发科电视切过去约一秒就坏）、OMX 解码器报资源被抢或丢了（`0x80001013`、`0x8000100d`），由 `isDecoderPreempted` 认出，
    `PlaybackFailureRecovery` 按出错前的进度原地重装同一资源一次、不拉黑；出错前暂停着就重装完照样停着。
    （播放器一进入出错状态就把进度清零、播放意图清成不播，所以进度与播放意图要在出错前记下。）
    解码器在占位输出面上坏过的设备记在本机（`OffScreenDecoderFault`，按系统版本记；被系统收回的不算）：之后画面一离开就释放解码器
    （同 `VideoDecoderParking` 的停放）——先切到占位输出面让主线程的等待结束，下一轮渲染再释放，释放要好几秒也不会等到超时；电视已经把硬解收走时释放会报错（安卓 11~12L 上 media3 先 `stop()`），media3 照样释放干净，这个错只记下、不算播放失败（`releaseOffScreen`），回来时先 seek 到离当前位置差 1 毫秒处再建，从关键帧解起（刚建好就被 seek 冲刷的话，有的联发科解码器从此不出帧；seek 到当前位置会被 media3 当成不用做，暂停时就是这样）；别的设备照旧留着解码器，回来马上有画面，内存紧时才释放。
    播放失败后怎么办的完整判断见[播放失败与重试](playback-recovery.md)；数据源确认正在播的接不上了时，旧的接着放缓冲、新的在后台装好再换下来
    （`PlaybackHandover`，同一篇「确认接不上时换源」）。
    mkv 最后 1 MiB 内的解析错误当作文件读完（`MkvTailTolerantExtractor`，建 `DefaultMediaSourceFactory` 时包在 mkv 提取器外）：
    有的文件在最后一个元素后面跟着填充或残缺的尾巴，播放器预读到文件末尾时报错会让还没播到那里的整集失败、换源；文件中间出错照常报。
    字幕的字节在交给解析器与 libass 之前就理顺，下游（`SubtitleView`、libass 画的 `LiftableAssSubtitleView`、
    手机控制中心的截图、控件出现时上移字幕）都只读理顺后的数据，不各自处理压缩与编码：mkv 内封的轨在
    `SubtitleFixingMkvExtractor` 里（zlib 压缩的轨先解压，文字字幕与 ASS 文件头转成 UTF-8），mp4 内嵌文字字幕在
    `Mp4TextCueMergingExtractor` 里（同一时刻开始的几段合成一段：从 ASS 转来时正文与注释成了前后紧挨的几块，只剩最后一块），外挂字幕文件在
    `CharsetFixingSubtitleParserFactory` 里（SRT / ASS / SSA / WebVTT 转成 UTF-8）。编码按整条轨认（`SubtitleCharsetGuesser`）。
    画面平时交给系统合成（SurfaceView）；设置「隧道播放」开着时 `TunneledPlayback` 让 media3 走隧道，解码器把画面直接送硬件视频层。
    有的电视的硬件合成只接隧道送来的视频，普通播放的视频被 GPU 合成进界面图形层，暗部发灰、黑色里露出色块；应用里认不出这类电视，所以是设置、默认关。
    倍速不是 1 时暂时不走隧道（隧道里的音频不跟倍速，看的是应用要求的倍速，不是播放器报出的）；开着时拖动预览一律画在全屏上（`seekPreviewOnFullScreen`）。

### 播放拖入的本地文件（桌面端）

在播放页将本地视频文件拖入窗口，可以不经过数据源选择，直接在当前剧集播放该文件：

1. `EpisodeVideoDropHandler`（`app/shared/src/commonMain/.../ui/subject/episode/`）是播放页的
   `WindowDropHandler`，由 `EpisodeScreenContent` 通过 `WindowDropHandlerEffect` 注册到主窗口的
   `WindowDropHost`，只在播放页处于组合中时生效。
2. 松手后 `EpisodeViewModel.playDroppedFile` 用 `DroppedFileMedia.create(...)` 构造一个
   `download = ResourceLocation.LocalFile` 的 `Media`，并调用 `MediaSelector.selectTemporarily(...)`。
3. 之后与上面的第 8、9 步相同：`LoadMediaOnSelectExtension` 监听到 `selected` 变化，
   由 `LocalFileMediaResolver` 解析并播放。

注意：

- 这个 `Media` 不来自任何数据源，不在候选列表中；`mediaSourceId` 固定为
  `DroppedFileMedia.MEDIA_SOURCE_ID`，可用 `DroppedFileMedia.isDroppedFile(...)` 判断。
- `selectTemporarily` 不更新偏好，也不广播 `onChangePreference` / `onPreferWebSource`，因此只对当前
  `EpisodeSession` 有效；切换剧集会创建新的 `MediaSelector`，照常自动选择。
  关掉「记住选择」时的手动查找点选走这个方法。
- 已有选择时 `MediaAutoSelector` 不会覆盖它；用户仍可在数据源选择器中换回其他资源。
- 拖入的文件播放失败时保留报错：`PlayerLoadErrorHandler.handleError` 不会为它自动换源，也不会拉黑它。
- 跳过 OP/ED 的上报（`EpisodeViewModel.onClickSkipOpEd`）会忽略拖入的文件。

## 过滤与选择

- 过滤/排序主实现：`MediaSelectorFilterSortAlgorithm`。算法细节见
  [MediaSelector](media-selector.md)。
- 拆分季的页面规则：`domain/media/selector/filter/SplitSeasonPageMatcher.kt`（页名分类与按页面编号对集，
  自动选择与手动查找的预选共用）；`SplitSeasonEpisodeMatcher.kt` 是它在过滤规则里的适配，从候选列表统计各页面的集号。
- 别季、别的类别：站点页名按 `domain/media/selector/filter/SeasonNumberConflict.kt` 与 `WebWorkKindCheck.kt`；BT 标题按同目录的 `BtTitleRules.kt`（季号在 `BtTitleSeason.kt`，同时播出的本篇在 `domain/mediasource/search/ParallelMainWorks.kt`），播放选源用。
- 选择器主实现：`DefaultMediaSelector`。
- 阶级（tier）：`MediaSelectorSourceTiers`
  （`app/shared/app-data/.../domain/media/selector/MediaSelectorContext.kt`）
  持有数据源级 `tiers` 与 channel 级 `channelTiers`，由
  `MediaSourceManagerImpl.mediaSourceTiersFlow()` 从各实例的
  `MediaSourceArguments.tier` / `channelTiers` 汇总。排序按
  `(mediaSourceId, alliance)` 查有效阶级；快速选择
  `MediaAutoSelector` 按资源的有效 tier 限制即时选择，并在后续阶段先按精确匹配、
  再按 tier 排序；只在最优组内应用偏好。
- 查询结果并不天然“正确”；数据源实现应尽量返回准确的 `episodeRange`，`MediaSelector`
  只是在其上做额外的过滤和排序。数据源返回整个条目的资源，`MediaSelector` 的第 0 条规则
  按当前剧集筛选；不筛选剧集的条目级候选通过 `MediaSelector.subjectCandidates` 提供给批量下载。

## 选源界面

模式划分、容器规则与浏览记忆的取舍见[选源界面](media-selector-ui.md)。

- 宿主：
    - `app/shared/src/commonMain/kotlin/ui/subject/episode/details/EpisodeDetails.kt`：详情页
      （宽窗口侧边栏；窄窗口底部弹窗）。
    - `app/shared/src/commonMain/kotlin/ui/subject/episode/video/sidesheet/EpisodeVideoMediaSelectorSideSheet.kt`：
      播放器侧边栏（三种模式）；侧边栏太矮时手动查找与 BT 的容器在 `EpisodePage.kt` 的 `sideSheets` 槽内。
    - `app/shared/ui-download/src/commonMain/kotlin/ui/download/subject/SubjectDownloadRequestDialogs.kt`：
      批量下载的选源弹窗（三种模式）；手动查找状态由 `SubjectDownloadsPresenter` 为每次选源创建。
    - `EpisodeViewModel`：模式、全屏容器可见性、BT 页筛选状态与手动查找状态的持有者；手动查找点选在此写记忆，
      用户在自动匹配或 BT 页换源、关掉「记住选择」时在此删除记忆。
- 状态（`app/shared/ui-mediaselect/src/commonMain/kotlin/ui/`）：
    - `mediafetch/MediaSelectorState.kt`：包装 `MediaSelector`，产出自动匹配页与 BT 页的列表投影、
      四维偏好 chip 状态与临时选择。
    - `mediafetch/MediaSourceResultPresentation.kt`：数据源查询状态的展示模型（自动匹配页的源行、BT 页的数据源面板）。
    - `mediaselect/manual/ManualBrowseState.kt`：手动查找的搜索、浏览、选择与播放，含验证码交互。
    - `mediaselect/bt/BtListPresentation.kt`：BT 页的会话内筛选状态与列表投影纯函数。
- 页面与公共件（同目录）：
    - `mediaselect/MediaSelectorMode.kt`：模式枚举、「正在观看」模型、版式阈值与侧边栏换容器的判定。
    - `mediaselect/common/MediaSelectorChrome.kt`：模式下拉 chip、「正在观看」卡片与手动查找 / BT 共用的搜索框；
      `mediaselect/common/MediaSelectorDialog.kt`：手动查找 / BT 的容器布局、对话框包装与容器内容（播放器与详情页共用）。
    - `mediaselect/auto/AutoMatchPage.kt`、`mediaselect/selector/MediaSelectorWebColumn.kt`：自动匹配页（源行与救援按钮）。
    - `mediaselect/manual/ManualBrowsePage.kt`、`ManualBrowseComponents.kt`：手动查找的双栏 / 堆叠两页。
    - `mediaselect/bt/BtResourcesPage.kt`、`BtListViews.kt`、`BtPanels.kt`：BT 页、表格与紧凑列表、数据源与筛选面板；
      `mediafetch/MediaSelectorFilters.kt`：表格模式的偏好下拉 chip。
    - `mediaselect/summary/*`：播放页的选源状态横幅，不在选择器内。
- 浏览记忆（`app/shared/app-data/src/commonMain/kotlin/`）：
    - `data/repository/media/ManualBrowseMemoryRepository.kt`：按条目的记忆模型与仓库（typed DataStore，
      文件由 `data/persistent/SettingsStore.kt` 提供）。
    - `domain/media/selector/ReplayBrowseMemoryUseCase.kt`：切集回放；由 `domain/player/extension/SourceSelectionExtension.kt`
      在自动选择前调用。
    - `domain/media/selector/BrowseEpisodeIndex.kt`：线路里按位置换算剧集下标（回放与下载弹窗共用），
      以及手动查找打开线路时的默认预选。
- 播放线索（`app/shared/app-data/src/commonMain/kotlin/`）：
    - `domain/media/continuation/PlaybackLineage.kt`：线索类型；`EpisodeContinuation.kt`：每类资源的接口与汇总；
      `PlaybackLineageSelection.kt`：切集时的第一步；线索那一步没选上时与自动选源一起接着看别的站（`followUntilSelected`）；`BorrowedLineages.kt`：本机没记线索时借来的那条（订阅在用的版本，`domain/subscription/SubscriptionBorrowedLineages.kt`；手机叫电视播时带来的，`domain/tvremote/TvCastSource.kt`）。
    - `domain/media/selection/TorrentHash.kt`：BT 资源是哪个种子（infohash）；`TorrentInfoEase.kt`：同一个种子几个站都有时取最好拿种子信息的那条（带 .torrent > 磁力带 tracker > 裸磁力）。
    - `domain/player/extension/BareMagnetSwapExtension.kt`：选上的裸磁力还在取种子信息时，别的站交回同一个种子带 .torrent / tracker 的就当场换。
    - `data/repository/media/PlaybackLineageRepository.kt`：按条目读写线索，存在 `domain/media/continuation/SubjectSourceTable.kt`（每部番一行，整机一份，带上限；
      文件读写见 `data/persistent/JsonUserDataFile.kt`）。
    - `domain/media/continuation/EpisodeCacheSelection.kt`：切集时缓存那一步（下完的先播、没下完的看设置）；`domain/media/cache/CachePlayRequests.kt`：从缓存页点播放的一次性标记；
      `domain/media/continuation/TorrentReleaseGroup.kt`：BT 单集发布按发布者归成同一个版本。
    - `domain/player/extension/PlaybackLineageExtension.kt`：开播时记下或保留线索。
    - `domain/mediasource/clouddrive/DriveEpisodeContinuation.kt`：网盘的实现（分享文件夹、自己网盘的文件夹）；
      `domain/media/continuation/SourceContinuations.kt`：BT 与其余在线类的实现。
- 选源服务（`app/shared/app-data/src/commonMain/kotlin/domain/media/selection/`，见 [MediaSelector · 选源服务](media-selector.md#选源服务)）：
    - `SourceSelectionService.kt`：不联网，对一批结果分版本、只按偏好挑、兜底挑、顺着线索找；`SelectionPreferences` / `SelectionInput`。
    - `VersionGroupingCache.kt`：分好的版本记在内存里（`GroupingKey` 认同一份），后台挑版本与版本列表、预览共用。
    - `Versions.kt`：版本与它的名字、类别、每集大小；`SelectorContexts.kt`：选源器的上下文（播放会话共用这一份）；
      `TorrentHash.kt`：BT 资源是哪个种子（选源面板与版本合并共用）。
    - 控制台调试接口：`ui-tv/.../ui/remote/RemoteDebugSelection.kt`。
- 查询中心（`app/shared/app-data/src/commonMain/kotlin/domain/media/query/`，见 [查询中心](query-center.md)）：
    - `QueryCenter.kt`：提交、合并、照存着的答、按站排队、位置失效当场重搜；`Query.kt`：查询、合并键、档。
    - `QueryHolds.kt` / `SiteQueue.kt` / `SiteBudget.kt`：全局挡 / 按站排队 / 每站每小时的额度（播放的 `CoolingFetch` 也记账）。
    - `QueryResultStore.kt`：存在缓存目录的结果；`LatestFeeds.kt`：全站最新列表；`QueryExecution.kt`：真发一次。
    - `domain/media/fetch/FetchRequests.kt`：这一集的查询请求（播放会话与查询中心共用）。
    - 控制台调试接口：`ui-tv/.../ui/remote/RemoteDebugQueries.kt`。

## 播放时使用的 Resolver

- `TorrentMediaResolver`：解析磁力/种子资源，并在种子内选择具体视频文件（`selectVideoFileEntry`，播放与缓存共用）。挑的先后在 `TorrentVideoOrder`：名字带 SP / OVA / PV / NCOP / NCED / OP / ED / CM、菜单、预告、特典的往后放，同一档大的在前 —— BD 合集的菜单「[menu][D1][01]」也解析成第 1 集，而且排在正片前面。
  认不出这一集时退到第一个视频，播放与建缓存同一套；标题没写集数的整包例外（`WholeSeasonPack`，同包）：种子里的正片视频比这部的正片集数（`EpisodeMetadata.mainEpisodeCount`、`MediaCacheMetadata.mainEpisodeCount`，取自 `SubjectInfo.totalEpisodes`，0 = 不知道、不核对）少时就是没有这一集，返回 null —— 同一部作品的演唱会、总集篇只有一个视频，退了每一集都是它；播放报 `NO_MATCHING_FILE`，缓存报下载失败。建缓存时指定了文件的（`EpisodeMetadata.fileInTorrent`：边播边缓存是播放器正在放的那个，「更换资源」长按换的是用户挑的那个；建缓存时记进这一集的记录 `TorrentCacheEpisodeEntity.pathInTorrent`）先照它取，不在这个种子里时照平常的挑法；`AddDownloadUseCase` 带 `fileInTorrent` 的重载把它交给引擎。
  长按看一条 BT 资源种子里的文件：`TorrentFileListing`（`cache/engine/TorrentFileListing.kt`，Koin 单例）只取种子信息、不下载 —— 引擎的 `torrentFilesOf` 照库里存着的或新取的种子开会话（本机种子目录里有这个种子的一份时 —— 别的站列出的同一个种子也算，`torrentHeldHereOf` —— 照那一份存着的种子信息，不到这一行的站取）（放在建缓存会放的目录，`playbackSaveDirOf`；新种子默认不下载任何文件），至多等 `FETCH_TIMEOUT`（2 分钟），取到、超时、取消都照 `TorrentSessionWaiters.closeIfNoneWaiting` 收会话（有缓存在等这个种子、有文件开着的不收；不登记成等种子信息的缓存，别的缓存关文件、删除不等它）；结果按资源记在内存里（`known` 不联网读），标出建缓存会取的那个（`TorrentMediaResolver.selectVideoFileEntry`）与对得上这一集的那几个。资源名下面的小字照标题认出的集数（`TitleEpisodes`，`selection/TitleEpisodes.kt`）。
  换文件（都经认集的命令 `MediaDownloadManager.changeEpisodeFiles`，见下一段；没有换下来要问的就是只改这一集）：种子目录里那一份的集记录改指种子里的另一个文件、清掉下完的标记，照新记录恢复一份在列表里换下旧的（身份不变），旧的只关文件；原来那个文件没有别的集取着时引擎当场在自己的后台丢它的数据（`discardUnusedFilesOf`：照只拿种子信息的会话 `discardFilesExcept(filesInUse)`；这条资源的记录都没了时整个目录由启动清扫回收）。没有哪一集取着的文件一律丢：启动清扫（`discardFilesWithoutRecords`）与删一集（`releaseDeletedEpisodeFile`）只看数据库里的记录。
  认集（订阅设计 O10b，`download/EpisodeFileChain.kt`）：换文件时换下来的那一份是下好的，问用户它其实是哪一集，一环接一环。读法给弹窗：`displacedCopyOf(key, incoming, claimed)`（这一集改取 `incoming` 时换下来要问的那一份：种子目录里的 `InTorrent(path)`、片库里的 `InLibrary(path)`、网盘的 `CloudOnly`；没下完的（看文件下完没有，`TorrentMediaCacheEngine.fileStateOf`：下完了还在做种的算下好的；记录的完成标记要做种结束才写，不拿它判）、取的就是 `incoming` 或链里已经有主的文件（`claimed`：一开始那一集挑的文件与往下认出去的路径）的、文件还有别的集取着的不问）、`handoverChoices`（去掉链里的集；`asksNext` 那一集有这条资源下好的一份、选了接着问；`blocked` 网盘那份不能选；`namedLikeIt` 照长按列表里的 `TitleEpisodes`；问的是片库里的一份、记下的路径就是一开始那一集挑的文件时最前面多一项 `backToStart`：认回给一开始那一集）。片库那份是种子里的哪个文件只照搬进片库时记下的路径（`torrentPathOf`）；没记的（片库里原有的、外面放进去的）当外面放进去的，认不出，为 null。命令 `changeEpisodeFiles(EpisodeFileChain(key, newFile, handovers, deleteLast, lastToStart))` 一次办完（`lastToStart`：最后换下来的片库那一份认回给一开始那一集，改名给它，种子目录里它原来那份的记录去掉，不从种子取新文件，`assigned` 里它排最后；最后那一份记下的路径不是新文件时为 `STALE`）。被认上的每一份照的都是原来那个文件，建立时刻（`MediaCacheMetadata.creationTime`）与记下的种子里的路径都照它原来的：先照现在的本机重算这一串（每一集原来那一份、换下来要问的那一份），对不上为 `STALE`、链里一集在播（`PlaybackActivity.current`，含保留着的播放会话）为 `PLAYING`，都什么都不动；一开始那一集那份在网盘、或在片库而不认就删为 `NEEDS_DELETE`（调用方照「删除并下载」删）。然后片库那几份先改名（`LibraryMediaCacheStorage.reassignCopies`：涉及的视频连说明文件、只有它用的字幕先都改成以 `.` 开头、`.izuko-reassign` 结尾的临时名字，再逐个改到那一集的名字（那一集的基名被占着 —— 同基名任何扩展名的视频、字幕、说明文件 —— 照 `freeLibraryBase` 加序号），写改认后的说明文件；同基名几个视频共用的字幕原处留着，改认的那份复制一份带走（没办成时删掉），删掉的那份不带；删的那几份留在临时名字，整串办成才删，出错倒着改回去；改完照文件夹重新扫描），再一次改完种子目录那几集的记录（`TorrentMediaCacheStorage.changeEpisodeRecords`：先写记录 —— 被认上的照上一环那份的记录、下好的当场就是下好的，一开始那一集改指新文件（这条资源别的集已经下好那个文件时照那条记录带上下好与大小，当场就是下好的，`finishedRecordOf`）—— 都恢复出来了才改元数据与列表；哪一份恢复不出来记录还原、片库改的名改回去，为 `FAILED`），换下来没有记录取着的文件丢数据。那一集原来那份没下完的丢掉（`dropped`），别的资源的那几份不动。断电、拔盘留下的临时名字的文件扫描不认，不另清。
  「本机有没有这条资源的一份」照种子认（`download/SameTorrentCopies.kt`）：`isSameResource` 同一个资源编号或同一个种子（`torrentHashOf`，几个站列出的同一个种子编号不同；认不出种子的只照编号）；`localCopyOf(media, subjectId, episodeId)` 这一集本机这条资源的那一份（先照编号再照种子），`localCopyKeyOf` 给它的身份，`localCopiesOf` 这一集本机的每一份（更换资源列表照它补这次没查到的那几行，`origin` 是当初那条资源）。只改「是不是同一条」：每一份下载的身份照旧是它自己的编号，改记录、丢数据照那一份自己的种子文件夹办 —— 种子文件夹名取自种子链接编码后的哈希（`getSaveDirForTorrent`），两个站给的链接写法不同就是两个文件夹、数据不共用。所以长按别的站那一行认出本机那份取的文件、在那一行上换文件改的是本机那一份；认集里某一集的那份在同一个种子的别的文件夹里时照问它，认给它的照原来那份的编号记（`EpisodeRecordChange.origin`），它那份记录去掉；链里已经有主的文件（`claimed`）与改取的（`incoming`）只对同一个文件夹里的算数。
  一份此刻取的种子里的文件与它下完没有：`copyFileStateOf(key)`（`download/CopyFileState.kt`，给 `CopyFileState(path, downloaded)`）—— BT 缓存照记录的路径，下完照记录的完成标记，或打开的正是那个文件、照下载进度报下完了（做种没结束也算）；片库照搬进来时记下的路径，算下完；网盘、认不出的为 null。下载监督照它给钉了文件的请求那几集的各份填 `SupervisedDownload.file`，订阅照它认你指定的文件到手没有（E7、R6.1a，`pinnedFileHere`）。
  长按列表里本机那一份取的哪个文件（`TorrentFileSource.copyFileOf`）：BT 缓存照记录；搬进片库的照搬进来时记下的路径（`libraryPathInTorrentOf`）；没记的（片库里原有的、外面放进去的）认不出，不标。同一条资源正在取时后来要的等那一次、不另开会话（按资源 `shareIn`，等的都走了再过 `LINGER` 2 秒停下、收会话）。
- `HttpStreamingMediaResolver`：解析直接 HTTP 流媒体文件。
- `ApiVideoMediaResolver`：解析 `WebVideo.isResolvedByApi` 的资源，向产生它的数据源
  （`ApiVideoResolver`，目前是 `JsonApiMediaSource`）当场签发播放地址，不打开页面。
- 平台 web resolver：
    - Android：`AndroidWebMediaResolver`
    - Desktop：`DesktopWebMediaResolver`
    - Apple/iOS：`IosWebMediaResolver`

### Web 播放的重要细节

- `ResourceLocation.WebVideo` 不能直接播放。`apiParameters` 为 `null` 时由平台 web resolver 打开页面拦截；
  非 `null` 时由 `ApiVideoMediaResolver` 向数据源签发。
- 平台 web resolver 通过 `MediaSourceManager.webVideoMatcherLoader` 加载数据源提供的
  `WebVideoMatcher`。
- 对于 Selector 数据源，matcher 来自 `SelectorMediaSource.matcher`，它使用配置的正则/Cookie
  提取最终的流 URL 和请求头。
