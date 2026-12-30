# 手机遥控电视

手机或平板 (触屏的手机版与平板版界面; 下文的「手机」都含平板) 扫电视上 Web 控制台的二维码连上那台电视, 打开「播放到电视」后: 手机上照常逛首页、详情、选集,
点播放时让电视播那一集, 手机的播放页照旧 (进度条、播放暂停、倍速、选集、双击快进退、长按倍速、右边上下滑调音量), 只是画面在电视上,
播放器的状态读自电视、操作发给电视。通知栏 / 锁屏 (安卓) 与控制中心 (iPhone) 里也能控制电视, 拖进度条就是拖电视的进度。
以电视为准, 同网页控制台「电视播什么就是什么」: 电视换了集、换了番 (电视上点的、控制台上换的、自动连播), 手机的播放页、小窗、系统媒体控件跟着换;
手机上点开别的番播放, 电视跟着换。
没有新的协议: 手机走的就是网页版控制台那一套局域网接口, 只多了「播某一集」与一个长轮询。

## 代码地图

| 位置 | 职责 |
|---|---|
| `app-data/.../domain/tvremote/TvRemoteLink.kt` | 连着哪台电视 (`TvRemoteTarget`: 控制台地址 + 「播放到电视」开没开), 存在数据目录的 `tv-remote.json`, 跟设备走不分用户; 共用一个不带应用代理设置的局域网 HTTP 客户端 |
| `app-data/.../domain/tvremote/TvRemoteConsole.kt` | 一台电视的控制台: 读播放状态 (第一次 `api/player`, 之后长轮询 `api/player/wait`) 拆成 `TvPlayerSnapshot`; 发操作 (`api/player/control`、`api/player/play`、弹幕开关) |
| `app-data/.../domain/tvremote/TvRemotePlayer.kt` | 接到电视上的 `MediampPlayer`, 与电视的音量, 见下 |
| `app-data/.../domain/tvremote/TvRemoteTracks.kt` | 遥控播放器的字幕轨与音轨 (照电视的, 选了发给电视) |
| `app-data/.../domain/tvremote/TvRemoteSession.kt` | 播放页在遥控模式下换掉的三样 (播放器、扩展、查询会话) 与扩展 `TvRemoteExtension` |
| `app-data/.../domain/tvremote/TvRemoteNowPlaying.kt` | 此刻接着电视的播放器, 系统媒体控件跟着它 |
| `app-data/.../domain/tvremote/TvRemoteHandoff.kt` | 开着播放页切换「播放到电视」时旧页把进度交给新页, 见「中途切换」 |
| `app-data/.../domain/tvremote/TvCastSource.kt` | 叫电视播时带上手机上这部番记住的来源, 电视自己没记过时照它找, 见「带上手机记住的来源」 |
| `app-data/.../domain/tvremote/TvDownloads.kt`、`TvDownloadsMediaSource.kt`、`TvDownloadedMedia.kt`、`TvDownloadSelection.kt`、`TvDownloadsMediaResolver.kt` | 配对的电视、手机、平板当数据源: 两边共用的写法与请求、数据源、资源长什么样与选源时怎么看它、选源时先选它的那一步、起播时取地址, 见「从电视播下好的文件」 |
| `ui-tv/src/androidMain/.../ui/remote/RemotePhoneLibrary.kt` | 给文件的那一边 (电视、安卓手机与平板): 列出下好的文件、把文件发过去, 见「从电视播下好的文件」 |
| `app-data/.../domain/tvremote/TvRemoteStop.kt` | 切走时让原来那台电视停下手机刚才那一集, 见「中途切换」 |
| `app-data/.../domain/tvremote/TvRemoteWatch.kt` | 手机上没有接电视的播放器时读电视、电视在播就报出那一集让手机跟上; 手机上「关闭」时关掉电视上的播放器, 见「常驻条与动作面板跟着电视」 |
| `app-data/.../domain/tvremote/TvRemoteRediscovery.kt` | 电视换了 IP 时在局域网里找回它 (广播、扫网段, 按设备编号认、用 token 验), 见「电视换了 IP」; 与电视那边共用的约定 (`TvRemoteDiscoveryProtocol.kt`) 与电视那一头 (`ui-tv/.../ui/remote/TvRemoteDiscovery.kt`) 见 [tv-rediscovery.md](tv-rediscovery.md) |
| `app-data/.../domain/tvremote/TvRemoteNearby.kt` | 附近的电视: 在局域网广播里找 Izuko、第一次连接 (输电视上显示的配对码, 拿到控制台地址), 见「附近的设备」; 电视那一头见 [tv-rediscovery.md](tv-rediscovery.md) |
| `ui-tv/.../ui/main/TouchPhoneNearbyTv.kt` | 「电视」面板里「附近的设备」那一段与连接时输配对码的弹窗 |
| `app-platform/.../platform/PlatformLocalNetworkAccess.kt` | 系统有没有拦着连局域网 (iPhone、安卓 17 起的「本地网络」权限) 的平台接口 (iPhone 在 `ContentView.swift`, 安卓在 application 的 `AndroidLocalNetworkAccess.kt`), 见「本地网络权限」 |
| `ui-tv/.../ui/main/TouchPhoneLocalNetwork.kt` | 「本地网络」权限被拒时那几处放的「打开设置」 |
| `app-platform/.../platform/PlatformLanServiceBrowser.kt` | 局域网广播查找的平台接口 (安卓 `AndroidLanServiceBrowser`, iPhone 在 `ContentView.swift`) |
| `shared/.../ui/subject/episode/TvRemoteSessionStatus.kt` | 接电视的保留会话在动作面板上的那行状态, 与电视在 `api/player` 的 `session` 里写的码 (两边共用), 见「动作面板」 |
| `application/.../platform/TvRemoteKoin.kt` | 注册 `TvRemoteLink` (启动就读出连着的电视) |
| `ui-tv/.../ui/main/TouchPhoneRemote.kt` | 手机动作面板里「播放到电视」那一行与连接电视的全屏页 (扫码 / 输入控制台地址) |
| `app-data/.../domain/tvremote/TvAppState.kt` | 电视上 Izuko 在不在前台、「从手机打开 Izuko」开没开、启动二维码弹窗开着没有 (`api/notice` 拆出来的), 与二维码弹窗在手机上怎么处理 (`TvLaunchQrMode`), 见「电视在不在前台」 |
| `ui-tv/.../ui/main/TouchPhoneTvFront.kt` | 「打开 Izuko」那颗按钮 (三态) 与它的弹框、动作面板顶上那一行、底栏上方的二维码横幅, 见「电视在不在前台」 |
| `ui-tv/.../ui/main/TouchPhoneTvPage.kt` | 「电视」面板 (手机上从底下升起, 平板上居中): 当前电视、电视的通知 (翻到「全部通知」与某一条的说明)、「播放到电视」开关、Web 控制台、同步、断开、绑定过的电视 (点了换过去、删掉)、附近的电视、扫码添加, 见「连接」 |
| `ui-tv/.../ui/main/TouchTvButton.kt` | 头像旁边的「电视」按钮 (手机顶上那一行、平板侧边栏) 与它打开的那一份「电视」面板 (`TouchTvPanel`) |
| `ui-tv/.../ui/debugconsole/DebugConsoleTv.kt`、`DebugConsoleUi.kt` | iPhone / iPad debug 包调试接口里的电视与界面操作, 见「调试」 |
| `ui-tv/.../ui/main/TouchTvPanelNotices.kt` | 「电视」面板里电视的通知; 数据在 `app-data/.../domain/tvremote/TvRemoteNotices.kt`, 规则见 [notices.md](notices.md) 的「配对的手机与平板」 |
| `app-data/.../domain/tvremote/TvRemoteSync.kt` | 连上电视时同步 (手机这一头): 什么时候同步、同步哪几项、重试、「电视」面板里那一行的状态, 见「连上电视时同步」; 两边共用的部分与电视那一头见 tv-sync.md |
| `ui-tv/.../ui/main/TouchPhoneTvSync.kt`、`TouchTvSyncPage.kt`、`TouchTvSyncConflictsPage.kt` | 「电视」面板里「与其他设备同步」那一行; 点开的那一页: 勾选同步哪几项; 再下一页: 两边不一样的用哪边的 (两边各是什么怎么写在 `TouchTvSyncConflicts.kt`) |
| `ui-tv/.../ui/subscription/touch/TouchSubscriptionTvCancel.kt` | 手机上取消订阅、而电视上开着这一部的自动下载时先问的一句, 见「连上电视时同步」 |
| `ui-tv/.../ui/main/TouchPhoneWebConsolePage.kt` | 在应用里打开当前这台电视的 Web 控制台 (`NavRoutes.TvWebConsole`; 网页视图安卓 WebView、iOS WKWebView), 见「应用里的 Web 控制台」 |
| `ui-tv/src/androidMain/.../ui/remote/RemoteEmbed.kt` | 电视那边: 控制台网页的内嵌模式 (地址带 `embed=app` 时不画标题行与二维码横条) |
| `ui-tv/.../subject/episode/tv/remote/TvRemoteVideo.kt` | 遥控模式的视频框 (这一集的剧照, 正中写电视此刻的情况) 与音量手势 |
| `ui-tv/.../subject/episode/tv/remote/TvRemoteCastButton.kt` | 触屏 (手机与平板) 播放页右上角的投屏按钮: 点了开「电视」面板 (拨的是「播放到电视」那个开关、换电视), 见「中途切换」 |
| `ui-tv/.../subject/episode/tv/remote/TvRemoteCastPanel.kt` | 播放页里开的「电视」面板画在哪 (`LocalEpisodeScreenOverlay`): 拨开关、换电视时播放页重建, 面板照样开着 |
| `ui-tv/.../subject/episode/tv/remote/TvRemoteDetailsEntries.kt` | 触屏详情页上的两处: 手机右上角的投屏 (绑定过电视才有, 点了开「电视」面板), 与开着「播放到电视」时手机、平板播放键的文字 |
| `ui-tv/.../subject/episode/tv/remote/TvRemoteSourcePanel.kt` | 遥控模式的「当前数据源」卡片与「选择数据源」面板 (同本机那个面板, 数据与操作照电视, 见下) |
| `ui-tv/.../subject/episode/tv/remote/TvRemoteSourcesCodec.kt` | 选源面板的数据 (候选、排除原因、各数据源状态、正在播的那条) 在电视与手机之间的写法, 两边共用 |
| `ui-tv/.../subject/episode/tv/remote/TvRemoteSourceActions.kt` | 选源面板里替电视做的: 改搜索词、登录电视的网盘、排除字幕组 |
| `ui-tv/.../subject/episode/tv/remote/TvRemoteDriveDialogs.kt` | 选源面板里的「添加网盘分享」「从网盘选择」, 做的是电视那边的 |
| `ui-tv/.../subject/episode/tv/remote/TvRemoteDanmaku.kt` | 发弹幕发给电视 |
| `ui-tv/.../subject/episode/tv/remote/TvRemoteManualBrowse.kt` | 遥控模式的手动查找: 数据源是电视的, 见「选择数据源」; 下载页挑资源时也用它 |
| `ui-tv/.../subject/episode/tv/remote/TvRemoteDownloadsPage.kt` | 投屏时的下载页 (`NavRoutes.TvSubjectCaches`), 数据与操作在 `TvRemoteDownloadsClient`, 两边共用的写法在 `TvRemoteDownloadsCodec`, 见「电视上的下载」 |
| `ui-tv/src/androidMain/.../ui/remote/RemotePhoneDownloads.kt` | 电视那边: 给手机的下载页 (`api/phone/downloads`), 见「电视上的下载」 |
| `ui-tv/.../subject/episode/tv/remote/TvRemoteShareLinks.kt` | 「外部链接」菜单要的链接: 投屏时是电视正在播的那条 |
| `ui-tv/.../subject/episode/tv/remote/TvRemoteOpenDetails.kt` | 播放页「详情」面板底部那颗按钮: 投屏时在电视上打开详情页 |
| `ui-foundation/.../lan/QrCodeScanner.android.kt` | 安卓的相机扫码 (CameraX + zxing); iOS 的在 `QrCodeScanner.ios.kt` |
| `app/android/src/izukoTv/.../tv/TvRemoteMediaService.kt` | 安卓的系统媒体控件: 媒体播放类前台服务 + MediaSession + 媒体通知 |
| `application/src/iosMain/.../ios/IosTvRemoteNowPlaying.kt` | iPhone 的控制中心与锁屏控件 (系统控件的公共部分见 `IosNowPlayingControls`) |
| `app-data/.../domain/tvremote/TvRemoteNowPlayingCard.kt` | 系统媒体控件上写哪一集 (番名、集) 与封面, 两个平台共用; 封面也给应用内小窗 |
| `shared/.../ui/subject/episode/TvRemoteFollow.kt` | 电视换了番时把手机的播放页 / 保留会话换过去 (挂在 `AniAppContent`) |
| `ui-tv/src/androidMain/.../remote/RemotePhonePlayback.kt` | 电视那边: 「播某部某集」(`api/player/play`)、长轮询 (`api/player/wait`)、播放状态里给手机的几项 |

## 播放页怎么接到电视

`EpisodeViewModel` 建的时候问 `TvRemoteSession.open` (连着电视且开着「播放到电视」才不是 null), 换掉三样, 其余 (剧集列表、详情、评论、
收藏、选集) 照旧用手机自己的数据:

- **播放器** = `TvRemotePlayer`。一直读着电视的播放状态 (见「读状态」), 两次之间按倍速往前推进度; 播放 / 暂停 / 跳转 / 倍速
  发给电视, 发出去那一刻界面就按新状态画, 电视跟上来之前的那几次读数里这一项不采信 (最多 3 秒, 跳转 5 秒)。电视在播的不是播放页这一集
  (还在换过来、叫电视播这一集没换成、不在播放页) 时当作什么也没在播, 进度条不画别人的进度; 这时按播放 (播放页、小窗、系统媒体控件都一样)
  是让电视播这一集 (同视频框「在电视上播放此集」), 暂停、跳转、倍速不发 (会作用到电视上别的东西)。
  `setMediaData` 不接, `stopPlayback` 只清本地: 换集、退出播放页都不让电视停。
  播放页换了一集 (`endSwitch`) 时进度清零、没跟上的跳转作废, 电视播起这一集读到它的进度之前一直是 0; 连着三次读不到电视 (断电、断网) 时进度停在最后一次读到的位置,
  不再按倍速往前推, 电视回来后下一次读数接上。这两条都是为了交出去的进度 (见「中途切换」) 只是电视确实播到的地方。
- **扩展** 只有 `TvRemoteExtension`: 每一集开始时, 电视不在播这一集就让它播 (`api/player/play`, 电视前台就是这部时就地换集);
  电视上这一集只是退出播放页后留着的后台会话 (`api/player` 的 `background`) 也叫一次, 电视把播放页打开接着放;
  手机上回到保留着的这一页 (动作面板的播放卡片、小窗展开) 时同样 (`TvRemoteHandoffEffect` → `TvRemotePlayer.bringBackIfLeft`, 点开一次只拉一次);
  用户没点播放的不叫, 见「没点播放就不叫电视播」;
  叫的时候连不上 (电视睡着、电视上的 Izuko 退到后台) 就等连上了再叫 (点了之后 1 分钟内), 不跟着电视原来在播的那一集走; 读得到电视、只是叫它播一直出错
  (电视回了错、回的读不懂) 时隔 2、4、6 秒再叫, 4 次不成就不叫了 (同电视拒了, 视频框上点「在电视上播放此集」再叫); 电视换过来以后,
  电视再换到别的 (电视上按了下一集、自动连播、网页控制台上换的、在电视上另点了一部、系统媒体控件上按了上一集 / 下一集) 手机跟过去
  (`awaitTvMovedAway`): 这部番的另一集就地换集; 别的番报给播放器 (`TvRemotePlayer.tvMovedTo`), 由 `TvRemoteFollowEffect` 换页 —— 手机开着播放页时
  退掉这一页、开电视在播的那一页 (返回回到进播放页之前那一页), 不在播放页 (小窗、动作面板的保留会话) 时把保留会话换成那一集 (同「在后台准备」)。
  叫电视播这一集却没换成、电视还停在原来那一样上时不跟回去 (不然刚点开的一集马上被拽回去), 电视换到别的 (含先退出播放页再播回它) 才跟。
  播放页上调的倍速、切的弹幕开关发给电视; 这一集的番名与集交给播放器 (`TvRemotePlayer.setPageLabel`, 电视上什么也没在播时系统媒体控件写它)。
  弹幕开关只把开页之后在手机上切的那一下发过去, 不拿手机的设置去改电视原来的, 也不拿电视的去改手机的。
  选源、记进度、标看过、自动连播、失败换源都是电视的事, 手机上不做; 叫电视播时只带上手机上记住的来源, 见「带上手机记住的来源」。
- **查询会话** 是空的 (不查任何数据源): 选源在电视上。

手机上叫电视播一集之后, 电视换过来之前还报着原来那一集, 或者一时报没有播放页: 这两种都当作还在换 (`TvRemotePlayer.awaitingSwitch`, 比的是叫的那一刻电视在播的那一集),
视频框写「正在电视上开始播放…」, 最多 20 秒; 读到的是第三样, 才写电视在播别的。

播放页换集时 `EpisodeFetchSelectPlayState.switchEpisode` 会先暂停播放器再换, 那一下不发给电视 (`TvRemotePlayer.beginSwitch`):
跟着电视换集时电视已经在播新的一集了; 手机上换集时电视收到新的一集自己会接着播。
播放页离开前台、应用退到后台时的自动暂停 (`EpisodePage` 的 AutoPauseEffect、`RetainedPlaybackSessionHolder`) 在遥控模式下不做。

`TvEpisodeScreen` 在遥控模式下不放本机的视频面 (安卓的视频面要的是 ExoPlayer)、不画弹幕、不进画中画、不管「打开时先不播放」,
加载提示那一格换成 `tvRemoteVideoStatus` (连不上 / 电视上没在显示 Izuko / 准备中 / 加载失败 / 在播 / 电视退出了播放页 / 电视在播别的;
没在显示 Izuko 时给「打开 Izuko」(见「电视在不在前台」), 后两种给一颗「在电视上播放此集」, 退出播放页时按它电视把播放页打开)。电视退出了播放页时在手机上按播放, 先让电视把播放页打开 (`TvRemotePlayer.setPlayWhenReady`):
后台会话不在电视眼前, 按了播放电视那边马上又按回暂停。
「当前数据源」卡片换成电视选中的那个 (`tvRemoteSourceSummary`), 全屏时右上的数据源按钮也照电视的写; 源的图标经电视的 `api/source-icon` 取 (同网页版控制台);
连不上电视或电视太旧、又没有选好的源可写时这张卡片不画。

### 没点播放就不叫电视播

手机这头只有用户点出来的播放才叫电视播: 点开播放页、在播放页里换集、按播放键、在播放页或小窗上切换「播放到电视」/ 换电视。别的时候接电视的播放器只读电视
(`TvRemotePlayer.markFollowOnly`: 电视在播什么就跟什么, 没在播时视频框给「在电视上播放此集」):

- 进程被系统回收后恢复出来的播放页、从别的页退回来时会话已经没了的播放页 (`PlayerPageState.onCreatePlayer` 照点开的编号认, → `TvRemoteHandoff.followNext`)。
  存着的「播放到电视」读完之前不建播放页 (`rememberTvRemoteReady`), 不会先在手机上播一下、再当成切换到电视。
- 跟着电视换过去的一集或另一部 (电视刚换过去又退出播放页时, 不能把它拉回来)。
- 界面重建 (深浅色、分屏)、从别的页退回来: 不把退出了播放页的电视拉回来。
- 点播放时连不上电视, 过了 1 分钟才连上 (`PLAY_WISH_KEEP`): 不补叫。用墙上时钟算 —— iPhone 锁屏后应用被挂起, 协程里的计时跟着停。
- 切换到电视后应用被挂起, 回来时离切换已经很久: 不把电视拽回当时交过去的位置。

### 选择数据源

遥控模式的「选择数据源」面板与本机的是同一个界面 (`TabletSourcePanelContent`), 只是喂的数据与操作不同 (`TabletSourcePanelModel`):
本机的照这台设备的选源器; 遥控的照电视 —— 面板开着期间每秒读一次 `api/player/sources` (没变电视只回 `same`), 由 `TvRemoteSourcesCodec`
读回 `MaybeExcludedMedia` (资源按 `DefaultMedia` 传, 排除原因与匹配情况照原样) 与 `MediaSourceResultPresentation` (各源查得怎样),
于是分段、简单 / 详细模式、筛选、显示已排除的、胶囊上的状态 (含「未登录」「要验证」) 都与本机一样。操作都做在电视上 (网页版控制台能做的):

- 点一条换源 (`api/player/select`)、完整搜索、重新搜索、重试一个源 (`api/player/sources/restart`);
- 改搜索词: 同本机的弹窗 (`TabletKeywordsDialog`), 名字与集数取电视此刻的查询条件, 改好发 `api/player/request`, 电视用的不是默认条件时能恢复;
- 登录电视的网盘: 扫码登录的让电视开一轮扫码 (`api/drive/qr/start`), 每秒读 `api/drives` 里这个网盘的 `qr`, 用设置页同一个扫码弹窗画
  (码给别的手机扫, 或点码在这台手机上唤起网盘 App 确认), 成功后这些源重查; 账号密码登录的打开电视控制台数据源标签的本地页;
- 人机验证: 让电视打开验证页 (`api/player/sources/captcha`), 要在电视上做;
- 数据源设置: 在浏览器里打开电视控制台的数据源标签;
- 添加网盘分享、从网盘挑: 同本机那两个弹窗的界面 (`TabletShareAddFrame` / `TabletDrivePickFrame`), 做的是电视的
  (`api/player/shares*`、`api/player/drive*`; 网盘目录经 `DriveBrowserSource` 读电视的); 加分享、删分享、播分享里的文件、指定文件 / 文件夹、挂字幕
  都带上手机这一页的番与集 (`pageSubject` / `pageEpisode`, 见下面手动查找那条), 电视此刻不在这一集时不做 (`RemotePhonePage`, 回「不是这一集」);
- 长按一条: 在电视上缓存它、在手机上打开它的链接、把字幕组加进电视设置里的排除列表 (读 `api/settings` 的 `forms` 里 `excludedAlliances`
  那张一行一条的表单, 加在末尾经 `api/settings/form/save` 存回去, 已有的照留; 已经在里面就不存; 连不上、电视没存下都提示一句);
- 手动查找: 同本机的手动查找页 (`TabletManualBrowse`, 状态是上游的 `ManualBrowseState`), 状态换成 `TvRemoteManualBrowse` 那一份 (`TabletManualSearchPanel` 里一行):
  给 `ManualBrowseState` 的每个源都是电视上的一个能浏览的源 (`api/player/manual/sources`, 默认选哪个、「记住选择」开没开照电视的手动查找页),
  搜、打开条目问电视 (`api/player/manual/search`、`browse`); 点一集时手机上只生成占位资源、记下点的是哪一项, 发给电视
  (`api/player/manual/play`), 电视用自己的源生成资源, 照它的手动查找页那样播 (`EpisodeViewModel.playBrowsedMedia`, 「记住选择」开着时记下)。
  当前集 (默认搜索词、预选哪一集) 照手机这一页的。网页版控制台没有这一项。
  点一集与改「记住选择」(`api/player/manual/remember`) 都带上手机播放页的番与剧集编号 (`pageSubject` / `pageEpisode`, `TvRemotePlayer.pageFields`,
  手机还不知道时不带): 电视此刻不在这一集 (手机叫电视换了番、电视还没换过去) 时不动, 回「不是这一集」, 手机上点的不记到电视那一部上。
  按剧集编号比, 不比搜索用的集号 (那个能在控制台上改, 搜拆分季时就不是这一集的号)。电视在播放页的主线程上换资源前再核对一次, 换好了才回手机
  (排到主线程时已经换了集就回「不是这一集」)。

### 播放页上的其它入口

遥控模式下播放页上的每个入口要么作用在电视上, 要么不放:

- 作用在电视上: 播放暂停、从头开始、拖进度、点进度条两端的时间输入要跳到哪 (`TabletJumpToTimeDialog`)、双击快进退、跳过 OP、长按倍速、倍速、下一集与选集、弹幕开关、音量 (见「音量」)、
  字幕轨与音轨 (`TvRemoteTracks`: 候选与选中照 `api/player` 的 `tracks`, 选一条发 `api/player/track`, 电视拒了退回电视的)、
  发弹幕 (`api/player/danmaku/send`: 电视按它的进度、用它匹配的弹幕库发, 马上画在电视上; 只发文字, 颜色与位置是电视的默认, 输入框里不出「弹幕样式」)。
- 样子与位置同本机、数据和操作都是电视的 (`ui/subject/episode/tv/remote/`, 接口同网页版控制台):
  - 弹幕面板 (`TvRemoteDanmakuPanel`): 电视这一集的弹幕来源 (`api/player` 的 `danmaku`, 见 `TvDanmakuState`), 开关、时间偏移、重新匹配
    (同一个 `MatchingDanmakuDialog`, 搜作品、列剧集、换上都由电视做, 见 `TvRemoteDanmakuMatcher`) 与栏顶的「导入」(`TabletDanmakuImportDialog`,
    往哪里导入由 `DanmakuImportTarget` 定: 本机的这一集或电视的; 文件从手机传过去)。只管来源, 不列弹幕, 也不改电视的弹幕设置。改了先照改完的样子画, 电视回的对上了就照电视的。
  - 播放信息 (`tvRemotePlayerStats`): ⋮ 里同一个开关、同一块悬浮层, 开着期间每秒读一次 `api/player?stats=1` (电视有人读才采集)。
  - 一起看: 视频下面那一排、全屏的 ⋮、画面右上的「一起看 · N 人」(人数是 `api/player` 的 `together`), 打开的是同一个弹窗,
    操作电视的房间, 标题下面写明「用于电视「名字」」(平时操作这台设备自己的房间, 不写; `openTogether`; 弹窗经 `TogetherRoomControl` 操作, 本机的是 `LocalTogetherRoomControl`, 电视的是 `TvRemoteTogetherControl`,
    开着期间每秒读一次 `api/together`)。电视的房间不画二维码, 成员名单里电视写「此电视」; 最近的房间不带密码, 由电视用记下的进。
    播放页以外的入口 (手机的账户面板、详情页的「更多」、动作面板) 开着「播放到电视」时同样是电视的房间。
  - 截图 (`takeTvScreenshot`): 全屏时同一颗按钮, 电视截 (`api/player/screenshot`), 手机把画面与字幕两层叠成一张存进相册, 弹幕不叠。
    iPhone / iPad 本机播放截不了图, 遥控时有这颗。
  - 外部链接 (`playbackShareData`): 视频下面那一排与全屏的 ⋮ 里同一个菜单, 列的是电视正在播的那条。来源网页从 `api/player` 的候选列表里
    选中的那一项取, 播放地址 (视频流、种子) 是 `api/player` 的 `download`; 只有在电视上才打得开的地址 (电视存储里的文件、电视本机的转发) 不给,
    1.1.0-alpha02 及更早的电视也不给, 菜单里就只有来源网页那两项。
  - 下载: 视频下面那一排同一颗按钮, 打开电视上这部番的下载 (见「电视上的下载」)。
  - 「详情」面板底部那颗按钮写「在电视上打开详情页」(`rememberOpenFullDetails`, 发 `api/player/details`): 电视的详情页盖在播放页上面, 按返回回到播放页。
    面板里的标签、角色等照旧在手机上打开。
- 不放 (都是这台设备的): 左边调亮度、拖动预览画面、⋮ 里的画面比例 / 更多播放设置。
- 照旧是手机自己的 (不属于播放): 详情、评论、收藏、剧集列表、推荐。
- 触屏 (手机与平板) 画面右上角一颗投屏 (`TvRemoteCastButton`, 横屏全屏时也在; 遥控器用的电视界面不放): 点了开「电视」面板 (当前电视与「播放到电视」开关、
  绑定过的电视点一台换过去、扫码添加); 开着「播放到电视」时图标亮着 (主题色)。本机播与遥控时都在, 切换照下面「中途切换」。
- 手机详情页 (`TvRemoteDetailsEntries`, 平板没有这颗): 右上角一颗投屏, 与左上角的返回对称 (同一行、同样大小; iOS 上圆形半透明底),
  绑定过电视才有 (没绑定过的从头像旁边的「电视」添加), 点了开「电视」面板, 开着「播放到电视」时亮着。
- 手机与平板的详情页 (`TouchDetailsPlayButton`): 开着「播放到电视」时播放键
  写「在电视上播放 N」、图标换成投屏, 不写本机看到哪、不铺看过的那截 (电视按它自己的记录接着播); 要播的那一集不在分集列表里时只写「在电视上播放」。
- 离开播放页缩下来的应用内小窗 (`TouchMiniPlayer`) 照常出现, 画面那块画封面 (同系统媒体控件那张, 见「系统媒体控件」) 与电视此刻的情况 (`TvRemoteMiniVideo`, 同动作面板这张卡的那行状态: 在播这一集、查源 / 缓冲时转圈、在播别的、退出了播放页、连不上;
  小窗按本机播放器状态转的那个圈遥控时不画), 播放暂停、快退、展开都发给电视;
  × 只收起手机上的小窗, 不给电视发任何操作 (电视照样播), 会话留着; 关掉电视上的播放器是「关闭」(见「常驻条与动作面板跟着电视」)。
  跟着电视建的会话 (`BackgroundStart.Follow`) 不弹小窗, 手机上按了播放或进过播放页之后照常。iPhone 的系统画中画要视频图层, 遥控时不接。

### 电视上的下载

投屏时播放页的「下载」打开 `TvRemoteDownloadsPage`: 界面是手机自己的下载页 (`SubjectDownloadsPage`) 与挑资源、选集那两步
(`TabletDownloadSourceContent` / `TabletDownloadEpisodePage`), 数据与操作都是电视的, 标题前面写「电视上的下载」。

- **电视那边**每个打开的手机下载页各有一份 `SubjectDownloadsPresenter` (电视自己的下载页也是它), 按手机给的页面编号 (`client`) 区分, 不依赖电视的播放页与前台界面。
  手机读它的界面状态, 操作交给它, 所以能不能下、复用合集、选集、失败的原因、挑过的资源记不记偏好都与在电视上操作一样。
  手机离开这一页 (`close`) 或 3 分钟没来读就关掉: 等着挑资源的那次取消, 已经选定的照常建完。手机开着这一页时 BT 服务先热着 (`RemoteCache.keepServiceWarm`)。
- **读** `POST api/phone/downloads` (`client`, `subject`, 手上的版本 `v` 与 `pv`): `state` 是整页的状态 (`TvRemoteDownloadsCodec`, 没变不带), 在挑资源时另有 `picker`
  (候选与各数据源的写法同选源面板, 再加此刻的查询条件 `request`; 没变只回 `same`)。手机这一页看得见时每秒读一次, 发了操作马上再读。
- **操作** 是 `api/phone/downloads/<动作>`: 加 / 取消 / 选中资源 / 勾好要下的集 / 回到挑资源、暂停 / 继续 / 删除 (单个与全部)、重新搜索、重试一个源、改搜索名、
  人机验证 (开在电视上, 先把 Izuko 叫回前台)。登录网盘与数据源设置同选源面板。
- **手动查找**: 能浏览的源与点一集走 `api/phone/downloads/manual/sources`、`play` (带整条线路, 别的集按位置对上, 选集时可以一并勾), 搜与打开条目同选源面板的 `api/player/manual/search`、`browse`。
- 点下好的一集就播它 (投屏时在电视上播), 开播放页之前先告诉电视 (`TvRemoteDownloadsClient.markPlay` → `api/phone/downloads/play`, 最多等 1 秒):
  电视记成「从下载页点的」(`CachePlayRequests`), 这一集就播那份下载, 同在电视的下载页上点。没有「缓存详情」(那是本机文件的信息)。
- 连不上电视时照「加载失败」画, 手上有的照样列着; 电视太旧时 (见「电视上的 Izuko 太旧」) 整页写一句。

### 带上手机记住的来源

手机、平板叫电视播某一集 (`TvRemotePlayer.askToPlay`) 时, 请求里带上这部番在手机上记住的来源 (播放线索, 见
[media-selector.md](media/media-selector.md)), 不看「设备之间的同步」开没开。电视上怎么用 (`TvCastSource`):

| 电视上这部番 | 从哪里播 |
|---|---|
| 有下载好的这一集 | 播下载好的 |
| 记着自己的来源: 播放线索、手动找到的那一页、记住的源, 或电视上订阅着、版本已经定了 | 照电视自己的, 不换; 手机上刚手动换过也一样 (很多格式只有电视能放) |
| 什么都没记, 有手机上那个数据源 | 顺着手机带来的找这一集; 播起来以后就是电视自己的来源 (选源偏好是 BT、带来的是在线源也一样), 下一集接着用。那个数据源查得慢时最多等 30 秒 (期间不先选别的); 查完了没有这一集、打不开或等满了, 就照电视自己的选源设置选 |
| 什么都没记, 没有那个数据源或把它停用了 (网盘的分享除外, 见下) | 照常选 |

- 数据源的编号各设备不同, 带的时候换成两边都认得出的写法 (`TvSyncSourceKeys`, 同设备之间的同步);
- 手机上只有本机才有的不带: 本地文件夹、已经删掉的数据源;
- 网盘的只带分享链接与文件夹的位置, 不带登录信息, 两边的登录各管各的。分享链接不挑是哪个源找到的: 电视上有同一个网盘的分享搜索源就能打开
  (手机上「我添加的分享」也是), 用的是电视登录的账号。电视没登录那个网盘 (登录的是别的网盘) 时照常选; 自己网盘里的文件夹只有两边是同一个账号才打得开;
- 电视只在内存里留最近一次带来的那一份; 旧版本的电视不认 `source`, 照常选。

### 中途切换

切换「播放到电视」或换了一台电视 (改的都是 `TvRemoteLink`: 动作面板那一行、「电视」面板里的开关 / 换电视 / 断开、播放页右上角的投屏、
iPhone 常驻条上的投屏键与长按菜单里的「电视」, 每一次改动都记一行日志, 只写 IP:端口), 正在播的那一个当场换过去, 进度交过去。「接哪台」用控制台地址表示, 在手机上播是 null:

- 播放页开着: 播放页的会话与 ViewModel 带上此刻接哪台 (`rememberTvRemotePageMode`, `AniAppContent` 里 EpisodeDetail 那一段), 一切换就重建。
  页面内容按 ViewModel 重建 (`EpisodePage` 里的 `key(vm)`), 进度条、弹幕设置等接的都是新的播放器; 「电视」面板 (`LocalEpisodeScreenOverlay`) 在它外面, 照样开着。
  没开保留会话时这一页的 ViewModel 按接哪台各放一份 (`tvRemotePageViewModel`), 换下来的那份等新页建好 (已从它接过进度) 就清掉, 旧播放器随之关掉, 不留到离开播放页。
- 退出播放页后留在后台的会话 (小窗、常驻条、动作面板上的那个): `TvRemoteFollowEffect` 盯着 `TvRemoteLink.target`, 变了就叫
  `RetainedPlaybackSessionHolder.followRemoteMode`: 当前会话跟此刻接哪台对不上、又没有播放页在场时, 当场在后台按新模式重建同一集
  (`startInBackground`), 切换之前在播的照旧播 (`BackgroundStart.Play`), 停着的照旧停着 (`BackgroundStart.Paused`: 回手机的装好不播, 接电视的跳完让电视停下)。两种例外:
  - 只是跟着电视的会话 (`followingQuietly`: 电视上本来就在播, 手机上没按过播放、没打开过播放页) 只在手机上结束: 关投屏时电视照常播, 手机上什么也不起; 换了一台电视时旧的那台照旧, 接着跟新的那台。
  - 停着的会话切到电视、而电视上已经有一集 (播放页或后台会话, 先问一次电视: `TvRemoteWatch.showingOn`): 电视不动, 手机改成跟着它 (`BackgroundStart.Follow`),
    两边是同一集时也不把电视拽到手机的位置。电视上什么也没有、或连不上时照旧交过去。
- 保留会话 (`RetainedPlaybackSessionHolder.openSession`) 不接着用接的不是同一台的那个 (`TvRemoteSession.matchesMode`, 换了电视也算), 旧会话在旧页退场时销毁。
- 在场的播放页登记在 `TvRemoteHandoff` (`TvRemoteHandoffEffect`), 退出播放页后保留在后台的会话被换掉时由 holder 交出 (`TvRemoteHandoff.offer`); 新页建播放器时 (`TvRemoteSession.open`) 拿走同一部番、接的不是同一台的旧页:
  旧页停下 (本机的暂停; 接电视的让那台电视暂停并关掉), 交出在播哪一集、播到哪。接电视的交出它自己认的那一集 (`TvRemotePlayer.page`) 与它的进度, 不照播放页:
  手机上点了下一集、电视还没换过去时退出投屏, 交出的是上一集的位置, 或者 (已换过集) 进度为 0 不交。换电视时就是旧电视暂停、新电视播起这一集后跳过去。
- 让旧电视停下 (`TvRemoteStop`): 先读一下它, 放着的是手机刚才那一集才发暂停。电视在后台时收到播放器操作会把自己叫到前台, 已经停着的 (退到后台的电视自己会停) 再发只会叫醒不再用的那台;
  同一台电视上装着两个 Izuko 时, 还会把刚接手的那个挤到后台, 它播不起来, 也就跳不到交过来的位置。电视上是别的 (被别处换走了) 不动它。
  手机刚叫电视播这一集、它还在换过来时, 这时发暂停不管用 (它装好以后照样会播): 等它播起来 (最多 20 秒) 再停; 等的时候又切回这台电视就作罢。
  电视已经到了这一集、还在装 (查资源、BT 起得慢) 时一直等到它播起来再停, 最多 3 分钟: 点错了电视马上换一台时, 那台不会过一会儿自己播起来。
- 切到电视: 电视播起这一集 (有了时长, 电视先按它自己的播放记录续播) 后跳到手机播到的位置 (`TvRemoteExtension.jumpToStart`, 离片尾至少留 5 秒),
  跳完照手机上原来的样子: 在播的让电视接着播, 停着的让电视停下; 跳之前在手机上按了播放 / 暂停的照新的来; 30 秒内电视没播起这一集就不跳 (记一行日志)。
- 切回手机: 电视播到的位置写进本机的播放记录, 本机开播时照它续播。电视上在播的接着播 (不算新打开的一集, 「打开时先不播放」不停它),
  停着的装好也停着 (`TvRemoteHandoff.startGate`)。电视正在换集、找源、装载时读到的是停着, 装好自己就会播, 算在播 (`TvRemotePlayer.playingOnTv`)。
- 连着切 (这一头还没播起来就又切走): 交出去的还是当初交给它的那份 —— 电视还没跳到交过去的位置时是 `TvRemotePlayer.startAt`, 手机还没装好时是 `backOnPhone`,
  不会变成对方自己的旧进度, 也不会丢。

iPhone 常驻条上没有会话时那颗播放键 (与海报卡拖到常驻条上松手) 是要播 (`BackgroundStart.Play`), 不是动作面板那种只准备: 收起过的小窗回来;
接电视时电视本来就停在这一集上的 (`TvRemoteExtension` 那边不叫它), 等电视的播放页到了这一集再叫它播 (`TvRemotePlayer.playOnceShown`, 最多 20 秒)。

### 动作面板

接电视的会话也是保留会话 (退出播放页后留在后台, 或在动作面板里点 ▶ 在后台开的), 卡片上那行状态照电视的来 (`tvRemoteSessionStatusFlow`,
`RetainedPlaybackSessionHolder` 第 7 条换成它): 手机这边不查源不加载, 照本机的算法 (`statusOf`) 会一直是「正在查找数据源」。

- 连不上电视: 「无法连接 IP:端口」;
- 电视还没换到这一集: 「正在电视上开始播放…」;
- 电视退出了播放页、这一集留在后台会话里 (后台还在准备时照那一步写): 「电视已退出播放页」;
- 电视在这一集上、报了还没播起来的那一步 (`session` 里的码, 见「电视那边」): 照那一步写, 同电视自己的面板 (查源 9/14、解析、缓冲、等你选源、出错);
- 其余: 「正在电视上播放」(电视播放器出错时「播放出错」)。

「播放到电视」那一行在动作面板最上面 (手机的面板 `TouchPhoneActionPanel`; 平板与电视共用的面板 `TvQuickActionMenu` 只在平板上加这一行, `tvRemote` 由平板外壳给: iPad 的 `TvTouchPageVariants`、安卓平板模式的 `TvPageVariants`), 电视上没在显示 Izuko 时它上面多一行说明与「打开 Izuko」(见「电视在不在前台」)。

### 常驻条与动作面板跟着电视

开着「播放到电视」时手机像开着网页控制台: 常驻条、动作面板、小窗、锁屏 / 控制中心只照电视写, 不会电视在播这一集、手机上写的是另一集。

- 手机上有接电视的播放器 (跟着电视的会话、播放页) 时由它读电视 (见「读状态」); 没有时 (没开过播放、关掉了) 由 `TvRemoteWatch.watch` 读
  (`TvRemoteFollowEffect` 第二段): 应用在前台就一直读 (长轮询, 电视有变化才回; 电视太旧时不跟), 退到后台不读, 回到前台马上补读。
- 电视上有播放器 (播放页, 或退出播放页后留着的后台会话) 而手机上没有会话: 建一个跟着它的会话 (`BackgroundStart.Follow`)。它只读电视、
  第一集开始时不叫电视做任何事 (`TvRemotePlayer.markFollowOnly`; 电视的后台会话也不叫回前台), 不弹小窗; 电视换到别的番时跟着换, 仍不弹。在手机上按了播放、打开过播放页之后同别的接电视的会话。
- 电视上的播放器没了 (这一集在电视上播起来过, 之后 5 秒都没有播放器: 电视上退出播放页又关掉了后台会话) 时, 跟着它的后台会话一起结束
  (`TvRemotePlayer.tvPlayerGone` → `RetainedPlaybackSessionHolder.closeOnPhone`), 手机回到「接下来播放」。播放页开着时那一页照旧, 视频框上可以再叫电视播; 之后退出播放页时电视上还是没有, 退出那一刻结束。
- 电视上什么都没在播时写「接下来播放」, ▶ 是让电视播这一集 (同前)。
- 用户「关闭」会话 (常驻条菜单的「关闭」、动作面板上的 ✕): 电视也关掉播放器 (`TvRemoteWatch.closeOnTv` → `api/player/close`, 带上手机上的这一集), 连同它的后台会话;
  电视此刻播的不是这一集 (两边一时对不上: 电视自己连播了、断网时电视上换了) 时电视不动。刚关掉的那一集不再自动跟回来, 等电视上没了播放器或换了别的一集才重新跟。
  电视没关掉 (拒绝: 不是这一集、播放页没能退出; 连不上) 时这一集照常跟回来 (电视还在放, 手机照实显示),
  并提示一句为什么 (`TvRemoteWatch.closeFailures`, 根部的 `TvRemoteFollowEffect` 收: 拒绝的照电视给的原因, 没给原因时写「电视上的播放没有关掉」)。
  设置里关掉「保留播放会话」只结束手机上的会话, 电视不动。
- 离开播放页、锁屏、手机退到后台都不动电视 (同前)。

### 音量

电视的音量 (电视的系统媒体音量, 按电视的档位) 不当作播放器的音量: 播放页开页时会把手机记的播放器音量套到播放器上, 接上就会改电视的音量。
`TvRemotePlayer.tvVolume` / `setTvVolume` 单独一套, 由两处来调: 画面右边上下滑 (`rememberTvRemoteVolumeLevel`), 安卓上手机的音量键与系统音量条
(媒体通知的 MediaSession 设成远程播放, 同投屏)。拖动时一连串的值只发最新的。

## 读状态

`TvRemoteConsole.player` 读 `api/player` 那一份 (整份状态 + 播放进度; 带上次的 `v`, 整份没变时只回进度那一截)。第一次之后都走长轮询
`api/player/wait`: 电视这边跟手机手上的一样就先不回, 最多 15 秒, 一变就回。「一样」比三样 (见 `RemotePhonePlayback.awaitChange`):
整份状态的版本 `v`、播放状态那几项的指纹 `pk` (播放暂停、缓冲、哪一集、倍速、音量…), 进度 (`pos` = 手机此刻推算的位置, 对不上 2.5 秒以上算电视上拖了进度)。
于是状态一变手机马上知道, 什么都没变时十几秒一个请求 (退到后台时省电)。
请求一律自己看状态码 (`expectSuccess = false`, 应用里的客户端默认 4xx 就抛异常)。

长轮询在电视的控制台服务里占一个处理线程等着, 看门狗把它当长连接 (同发视频文件), 不算卡住、不记慢请求。

## 系统媒体控件

两边的按键与网页控制台的锁屏控件 (`RemoteControlPage` 的 MediaSession) 一样: 播放暂停、快退快进 10 秒、拖进度条, 上一首 / 下一首是上一集 / 下一集
(`TvRemotePlayer.stepEpisode`: 照电视的选集列表 `episodes` 发 `api/player/episode`, 播放页跟着电视换过去; 电视不在这一集上时不发)。

- 安卓 (`TvRemoteMediaService`): 有接着电视的播放器 (`TvRemoteNowPlaying`) 时起一个媒体播放类的前台服务, 带 MediaSession 与媒体通知,
  通知栏 / 快捷设置 / 锁屏的播放控件发给电视。安卓 13 起系统照 MediaSession 画控件, 只认上一首 / 下一首与自定义按钮, 快退快进做成两颗自定义按钮;
  13 以前画通知自己的五颗 (收起时留中间三颗)。前台服务也让应用退到后台时进程不被冻结, 接着读电视。
  只在应用在前台时起 (安卓 12 起后台起不了前台服务); 播放器没了就停。
- iPhone (`IosTvRemoteNowPlaying`): 控制中心与锁屏的「正在播放」+ 远程控制命令。锁屏上有前后跳的键时系统不画上一首 / 下一首, 耳机、车载上照样用得到。
  系统只把正在出声的应用放进控制中心,
  所以这期间循环放一段无声的音频; 应用的音频会话启动时就是「播放」类, Info.plist 里有后台音频, 退到后台也接着放、接着读电视。
  系统按应用此刻在不在出声画播放 / 暂停键, 所以无声音频跟着电视走: 电视暂停它也暂停 (键换成「播放」, 点了发播放), 电视要放 (含缓冲中) 它接着放;
  按控制中心的键时当场跟上。暂停期间退到后台的, 系统过一会儿挂起应用、不再读电视, 按键时系统把应用叫起来处理。
- 两边都写番名、第几集、封面 (`TvRemoteNowPlayingCard`)、进度与倍速, 照电视在播的写 (同网页控制台的锁屏控件):
  - 番名与第几话是电视给的那两行; 封面依次试电视给的候选 (`api/player` 的 `art`: 这一集的剧照, 没有就整部的横屏图,
    经电视的 `api/img` 转发, 手机连不上图床也取得到), 与网页控制台的锁屏控件、播放卡片同一张。电视还没给候选 (第一次被问起时才去查) 先等它 6 秒;
  - 电视上什么也没在播 (不在播放页): 写手机播放页这一集 (按播放就是让电视播它), 番名与集是播放页交过来的;
  - 都取不到时封面用这部番的封面 (同番剧列表那张, 经应用的网络客户端取)。换集时新图到之前留着上一张 (同网页控制台),
    换了番而一张都取不到时不放。NSFW 作品照手机的 NSFW 设置, 不是「显示」就不放 (电视那边照电视的设置, 也不给候选)。
  - 封面一份 (`TvRemotePlayer.nowPlayingArt`) 系统控件与应用内小窗共用, 有人看着时才取; 安卓的解成不大于 512px 的位图 (元数据过 binder, 太大发不出去)。

## 电视那边

- `api/player/play` (`subject`, `episode`, 可以带 `source`): 同播放记录的 ▶ (`TvRemoteControl.playEpisode`), 要电视界面在 (同 `api/history/play`);
  `source` 见「带上手机记住的来源」。
- `api/player/wait`: 同 `api/player`, 多一步 `awaitChange` (见「读状态」)。
- `api/player/sources` (GET, 带 `v`)、`api/player/sources/restart` 与 `api/player/sources/captcha` (POST `id` = 实例 id):
  遥控模式的选源面板 (见「选择数据源」)。选源面板的其余操作用的是网页版控制台原有的接口。
- `api/player/manual/sources` (GET)、`search` / `browse` / `play` / `remember` (POST): 遥控模式的手动查找 (`RemotePhoneManualBrowse`)。
  要人机验证时在电视上打开验证页, 回一句让用户做完再试。
- `api/player` 完整的回包 (不是只回 `same` 的那种) 多给 `device`: 这台电视的名字, 手机「电视」面板用 (`RemotePhonePlayback.deviceName`)。
- `api/player` 的 `playback` 多给 `status` (idle / opening / ready / ended / error)、`playWhenReady`、`buffering`、`subjectId`、`episodeId`、`pk`。
- `api/player` 的 `session` (保留会话进行到哪一步, 给网页的 `kind` / `label` / `text`) 多给码 (`tvRemoteSessionCode`): `code`
  (ready / preparing / buffering / selection / nomedia / player / failed), 准备中另带 `stage` 与查源计数 `finished` / `total` / `found`,
  加载失败另带 `cause`。手机动作面板用 (见「动作面板」); 没有码时, 手机看电视的播放器。
- 播放控制 (`api/player/control`) 照网页版的规矩: Izuko 不在前台时先叫回来 (要开着「切到电视前台」), 叫不回来回原因, 手机上弹出来。
- `api/player/close` (POST, `subject` / `episode`): 手机上「关闭」了跟着电视的会话 (`TvRemoteControl.closePlayer`)。电视此刻播的 (前台播放页, 没有就是后台会话)
  不是这一集时什么都不动, 回「不是这一集」; 是的话在播放页就退出播放页 (连同压在它上面的页面), 等播放页退场、会话留到后台后连后台会话一起关
  (根部登记的 `playbackSessionCloser`, 同动作面板上关掉后台播放); 不把 Izuko 叫到前台。都在主线程上先核对再动手, 关后台会话前再核对一次
  (等播放页退场的这一会儿会话换成了别的一集就不关, 回「不是这一集」), 关完了才回结果 (播放页 3 秒内没退出、会话换了都回没关)。

## 电视在不在前台

电视上的 Izuko 不在前台 (屏保、别的应用、电视睡着而盒子醒着) 时, 播放器操作要先把它叫回来。手机照网页版控制台页顶那一条做, 数据同一份:
`TvRemoteLink.appState` 在有界面看着时每 3 秒读一次连着的那台的 `api/notice` (拆成 `TvAppState`: `away`、「从手机打开 Izuko」开没开 `frontOn`、
授没授权 `frontGranted`、启动二维码弹窗开着没有 `launchDialog`、有没下完的 BT 缓存停着 `cachePending` / `bgRestricted`), 操作后当场再读一次。
连着电视、应用在前台时根部 (`TvRemoteFollowEffect`) 一直订着它, 手机、平板、iPad 哪种布局都一样 (观看数据同步靠它看到电视上新记的, 见「连上电视时同步」); 退到后台就停。

- 「打开 Izuko」分三态 (`TvAppState.frontAction`, 同网页版): 开了也授了权就直接切 (`api/tv/front`, 弹电视给的结果);
  开了没授权说怎么在电视上授权; 没开先问要不要开 (`api/settings/front` on=1), 开了能切就切, 不能就说电视给的下一步。
- 出现在三处: 动作面板「播放到电视」上面一行 (开着「播放到电视」而没在前台时才有)、播放页视频框 (这个播放器接的就是连着的那台时)、
  「电视」面板里电视名字右边 (在前台时变灰)。
- 「从手机打开 Izuko」是电视上的设置 (网页控制台「这台手机」里的那一项), 手机上没有它的开关: 打开「播放到电视」时 (连上一台、换到一台、
  开开关) 那台电视上这一项没开就替它开 (`TvRemoteLink.followFront`), 提示一句, 还差授权时接上电视说的下一步 ——
  开着「播放到电视」就是要电视播, 这一项关着时 Izuko 不在前台, 电视会拒绝手机的播放。只在这几下做, 之后在网页控制台里关掉的不再替它开
  (要播时「打开 Izuko」照三态再问)。
- 电视启动时的二维码弹窗还开着时, 手机底栏上方浮一条 (`TouchPhoneLaunchQrBanner`): 关闭它 (`api/launch-dialog/close`)、收起 (这一次打开不再说)、
  「以后:」每次询问 / 自动关闭 / 保持显示, 记在手机上 (`tv-remote-prefs.json`, 跟设备走); 选过的在「电视」面板里多一行「电视上的二维码」改回来; 自动关闭的看到开着就替电视关掉 (`auto=1`)、不浮这一条, 也不提示 (每次连上都会关一次, 电视上看得见); 手点「关闭」的提示一句以后怎么再叫出来。

## 连上电视时同步

手机与配对过的每台电视 (用户对得上、连得上的) 把各自记的观看数据合到一起 (播放记录、「继续观看」里删掉的番、本地用户的收藏与看过的集、订阅), 播放记录只传变过的;
用户勾选了的话, 弹幕屏蔽词、数据源、选源偏好这些也同步。内容跟着账号走、每台设备各自的勾选、请求与回包、跟电视上哪个用户、合并规则、电视那一头见 [tv-sync.md](tv-sync.md); 这里是手机这一头: 什么时候发起 (`app-data/.../domain/tvremote/TvRemoteSync.kt`)
与「电视」面板里那一行 (`TouchPhoneTvSync.kt`)。

**什么时候** (连着的那台)

| 时机 | 做法 |
|---|---|
| 有了一台连着的电视 (应用启动时读出记着的那台、扫码连上、在「电视」面板里换一台、电视换了 IP 被找回来) | 同步一次 |
| 上一次连不上电视 (电视关着、Izuko 不在)、出了错, 或电视上的 Izuko 太旧 | 还连着这台时隔 1、2、5、10 分钟再试, 之后每 10 分钟试一次, 成了就停 |
| 停在连不上时又读到了电视状态 (电视开了), 或后台要知道电视上是不是同一个人 ([notices.md](notices.md) 6A.4) | 不等上一行的间隔, 马上再试; 这样提前的两次至少隔 1 分钟 (`TvSyncEarlyRetry`) |
| 上一次账号对不上 | 不自己重试 (手机换了用户会重启应用) |
| 手机上登录了、换了 Bangumi 账号 (`TvSyncStore.accountIds`), 或帮对方登录好了 | 马上同步一次 |
| 手机读电视状态时看到电视上换了用户 (`api/notice` 的 `user` 变了) | 马上重新来一次: 是同一个人就同步, 不是就写明对不上 (电视的通知也照它算不算自己的, 见 [notices.md](notices.md)「配对的手机与平板」) |
| 「电视」面板里点「同步」 | 马上同步一次 (正在同步时不另起) |
| 连着 (上一次成了) 时本机的播放记录变了 (存了进度、删了记录: 播放记录仓库的 `onDirtyChanged`, 上游也是接它, 见 `TvSyncEvents`) | 隔 5 秒合成一次 (`LeadingTrailingSyncGate`, 同上游); 「电视」面板那一行不刷成「正在同步」; 不成 (人出门了) 就回到上面重试的节奏 |
| 连着 (上一次成了) 时本机的订阅、或没收藏的作品看过的集变了 (`TvSyncStore.subscriptions` 的 `changes`; 第一次同步成了才开始看) | 同上一行 |
| 连着时电视的播放记录或订阅变了: 应用在前台时一直每 3 秒读一次的 `api/notice` (见「电视在不在前台」) 里 `historyAt` 比上次同步时电视给的 `marker` 新 (`TvRemoteLink.polledAppStates`) | 同上一行 (手机退到后台时不读, 打开后第一次读到就补) |
| 连着时观看数据以外、勾选了的那几项变了: 本机改的 (`TvSyncItems.changedHere`), 电视上改的 (`api/notice` 的 `itemsAt` 比上次读到的 `changedAt` 新) | 同上两行; 只有这时与头几行 (连上、手动) 才读这几项, 光是存了播放进度时不读 |
| 在「与其他设备同步」那一页点「保存并同步」、选了用哪边的 | 马上同步一次 |
| 手机换了用户 | 应用重启, 同「应用启动时」 |

**配对过的别的几台** (`TvRemoteSync.followOthers`, 应用在前台时由界面根部收着): 每分钟读一次它的 `api/notice`, 还没同步过、两边有一边变了、电视上换了用户、点了「同步」或改了勾选时同步;
连不上的隔 1、2、5、10 分钟再试, 只能同步的 iPhone、iPad (`KnownTv.syncOnly`) 每分钟都试。从一台电视同步来的新内容 (记录、设置) 接着给别的几台, 设置变了的提前去 (隔 5 秒), 不等那一分钟。
要用户选用哪边的时只问一台电视的 (先是连着的那台), 选之前这几处不跟别的几台对 (不然就替用户定了), 选过就是账号里的, 别的几台照它。

同一时刻只有一次同步在跑, 每次先同步观看数据以外的 (这台要不要照账号里的加入、对面没勾选哪几项, 都在这一步知道), 再同步观看数据。电视太旧 (没有 `api/sync/items` 或 `api/sync`, 回 404 / 405) 就什么都不同步, 只算不支持同步, 不走 `TvRemoteConsole.outdated` (那会把整个遥控判成太旧, 而同步比遥控晚加)。
发观看记录与收藏之前先核对这个地址上还是那台电视 (`TvRemoteConsole.verifyToken`: 带 token 读 `api/notice`): 只认回成功且正文是电视状态那份 JSON (带 `seq`) 的;
回 404 / 401 / 403 或一张网页都算不是那台 (电视换了 IP, 旧地址上是别的设备), 记作连不上并按设备编号去找回 (见「电视换了 IP」); 其他错误也记作连不上, 稍后再试。

**在手机上取消订阅**: 下次同步时电视也会取消, 没下完的停下删掉。电视上开着自动下载的那几部 (上次同步时电视回的, 记在 `TvSyncPeer.downloading`;
电视没回订阅时留着上次的) 单独取消时先问一句, 写明电视会怎样 (`TouchSubscriptions.setSubscribed` → 根上的 `TouchSubscriptionTvCancelDialog`,
动态的 ⋯、详情页、卡片菜单、「全部订阅」左滑都经它), 确定了才取消; 没开自动下载的照旧直接取消。多选取消本来就问, 说明里加上这一句 (iOS 上是 Swift 那一页自己问,
行里带 `downloadingOnTv`)。安卓平板上取消订阅是电视那套确认 (`TvUnsubscribeConfirmDialog`), 多这一句, 确认在设置里关了就不问。

**从电视同步来的订阅**: 手机、iPad 与选着「播出提醒」的安卓平板上连同系列一起跟 (`SubscriptionFollowSeries.mode`; 选着「跟踪版本」的平板同电视, 在订阅弹窗里勾)。
数据层建好时就设上 (`AniIos`、安卓的 `formFactorFollowSeries`), 因为应用一起来就同步, 比界面早。

**「电视」面板里的一行** (当前电视下面; 没连着电视、但配对过别的设备或被别的设备同步过时单独一块): 「客厅电视：」后面写正在同步 / 已同步 · 时刻 / 没同步的原因 (`tvSyncStatusText`), 右边「同步」。
那台设备上的 Izuko 太旧时写「Izuko 版本过旧，更新后才能同步」。各台分开算, 一台过旧不影响别的。
一方没登录 Bangumi 而能用另一方的账号帮忙登录时写「未同步」, 下面一句「可以登录同一个 Bangumi 账号，点此选择」(见 [tv-sync.md](tv-sync.md)「帮对方登录」); 打开面板时没登录的再看一次, 也问一下连着的那台, 上次同步之后哪边退出了登录也看得出来 (`TvRemoteSync.recheckLogins`)。
状态只在内存里 (应用重启后从第一次同步开始写)。下面有时多一句: 这台设备还没选过同步哪几项 (可以同步更多内容) / 有几处与某台设备不一致要选。

**同步哪几项** (点那一行, 在面板里翻到 `TouchTvSyncPage`): 每一项带勾选框与说明, 改了勾选要点最下面的「保存并同步」才生效, 翻回去就作废; 勾选与存下的不同时按钮上面写着要保存。还没选过时先照账号里最近选的勾着, 账号也没有就照默认的 (网盘登录不勾;
会自动下载的设备不勾订阅), 保存之前实际只同步观看数据。全不勾 = 不同步。勾选只影响这台设备, 对配对过的每一台都一样。帮得上没登录的一方时勾选的头一行是「Bangumi 登录」, 正在登录时那一行转圈; 面板收起了也接着办 (`chooseAndSignIn` 在应用的作用域里)。勾选上面列出配对过的每台设备, 各写各的同步到哪一步了 (文字同上, 版本过旧写在过旧的那台下面)。账号第一次开启、两边都改过又不一样、不知道哪边后改的: 最上面一行「有 N 处与「客厅电视」不一致 ›」, 点开下一页 (`TouchTvSyncConflictsPage`) 逐处选用此设备的还是对方设备的, 也能全部用一边的,
点「保存并同步」照选的写到另一边, 没选的照旧列着。每处写出两边各是什么 (开关、数字、自己写的词; 数据源的先后写从哪里开始不一样); 选项的代号、登录信息不写, 只写名字。
选的只在内存里, 应用重启后第一次同步会再问。

日志: 每次同步一行 (全部还是只传变过的、发了几条、电视收了几条、回了几条、合进来几条、结果或原因), 不写记录内容。

## 从电视播下好的文件

配对过的每台电视 (只能同步的 iPhone、iPad 不算) 同时是手机的一个数据源, 名字就是那台电视的名字: 手机自己播某一集 (没开「播放到电视」) 时,
顺便问一声各台电视有没有下好这一集, 有就直接从电视取原文件播, 不用再找网上的资源。电视只发文件, 不解码、不转码、不换封装, 电视上照样能同时播别的。

反过来也一样: 连过电视的安卓手机、平板也是那台电视的数据源; 手机与平板之间配对过的安卓设备互相都是。两个方向用同一套接口与代码,
下面以手机从电视播为例, 差别见「电视怎么用手机、平板下好的」。iPhone、iPad 只能从别的设备播, 不能给别的设备播: 它们没有 Web 控制台, 退到后台就连不上。

**电视给什么** (`RemotePhoneLibrary`)

- `POST api/phone/library` (`subject`): 这一部下好的每一集 (`TvDownloads`: 标题、集、大小、画质与字幕语言、外挂字幕、取文件的相对地址)。
  只列下完、文件还在、盘接着的; 没合并成一个文件的 m3u8 不列。
- 取文件: `http://IP:端口/<取文件的口令>/v/<编号>/<文件名>` (视频, 支持 Range 与 HEAD) 与 `…/s/<编号>/<序号>/<文件名>` (外挂字幕)。
  这个口令 (`TvDownloads.key`, `LanFileAccess`) 与控制台 token 各是各的, 只读得到上面列得出来的文件, 别的什么都做不了:
  地址要交给播放器, 会进日志与播放信息, 不能带着能操作电视的 token。重置控制台地址时一起换。
- 同时最多 4 路在传 (`RemoteFileStream`), 传的时候持有 CPU 唤醒锁; 手机暂停着不读, 2 分钟后连接关掉, 接着看时播放器从断的地方重新要。
  电视休眠、Izuko 被系统收走以后就取不到了; 要一直能用, 在 Web 控制台的设置里打开「后台保持连接」。

**手机怎么用** (`TvDownloadsMediaSource`、`TvDownloadedMedia`、`TvDownloadsMediaResolver`)

- 只进播放用的查询 (`MediaSourceManager.playbackInstances` / `playbackMediaFetcher`), 不在 `allInstances` 里: 数据源设置、下载、订阅、导出、设备之间的同步都没有它。
- 电视上有这一集就先播它: 只排在手机自己下完的缓存后面, 先于这部番正在看的版本 (播放线索) 与在线源 (`selectTvDownload`,
  顺序见 `SourceSelectionExtension` 与 [media-selector.md](media/media-selector.md))。切集时电视的答复已经在手上; 刚打开播放页时等它答完, 通常零点几秒。
  不在的 (人在外面、电视关着) 不拖住开播: 平时每一次来往都记着它在不在 (应用在前台时每 3 秒问一次连着的那台, 见「电视在不在前台」),
  知道不在的选源时一直不等 (`LanSourceWait.setAway`), 一有来往就恢复; 查询照样发, 它回了话就算在。超过 10 秒没来往的先问一句在不在,
  最多等 1 秒。
- 是不是这一集只看集的编号, 不看标题; 没有字幕、画质不合偏好也不排除, 都是用户自己下的。扩展名是这台设备放不了的 (iPhone、iPad 上的 mkv 等) 照常标「播放器不支持」、不自动选。
- 资源里的下载地址是占位的 (`https://izuko-tv.invalid/…`), 起播时才向电视再问一次、换成真的地址, 所以电视换了 IP (见「电视换了 IP」)、重置过地址也照样能播。
  电视上已经删掉时算找不到资源, 连不上 (刚问过连不上的不再等) 算网络错误, 按播放失败的规矩换源。
- 播到一半那台没了 (电视休眠、平板切到别的应用被系统冻住): `PairedDeviceGoneExtension` 几秒内看出来, 趁缓冲还在播就换别的源, 从同一位置接着播
  (见 [playback-recovery.md](media/playback-recovery.md)「确认接不上时换源」); 正好跳到没缓冲的地方时转几秒圈再换过去。
- 从电视播不留痕迹: 手动选它也不改选源偏好, 不记成这部番的来源 (播放线索), 投电视、一起看时不带给对方。
- 开着「播放到电视」时播放页用的是电视的数据源, 与这里无关。

**电视怎么用手机、平板下好的** (`TvRemoteLink.sharers`)

- 安卓手机、平板读电视的 `api/notice` 时报上自己的编号与 `downloads=1` (`TvRemoteSelf.sharesDownloads`), 电视没记着它就回 `unknown`, 它把自己的地址交过来,
  同手机、平板之间的「互相记住」([tv-sync.md](tv-sync.md))。连上电视后几秒内就办完, 不用在电视上操作。
- 电视记进 `sharers` (存在 `tv-remote-prefs.json`), 不是绑定过的 `known`: 只当数据源, 不列出来, 电视也不去跟它们同步。
  手机与平板上两份都记, `known` 里那一份照旧管同步。
- 开着 Izuko 的手机、平板隔几秒就来问一次, 电视靠这个知道它在 (`TvRemoteLink.visitedBy`); 电视上的 Izuko 启动时也先问一遍。
- 选源面板里归在「本地」, 有下好的这一集时才列; 不在时不算「查询失败」。
- 手机、平板要开着 Izuko (锁屏可以), 或打开「后台运行」。没打开时切到别的应用十来秒就会被系统冻住 (安卓 16 上实测), 电视换别的源从同一位置接着播。
- 去掉一台: 在那台上删掉这台电视, 电视当场忘掉它 (那时连不上电视的除外); 在电视上重置控制台地址时全部忘掉, 之后重新扫码连上的再记。
  那台重置过自己的地址时, 电视查询时发现手上的地址不认了就忘掉它, 它下次来时交来新的 (`forgetSharer`)。

测试: `TvDownloadsTest`、`TvDownloadSelectionTest`、`TvPeersTest` (电视记住、忘掉、换地址、不在时不等)、`TvSourcePanelModelTest`、`RemotePhoneLibraryTest`、
`PairedDeviceGoneExtensionTest` (播到一半那台没了)。

## 连接

控制台地址 (`http://IP:端口/token/`) 就是授权, 扫码或输入后先读一次播放状态确认连得上再记下; 也可以在「附近的设备」里点一台、输对它显示的配对码后拿到 (见「附近的设备」)。控制台地址重置过 (token 换了) 就连不上,
播放页写「无法连接」, 重新扫码。

### 附近的设备

「电视」面板里「连接过的设备」下面一段「附近的设备」(`TouchPhoneNearbyTvs`): 面板开着时一直在局域网广播里找 Izuko (`TvRemoteNearby.scan`,
每轮找 2.5 秒、隔 4 秒再找), 列出还没绑定的 (按设备编号或地址认; 这台设备自己 —— 安卓手机也开着控制台、也在广播 —— 按自己的控制台地址排除, iPhone、iPad 按自己的设备编号)。面板开着时 iPhone、iPad 自己也被别的设备找得到 (`SyncOnlyDiscoverable`)。
第一轮找完之前这一段就占「没有找到」那段话的高: 面板贴着屏幕底边, 高度变了会把上面的「播放到电视」开关顶走。
广播与电视那一头的约定见 [tv-rediscovery.md](tv-rediscovery.md)。

| 情况 | 那一段写什么 |
|---|---|
| 第一轮还没找完 | 转圈 +「正在查找同一网络中的设备…」 |
| 找到了 | 一行一台: 名字 (没报名字写 IP)、`IP:端口` (iPhone、iPad 写「只能同步」), 右边「连接」 |
| 找完了一台没有 | 「未找到设备」, 说要同一个 Wi-Fi、对方设备上开着 Izuko (iPhone、iPad 还要打开这一页), 电视可以扫码 |
| 系统不让找 (iPhone「本地网络」权限被拒, NWBrowser 停在 PolicyDenied; 安卓 17 起没拿到「本地网络」权限, 不找) | 「未开启「本地网络」权限」+「打开设置」(同「本地网络权限」) |

点一台 = 第一次连接 (`TvRemoteNearby.pair`): 发起时报这台设备的名字与登着的 Bangumi 账号 (本地用户、没登录不报; 电视上只用来提示是不是同一个账号),
电视上整屏显示一个 4 位配对码 (每分钟换一个)。手机上弹窗「连接「名字」」, 先转圈写「正在请求配对码…」, 电视回了话就换成配对码输入:

| 弹窗里 | 写什么 / 怎么做 |
|---|---|
| 说明 | 「输入对方设备上显示的配对码」; 对方的 Izuko 不在前台 (配对码看不到) 时改写先打开它 |
| 输入 | 4 格, 数字键盘, 出来就拿焦点 (键盘弹出), 下一个要输的那格描主题色; 只收数字 |
| 输满 4 位 | 自动交给电视, 交的时候输入变灰、下面转圈; 电视说刚输错过要等一会儿 (`wait`), 等完自己再交这一个 |
| 码不对 | 清空重输, 下面写「配对码不正确，请重新输入对方设备上显示的配对码」, 一输就收起这句; 不限次数 |
| 「取消」 | 撤回请求, 电视上的配对码跟着收起 |

同时每秒问一次请求还在不在 (电视上取消了、5 分钟没配上都会结束), 手机这边最多等 5 分 15 秒。有结果就关掉弹窗:

| 结果 | 做法 |
|---|---|
| 码对了 | 拿到的 token 拼成控制台地址, 同扫码连上 (`TvRemoteLink.connect`: 记进绑定过的、打开「播放到电视」、开始同步); 平板、iPad 提示「已连接 名字…」, 手机不提示 (「电视」页当场写着连着这台)。只能同步的 iPhone、iPad 只记进绑定过的 (`TvRemoteLink.addSyncOnly`), 连着哪台电视与「播放到电视」都不变, 提示「已连接 名字，两台设备会自动同步」。连的是手机或平板时, 那台也会记着这台 (见 [tv-sync.md](tv-sync.md)「互相记住」) |
| 电视上取消了 / 5 分钟没配上 / 电视上正在跟另一台配对 | 提示原因, 不连 |
| 连不上这个地址 (连着五次问不到也算) | 提示「无法连接 名字」 |
| 电视上的 Izuko 没有配对接口 (发起回 404 / 405) | 提示版本太旧、请扫码 |

报给电视的名字: 安卓是系统设置里的设备名 (没有就是型号), iPhone 是系统给的名字 (`rememberThisDeviceName`)。发起方编号 (`client`) 每次打开应用随机生成一个,
同一台手机取消后又点, 电视认作重来, 不回「忙」。

### 电视换了 IP

端口按包名固定、token 存着不变 (见 `TvRemoteControl`), 路由器按 DHCP 给电视换了 IP 时只有 IP 变。手机自己找回来, 不用重新扫码:

- 电视那边报出自己是哪一台: 设备编号、不带 token 的身份查询 `izuko-whoami`、局域网广播 `_izuko._tcp` (TXT 里写编号、IP 与端口),
  见 [tv-rediscovery.md](tv-rediscovery.md)。
- 手机连上一台时问来它的编号, 记在绑定过的列表里 (`KnownTv.tvId`; 还没有的, 下次连得上时补上)。
  问来的编号跟列表里别的地址那一条一样 (换 IP 后、找回之前手动扫了新地址), 是同一台电视: 旧地址那一条并掉, 留新地址 (`knownWithLearnedId`);
  找回改地址时新地址已经记着的, 改完也只留一条。
- 记着的电视请求连不上 (两次都出错或到点没回; 电视回了拒绝不算) 时 (`TvRemoteConsole.onUnreachable` → `TvRemoteLink`), 不是「本地网络」权限被拒 (见「本地网络权限」) 就找它
  (`TvRemoteRediscovery`, 同一时刻只找一次, 两次之间至少隔 30 秒): 先在原地址上验一次 (只是一时没连上时它还在原处, 不找), 再看局域网广播 (`PlatformLanServiceBrowser`: 安卓 NsdManager, iPhone 系统的 NWBrowser,
  Info.plist 的 `NSBonjourServices` 里列着 `_izuko._tcp`), 编号对得上的按 TXT 里的地址验; 没有再扫旧 IP 所在的 /24 (同一端口, 每个地址先问身份, 编号对得上才验)。
  「验」= 用原来的 token 读一次播放状态, token 只发给已经认出是这台电视的地址; 不知道编号时 (旧绑定还没补上) 认所有 Izuko, 照样靠 token 验。
- 找到了原地改地址 (`TvRemoteLink.relocate`): 当前这台、绑定过的列表与共用的控制台一起改 (每台电视一份控制台, 各处共用), 正在用它的保留会话不重建,
  也不当成换了一台电视去交接进度; 开着的播放页按新地址重建一次。还没有它的编号时这下补上。找不到 (电视睡着、Izuko 退到后台、在别的网段) 什么也不改, 照旧写「无法连接」。
  每一步都记一行日志 (只写 IP:端口)。
- 浏览器里收藏的网页控制台链接管不到, 要么重新扫码, 要么在路由器里给电视固定 IP。

### 电视上的 Izuko 太旧

遥控的接口只有一个版本号: 电视在 `api/notice` 里报 `remote` (`TvRemoteConsole.PROTOCOL`), 手机读电视状态时 (开着应用、连着电视时每 3 秒一次) 比它。报得比手机小或不报,
就是遥控不了 (`TvRemoteConsole.outdated`): 连接时说要先更新电视、不连; 已经连着的, 遥控播放与下载用的接口 (`api/player/…`、`api/phone/…`、导入弹幕) 不发、算电视拒绝,
也不跟着电视, 视频框、动作面板、投屏时的下载页、「电视」面板都写「电视上的 Izuko 版本过旧，不支持遥控」(动作面板与「电视」面板这时不写电视没在显示 Izuko)。电视的通知与「更新电视上的 Izuko」照常用。电视更新后报的号对上了就恢复。

各处不分别顾着电视少哪一项: 改了遥控的接口、更早的电视配不上时把 `PROTOCOL` 加一。同步另有自己的判断 (见 [tv-sync.md](tv-sync.md))。

### 「电视」面板

「电视」面板 (`TouchPhoneTvPage`; 长按一台复制它的控制台地址) 的入口是头像旁边的「电视」按钮 (`TouchTvButton.kt`; iPhone 顶栏由系统画的在 `TouchPhoneNativeTopBar.kt`):
手机在首页、追番、订阅、下载顶上头像左边, 平板在侧边栏头像下面。没绑定过电视时也在 (面板里能添加), 开着「播放到电视」时亮着 (主题色),
电视上有手机不会通知的新通知时带数字 (见 [notices.md](notices.md) 的「配对的手机与平板」)。这一份面板画在根上 (`TouchTvPanelHost`); 另外几处各画各的一份: 动作面板里「播放到电视」那一行 (开关; 点文字打开「电视」面板; 手机与平板都有)、常驻条按住出的菜单里「播放到电视」那一项、详情页与播放页的投屏按钮。

标题行右边是「反馈」(连着电视时才有): 直接进这台电视的 Web 控制台「设置 › 反馈」(`TouchTvPanelTitle`), 附的是电视的日志; 手机、平板自己的反馈在应用的「通知 › 我的反馈」里写。

面板从上往下: 当前电视 (名字、连不连得上、「打开 Izuko」) → 电视的通知 → 「播放到电视」开关、Web 控制台、同步、断开 → 绑定过的设备 → 附近的设备 → 扫码添加。主页、「全部通知」与某一条的说明一样高 (手机上占满到状态栏下面), 来回翻时面板不变高矮。

`TvRemoteLink` 除了当前这台 (`tv-remote.json`) 还记着绑定过的电视 (`tv-remote-known.json`, 最近用过的在前): 同一个 `IP:端口` 只记一条
(控制台地址重置过就换成新的); 名字是电视在完整的播放状态里报的 `device` (系统设置里的设备名, 没有就是型号), 不知道时写地址。
在「电视」面板里点一台绑定过的就换过去 (「播放到电视」开关照旧), 删掉正连着的那台等于断开。

### 本地网络权限

iPhone 上用户拒过「本地网络」权限 (第一次连局域网时系统问的那一次, 或在设置里关掉) 时, 系统拦下连电视的所有请求, 看起来与电视关着一样。
安卓 17 起同样 (`ACCESS_LOCAL_NETWORK`, 编译目标 37 起默认拦着): 没有这项权限时连局域网会被拦, 用 NsdManager 找电视时系统每找一次就弹一个「选择要连接的设备」的框。
连不上时分清这两种 (`TvRemoteLink.checkLocalNetwork`, 平台接口 `PlatformLocalNetworkAccess`):

- iPhone (`ContentView.swift` 的 `PhoneLocalNetworkAccess`): 用 `NWConnection` 试连那台电视的地址, 被拦着时连接停在 waiting、路径的 `unsatisfiedReason`
  是 `localNetworkDenied`; 连上了、被对方拒绝或 3 秒没结果都算没拦。
- 安卓 (`AndroidLocalNetworkAccess`, 安卓应用启动时装上): 直接看有没有 `ACCESS_LOCAL_NETWORK`, 不试连; 安卓 16 及更早没有这项权限, 一律算没拦。
  要在局域网里找电视 (「附近的电视」、找回换了 IP 的电视) 时先过这一关 (`AndroidLanServiceBrowser` 的门): 没有权限就向前台的 Activity 要一次
  (系统的权限框, 每个进程最多问一次; 应用不在前台时不问), 被拒了不找、当场交「被拦着」—— 不让系统一遍遍弹选设备的框。
  局域网里的媒体库 (Emby / Jellyfin、WebDAV) 与连电视的请求也过同一道门: utils/ktor-client 的 `LocalNetworkGate` (装在 `createDefaultHttpClient` 与网盘的客户端上),
  发往局域网地址 (私有 IP、`.local`、不带点的主机名) 之前要一次权限; 被拒了照常发, 系统拦下、请求失败, 由各处原来的「连不上」处理。
- 什么时候查: 请求连不上时 (`TvRemoteConsole.onUnreachable`, 先于找回换了 IP 的电视; 被拦着时不找, 找也找不到)、连电视那一页读不到播放状态时。
  权限是整个应用的, 10 秒内再问回上次的结果 (连不上时各处的请求都会来问), 同时来问的等同一次。
- 什么时候清: 任何一台电视回了话 (含拒绝、HTTP 出错; `TvRemoteConsole.onAnswered`)。
- 界面: 「电视」面板电视名字下面、播放页视频框、连电视那一页本来写「无法连接」的地方改写「未开启「本地网络」权限, 无法连接电视」, 旁边「打开设置」
  (系统设置里本应用那一页, 开关在那里)。在设置里打开后回来, 读着电视的地方 (视频框、「电视」面板每 3 秒读的电视状态) 一回话就清掉,
  「电视」面板跟着再读一次; 连电视那一页要重新扫码或点连接。

### 应用里的 Web 控制台

「电视」面板里一行「Web 控制台」, 点了进一页 (`NavRoutes.TvWebConsole`, `page` 是打开时停在网页的哪一处, 电视的通知「在 Web 控制台中处理」用它; 页面 `TouchPhoneWebConsolePage`, 经 `LocalTouchPhoneWebConsolePage` 注入),
里面是那台电视自己提供的控制台网页 (同手机浏览器扫码打开的那一份, 永远跟电视的版本一致; 地址与 token 取自 `TvRemoteLink.target`, 电视换了 IP 找回来后按新地址重开)。

- 地址带 `embed=app`: 网页不画自己的标题行与「电视上的二维码仍在显示」那一条 (电视那边 `RemoteEmbed`), 由这一页顶上那一行与应用自己的横幅代替。
  顶上那一行的反馈与使用说明点的就是网页标题行里藏着的那两颗, 反馈的红点 (有新回复) 每秒读一次网页那颗的; 通知那颗不放, 那台电视的通知在「电视」面板里看。
- 配色照应用: 这一页同「电视」面板套 `TvDetailsTheme`, 地址里带上它的深浅 (`scheme`) 与一组颜色 (`palette`: 页面底、卡片、字、胶囊、主题色、分隔线,
  对到网页那组颜色变量, 见 `rememberWebConsolePalette`), 网页用它们盖掉自己默认的配色 (成功 / 警告 / 出错与阴影照网页自己的); 配色变了地址跟着变, 网页重开。
  浏览器里直接打开的控制台照旧用自己的配色。
- 顶上一行: 返回、标题与电视的 IP:端口、反馈 (进网页「设置」里的那一组)、使用说明、重新加载; 网页里能后退时 (进了某一组设置) 返回先在网页里后退, 退到头才离开。
- 网页视图 (`TvWebConsoleView`, 安卓 WebView / iOS WKWebView): 同一台电视的地址在视图里开 (含另开窗口的链接), 别的交给系统浏览器;
  服务器给的下载 (导出日志这类附件) 交给系统浏览器; 网页自己生成的文件 (导出设置备份、用户档、截图: 点带 download 的 blob: 链接) 系统浏览器读不到:
  安卓注入一段脚本把它读出来, 让用户挑存在哪 (`SAVE_BLOB_DOWNLOADS`); iOS 接成下载 (`WKDownload`), 下到临时目录后弹系统的「存储到文件」, 取消了提示「文件未保存」, 下载失败提示「文件保存失败」; 选文件用系统的选择; 视频在页面里播。网页出来之前垫页面的底色。

## 调试

iPhone / iPad 的 debug 包带调试接口 (`DebugConsole`, 地址在「设置 → 调试」)，这一套可以不碰手机测：

- `api/tv` 看连着哪台、绑定过的、同步状态、电视的通知与每条的操作; `api/tv/connect`、`switch`、`cast`、`disconnect`、`forget`、`sync`、`panel`、`qr-mode` 操作 (参数见 `DebugConsoleTv` 的 KDoc)。
- `api/ui` 列屏上的元素，`api/ui/tap` (`text`) 按文字点，`api/ui/scroll` (`dir`) 滚一页：走读屏软件的那套接口，Compose、SwiftUI、UIKit 画的都点得到，但不经过触摸 (手势、被什么盖住这类要手指点)。
- 配 `api/screenshot` 看样子，`api/player` 看手机这边在播什么。安卓用 adb 点按与控制台。
