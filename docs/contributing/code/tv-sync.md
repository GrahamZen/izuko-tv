# 设备之间同步

配对过的手机 (或平板) 与电视把各自记的观看数据合到一起, 之后两边一样: 播放记录、「继续观看」里删掉的番、本地用户的收藏与看过的集、订阅了哪几部作品。
同步的内容跟着账号走: 登录同一个账号的设备碰上了就补齐, 不经服务器, 见「跟着账号走」。
连过去的那台发起、被连的那台应答, 一次请求 (`api/sync`), 没有常连。下面照最常见的样子把发起的叫「手机」、应答的叫「电视」;
手机连平板、手机连 iPhone 或 iPad 是同一套, 不一样的地方见「被连的是手机或平板」。照上游的播放记录同步 (那边同步到 Ani 服务器) 的样子: 手机发「上次之后本机变过的」与「电视上次给的时间点」,
电视合进自己的库、回「那个时间点之后电视上变过的」与新的时间点, 手机再合一次 —— 每次只传变过的, 两边一有新的播放记录就能同步。
这是观看数据那一半; 弹幕屏蔽词、数据源、选源偏好这些走另一个接口, 见「观看数据以外的内容」。同步哪几项每台手机、平板各选各的, 见「勾选」。
手机什么时候发起、界面上怎么写见手机遥控的文档 (`tv-remote.md`「连上电视时同步」); 这一篇是两边共用的约定与电视这一头。

## 代码地图

| 位置 | 职责 |
|---|---|
| `app-data/.../domain/tvremote/TvSyncData.kt` | 请求与回包 (`TvSyncRequest` / `TvSyncResponse`)、身份比对 (`tvSyncMismatch`)、按集 / 按部的合并规则与「某时间点之后变过的」(`newerHistory` / `newerCollections` / `changedSince` / `subjectsDeletedBySync`), 都是纯函数 |
| `app-data/.../domain/tvremote/TvSyncStore.kt` | 读写本机这个用户的数据: 身份、播放记录 (只取变过的、合进来的记下时刻)、本地用户的收藏, 播放记录最后一次变的时刻 |
| `app-data/.../domain/tvremote/TvSyncLedger.kt` | 账本 (这个用户一份, 数据目录的 `tv-sync.json`, 多用户按用户另起一份, 路径见 application 的 `tvSyncLedgerFile`, 删用户时一起删): 哪几集从对方合进来、什么时候; 手机这边再记跟每台电视同步到哪 (`TvSyncPeer`)。同一文件里的 `TvSyncEvents` 是「本机播放记录变了」的事件, 播放记录仓库的 `onDirtyChanged` 接它 |
| `app-data/.../domain/tvremote/TvSyncWatchingOwner.kt` | 观看数据是哪个账号的; 换了账号时收起来、放回来 (数据目录的 `tv-sync-shelf.json`, 按用户档一份) |
| `app-data/.../domain/tvremote/TvSyncAccountFollower.kt` | 两边都有: 登录了别的账号时马上叫上一行与 `TvSyncItems` 换过去 |
| `app-data/.../domain/subscription/SubscriptionSync.kt` | 订阅: 数据、合并规则 (纯函数) 与读写; 产品上怎么定见 [subscription-design.md](media/subscription-design.md) 4b |
| `app-data/.../domain/tvremote/sync/TvSyncItem.kt` | 有哪几项可以勾选 (`TvSyncItem`); 观看数据以外的内容一条的写法 (`TvSyncEntry`)、`api/sync/items` 的请求与回包 |
| `app-data/.../domain/tvremote/sync/TvSyncAccount.kt` | 一个账号的那份说明 (`TvSyncAccount`: 什么时候开启的、最近在哪台设备上选了哪几项) 与两台设备怎么取齐; 这台设备上的内容归谁 (`TvSyncOwner`) |
| `app-data/.../domain/tvremote/sync/TvSyncRound.kt` | 手机这一头对一轮 (`syncWith`: 读、合并、各写各的)、电视那一头怎么答 (`answer`) |
| `app-data/.../domain/tvremote/sync/TvSyncPart.kt` | 一项怎么读出一条一条的、怎么写回去 (`TvSyncPart`); 每项一个实现: `TvSyncDanmakuPart`、`TvSyncMediaSourcesPart`、`TvSyncMediaPreferencePart` / `TvSyncPlaybackPart` (`TvSyncSettingsParts.kt`)、`TvSyncSubjectChoicesPart`、`TvSyncDriveAccountsPart`, 列在 `TvSyncParts.kt`。[设置备份](settings-backup.md)也用它们读写 (`readWhole`、`TvSyncItems.readDirectly` / `writeDirectly`: 不经账本与合并) |
| `app-data/.../domain/tvremote/sync/TvSyncMerge.kt` | 合并规则 (`mergeTvSync`, 纯函数, 只在手机上跑) |
| `app-data/.../domain/tvremote/sync/TvSyncItems.kt` | 两边共用: 读出各项并比出哪几条在这台上改过 (`export`)、照合并结果写 (`apply`)、这台设备的勾选 (`chosen` / `choose` / `choice`)、两本账 (每人一份的 `tv-sync-items.json` 与几个用户共用的 `tv-sync-shared-items.json`)、归谁与换账号 (`claim`, 收起来的在 `…-shelf.json`) |
| `app-data/.../domain/tvremote/sync/TvSyncSourceKeys.kt` | 两边怎么认出是同一个数据源 (各设备的编号是随机的) |
| `app-data/.../domain/tvremote/TvPeers.kt` | 手机与平板之间配对一次两边都记着对方: 接口、对面认不认得这台、这台给别的设备连的地址 (`TvRemoteSelf`), 见「互相记住」 |
| `app-data/.../domain/tvremote/TvSyncLogin.kt` | 一方没登录 Bangumi 时用另一方的账号帮忙登录: 接口、帮不帮得上的规则 (`tvLoginOffer`), 见「帮对方登录」 |
| `app-data/.../domain/tvremote/TvSyncLogins.kt`、`TvSyncLoginResponder.kt` | 上一行发起的一头与答的一头 |
| `app-data/.../domain/session/auth/BangumiPairedDeviceLogin.kt` | 上面两行要的「这台的 Bangumi 登录」: 是什么样、替对方生成令牌、用收到的登录 |
| `application/.../platform/TvSyncKoin.kt` | 注册 `TvSyncStore`、`TvSyncItems`、`TvSyncAccountFollower` 与上一行 (两边都要) |
| `app-data/.../domain/tvremote/TvSyncResponder.kt` | 被连的那一头怎么答 `api/sync`、`api/sync/items`、`api/sync/login`, 与 `api/notice` 里的 `historyAt`、`itemsAt` |
| `ui-tv/.../ui/remote/RemoteSync.kt` | 电视、安卓手机与平板: 把上一行接到 Web 控制台上 |
| `ui-tv/.../ui/remote/SyncOnlyServer.kt` (iOS 的登记与地址在 `SyncOnlyServer.ios.kt`) | iPhone 与 iPad: 只开同步与配对几个接口的小服务, 见「iPhone 与 iPad」 |
| `ui-tv/.../ui/remote/socket/LanSocketServer.kt` | 没有 Web 控制台的端用的小 HTTP 服务: 监听、回到前台重新监听、地址变了通知; 上一行与 iOS 的调试控制台共用 |

## 跟着账号走

一个账号有一份同步的内容。登录它的每台设备各存一份副本, 没有哪台是主的; 两台碰上 (手机连得上配对过的电视) 就补齐, 电视与电视、手机与手机之间经第三台传。

| 情形 | 做法 |
|---|---|
| 同步哪几项 | 每台手机、平板各选各的, 新设备第一次同步时照账号里最近选的勾上, 见「勾选」。账号还没开启过时只同步观看数据, 不会自己把数据源带到别的设备上 |
| 平时改动 | 每条照最后修改的, 删除也算修改; 不问 |
| 新设备加入 | 列表 (屏蔽词、数据源…) 两边合起来, 单个的设置用账号里的; 账号里删掉过的, 新设备上的也删; 不问。手机这样加入而设置变了的, 提示一句 (`SettingAdjustment.SyncedWithAccount`) |
| 账号第一次开启, 两边都改过同一个设置 | 问用户用哪边的 (`TvSyncConflict`), 只有这时问 |
| 两组设备各自开启过、后来才碰上 | 开启后改过的照后改的; 都没再改过的照开启得早的那一组 (`TvSyncAccount.since`) |
| 换账号 | 上一个账号的内容收起来, 登录回去时放回来, 不带进新账号 |

本地用户照同一套, 名字相同就是同一个账号。先后照各设备自己的钟, 不另做对时。

**换账号**: 同步过的设备上记着内容是哪个账号的。登录了别的 Bangumi 账号时 (`TvSyncAccountFollower`, 每次同步之前也先核对) 马上换, 不等下次同步, 不然新账号这会儿记下的会算成上一个账号的:

- 观看数据 (`TvSyncWatchingOwner`): 播放记录与订阅存进 `tv-sync-shelf.json` 后从库里拿掉, 换成这个账号上次收起来的。开着自动下载的订阅留在这台设备上
  (取消会删掉没下完的), 算新账号的;
- 别的内容 (`TvSyncItems.claim`): 存进账本旁边的 `…-shelf.json`, 设置本身留着接着用, 标成「上一个账号留下的」(`foreign`): 碰上新账号的别的设备时整项换成那边的,
  不合并, 所以不会带进新账号。

没收成 (读写出错) 时什么都不动, 也不同步, 下次再来。没同步过的设备换账号什么都不做。

**勾选** (`TvSyncItems.chosen`, 每个用户一份, 记在这台设备的账本里):

- 手机的「电视」面板点「与其他设备同步」那一行, 点「保存并同步」才算 (`choose`), 只影响这台设备。同时记进账号的说明 (`TvSyncAccount.chosen`), 给之后加入的新设备照着勾。
- 还没选过的设备 (`choice`): 账号里已有的就照它勾上、记成这台自己的; 账号也没有就同步观看数据, 不记。
- 会自动下载的设备 (`SubscriptionSync.downloadsHere`: 默认的下载设置里有「自动」) 还没选过时不勾「订阅」: 别的设备已经下好的会在这里再下一份。
  已经在同步订阅的, 之后打开自动下载也照旧勾着, 不悄悄停。勾选页在「订阅」下面写明同步来的作品也会在这台设备上下载。
- 取消勾选只是停止同步, 两边已有的都留着。重新勾上以后照平时合并: 每条、每部照最后一次操作。
- 电视上没有勾选的地方, 照连它的手机。电视上的「订阅」由连它的手机勾没勾定。
- 被连的是手机或平板时, 那台自己的勾选也算 (`TvSyncResponder.picksHere`): 两台都勾了的才同步, 对方没勾的回在 `declined` 里, 手机的勾选页写「「平板」上未勾选此项」。

**几个用户的设备** ([多用户](user-profiles.md)): 观看数据与多数内容每个用户各一份, 各同步各的。数据源与网盘登录由几个用户共用 (`TvSyncItem.shared`),
归这台设备上最先开启同步的那个用户 (`TvSyncOwner`): 另一个用户勾选了也不同步这两项, 电视在 `others` 里说明是哪几项, 同步页写在那一项下面;
这台设备是手机这头时同样 (`claim` 的返回值)。那个用户删掉以后归下一个来同步的。

## 请求与回包

手机 POST `api/sync`, 表单字段 `data` 是 `TvSyncRequest` 的 JSON (第一次几千条播放记录按表单编码也就一两 MB, 只这一个接口放宽请求体上限到 16 MB):

- `identity`: 手机此刻的用户是谁 (见「跟电视上哪个用户」);
- `history`: 手机上次发给这台电视之后变过的播放记录 (含删掉的); 第一次同步这台电视 (或电视换了用户) 是全部;
- `since`: 这台电视上次回的时间点 (电视的钟); 没有时要电视的全部;
- `tvProfileId`: `since` 是电视上哪个用户给的;
- `collections`: 本地用户的全部改过的收藏 (只发改过的那几部, 量小, 不按时间点); Bangumi 用户不带。
- `withoutHistory`: 手机没勾选「播放记录」: `history`、`collections` 是空的, 电视也不回, 两边的时间点不动。
- `subscriptions`: 手机上这个用户的全部订阅 (`SyncedSubscriptions`, 见下「订阅」); 没勾选「订阅」、订阅记录一时读不出来时不带。

电视回 `TvSyncResponse`:

- 对不上时 `ok` 为 false, `reason` 是原因码, 不带数据: `tv-signed-out` / `mismatch` (见下表); `profile-changed` = 电视此刻不是 `tvProfileId` 那个用户 (电视换了人),
  手机清掉记的这台的时间点, 当场全部重来一次;
- 对得上时: `history` = `since` 之后电视上变过的播放记录 (没给 `since` 时是全部)、`cursor` = 下次带上的时间点、`tvProfileId` = 电视此刻的用户、
  `marker` = 电视上要同步的 (播放记录、订阅) 最后一次变的时刻 (同 `api/notice` 的 `historyAt`; 取在读要回的数据之前: 读的这一会儿电视又记了进度时
  标记比回的旧, 手机下次看到新的再同步一次, 不会反过来让手机以为都拿到了)、`collections` = 本地用户的全部改过的收藏、
  `subscriptions` = 合进手机的以后电视上这个用户的全部订阅 (手机没带时不回)、`received` = 电视这次合进去了几条播放记录 (记日志用)、`declined` = 被连的是手机或平板、那台上没勾选而没合也没回的 (`history` / `subscriptions`)。

JSON 里认不出的字段跳过、默认值不写 (`TvSyncJson`)。两边的 Izuko 都要有这两个接口才同步: 电视太旧、`api/sync` 或 `api/sync/items` 回 404 / 405 时什么都不同步, 手机记作「电视太旧」, 稍后再试。

## 只传变过的

上游只有一台服务器, 用一张「待同步」表 (每次存进度、删记录记一条), 发成功就清。这里一台手机可能连好几台电视、还有平板, 清了的改动下一台就收不到, 所以不用那张表
(本机照旧在记, 没有人清):

- 每台设备记每条播放记录在本机是什么时候变的: 本机自己存的看它的更新 / 删除时间 (本机的钟), 从对方合进来的另记合进来的时刻 (账本的 `mergedAt`, 本机的钟) ——
  合进来的那条带的是对方的钟, 可能比时间点还早, 不另记的话转给第三台设备时会漏。「某时间点之后变过的」= 两者里晚的那个比它晚 (`changedSince`)。
- 手机按控制台地址给每台电视记一条 `TvSyncPeer`: 电视上次回的时间点 (电视的钟, 下次作 `since` 带上)、上次发给它时本机的时刻 (本机的钟, 之后变过的下次发)、那时电视是哪个用户。
  没有记录 (第一次连这台、电视换了 IP 被找回来后地址变了) 时两边都发全部。
- 时间点都往前留 2 秒 (`TV_SYNC_CURSOR_OVERLAP_MILLIS`): 恰好那一刻存下的下次照样发; 重复发来的不比本机新, 合不进去, 不碍事。
  手机发过去的那几条下一次会从电视回来一次, 同理。
- 电视回的时间点取在合之前, 合进来的那几条下次也会回去一次 (同上, 合不进去)。

## 跟电视上哪个用户

两边都可能有几个用户 (见多用户)。只跟电视此刻的用户, 且两边是同一个人才同步, 比对在电视上做 (`tvSyncMismatch`):

| 手机的用户 | 电视此刻的用户 | 结果 |
|---|---|---|
| Bangumi 用户, 登录着 | Bangumi 用户, 登录的是同一个账号 (账号编号相同) | 同步 |
| Bangumi 用户, 登录着 | 没登录 | 不同步, 回 `tv-signed-out` |
| Bangumi 用户, 登录着 | 别的账号, 或本地用户 | 不同步, 回 `mismatch` |
| Bangumi 用户, 没登录 | 任意 | 手机不发请求 |
| 本地用户 | 本地用户, 名字相同 (去掉首尾空白; 都没起名字时比用户编号) | 同步 |
| 本地用户 | 别的名字, 或 Bangumi 用户 (登录与否) | 不同步, 回 `mismatch` |

账号编号取各自缓存的 `SelfInfo.id` (Bangumi 的用户 id); 刚启动时登录状态还没定下来, 等到拿到为止, 10 秒还没有就当没登录。没存着登录的 (`TvSyncStore` 的 `hasSession`) 不等。

一方没登录、另一方登录着的那两行, 能帮忙登录时界面上不写成出错, 见下。

## 帮对方登录

两台里一台登录着 Bangumi、另一台没登录时, 手机「与其他设备同步」那一页的勾选最上面多一行「Bangumi 登录」(`TvSyncLoginRow`), 写明用哪台的账号登录哪台。
默认不勾; 勾上点「保存并同步」就登录, 登好马上同步勾选的其他几项。只办这一次: 登上以后这一行就没有了, 不记成勾选, 哪边退出登录也不会再自动登上。

**不搬登录本身**: 登录着的那台用自己的令牌替对方另生成一份个人令牌 (`BangumiWebLogin.issueToken`, 与账号密码登录后生成的是同一种), 对方用它登录。
两台各用各的: 授权登录的续期会让旧的续期凭证作废, 搬过去的话两台会互相挤掉。令牌名是对方的 (`Izuko TV · <设备名>`, 每台设备不同), 替同一台再生成时先撤掉它以前的; 用户在 Bangumi 的令牌列表里能单独撤掉。

| 哪边没登录 | 怎么办 |
|---|---|
| 对方 | 手机生成令牌交过去; 几台都没登录时一起登 |
| 这台手机 | 请对方生成一份; 几台都登着时用连着的那台的 |

两种都只在发起的这台上点一次, 对方屏幕上不问: 配对时已经在对方屏幕上看过配对码。所以**配对过的设备就能用对方的账号登录**, 不想让它再用时在 Bangumi 的令牌列表里撤掉它那一份。

**登录的地方都有这个入口**, 「通过其他设备登录」(`PairedDeviceLogin`): 登录页 (`PairedDeviceLoginButton`)、首次引导的登录那一步。

- 手机、平板、iPhone、iPad (`TouchPairedLoginPanel`): 最上面一张卡写着能用哪台设备的账号, 「登录」当场登 (`TvRemoteSync.signIn`, 不改勾选);
  下面连接设备的几段同「电视」面板。登录了自己收起。
- 电视 (`TvPairedLoginDialog`): 要在手机或平板上操作, 给出控制台的码与三步做法; 设置的账号页那一行在说明栏里画同一个码。
- 网页控制台的账号卡片只写一句怎么做。

经第三方镜像时多半帮不上, 不放; 桌面版没有「电视」面板, 也没有 (`LocalPairedDeviceLogin` 为 null)。

**帮不上的不出现这一行**, 照旧写原因 (「请先在对方设备上登录 Bangumi」等): 两边都没登录; 有一边是本地用户; 登录着的那台连不到 Bangumi 主站 (只剩社区镜像, 生成不了令牌);
没登录的那台只剩社区镜像、又不许凭证经过它; 连不上对方。帮得上时那台后面写「未同步」(`TvSyncFailure.CAN_SIGN_IN`), 不算出错。

**接口** `api/sync/login` (POST, 字段 `data` = `TvLoginRequest`, `op` 是下面几种):

| `op` | 对方做什么 |
|---|---|
| `state` | 回自己登没登录、账号昵称、令牌名、能不能给、能不能收 (`TvLoginSide`) |
| `give` | 用带来的令牌登录; 这会儿已经自己登录了的不动 |
| `take` | 替带来的令牌名生成一份, 当场回过去 |

令牌不存、不写日志; 与控制台的其他接口一样要带 token 的地址, 在局域网里走明文 HTTP (同网盘登录的同步)。

测试: `TvSyncLoginTest` (两头对着跑: 帮不帮得上、给对方、向对方要、没成)、`BangumiWebLoginTest` (用令牌替别的设备生成)、`TouchTvSyncPageUiTest` (那一行)。

## 数据与合并规则

两边同一套 (纯函数在 `TvSyncData`):

- 播放记录: 每一集一条 (`EpisodeHistory`: 看到哪、多长、番名集名封面, 更新时间与删除时间), 包括删掉的 (墓碑)。按集合并, **谁的
  `versionMillis` (更新与删除时间里晚的那个) 大就用谁的整条**, 一样大时不动本机的。
  写库直接经 `PlaybackHistoryDao`, 不用 `EpisodePlayHistoryRepository.applySyncResult` (它跳过有待同步操作的集, 而那张表没有人清, 见上)。
- 「继续观看」里删掉的番: 网页控制台里删一部 (`RemoteHistory.delete`) 除了把那部的记录都打成墓碑, 还在电视上记「删到哪一刻」(墓碑与旧版本的「看完了」
  分不出来, 见 `RemoteHistory`)。手机上删的只有墓碑 —— 电视合进来时, 一部番因为手机发来的墓碑而变成全删了的, 电视同样记「删到哪一刻」(那部记录里最晚的时间,
  `subjectsDeletedBySync` → `RemoteHistory.hideDeletedBySync`), 控制台的列表就不再列它; 之后哪边又看了 (有更新的记录) 照旧重新列出。
  电视上删的以墓碑合到手机, 手机的观看记录本来就不列删掉的。所以这一项不另传数据。
- 本地用户的收藏与看过的集 (只在两边都是本地用户时; Bangumi 用户的这些本来就经 Bangumi 同步): 按部合并, 每部一条: 收藏类型 (含「取消追番」后的未收藏)、
  评分 (分数、短评、标签、仅自己可见)、看过的集 (状态不是未看的那些集), 带这一部的最后修改时间 (`subject_collection.lastUpdated`)。
  **谁的修改时间晚就整部用谁的** (收藏类型、评分、各集状态一起换; 对方没列的集改回未看)。修改时间 0 的 (只是浏览时缓存的、从没收藏过) 不发。
  本地用户改评分、标单集看过 / 全部看过时也更新这一部的修改时间 (`SubjectCollectionDao.touchSelfUpdated`; 原来只有改收藏类型时更新), 不然这几样合不过去;
  Bangumi 上标进度同样会更新收藏时间, 收藏页按时间排的顺序跟着变是一样的。
  合进来的修改时间照对方的写 (不写成此刻, 不然两边来回覆盖)。这边库里还没有那一部 (没打开过) 或缺对方列的集时先取一次公开信息、各集, 再写; 取不到、取过仍缺集 (刚播的新集这会儿还取不到) 的整部这次跳过, 修改时间也不照对方的记, 下次同步再来。
  电视上取信息在回完请求之后在后台做, 不让手机等。

- 订阅 (手机带了 `subscriptions` 才同步):
  - 每部一条 (`SyncedSubscription`): 订着还是取消了、那一刻 (原来那台的钟)、开没开自动下载 (只用来在手机上取消时写清楚后果)、作品名。每次都是全部, 不按时间点。
  - **每部照最后一次操作**, 两边都订着的不动。这台取消、再订时记的时刻总比上一次操作晚 (不管上一次是不是别的钟记的), 所以时钟差不会让刚取消的又订回来。
  - `first`: 这台设备上这个用户还没跟别的设备同步过订阅 (记在订阅的用户档文件里)。两边有一边是第一次就只合并, 谁的取消都不算;
    电视回的是合之前的 `first`, 手机照它与自己的一起定。不按「跟这台电视是不是第一次」定: 电视换了 IP 时手机认不出是原来那台, 会把刚取消的又合回来。
  - 订上的照这台自己的默认设置排进订阅的队里, 在后台一部一部办 (要取分集), 不让手机等; 排着队的也算订着的回。取消的当场办。
    订上的时刻 (`Subscription.subscribedAtMillis`, 通知从它算起) 是同步过来的那一刻; 发来的那一刻另记在 `Subscription.actedAt`, 比先后、再发给别的设备都用它。
  - 几个用户的设备上只同步记着是这个用户订的 (`Subscription.subscribedBy`)。
  - 没收藏的作品在本机记的看过 (`SyncedWatchedHere`) 跟着一起: 每部照最后一次改得晚的整部换。
  - 手机把电视上开着自动下载的那几部记在 `TvSyncPeer.downloading`, 取消订阅的确认照 `TvSyncStore.downloadingOnTv` 写后果。

**两边时钟**: 新旧按各自设备的时间比, 两台的时钟差几分钟时, 差不多同时在两边改的同一集 / 同一部可能取了先改的那边; 不另做对时。
「变过的」与「最后一次变的时刻」都只用本机自己的钟 (见上与下), 不受两台时钟差的影响。

## 观看数据以外的内容

勾选页列的头两项「播放记录」(含本地用户的收藏与评分) 与「订阅」(含没收藏的作品在本机记的看过) 是上面的观看数据, 其余:

| 项 (`TvSyncItem`) | 里面是什么 | 一条的键 | 第一次勾选时 |
|---|---|---|---|
| 弹幕屏蔽词 | 屏蔽规则与总开关、停用的弹幕来源 | `rule:<正则>`、`filter`、`serviceOff:<名字>` | 勾着 |
| 数据源和弹幕服务器 (共用) | 数据源订阅、自己加的数据源连同配置 (媒体服务器、WebDAV 的登录在里面的配置或网盘账号里)、各个数据源开没开、先后、「订阅更新时恢复订阅里的顺序」、手动添加的弹幕服务器与停用的服务器、给每部番自己添加的分享 | `sub:<订阅地址>`、`src:<订阅地址>\|<类型>\|<编号或名字>`、`own:<类型>\|<网盘编号 / 服务器地址 / 名字>`、`order`、`restoreOrder`、`server:<地址>`、`serverOff:<地址>`、`share:<网盘>:<条目>:<分享>` | 勾着 |
| 选源偏好 | 字幕组、标题关键词、字幕语言、来源类型的先后与自动选的几个开关; 不含分辨率 (跟着屏幕) | 设置项一组一个键 | 勾着 |
| 各作品记住的选择 | 改过的搜索名、选过的资源、音轨与字幕、手动找到的那一页、顺着看的那个资源 | `keywords:` / `preference:` / `tracks:` / `manual:` / `played:<条目>` | 勾着 |
| 播放习惯 | 跳过 OP 和 ED、自动连播、片尾提示、倍速、自动标记看过、播放失败换资源、过滤贴片广告 | 设置项一组一个键 | 勾着 |
| 网盘登录 (共用) | 各网盘的登录 (账号密码或 Cookie) | `drive:<网盘>`、`pikpak` | 没勾 |

不同步的: 主题与缩放、弹幕样式、缓存位置与上限、代理与线路、画质增强、通知、订阅方式与下载设置、搜索历史、NSFW —— 各设备自己的; Bangumi 登录只在一方没登录时帮一次 (见「帮对方登录」); 指向这台设备上文件夹的数据源也不带过去。

写着「共用」的两项由一台设备上的几个用户共用, 归谁见「跟着账号走」; 其余每个用户各一份。能不能同步照旧看两边是不是同一个人 (同一套身份比对)。

**接口**: 电视只读写, 合并全在手机上做。手机 POST `api/sync/items` (字段 `data`, `TvSyncItemsRequest`), 同步一次最多两个请求:

1. 读: 带手机上记着的 `account` 与手机的勾选 `items` (还没选过时没有, 电视照账号里的)。电视回自己记着的 `account`、要同步的那几项的全部内容 `items`、其中哪几项是上一个账号留下的 `foreign`、勾选了但归电视上另一个用户的 `others`、
   被连的那台自己没勾选的 `declined` (`items` 里没有这两种)、与 `changedAt`。读的时候电视什么都不记;
2. 写 (有要写到电视上的、或电视记着的账号说明不一样时才发): `write` = 电视照着写哪几条, `account` = 取齐后的说明, `merged` = 合过哪几项 (去掉它们的 `foreign`)。

身份对不上时的原因码同 `api/sync`。

**什么时候改的**: 这些设置本身不记修改时间, 由账本记: 每一条上次看到的内容的印记 (指纹) 与时刻。读的时候与账本比, 变了的记此刻、没了的记成删掉 (`restamped`);
数据自己记着时刻的 (顺着看的资源、网盘登录) 用它自己的。一项第一次被读时只记底子, 时刻是 0 (`NEVER_SYNCED`), 意思是「加入同步之前就是这样, 不知道什么时候改的」; 两台对过以后至少是 1 (`SETTLED`)。
所以新设备上的总比账号里的早。

**合并** (`mergeTvSync`), 逐条:

- 只有一边有过: 另一边补上。一边删了一边还有: 晚的那边算。
- 两边不一样: 还是默认值的那边照改过的; 时刻不同的照晚的; 都对过、都没再改过 (两组设备头一次碰上) 的照开启得早的那一边。
- 两边都是 0 (账号第一次开启, 或刚多勾了一项): 设置项、自己加的数据源、数据源的先后**问用户**用哪边的 (`TvSyncConflict`),
  每部番的选择、屏蔽词只差名字开关的照电视的, 网盘登录各用各的 (`TvSyncPart.unsettledOf`)。用户选过以后就有了时刻, 之后不再问, 对别的电视也不再问。
- 例外 (`TvSyncPart.removalOf`): 网盘登录一边退出不影响另一边 (`KEEP`); 订阅带来的数据源跟着订阅出现、消失, 不当成用户删的 (`IGNORE`)。

写的时候再核对那一条的时刻还是合并时看到的那个 (`TvSyncWrite.seenAt`), 这会儿又改过的跳过, 下次同步再合。写失败、这台上还没有那个数据源的也留到下次。

**数据源怎么认**: 订阅带来的数据源由各设备自己照订阅更新 (同步只加订阅, 加完马上更新一次), 开关与先后等它更新出来之后的下一次同步再写。各作品记住的选择里写着数据源的编号,
发出去之前换成两边认得出的键, 写进来时换回这台的编号; 这台没有那个数据源时那一条不写。

**加一项**: `TvSyncItem` 加一个值, 写一个 `TvSyncPart` 实现 (键与内容里不能有各设备随机的编号), 列进 `tvSyncParts`, `TouchTvSyncPage.kt` 里给它名字与说明。
加设置项只要在对应的那一组里加一个键 (`TvSyncFields`), 会问用户的再到 `TouchTvSyncConflictsPage.kt` 的 `FIELD_NAMES` 给它名字。

测试: `TvSyncItemsTest` (几台设备各一套数据, 跑真的 `syncWith` 与 `answer`: 合并、删除、问用户、新设备加入、两组碰上、换账号、几个用户、数据源的开关与先后、选择里的数据源编号、网盘登录、各设备各自的勾选);
观看数据换账号在 `SubscriptionSyncTest`。

## 被连的是手机或平板

手机、平板之间在一台上配对一次就够, 另一台也记着它 (见「互相记住」): 哪台打开都会去同步。两台都开着时各自发起, 合并的结果一样, 多出来的那次没有要写的。

- 应答的那台自己的勾选也算, 见「勾选」。
- 应答的那台没记着任何设备时 (来的那台没法被连, 没交地址), 「电视」面板里照样有「与其他设备同步」那一行 (勾选过、或被同步过才有), 写最近一次有设备来同步的时刻 (`TvSyncItems.answeredAt`), 没有「同步」。
- 手机、平板用的提示、换账号都跟发起时一样。

### 互相记住

只在手机与平板之间 (安卓与 iOS 都算); 电视不列连过它的手机。代码在 `TvPeers` (接口与答的一头)、`TvRemoteLink.settlePeer` (发起的一头)。

发起的那台每次同步之前、连着它时每次轮询, 读对面的 `api/notice`, 带上自己的设备编号 (`?peer=<编号>`)。对面回 `peer`:

| `peer` | 意思 | 发起的那台怎么做 |
|---|---|---|
| `known` | 记着它 | 直接同步 |
| `unknown` | 没记着 | 把自己的地址交给对面, 然后同步 |
| `removed` | 用户在对面删掉了它 | 用户刚在这台上连了对面 (连上以后还没碰过): 同 `unknown`, 重新记上。否则在这台上也删掉对面, 不同步 |
| 没有 | 对面是电视或电脑版 | 直接同步 |

交地址: `POST <token>/api/sync/device`, 表单字段 `data` = `TvPeerRequest`: `id`、`name`、`root` (连自己用的 `http://IP:端口/token/`)、`paired` (用户刚连的, 对面删过它也重新记上)。
对面记成只能同步的 (`KnownTv.syncOnly`): 只多一台一起同步的设备, 不会多出「播放到电视」与 Web 控制台, 也不会成为连着的那台; 本来就记着的 (含连得上控制台的) 不动。

- 自己的地址与编号由 `platformTvRemoteSelf` 给: 安卓手机与平板是 Web 控制台 (`ConsoleRemoteSelf.kt`), iPhone 与 iPad 是下面的小服务 (交出地址以后它就一直开着)。没连局域网时这一次不交, 下次同步再交。
- 换了 IP 照常按设备编号找回 (见 [tv-rediscovery.md](tv-rediscovery.md)), 不用再交一次。
- **移除**: 在一台上删掉另一台时当场告诉它 (同一个接口, `removed` = true), 它也删掉这台。那时连不上的: 记住删过谁 (`TvRemotePrefs.removed`), 它下次来时回 `removed`。再连一次就从删过的里去掉。

测试: `TvPeersTest` (两台互相记住、连着的那台不变成只能同步、电视、两边移除、移除时连不上、移除后重新配对)。

### iPhone 与 iPad

iOS 上没有 Web 控制台, 也遥控不了播放, 所以只开一个能同步的小服务 (`SyncOnlyServer`, 正式包里也有)。它只答这几个, 别的路径一律 404:

| 接口 | 说明 |
|---|---|
| `izuko-whoami`、`izuko-pair`、`izuko-pair-code`、`izuko-pair-result` | 不带 token, 同电视的 (见 [tv-rediscovery.md](tv-rediscovery.md)); 有设备来配对时整屏显示配对码 (`SyncOnlyPairingHost`) |
| `<token>/api/notice` | 只有 `seq`、`user`、`historyAt`、`itemsAt`、`peer` 与 `kind` |
| `<token>/api/sync`、`<token>/api/sync/items`、`<token>/api/sync/login`、`<token>/api/sync/device` | 只收 POST |

- 广播、身份查询与 `api/notice` 里写着 `kind` = `sync`: 别的设备把它记成只能同步的 (`KnownTv.syncOnly`), 不会成为连着的那台, 不出现「播放到电视」与 Web 控制台,
  在 `TvRemoteSync.followOthers` 里同步。
- **什么时候开着**: 「电视」面板开着时、正在配对时、跟别的手机或平板配对过以后 (哪边发起都算) 应用开着时。没用到的人那里不监听端口, 也不会在打开应用时就弹「本地网络」权限。
- 端口、token 与编号存在数据目录的 `sync-only-server.json`, 重启后不变。地址取 Wi-Fi 网卡的 (`getifaddrs`), 不看出站网卡: 开着 VPN 时那是 VPN 的。
- 应用退到后台会被系统暂停, 连不上; 回到前台时在原端口重新监听、重新登记广播。所以手机与 iPad 只有两边都开着应用时才同步, 连不上不算出错 (「暂时无法连接，在该设备上打开 Izuko 后自动同步」), 每分钟再试。
- 换了 IP 只在局域网广播里找 (编号对得上), 不扫网段。

电脑版还没有这个服务。

## 电视这一头

`TvSyncResponder` (`api/sync`): 先比身份, 再比 `tvProfileId`, 都对得上就取回给手机的时间点 (此刻往前 2 秒)、合进手机发来的播放记录 (记下合进来的时刻)、
因手机的墓碑整部删了的番记「删到哪一刻」, 再取 `since` 之后变过的、本地用户的全部改过的收藏, 合进手机的订阅再取电视上的订阅, 回包; 手机发来的收藏在回完之后在后台合。合的部分限时 45 秒。

`api/notice` 里多给 `historyAt`: 电视上的播放记录表或订阅 (订了哪几部、本机记的看过) 最后一次变的时刻 (自己存的、删的、从手机合进来的都算), **只用电视自己的钟** —— 表的内容一变就记下此刻,
不看记录里带的时间 (从手机合进来的那条带的是手机的钟, 两台差几分钟时拿它比会看不出这几分钟里电视的改动)。电视启动后没变过时是 0。
连着的手机开着时本来就每 3 秒读一次 `api/notice`, 比它与上次同步回包里的 `marker` 看电视有没有新的; 手机刚同步过去的那几条让这个时刻稍后才更新,
手机会因此多同步一次, 那一次没有新的就停。

`api/sync/items` 见上一节「接口」; `api/notice` 里的 `itemsAt` = 这几项最后一次变的时刻 (电视的钟, 启动后没变过是 0), 用法同 `historyAt`: 比手机上次读到的 `changedAt` 新就再同步一次。

日志: 每次同步一行 (全部还是只传变过的、收了几条、合进去几条、回了几条、结果或原因), 不写记录内容。
