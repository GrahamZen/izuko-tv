# 远程文件

应用从网上取的「我们自己维护的文件」：清单、加密配置、加密通知、数据表、规则、版本信息。都在 GitHub 上，经 jsDelivr、raw 或下载镜像取；取不到时用存下的或包里内置的。

## 放在哪

| 放在 | 适合 | 生效 |
|---|---|---|
| 本项目仓库的清单分支 `lists`（`GitHubFileSources.LISTS_BRANCH`） | 清单类小文件：地址清单（镜像、加密直连地址与 DoH、TMDB 图片入口、GitHub 下载镜像、一起看的代理、工单服务地址、Bangumi 服务状态站，合在 `endpoints.json` 一份里）、BT 屏蔽规则、加密的应用配置 | 推上去后，开着的应用一小时左右取到，冷启动马上取到（先问 GitHub 接口版本号，按提交号下，不受 jsDelivr 边缘缓存影响）。接口问不了的设备从分支地址直接取，每天一次，testingcf 与 gcore 节点还有最长 12 小时的边缘缓存（主动刷新只有 cdn 节点认）；BT 屏蔽规则不走版本号，随订阅一起更新 |
| 本项目仓库的 release 附件 | 要马上生效的：加密通知（release `notices` 的 `notices.txt`） | 附件没有 jsDelivr 缓存，改了下次取就是新的（上传后 GitHub 的下载地址要几十秒才指向新附件）。取之前先问 GitHub 接口附件换没换（只读信息，不算附件的下载），换了才下；下的时候带 ETag，原地址和下载镜像都转回 GitHub 的 ETag、认 `If-None-Match` |
| 数据仓库（`bangumi-sequel-seasons`、`bangumi-tmdb-map`）的 main | 工作流生成的数据表：系列关系图、推荐目录、TMDB 对应表 | 同上 |

清单分支与代码的 `main` 分开：改清单只推 `lists`，不用连带推 `main` 上还没发布的提交。用 `scripts/lists_branch.py put 文件…` 写进本地分支再 `git push origin lists`（地址清单先 `get endpoints.json` 取出来改，`put` 时校验并按节生成单个文件 `<清单名>.json` 一起提交，给按单个文件读的旧版本与安装助手用，那些文件不单独改）；加密配置用 `scripts/app-config.py`，加密通知用 `scripts/release-notice.py --sealed`（两者的密文格式与钥匙见 `scripts/sealed_text.py`）。仓库根目录 `main` 上的同名清单给读 `main` 的旧版本（1.0.9-alpha04 及以前）与 10-31 发布的那版安装助手（读 `github-download-mirrors.json`）用，改清单时这几份也要跟着改、推 `main`。

`.github/workflows/check-endpoints.yml` 每 6 小时跑一次 `scripts/check_endpoints.py`，检查 `endpoints.json` 里的 Bangumi 镜像和 GitHub 下载镜像。正在用的镜像（清单第一条）三个子域都跳转到同一个新域名、镜像导航（`bangumi.wiki`）的公开接口也列着它、新域名又都测通时，把新域名放到最前并推 `lists`，旧域名留在后面。其余情况只开 issue（标签「地址巡检」）：接口里出现清单上没有的镜像、正在用的镜像坏了、下载镜像坏了。别人家的镜像不自动加，因为「登录与收藏同步也经过镜像」一个开关管清单里的全部镜像，加进去就会收到用户的登录令牌。候选镜像的 issue 关掉就是不要，不再提；报坏的恢复后自动关。工作流会直接往远端的 `lists` 提交，所以 `lists_branch.py` 与 `app-config.py` 改之前先跟上远端。

安装助手（`app/installer`，不依赖共享模块）自己取两样，入口同上：`lists` 分支的 `github-download-mirrors.json`（`DownloadMirrors`）与加密的应用配置 `app-config.txt`（`AppConfig`，用编进包里的同一把钥匙解开，交流群取它，取不到用编包时那份）。

## 从哪些入口取

只有一份入口表：`GitHubFileSources`（app-data `domain/foundation/RepoHostedList.kt`）。

- 仓库文件：`GitHubFileSources.urls(仓库, 路径, 分支)` = jsDelivr 三个节点（testingcf、gcore、cdn，顺序的理由在 `JSDELIVR_HOSTS` 的注释里）再加 `raw.githubusercontent.com` 兜底。检查更新、本版说明、放送时刻（bangumi-data）也用这份节点表。
- 分支的位置也可以传提交号：这样的地址内容不变，不受边缘缓存影响。
- 问版本号的两个 GitHub 接口地址：`GitHubFileSources.repositoryPushes`（几个仓库最后推送的时间）与 `lastCommit`（一份文件最后一次改动的提交号）。
- release 附件：`GitHubFileSources.releaseAsset` 拼出原地址，再由 `GitHubDownloadMirrors.sourcesOf` 接上下载镜像（镜像清单本身是清单分支上的 `github-download-mirrors.json`）。

## 仓库里的文件：先问版本号，变了才下（app-data `domain/foundation/RepoFileUpdates.kt`）

7 份文件都走 `RepoFileSync`：地址清单、反馈入口、加密的应用配置、系列关系图、TMDB 对应表、首周连播表、推荐目录。使用方只给出是哪份文件（`RepoFile`）、怎么校验（`accept`）、本机那份的记录在哪（`held`）、怎么存（`store`）。

**什么时候问**：冷启动问一次；之后离上次问成超过 1 小时就问（每 10 分钟看一眼，回到前台也看）。上次问成的时刻只记在进程里。没成的隔 20 分钟再试，应用回到前台时不用等满：电视休眠时被系统拉起来的进程没有网，那时没成的不该拖住用户打开应用以后的这一次。

**怎么问**（`RepoFileUpdates`，应用里一份）：

1. 一个请求问 4 个仓库最后推送的时间（仓库搜索接口）。和记录里的一样，就是没变，到此为止。结果在进程里留 15 分钟，差不多同时检查的几份文件共用；
2. 哪个仓库有推送，才问那个仓库里用到的文件各自最后一次改动的提交号（带分支，所以推 `main` 不会算成 `lists` 变了）。提交号没变，只更新记录；变了就按提交号下。
3. 没有推送时，每份文件每 24 小时也单独问一次提交号，不全靠搜索接口的索引。

**从哪问**：先直连 `api.github.com`，不行（连不上、被限流）再按下载镜像的清单（`GitHubDownloadMirrors`）一个个试，下次从上次成的那个镜像试起。直连和镜像各自没成以后 15 分钟内不再试（回到前台同样重新算）。镜像给的是它缓存的旧回应时，推送时间会比记录里的早，当没有推送。

**地址清单只认直连问到的提交号**（`RepoFile.viaMirrors = false`：`endpoints.json`、`report-endpoints.json`）：镜像是别人的站，而别人 fork 里的提交号拿到 jsDelivr 上照样下得到内容；地址清单里有 Bangumi 镜像，登录会经过它。

本机没有内容（刚安装、存下的读不了）时直接问提交号再下，不先问推送时间；直连 3 秒没答就从分支地址下，不等镜像，版本号留到下次再问。用户点了刷新、网络体检也直接问提交号。

**直连和镜像都问不了**：从分支地址带 ETag 直接取，离上次确认要满 `directEvery`（三份数据表 20 小时、推荐目录 12 小时、地址清单 24 小时、加密的应用配置 1 小时）。有提交号的那份一律要满 24 小时：分支地址的边缘缓存最长 12 小时，太早取会把刚下到的新内容换回旧的。

**直连的限额**按 IP 算：搜索接口每分钟 10 次；提交号接口每小时 60 次，和加密通知、检查更新共用。

**记录**（`RepoFileStamp`）和内容存在一起、一次写下：提交号、推送时间，或直接取的那份来自哪个入口与它的 ETag。推送时间要在问提交号之前拿到，两步之间又有推送时下次还会再问。

**放送时刻**（bangumi-data）不是一份文件，是 `data/items` 下每月一份：`BroadcastTimesSync` 用同一个 `RepoFileUpdates`、照同样的时机与间隔问，版本号问的是整个文件夹（里面哪个月改了都算新的一版）。有新的一版时，把读过的近半年开播的月份全部按那个提交号重读，有一个月没下到就什么都不写、过 20 分钟再来；一个月都没读过时什么都不问。

**校验不过的提交**在这个进程里不再下，有新的提交再下。系列关系图取不到 `bgm-anime.tsv` 时退到 `bgm-series-graph.tsv`（`fallbackPath`），退到的那份不记提交号。推荐目录的清单引用的文件和清单按同一个提交号下。

## 公共件（app-data `domain/foundation/RemoteFiles.kt`）

- `RemoteFetch.first` / `firstSuccessful`：按顺序试入口，每个最多等 10 秒（可改）收到回应，回应交给调用方校验（解析、解密、格式），第一份通过的就是结果；校验里 `RemoteFetch.reject(理由)` 表示这个入口给的不能用，理由写进同一行日志。被墙的入口常常连接一直挂着，不限时要等客户端自己的连接超时（还会被重试）。正文按客户端的超时读完，大文件在慢网上不会被掐断。
- `RemoteFetch.firstChanged`：带 ETag 问（加密通知；仓库里的文件在接口问不了时）。ETag 是各个 CDN 各算各的，只对本机那一份来自的入口带（`Revision`）；那个入口回 304 就是没变。本机没有那一份时不带，要整份。非 2xx 默认不算数，调用方可以认其中几种（`unsuccessful`，如加密通知只把原地址的 404 当没有通知）。
- `RemoteRefresh`：什么时候取。建出来先看一次，之后每 `checkEvery` 看一眼，离上次取到超过 `staleAfter` 才取；给了 `foregroundAfter` 的，应用回到前台（`AppForeground`，冷启动也算）离上次超过它也取；`refreshIfOlderThan(时长)` 给某个时机自己定间隔（如退回首页时的通知）；`refreshNow` 不管多久都取。取到没有、什么时候取到由使用方自己记（`lastFetchedAt`，本机没有那一份时返回 null 就会马上取），存在哪、怎么解析也由使用方管。取的时候抛异常只记日志，定期检查照常。
- 网络体检开始时把 `RemoteRefresh.created`（这个进程里建过的）里 `refreshOnNetworkCheck` 的都取一遍（数据表与推荐目录不取：体检限时，几 MB 的文件取到一半被掐掉就白下了），报告的「清单」一节列 `RepoHostedList` 那几份。
- `RepoHostedList` + `RepoHostedListFile`：清单类 json 的现成实现。`RepoHostedListFile` 是放清单的一份文件（`RepoFileSync`；登记着的清单有一份没存下、或存下的不是同一版，文件没变也下一次）；分节的（`endpoints.json`：`{"<清单名>": {"字段": ["条目", …]}}`）一次取完分给里面各份清单，这个进程里取到的那份留在内存里，之后才建出来的清单一登记就拿到自己那一节；不分节的整份文件就是一份清单。`RepoHostedList` 是一份清单：从文件里拿自己那一节逐条归一化、存在设置里、内置兜底；文件取不到或里面没有这一节就用存下的。

## 现有的几样

| 文件 | 类 | 过期 / 检查 / 回到前台（「版本号」= 先问版本号，见上一节） |
|---|---|---|
| 清单分支上的地址清单 `endpoints.json`（8 节） | `RepoHostedListFile.endpoints`（应用里一份）+ 各节的 `RepoHostedList`（`BangumiMirrorListRepository`、`TmdbImageEndpoints`、`GitHubDownloadMirrors`、`BangumiEchDohList`、`BangumiEchAddressList`、`TogetherBrokerList`、`FeedbackTicketEndpoints`、`BangumiStatusPage`） | 版本号 |
| 对应表仓库的反馈入口 `report-endpoints.json` | 不分节的 `RepoHostedListFile` + `RepoHostedList`（`SubjectFeedbackService`，`main` 分支；那边部署中转的工作流自己写这份，所以不并进 `endpoints.json`） | 版本号 |
| 加密的应用配置 `app-config.txt` | `RemoteAppConfigRepository` | 版本号；接口问不了时每小时直接取一次 |
| 加密通知 `notices.txt` | `SealedNoticesRepository`（先问接口 `releases/tags/notices` 附件的编号与上传时刻，和存下的一样就不下；换了、或接口问不了才下附件，下附件带上次那个入口给的 ETag，回 304 不下，问不了接口的设备也只在通知真改了时才下整份；问接口时 release 的说明文字跟着回来，交给工单的门铃（`FeedbackBells`：维护者回复或关单后，有开着的单的设备看到自己那行就去取回复，见 `tools/ticket-worker/README.md`）；附件刚换两分钟内下到的不记编号、下次照样下；冷启动一定取：上次取到的时刻只记在进程里；开着的电视一小时左右收到；自动检查更新也是应用在前台时每 10 分钟看一眼、离上次超过 1 小时才查、回到前台也看，冷启动一定查，见 `UpdateNotifier`） | 1 小时 / 10 分钟 / 1 小时；从别的页退回首页时离上次超过 10 分钟也取（`TvWhatsNew.refreshNoticesOnReturnHome`） |
| BT 屏蔽规则 `peer-filter-rules.json` | `PeerFilterSubscriptionRepository`（随订阅一起更新） | 启动时 24 小时内取过就不取 |
| 放送时刻（bangumi-data 每月一份） | `BangumiScheduleSource`（按月读、存）、`BroadcastTimesSync`（跟着更新，见[一集的播出与首发时刻](subjects.md#一集的播出与首发时刻)） | 没读过的月份用到时下；读过的近半年开播的月份照版本号，更早的用到时 7 天 |
| 反馈候选（对应表核对页数据） | `SubjectFeedbackService.entryCandidates` | 用到时 |
| 系列关系图 `bgm-anime.tsv`（取不到退到 `bgm-series-graph.tsv`） | `SeriesGraphTableRepository`（覆盖范围比本机小、全部动画的表换成只有系列的都不用） | 版本号 |
| TMDB 对应表 `map/bgm-tmdb.tsv` | `TmdbSubjectMapRepository`（设置里关了 TMDB 图片就不问；条目不到本机一半当过时） | 版本号 |
| 首周连播表 `premiere.tsv`（`bangumi-sequel-seasons` 的 `wiki` 分支，番組維基的排期算出：第 1、2 集同时播的作品，几部到十几部） | `DoublePremiereTableRepository`（空表也是有效的一份） | 版本号 |
| 推荐目录 `rec/manifest.json` 与它引用的文件 | `RecommendationCatalogRepository`（只下本机没有的文件，核对 sha256，齐了才换上） | 版本号 |

系列关系图与 TMDB 对应表本机还没有时（刚安装），用到它们的地方最多等第一次检查 3 秒（`awaitFirstCheck`）；推荐目录不等，没有时推荐照旧问 Bangumi。

加一样新的：放在仓库里的用 `RepoFileSync`，换了仓库就把它加进 `RepoFileUpdates.forApp`（漏了也能用，只是每小时多问一个请求）。放在别处的用 `RemoteFetch` 取、`RemoteRefresh` 定时机（要尽快送到正在用的电视就给 `foregroundAfter`）。存下的那份与内置兜底自己管。

对应表里连载番的逐集对位跟着新播的集变，变了的那部剧照会重取（`TmdbImageService` 的分集缓存：每部每天最多重取一次，对应表里这一部变了另算一次）。
