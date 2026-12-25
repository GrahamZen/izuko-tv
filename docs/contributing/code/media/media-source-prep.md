# 订阅与自动下载（代码）

订阅的行为以[产品设计](subscription-design.md)为准，本文只写代码怎么搭；文中的行号（R6.4、J2.3、O10、D7……）都是产品设计里的行。代码里每个判断在注释里写着它照的那一行，改行为先改产品设计，再照行号找到代码。界面见[订阅的界面](../tv/tv-subscribe-ui.md)，通知见[通知](../notices.md)。

## 总览

订阅给一集找资源、分版本、挑一条，用的都是 main 的部件：查源经[查询中心](query-center.md)，分版本、挑资源经[选源服务](media-selector.md#选源服务)（过滤、排序、偏好同播放的选源器），建、停、删、换下载经[下载监督](media-downloads.md#下载监督)。订阅自己只管记录、什么时候去查、断更与下不成、要下哪些集、通知、后台怎么跑。

| 层 | 在哪 | 做什么 |
|---|---|---|
| 订阅记录 | `domain/subscription` | 记录（`SubscriptionRecords.kt`，R1–R9）、存与锁（`SubscriptionRecordStore`）、命令（`SubscriptionCommands`，O1–O14）、读法（`SubscriptionReads`）、播到哪（`SubscriptionAiring`，T2）、引导（`SubscriptionOnboarding`）、新作通知（`SubscriptionNewWorks`）、收藏联动（`CollectionBindings`）；怎么改都是纯函数（`rules/RecordDecisions.kt`） |
| 规则 | `domain/subscription/rules` | 纯函数：照一部此刻的样子（`RuleInput`）算要的查询（`needsOf`）、结论（`judge`）、交给下载那边的请求（`requestsOf`）、想不想选版本（`selectionWantOf`）、每集阶段（`statusOf` → `stageOf`）、通知（`Notices.kt`）、下次醒的时刻（`nextWakeAt`） |
| 协调器 | `domain/subscription/coordinator` | `SubscriptionCoordinator` 整机一份的单循环：读记录与事实、交查询、经选源服务认结果、照规则写回、对齐下载；自己记的存 `CoordinatorMemory` |
| 事实 | `domain/subscription/facts` | 订阅要读的外面的事（`SubscriptionFacts`）：条目与分集、当前用户档看过的集、能查的源、已播出那一批（`aired`）、别的源最近答上来过没有（`answeredSince`，J4.2） |
| 装配与给界面的 | `domain/subscription/schedule`、`view` | Koin 登记与启动（`SubscriptionScheduleModule`）、两套版本偏好、版本列表、决定日志、读模型（`SubscriptionLiveView`）、控制台的调试命令 |

版本 = main 的播放线索（`PlaybackLineage`），存在订阅记录整机那一份（`SubjectSelection.version`，`SubscribedVersion`：自动挑的 `auto`、指定的 `pinned`、查完没有的 `miss`），与播放线索分开存。下载在不在、有什么问题只认下载监督，协调器不另存一份。

## 订阅记录

### 记录

`SubscriptionRecords.kt` 一行对一行：

| 产品设计 | 代码 |
|---|---|
| R1 订上时刻、R2 类 | `Subscription.subscribedAtMillis`、`finished` |
| R3 / R4 版本方式与用的那一路（T6） | `SubjectSelection.version`（`SubscribedVersion.inUse`：指定的优先，否则自动的） |
| R5 / R5a 下载开关 | `Subscription.download`（`DownloadSwitch`：`on`、`onAtMillis`、`airedUnread`、`airedBy`：R5a 时是哪个用户档打开的、那一刻「下载已看剧集」勾没勾） |
| R6 每集记录 | `Subscription.episodes`（`EpisodeRecord`，只记有话要说的集；空的在 `normalized()` 里去掉） |
| R6.1–R6.3 要 / 要（换）/ 跳过 / 交付 | `EpisodeRecord.state`（`EpisodeState.WANT` / `REPLACE` / `SKIP` / `DELIVERED`；没有为 null） |
| R6.4 这一集用的资源 | `EpisodeRecord.media`（`EpisodeMedia`，`byUser` = 你挑的） |
| R6.5 失效的资源 | `EpisodeRecord.dead` |
| R6.6 查到的 | `EpisodeRecord.found`（`FoundMedia`：哪一条、哪一路、几点） |
| R6.7 问题 | `EpisodeRecord.trouble`（`EpisodeTrouble`：`LATE` / `FAILED`、从几点起、来源打不开、下不成的原因与判的那一档时限） |
| R6.8 替你挑的进度 | `EpisodeRecord.search`（`EpisodeSearch`：从几点起要找、上次找完、源都没答上来时再来的时刻） |
| R7 已查到版本里看过没有 | `Subscription.news`（`VersionNews`；看过清掉） |
| R8 这一路最近几集晚了多久 | `PickedVersion.recentLags` |
| R9 选版本是谁要的 | `SubjectSelection.request`（`SelectionRequest`） |
| R10 用的那一路上已经有哪几集 | 不在订阅记录里：协调器自己记的 `SubjectMemory.onRoute`（`RouteEpisodes`：哪一路、哪几集），只用来算阶段 J7.8 |

整机一份（`SubscriptionStoreState`）：订阅着的作品（`subjects`）、要挑版本的每一部（`selections`）、设置、收藏联动的清单、新作通知（`newWorks`）、取消过的（`ended`）。当前用户档一份（`SubscriptionProfileState`）：收藏联动看到的、收藏通知（`asks`）、留着的新剧集通知。两层在一把锁里（`SubscriptionRecordStore`）。

存法只有现在这一种：不为以前的存法另写读法，认不得的字段不管（`JsonUserDataFile` 的 `ignoreUnknownKeys`）。换电视并进来的订阅（`migratedSubscriptions`）照 E15 改：交付的改回要，别的照搬（`Subscription.migrated`）。

### 命令

`SubscriptionCommands` 的命令只把意图记下就返回，回话只说记下了没有（照写后的样子算），停、删、建由下载那边办，办不成的它自己再办。一个命令：锁外读事实（属于哪一类、已播出那一批、本机的下载）→ `write(origin) { 纯决定 }` → 每次写都过一遍 `SubscriptionsState.normalized()` → 没变不写、不发；变了锁外发一条 `SubscriptionRecordChange`。

| 产品设计 | 命令 | 纯决定（`RecordDecisions.kt`） |
|---|---|---|
| O1 订阅 | `subscribe`、`subscribeAll` | `subscribed`（下载开着时已播出那一批照 `airedChoicesOf`，读不出来的记 R5a） |
| O2 取消订阅 | `unsubscribe(subjectId, origin, deleteCopies)` | `without`；写进以后撤回这一次订阅的请求、`deleteCopies` 交给下载那边删 |
| O3 / O4 开关下载 | `setDownload(subjectId, DownloadChoice, origin)`；订阅弹窗一次存的 `save(subjectId, VersionChoice?, DownloadChoice, origin)` | `withDownload` / `downloadSet`（J1.2 时记 R9） |
| O5 要下几集 | `requestEpisodes` | `requested` |
| O6 取消几集 | `cancelEpisodes` | `cancelled`；写进以后撤回那几集的请求（没下完的由下载那边停下删掉） |
| O7 换版本 | `setVersion`（`VersionChoice.Auto` / `Pinned`） | `versionChosen` / `versionAfter` |
| O10 换资源 | `replaceEpisode(subjectId, episodeId, media, origin, fileInTorrent)` | `replaced`（已经有下好的一份时记要（换）：再下一份，本机已有的不动；长按指定的文件记在你挑的那条上） |
| O10b 换文件 | `changeEpisodeFile(subjectId, episodeId, media, fileInTorrent, origin, handovers, deleteLast, deleteCopy)`（`EpisodeFileChange`） | 先经 `DownloadSupervisor.changeEpisodeFiles` 办这一串（这一集改用所选文件，换下来的依次认给用户挑的 `handovers`），办成了同一次写里照 `replaced` 记你挑的这条与文件、被认上的那几集记交付（`assignedHere`）；不认就要删的回 `NEEDS_DELETE`，红字确认以后带 `deleteCopy` 当场删再记；`STALE` / `PLAYING` / `LIBRARY_MOVING` / 出错什么都不记 |
| O11 看过 | `markSeen(subjectIds, origin)` | `seen` |
| O12 删除几集 | `deleteEpisodes`（返回删成了的那几集）；取消订阅勾的删除走 `deleteCopies(keys)`（返回没删成的那几份） | `deleted`（下好的记交付，同 E7）；写进以后撤回那几集的请求，经 `DownloadSupervisor.deleteNow` 当场删，删不成当场回 |
| O13 / O14 改默认设置、版本偏好 | 设置的几个命令 | 只写设置 |

引擎写回走 `CoordinatorRecords`（实现 `SubscriptionCoordinatorRecords`）：`versionPicked`（E3，第一次有版本时记 R7）、`versionMissed`（J1.5）、`lagLearned`（R8）、`requestHandled`（清 R9）、`airedRead`（E14）、`episodesEdited`（R6.3–R6.8）。`episodesEdited` 收的是规则定下的改动（`EpisodeEdit`，`rules/EpisodeEdits.kt`），在写锁里照那一刻的记录改：规则定下以后你在这期间改了这一集的，各条照自己写的规矩让着（如交付不盖掉你刚记的要（换））；订阅订上的时刻对不上（取消再订了）的整份不写。

## 版本偏好

两套，照这一部下载开没开用（`SubscriptionVersionPreferences`，`versionPreferenceKindOf(downloading = R5)`）：

- **播放**：就是 main 的数据源偏好，播放时选资源也照它：类别先后（`MediaSelectorSettings.kindOrder`，见[资源类别的先后](media-selector.md#资源类别的先后)）、最低分辨率、字幕语言、字幕组排除、标题排除 / 包含、源的阶级。不下载的订阅用它。
- **下载**：只在订阅里用，整机一份。在弹窗里改过才存（`SubscriptionSettings.downloadPreference`，`DownloadVersionPreference`），之后不跟着别的变；没存时现算（`downloadPreferenceOf`）：同播放那套、类别先后改成 BT、网盘、在线（`DOWNLOAD_KIND_ORDER`）。`resetDownload` 恢复默认。
- 两套都只照整机的偏好：交给选源服务时 `SelectionPreferences.subject` 是空的，不叠这部番播放时手选记下的。交给选源服务的是这一部此刻用的那一套（`selectionPreferencesFor`）：选版本、顺着版本找、所有来源里找、版本列表都经它。
- J1.3 改了偏好：协调器盯着两套（`preferenceChangesOf`），把变的那一刻落到此刻用那一套的作品上（`applyPreferenceChanges`，记进 `SubjectMemory.preferenceChangedAt`，重启后照旧），`selectionWantOf` 只让还没有版本的、R7 还没看过的照存着的结果重挑：重挑的那几个源的需要带 `storedOnly`，协调器照 `QueryCenter.stored` 答，没存着的当没答上来、不联网；一个源都没存着时 `Verdict.RegroupUnstored`，版本不变、这一次重挑算办完。重挑没挑定之前新的自动下载先不交（`regroupPending`，同 J1.2）。
- J1.2 开关了下载：命令在 R7 没看过、版本自动的时候写 R9（`downloadSet`），`selectionWantOf` 照「R9 晚于挑定的时刻」重挑；重挑没挑定之前新的自动下载先不交（`RuleInput.regroupPending`，见下面「下载请求」）。
- 订阅弹窗里切「下载 / 不下载」时「版本」一行照另一套从存着的结果预览（`VersionListing.preview`，`VersionPreview`：只按偏好挑、再照附加规则定下，同协调器；不联网）。

选版本时只按偏好挑（选源服务的 `preferred`：没有符合偏好的不兜底）。偏好外的版本差在哪（`Version.mismatches`）：类别、分辨率、字幕语言。选源器认为一样好的几个版本（同一档：`Version.preferenceRank`）里，订阅再照附加规则分先后（`VersionRules`）：这部作品在看的那一路（自己的播放线索，借订阅版本的不算）→ 有最新一集的 → 连载中出得快的、已完结的集数全的 → 在线源阶级高的 → 每集大得出格的去掉 → 出现次数多的。界面上的「更新更快」也照 `VersionRules.fasterThan`。

播放时借订阅的版本：`SubscriptionBorrowedLineages` 把订阅着的作品此刻用的那一路借给播放（`PlaybackLineageSelection` 在没有自己的线索时照它）；界面「用其他版本播放一次」（J5.2）经 `SubscriptionLiveView.playOnceFrom` 记一次性的那一路（`BorrowedLineages.onceFor`），这一集播放先照它。

## 协调器

`SubscriptionCoordinator` 整机一份，`startSubscriptions` 在应用起来时先起记录那一层再起它。记录变了、看过的变了、下载监督的各份变了（进度只算开始下到数据那一下，给「新集通知时间」的「开始下载时」；之后的进度变化不算）、请求的结果与整机的挡变了、查询答回来、到了规则算出的下一个时刻，都算一轮。一轮（`pass`）：

1. 读记录的快照（`CoordinatorRecords.snapshot`；IO 错时这一遍什么都不做，1 分钟后再来）。打开下载时已播出那一批没读出来的（R5a）先读一次（E14：只在 `airedBy` 那个用户档的进程里定，那个档被删了照这个档；只算打开那一刻以前播出的，`toWant(airedBefore)`），读到了写回、从头算。
2. 等下载那边的请求读出来；读事实、下载监督的各份（在删的不算；下载列表还没读出来时 `downloadsRead = false`，E10 / E13）、各条请求的结果与整机的挡、自己记的（`SubjectMemory`：不订了的去掉，订上的时刻对不上的从头记），每部拼成一份 `RuleInput`，查回来的认好放进去（`withAnswers`，见第 4 步）。新订上的作品第一次要联网补的（本地没有分集、播出时刻、配信提前量）在循环外办（`ready`），办好之前这一遍不算它。
3. 落偏好的变动（`applyPreferenceChanges`），记各集变成要看的时刻（`trackWanted` → `SubjectMemory.wantedSince`），照先后开始一部选版本（`SelectionQueue`）；选版本的进度这一遍就发（`publishSelection`）。
4. 规则要的查询（`needsOf`，`Need`）跟在等的对齐：新出现的、变了的向查询中心交，不要了的撤。答回来、别处交的同键查询到头了都叫醒重算；在等的各自交答案（`SettledAnswers`）。查回来的经选源服务认，同一份结果不重认（按摘要缓存）：
   - 顺着版本看（`NeedKey.Look`，J3.1）：这一路上有没有这一集（有用的那一路时用 `onPinned`，指定的、自动挑定的都是（`RuleInput.followsUnfiltered`）：不套偏好里的排除，作品、季、集照常核对）；被整机的事挡着的（网盘没登录或满了）记成 `LookOutcome.Unanswered(blocked)`（J4.7），站点冷却的带 `coolingUntil`（没真问，不算没答上来）；平时问的那个站没答上来、要判断更的那一刻，问这一路出现过的别的 BT 站（`NeedKey.LookElsewhere`，J4.1；哪几个站是挑定版本时记下的 `SubjectMemory.routeSites`），答的给成 `RuleInput.looksElsewhere`；
   - 选版本（`NeedKey.Select`）：分成版本、只按偏好挑一个（`versionsAndPreferred`，一次分组两样都出；分好的与版本列表、预览共用，同一份输入谁先分了另一边直接拿，见[选源服务](media-selector.md#选源服务)）；
   - 所有来源里找（`NeedKey.Search`，J3.2 / J5.1 / J2.4 / J6.5）：各源到头了照播放那样挑一条（`best`，不要失效的 R6.5 与同一个种子的），给成 `SearchAnswer`；
   - 断更只通知的作品（`RuleInput.lateNotifyOnly`：不下载，或设置 `SubscriptionSettings.lateAction` 是 `NOTIFY`；J5.2）断更时：从存着的版本列表里找出别的版本已有这一集的（`otherVersionOf` → `RuleInput.otherVersions`），不另发请求。
   - E16（`routeSeenOf` → `RuleInput.routeSeen`）：已播出、不下、没查到过、R10 还没记的集，看手上的结果里这一路有没有它 —— 顺着这一路查别的集回来的（一次查询本来就带回这一路的各集，`lookOutcome` 换一集再认）、挑版本那一轮这一路的源查回来的（挑定后那一轮 `settled` 里还留着）、版本列表内存里列着的那一份（`VersionListing.routeEpisodes` / `routeEpisodesOf`：合集只算写明的那几集、集数未知的整季包算全有，单集资源各集的发布，在线源照出到的最大一集；不列、不联网）。规则给 `Verdict.RouteSeen`，协调器记进 `SubjectMemory.onRoute`（R10）；阶段照 `RuleInput.onRoute`（此刻的或记着的、同一路的）写可播放。顺着这一路查回来的带着发布时刻时一起交（`routePublished`），`routeLagSamples` 照它给出 `Verdict.RouteSeen.lagSamples`，协调器逐个 `lagLearned`（R8）：断更后换了别的资源的集不再顺着这一路查，平时晚多久靠这里跟上。
5. 规则给结论（`judge`，`Verdict`，每条带它照的行号 `row`），协调器照它写回（`apply`：记录的经 `episodesEdited` 一次写，自己记的改 `SubjectMemory`），并记一行决定日志（带查询的键）。写了东西就从第 1 步再算。
6. 交给下载那边的请求对齐（`alignRequests`，`requestsOf`）：该交的交（同一条照旧），这一回建的那一份没了的（`RequestStatus.copyGone`）照新的一回重交（`renew`），不再要的集撤回；记录里写明不订了的（`ended`、取消再订的上一次）的请求都撤回（`withdrawOrphans`），记录里没提到的作品不撤。
7. 发给界面（`publish` → `status`），叫一声循环外从 bgm 取的（`syncCollections`），睡到下一个时刻（规则的 `nextWakeAt`、下一部能开始选版本、全站列表下次拉、分集重读：在播的每小时、播完两周内的多集作品每天一次，见 `CollectionRefreshes.kt`；在下的下载不排，P1）。一轮超过 3 秒时日志写各段花了多久。

没登录的网盘（`QuerySource.signedOut`，由 `DriveSignIns` 照账号与登录过期定）：选版本、所有来源里找都不问它，`notAwaited` 里不等它（J3a）；顺着用的那一路看照旧问。有网盘登录上了（`SubscriptionFacts.signedInToDrive`）时刻记进 `CoordinatorMemoryState.driveSignedInAt`，在那以前查完没有的作品、找完没有的集照它补查一次。

协调器不判忙、不判额度、不合并请求、不存结果：查询中心挡着的就是挡着（没网全停，网盘要登录挡那个网盘，内存低全停，播放页在眼前只挡后台那类 `Bulk`）。J4.2 要的「别的数据源最近 1 小时答上来过没有」由查询中心记（`SourceAnswerTimes`，任何查询答上来都算，播放的也算），经 `SubscriptionFacts.answeredSince` 读。下载给播放让路照旧在缓存层。

后台：闹钟与唤醒锁（`SubscriptionWakeup`，安卓的在 ui-tv 的 `AndroidSubscriptionWakeup`；只为下一次要查的事排，P1），回到前台时调 `foregrounded`。闹钟只响一次，进程又随时可能被系统收掉，所以下一个时刻还没定下来的时候先排保底的（`SubscriptionWakeup.GUARD`，15 分钟后）：每一轮开始时由循环排（`guardRound`），进程刚起来、循环还没跑到时由 `SubscriptionWakeAlarm.guardProcessStart` 排（只在闹钟能把常驻服务补起来的安卓 11 及以下）；一轮算完换成真正的时刻，没有下一个时刻才撤。订阅有没下完的 BT 而开着后台运行时一直要着 BT 服务（`SubscriptionScheduleModule.followUnfinishedBt`）；要着却一直没连上时照 `BtRevivePolicy`（1、2、5 分钟，之后每 5 分钟）经平台给的 `TorrentServiceRevive` 再起一次服务（P2）。

从 bgm 取的（循环外 `syncCollections`，`CollectionRefreshes.kt`）：订阅着的在播作品的条目与分集照「继续观看」的频率重读（`episodeRefreshesDue`，一小时内本机取过的不发，下一次从本机分集取的那一刻算、重启后也一样，见 `episodesReadAtOf`）；可能发新剧集通知的作品（`mayNotifyNewEpisodes`；「播出后」通知的不下的集到了首发时刻或在全站列表里出现了也算）与可能发已完结通知的作品（`mayNotifyFinished`：播完两周内、完结前订上、还有没看的集，没追平的也算）这个进程里先对一次进度（`SubscriptionFacts.refreshProgress`），对过之前界面不发新剧集通知（`SubjectStatus.progressSynced`）；还没首播的只在系列关系表上的首播日期跟本机对不上时读一次（`premiereChangesOf`）。

## 规则

都是纯函数，单测直接喂 `RuleInput`。一集在规则里的样子是 `EpisodeView`（`Needs.kt`）：分集（`ScheduledEpisode`）、记录、用的那一路、要不要下（`want`）、订阅下的那一份（`ownCopy`：这一回请求建的）、本机下好的一份（`finishedCopy`，谁的都算）、交给下载那边的请求。`watching` = 这一集要顺着用的那一路看（在范围里、要下或在盯、有版本、没交付没跳过、本机没下好的、没有你挑的、订阅还没有一份）。

### 哪些集（J2）

`scheduledEpisodesOf`（`ScheduledEpisodes.kt`）排好正片：播出与首发时刻（`EpisodeTimeline`，见 [subjects.md](../subjects.md#一集的播出与首发时刻)）、开始看的时刻（`lookFromOf`：首发起看；配信比电视早的再早一小时）、播出没有（T2）、当前用户档看过没有、盯不盯（`tracked`：最早没看的那一批里订上那天起播出的，T14）。要不要下照 `wantOf`（`Wanted.kt`，`Want` 带它照的那一行）：J2.1 跳过、J2.2 交付不下；J2.3 本机有下好的一份不下；J2.4 记了要的下；J2.5 下载开着、打开下载后播出的下；J2.6 其余不下。打开下载那一刻的已播出那一批由命令定（`airedChoicesOf`），记成要（R6.1）。

### 顺着版本看（J3.1）与断更（J4）

- **什么时候看**（`LookTimes`）：预计更新时刻（T10a）= 播出时刻 + 断更等待时间（`lateWaitOf`，T10：设置里那一类的时长；计时起点是平时的更新时间（`LateWaitFrom.USUAL`）时再加这一路平时晚多久（`PickedVersion.usualLag`，R8 的中位数），没记过的加 0）+ 每台设备错峰（`offsetOf`）。从开始看的时刻到预计更新时刻后一天每小时一次，再往后三天每 6 小时一次，之后每天一次（`pointAtOrBefore` / `pointAfter`）。
- **要晚于**（`fetchedAfter`）：时刻表上最近的那个点（`Periodic`）；刚变成要看的、回到前台、全站列表里出现了的是那一刻（`Event`）。重算时同一个时刻提交的是同一个查询，查询中心照存着的答。
- **查什么**（`lookWhatOf`）：BT 照搜索名搜，跟选版本、版本列表是同一个查询；在线源照条目页、网盘照记住的位置取。只查这一路所在的源。
- **找到**：记 R6.6（`EpisodeEdit.Found`）；这一路平常晚多久照它学（`lagSample` → `lagLearned`，R8）。重启后手里没有那条资源时，照找到它的那次查询的时刻再取一次（照存着的答，不发请求）。
- **断更**（`judgeLook`）：只判这一路成了用的那一路以后播出的集（`episode.airMillis >= version.pickedAtMillis`；重挑、指定挑回此刻用的同一路时这个时刻照旧，`keptSince`；选版本最近一次挑定的时刻另记在 `chosenAtMillis`，J1.2 / J1.3 / R9 照 `chosenAt` 比）。过了预计更新时刻（`lateJudgeable`）：查了说没有（J4.1；平时那个站没答上来时照别的站答的：有的算查到、没有的算这一条，还有没答的等，`elsewhereLook`）、源被删掉或关掉了（J4.4）记断更；这一路没答上来时看 `othersAnswered`：别的源答上来过记断更、来源打不开（J4.2），也没有的不判（J4.3）；被整机的事挡着的不判（J4.7：查询报的，与 `DeviceHold.blocks` 整机挡着这一路的源的）。断更记 R6.7（`EpisodeEdit.Late`），下载开着而这一集要下的同时开始在所有来源里找（J5.1，`EpisodeEdit.SearchStarted`）。这一路后来出了：另找到的还没建的照这一路（J4.5），已经照另找的在下、下好的不回（J4.6，`watching` 因订阅已有一份为 false）。
- **全站列表**（`FeedMatch`）：有单集 BT 版本的集在等时，按源交 `Latest`；标题对上了当事件，当场顺着版本去查。只当触发，不当结果。还没有版本的作品，首发后两天内也在列表里等最近上线的那一集（`versionWaitOf`）：别的作品在拉的列表顺带看，一个都没在拉时拉排最前的一个 BT 源的（`versionFeedSourcesOf`）；提到了当场再选一次版本。
- **「播出后」通知**（产品设计 11.1a，`RuleInput.airedOnly`：设置 `SubscriptionSettings.noDownloadNotice` 是 `AIRED`、下载关着）：`EpisodeView.awaited` 不算在盯的那一批（不顺着用的那一路看、不判断更），`selectionWantOf` / `versionWaitOf` 不选版本，`judge` 不记没有能查的集、你按的那一次当场算办完；有你亲手要下的集（`askedAny`）时照常。在盯的那一批里没到首发、首发在 8 天内的集与首发后 8 天内的集（`airedFeedWaitsOf`，列表要覆盖到首发那一刻才算数，`FeedWait.sinceMillis`）在每个有列表、可后台查的 BT 源上等（`airedFeedSourcesOf`），对此刻列表上的全部条目（`QueryResult.Feed.titles`，开始等以前出现的也算），对上了把那一条的发布时刻存进 `SubjectMemory.feedSeen`（留 8 集）。`ResourceTimes`（算法在 `ReleaseLag`）照它估各集的资源什么时候出，记着的不够 2 集时照 bangumi-data 各站点的开播时刻（`ScheduledEpisode.siteLag`）；手机的定时提醒（`BasicReminders`）用同一个。`statusOf` 对不下的集首发起给 `AVAILABLE`、标 `EpisodeStatus.byAiring`；`watchableAtMillis`（通知照它）从 `RuleInput.airedAt` 起才有：列表里那一条的发布时刻与 `airedDueAt`（`ResourceTimes.dueAt`）取早的。`SubjectStatus.airedOnly` 给界面写版本那一行。首发与 `airedDueAt` 各醒一次（`nextWakeAt`）。

### 所有来源里找（J3.2、J5、J2.4、J6.5）

断更的集找不找看 `RuleInput.searchesWhenLate`（J5.1：断更要另找、这一集要下）。设置改成「只通知」以后，正在找的由 `EpisodeView.lateSearchHeld` 停着（同断更还没到期的 J4.8）：`search`、还没建的 `appPicked` 当成没有，记录不清，改回来接着办。

`EpisodeSearch.kt`：R6.8 记着要找、还没有 R6.4 那一条、还要下、没交付没跳过的集（`searching`）向后台能查的各源各交一个查询（照搜索名搜，档 `Bulk`）。第一次从记下要找的那一刻起；只挑满足偏好的（选源服务的 `pickPreferred`，不兜底；别的版本有而都不满足的记 `EpisodeSearch.outsidePreference`，通知照它写）；找完没找到的照 `searchPointAfter` 的节奏再找（这一集播出后 1 小时、3 小时、6 小时、1 天、2 天，再往后每天）；一个源都没答上来的 30 分钟后再来（J3.3，`EpisodeSearch.retryAtMillis`）。找到了记成替你挑的 R6.4（`EpisodeEdit.SearchFound`），R6.7 留到交付才去掉。J2.4 要下的老集（这一路成了用的那一路以前播出的、这一路上没有）也走这里。

### 下不成（J6）

下载监督报的问题（拿不到种子信息、没进度够久、下到一半出错；或请求建 3 次不成 `RequestStatus.createFailed`）由 `judgeDownloads` 照 J6 的表判（`failure`）：应用照版本取的换一条（J6.1：那条记失效 R6.5，协调器记 `SubjectMemory.replacing`，同一路排除它再找；这一路上没有别的了 → `Verdict.Exhausted`，照 J6.2 / J6.3 记问题、自动下载的开始在所有来源里找）；你挑的不换、提醒一次（J6.4）；替你挑的记失效、再找（J6.5）。下载那边说不准的那一份（`SupervisedDownload.uncertain`）什么都不判（P3 / E10）；它确定地说没问题了（有了进度、重启后不再报错、时限调长了）时提醒去掉（J6.6，`Verdict.Resumed`）。判的那一档停滞时限记进 R6.7（`stalledAfterHours`），之后改了设置不改已判的。

### 交付（E7）

`judgeDownloads` 里：本机有这一集下好的一份（谁的都算，D5；记录是要（换）的只认这一次请求的那一份）→ 记交付（`EpisodeEdit.Delivered`，跳过的也改成交付），R6.7 去掉。交付过的不再自动下（J2.2），那一份后来删了、盘拔了都不改。

### 那一份在别处被删（E9）

缓存页、手机控制台、「标记看过后删除缓存」照它们自己的删法删，不经订阅。删到订阅当前请求的那一份（下载列表与持久记录都没了），下载监督记 `RequestStatus.copyGone`（D10）；`judgeDownloads` 照它出 `Verdict.CopyGone`，协调器写 `EpisodeEdit.CopyGone`：这一集记跳过、当前请求结束；交付过的、这期间你又开了新请求的不改。对齐请求时同一条请求照旧不重交（`alignRequests`），跳过以后撤回。

### 下载请求（D1、D2）

`requestsOf`（`EpisodeRequests.kt`）只交请求、撤回自己的；排队、名额、建、停、删都在下载那边。下载列表读出来以前什么都不交、不撤（E13）。

- **交什么**：J2 说要下的集，照 R6.4 那一条，没有的照 R6.6 用的那一路上查到的。记录是要（换）的照样只交这一条（R6.1a：再下一份，本机已有的不动）；你挑的那条带着指定的文件的带上 `fileInTorrent`。要起网页内核的标着 `webView`。资源手里还没有的（重启后、查到的那条还没认回来）先不交。J1.2 重挑没挑定（`regroupPending`）时新的自动下载先不交。你挑的那一条下不成（J6.4）时照旧交着，那一份留着接着等。
- **撤回**（D2）：J2 说不下的集；此刻没有可交的（版本换了还没查到、那一条失效了）时，在下的那一份、资源没失效的接着下（O7 换版本不动在下的），别的撤回。
- **整机的挡**（缓存位置用不了、空间不够）与建的时候报的挡（`CreateHolds`）由下载那边报，规则照它出 J7.4 的原因（`StatusOf.kt`）与整机通知（`devicePauseOf`，N6）。名额照设置「同时下几集」经 `DownloadRequestPolicy` 给下载那边。
- **别处删到订阅下的那几份**（D7 / D8）：照删，交给订阅照 O12 办，不重下、这部的下载开关不变（见[下载监督](media-downloads.md#下载监督)）。
- **同一个种子**（`SameRelease`）：下不成的那条，同一个种子的别的那几条也不要。

### 选版本（J1）

什么时候选（`selectionWantOf`，自动的版本才选）：新订上、从指定改回自动（J1.1，R9 这台电视上点的当场选）、查完没有之后又播出了一集（J3.2 的节奏）、J1.2、J1.3。首播后两天内查完没有记成在等资源（`VersionMiss.waiting`），不告诉；过了两天的那次补查查完没有才告诉（`toldAtMillis`，N2）。

没有能查的分集（`Listing.kt`）：版本只在有分集时查。协调器照条目与排好的正片算 `unlistedOf`（没列正片分集、正片都没写日期、本机没有）与该有的时刻 `listingDueOf`；过了时刻规则记一个带原因的 `VersionMiss`（`Verdict.Unlisted`），告不告诉照 `unlistedToldAtOf`（同上两天；这台电视上订的订阅时的提示已经说过为什么，一直记成在等）。

自动挑版本（协调器挑、J1.1~J1.3 重挑、预览）只照偏好，不看本机有什么（J1.7）。本机那一路由 `LocalRoutes`（`schedule/LocalRoutes.kt`）照各存储的下载列表现算（`routes`，作品 → `LocalRoute`；只算下完的正片，本机的各份增删、下完时跟着变，不存进订阅记录）：每份照当初那条资源认线索（`ungradedVersionOf`），按 T4 合并跨站的同一路，取集数最多的那一路；一样多时交选源服务照打开列表时那套偏好排（`forPreferences`，整季地认），排不了（这一集的资料读不出、选源器没准备好）照偏好里类别的先后、再照版本键；版本照「不满足偏好」建。它只给整部版本列表的第二行与「已有下载」用（见下面版本列表一节），协调器不读它。

对最新一集问全部源（后台的跳过标了 `no-background-query` 的），各源都答过了或这一轮答不了时经选源服务分版本、只按偏好挑一个，再照附加规则定下。连载中新订上、重查时，上一集有、最新一集还没发的版本也算（`Version.behind`）。一路平常晚多久照它最近 4 集的发布时刻比播出算（`VersionRules.recentLagsOf`），挑定时记进版本（R8）。一个源都没答上来不算查完，30 分钟后再来（J3.3）。照类别先后排在前面的那几类先答完、挑得出满足偏好的，不等后面的类别（`leadingAnswerOf`）。

先后（`SelectionQueue`）：一次一部，有人要的（`SelectionRequest.userAsked`）排在后台的补查、重挑前面，查询照用户按的档（`Interactive`）；后台的照 `Bulk`。同一种原因的选版本算一批（`SelectionBatchState`，任务格的进度照它）。

### 通知

新剧集通知（`newEpisodeNoticeOf`，N4）与整机挡着下载的那一条（`devicePauseOf`，N6）照规则判，界面照协调器的 `status` 算，记录只存留着的那几条（`NewEpisodeMark`）。照「播出后」通知的不下载作品（基础订阅总是，`everyEpisodeOf`）每集播出就提醒：盯最近播出的那一批与下一批（`scheduledEpisodesOf` 的 `everyEpisode`、`latestAndNextBatches`），新剧集通知照 `newEpisodeNoticeOf` 的 `everyEpisode`。基础 / 高级订阅（`SubscriptionSettings.advancedOn`）：订上时的下载开关、导入、协调器都照 `applied()`（基础订阅不下载、照「播出后」），切换走 `SubscriptionCommands.setAdvanced`（切到基础时打开了自动下载的照 O4 关掉）。手机与 iPad 的定时提醒照 `BasicReminders.plan`（`schedule/BasicReminders.kt`：接下来 3 周以内、每部至多 3 条；看过了的已发提醒的编号）。N1 的「自动下载 N 集」是 `SubjectStatus.toDownload`（记了要、还没交付、已经播出）。N3 照每集的问题（`EpisodeProblem`）写。见[通知](../notices.md)。

## 每集到哪一步（J7）

不存状态机，每次照事实现算：`statusOf`（`StatusOf.kt`）收集事实（`StageFacts`），`stageOf`（`EpisodeStages.kt`）从 J7.1 往下取第一条成立的，十种取值（`EpisodeStage`：`NOT_AIRED`、`PROBLEM`、`DOWNLOADING`、`HELD`、`DOWNLOADED`、`DELETED`、`SKIPPED`、`AVAILABLE`、`WAITING`、`NO_VERSION`）。`EpisodeStatus` 另带：

- `problem`（`EpisodeProblem`，R6.7 / R6.8）：断更还是下不成、从几点起、原因与时限、是不是你挑的、本机旧份还在没有、来源打不开、在所有来源里找到哪一步（`SearchState`）、别的版本已有（J5.2，`OtherVersion`）、预计更新时刻；
- `hold`：J7.4 挡着的整机的事（`requested.hold`、整机的挡，或这一路的源被网盘登录挡着）；
- `download`：订阅下的那一份与它实际从哪一路下的（界面跟整部此刻的版本比，不一样的标「其他版本」）；
- `watchableAtMillis`（T13，新剧集通知照它）：下载的作品要交付了，不下载的要用的那一路上查到了；
- `unplugged`：下好的那一份所在的盘没接上（J7.5「存储设备未连接」）。

对外是 `SubscriptionCoordinator.status`（`SubscriptionStatus`）与选版本的进度 `selection`，界面经读模型 `SubscriptionLiveView` 读；打开下载的选集弹窗经 `SubscriptionLiveView.downloadChoices` 读每集勾不勾、本机有没有、跳过、看过、删过。

## 版本列表

`VersionListing`：对一集（没指定时是最新播出的那一集：连载中的照自动选版本同一个判断 `selectionEpisodeOf`，选不出不查、`VersionListView.unlisted` 写为什么，这个结论只照本地的分集表判、每次打开（`refresh`）都再判一遍，选得出了清掉旧原因照常列；连载中的上一集有、这一集还没发的版本也列上）向启用着的各源各交一个查询（照搜索名搜；打开时 `Event`，按刷新 `Interactive`；标了 `no-background-query` 的只在按刷新时查），交来的结果经选源服务按线索分成版本（`versions`），叠上每一路平常晚多久与「更新更快」（`VersionRow`）；外面一层是各源的情况、列的时刻、旧了没有（`VersionListView`）。外站答上来了而选源器一时分不了组的，行与刷新时刻照上一次的，隔 `PREVIEW_RETRY` 照这一次的结果再分，分出来了才记列完、续期（最多等 `LIST_TIMEOUT`，之后下次打开再分）；有外站没答上来的那一次同样等着分组，分出来以后照没查全算（`partial`，不记列完、不续期）。这一集的、连载中照上一集认版本时上一集的查询资料读不出（`facts.episode` 为 null，J3a 没准备好；`readInputs`）时不查不存、不当成查完没有，记下次再读的时刻（`unreadyRetryAt`，照 `NOT_READY_RETRY_FIRST` 起翻倍、至多 `NOT_READY_RETRY_MAX`），读得出了接着列；预览这期间发 `VersionPreviewState.NotReady`（flow 不结束，读得出了接着发结果），不照手上旧的那一份算（`PreviewSource.of` 先看 `unreadyRetryAt`；换到新一集重列时，上一集那一份的输入 `inputEpisodeId` 与 `VersionListView.episodeId` 对不上也不算）；这期间再打开（`refresh`）当场再读。列完了外站一个都没答上来、这一集也没有以前的结果时预览发终态 `VersionPreviewState.Unanswered`（界面写「暂时无法查找版本」，不自己重查，下次打开再列）。

- 列完的一份到下一集开始找的时刻或存满 7 天就旧了（J1.6），取早的；没旧的照存着的显示，旧了的照显示、后台重列。`refresh(force = true)` 要晚于此刻，照查。
- 各源交出的结果留在内存里，换一套偏好时对同一份结果重分，不联网。
- 这个进程里第一次列（还没有行）攒一批出一批：一批答复到了先等 `BATCH_WINDOW`（1 秒，从这一批第一份答复到的时刻算，后来的不往后推），这期间答完的源一起分组出行，不等全部源；之后到的另成一批；都答完了当场分。只有答完的源算它那一批的（还在查的源交出一半的不算）；只有本机缓存答了、还没有结果时不分。照存着的答的源一般一秒内都到了：订阅时后台照先答完的那几类先定下版本，接着打开列表时第一批正好是那几类、就是挑版本时分过的那一批，直接拿来用、不再分。重列时照旧显示旧的，列完整份换上。「已下载」那一行（本机那一路）与上次列过的旧行照旧当场就在。
- 分组只在输入变了时做：这一份结果的 mediaId、上一集、偏好、范围跟分出现在这些行的那一份（`Listed.grouped`，`GroupedFrom`）一样就沿用那些版本，
  只重算平常晚多久、更新更快（`rowsFor` → `decorated`），行一样连对象都不换；结果也沿用同一份（预览照 `===` 认没变）。后到的一批答空的、
  重列（没查全的每次打开都重列；要登录的网盘不算没查全，它登录后再打开重列一次，见 `signedInSince`）、重读照存着的，结果没变都不重分。要分的交选源服务：分好的在那里记着，跟后台挑版本、预览共用
  （见[选源服务](media-selector.md#选源服务)），所以订阅时后台挑过版本，接着打开整部的列表第一批就直接出行。
- 给界面的 flow（`versions`、`preview`）在收的那一方的线程上走（不 `flowOn`），只有分组本身在选源服务的计算线程上，手上有的不排在别人的分组后面。
  列着的那一份一变先发手上的行（给了弹窗里没保存的偏好时，是这条 flow 上次照那一套分的，不闪回这部此刻那套的），要重分的分好了再发；
  只有这一部这一集的那一份换了才发（`entriesOf`，别的部、别的集在列不算）。界面打开的第一帧用 `viewNow`（读模型 `SubscriptionLiveView.versionsNow`，
  订阅记录照已经读进来的）当场拿上次列到的，不挂起；这个进程里没列过、记录还没读进来为 null。
- 本机那一路（J1.7，`localRoutes`）：整部的列表带上它（`VersionListView.local`，`withLocal`），这一份还没列出来时也有（`listing` 写在列）；列到了同一个版本键的那一行就用那一行（照偏好分的），没列到照本机那几份建；它不并进 `rows`、不改先后（同一路照常在自己的位置）。`versionChoicesOf(…, local = view.local)` 给出 `VersionChoices.local`，界面放在「自动」下面那一行，选了就是指定它；正在用的就是它时为 null。单集的列表不带。预览（`preview`、`previewNow`）只照列到的那一份与偏好挑，不看它。读模型 `SubscriptionLiveView.localRoutes` 给界面当场读各部有没有本机那一路（「已有下载」）。
- 预览：这一部、这一集、这一套偏好上一次挑的先发（`shownPreviews`，至多记 `PREVIEWS_KEPT` 份），算好了再发新的；选源器一时准备不好时有上一次的就不发
  `Pending`。偏好与列表那一份一样时直接用列表分好的。界面打开的第一帧用 `previewNow`（读模型 `SubscriptionLiveView.versionPreviewNow`）当场拿上一次挑的。
- 日志：每列一次打一行（这一部这一集、各源答回来几回、其中输入变了要分的几回、用了多久）；选源服务每真分一次打一行（哪部哪集、几条结果、几个版本、
  几毫秒、为什么分：`first`、`results changed`、`preferences changed`、`episode or scope changed`）。
- 照存着的答的源标着那份是几点查回来的（`SourceListing.Done.storedAtMillis`）；进度只数这一次真发请求的源。
- 本机那几份（`localCopyVersions`，界面经 `SubscriptionLiveView` 读，只给单集「更换资源…」用）：这一集本机的每一份（`localCopiesOf`，同一个完整身份只一份）各成一行，照它当初那条资源用这部此刻那套偏好经选源服务分（同版本列表的口径，一份一行、`occurrences` 为 1），不联网、不跟列表合并（界面照同一条资源 `isSameResource` 合并，订阅设计 O10、T12a）；查询资料读不出、选源器没准备好、分不出这一份时照「不满足偏好」列（`SourceSelectionService.ungradedVersionOf`，类别照偏好里的类别先后），认不出线索的不列，读不出本机各份为空。
  界面收 `localCopyVersionsFlow`（读模型同名）：本机各份一读出来当场照「不满足偏好」发一份，不等这一集的资料、不等选源器；照偏好分好了再发一份（一样的不再发）。每一回打一行日志（几份、当场发出用了多久、读这一集的资料多久、分好多久）。
- 各源的名字从第一份起就有：开列的那一刻还没有各源情况的，先把要查的那几个照在查（`SourceListing.Searching`）放进 `sources`；本机那一行刚出来、这一份还没列出来时（`viewNow` 合成的那一份）照上一次读到的能查的源（`knownSources`）写在查。

## 存的文件

都在数据目录顶层（main 的 `JsonUserDataFile`：读不懂的改名留 `.unreadable`）。订阅记录的两份读出 IO 错时（`SubscriptionRecordStore.readFailed`）给空的、两份都不写，1 分钟后再读：

| 文件 | 谁 | 内容 |
|---|---|---|
| `subscription_store.json` | 订阅记录（整机） | 订阅着的（R1、R2、R5–R7）、各部的版本与 R9、设置、收藏联动的清单、新作通知、取消过的 |
| `subscription_profile.json`（别的用户加后缀） | 订阅记录（按档） | 收藏联动看到的、收藏通知、留着的新剧集通知；换电视跟着人，删档跟着删 |
| `subscription_coordinator.json` | 协调器（整机） | 错峰的数、各部记的（`SubjectMemory`：各集变成要看的时刻、正在选的那一次与再来的时刻、上一次没查到的那次查询、在同一路上换的那几集、R10 用的那一路上已经有的集、J1.3 偏好变的时刻、J4.1 这一路也出现过的别的站）；不订了的去掉，取消再订的从头记；换电视不搬 |

订阅还用到 main 存的：查询中心存着的结果（缓存目录 `query-results/`）与各站的账、站点冷却、下载的请求与归属（`download_requests.json`）、下载没进度累计的（`download_stalls.json`）。

## 控制台

debug 包的 `api/debug/prep*`（ui-tv 的 `RemoteDebugSubscriptionSchedule`，各接口见文件头）：

- `GET api/debug/prep`：协调器现在的样子（选版本被什么挡着、整机挡着、下次醒、选版本的进度）、各部的版本与每集记录、每集现算的阶段；`decisions` 是最近的决定（`SubscriptionDecisions`：时刻、作品、动作、原因、照哪一次查询定的 `query`；每条也写进应用日志 `Subscription decision`）；`coordinator` 是规则给的需要、要下的、协调器为各部记的；`preferences` 带两套版本偏好此刻的值。
- 动手的：马上重算一遍（`prep/run`）、列版本（`prep/versions`）、要下 / 删几集（`prep/request`、`prep/delete`）、标看过（`prep/watched`）、丢掉一集各个查询存着的结果（`prep/unlook`）、把一集当场算成过了预计更新时刻（`prep/late`，只拨给规则的时刻，放在内存里）、改两套版本偏好（`prep/pref`）、各站的次数与冷却（`prep/cost`）。
- 测订阅用的：从干净状态开始（`prep/clean`）、订上 / 取消 / 开关下载（`prep/subscribe`、`prep/unsubscribe`、`prep/switch`）、换版本（`prep/version`）、新作通知（`prep/newworks*`、`prep/series*`）。

查询中心的状态与日志在 `api/debug/queries`，下载监督的各份与问题在 `api/debug/downloads`。

## 单测

测试名里带验收行号（A1–A55、B 项）的照那一行验；没带的在函数上一行注释里写着（`// 验收 B10`）。

- 规则：`WantedTest`（J2）、`NeedsTest`（要的查询、想不想选版本、下次醒）、`LatenessTest`（T10 / T10a、J4）、`JudgeTest`（结论）、`EpisodeSearchTest`（J3.2 / J3.3）、`EpisodeRequestsTest`（D1 / D2）、`EpisodeStatusTest`（J7 与每集的事实）、`ListingTest`（没有能查的分集）、`NoticesTest`、`SelectionQueueTest`、`SelectionBatchesTest`、`SameReleaseTest`、`VersionRulesTest`、`VersionPickTest`、`VersionBehindTest`、`MissDetailsTest`；共用的场景在 `RuleFixtures`；
- 协调器：`SubscriptionCoordinatorTest`（真的查询中心、选源服务与下载监督，记录给假的 `CoordinatorBench`：验收里要跑一整轮的场景）、`CoordinatorRecordsTest`（读写记录那一层、`episodesEdited` 让着你改的）、`SettledAnswersTest`、`SelectionRunsTest`、`CollectionRefreshesTest`；
- 版本：`VersionListingTest`、`SubscriptionVersionPreferencesTest`；
- 记录那一层：`SubscriptionRecordStoreTest`（读写、换电视并进来 E15）、`SubscriptionCommandsTest`（O1–O14、D7 / D8）、`CollectionBindingsTest`、`SeriesNewWorksTest`、`SubscriptionAutomationTest`、`SubscriptionNoticesTest`、`SubscriptionBorrowedLineagesTest`；读模型：`SubscriptionLiveViewTest`、`PickingViewTest`、`VersionChoicesTest`；控制台清空：`SubscriptionDebugTest`；后台起 BT 服务：`SubscriptionBtReviveTest`；
- main 那一层：查询中心、选源服务、下载监督各有单测，见各自的文档。
