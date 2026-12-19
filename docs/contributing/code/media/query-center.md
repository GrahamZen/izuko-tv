# 查询中心

查询中心（`QueryCenter`，`app/shared/app-data/src/commonMain/kotlin/domain/media/query/`）替调用方向数据源要结果：
按站排队、合并同一个查询、照存着的结果答、遇到全局挡和额度就等，必要时才真发请求。它只认查询的属性，不认是谁要的；
控制台调试接口直接用它，订阅的协调器也会建在它上面。播放的查询会话不经过它，只把真发的次数记进同一本账（见[额度](#额度)）。

## 查询

一个查询（`Query`）写明四样：

- `sourceId`：对哪个数据源（`mediaSourceId`）。
- `what`：要什么。
  - `Search(request)`：照搜索名搜，同播放的查询会话（`fetchWithSeriesName`）。分集列表已知又不太长时（`servesWholeSubject`）源给整部各集，
    否则只给这一集。
  - `Location(lineage, request)`：照记住的位置取。位置是播放线索（`PlaybackLineage`）：在线源的条目页、网盘的文件夹或分享，
    经 `EpisodeContinuation.mediaAt` 打开。
  - `Latest`：全站最新列表（见[全站最新列表](#全站最新列表)）。
- `fetchedAfter`：结果要晚于这一刻（绝对时刻，毫秒）。它不是「至多多旧」：重算时照同一个时刻提交，存着的结果够新就一直够新，不会一次次重查。
- `urgency`：急不急。`Interactive`（用户按的）> `Event`（刚发生了事、有人在等）> `Periodic`（时刻表上的）> `Bulk`（一次查很多源）。
  同一个站上急的插到前面；全局挡、冷却、额度挡不挡它也看档。

请求（`MediaFetchRequest`）用 `episodeFetchRequest`（`domain/media/fetch/FetchRequests.kt`）建：`MediaFetchRequest.create`、港台译名、
用户为这部改过的搜索名。播放会话（`CreateMediaFetchSelectBundleFlowUseCase`）也用它建，同一份条目信息两边建出的请求一样。

### 合并键

`QueryKey.of(query)` 给出合并键。同键在查的并进去，存着的结果按键给。

- 搜索：源 + 条目 + 名字版本（实际要搜、要认的名字的摘要）+ 范围（整部，或 `ep:<sort>:<ep>`）。
- 位置：源 + 位置（`lineage.encodedKey` 的摘要）+ 范围。
- 全站列表：源。

分集列表不在键里：新集开播后分集列表变了，还是同一个查询。结果写明是照哪份分集列表查的（`QueryResult.Found.episodesDigest`）。

## 一个查询怎么走

`submit(query)` 给出这个键的状态（`StateFlow<QueryState>`，同键的共用一份）；`answer(query)` 提交并等这一次到头。然后：

1. 同键正在查：并进去，档取急的。档提高了，在等挡、等额度、排队的那一步当场重新看（排队的往前挪）。
   在查的那一次早于这次要的时刻发出时，查完再查一次。
2. 存着的结果够新（`fetchedAt ≥ fetchedAfter`）：照它答（`Done(sent = false)`），不发请求。`Latest` 不照存着的答。
3. 源标了 `no-background-query`（`MediaSourceTags.NO_BACKGROUND_QUERY`）而这次不是 `Interactive`：当场到头（`NotAllowed`）。
   这是源自己的属性，不会自己放开，所以不当成挡、不等。
4. 位置查询而源打不开那个位置（`EpisodeContinuation.canOpen`：线索没记位置、记下它的源停用了或认不得条目页，比如 JSON 接口源；只看类型，不联网）：
   在挡、排队、记账之前就改成同档的搜索（见[位置失效](#位置失效)）。
5. 被全局挡着（`QueryHolds`）：`Held(hold)`，等放开。
6. 站点在冷却（`SiteCooling`）：直接给 `Cooling`，不发。站刚连不上（同一个站上一次真发是 `Failed(Unreachable)`，5 分钟以内，`UNREACHABLE_FOR`）：
   照那一次的原因给 `Failed(reason, Unreachable)`，不发 —— 打开版本列表、换偏好重挑、后台查询挨着来时不一次次撞同一个挂了的站；
   那个站随后查成一次就不再记。这两样 `Interactive` 都照查。
7. 这个站这一小时的额度用完了：`Held(Budget(until))`，等到能发。
8. 按站排队（`SiteQueue`）：`Queued(position)`。轮到了再看一次挡和冷却，还挡着就让出去重来；
   排着的时候同一个站刚连不上的也让出去。不挡就记账、`Running(partial)`，真发（`QueryExecution`）。
9. 按结果收尾：`Done(sent = true)`、`Failed(reason, kind)`、`Cooling`、`NeedsCaptcha`。网盘报要登录时挡住这个网盘，登录好了接着查。

每一步记进 `QueryLog`（环形，500 条，每条带键）。`withdraw(key)` 停下在查的（已发出的请求照完）；`forget(key)` 丢掉存着的结果。

### 状态

| 状态 | 意思 |
| --- | --- |
| `Idle` | 没人提交过，或被撤回 / 丢掉了结果 |
| `Submitted` | 提交了，在看存着的结果、等挡或额度，还没进队；上一次的结果不再算这一次的 |
| `Queued(position)` | 排在这个站的第几个（从 1 起） |
| `Running(results)` | 在查，`results` 是已经交出的（每批或每 20 条交一次） |
| `Done(result, fetchedAt, sent)` | 查完了；`fetchedAt` 是真发请求的那一刻，照存着的答时也是当初那一刻 |
| `Failed(reason, kind)` | 查不成，`kind` 分 `Unreachable`（网络、超时、5xx）与 `Error`；不存。`Error` 下次照常查，`Unreachable` 的站 5 分钟以内只有 `Interactive` 照查（见第 6 步） |
| `Cooling(until)` | 站点在拦人，到那时前不发 |
| `NeedsCaptcha` | 站点回了验证码，不当冷却、不自动重试 |
| `NotAllowed(reason)` | 这次查不了，也不会自己变（源标了不让后台查询，而这次不是用户按的） |
| `Held(hold)` | 被挡着，挡一放开当场接着查 |

`isSettled`（`Done`、`Failed`、`Cooling`、`NeedsCaptcha`、`NotAllowed`）的状态再提交才会变。

等这一次的结果用 `answer(query)`，别自己看状态流：每次提交各有一个完成点，并进在查的那一次就等它；那一次发得早于要的时刻时，
等的是它查完再查的那一次，前一次的 `Failed` / `Cooling` 不算。被撤回（`withdraw`）时给 `Idle`。
经 `answer` 等的协程被取消、这一次再没人等着时，这一次就撤掉（还没发的不发）；经 `submit` 交来过的（控制台）不自动撤。撤的同时又交来同一个键的：赶在撤之前的并进来、不撤；撤了以后的另起一次，不会并进正停着的那一次拿到 `Idle`。

### 真发

`QueryExecution` 真发一次，超时按档：`Interactive` / `Bulk` 10 分钟，`Event` / `Periodic` 3 分钟。站点拦人照 `SiteCooling` 记
（`observedFetch` / `observedCall`，同播放）。出错分类成 `Outcome`：找到、位置失效、冷却、验证码、网盘要登录、失败。

搜索与位置把查询的 `fetchedAfter` 带进请求（`MediaFetchRequest.fetchedAfter`）。网页抓取源、规则源与 JSON 接口源的搜索缓存早于它时，
只重开记着的条目页，不重新搜索（`SelectorSearchQuery.fetchedAfter`，站点回应记忆 `SiteSearchMemory.page` 的 `notBefore` 同理）；
缓存比它新、或请求没带它时照旧从缓存出。

数据源发出的页面另有一层短时共用（`SourcePageCache`，装在数据源的 client 上）：同一个地址（连同 Cookie、Referer、Accept、UA）的 GET 5 分钟以内只真发一次，
正在要的等它回来一起用 —— 同系列几部一起订、一部的几个搜索名、选版本与列版本挨着查时，BT 站、网盘分享搜索这些直接发请求的源同一页只要一次。
只记成功的、文字类的、不超过 1 MB 的回应（共 8 MB）；真发时把查询的 `fetchedAfter` 放进协程上下文（`SourcePageFreshness`），早于它记下的页面不用。
有效期不超过用户设的搜索缓存有效期，手动重新查询时随搜索缓存清空。用上的不进请求日志（这一层在记日志的那一层外面），另记一行 `Source page: reused`。

### 位置失效

记住的位置打不开（不是网络问题）、跳走、作品名对不上、上面一集都没有，或者上面的集比上一次少，都算失效。
失效时当场照搜索名对同一个源搜一次，档跟这个位置查询此刻的一样（用户按的照样不看冷却，批量的照样被播放页挡着），
结果并到这个位置查询上，标 `relocated = true`。源根本打不开这个位置时（上面第 4 步）同样处理，只是位置那一次没发、不记账、不占排队间隔。

## 全局挡

`QueryHolds` 决定这会儿哪些查询不发：

- 没网（`NetworkStatus.isAvailable`）：全停。
- 网盘登录过期（查询报出来的）：查这个网盘的都挡着；网盘账号一有变动就放开再试。
- 内存低（`SearchConcurrency.isLowMemory`）：全停，用户按的也停（低内存的设备同时查很多源会被系统杀掉）；
- 播放页在眼前（`PlaybackActivity` 有这一集、`onScreen`、应用在前台 `appForeground`）：停 `Bulk`，别的照常。

挡一放开、或等着的查询档提高了（比如用户按的并进一个被播放页挡着的批量查询），当场接着查。内存低没有通知，等着时每 30 秒看一次。
控制台能模拟没网、播放中、内存低。

## 排队与额度

- 排队（`SiteQueue`）：一个站同时只查一个，两次之间隔 3 秒，急的插到前面，排着时档提高了跟着往前挪。站按 `siteOf(instance)` 认
  （见 [搜索 · 站怎么认](media-search.md)）；没有站的（用账号查的源、自己的媒体服务器、只查固定分享的网盘分享搜索、本地缓存）一个源排一队，也不记额度。
- 额度（`SiteBudget`）：一个站一小时至多真发 30 次查询，最后 2 次留给 `Event` / `Interactive`。等额度时并进来更急的，当场重新看。
  只记真发的（照存着的答的、冷却里没发的、源打不开位置而改搜索的那一次不算），
  翻页这类 HTTP 级的请求算在一次查询里。播放的查询会话真发时也记（`CoolingFetch`），额度只挡查询中心里的查询，不挡播放。
  账存在数据目录的 `site_budget.json`，进程被杀、重启后照旧算；换设备时不搬。

## 存着的结果

`QueryResultStore` 把查到的结果存在缓存目录的 `query-results/` 下，一个键一个文件，另有 `index.json` 记各键的时刻与大小：

- 至多 300 个键、共 32 MB，超了先丢最久没用的；一份结果超过 2000 条不存。
- 到这部下一集播出的那天零点作废（当天播出的算到当天结束），不晚于查到后 7 天。
- 查不成的不存；读不出来的文件当没有。
- 进程重启后照旧能答，`fetchedAt` 是当初查的那一刻。

## 全站最新列表

`Latest` 拉源给的全站最新列表（`SiteWideFeedMediaSource.siteWideFeedUrl`：动漫花园、蜜柑、BT 类的 RSS 源；RSS 源的照搜索地址去掉关键词，关键词单独占一个查询参数的整个去掉，见 `rssSiteWideFeedUrlOf`：有的站不认空的 `q=`），一个请求看到全站最近发布的资源。
`LatestFeeds` 第一次拉给出全部条目（标题与发布时刻；没写时区的是北京时间），之后只给新出的，另给此刻列表上的全部条目；用条件请求（`ETag` / `Last-Modified`），没变（304）时不给新的，也不清掉已有的列表。
同时给出这份列表覆盖多长时间（`coverage`）。标题怎么对上哪一部、隔多久拉，是调用方的事。只存内存，进程重启后下一次拉算第一次。

## 控制台

debug 包的 Web 控制台有 `api/debug/queries...`（`ui-tv/.../ui/remote/RemoteDebugQueries.kt`，用法见 web-console-api 技能）：
提交查询（`submit`，可以等到查完）、看各查询的状态与存着的结果占多少、看各站在不在查 / 排着几个 / 这一小时真发了几次 / 冷却到几时、
看与模拟全局挡、丢掉存着的结果、看日志。

## 代码

| 文件 | 内容 |
| --- | --- |
| `Query.kt` | `Query`、`QueryWhat`、`Urgency`、`QueryKey` |
| `QueryState.kt` | `QueryState`、`QueryResult`、`QueryHold`、`FailureKind` |
| `QueryCenter.kt` | 提交、合并、照存着的答、排队、收尾、位置失效重搜；控制台用的 `sites()` |
| `QueryExecution.kt` | 真发一次与出错分类 |
| `QueryHolds.kt` | 全局挡 |
| `SiteQueue.kt` / `SiteBudget.kt` | 按站排队 / 每站每小时的额度 |
| `QueryResultStore.kt` | 存着的结果 |
| `LatestFeeds.kt` | 全站最新列表与解析 |
| `QueryLog.kt` | 日志 |
| `QueryCenterModule.kt` | Koin 装配 |

测试在 `app/shared/app-data/src/commonTest/kotlin/domain/media/query/`；网页源对 `fetchedAfter` 的处理见 `domain/mediasource/web/WebSourceFreshnessTest.kt`。
