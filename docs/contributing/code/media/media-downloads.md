# 下载管理

页面位于 `app/shared/ui-download`，业务与存储代码位于
`app/shared/app-data/src/commonMain/kotlin/domain/media`，分工如下：

| 位置 | 职责 |
| --- | --- |
| `ui-download` 模块 | 展示下载状态，管理页面选择，转发用户操作。 |
| `domain/media/download` 包 | 下载实体与管理器，添加下载的选源会话，批量暂停、继续和删除。 |
| `domain/media/cache` 包 | 持久化下载记录，通过下载引擎执行传输和文件操作。 |

## 实体与管理器

[MediaDownloadManager][manager] 与应用同生命周期，聚合所有 `MediaCacheStorage` 的记录。
它为每条底层 `MediaCache` 记录维持一个稳定的 [MediaDownload][download] 实例：存储的记录实例不变时，
对应的 `MediaDownload` 实例也不变；记录被删除或被存储替换后，对应实例被关闭并释放其共享协程。
多个存储持有同一条记录（同一资源、作品、分集，`MediaCacheKey`）时，只保留注册顺序靠前的一个。不按展示用的 id（`MediaCache.cacheId`，由资源、作品、分集的哈希拼成，会撞）去重：两份不同的下载 id 撞了照样都列出；`findDownload(id)` 遇到 id 撞了的几份时一份都不认（返回 null，记一行日志），按 id 发来的暂停、继续、删除因此不会落到别的那一份上。删除本来就按完整的身份找（`deleteEveryCopy`）。
所以删除一行（`delete`、`deleteDownload`）要把别的存储里同一集同一资源的记录一起删掉（`deleteEveryCopy`）：
只删列出的那条的话，藏在后面的那条接着显示成同一行，看起来是没删掉。别的存储里没有这一集这个资源时不去碰它（BT 存储删除要拿它的锁）。

`snapshots(subjectId?)` 与 `downloadsForSubject` 在每个存储都给出首个记录列表后才输出；
`downloads` 是供同步读取的 `StateFlow`，在此之前为空列表。存储在应用启动时异步恢复持久化记录，
恢复完成前它们给出的列表可能为空，因此启动阶段的空列表不代表没有下载。
`findCaches` 直接读取各存储的当前记录，与刚完成的创建或删除保持一致，供弹幕缓存策略等同步判断使用。

`MediaDownload` 提供两样东西：

- `snapshot`：共享的热流，包含状态、进度、大小、平均速度、可播放性和正在执行的操作。
  进度与速度每秒最多更新一次；状态、可播放性与操作的变化立即反映。
  最后一个订阅者离开 5 秒后停止计算，再次订阅时立即重放最近的快照。
  列表增删导致观察者重新订阅时，上游的速度统计不会重置。
  底层统计流抛出异常时，快照变为失败状态并保持列表可用；下一次从无订阅者到有订阅者时重新收集上游。
- `operation`：已排队或正在执行的操作，由 `DownloadOperations` 维护，供页面显示忙碌。
  `pause` 只暂停进行中的下载，`resume` 只继续已暂停的下载，其他状态下不做任何事。

管理器的其他入口：`downloadStatusForEpisode` 直接由记录的状态与文件统计汇总某一集的状态，不计算速度，
供剧集列表和收藏进度使用；`overallStats` 汇总各存储的传输统计；
`createDownload` 在指定存储中持久化记录：任一存储已有同一资源同一剧集的记录时直接返回该记录；没有同一个资源编号的、而有同一个种子（别的站列出的，编号不同，`torrentHashOf`）的那一份时也返回它（`sameTorrentCopyFor`：照它自己的资源交给它所在的存储，不另建、不从头下），
默认存储由 `defaultStorageFor` 决定：按注册顺序取第一个支持该资源的存储；
BT 资源由 `selectTorrentStorage` 决定，一个种子只归一个引擎：已有该种子任一集记录的存储优先，
其次是正在播放它的引擎，最后是偏好（PikPak 能提供该种子时选它，否则 Anitorrent）。
种子归属以持久化记录为准；所属引擎不可用时，添加该种子的下载失败，已有记录保留。
片库不算归属：合集里下完移进片库的几集留着同一个种子的记录，同一个合集的其他集照常归下载它的引擎。
PikPak 恢复可用时，存储补回尚未恢复的记录，已有下载保留其文件句柄和统计订阅。
播放 BT 资源时自动保存的下载（`CacheOnBtPlayExtension`）走同一选择，并把实际播放的引擎作为提示；
同集切源产生的自动记录在切集或退出播放时统一检查，未传输任何字节的记录被删除。
已有进度或已由用户转为持久下载的记录保留。PikPak 播放不产生自动记录：播放过的块写入该集的稀疏数据文件，
会话关闭时删除本次会话写入过、且未标记为保留的文件，同一种子中本次未写入的文件不受影响；
显式添加下载后该文件被标记为保留，下载跳过已播放过的块；删除下载时同时取消保留标记。

## 添加下载

[DownloadRequestSession][session] 为一个条目的若干剧集添加下载，按传入顺序处理，一集持久化完成后才处理下一集。
每集依次经过以下状态：

1. `Preparing`：从条目收藏信息中取得条目与剧集信息，并检查本条目已有的下载。
   若已有 `episodeRange` 覆盖本集的合集资源（包括本会话刚创建的），直接复用它，不再选源。
2. `AwaitingSelection`：创建条目级查询会话与选源器，等待用户通过 `select` 选定资源。
   查询在此期间持续进行，与选源弹窗是否可见无关。
3. `SelectingEpisodes`：选定资源后，取选源器 `subjectCandidates` 中与所选资源同一线路
   （数据源 + 字幕组）的条目级候选，连同 `select` 时一并给出的同线路资源（手动查找按位置为其他集生成的资源，
   排在前面），用 [planBatchDownload][planner] 为条目的每一集预览处置，
   得到每集的可下载 / 已下载 / 未匹配状态与将使用的资源标题（`DownloadEpisodeOption`）。
   该线路只覆盖当前这一话时跳过此步。用户通过 `confirmEpisodes` 勾选要一并下载的集，
   或通过 `backToSelection` 回到选源；两者都不重新查询。
4. `Creating`：选中资源并保存选源偏好（含弹窗内对字幕组、分辨率等的修改），
   然后按确认的集合重新规划，为发起下载的那一集及勾选的每一集依次通过 [AddDownloadUseCase][add] 持久化，
   一集一条记录；同一合集的多集共用同一个下载会话。持久化在应用作用域执行，
   会话在此期间被取消时正在持久化的这一集仍会完成，只是不再处理后续剧集。
   批量创建的集从待处理列表中移除，不再单独选源。

[planBatchDownload][planner] 是纯函数：已有记录的集标记为已下载；已有合集覆盖的集复用该合集；
用户点选的资源固定给发起下载的那一集，它是合集时也覆盖其包含的其他集；其余的集在同线路候选中做贪心集合覆盖，
每轮取覆盖最多未处置集的合集（已知集数的合集优先于只知道整季的），合集至少覆盖两集才压倒单集，多个合集可以拼接；
剩下的集取第一个覆盖它的单集资源，没有单集时才用合集；都没有则为未匹配。
只要候选中有资源覆盖某集，该集就总是可下载，与勾选了哪些集无关。

任何一步失败都以 `Finished(error)` 结束会话，已经创建的下载保留。`cancel` 取消查询、停止等待并跳过剩余剧集。
`select` 只接受当前正在等待选源的那一集；`confirmEpisodes` 与 `backToSelection` 只在选集时有效。
这些方法可在任意线程调用。
会话由 `DownloadRequestSessionFactory` 创建并随传入的父作用域取消；页面 ViewModel 用自己的作用域创建会话，
离开页面即取消尚未选源的请求。

`AddDownloadUseCase` 是用户发起添加的提交步骤：持久化成功即视为添加成功，弹幕缓存与统计事件在后台进行，
其失败不影响结果。

## 已有下载：观察与操作

页面通过 `MediaDownloadManager.snapshots` 观察下载，把 `DownloadSnapshot` 映射为列表项，
`operation` 非空的项显示为忙碌并禁用相关按钮。

[DownloadOperations][operations] 在应用作用域串行执行暂停、继续与删除：同一时刻只有一个操作在执行，
批次按提交顺序排队。`submit(ids, operation)` 在提交时固定目标集合并把它们标记为忙碌，
已不存在的 id 被忽略，已在排队或执行中的下载被跳过（页面已为忙碌的项禁用按钮）。
返回的 `Deferred` 给出执行时抛出异常的下载：页面关闭或停止等待都不会中断已提交的操作。
删除经由 `DeleteCacheUseCase`，它在删除记录后清理不再需要的弹幕缓存。

页面通过 `DownloadOperationRunner` 提交操作并累计失败数，失败提示由页面单独收集这个计数显示，
用户关闭提示后归零；它独立于页面状态流，页面关闭后不再统计。

## 下载监督

`DownloadSupervisor`（`domain/media/download/supervisor/`）收要下载的人（订阅）交来的请求，排队、建，当场删；
给出每条请求的结果、每一份的归属、在不在与问题。它不判该不该下、下哪一条，那是要的人的事；
播放时的让路照旧在缓存层（`PlaybackYieldingGate`、`TorrentPlaybackYield`）。

- **请求** `DownloadRequest(owner, subjectId, episodeId, media, fileInTorrent, handsOver, picked, webView, lineageKey, requestId)`：一个人一集至多一条，存在 `download_requests.json`（`DownloadRequests`），重启照建。
  - `submit(request)`：同一个人同一集同一条资源、同一个请求编号（`requestId`，订阅设计 7.1b 的当前请求）的是同一条，重复交不多建；
    换了资源或换了请求编号的是新的一回（`generation`），顶替旧的：旧的那一回建的、没下完的停下删掉，下好的留着。同一条资源换了编号也是新的一回，
    建不成的次数从头数（订阅在你再挑同一条时照新编号交）。
  - `fileInTorrent`（订阅设计 O10b / D1，你在「更换资源」里长按挑的种子里的文件）：种子里的完整路径，建缓存时交给 `AddDownloadUseCase`，
    进缓存的 `EpisodeMetadata.fileInTorrent`，引擎照它取那个文件；没指定为 null，照平常的挑法。
  - 换资源、换版本是新的一回：旧的那一回建的、下好的那一份留着（订阅设计 R6.1a：再下一份，旧的不动），下载这边不删下好的。
    接替（`DownloadRequest.handsOver`，订阅 J6：照版本取的、替你挑的停滞了、找到了这一条）：停滞的那几份在这一条的那一份建起来（列出来）以前不当顶替的删，
    接着下、照占名额；建起来以后停下删掉（日志「handed over」）；这一条建不成、被撤回都留着，下好了照常交付。归属记着建它的请求是不是亲手挑的（`OwnedCopy.picked`）。
  - `withdraw(owner, episodeIds)`：不再要了：没下完的停下删掉，下好的留着。`withdrawOwnersExcept` 撤回订阅记录里写明不订了的（取消了的、取消再订的上一次）；记录里没提到的作品不撤。
  - 每一轮先认领、再清旧份、最后建：新的一回还没有它的那一份，而同一个人同一集已经有一份是要的那一份（换回原来那一条、又点了正在下的那一条、别的站列出的同一个种子），认作这一回的接着下，不另建；认领在清旧份之前，接上的不会先被当成顶替了的停下删掉（订阅设计 A183）。这一集已经有同一个身份的一份（资源编号一样，取的哪个文件都算：一个身份只有一份，换文件走链），或别人已经有要的那一份时，也不另建。
    同一条资源照种子认（`isSameResource`：资源编号一样，或 `torrentHashOf` 认出的种子一样；几个站列出的同一个种子编号不同，订阅设计 T12a），
    各份带着自己的种子（`SupervisedDownload.torrentHash`）。建下载交回的是本机同一个种子的那一份（`createDownload` 照种子认）时，归属照那一份自己的资源记
    （`OwnedCopy.mediaId` 取 `cache.origin.mediaId`），完整身份对得上，不当成请求那一条另建。
    请求钉了种子里的文件（`fileInTorrent`）时，那一份（编号一样的也算）此刻还得取着那个文件才算要的那一份（`holds`：当场照 `copyFileStateOf` 查，BT 照记录、片库照记下的路径，认不出的不算；不用列表里汇总的，刚换了文件、汇总还是原来那个文件的样子时不会冒充；编号一样而还取着原来的文件的那一拍不认领也不另建，换好了再认领，A184）。这一集有钉了文件的请求时，这一集各份（谁的都算，含手动缓存）带着此刻取的文件与它下完没有（`SupervisedDownload.file`），订阅照它判那个文件到手没有。`localMediaOf` 给这一集本机同一条资源的那一份当初那条资源，订阅换资源、换文件时照它记。
  - 建不成的隔 `CREATE_RETRY`（5 分钟）再试，连着 `DownloadProblems.CREATE_ATTEMPTS`（3）次不再建，等要的人换一条（`RequestStatus.createFailed`）。
    视频地址那边明确拒绝的（缓存引擎抛 `CacheCreateRejectedException`：地区被拒、拒绝访问、链接失效、证书不受信任，下载层建分段时照 HTTP 状态与原因分出来，只记在内存里，`HttpDownloader.creationRejectionOf`）
    当场再建一次（建时重新解析，拿到的是新地址；头一次被拒的那一回不计进次数，前面几回一时建不成的也照样再建这一次），新地址还被拒就不会自己好了，这一回直接算建不成（`StoredRequest.rejection` / `RequestStatus.rejection`，订阅照它记 `FailWhy`）；
    断网、超时、服务器出错照旧隔 5 分钟；整机没网（`offline`，同下面「问题」里的口径）时不建，也不计进次数，联网后照常建；
    这一回建的那一份没了（`RequestStatus.copyGone`：下载列表与持久记录都没了，谁删的都一样；盘拔了、读不到的不算）不再建，同一条请求再交也不建；要的人开了新请求（新的请求编号）才照新的一回建。订阅照它记这一集跳过（订阅设计 E9 / D10）。
- **当场删** `deleteNow(cacheId, key)`：订阅里用户按的删除（订阅设计 O12「删除下载」、O2 取消订阅时勾的删除）经这里删，同缓存页删（`MediaDownloadManager.deleteDownload`），
  删完返回：删成了或已经不在的为 true；删不成（BT 服务没连上、删超时）、认不清是哪一份的为 false，由调用的那一头当场说没删成，这里不记着再删。
  给了完整身份（`key`，`MediaCacheKey`：资源、作品、分集）的只删对得上的那一份，展示用 cacheId 撞了的别的一份不动；没给的照记着的归属认，没记归属而 cacheId 撞了几份的一份都不删（`CancelOutcome.AMBIGUOUS`）。
  删成了的那一份不再记归属，建它的那一条请求记成那一份没了（`copyGone`）；订阅自己删的那几集先在同一次写里改了记录、撤回了请求，所以不会再触发 E9。
- **换文件连同认集** `changeEpisodeFiles(chain)`（订阅设计 O10b）：经 `MediaDownloadManager.changeEpisodeFiles` 一次办完一串：一开始那一集改取种子里的另一个文件（种子目录里的改指，身份（cacheId、`MediaCacheKey`）不变、回到没下完；片库里的那份认给下一集，这一集本机没了，由订阅照新文件另下），换下来的依次认给用户挑的那几集，最后一份用户选了「不属于任何一集」的删掉。往下那几集身份不变、换成被认上的那一份（下好的当场就是下好的），所以都不会记成那一份没了。办成了一开始那一集记着的下好时刻去掉（`OwnedCopy.finishedAtMillis`：下好的是原来那个文件，照新的文件下好再记）。结果里被认上的那几集（`assigned`）订阅记交付；问完以后变了（`STALE`）、在播（`PLAYING`）、片库在搬（`LIBRARY_MOVING`）、办到一半出错（`FAILED`，已原样还原）都什么都没动；一开始那一集那份不认就要删（网盘、片库而没认给哪一集）回 `NEEDS_DELETE`，由订阅在红字确认以后经 `deleteNow` 删。
- **别处删**：缓存页（`DownloadOperations` 的删除）、手机控制台、「标记看过后删除缓存」照它们自己的删法当场删，不经监督、不交给订阅。
  删到订阅下的那几份，监督在下一轮照列表与持久记录看到它没了（`GONE`），归属去掉、请求记 `copyGone`；订阅照确定的事改记录：交付过的照旧是交付，当前请求那一份没了的记跳过（订阅设计 D7 / D8 / E9）。
- **排队** `DownloadQueue`（纯函数）：
  - 分集资料本地还读不到的请求（`subjectOf` 给不出条目与这一集）先不排：不占名额，名额给建得了的，请求留着，读到了再排（不然排在最前的一条一直挡着后面的）；
  - 整机挡着（`deviceHold`）、要的人暂停着（`DownloadRequestPolicy.paused`：订阅关着）时都不建；
  - 建时报过挡的那一类（`CreateHolds`：BT 服务连不上只挡 BT，网盘没登录、空间满只挡那个网盘）到点（10 分钟）放一条过去再试，别的类照建；
  - 要起网页内核的（`DownloadRequest.webView`）播放页在眼前时不建，一次至多建一份；
  - 订阅的、在下的占名额：BT 按种子数（同一个种子的几集算一个，至多 `MAX_ACTIVE_TORRENTS` = 6 个），网盘与在线按集数
    （至多 `DownloadRequestPolicy.maxActiveOthers`，订阅照设置里的「同时下载」给）。订阅外的下载不占；读不到的（`UNREADABLE`：盘拔着，记录留着）不占；
    用户在缓存页暂停着的（`SupervisedDownload.pausedByUser`：状态是暂停、不是监督因空间停的；给播放让路不算暂停）不占，继续以后照常占
    （名额满着时不再放新的，已经在下的不停）；重启后存储还在从持久记录里恢复、列表里还没有的那几份（`SupervisedDownload.restoring`：
    `UNREADABLE` 而所在存储的 `MediaCacheStorage.restoring` 还是 true，BT 要等服务连上才恢复得出来，`MediaDownloadManager.restoringEngines`）照旧占，
    不然恢复完一下超出名额；恢复完了还没有的才算读不到、不占；
    正在建、下载列表还没同步的（`PENDING`）照旧占；停滞着的（`Stalled`、`NoTorrentInfo`：还在接着下）照旧占，不另设上限：一直换不到的死种占着名额，直到换掉、下好或被删；下到一半出错的（`Failed`）不占。
    接替停滞那一份的请求（`handsOver`）只用旧份实际释放的名额：名额满着也放（不然替换的排不上、旧的也删不掉），建起来以后旧的删掉，名额回到原数；别的请求照旧等名额。
    一个旧名额（同一个种子的几集算一个）只借给一条（`DownloadQueue.Admission.borrowedSlot`，记进归属 `OwnedCopy.borrowedSlot`）：
    借的那一份还没下完、旧种子还被别的集占着时，接替同一个旧种子其余几集的请求照常等名额；借的那一份下完了、旧种子还占着，再借给下一条；
    旧种子都删了，借的那一份照常占名额。所以整季包几集一起换时同时只多一个，一集换一集照旧可以暂时多一个。停滞的是 BT、接替的是网盘或在线（或反过来）时，
    新的那一类照旧多放一份，直到有一份下完。
  - 放行的一条条照先后建（`AddDownloadUseCase`），建的条目与这一集从本地读（`subjectOf`，不发请求）。
- **归属** `DownloadOwner`：`Subscription(subjectId, subscribedAtMillis)` 或 `Other`（用户自己建的、播放自动缓存的，没记归属的都是它）。
  - 归属与请求存在同一个文件里，不写进缓存元数据：下载与它的持久记录都没了以后，还要认得出那一份是谁的、哪一回请求建的。
  - 归属按 cacheId 记，认的时候还要完整身份对得上（`OwnedCopy.key` = 资源、作品、分集，`MediaCacheKey`）：展示用的 cacheId 是哈希拼出来的，会撞，
    id 撞了的别的一份不算这一份（照 `Other` 列出，它下完不算这一份下完，撤回、顶替删的不是它）。监督自己删的时候照记着的完整身份找那一份；
    没记归属的（只给 cacheId 要删的）id 撞了几份时认不清，一份都不删，记一行日志，当场返回没删成（`CancelOutcome.AMBIGUOUS`）。
  - 正在建的那一份在下载列表里先冒出来、归属还没记下时，照正在建的那一回认（不会有一刻算成别人的）。
  - 下好的时刻（`SupervisedDownload.finishedAtMillis`）：这个进程里看着它下完的那一刻，记了归属的那份同时存进归属（`OwnedCopy.finishedAtMillis`），
    重启后照存着的；别人的、进程起来时就已经下好而没记过的不知道（为 null）。订阅的新剧集通知照它算下载着的作品的「能看了」的时刻。
  - 删成了（`GONE`：缓存页、手机控制台、看过后删、订阅的删除下载都是）那一份的归属当场去掉，删了就不再算谁的：同一集同一条再手动缓存
    （同一个 cacheId）是新的一份，没记归属（`Other`），不会被认回去、被当成撤回删掉；建它的那一条请求记成那一份没了（`copyGone`，不再建）。
    读不到的（`UNREADABLE`）留着认得出。换设备时这个文件不搬（缓存不跟着搬）。
- **在不在** `Presence`：
  - `PRESENT`：在下载列表里。
  - `UNREADABLE`：所在的盘没接上、在搬、没权限、刚接回来在恢复（`DownloadSnapshot.locationUnreadable`）；
    或下载列表里一时没有而持久记录（缓存元数据）还在（BT 还没恢复、片库还在扫）；谁建的都算（没记归属的照缓存元数据算出同一个 cacheId）。不算删了。
    读不到的那一份下没下完照知道的给（`finished`）：监督建的看归属里记的下好时刻（重启后也在），别的看这个进程里见过它下完；都不知道为没下完。
  - `PENDING`：刚建不到 2 分钟，记录还在异步写。
  - `GONE`：下载列表里没有，持久记录也没了（在下载管理里删的、看过后删缓存的）。
  - 各存储都读出首个列表以前（`MediaDownloadManager.loaded`）不出结果，不会把还在读的当成没了。
- **问题** `DownloadProblem`：
  - `NoTorrentInfo`：BT 30 分钟拿不到种子信息，从这次进程里第一次看到它在等种子信息的那一刻算（重启后从这次看到它起算）。
    暂停着的（用户、空间）不判，先看暂停再看等了多久；暂停的那段不计，继续以后从继续那一刻重新计（`ProgressWatch.observe(paused)`）。
  - `Stalled`：应用开着时进度连着没动够久。门槛：订阅建的 BT 照订阅设置「BT 下载停滞时限」（`DownloadRequestPolicy.btStalledAfter`，
    1、2、6、12、24 小时或不限，出厂 2 小时；判的那一档记进 `Stalled.settingHours`，订阅照它告诉用户），手动下载、播放时缓存的 BT 2 小时，
    网盘与在线 30 分钟。下完的、读不到的、暂停着的、因空间停着的不判。
  - 没进度怎么算（`ProgressWatch`）：只在该有进度时累计（在下、没因空间停着、没在等种子信息、没在给播放让路（`yieldingForPlayback`、`waitingForPlayback`）、BT 服务连着、整机有网、读得到），两次看之间至多计 5 分钟
    （`DownloadProblems.STALL_GAP`：隔得更久是进程被冻住了，不算开着）；进度一变清零。BT 按整个种子累计（组键是名额键 `DownloadQueue.slotOf`，
    别的是这一份自己）：同一个种子的几份（订阅的、手动下载的、播放时缓存的）里有一份进度动了整组清零，有一份该有进度而没动时这一拍计进整组（一拍只计一次）；
    整季包按文件顺序一集一集下（`TorrentFileDownloadOrder`），排在后面的几集进度不动，但前面那集在动就不算没进度；整组满时限没动，组里各份照各自的门槛一起判。
    一拍里各份都看过才判（`ProgressWatch.stalledOf`）。累计的按组存进 `download_stalls.json`
    （`DownloadStalls`，隔 2 分钟写一次，换设备不搬；每组记累计与那时组里各份的进度）：进程起来读回，一份头一回看到可信的进度时跟存下的那时的进度一样就接着算（被收掉的那段不算），
    有一份不一样整组从零算；读回来以前不判。进度说不准的时候（BT 刚起来、统计还没出来，列表里照 0 显示）不比、不取走存下的，累计照旧，判问题照存下的。
  - BT 服务没连上（`DownloadSnapshot.awaitingTorrentService`：断开了、用户在 BT 通知里按了停止）、整机没网（`offline`，照 `QueryHolds.offline`：系统说没网或控制台模拟断网，各类下载都算）：设备那边的事，这一份不计没进度、什么问题都不判
    （`problemOf(serviceAway)`），等种子信息的计时也停着（起点往后挪），连上后接着算；订阅那边照它不换资源、不判下不成。
  - `Failed`：缓存层报失败（读不到的盘上报失败不算）；`episodeMissing` = 因为种子的文件里没有这一集（`MediaCache.isEpisodeMissing`），当场报，不等。
- **说不准** `SupervisedDownload.uncertain`（`DownloadProblems.uncertain`）：没报问题、又看不出真没问题的一份 —— 读不到的、BT 服务没连上的、整机没网时的各份、
  没在下的（暂停着、因空间停着）、进度还没读到可信的（重启后、BT 刚连上统计还没出来）、BT 在拿种子信息的（BT 重连、应用重启后从头拿，等够 30 分钟才判）；
  还没列出来、一时读不到的几份也是。报了问题的、下完了的说得准。要的人（订阅）对说不准的一份什么都不判：记着的原因不清，也不报新问题，读到了再照问题判。
- **什么时候重算各份** `downloads`：多一份少一份、哪一份的状态变了（下完、失败、在不在、等种子信息、大小、在合并）、「BT 下载停滞时限」改了当场重算；只是进度、速度变了不重算，照每分钟那一拍（`DownloadSupervisor.TICK`）带上最新的进度，判卡住的进度因此至多晚一拍。排队那一轮（建、停、再试）也只在去掉进度以后的列表变了、请求或挡变了、到了那一拍时走。所以列表里的进度至多晚一分钟，界面的进度直接读缓存（`MediaDownload.snapshot`）。
- **监督读哪种快照** `supervisionSnapshot`（`MediaDownload` 的扩展，SupervisionSnapshot.kt）：监督常年订着本机全部下载（别人的也在内，几十份），所以不读界面用的 `MediaDownload.snapshot`。那个快照每份带两个计时器（速度均值、按秒采样），每秒醒两次，几十份常年开着就是每秒上百次唤醒压在 Default 调度器上，订阅协调器一轮里的每一步都要排队等线程，一轮可以拖到几十分钟。
  - 监督快照不带计时器：进度、大小直接取缓存推来的 `fileStats`，不算速度（恒为未知）；状态类（状态、等 BT 服务、等种子信息、给播放让路、盘在不在）照各自的推送立刻变。
  - 不订 `downloaderStatus`：那个在 BT 任务起来以后每秒同步查一次 BT 服务（节点、任务状态），只给缓存详情页看着的时候用；常年订着会让每份 BT 都占着 Default 的线程等 binder。
  - 进度推得再密也只是这一份的值变了：监督只在形状变了与每分钟那一拍时重算各份，全机只有这一个计时器；判卡住（`ProgressWatch`，按种子累计）照每一拍读到的各份最新进度算，口径照旧。
  - 别处常年在后台订快照的也要先挑出自己那一类：网盘离线下载服务数自己在下的有几份时用 `MediaDownloadManager.snapshotsOfEngine`，这一类一份都没有就一份快照都不订。
- **整机的挡** `deviceHold`：设置里选的缓存位置用不了（`MediaCacheLocations.selectedLocationState`）、
  新缓存要放的位置空间不够（`DownloadSpaceGuard.LOW_SPACE_BYTES`）。建 BT 下载时 BT 服务连不上、建网盘下载时网盘要登录或空间满，建的时候报（`createHolds`）。
- **名额键** `slotKey`（`DownloadQueue.slotOf`，排队的请求与建好的那一份照同一个算）：BT 是种子（`torrentHashOf`；解析不出哈希的照资源 id），
  同一个种子的几集是同一个；别的是这一份自己。同时下几集按它数。
- 缓存管理页的下载行写问题与持续多久（「无法获取种子信息，已等待 35 分钟」「下载停滞，2 小时没有进度」），
  经 `DownloadManagementViewModel` / `SubjectDownloadsPresenter` 的 `problems` 读 `DownloadSupervisor.problems`；
  行里只带问题从几点开始（`DownloadItem.Problem.sinceMillis`），持续多久由下载行显示着时每分钟重算。
- debug 包的控制台 `GET api/debug/downloads` 列各份的归属、在不在、问题与整机的挡（`ui-tv/.../ui/remote/RemoteDebugDownloads.kt`）。
- 测试：`DownloadSupervisorTest`（请求、顶替、换资源旧份留着、撤回、当场删与删不成、那一份没了不再建、盘拔了不算没了、指定的文件交给建下载、重启照建、暂停与网页内核）、`DownloadOperationsTest`（串行执行）、`DownloadQueueTest`（排队）、
  `DownloadProblemsTest`（在不在、问题）。

## 页面接入

一个条目的下载页状态与操作封装在 [SubjectDownloadsPresenter][presenter] 中，它不是 ViewModel：
由持有页面的 ViewModel 创建，生命周期由 `close` 显式结束。独立的条目下载页的 `SubjectDownloadsViewModel`
随导航条目存活，在存续期间持有一个实例；全局页的 `DownloadManagementViewModel` 通过 `selectSubject`
随详情栏所选条目切换实例，切换时关闭上一个实例并取消其进行中的选源会话；新实例在下一帧才就绪，
详情栏在此期间显示与新实例首个状态一致的加载态（`SubjectDownloadsDetailPane(presenter = null)`），不会闪现旧条目或空占位。
全局页把分组里已知的条目名作为初始标题传给实例，标题不经历加载状态；条目信息加载完成后换成正式名称。两个页面的 ViewModel 都随导航条目存活，
旋转屏幕、切换底部标签或前进到详情页再返回，进行中的选源请求都保留。

条目下载页和全局页的详情栏共用 `SubjectDownloadsHost(presenter)`，统一挂接状态、选源弹窗、权限提示和错误反馈。
presenter 持有当前会话并把会话状态映射为页面状态：

- `Preparing` 与 `Creating` 显示为忙碌，此时其他剧集的下载按钮不可用；`AwaitingSelection` 与
  `SelectingEpisodes` 不算忙碌，行内仍显示下载按钮，点击可重新展示被隐藏的弹窗。
- `AwaitingSelection` 与 `SelectingEpisodes` 共用同一个底部弹窗（`DownloadMediaPickerState` 以查询会话为准，
  两步之间保持同一实例），分别显示选源视图与选集视图（`DownloadEpisodePicker`）。
  选源视图与播放页的[选源界面](media-selector-ui.md)共用页面，有自动匹配、手动查找与 BT 资源三种模式；
  会话里有 BT 源时默认 BT。手动查找的状态由 presenter 随 `DownloadMediaPickerState` 一起创建，
  点选的一集与自动匹配页点选的资源一样通过 `select` 交给会话，条目的其他集按线路里的位置生成的资源一起交给会话。底部弹窗的宽度不足以放表格，BT 列表与播放页 BT 资源页共用紧凑列表组件。
  选集视图列出条目的全部剧集，可下载的集可勾选，默认勾选本话及之后，并提供仅本话 / 本话及之后 / 全部的快捷选择；
  已下载与未匹配的集不可勾选。`Finished(error)` 对应添加失败的提示；取消或完成后不显示任何弹窗。
- 正在等待其他剧集选源或选集时请求新的剧集，会取消当前会话并为新剧集开启会话；正在准备或持久化时忽略新的请求。
  只有真正开启了新会话时才申请通知权限。
- 条目信息与下载列表在页面重新订阅时保留上一次的值，只有用户主动重新加载时才回到加载中。

`DownloadManagementViewModel` 观察全部下载，按条目分组并结合本地收藏信息展示。
多选范围由各自页面持有：条目页限定本条目，全局页可以跨条目选择。

资源查询与筛选的细节见[选源](media-selector.md)，底层存储见[媒体缓存](media-cache.md)。

[manager]: ../../../../app/shared/app-data/src/commonMain/kotlin/domain/media/download/MediaDownloadManager.kt
[download]: ../../../../app/shared/app-data/src/commonMain/kotlin/domain/media/download/MediaDownload.kt
[session]: ../../../../app/shared/app-data/src/commonMain/kotlin/domain/media/download/DownloadRequestSession.kt
[planner]: ../../../../app/shared/app-data/src/commonMain/kotlin/domain/media/download/BatchDownloadPlanner.kt
[add]: ../../../../app/shared/app-data/src/commonMain/kotlin/domain/media/download/AddDownloadUseCase.kt
[operations]: ../../../../app/shared/app-data/src/commonMain/kotlin/domain/media/download/DownloadOperations.kt
[presenter]: ../../../../app/shared/ui-download/src/commonMain/kotlin/ui/download/subject/SubjectDownloadsPresenter.kt
