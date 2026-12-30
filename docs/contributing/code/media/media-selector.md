# MediaSelector

自动选择的实采回归用例、清洗规则和采集命令见
[实采数据驱动的自动选择回归测试](../../../../app/shared/app-data/src/desktopTest/resources/media-selector-traces/README.md)。

MediaSelector 是用于管理一组 `Media`
，通过对其进行过滤、应用用户偏好以及上下文信息，最终选择出单个 `Media` 资源的选择器接口。

MediaSelector 主要包含以下四个阶段：

1. **过滤**：基于条目和剧集信息，遍历每个 media，决定是保留还是排除一个
   media。当被过滤时，会携带排除原因。
2. **排序**：通过第一阶段的 media，将会按阶级（数据源或 channel 级，代表质量）、字幕类型等属性排序。
3. **偏好**：根据用户对这个番剧的偏好，只采取满足用户喜好的 media。
4. **选择**：支持手动或自动方式来选中某个 [Media]：
    - 手动调用 `select` 方法。
    - 自动通过 `trySelectDefault`、`trySelectCached` 或 `trySelectFromMediaSources` 等方法完成。
    - 临时选择 `selectTemporarily`：只更新本会话的选择，不写偏好。用于拖入的本地文件、
      关掉「记住选择」时的手动查找点选，见[选源界面](media-selector-ui.md)。

   最终选定的资源会存入 `selected: StateFlow<Media>`，并通过 `events` Flow 广播变更。

## 前提问题

在详细介绍算法之前，我们先解决一些动机问题。

### 为什么需要过滤和排序

- 数据源的条目搜索是不准确的。假设正在观看“日常”第一集，向数据源搜索“日常”，会得到“日常”以及其他任何包含“日常”的条目，如“坂本日常”；
- 数据源的剧集是不准确的。详见：[为什么要考虑两种序号](#为什么要考虑两种序号)。

### 为什么要考虑两种序号

因为数据源对于有分割放送的系列的查询是不准确的。数据源给出的序号是可能有歧义的，届时我们必须选取 `ep`
或 `sort` 匹配。

例如“无职转生”系列，在播放 `无职转生 第2部分` 的第 2 集（`ep=2`, `sort=13`）时，数据源可能会返回以下情况：

- (Q1). `无职转生`（01 ~ 11 话）和 `无职转生 第2部分`
  （01 ~ 12 话）
- (Q2). `无职转生`（01 ~ 11 话）和 `无职转生 第2部分`
  （12 ~ 23 话）
- (Q3). `无职转生`（01 ~ 23 话）

为了播放正确的剧集，我们可以使用条目内序号 `ep` 或者系列内序号 `sort` 匹配。一个正确的匹配算法应当：

- 对于 Q1 情况，根据名称*精确匹配*到 `第2部分` 的番剧，然后播放其中的 `02`（匹配 `ep`）。
- 对于 Q2 情况，根据名称*精确匹配*到 `第2部分` 的番剧，然后播放其中的 `13`（匹配 `sort`）。
- 对于 Q3 情况，根据名称*模糊匹配*到番剧，然后播放其中的 `13`（匹配 `sort`）。

#### sort 和 ep 匹配优先级的考虑

在上面的示例中，注意到有时候需要使用 `sort` 匹配，有时候又需要使用 `ep`。

一个合理的优先级方案是：

- 当精确匹配条目（番剧）标题时，优先使用 `ep` 匹配，其次使用 `sort`。
- 当模糊匹配条目（番剧）标题时，优先使用 `sort`，其次使用 `ep`。

更准确的剧集选择需要数据源能识别到季度信息和分割放送。

> 考虑边界情况：使用上述示例，但假设正在 `无职转生 第2部分` 的第 1 集（`ep=1`,
`sort=12`），如果优先级不是上述方案，则会匹配错误。

> [!WARNING]
>
> 此行为暂未在 Ani 4.8.0 中实现。4.8.0 实现的算法总是优先匹配 `sort`。
> 此问题在 [#1448](https://github.com/open-ani/animeko/issues/1448) 中跟踪。
> 下面的拆分季规则覆盖了 Q1 到 Q3 里当前条目是后半的情况。

### 拆分季的季内序号

Bangumi 把一季拆成几个条目时（`无职转生 第2部分`、`Re:0 第四季 夺还篇`，见[条目系列](../subjects.md#条目系列和续集)），
站点未必照拆。对 2026-10 几个常用网页源的抓取显示，后半的集在站点上只有三种编号：

- 后半自己一页，从第 1 集编号：站内序号等于 `ep`；
- 整季合成一页，从第 1 集编号，页名用前半的名字、季名或两段篇章名；
- 后半自己一页，但接着前半往下编（`第二季 Part.2` 是 14 至 25）。

后两种的站内序号都是**季内序号** `sort - max(季首 sort, 1) + 1`：
Bangumi 对同一季各段的 `sort` 连续编号，所以 `sort` 减去季首就是整季里的位置；sort 为 0 的序章不占号，
站点要么不给它编号，要么按官方记作第 0 集。它既不是 `ep`，也只在季首 `sort` 为 1 时等于 `sort`，
所以 `sort`/`ep` 两种匹配都对不上合并页：按 `ep` 会选到前半的同号集，按 `sort` 对 Re:0 这种全系列连续编号的会落到页面之外。

规则只对后半生效（第一段的季内序号就是 `ep`），只看数据源页面（BT 和本地缓存按通常规则），
并按页面的编号方式而不是按资源逐个判断。一个页面是一个数据源里同一条目名、同一线路的全部资源：
同一页的不同线路可能一个接着编、一个从 1 编，要分开看。先由页名判断页面属于哪一季、是哪一段：

| 页名 | 页面 |
| --- | --- |
| 带系列里其他季的季度编号（`第三季`、`Ⅲ`、`Season 3`，`第一季` 总是算存在） | 其他季，按其他季度排除 |
| 本季有季度编号而页名没有、也不含本季特有的篇章名，且系列里有没编号的另一季 | 那一季的（通常是第一季），按其他季度排除 |
| 当前条目自己的名字，或含有当前这段的分段标记（`第2部分`、`Part 2`、`夺还篇`）且不含其他段的标记 | 当前条目自己的页 |
| 前半的名字、季名、含有其他段的标记，或季度编号是本季的 | 本季的合并页或其他段的页 |
| 都不是，只与本季的名字相似 | 当作合并页 |

再按页面的编号接受站内序号：从大于 1 的序号开始编的页接受季内序号或 `sort`；
当前条目自己的页从 1 编时只认 `ep`，但条目数超过本段集数两个以上时页面装的是整季，认季内序号；
其他页只认季内序号，并且条目数必须超过前面各段的总集数加上前面各段可能占号的条目数（正片中间的特别篇、sort 为 0 的序章），
否则它只装着前半，或者多出来的只是编了号的特别篇：`86` 前半 11 集之后有 11.5 集，只有 12 个条目的合并页分不清第 12 个是它还是后半第 1 集。

「当前条目自己的名字」只算认得出是这一段的：与其他段同名、或就是某个名字去掉分段标记后的季名的不算。
选源时给条目补的别名可能就是季名（港台译名按条目名里的季号补成「XX 第二季」），算作自己的名字的话，只装着前半的「XX 第二季」页
会被当成后半自己的页，按 `ep` 选到前半的同号集。

自己的页面上多出的一两个条目通常是编了号的总集篇或特别篇，不能因此当成整季；超过两个才当成整季，
代价是用后半名字命名的合并页在后半刚开播的头两集会选到前半。
与条目名只是相似的页面不按 `ep` 匹配：它可能是合并页，按 `ep` 就选错了，宁可漏掉一个后半自己的页面。
站点把特别篇编进正片序号的长页面靠条目数认不出来，这种页面上后面各集的季内序号都会偏移，前面各段的特别篇数只能用来跳过最短的那种。

季内序号匹配的资源 `episodeMatchKind` 为 `SEASON`。页名去掉分段标记后与条目名或季名一致的记为精确匹配，
能进入快速选择。标题匹配规则对本季的页面用去掉分段标记的页名，并把前半的名字和季名也算作当前条目的名字，
`无职转生Ⅱ 到了异世界就拿出真本事 Part 2` 这样的页名才能与 `无职转生 第二季 ～到了异世界就拿出真本事～` 对上。

对 2026-10 抓取的 231 个页面、431 条线路按 10 个后半条目各两集做回放，共 1134 行，每行的正确答案按页名、条目数和编号方式人工核对：
不用拆分季信息时 65 行会选到错的集、146 行漏掉；用拆分季信息后没有选错，也没有漏掉。
条目数与各段集数对不上、人工也判断不了的 7 条线路（14 行）不计（序章是否占号、多出或缺少的条目是不是特别篇），
其中只比前半多一个条目的 3 条按上面的规则跳过，其余的仍按季内序号选。

拆分季由服务端从系列主线识别（sort 连续并且名字去掉分段标记后相同的相邻条目是同一季），随条目的系列关系下发，
`SubjectSeriesInfo.compute` 直接取用，客户端不自己识别。客户端只解析站点页名里的季度编号和通用分段标记。

页面规则独立于候选列表（`SplitSeasonPageMatcher`），[手动查找](media-selector-ui.md#手动查找)打开线路时按同一规则预选剧集，
自动选择与手动查找对同一页面给出同一项。

弹弹 play 的弹幕自动匹配也用这条规则，把弹弹的一部番剧当作一个页面（`SplitSeasonDanmakuMatcher`）。
弹弹常把拆分季合成一部番剧从 1 编号，并且只关联到第一段的 Bangumi 条目，所以后半在弹弹查不到关联时先用前面各段的条目查。
弹弹关联到当前条目的番剧，名字认不出时当作当前条目自己的页面。
后半只按标题和季内序号匹配，不按 `sort`、`ep` 或集名模糊匹配：合并番剧上还没有当前集时，它们会落到前半的同号集，
弹幕错集比匹配不到更难发现，匹配不到时用户还能手动选。

## 过滤阶段

在整个[资源查询-选择-播放流程](../media-framework.md#资源查询-选择-播放流程)中，资源主要是在
`MediaSelector` 环节过滤和排序。

> 这里说“主要是”，是因为 `MediaSource` 自身可以进行一些非常保守的过滤（例如按集号）。
> 数据源返回整个条目的资源，不按当前剧集裁剪；按剧集筛选是 `MediaSelector` 的第 0 条规则。

> 过滤时每条资源的标题、条目的几个名字要反复规范化（`MediaListFilters.removeSpecials`），算过的照原文与开关记在全局一份里（`NormalizedTitles`，
> 至多 8192 条，算的时候不拿锁），同一个标题只算一次。作品类别、真人、短剧这几条标题规则（`WorkKinds`、`NotAnimeMarkers`）先在转成小写的标题里
> 找它们一定有的字，找不到就不跑正则；数字替换也先看有没有那几个数字字。安卓上每跑一次正则都要开一个匹配器、把标题拷进去，这几处省的就是这个；
> 认法跟逐条跑正则一样。

> [!TIP]
>
> 所有的过滤和排序算法的代码入口点位于 [MediaSelectorFilterSortAlgorithm][MediaSelectorFilterSortAlgorithm]。

过滤阶段目前是独立考虑每个 media 的。

过滤算法可以用以下简化的代码描述：

```kotlin
// class MediaSelectorFilterSortAlgorithm

fun filterMediaList(
    list: List<Media>,
    preference: MediaPreference,
    settings: MediaSelectorSettings,
    context: MediaSelectorContext,
): List<MaybeExcludedMedia> =
    list.filter { filterMedia(it, preference, settings, context) }

private fun filterMedia(
    media: Media,
    context: MediaSelectorContext,
    settings: MediaSelectorSettings,
    preference: MediaPreference,
    mediaListFilterContext: MediaListFilterContext?
): MaybeExcludedMedia {
    if (rule1()) return exclude()
    if (rule2()) return exclude()
    if (rule3()) return exclude()
    // ...
    return include()
}
```

### `MaybeExcludedMedia`

Sealed class [`MaybeExcludedMedia`][MaybeExcludedMedia] 表示一个可能被排除的资源，包含其被排除的原因。它包装一个
`Media`, 并将其标记为包含或者排除：

- 如果是包含（`MaybeExcludedMedia.Included`），还会携带一些元数据 `MatchMetadata`，方便后续排序：
   ```kotlin
   data class MatchMetadata(
       val subjectMatchKind: SubjectMatchKind, // FUZZY or EXACT
       val episodeMatchKind: EpisodeMatchKind, // NONE, EP, SORT, SEASON
       /** 条目名称相似度 */
       val similarity: @Range(from = 0L, to = 100L) Int,
   )
   ```
- 如果是排除（
  `MaybeExcludedMedia.Included`），还会携带被排除的原因。所有可能的原因将在 [过滤阶段](#过滤阶段) 列举。

### 过滤规则列表

参考代码中 [`MediaSelectorFilterSortAlgorithm.filterMediaList`][MediaSelectorFilterSortAlgorithm]。

第 0 条规则是**当前剧集匹配**：`episodeRange` 包含当前剧集的 `sort` 或 `ep` 才保留，
否则以 `MediaExclusionReason.EpisodeMismatch` 排除；`episodeRange` 为 `null`（无法解析集数）也视为不匹配。
标题只写了卷号的 BD 分卷（`Vol.7`、`Vol 7`、`Volume 7`，见 `isVolumeTitle`）不同：标题解析不把卷号当集数，也不把它当季度全集，
`episodeRange` 为 `null`（或只认出 OAD / SP 这类、一集正片都没有，如「VOL.01-06+OAD」），看不出含哪几集，以 `MediaExclusionReason.UnknownVolumeEpisodes` 排除 ——
自动选源不挑，选源面板列在已被排除的资源里（「未标明集数」），可以手动选；标题另写了集数范围的（「Vol.7 [25-28]」）照范围匹配。
标题带 BD、认不出集数的资源，标题解析当成季度全集（`S?`），对每一集都算匹配；单独发布的 BD 特典不是（见 `isBonusTitle`）：
「[特典08]」「[映像特典02]」「[EX01]」解析成第几个特典（`SP08`），选正片哪一集都集号不符；只写「[特典]」的集数留空，
同分卷一样以 `UnknownVolumeEpisodes` 排除、可以手动选。「[正片+特典映像]」「[01-26全集+OVA+特典]」这类捎带特典的合集照旧。
条目名以 OVA 结尾的条目额外接受 `OVA` 类型的特别篇。
正在观看拆分季的后半时，数据源页面上的集改按[季内序号](#拆分季的季内序号)匹配。它先于本地缓存豁免，
否则看第 2 话时会自动选中第 1 话的缓存。自动匹配页不展示这类排除；
[BT 资源页](media-selector-ui.md#bt-资源页)把集数不符作为一种排除原因展示在已被排除的资源里，
取消按集筛选后列表基于不含第 0 条规则的条目级候选，没有这一原因。

**排除的字幕组**：资源的字幕组（`Media.properties.alliance`）匹配用户在“观看偏好”里设置的排除名单
（默认偏好的 `MediaPreference.excludedAlliancePatterns`，正则；空白项忽略，不是合法正则的按字面匹配；
繁简写法都认，规则与字幕组名都再转成简体比一次）时，
以 `MediaExclusionReason.ExcludedAlliance` 排除。它排在本地缓存豁免之后、其余规则之前：已缓存的不受影响，
被排除时原因就是这一条。和其他按偏好过滤的原因一样，展开“显示被排除的资源”后仍可手动选择。

**按标题排除**（`TitlePatterns`，紧接字幕组那一条）：标题写着是光盘原盘（BDMV、BDISO / DVDISO / ISO、「原盘」「原碟」，`isDiscImageTitle`）的
以 `MediaExclusionReason.UnsupportedByPlatformPlayer` 排除：下下来是整张盘，认不出哪个文件是哪一集，也大得多。
默认偏好写了标题排除 / 包含（`MediaPreference.excludedTitlePatterns` / `requiredTitlePatterns`，写法同字幕组排除）时，
标题或字幕组名合了任意一条排除的、或者写了包含而一条都没合的，以 `MediaExclusionReason.ExcludedTitle` 排除，照样能手动选。

**条目名匹配**：资源的条目名精确等于系列中其他季度的名称时，以
`MediaExclusionReason.FromSeriesSeason` / `FromSequelSeason` 排除；WEB 资源还要求条目名包含条目的某个名称，
或与之足够相似（把季号挪到末尾后再比一次），否则以 `MediaExclusionReason.SubjectNameMismatch` 排除。
条目的名称里有系列关系推出的「系列名 第N季」（`SubjectSeriesInfo.seasonAliases`，见 `seriesSeasons`：第一部 TV 是第 1 季，
之后名字写了季的按写的、只比第一部多一两个字的（「继 怪怪守护神」「某科学的超电磁炮S」）算下一季，带篇名的就不往下推），
系列中其他季度的名称里也有它们各自的这个名字：Bangumi 不一定登了「怪怪守护神 第2期」这种别名，站点给第二季起名「怪怪守护神第二季」，
有了它本季的页面才对得上，第一季也才会把第二季的页面按季号排除。数据源认站点条目用的是同一组名字（[数据源搜索](media-search.md#请求里的名字)）。
后面各季在 Bangumi 上的名字常不写季号（「辉夜大小姐想让我告白？～天才们的恋爱头脑战～」只比第一季多一个问号），这时推不出它们是第几季。
所以系列的第一部（`seasonSort` 为 1、有续集，名字没写季号或只写了第 1 季）另按 `SeasonNumberConflict.firstWorkOf` 认：
它就是第 1 季，WEB 资源的条目名只写了第二季及以后的（「…第二季」「…第三季」「…第四季」），按系列名排除之后仍没排除的，
以 `FromSeriesSeason` 排除；同时写着第一季的跨季合集（「【第一季+第二季】」）不排除。

BT 资源没有条目名，原本只认标题里完整出现的续作名（「约会大作战 第五季」）。字幕组常把季号写在番名后面
（「[约会大作战][Date A Live V][01]」「约会大作战5 / デート・ア・ライブ Ⅴ / Date A Live S05」），第一季的名字又是各季名字的前缀，
这些会被当成第一季的同号集。所以 BT 资源再按标题写明的季号认（`BtTitleSeason`）：标题任何位置明写的「第N季」「第N期」「Season N」
「Nth Season」「S05」「S05E01」，以及紧跟条目某个名字的罗马数字（Ⅱ~Ⅷ、大写 II~VIII，可隔空格）和紧贴中日文名的一位数。
后两种只在名字后面认（标题别处的「X」「V」多是别的意思），同一处有更长的名字对得上时按更长的算（「女神异闻录5」本身带数字）。
判断与站点页名相同：条目名写了季号的按 `SeasonNumberConflict.of`，系列第一部按 `firstWorkOf` 当第 1 季；
标题写的季号都是本系列别的季、没有本季时以 `FromSeriesSeason` 排除，跨季合集（「第一季+第二季」「I-V」）不排除。
BT 标题写明是剧场版、外传、OVA 而条目不是这一类的，同在线源（`WebWorkKindCheck`）以 `SubjectNameMismatch` 排除，
合集的认法见[数据源搜索](media-search.md#否决)。与本篇同时播出的番外（「XX 迷你动画剧场」，本篇见[数据源搜索](media-search.md#规则)规则 6），
只写着本篇名字的标题是本篇的，以 `SubjectNameMismatch` 排除：本篇各集与番外同时出、集号相同，标题又只写本篇的名字。
本篇的名字随系列信息（`SubjectSeriesInfo.parallelMainWorkNames`，两条路都带）进选择器。三项都在 `BtTitleRules`。

站点把整个系列放在一个不带季号的条目下、按系列内序号连续编集时（站内“凡人修仙传”的第 159 集即
“凡人修仙传 第四季”的第 35 集），资源的条目名比不出季度，此时以**系列内序号**认领：当前剧集的
`sort` 与 `ep` 不同、且资源的 `episodeRange` 包含 `sort` 时，视为本条目的资源，上面两类排除都不适用。
`sort` 在整个系列中唯一，两者不同即说明本条目不是第一季，因此这个条件挡得住系列内其他季度的资源；
WEB 的条目名检查还额外要求条目名去掉季号后与资源的条目名相同，以免无关长篇因为同样有这个序号而混入。
`sort` 也可能只在一季之内接着编：一季拆成两段时，第二段常接着第一段编号（从 12 起），系列页面上的同号集是前面某季的。
`SubjectSeriesInfo.sortsSpanSeries` 判断本条目正片第一集的 `sort` 是否接在系列主线上前面各条目的正片之后（集数取系列关系图），
判为否时不以系列内序号认领。播放页的选源上下文 (`PlaybackSeriesInfo`) 与 `SubjectRelationsRepository.subjectSeriesInfoFlow` 都带上这一项。

接在本篇后面编号的 OVA、特别篇（`SubjectSeriesInfo.hostWork`，见[数据源搜索](media-search.md#认集)）放在本篇的页上时，
资源的条目名是本篇的名字。WEB 资源的条目名是本篇的某个名字、且按本条目的 `sort`（与 `ep` 不同）认领了这一集时（`claimsAsHostWorkEpisode`），
数据源已经只留下本条目的集，上面两类排除与条目名检查都不适用；匹配程度照常按名字算，是模糊匹配，站点给本条目单独开的页优先。
本篇页上只按 `ep` 对上的（本篇自己的第 1 集）不收。

**字幕类型**：资源的字幕类型（`Media.properties.subtitleKind`）在当前平台被设为隐藏（`MediaSelectorSubtitlePreferences.forPlatform`）时，
以 `MediaExclusionReason.UnsupportedByPlatformPlayer` 排除。标题写着「外挂」的资源（`SubtitleKind.EXTERNAL_DISCOVER`，
字幕是视频旁边的单独文件）在安卓与桌面上隐藏，但应用自己找得到字幕的不藏（`SidecarSubtitleSources`）：
BT 播放时在种子里找视频旁边的字幕一起下载，这类改为低优先级，照常列出、排到后面；
网盘资源建的时候就标成数据源提供的外挂字幕（`SubtitleKind.EXTERNAL_PROVIDED`），播放与缓存都会挂上视频旁边的字幕，按正常资源处理。
在线直链只有一个视频地址，仍然隐藏。

`MediaSelector.subjectCandidates` 跳过第 0 条规则、保留其余规则与排序，
提供整个条目的候选，供[批量下载](media-downloads.md#添加下载)按线路规划各集的资源，
以及 BT 资源页取消按集筛选时展示。

## 排序阶段

排序入口为 [`MediaSelectorFilterSortAlgorithm.sortMediaList`][MediaSelectorFilterSortAlgorithm]。
排序是**稳定**的，按以下优先级逐级比较，前一级相等才比较下一级：

1. **是否被排除**：`Included` 在前，`Excluded` 全部排在最后；
2. **播放器兼容性**：当前平台播放器不能正常播放的字幕类型靠后，上面低优先级的 BT「外挂」资源也在这里排后；
3. **资源类型**：本地缓存永远最前；其余按用户偏好的类型（`preferKind`，WEB 或 BT）排序；
4. **下载代价**：`Local` < `Lan` < `Online`；
5. **阶级（tier）**：按资源的*有效阶级*升序。有效阶级优先取该资源所属 channel 的阶级
   （`MediaSelectorSourceTiers.channelTiers`，以 `Media.properties.alliance` 为 channel 名），
   未配置时回退到数据源阶级，详见[数据源阶级](media-source.md#数据源阶级)；
6. **发布时间**：新的在前；
7. **条目名称相似度**：高的在前。

由于 channel 阶级参与第 5 级比较，同一数据源不同 channel 的资源可以与其他数据源交叉排序。
例如 A 源的 channel A/B 为 tier 0、B 源的 channel C 为 tier 1 时，排序为
`A/channelA、A/channelB → B/channelC`，而不是按数据源整体分块。

快速选择（`MediaAutoSelector.select` 的 WEB 阶段）同样按 channel 粒度判定：
只有有效阶级不超过阈值的资源才会被立即选择。

## 资源类别的先后

偏好里的「数据源类型的先后」是三类资源排的先后（`MediaSelectorSettings.kindOrder`，`SourceCategory`：BT、在线、网盘；判法在 `KindOrder`）。
`MediaSourceKind` 只分 BT 与在线，网盘类的源也是在线类，所以类别从源上认（`SourceCategory.of`：自己的网盘、加进网盘的分享、网盘分享搜索是网盘），
选源上下文带着各源的类别（`MediaSelectorContext.sourceCategories`）。本机缓存与设备上的文件夹不归类，不受限制。

- 自动选源只选列表里的类别（`KindOrder.allows`），照偏好挑时按先后一类一类试（`KindOrder.selectFrom`，在线一类先在条目名相似度高的里挑）；
- 没设过的照已发布版本存的「优先的源类型」推（`effectiveKindOrder`、`KindOrder.fromLegacy`）：在线 → 在线、BT、网盘；BT → BT、在线、网盘；没选 → 不限；
- 改的时候用 `withKindOrder`；选源器里「先等哪一类查完」「在线源的截止时间」读的 `preferKind` 是先后里的第一类。

**只按偏好挑**（`MediaSelectionDecider.findPreferred`，[选源服务](#选源服务)的 `preferred` 用）：分辨率、字幕语言都对不上，或类别都不在先后里时返回没有，
不随便挑一个。播放的自动选源照旧兜底。

偏好字幕组（`MediaPreference.alliancePatterns`）一条编一个正则、先后照写的（`preferredAllianceRegexes`，挑字幕组与选版本排档 `PreferenceRank` 共用）：
不是合法正则的（只写「*」、括号不成对）照字面比，不抛，存着的偏好读出来就能用。

## 播放线索

用户的期待是「上一集看的哪个资源，下一集就顺着它播」。播放线索（`PlaybackLineage`，按番存在 `SubjectSourceTable` 里（`subject_sources.json`，放不下时先丢最久没播的；原先存在选源偏好里的线索升级时导入），经 `PlaybackLineageRepository` 读写）
记下正在顺着看的资源「下一集从哪里接着找」。切集时（`SourceSelectionExtension`）缓存那一步之后先顺着它找（`PlaybackLineageSelection`），
找不到才进入后面的流程，选源设置（偏好类型、阶级、分辨率等）只在这时才起作用。

每类资源怎么记、怎么顺着找由 `EpisodeContinuation` 的实现决定（`EpisodeContinuations` 汇总，在 `UseCaseModules` 登记；
资源交给第一个认领它的实现，网盘排在在线源前面，因为网盘资源也是在线类）：

| 资源 | 线索 | 顺着找 | 候选里没有时 |
| --- | --- | --- | --- |
| 分享里的文件（分享搜索、我添加的分享） | 分享 + 分享里的文件夹（`DriveShareLineage`） | 同一个分享、同一个文件夹（同一个版本）里的这一集 | 列那一个文件夹 |
| 自己网盘的文件 | 文件夹（`DriveFolderLineage`）；直接被搜到、不在按名字搜到的文件夹里的文件不记 | 同一个文件夹里的这一集 | 列那一个文件夹 |
| BT | 整季包记种子，单集记字幕组 + 分辨率 + 字幕语言（`TorrentLineage`）；标题开头没有字幕组方括号的单集发布，数据源把整个标题当字幕组，里面带标记的集号（`S02E06`、`EP06`、`第06集`、` - 06`）换成 `*` 再记（`TorrentReleaseGroup`），各集才是同一个；认不出字幕组不记 | 同一个种子；同一个字幕组同规格的这一集（整季包记着的那个种子在就先取它） | 那个源单独查一次 |
| 其余在线类（网页抓取、规则源、JSON 接口、媒体服务器、直链） | 数据源 + 站点上的条目名 + 线路 + 条目页地址（`WebSourceLineage`；地址从搜索缓存里按播放地址查，没缓存过时没有） | 同一个源、同一个条目页、同一条线路的这一集 | 记着条目页时直接打开这一页找（`SubjectPageMediaSource`，网页抓取源与规则源）；没记、页打不开或页上没有这一集时那个源单独查一次 |

[浏览记忆](media-selector-ui.md#浏览记忆)回放排在线索之后：「播放并记住」是手动选择，选中的资源同时记成线索，之后由线索顺着找；
回放只在还没有线索时（如应用更新前记下的）起作用，播起来后线索接着记下。

切集时的顺序（`SourceSelectionExtension`，同一协程里串行，前一步没选上才走下一步）：

1. 缓存（`EpisodeCacheSelection`）：这一集有下完的缓存就播它（`MediaCacheState.COMPLETED`），不管是不是线索上的版本，同一类里线索上的优先。
   只有没下完的缓存（BT 边下边播）时看设置「没下完的 BT 缓存先播」（`MediaCacheSettings.playUnfinishedCacheFirst`，默认开，
   开着就播它；关着时不抢开播，先走后面的线索与自动选择，自动选择也不先选缓存，都没有才播它）。
   从缓存页、控制台缓存列表点进来的（`CachePlayRequests`，一次性的标记）没下完的也播。没下完、还不能播的缓存（在线源的 m3u8）被排除，不算。
   这一步不等网络数据源：先读缓存的元数据看本机有没有这一集的缓存记录（`EpisodeCacheRecords`，不等缓存恢复、不等 BT 服务），
   没有就直接往下；有才等本地缓存源查完（平时几毫秒）。等不到（没下完的 BT 缓存要等 BT 服务连上）或选源器没准备好时算拿不准，
   不回放浏览记忆，自动选择照常先等缓存（设置关着、又不知道有下完的缓存时不先选缓存）。
2. 在已经查完的数据源的候选里找线索上的网上资源（缓存播不播第 1 步已经定了，这里不挑缓存）。查询会话按条目复用，切集时候选多半已经在手上。
3. 还没有：直接去取很快的线索（`EpisodeContinuation.isQuickToResolve`，网盘只列一个文件夹，记着条目页的在线源只开这一页）马上去取，
   不等那个数据源整轮搜完。选中的条目页一般不会变，连载中的番页上只是多出新的集，所以下一集不必再搜索、认部、逐页判断；
   别的线索等它的数据源查完（被暂停的用暂停前拿到的结果）再找一次，这一轮正常查完了还没有就不再重搜，交给后面的流程；
   数据源被暂停、出错或等不到时才按线索直接去取（`EpisodeContinuation.resolve`，在线源、BT 就是让那个源单独再查一次）。
   线索这一集找不到时（追番新一集还没更新进来）这样只多等线索那个源这一轮，不再多搜一遍。
   线索那个源等满 10 秒还在查时交给自动选源，但不就此放手：自动选源选定以前同时接着看（`PlaybackLineageSelection.followUntilSelected`，
   `SourceSelectionExtension` 里与自动选源一起跑），每有一个数据源查完就在候选里找线索上的这一集，哪个站交回的都算
   （BT 同一个字幕组同规格、同一个种子常被几个站收录，线索记的那个站慢时别的站先交回），有就选上；自动选源或手动先选定了、各源都查完了就停。
   线索那个源这一轮查完了没有这一集时也一样接着看别的站。缓存拿不准而缓存该先播时不看（同第 2 步跳过线索）。
4. 直接取回来的资源不在候选里，先和候选一起过一遍过滤规则（排除的字幕组、早于本集开播、条目名、别的季等），被排除就当这一集找不到。
5. 线索彻底失效（分享被取消、文件夹是同系列别的作品）时忘掉它；只是没有这一集（新的一集还没更新进来）时保留，下一集照样先顺着它找。
   线索失效时，自动选择记住的源（下文「记忆源」）正是线索所在的源就一并忘掉：那个版本已经没了，
   再等这个源从头搜完（固定分享的合集要重列十几个分享）多半也找不到，交给后面的流程照常选，选上的再记成记忆源。

何时换线索（`PlaybackLineageExtension`，资源真正播起来时判断）：播的是缓存（自动或手动选的）不换也不记 ——
缓存是提前下好的那一份，用户在看哪个版本另算，下一集没有缓存时照样顺着原来的找；用户手动选的资源换成它的线索（记不了线索的资源就清掉）；
还没有线索时记下播起来的资源的，自动选上的只在是偏好类型（`preferKind`；没设时都算）时记 —— 偏好 BT 时自动选上的在线源多半是 BT
这集还没资源才兜底选的，同「记忆源」的规则；自动选上的、不在线索上的（线索这一集暂时找不到而兜底选的）不换。
顺着线索播起来的只更新线索记下的位置（`EpisodeContinuation.updated`：在线源补上 / 换成这一集所在的条目页），不换线索。

一起看时还会顺着房间里别人正在播的线索找（`PlaybackLineageSelection.selectAlong`，见 together.md「片源共享」）：步骤与本机线索相同，
和本机的选源同时进行，谁先选上算谁的；那条线索失效时不忘掉本机记的线索与记住的源。

这部番本机没记线索时，选源那一步借一条来顺着找（`BorrowedLineages`，由订阅提供：当前用户档订阅着这部、订阅开着时，它此刻在用的那个版本
`SubscribedVersion.inUse`，不论下不下载）：步骤同 `selectAlong`，找不到照常选，失效时什么都不忘；只读，不记进线索表，版本换了借的跟着换。
它的数据源 10 秒还没查完时再等最多 20 秒（`PlaybackLineageSelection.awaitLineageSource`）：自动选源会先等本机记住的源查完，借来的那条没有这一层，
交出去就先选了别的（应用刚启动、网络慢时网盘的第一个响应就可能要二十来秒）。等的时候别的站先交回这一集也算；它说没有这一集、查完了还没有、
或你手动选了，马上不等了。等满了交给自动选源，自动选源选定以前同样接着看（第 3 步）。
网盘源查询时先列线索文件夹的那一步也认它（`CloudDriveRegistry(playbackLineages = …)` 本机的没有时用借来的）。不下载的订阅也查好了版本，
点开新一集就不用把数据源都搜一遍。借来的播起来以后照上面「还没有线索时记下」那条处理。本机有线索时不看借来的（手动换过源的照手动的）。
订阅没有可借的时，电视还会用手机叫它播这部番时带来的那条（`TvCastSource`，本机连浏览记忆与记忆源都没有才用，见 tv-remote.md「带上手机记住的来源」）；
这条是用户在手机上看的那个版本（`BorrowedLineages.chosenByUser`），播起来就记成本机的线索，不受 `preferKind` 限制。

### 别处交来的播放地址

`ExternalLinkMedia`（公共组件）把一个能直接播的地址（`ExternalLink`：地址、请求头、标题）做成一条临时资源：不来自本机任何数据源，
不进候选列表，由交来的一方直接选上，播它不需要本机有那个数据源、也不用解析。与拖入的本地文件（`DroppedFileMedia`）同类。
交来的一方给一个来源（`Origin`：标记 + 出错时怎么办）；现在的使用方是一起看（房间里别人正在播的地址，见 together.md「片源共享」）。

- 播放：`HttpStreamingMediaResolver` 取 `ExternalLinkMedia.headersOf` 带上请求头。
- 不记成偏好源与播放线索（`ObserveWebMediaSourcePreferenceExtension`、`PlaybackLineageExtension`）。
- 播放出错（`PlayerLoadErrorHandler` 先问 `ExternalLinkMedia.recoverFromError`）：`KEEP` 留着报错；`FALL_BACK` 换回它顶掉的那条资源，
  没顶掉谁的清掉选择、照常自动选源。出错的站点（主机名）记 30 分钟：想自动换上交来的地址的一方先问 `ExternalLinkMedia.failedHereRecently`，
  是就不试（同一个站点的下一个地址多半也播不了：本机的网络连不上它，或地址绑了交来那一方的 IP）。
- 界面上的数据源名按来源给（ui-mediaselect `externalLinkSourceName`，控制台 `RemotePlayerHandle.sourceName`）。
- 反过来，本机正在播的地址能不能交给别的设备由 `ExternalLinkMedia.shareableOf` 判断：只交网页类数据源解析出来的公网 http(s) 地址，
  不带 Cookie / Authorization；网盘、媒体服务器、BT、本机与局域网的都不交。
- 收别处交来的地址之前先问 `ExternalLinkMedia.accepts`（同一套：公网 http(s)、不带登录信息、大小在限度内）：不替别人去取本机、局域网里的东西。
- 「播放失败自动换源」关着时只做不换源的处理（原地重载、等网，见[播放失败与重试](playback-recovery.md)），交来的地址播不了也同别的资源一样留着报错。

同一个种子（同 infohash）几个站都收录时，自动选上的（线索、自动选源、出错换源）取最好拿种子信息的那条（`easiestTorrentOf`）：
带 .torrent 文件的 > 磁力带 tracker 的 > 只有 btih 的裸磁力；只换取种子的那一条，版本不变，手动选的不动。线索那一步原来是线索记的站优先，
只在同一个种子里让位给带 .torrent 的。选上的是裸磁力、还没播起来（在取种子信息）时，各站照常一起查，哪个站交回同一个种子带 .torrent
或带 tracker 的那条就当场换过去（`BareMagnetSwapExtension`），不管已经等了多久；都没有就一直等它，播放画面、选源面板的状态行与控制台写「只有磁力链接，正在从 BT 网络获取种子信息」（`PlaybackPreparingStage.FetchingTorrentInfoFromMagnet`；带 .torrent、带 tracker 的照旧写「正在获取种子信息」）。这样换的不改选源偏好、记住的源与线索
（自动选上的不记；BT 线索认字幕组、分辨率、字幕语言，不认站）。不去外部的种子缓存服务取种子信息。

播放出错换源时也先在线索上换（`PlaybackLineageSelection.switchOnError`，经 `PlayerLoadErrorHandler` 的 `switchOnLineage`）：
手上的候选里还有线索上别的资源（没拉黑的，例如同一个种子被另一个站搜到）就换它，不直接去取、不等数据源；没有才走下文的换源。

网盘的三种数据源查询时也先列线索里的文件夹（`CloudDriveService.lineageFolderOf` / `lineageShareOf`），里面有要的这一集就不再搜索：
追番时进播放页只列一个文件夹。

## Web 自动选择

切集时，播放线索与本地缓存检查之后、本节所有阶段之前，播放页先按[浏览记忆](media-selector-ui.md#浏览记忆)回放：
命中即已完成选择，执行循环见到已有选择就不提交；未命中才进入下面的流程。回放与自动选择在同一协程里串行。

播放自动选择和播放失败换源统一调用 `MediaAutoSelector.select`。
`MediaSelectorAutoSelectUseCase` 只负责读取配置、subject 偏好及启用上次使用的源；
`MediaAutoSelector` 在一个执行循环中管理源订阅、阶段、内部纯决策及最终选择。
配置、阶段与决策类型都归属该类，不再提供 `.autoSelect` 或单独的快速选择入口。
首次自动选择以本地缓存为最高优先级：已有可用缓存时立即选择，即使记忆的 Web 源也已完成。
尚无缓存结果时，先等待所有本地缓存查询结束；空结果、失败或禁用均可放行。
缓存检查期间不会选择 Web 或 BT，也不会开始 Web 的两段计时；用户手动选择仍可结束等待。
缓存之后是本机或局域网上的文件（资源的 `location` 是 `Local` / `Lan`：本地文件夹、局域网里的 WebDAV、Emby / Jellyfin，见 `localFileCandidate`）：
有就立即选，先于记忆源与在线源。本地文件夹与 WebDAV 不等它们查完（盘没接上、NAS 关着时查询要等超时）；
数据源本身在局域网上的媒体库（`MediaSource.location` 不是 `Online`：Emby、Jellyfin）与在线源同时查，要选在线资源时它还在查就先不选，
从这次选源开始最多等 5 秒（`LanSourceWait`）：媒体库查完（有没有这一集都一样）、查失败或等够了就照常选；
最近 10 分钟里查失败过的（服务器关着、连不上）不等，查成功一次就恢复。没有启用这样的源时不影响选源。
缓存全部未命中后，按番剧记忆的 Web 源优先，并阻塞其他网络源的自动选择。
记忆源是本番剧最近一次真正播起来的 Web 源（自动选中的也算）或用户手动选的 Web 源，
由 `ObserveWebMediaSourcePreferenceExtension` 维护；记忆源查询失败时被删除（断网时不删）。
偏好 BT 时只记手动选的：自动选中 Web 源多半是 BT 这集没有资源时的兜底，记下来会让之后越过 BT 直接选它。
开始自动选择时如果有数据源处于暂停状态（开播后暂停的，切到下一集或换源时会遇到，见下文），
记忆源给不出可选资源、进入下面的截止时间阶段时，自动选择把它们放开重新查询。
记忆源自己被暂停时不算查完：暂停前拿到的结果里没有可选的，就只放开它，仍在记忆源阶段等它的结果；
放开后又被暂停则不再等它，按给不出资源处理。
记忆源不存在或最终选不出资源后，开始两个截止时间：

| 阶段 | 允许选择 |
| --- | --- |
| 0 至第一截止时间（默认 5 秒） | 有效 tier 0 的精确匹配 |
| 第一截止时间至累计 15 秒 | 所有 tier 的精确匹配 |
| 累计 15 秒起 | 精确匹配优先；无精确匹配时允许模糊匹配 |

每个阶段都先按匹配等级、再按有效 tier 分组，只在最优组内应用偏好和既有排序。
精确匹配使用 `SubjectMatchKind.EXACT`，相似度阈值不再决定能否提前选择。资源的条目名与本条目某个名字相同才算精确，
`ExactSubjectNames` 多认几种写法：「/」并列的几种语言的名字分开比、繁体按简体比、去掉开头出自本条目别的名字的英文词，
以及同一季的不同写法（条目名「赛博朋克：边缘行者 2」对页名「赛博朋克：边缘行者 第二季」；页名末尾的数字多是集号，不当季号），
名字后面跟着本条目首播年份的（站点用年份分开旧版与重制版：「凉宫春日的忧郁2006」；年份对不上的是另一版，仍是模糊），
名字前面多出一个别的叫法、后面跟着首播年份的（「命运之夜 Fate/stay night 2006」，站点写的译名 Bangumi 上没有；名字至少 4 个字，与前面的叫法空开），
本条目两个名字连写的（「怪物 MONSTER」「替身Another」，前后不能再多出别的字），
以及与某个名字只差一个普通汉字的（换了、多了或少了一个：「欢迎来到实力至上主义教室」少「的」，「柱众会议」对「柱合会议」；
差的是数字、季号、前后上下、续作前缀与版本这类字的不算，那正是区分季、部、版的字；名字至少 6 个字）。比较时除空白、标点与大小写外，
几种横线、波浪线「〜」与装饰符号「△」「※」也不算，大写数字「壹贰叁肆」当作「一二三四」（「炎炎消防队 叁之章」对「三之章」），
「(The) Final Season」当作「最终季」（别名「… Final SEASON -浅梦之晓-」对页名「… 最终季 -浅梦之晓-」）；
全角问号「？」照旧算字（辉夜第一季与第二季的名字只差这个问号）。
选源面板上不精确的资源提示「条目名不完全一致」。
源列表顺序不能覆盖 tier。所有候选仍需通过既有过滤，来自查完的 Web 源，或还在查的源已经交出的精确匹配（模糊匹配要等源查完；拆分季只用查完的），后者同样按上面的阶段与 tier、以及要 WebView 嗅探的资源排后的规则判断。

解析时要 WebView 嗅探的源排在直连的后面（`WebViewSources`）：一定要嗅探的，以及画像说最近大多要嗅探的。先直连、取不到才嗅探而画像没记过的照普通源排。
「立即」阶段里还有直连的网页源在查时先不选它们，原本会立即选的（T0，或还在查的直连源都没有更高 tier 的）最多等两秒（`Web.webViewGrace`）；
过了「立即」阶段或等够了就不再等，有能直接取到地址的资源时它们当作最低层级（仍是精确的排在模糊的前面，只胜过近几天一次都没播起来的源；要嗅探的源自己一次都没播起来的，仍排在别的嗅探源后面），没有时按原层级选。
近几天一次都没播起来的源（降到最低一级，`SourceProfiles.demoteFailing`）不等；
解析真走到嗅探那一步时（`WebViewDeferral`，判断在 `WebViewDeferralExtension`），手上有条目名精确匹配、不用嗅探、本会话没选过的资源就改选它，
每个资源只改选一次，这次记进画像（`SourceProfiles.recordWebViewDeferred`），之后选源它就兜底。
换源时被换下的资源都会拉黑，这样改选掉的除外（`WebViewDeferral.takeSwitchingAway`）：它没坏只是慢，留着兜底，换上的直连资源也播不了时还能回到它，那时直接嗅探。

截止时间只为尚未结束的源而等：Web 源全部结束后不会再出现新候选，等下去也不会改变结果，
因此立即做出计时器到达最后可达阶段时的同一选择。
设为无限等待的阶段永远不会到达，此时仍不选择更高 tier 或模糊匹配。
查询失败、需要验证码、被禁用都算结束；被限流的源到点会自动重试一次并可能返回结果，所以不算结束，截止时间照常生效。
自动启用的上次使用源在自动选择开始前启用，避免它在禁用状态下被当作已结束。

首次选择在 Web 全部结束且无 Web 候选时，按原有完成条件和偏好尝试已就绪的 BT 资源；
没有启用的 Web 源（包括全部禁用）时，等待所有剩余源完成后再选择。
有 Web 候选时，BT 不能绕过两段截止时间提前抢选；没有可选资源时结束。
15 秒是允许降级的时间，不是查询总超时：仍有源查询且没有候选时继续监听。
关闭快速选择时，等待 Web 源全部完成后选择精确结果；没有精确结果时，同样只在有源被限流时才等到第二截止时间再选模糊匹配。
播放失败换源仍只尝试 Web，报错后马上开始选（不停下来给人看报错，界面显示下一条的解析与加载）：
手上还有其他 Web 候选时精确匹配不等（第一截止时间为 0，不论 tier），模糊匹配等 1 秒，到了还没有能选的而还有 Web 源没查完时接着等，
有能选的就选，全部查完仍没有才返回：手上的候选可能来自被暂停的源，放开重查时它之前交出的结果就清空了；
已经没有候选、但还有 Web 源没查完（包括被暂停、此时放开重查的）时，按默认的两个截止时间等待它们的结果。
两种情况都保留黑名单且不覆盖等待期间的手动选择。

### 播放失败后怎么办

换不换源只由 `decidePlaybackFailure` 决定（加载被取消、断网、地址被拒、连接中途断了、解码器被抢都不换源），数据源与播放器在报错之前怎么就地接上，见[播放失败与重试](playback-recovery.md)。

### 开始播放后暂停搜索

视频真正开始播放（播放器时钟在走）之前，所有数据源与原来一样同时查询。开始播放后按设置「完整搜索」（`MediaSelectorSettings.fullSearchMode`，
`FullSearchMode`）的三档暂停与放开：

- **始终**：一直查完，不暂停（下表都不适用）。
- **打开选源面板时**：下表。
- **只手动**：同下表，只是打开选源面板不放开、面板开着也照常暂停，只有按「完整搜索」才继续；选源面板顶上的状态写「已暂停 · 已查 m/n」，
  「完整搜索」右端写「已暂停」。

没选过的（字段为 null）按设备定：系统标成低内存的设备（`ActivityManager.isLowRamDevice`，经 Koin 的 `LowRamDevice`）是只手动，其余是打开选源面板时。
电视上播放时，播放哨兵判出画面卡顿、且卡的那几秒一半以上还在搜索并且 CPU / 选源器 / 内存 / GC 吃紧时（`PerfPlaybackAnalysis.searchBlamed`），
没选过的自动改成只手动并当场暂停还在查的（`EpisodeViewModel.onSearchCausedStutter`），提示一句；用户自己选过档的不改。

「开始播放」只认播放状态从没在播变成在播的那一刻：换了查询会话（如重新搜索）时视频已经在播，不算开始播放。

例外是设置 - 存储的「有缓存时直接播，不搜索数据源」（`MediaCacheSettings.playCacheWithoutSearching`，默认关）：
`PlayCacheWithoutSearchingExtension` 在每个查询会话一建好就暂停本地缓存以外的数据源（数据源被订阅才开始查，暂停在前就一次都不查），
这一集没有下载完的缓存（`MediaCacheState.COMPLETED`；BT 缓存边下边播也算能播，所以看状态）时当场放开。有缓存时一直暂停到
选中的不是缓存（缓存播不了被换掉、手动换源）、缓存播放出错（解析失败或播放器报错），或 10 秒内没选中任何资源；
打开选源面板照下表放开，面板开着时不暂停（只手动时不放开）。

| 时机 | 行为 |
| --- | --- |
| 自动选定资源（`DevSwitches.pauseSearchOnSelect`，默认开），选源面板关着、没开「完整搜索」 | 同下一行：不等视频播起来就暂停，拿播放地址、播放器缓冲那几秒不和搜索抢；选中的播不起来时换源照常，手上没有别的资源时自动选源放开被暂停的源重新查 |
| 开始播放，选源面板关着、没开「完整搜索」 | `PauseMediaFetchWhilePlayingExtension` 暂停仍在查询的数据源（本地缓存与「我添加的分享」除外：都很轻，后者常是刚加上分享、正要查），已拿到的结果保留 |
| 打开选源面板 | 放开被暂停的数据源；面板开着期间不再暂停（换源后新资源开播、缓冲恢复都不暂停） |
| 关闭选源面板 | 开了「完整搜索」或没在播放：照常查；正在播放：暂停还没开始查的数据源，面板放开后正在查的让它查完（打断了下次放开又要从头多发一遍） |
| 这一集打开过选源面板之后再开始播放（如缓冲恢复） | 同关闭面板：只暂停还没开始查的；切到别的集（新的查询会话）重新按「开始播放」那一行 |
| 打开「完整搜索」（面板顶部的开关、手机控制中心的按钮） | 放开被暂停的数据源，本播放页之后一直查完，不再暂停 |
| 用户主动重新搜索（选源面板的刷新、手机控制中心的「重新搜索（含新数据源）」） | 同打开「完整搜索」：新一轮一直查完 |
| 用户暂停播放、缓冲 | 不放开（否则每次都从头重查），再播起来时照常判断 |
| 播放失败换源、切到下一集 | 见上文：手上的结果不够用时放开 |
| 正在播的资源被数据源确认接不上了，网通着 | 不等缓冲放完报错，缓冲只剩约 20 秒时换源，放不放开同上一行；旧的接着放已缓冲的，新的在后台装好再换下来（见[播放失败与重试](playback-recovery.md)「确认接不上时换源」） |

「放开」是从头重新查询，不接着暂停前的进度。选源面板不逐个标出被暂停的数据源（只在顶上的状态里写已暂停）；
面板里没拿到结果、被暂停的 Web 源与查询成功但 0 条的一样不显示。手机控制中心没有“打开面板”的时机，
有数据源被暂停时在「重新搜索」旁边显示「完整搜索」。

`MediaAutoSelectSnapshot` 从源状态及对应结果直接计算过滤与偏好候选，
不读取 UI 候选流的旧回放。源完成时读取 fetcher 已发布的最终结果，再生成决策快照。
执行循环处理快照和定时器事件，只有它提交选择；提交使用 compare-and-set，且不保存自动选择偏好。

[MediaSelectorFilterSortAlgorithm]: ../../../../app/shared/app-data/src/commonMain/kotlin/domain/media/selector/filter/MediaSelectorFilterSortAlgorithm.kt

[MaybeExcludedMedia]: ../../../../app/shared/app-data/src/commonMain/kotlin/domain/media/selector/MaybeExcludedMedia.kt

## BT 与等待完成的选择

未启用 WEB 阶段时，同一个 `MediaAutoSelector` 执行按完成条件选择：

- 先选本地缓存，未命中时等待缓存查询完成；然后才考虑已完成的记忆 WEB 源及 BT。
- 等偏好类型的启用源全部完成后，按原有偏好规则选择；没有匹配候选时结束。
- 选上的是 BT 时换成候选里同一个种子最好拿种子信息的那条（带 .torrent > 磁力带 tracker > 裸磁力，`easiestTorrentOf`，拉黑的不算）。
- 偏好类型没有启用的源，或没有类型偏好时，等待所有源完成。
- 等待 BT 完成不受记忆 WEB 源阻塞，也不使用 WEB 的两段超时。

下载缓存请求只需 `session.awaitCompletion()` 后调用 `mediaSelector.trySelectDefault()`，
不进入播放自动选择的计时流程。

## 选源服务

`SourceSelectionService`（`domain/media/selection/`）不联网，也不开查询会话。它拿到一批结果、这一集
（`SubjectEpisodeInfoBundle`）和一套偏好（`SelectionPreferences`），给出四样：

- `versions`：这一集按播放线索分的版本（`Version`）。每个版本标偏好内 / 偏好外 / 已排除（`VersionStanding`），
  带名字、类别、每集大小、出到第几集、搜到几次。整个版本都被排除时，原因写这一集里最接近能用的那条
  （先后见 `Versions.kt` 里的表：看不出几集的分卷在最前）。同一个 BT 发布在几个站上的合成一个（按种子 `torrentHashOf`，
  认不出种子的按规范化后的标题），在线源、网盘不合。
  - 版本名（`versionNameOf`）：BT 是「字幕组 分辨率 字幕语言」（「LoliHouse 1080P 简中繁中」），在线是「数据源 · 线路」。
  - 网盘的写法同 BT（`DriveVersionNames.kt`）。发布名依次认：资源标题里开头方括号的发布名；文件名末尾「-」后面的发布组
    （「…AAC.SRTx2-NoxiaAI.mkv」，「WEB-DL」的「-DL」、编码位深、两边隔着空格的「 - 」不算）；平台加片源（「NF WEB-DL」）。
    都认不出时用所在文件夹的名字，分享没有文件夹时用它在站点上的剧名，再没有就不写。
  - 后面接分辨率（2160P 写「4K」）与字幕语言。字幕语言里没有简中、繁中的不写：网盘标题里只认出日语、英语的，
    多半是写配音的「日语」或番名里的字。发布名与分辨率都没有时数据源名打头。网盘的名字里不写是哪家网盘。
  - 网盘资源（只对网盘资源）认字幕语言前先去掉说音轨的标记（`clouddrive/AudioLanguageMarkers.kt`）：「英日双语」「国粤双语」、
    单独的「双语」「国语」「粤语」、「双音轨」「多音轨」、「DUAL」「Dual Audio」；原标题照原文存。带简、繁、中的「简日双语」「中日双语」、
    后面接着「字」的「英日双语字幕」「粤语字幕」、前面挨着汉字的「代理商粤语」照旧是字幕。BT 标题照默认的标题解析，写双语的多半是字幕。
- `preferred`：只按偏好挑一个版本（`MediaSelectionDecider.findPreferred`），没有偏好内的就是 null；
  可以排除几个版本、几条资源。
- `best`：按偏好挑一条，挑不出就兜底（`findByPreference`），同播放的自动选源查完以后那一步。
- 是不是这部这一季（`SeasonMatch`，`SelectionScope.kt`）每条资源只判一次：不是这部、续作、系列别的季的，和比这部开播早很久就发的同名旧资源都不算；
  版本列表、一路出到第几集与覆盖几集、各集发布时刻、还没发这一集的那一路（旧资源不算这一路已经有了这一集）、完结整部选的正片核对（`checkedWhole`）、
  保存「更换资源」时的核对（`coversEpisode`）都照它。单集的版本列表与保存核对同一个条件：看不出几集的分卷与只写「[特典]」的都不列、不算覆盖。
- `pickBest` / `pickOnLineage` / `pickOnPinned`：同 `best` / `onLineage` / `onPinned`，选源器的上下文没准备好时返回 `LineagePick.NotReady`，
  跟「挑不出」（`LineagePick.Done(null)`）分开；原来那三个两种都是 null。
- `onLineage` / `onPinned`：结果里一条线索上的这一集；后者给订阅顺着用的那一路取集用（指定的、自动挑定的都是，J1.3 / J1.4），偏好里的排除（排除的字幕组、标题须包含或排除、没字幕）不看，
  作品、季、集照选源器核对（同前者）。线索记着的那一条资源本身（`EpisodeContinuation.isOrigin`：BT 整季包挑中的那个种子）在就取它，
  不在时记线索的那个站优先（同组同规格的 v1、v2 两个整季包都在线索上）。

每次调用都用 `SelectorContexts` 的上下文、这批结果和这套偏好建一个 `DefaultMediaSelector`，取一份自动选源快照，
再在快照上分组或挑。过滤、排序、偏好合并都照播放的选源器，不另写一套；只有选源设置里的「隐藏完结作品的单集」不用（它只管播放，订阅设计 J0），建选源器前关掉（`snapshotOf`）。一部作品的整批结果过滤一遍要几秒（Shield 上标题规则的正则占大头），
所以 suspend 的几个入口整体切到 `computeContext`（默认 `Dispatchers.Default`）上算，界面在主线程上调也不卡；
正式的那一份（`sourceSelectionServiceOf`）限在 `Dispatchers.Default` 的 2 个线程上（`SELECTION_THREADS`），订阅的后台挑版本、版本列表、预览一起算，
余下的线程留给应用里别的事；结果至多 50 条的（`LIGHT_RESULTS`：本机那几份、保存「更换资源」时的核对）在 `lightContext`（不限的 `Dispatchers.Default`）上算，
不排在大分组后面。两样都要的（订阅确认弹窗的预览、协调器选版本）用 `versionsAndPreferred`，快照、上一集的那份只建一次。

逐条资源的筛选结论也记着（`FilterMemos`：按部、集、哪一遍各一张 `MediaFilterMemo`，至多 24 张），一部的结果分几批交来时只筛新来的；线索的键同一路只序列化一次。

分好的版本记在内存里（`VersionGroupingCache.kt`；`versions`、`preferred`、`versionsAndPreferred` 用的都是这一份），订阅的后台挑版本（协调器）、
版本列表、预览共用：

- 认法（`GroupingKey`）：同一部同一集、同一个范围（`SelectionScope`）、同一套偏好、同一份上一集、同一批结果（按 mediaId 认，本地缓存不算）。
  条目、各集只看选源用到的，评分、收藏数、标签、简介、图、吐槽数、自己的收藏与进度、拉取时刻这些拉一次就变的不算。
- 谁先分了另一边直接拿；正在分的同一份，后来的等它分完，不另分一遍（分的那个被取消了，等的接着自己分）。分不出（上下文没准备好）的不记。
- 分到一半被取消的（界面换了一页、偏好又变了）在下一步停下：建快照、认季、按线索分组的每一路之间都看一次。
- 记着的各份加起来至多 12000 条结果、32 份，超了先清最久没用的；只在内存里，重启后从头分。
- 选源上下文里的（数据源的启用、等级）不在认法里：改了以后查回来的结果变了，就是另一份。
- 每真分一次照 `onGrouped` 打一行日志（`GroupingEvent`：哪部哪集、范围、几条结果、几个版本、几毫秒、调用方给的为什么分，如
  「version list: results changed」）；记着的直接拿时打一行 debug。

- 选源器的上下文：`SelectorContexts` 与播放会话（`CreateMediaFetchSelectBundleFlowUseCase`）共用一份，两边认部、认集一样。
- 偏好：两套都是参数。播放的那套用 `SelectionPreferences.playbackOf`，即这部作品记的偏好叠在默认偏好上；
  别的（订阅已完结的那一套）由调用方给，`subject` 为空。
- 调用顺序：先顺着版本找还是先挑，由调用方的规则决定，服务不带开关。
- 播放：播放的选源顺序（缓存 → 线索 → 浏览记忆 → 自动选源）照旧在 `SourceSelectionExtension` 里，不经选源服务。

控制台调试接口 `GET api/debug/selection/versions[?prefs=default]`（debug 包）用播放器当前这一集的结果跑一遍，
对照选源面板看。
