# MediaSource

数据源 `MediaSource` 是*资源*（[Media][Media]）的提供商。

`MediaSource` 主要提供函数 `fetch`，负责查询一个[条目](../subjects.md)的资源：

```kotlin
interface MediaSource {
    suspend fun fetch(query: MediaFetchRequest): SizedSource<MediaMatch> // 可以理解为返回 List<Media>
}
```

查询以条目为单位。`MediaFetchRequest` 携带条目名称与 ID、条目的全部剧集（`episodes`）以及当前剧集的提示；
数据源返回该条目在本源能找到的全部资源：每一集的单集资源、每条线路（字幕组）以及合集，
不按当前剧集裁剪。按当前剧集筛选由 [MediaSelector](media-selector.md) 完成。
数据源须让每个资源的 `episodeRange` 尽量准确，并保证同一资源的 `mediaId` 在多次查询间稳定，
这样播放页切集只需重建选择器，下载可以为多集复用同一次查询。
`MatchKind.EXACT` 表示通过条目 ID 定位到了条目，`FUZZY` 表示由关键字搜索得到。

## 数据源类型

目前支持以下通用数据源和一些特别支持的数据源：

- `SelectorMediaSource`：通用 [CSS Selector][CSS Selector] 数据源；
- `JsonApiMediaSource`：通用 JSON 接口数据源，用于站点内容只经 JSON 接口（通常是 POST）加载、HTML 页面里没有数据的情况；
- `RuleMediaSource`：按步骤规则抓取网站的通用数据源（规则源）；
- `RssMediaSource`：通用 RSS 订阅数据源；
- 特别支持的数据源：
    - `JellyfinMediaSource`、`EmbyMediaSource`：Jellyfin、Emby 媒体库；
    - `DmhyMediaSource`、`MikanMediaSource`：[动漫花园][dmhy]、[蜜柑计划][Mikan] 站点；
    - `IkarosMediaSource`：[Ikaros][Ikaros] 媒体库；
- `TvDownloadsMediaSource`：配对的设备（电视、安卓手机与平板）上下好的视频。它不由用户添加，配对过就有，只进播放用的查询
  （`MediaSourceManager.playbackInstances`），见[手机遥控电视](../tv-remote.md)的「从电视播下好的文件」。

特别支持的数据源只是实现 `MediaSource` 接口以接入对应平台，本文不赘述。
下面我们将着重了解 `SelectorMediaSource`、`JsonApiMediaSource` 和 `RssMediaSource`，以及网盘数据源。

### 网盘数据源

网盘数据源（`domain/mediasource/clouddrive`）的代码里没有任何具体的网盘：某个网盘的地址、请求参数、响应字段、状态码、
扫码登录的步骤、分享链接的格式都写在一份协议 JSON（`CloudDriveProtocol`）里，作为 `cloud-drive` 数据源的参数随订阅或导入下发。
`CloudDriveApi` 按协议解释执行一组固定的操作（搜索、列目录、取直链、转码地址、建文件夹、删除、任务轮询、打开分享、列分享、转存、取分享里的直链、扫码），
各操作是请求模板加上从响应里取值的路径（路径语法同直链 API 数据源）。

每个网盘（按协议 `id`）有一个 `CloudDriveService`，由 `CloudDriveRegistry` 从保存的数据源实例里读出全部协议后建立；
账号存在 `cloudDriveAccounts` 里，与数据源配置分开（导出配置不带账号）。三种数据源共用它：

- `cloud-drive`：在用户自己的网盘里按条目名搜视频；
- `cloud-drive-added-shares`：用户在 Web 控制台给条目添加的分享链接；
- `cloud-drive-share-search`：从固定的分享合集（按文件夹名对番名）或站点的搜索接口里找别人的分享，播放时取分享里文件的直链。

播放分享里的原文件（`CloudDriveService.resolveSharePlayback`）：协议有 `downloadFromShare` 时先不转存、直接取分享里视频与外挂字幕的直链，
不占自己网盘的空间；网盘拒绝或没给出视频的直链时，转存到自己网盘的「Izuko 转存」文件夹再取（同一个文件只转存一次）。
转存前先按网盘的剩余空间算：放不下时，这次用不到的副本全删掉也放不下就一个不删、报空间不够；放得下就从最早转存的删起，删到放得下为止，视频连同它的字幕一起删。
转码播放要用自己网盘里的文件 id，一律转存；设成播原文件而这台设备放不了原文件的容器（iOS 上的 mkv 等）时也先试转码流，同样转存。两种直链都带登录 Cookie，按账号档位并发分块取。
每次解析出播放地址时把这条资源放的是不是转码流记进 `TranscodedPlaybacks`：是就在播放器的数据源名后面写「转码」（电视、平板与手机的播放页，选源面板的「正在播放」，网页控制台），
「播放信息」里多一行「文件：网盘转码后的视频」；放原文件时都不写。界面上取它的函数在 ui-tv 的 `TranscodedPlaybackLabel.kt`；遥控电视时照电视回的 `selectedTranscoded` 写。
播缓存好的文件时不写：下的时候是哪一种没有存下来。

固定的分享合集（`DriveShareSearchEngine.searchFixedShares`）给每个分享列前几层文件夹建索引（存进 `DriveShareIndexStore`，应用重启后还在），
按文件夹名对番名。各个分享分开找：哪个分享先有索引就先在里面找、读对上的文件夹并交出剧集，不等合集里别的分享列完（同时只列两个分享，
读文件夹另有名额）。索引 6 小时内直接用（调试开关 `driveShareIndexTtlHours`）；更旧的先拿来找，对上的文件夹还读得出这一部就用、不重列这个分享。
旧索引里没有、对上的文件夹读不出这一部（分享者挪走、不再共享）、或根本没有索引时，网盘能在分享里按名字搜（协议的 `searchShare`）就在分享里
按番名搜文件夹（每个分享最多试三个名字，各分享同时搜），搜回的文件夹照样按文件夹名对番名；搜不到就是这个分享里没有，不重列
（调试开关 `driveShareFolderSearch` 关掉时照旧重列）。网盘不支持或搜索出错才在开播时重列。没在开播时重列的过期索引，过一分钟在后台一个一个重列存起来。
搜索服务端只看文件名的前 100 个字，拿来搜视频文件会漏掉长发布名，所以只用来找番的文件夹，文件夹里的视频照常列出来认集。
同名优先（有和番名完全相同的文件夹就只要它）在一个分享里判，一次最多读六个文件夹。

资源的 `download` 是占位地址（模板也在协议里），播放时由 `CloudDriveMediaResolver` 认出属于哪个网盘再取直链。
资源的条目名取 `MediaFetchRequest.catalogSubjectName`（条目服务上的名字，用户改搜索名时不变，见 `CloudDriveMediaSource.subjectNameOf`）：
文件已经按条目对上了，而选择器判条目名不匹配只认条目服务的名字。
协议的文件字段写了视频时长（`DriveFileFields.duration`）时，生成资源时把平均码率（文件大小 ÷ 时长）按资源 id 记进
`DriveVideoBitrates`，选源面板与 Web 控制台的候选列表在大小后面显示；`Media` 本身没有码率字段，所以另记一份，只在内存里。

协议的 `type` 是 `webdav` 时是一台 WebDAV 服务器（NAS 等，见 `WebDav`）：不写请求模板，`WebDavClient` 用 `PROPFIND` 列目录，
直链就是文件在服务器上的地址；账号密码登录（存在账号的 `username` / `password`），列目录、播放、取字幕都带 Basic 认证头。
这类网盘由用户在 Web 控制台添加（`WebDavSources`，默认层级 T0），协议里只有名字、地址与媒体文件夹，账号密码不随数据源导出。
没有服务端搜索时（WebDAV，或指定了媒体文件夹的接口网盘，见 `searchesLibrary`），`cloud-drive` 在媒体文件夹的索引
（`DriveLibraryIndex`：往下列 `library.depth` 层，用 `refreshMinutes` 后后台重建）里按名字找番，之后与搜索结果一样往下展开、认季认集。
索引里比名字不发请求（`DriveSubjectMatcher.matchInIndex`）：条目的名字全部都比；认出的还没有这一集或没覆盖已播出的每一集时接着比回退关键词，它们只补名字没认出的集；
命中的文件夹里点名这一部的先展开。
用户指定的文件夹不按名字认部，只去掉写着别的标题的视频（`withoutOtherTitles`）：里面有写着这一部的时，写着别的标题的不要，没写标题的留着；
文件夹本身写着这一部、或里面一个写着这一部的都没有时全留。
WebDAV 列目录不给画面高度与时长：`cloud-drive` 给出候选前读候选视频的文件头（`DriveVideoInfoProbe`，mkv / mp4，经 `MediaStreamProbe`）
补上，才标得对分辨率、显示得出码率；结果按文件记在账号里只读一次。只等当前这一集的（最多 1 秒），其余各集在后台读；
条目级查询切集不再查，后来才读到的由 `DriveVideoInfoRefresh` 记下，切集复用查询时让这个源重查一次。

协议的 `type` 是 `local` 时是设备上的文件夹（内部存储、U 盘、移动硬盘，见 `LocalFolderDrive`）：`LocalFolderClient` 直接读盘，
根是此刻接着的各块盘（`LocalFolderRoots`，安卓上取缓存位置的各块盘），盘根下的 `Android/` 与片库不列；
读别的应用放的文件要的权限由平台给（`LocalFolderAccess`，安卓 `AndroidLocalFolderAccess`）：安卓 11 起是「所有文件访问」（同片库），
7.1~10 是「存储」权限（只读，`LocalFolderPermissionActivity` 弹框给；安卓 10 靠清单里的 `requestLegacyExternalStorage` 按路径读）；
直链是 `file://` 地址，`CloudDriveMediaResolver` 交给播放器的是本地文件（`SystemFileMediaDataProvider`），旁边的外挂字幕同样。
不用登录（账号里没有登录信息时 `CloudDriveService.account` 给一个只有名字的账号）。同 WebDAV 在 Web 控制台添加、在媒体文件夹的索引里按番名找；
没选媒体文件夹时从各块盘的根目录往下建索引。不读文件头补画质。

本地文件夹与 WebDAV 的数据源和资源按位置标 `MediaSourceLocation`（`CloudDriveProtocol.mediaLocation`）：本地文件夹是 `Local`；
WebDAV 服务器地址在局域网（私有 / 回环 / 链路本地地址、没有点或 `.local` `.lan` 等结尾的主机名，见 `isLanHost`）时是 `Lan`，
公网上的（网盘式的 WebDAV 服务）与订阅给的网盘是 `Online`。`Local` / `Lan` 的在选源排序与自动选择里紧跟缓存
（见[选择器](media-selector.md)），电视选源面板与 Web 控制台的候选把它们与本地缓存放在「本地」那一组。

网盘按名字找条目（搜什么词、搜到的分享与路径点名的是哪一部、视频是这一部的哪一集）与网页类数据源走同一套步骤，见[数据源搜索](media-search.md)。
改这些规则用离线录放比改前改后的结果（`DriveSeasonReplayTest`，见[数据源搜索](media-search.md#验证)）。

### BT 源查续作

按关键词搜发布标题的 BT 源（`TopicMediaSource`、`RssMediaSource`）用条目的每个名字各搜一次，查续作时再用系列名搜一次
（`fetchWithSeriesName`，系列名取自 `fallbackSearchKeywords`）：字幕组给续作的标题常不写季号，只写系列名加系列内序号
（「药屋少女的呢喃 [49]」是第三季第 1 集）或「S3」。系列名会搜出整个系列，而选择器不核对 BT 资源的名字，
所以只留下认得出是本季这一集的：集号含系列内序号且它与条目内序号不同，或者标题写明了本季且集号对得上。
集号只认解析出的具体序号，解析成「整季」的不算。条目名没写季、集号又每季从 1 编时，系列名搜到的分不出季，不多搜。
蜜柑按条目 id 找番剧页，不需要这一步。
协议的 `legacy` 段可以声明这个网盘以前由专门代码支持时留下的设置键与数据源类型，`CloudDriveRegistry` 第一次见到协议时把它们认领过来。

### RSS 源：从标题算出直链

有的视频在另一个文件站上按发布标题存放，地址哪里都不直接给，只能从种子站的标题算出来（如 ANi 的文件站）。
RSS 源配置的 `titleToLink`（`RssTitleToLink`）在解析出条目之后、生成资源之前改写条目：`pattern` 整个匹配标题，
对不上的条目丢掉；它的命名分组在 `url`、`title` 模板里用 `{名字}` 取（`url` 里做 URL 编码，`{名字:raw}` 原样）。
文件站按番开播的季度分目录时用 `{seasonYear}` / `{seasonMonth}` / `{seasonMonth2}`：开播日期取条目正片里最早的 Bangumi 播出日期
（`MediaFetchRequest.firstAirDate`，经 `RssSearchQuery.subjectAirDate` 传进来），不知道时用同一部番（命名分组 `groupBy`）里最早一条的发布日期。
种子站的搜索结果常常只有最近的几十条，而且续作常与第一季同名，所以优先用条目的日期；比它早一个月以上发布的条目是更早的季，丢掉。
`seasonRoundUpDays` 让季末几天首播的番归到下一季，`maxAgeDays` 丢掉开播太久、文件站已经删掉的。
改写出的视频地址放在条目的 enclosure 上，原来的链接留作来源页。
配置了 `titleToLink` 的 RSS 源结果全是直链，算在线源（`rssSourceKindOf`），其余 RSS 源算 BT：选源面板按数据源的类别分栏，
在线源那一排只收在线源、BT 栏只收种子，类别不对的源两边都显示不出来。

`searchFallbackKeywords` 让 RSS 源在条目名之外也用回退关键词搜，其中有对应表里的港台译名（`withRegionalNames`），
只认台湾译名的种子站要靠它。

### 规则源

规则源（`domain/mediasource/rule`，类型 `rule`）用一份 JSON 规则（`RuleConfig`）抓取网站，适合 `SelectorMediaSource`
固定的「搜索页 → 条目页 → 播放页」形状表达不了的站点：剧集表写在脚本或一段文本里、播放地址要再请求一个接口、
要在几种取法之间回落。规则分搜索、详情、播放三段，每段是一串步骤（`RuleStep`），由 `RuleEngine` 依次执行：

- 每段从输入开始（关键词、条目页地址、剧集页地址；剧集只有 id 时是 id），步骤改写「当前值」或存取变量：请求（`fetch`）、CSS 取值（`select`）、
  正则（`regex`）、JSON 取值（`json`，路径语法同直链 API 数据源）、模板与变量（`template`、`set`、`query`）、
  字符串变换（`transform`）、解密与摘要（`crypto`：AES-CBC 解密、MD5）、苹果 CMS 播放页（`maccmsPlayer`）、播放请求头（`mediaHeaders`）；
  `first` 依次尝试几个分支。
- 搜索段以条目列表步骤结束（`subjects`、`jsonSubjects`），详情段以剧集列表步骤结束（`episodes`、`jsonEpisodes`、`regexEpisodes`，
  以及苹果 CMS 视频接口的 `maccmsEpisodes`：按 `vod_play_from` / `vod_play_url` 拆线路与剧集，见 `MacCmsPlayLines`）；
  播放段结束时的当前值就是视频地址，以 `sniff`（`goal = video`）结束表示交给 WebView 嗅探。

站点上的东西取到之后，挑出当前这一集、搜索缓存、生成 `Media`、浏览协议都复用 `SelectorMediaSource` 的实现，
匹配相关的配置（`autoMatch`、`matchEpisodeSortFromName`、`matchVideo`）含义相同。
关键词与打开哪些条目页同网页抓取数据源（[搜索计划](#搜索计划)），每个关键词最多打开 `maxSubjects` 个：
有的站搜索结果固定是一整页按相关度排的条目，后面是只沾一两个字的，不是这一部的不开。
`jsonSubjects` 还按 `aliasPath`（默认是苹果 CMS 接口的 `vod_sub`，写空不取）取站点给的别名：页名省掉副标题、写成站点自己的叫法时
（「赛马娘 第二季」「鸦」「团子大家族Clannad」），别名里常有条目服务上的名字。条目名取页名与别名里认得出是这一部的
（`SubjectSearchPlan.nameWithSiteAliases`，见[搜索与认部](media-search.md)），开页、资源与搜索缓存都用它。
搜索结果（`jsonSubjects` 的条目 JSON、`subjects` 的条目卡片）里带着 Bangumi 条目编号时先按编号认，不用配置，见[站点给的 Bangumi 编号](media-search.md#站点给的-bangumi-编号)。
搜索接口不给别名的站点（girigiri 的列表接口只有名字，详情接口才有 `vod_sub`）用 `aliasUrl` 另取：`{ids}` 一个请求取全部，`{id}` 每个条目一个请求
（`aliasListPath` 是回应里条目的位置，按 `idPath` 对上）；只在搜到的页名没有一个是这一部的名字时才取，平常不多发请求；
站点搜索结果的内存记忆（`SiteSearchMemory`）存原样的条目，同系列各季共用一份、各自按自己的名字认。资源的 `download` 是剧集页（`WebVideo`），
播放时 `WebVideoDirectResolver.resolveDirectly` 执行播放段；取不到或要求嗅探时，先看这一集手上有没有不用嗅探的资源可换（`WebViewDeferral`，
见 [MediaSelector](media-selector.md)），没有才由播放器按 `matchVideo` 用 WebView 打开剧集页。
嗅探时页面发出的请求先照源的 `matchVideo` 认，认上了再核一次是不是视频（`VideoUrlCheck`，挂在 `SelectorMediaSourceEngine.matchWebVideo`，选择器源与规则源都经过它），不算的接着等下一个请求：
路径（查询串、片段之前）的扩展名是 .js、.css、.html、.htm、.json 的一律不算，不管规则怎么写 —— 播放页常先加载名字里带 m3u8 的播放器脚本（如 `dyttm3u8.js`）再由它请求真的播放列表，
只认「地址里有 m3u8」会停在脚本上；源用的是默认规则时，规则里的 mp4 / mkv / m3u8 还要是路径的扩展名（规则里 akamaized、bilivideo.com 两种照旧）。
播放段最后一次请求回来的 JSON 里提示字段（`message` / `msg` / `error` 等）明确说要登录时（`RuleLoginRequired`）不开 WebView，
这次解析直接失败、换下一个资源，数据源画像记一次开播失败。
GET 请求被站点验证挡住时改由 `WebSessionManager` 加载，与 `SelectorMediaSource` 共用验证码会话。
站点自己做的验证页通用检测（`WebCaptchaDetector`）认不出，由 `subjects` 的 `captcha`（CSS 选择器）标出：搜索段请求回来的页面没有 `list` 的元素、
却有 `captcha` 的元素时算要验证（`PageExpectation.MarkedPage`），界面让用户去验证，而不是当成没有结果；
两样都没有时算没有内容，验证窗口不会因为验证页的脚本改掉了标志就以为通过而关掉。
`first` 里标了 `captcha` 的分支只在前面分支的搜索接口（`jsonSubjects`）不通时才用：接口答了没有这个条目，就不再为同一次搜索让用户验证。
苹果 CMS 的联想接口（`/ajax/suggest`）回 403 / 404 时换成带 `.html` 的写法再请求一次，有的站点只放行后者。
用户在验证窗口里通过后这个源重查一次；直连又被挡时用窗口里通过的那一页（同一地址，60 秒内只用一次）：
有的站点几个 CDN 节点各认各的会话，带着同一份 Cookie 再请求仍可能被挡。

`fetch` 可以把响应设的 Cookie 存进变量（`cookies`），交给 `mediaHeaders` 让播放器带上：有的站点取视频地址的接口同时发下载视频要的 Cookie，
不带就 403。播放时默认带规则的请求头（视频地址常要与页面相同的 Referer），但视频在对象存储（阿里云 OSS、腾讯云 COS）上时不带其中的 Referer：
存储桶按 Referer 白名单防盗链、默认放行不带 Referer 的请求，带上站点的 Referer 反而被拒；`mediaHeaders` 写明的照带。
QQ 群视频的直链（`groupvideo.photo.qq.com`）带任何外站的 Referer 都回 404，播放时一律不带，`mediaHeaders` 写明的也去掉（`RuleEngine.NO_REFERER_HOSTS`）。剧集分页列出时，`episodes` 的 `nextPage` 依次打开后面的页，合成一份列表；`select` 写 `all` 时取全部匹配元素的内容
（当前值是 JSON 字符串数组，同样可以 `nextPage` 翻页），交给 `jsonEpisodes` 当剧集表。站点只给「全部条目」的列表、没有搜索接口时，
`jsonSubjects` / `subjects` 的 `filterByKeyword` 按关键词筛（两边去掉空白与标点、繁转简后比较）；列表的每一项本身是数组时，路径用 `[0]`、`[1]` 按下标取，
本身是字符串或数字时 `{id}` 就是它。取元素内容的写法（`select` 的 `attr`、`subjects` 的 `nameAttr`、`episodes` 的 `tabAttr`）都认
`text`、`ownText`（只取元素自己的文字，线路标签里的集数角标不算）、`html`、属性名。

`jsonEpisodes` 的 `channelsPath` 下每一项是一条线路（名字按 `channelNamePath`），剧集在它的 `listPath` 下。站点只给剧集 id、播放时拿 id
请求接口的写 `idTemplate`：资源要有地址，剧集记作条目页地址加 `#episode-id=` 与 id（`RuleEngine.episodeIdUrl`，片段不发给站点），
播放段从这个 id 开始，模板里是 `{episodeId}`（有地址的剧集 `{episodeId}` 就是地址）。剧集名可以用 `nameTemplate` 按位置 `{index}` 拼；
名字里认不出集号（没有数字，也对不上 `matchEpisodeSortFromName`，例如接口只给每集标题）时改叫「第 N 集」，否则对不上要放的那一集。

播放段的 `sniff`（`goal = video`）可以写 `timeoutMillis`：站点要很久才发出视频请求时，这个源的 WebView 嗅探至少等这么久。
匹配器实现 `WebVideoSniffTimeout` 报出它，安卓的解析器取全局设置与它中较大的（它最多算 30 秒，与设置里能选的最长时长相同）。

`AniBakaRuleImporter` 把 AniBaka 的规则（`anx-rule/2`）转换成规则源：两者都是「当前值 + 变量」的步骤流水线，
多数步骤一一对应；用到规则源没有的步骤（站点专用步骤、HLS 清单处理）的规则不转换并说明原因。
这样的步骤在 `first` 的某个分支里时只丢掉那个分支（分支是同一件事的几种取法），其余分支照原来的顺序试；一个都留不下才算转换不了。
XPath（`listXPath` / `roadsXPath` 等）由 `XPathToCss` 换成 CSS 选择器，只认按节点名与属性、文字挑元素的写法，换不了的照样报原因。
`fetch` 没写 `url` 时打开当前值这个地址（同 `follow`）；`json` 的 `path` 写成 `a|b` 时依次试；`replace` 写了 `input` 时替换的是它，
`replacement` 里的当前值仍是这一步之前的（先存进变量）。`fetch` 的请求体写成对象时，按 `contentType` 拼成表单字段或 JSON（变量用模板的 `{x:json}` 按 JSON 字符串转义）。
`jsonSeries` 只给条目 id（AniBaka 由详情段自己拼请求地址）时，条目地址取详情段开头那个用到 `{seriesId}` 的请求的地址，详情段的那个请求改为直接打开条目地址。
`jsonEpisodes` 的 `episodeIdTemplate` 拼出的是剧集 id，对到 `idTemplate`；看得出是地址的（`http` 或 `/` 开头）照地址处理，WebView 嗅探时能打开。
多线路的 `sourcesPath` / `episodesKey` / `sourceNameKey` 对到 `channelsPath` / `listPath` / `channelNamePath`。
`searchList` 的 `titleSelector` / `titleAttr` / `linkSelector` 对到 `subjects` 的 `name` / `nameAttr` / `link`，封面（`imageSelector`）不用；
`episodes` 的 `tabAttr` 照录；`urlDecode` 换成 URL 解码的 `transform`。`fetch` 的 `cookieSession` 把站点发的 Cookie 记进变量，
同一段里 `setMediaHeaders` 写了 `cookieNames` / `cookiePrefixes` 时播放带上记下的全部 Cookie。只为 AniBaka 自己的播放器服务的选项
（`videoUrl` 的 `proxyMedia`：视频经应用内代理转发；`validateWithCookies`）与
`sniff` 的 `stopWhenVisible`（等用户点按钮）忽略；`searchList` 的 `verificationSelector` 对到 `subjects` 的 `captcha`。
站点专用步骤里能用通用步骤表达的照样翻译：anime1 的三步翻成「番剧表按关键词筛（去掉分类 id 为 0 的外链行）→ 分类页翻页取文章 →
文章里的 token 换视频地址并带上接口发的 Cookie」。anime1 的规则现在用通用步骤写（分类页取全部 token，每个 token 一集、按位置叫「第 N 集」，
播放时提交存下的 token），导入器认出它（规则 id 为 `anime1` 且三段对得上，`anime1SiteSteps`）就换回这三步再翻译：
集号按标题里站点标的（缺集、夹着特别篇时按位置会错位），token 播放时从文章页现取（token 带签发时间），
外链行的条目地址 `?cat=0` 是全站最新一页、会把别的番的剧集当成这部的。对不上时照通用写法转换。
`keywordMatch` 对到 `filterByKeyword`，规则源不分大小写，`caseSensitive` 忽略。
嗅探的选项照录进 `sniff`：等待时长生效；页面加载好 / 被挡的标志文字（`readyContains` / `rejectContains`）、加载好后再等多久、
视频地址要跟随跳转（`resolveMediaRedirects`）目前只记录，不起作用。
Web 控制台的导入接受 AniBaka 规则 JSON，或规则 / 规则库索引的地址（由电视下载）。
订阅地址也可以直接填 AniBaka 规则库索引（`AniBakaSubscription`，挂在 `MediaSourceSubscriptionRequesterImpl` 下载之后）：
每次更新订阅都重新下载并转换，之后与普通订阅一样按名字增删改；有规则文件没下载下来时这次更新算失败、原有的源不动，
否则缺了的源会被删掉再新建，用户对它的启停设置随之丢失。转换不了的规则（规则库改了写法、用到这个版本还不认得的步骤或选项）
记成版本高一档、只有名字的数据源（`AniBakaSubscription.unsupportedEntry`），订阅更新对这种「要新版才认得」的数据源保留本地已有的那个，
所以已经导入过的源照旧可用，等导入器跟上；本地没有的不建。

订阅更新（`MediaSourceSubscriptionUpdater`）按名字对应新旧：新的加、没了的删、同名的原地换配置（实例与启停不变）。
订阅里改了名的源由 `SubscriptionRenames` 认出（同类型、同站点的一删一增配成一对，站点不看图标地址），同样原地更新。
更新后默认保留用户调过的顺序，新加的源排在最后；设置「订阅更新时恢复订阅里的顺序」
（`MediaSelectorSettings.restoreSubscriptionOrder`）打开时才把这个订阅的源排回订阅里的顺序。

### `SelectorMediaSource`

`SelectorMediaSource` 会根据配置，使用 [CSS Selector][CSS Selector] 和正则表达式，从 HTML
页面中提取资源信息及其播放方式。

#### 列表模式与自动匹配

> 自 Animeko v6.2。

数据源像一个网站：搜索得到条目列表，打开条目得到线路与剧集列表，选中一集得到可播放的资源。
这是数据源的基础形态，只要求把站点上的东西列出来，不要求判断条目是否属于请求、剧集是不是第几集，
由用户决定哪一条对应正在观看的剧集。自动匹配是这之上的可选一层。

Selector 配置据此分两层：

- **列表规则**：搜索结果怎么列、条目页的线路和剧集怎么列、播放页怎么提取视频。只写这一层，
  数据源就可以浏览和手动选集。
- **自动匹配**（`searchConfig.autoMatch`，以及 `tier` / `channelTiers`）：在列表之上让 `fetch`
  自动搜索并筛选出当前剧集的资源。全部可选，缺省时按默认策略自动匹配；`enabled: false`
  表示该源只供浏览，`fetch` 不发起任何请求。这类源在自动匹配页没有结果，在手动查找中照常可用。

拆分的原因：自动选择要在十几个数据源之间挑出正确的条目和正确的一集，需要条目名过滤、集号正则、
线路名正则、阶级等一整套判断规则；把它们与列表规则混在一起，编写门槛高，而站点上名字不含集号的资源
（OVA、特典）无论怎么配也自动选不出来。列表规则独立后，这些资源可以通过浏览手动选中。

运行时协议上，浏览是 `MediaSource` 本身的一部分：按关键字搜索条目、打开条目得到线路与剧集、
把一集转换为 `Media`。它不做任何匹配，关键字由调用方给出，结果原样返回，同名线路也不合并；
`fetch` 是建立在它之上的自动模式。所有数据源都应当是这种形态；尚未迁移的数据源（RSS、BT、媒体库）
以“搜索不到任何条目”的默认实现过渡，新数据源必须实现浏览。手动选中一集时由调用方指定它对应哪一集，
`Media.episodeRange` 由此而来。同一集不论从哪条路径得到，`mediaId` 相同，下载去重与偏好记忆因此不区分来源。

支持浏览的数据源通过 `supportsBrowsing` 声明：接口上的浏览方法有默认实现（空结果 / 抛出异常），
运行时无法区分「支持但没搜到」与「不支持」，所以未声明的源不出现在手动查找的源列表中，浏览记忆也不对它回放，
默认实现只用于兼容。线路标识 `BrowseChannel.name` 在同一条目内可以重复，站点没有线路概念时为 null，
调用方以线路在列表中的位置区分，记住用户的选择时同时记录位置与标识。`BrowseEpisode.episodeSort`
是数据源对集号的解析结果，只用于手动查找时预选与当前集同号的一项；浏览记忆回放只按位置，不看它。界面层不自行解析。
手动查找与记忆回放的取舍见[选源界面](media-selector-ui.md)。

浏览不读写搜索缓存：缓存按请求条目与关键字组织，服务于切集时不重复请求；
浏览的关键字由用户给出，缓存命中率低而语义含混，不值得共享。

条目格式按页面顺序返回结果，`autoMatch.preferShorterName` 只在自动匹配阶段把名称短的条目排到前面。
集号正则 `matchEpisodeSortFromName` 允许为空：列表规则不要求解析集号，空表示整个剧集名就是集号文本。

#### 搜索计划

自动匹配搜什么词、搜到的条目页开不开、关键词链在哪停，与网盘共用一份搜索计划（`SubjectSearchPlan`），见[数据源搜索](media-search.md)。

#### 配置的兼容形式

订阅 JSON 会被所有版本的客户端读取，而导出格式的版本号一旦升高，不认识该版本的客户端就会整个拒绝该源。
因此自动匹配字段除了 `autoMatch` 这一处，还接受平铺在 `searchConfig` 顶层的写法，`preferShorterName`
还接受写在各条目格式配置里的写法，导出格式版本号不变：读取时没有 `autoMatch` 键就按平铺字段组装，
两者都有时以 `autoMatch` 为准；写出时两处都写，只认识平铺写法的客户端仍能读到，
只是不认识 `enabled`，会把只供浏览的源当作普通源使用。平铺写法待这类客户端淘汰后移除。

条目格式与线路格式各有多种实现，每种都有自己的配置对象（`selectorSubjectFormat*`、`selectorChannelFormat*`）。
写出时只写当前选中的格式，未选中的格式只在被改动过时才写，否则省略；读取时缺少的格式配置即为默认值，
任何版本的客户端都如此。这样订阅文件里只剩下真正生效的选择器，而编辑器里切换格式时已填写的内容也不会丢失。

`MediaFetcher` 先将结果写入共享回放缓存，再发布成功或失败等终态。
完成标记与结果按序通过 `flatMapLatest` 的缓冲区；重试时忽略旧查询的标记，
因此观察到终态时可以读取该次查询的完整结果（失败时为已收到的部分结果）。

查询可以暂停（`MediaSourceFetchResult.pause`）：进行中的请求被取消，已拿到的结果保留，
状态变为 `MediaSourceFetchState.Paused`（属于终态，等待完成的逻辑不会等它）；`restart` 从头重新查询。
播放页用它在开始播放后省资源，见 [MediaSelector](media-selector.md#web-自动选择)。

### `JsonApiMediaSource`

`JsonApiMediaSource` 面向把搜索、剧集列表与播放地址都放在 JSON 接口后面的站点。配置
（`JsonApiSearchConfig`）按三个阶段描述接口：搜索条目、取条目的剧集列表、为一集签发播放地址。
每个阶段是一个请求模板（地址、方法、请求头、请求体，变量用 `{name}` 代入）加几个
JSONPath 表达式；公共请求头（如 `apikey`）与地址前缀在三个阶段间共用。

#### 设计目标与取舍

- **与 Selector 源共用自动匹配层。** `JsonApiSearchConfig.autoMatch` 就是 `SelectorAutoMatchConfig`，
  搜索缓存也写进同一张 `WebSearchSessionCache` 表（剧集的站点 id 从播放页地址按模板反解，
  不单独存列）。关键字链（主名、回退关键字、记忆关键字的顺序与节流）是两种源共用的 `keywordSearchChain`；
  换词的间隔只在真要向站点发搜索请求时等，命中搜索缓存或站点搜索记忆（`SiteSearchMemory`）的不等。
- **请求节流是源级的。** 三个阶段的请求共用一个最小间隔（`requestInterval`），而不是像 Selector 源那样
  只在搜索之间等待：接口站点对剧集与播放请求同样限流，而且自动匹配一次会连着发搜索、剧集与播放请求。
- **线路是声明出来的。** 有的站点剧集列表里没有线路，线路只在播放响应的候选数组里以一个
  标识字段出现。因此线路格式 `declared` 让用户按 `名称=匹配值` 列出线路，每条线路列出全部剧集；
  播放时按资源所在线路的匹配值挑候选。资源 id 总是带线路（`源.条目id-线路-剧集id`）：
  同一集的各线路只差线路这一个维度，合并它们会让自动选择与失败换线路无从区分。
  声明的线路对每个条目都存在，但站点未必给每个条目的每条线路候选（例如新番与旧番走不同线路），
  所以默认在线路没有候选时退用第一条候选，让自动选中的资源总能播放；代价是播的可能不是所选线路，
  编辑器的播放详情页会标出这种退用。
- **搜索结果先认部再取剧集**（[搜索计划](#搜索计划)）。不是这一部的条目选择器也会排除，不值得为它们各发一次剧集请求。
  站点给出别名时（`selectAliases`）条目名与别名里最像这一部的作资源与搜索缓存里的条目名：
  选择器下游用同一判据按资源的条目名再过滤一次，保留站点标题会让只有别名对上的条目在那里被排除。
  条目 JSON 里带着 Bangumi 条目编号（字段或 Bangumi 式的封面路径）时先按编号认，不用配置，见[站点给的 Bangumi 编号](media-search.md#站点给的-bangumi-编号)。
- **播放地址在播放时签发。** 签发的地址有效期短（通常几十分钟），不能写进 `Media`。
  资源的 `download` 是 `ResourceLocation.WebVideo(页面地址, apiParameters = 播放请求的变量)`；
  `apiParameters` 非空表示"由接口解析"，播放与缓存前 `ApiVideoMediaResolver` 从 `MediaSourceManager`
  找到同 id 的源（它实现 `ApiVideoResolver`）当场签发，平台 WebView resolver 不打开页面。
  同一集的播放响应在源内短暂记忆（60 秒），同一集换线路不重复请求。
  用 `WebVideo` 的可选字段而不是新的 `ResourceLocation` 子类，是因为下载记录的反序列化遇到未知
  子类时会丢弃整个列表，旧版本客户端打开新版本写入的下载列表就会丢掉全部记录。
  已知限制：缓存下载中途地址过期后，下载器没有换地址重试的接口，与 Selector 源带签名的直链相同。
- **接口的请求头不发给视频主机。** 视频请求只带 User-Agent、Referer 与播放阶段单独配置的 `videoHeaders`，
  站点的 API key 不会流向 CDN；反过来视频主机要求的 Origin 一类请求头也不混进接口请求。
- **剧集列表自带的地址也在播放时重取。** 有的站点剧集列表就给出可播放地址，不需要签发请求
  （`JsonApiEpisodeFields.selectVideoUrl`，此时播放阶段的请求可留空）。这类地址同样不写进 `Media`：
  列表里的直链也可能带签名有时效，而播放时按条目 id 重取一次剧集列表读这一集的地址，代价与签发请求相同。
  资源仍走 `ApiVideoMediaResolver` 而不是 `HttpStreamingFile`，因为后者的 resolver 不带 Referer。
  同时配置了签发请求时，只对列表里没有地址的剧集发它。
- **编辑器的测试面板只在请求变化时重新请求。** 测试器缓存每个阶段的原始响应，只改 JSONPath 时
  用缓存重新解析。请求体代入变量后必须是合法 JSON（字符串位置自动转义），编辑器在发送前就能发现模板错误。

浏览方法与自动匹配产出相同的 `Media`（同一集两种途径得到相同的 `mediaId`），浏览时条目与剧集的站点 id
从页面地址按模板反解，模板对不上的地址视为不属于本源。

## 数据源阶级

> 自 Animeko v4.8。Channel 级阶级自 v4.9。

每个数据源拥有一个阶级 [`MediaSourceTier`][MediaSourceTier]。阶级值越低表示质量越高：`0`
为最高阶级。阶级影响 [MediaSelector](media-selector.md) 的两个环节：

- **排序**：有效阶级低的资源排在前面，详见[排序阶段](media-selector.md#排序阶段)；
- **快速选择**：阶级不超过阈值（目前为 `0`）的 WEB 数据源查询完成且有精确匹配结果后会被立即选择，
  无需等待其他数据源。超过阈值的数据源只能在等待一段时间、或 WEB 数据源全部查询结束后通过兜底逻辑被选择。
  入口为 `MediaAutoSelector.select` 的 WEB 阶段。

阶级来源于数据源配置 `MediaSourceArguments.tier`，通常由订阅提供；用户未配置时使用回退值
`MediaSourceTier.Fallback`（`2`）。

从 AniBaka 规则库导入或订阅的规则源按库里标注的广告情况定阶级：无广告 `0`、少广告 `1`、有广告 `3`
（`AniBakaRuleImporter.tierOfLabels`）。标了有广告、少广告的，或者规则里有步骤写了 `filterHlsAds` 的，
同时打上 `hls-ads` 标签（见「数据源标签」），播放时去掉插播广告。

`SourceProfiles` 记下每个数据源最近几次播放的实际表现（开播用时、分辨率与码率、有没有删到插播广告、规则源走没走 WebView、
失败），控制台据此给出建议阶级。选中一个资源记一次开播：播起来了、打开失败，或打开成功但还没播起来就报错（`SourceAttempt`）；
播起来之后出错另记一次。自己网盘的问题（没登录、空间不够）不记。解析到要嗅探时改选了别的资源，记一次「要嗅探」，不算播放也不算失败。规则源最近几次大多要 WebView 嗅探才拿到视频时，`mediaSourceTiersFlow` 给出的阶级比配置高一级；
最近三天里开播大多失败的源（至少两次、且比播起来的多，`SourceProfiles.failingSources`）再高两级，免得每次都先在它上面失败一次再换；
其中一次都没播起来、失败至少三次的，连同各 Channel 一起降到最低一级（`SourceProfiles.demoteFailing`），开查排在所有别的源后面（同时搜索的源有上限时常常轮不到），
别的源都没有能选的资源时才选它。过了三天这些失败就不算了；降级不越过最低一级；其余数据源的阶级只取配置。

### Channel 级阶级

> 自 Animeko v4.9

`SelectorMediaSource` 支持 channel（俗称“线路”）：同一个页面上的多个播放列表。
数据源解析出的 channel 名称会写入资源的 `Media.properties.alliance` 属性。

`SelectorMediaSourceArguments.channelTiers` 可以为单个 channel 指定阶级，覆盖数据源整体的
`tier`；未列出的 channel 回退到数据源阶级。资源的**有效阶级**因此为：

```
有效阶级 = channelTiers[channel 名] ?: 数据源 tier
```

排序与快速选择都按有效阶级进行。这意味着：

- 同一数据源的不同 channel 可以与其他数据源交叉排序；
- 数据源整体阶级较高（数值大），但拥有一个 tier 0 channel 时，该 channel 的资源仍可被快速选择立即选中；
- 反之，数据源整体是 tier 0，但被降级的 channel 的资源不会被立即选中，只能走兜底。

订阅 JSON 中的配置示例（`SelectorMediaSourceArguments` 片段）：

```json
{
  "name": "示例源",
  "tier": 2,
  "channelTiers": {
    "线路A": 0,
    "线路B": 1
  }
}
```

新增字段对旧版本客户端向后兼容：解码器开启了 `ignoreUnknownKeys`，旧客户端会忽略
`channelTiers` 并继续使用数据源级阶级。

## 订阅启用状态

`MediaSourceSubscription.enabled` 持久化订阅的启用状态，默认值为 `true`。
禁用的订阅不参与自动或手动刷新。TV 设置中的订阅开关同时批量启用或禁用该订阅的所有数据源，
单个数据源仍可独立调整启用状态，不改变所属订阅状态。

`MediaSourceSubscriptionUpdater` 在订阅仓库事务之外下载订阅，在事务内检查当前启用状态并应用数据源差异。
订阅开关与差异应用共用仓库的串行更新边界，确保下载期间禁用订阅后不会应用过期响应。

## 数据源标签

订阅可以在数据源条目上写 `tags`，告诉客户端这个数据源需要特殊处理。标签写在条目上而不是 `arguments` 里，
因此对所有数据源类型通用。标签随订阅更新覆盖到本地配置 `MediaSourceConfig.tags`，用户不能修改；
本地添加的数据源没有标签，导入的数据源保留导入内容里的标签。

```json
{
  "schemaVersion": 2,
  "mediaSources": [
    { "id": "example", "tags": ["hls-ads"], "factoryId": "web-selector", "version": 2, "arguments": { } }
  ]
}
```

已知的标签见 `MediaSourceTags`：

- `hls-ads`：这个数据源的 HLS 播放列表可能插有广告。过滤插播广告要在起播前探测时间戳，会推迟开播，
  所以默认的「智能」模式只对带这个标签的数据源过滤，见 `HlsAdFilteringMode`。

客户端忽略不认识的标签，旧客户端忽略整个 `tags` 字段，所以新增标签不需要提升 `schemaVersion`。
订阅文件由第三方维护，已发布的标签不能改名。

## 触屏的「数据源管理」

手机、平板与电脑版设置里的「数据源管理」是单独的一页 `MediaSourceManagePage`（`ui-settings` 的 `tabs/media/manage/`），顶上分段换四页，
分法同 Web 控制台的数据源标签。`TouchSettingsLayout` 把这一类的整个右栏（连顶栏）交给它画（`TouchSettingsEmbedded.page`）。
电视上的同一类是设置清单里的几行（`mediaSourceItems()`），要打字的在 Web 控制台里填。

| 页 | 内容 | 「+」 |
|---|---|---|
| 列表 `SourceListTab` | 全部数据源，先后就是优先级。搜索、筛选、分组，行尾开关当场启用、停用；点一行开操作面板 `SourceActionsPanel`，长按多选 | 添加数据源、导入配置或规则 |
| 订阅 `SubscriptionsTab` | 每个订阅一行，点进详情 `SubscriptionDetails`；全部更新；「更新时恢复订阅里的顺序」 | 添加订阅 |
| 网盘 `DrivesTab` | 每个网盘一张卡片：账号与档位、转码播放、登录、退出登录 | 添加数据源 |
| 本地 `LocalSourcesTab` | 自己加的本地文件夹（安卓才有）与 WebDAV 服务器：媒体文件夹、往下找几层、编辑、删除 | 本地文件夹、WebDAV |

- **顺序**：「调整顺序」（`SourceOrderList`）里订阅来的与自己添加的混在一起排，点完成才存。手指按在把手上时列表不滚（一下拖得快时，列表会抢先当成滚动）；换过顺序以后列表停在原处，拖到最前面的那一行不会被顶出屏幕。进去时搜索、筛选与分组都清掉，排的总是全部。
  「更新时恢复订阅里的顺序」开着时，更新订阅会把订阅来的排回订阅里的顺序，页面顶上照实说明。
- **多选**：操作只作用于选中而且此刻列着的（搜索、筛选以后看不见的不算）。订阅来的不能单独删除，删除时跳过并写出个数。
- **复制为自定义数据源**：订阅来的配置随订阅更新，要改的先复制一份（去掉所属订阅），复制完直接打开编辑页；没有编辑页的几种不给。
- **导出**：复制到剪贴板，格式是「导入配置或规则」认的那一种。没有配置（`serializedArguments` 为 null）的导不出来，跳过。
- **写库**：`SourceOperations` 与 `LocalDriveEditor` 用设置的 `SettingsViewModel` 的作用域，各做各的，连着点几个开关不会互相取消，离开页面也做完。
- **订阅的名字**：作者没写名称的用链接（`MediaSourceSubscription.shortName`）；放在 GitHub 上的只留「作者/仓库/文件」。订阅详情里写全。
- **搜索框**（`focusOnlyWhenTouched`）：手指点到才拿得到焦点。收起下拉菜单时系统会替页面找焦点，落到输入框就会弹出键盘；别的触屏页面里有常驻的输入框时也用它。
- **打开指定的一页**：`AniNavigator.navigateMediaSourceManage(tab)`。订阅页「网盘需要登录」「网盘空间不足」的入口打开「网盘」。

代码地图（都在 `manage/` 下）：`ManagedSources.kt` 是列表的一行、筛选与分组（纯函数），`SourceListState.kt` 记着怎么看与正在做什么（多选、调整顺序），
`SourceTestRunner.kt` 一次测多个数据源的连接，`SourceManageUi.kt` 是几页共用的分段、行与卡片。

## 扩展数据源支持

有以下多种方法扩展数据源支持：

- （最简单）编写通用的数据源的配置。`Selector`、`JSON API`、`RSS` 等类型的配置写好以后，在“设置-数据源管理”的“+”里选“导入配置或规则”，
  或作为订阅添加。只需编写一些 CSS Selector 或 JSONPath 配置即可使用。
- 实现新的 `MediaSelector`。参考 `IkarosMediaSource`（位于 `datasource/ikaros`）。通常需要为 Izuko TV
  仓库提交代码，增加一个新的模块。

[Media]: ../../../../datasource/api/src/commonMain/kotlin/Media.kt

[MediaSource]: ../../../../datasource/api/src/commonMain/kotlin/source/MediaSource.kt

[MediaSourceTier]: ../../../../datasource/api/src/commonMain/kotlin/source/MediaSource.kt

[dmhy]: http://www.dmhy.org/

[Mikan]: https://mikanani.me/

[Ikaros]: https://ikaros.run/

[CSS Selector]: https://developer.mozilla.org/zh-CN/docs/Web/CSS/CSS_selectors
