# 电视原生海报墙页面

探索页、追番页、搜索页结果与新番时间表 (海报墙版式) 的卡片墙与 hero 是原生 View (leanback / RecyclerView), 装在 Compose 页面里。
本文讲这套视图的分层、各类对外给了什么、hero 态与焦点的规则, 以及新加一个行式海报墙页面要做的事。

> [!NOTE]
> 本文档由 AI 生成（类名、接口与行为已对照代码核对）。代码演进后可能过时，发现不一致请以源码为准并更新本文。

路径约定: `nativeview/` = `app/shared/ui-tv/src/commonMain/kotlin/ui/foundation/tv/nativeview/` (包 `me.him188.ani.app.ui.foundation.tv.nativeview`);
页面文件从 `app/shared/ui-tv/src/commonMain/kotlin/` 往下写。ui-tv 只有 android 一个 target, 原生视图直接写在 commonMain 里。

## 总览

### 几种页面视图

| 视图 | 是什么 | 用在 |
|---|---|---|
| `TvNativeRowWallView` | 行式海报墙: 组标题 + 横滑行, 自带卡片的 hero (背景图、hero 文字、时间线) | 独立用法 (没有顶部区域) 只有设备测试这样建; 探索页基于它 |
| `TvNativeExploreView` | `TvNativeRowWallView` 的子类, 列表顶上多一块热门轮播 | 探索页 |
| `TvNativeGridPageView` | 网格页: 背景图、hero 文字、按 key 换着显示的几份网格 (`TvNativeGridView`) | 追番页各分类、搜索页结果、新番时间表 (没有 hero 态)、订阅页各格 (hero 态挂信息、按钮与列表, 见[扩展](#扩展-页面自己的一块原生视图)) |

### 分工

页面 Composable 是「大脑」, 原生视图是画面与焦点引擎:

- 页面管: 数据与分页、hero 内容 (媒体流水线、换挡、文字)、焦点簿记 (行键 + 下标)、程序化落点请求、返回键分层、导航、长按菜单、跨重建保存的状态。
- 原生视图管: 画面、焦点移动、滚动停位、hero 态时间线与逐帧联动 (聚焦行停到 hero 线、上面几行淡没)、点开对焦。
- 接口: 页面调视图的 set / focus 方法; 视图经监听接口把焦点、点击、hero 态、整屏黑度报上来。返回键不进原生视图, 由页面的 `BackHandler` 调视图的方法。

### 层次 (从下到上)

行式墙 (独立 / 探索页): 卡片墙底色 `heroFloor` (视图背景) → 整屏模糊背景 `TvNativeWallBackdropView` (开了 `heroBlur` 才建) → 背景图 `TvNativeBackdropView` (贴右上角)
→ hero 文字块 `HeroBox` (`TvNativeHeroTextView` + 探索页的两颗按钮) → 列表 `TvNativeExploreList` → 探索页的轮播圆点 / 钉死锚点版式的固定聚焦框。
列表压在 hero 上面: 离场的行淡出时从 hero 上滑过。

网格页: 整屏背景 → 背景图 → hero 文字 → `gridBox` (各份网格) → 扩展。追番页、订阅页的标签行与新番时间表的日期行是原生玻璃标签栏 (`TvNativeTabBarExtension`, 挂成网格页的扩展, 见下), 签与网格的焦点都在原生里走; 搜索栏还在 Compose 里, 画在原生视图上面。日期行是每天一枚胶囊 (`TvNativeGlassTabStyle.pills`), 比屏幕宽时横向滚、焦点 / 选中的那天滚到居中 (`setAnchor` 给宽度; 电视上整行往左出血到屏幕边, 平板上从「返回」右边起并裁在那里), 随网格内容滚出屏的位移由页面推 (`setOffsetY`)。

## 电视页面怎么替换共用页面

共用模块 (ui-subject、ui-exploration、ui-settings、ui-download 等) 里的页面同时给手机与电视用。电视版是整页换掉, 不在共用页面里写分支:

- 共用页面所在模块定义一个插槽: `fun interface XxxPageVariant { @Composable fun Page(...) }` + `val LocalXxxPageVariant = staticCompositionLocalOf<XxxPageVariant?> { null }`
  (例: `app/shared/ui-subject/src/commonMain/kotlin/ui/subject/collection/CollectionPageVariant.kt`)。
- 共用页面开头一个钩子: 插槽有值就调它并 `return` (例: `CollectionPage` 里 `LocalCollectionPageVariant.current`)。
- 电视包在 `app/android/src/izukoTv/kotlin/tv/TvPageVariants.kt` 的 `InstallTvPageVariants` 里 `provides` 电视版。只在电视形态装 (`MaybeInstallTvPageVariants`), 手机零影响。
- 海报墙三页 (探索、追番、搜索) 与新番时间表的电视版外面包两层: `ProvideTvScrollActivity` (这一页「有卡片在滚」的信号) 与 `TvPosterWallTheme` (海报墙的灰阶配色)。
- 主壳也是这样换的: `LocalMainScreenShellVariant` → `TvMainScreenLayout` (侧边栏、整屏底色、内容区焦点改道); 各标签页的内容仍由共用的 `MainScreen` 按 `MainScreenPage` 组合, 再走各自的插槽。
- 电视版页面要回到共用实现 (比如作为电视页里的一块) 时, 在那一块外面把插槽重新 `provides null`, 否则会递归进电视版自己。
- 已有的插槽: 主壳、探索、新番时间表、搜索、追番、订阅、详情页、播放页、设置页、引导、缓存页的选源 (`LocalTvDownloadMediaPickerVariant`) 等, 以 `TvPageVariants.kt` 为准。
- 订阅页 (`MainScreenPage.Subscriptions`, 只有电视形态列出来: `visibleEntries` 不含它, 侧边栏自己排在追番后面) 的插槽挂在调用处: `MainScreen` 组合
  `SubscriptionsPageSlot` (`app/shared/ui-download/src/commonMain/kotlin/ui/download/SubscriptionsPageSlot.kt`), 电视版给 `TvSubscriptionsPage`, 别的形态没给就什么都不画。
  下载页 (`MainScreenPage.CacheManagement`) 是共用页原样, 它自己的电视适配写在 ui-download 里 (`TvDownloadPanes.kt` 等)。

## 核心类

### `TvNativeRowWallView`

`nativeview/TvNativeRowWallView.kt`。`open class`, 继承 `FrameLayout`, 实现 `TvNativeAmbientAnimations` 与 `TvNativeWallOpenable`。

构造:

- `TvNativeRowWallView(context, sketch, scope, style, metrics, heroTextStyle, headerStyle)`: 自己建 hero 舞台。

页面在 `update` 里设的选项:

| 属性 | 含义 |
|---|---|
| `rowListener` | 事件 (见下表); 探索页经 `TvNativeExploreView.listener` 赋值 |
| `transitions` / `animatedScroll` | 视觉效果档的过渡与动画滚动; 流畅档关掉滚动动画, hero 时间线照走 |
| `heroEnabled` | 有没有 hero 态。false = 卡片墙上按确定直接 `onCardClick`; 停在 hero 态时设 false 当场回卡片墙 |
| `heroBlur` | hero 态在整页底下铺模糊背景, 按确定先对焦再进详情页 |
| `openFocusesWall` | hero 态按确定时走不走对焦 (钉死锚点 + 「直接播放」时为 false) |
| `fixedAnchor` / `anchorRingStyle` | 钉死锚点版式 (探索页「固定焦点」) 与固定聚焦框的样子; `fixedAnchor` 在有行之前设, 之后不改 |
| `headerIdleAlpha` | 焦点不在那一组时组标题的不透明度 |
| `hideRowsBelowInHero` | hero 态里聚焦行下面的项也跟着淡没 (下面要让给扩展时开; 网格那边对应的是 `heroPosterTopPx`) |
| `touchInput` | 触屏设备 (平板装 TV 包) 才为 true: hero 态里点空白退回卡片墙; 墙不动的 hero 态里点海报、可点视图以外的地方交给页面 (`onHeroDismissTap`), 左右滑先 `flipHero` |
| `dark` / `fadeColor` / `wallColor` / `treatmentFor` | 深色主题 (决定压不压黑)、背景图遮罩色、卡片墙底色 (开了 `heroBlur` 才用)、背景图遮罩 (参数 `mode` 0 = 轮播、1 = 聚焦卡, 基类恒按 1 取) |
| `composeRoot` / `backdropNavigating` | Compose 根视图 (放大转场的框按它的坐标登记); 此刻在不在导航 (滚动 / 方向键按住, 剧照升档等它为 false) |

数据与恢复:

- `update(style, metrics, heroTextStyle)`。
- `setItems(items)`: 换列表项。持焦那一行整个没了: 交给顶上来的下一行同一列, 下面没有就上一行, 一行不剩调 `onAllRowsGone`。持焦那一格换了作品: 补报一次 `onCardFocused`。行结构变了: 聚焦行当场对回停位。
- `setCardSource(TvNativeHeroSource)`: 聚焦卡这一路的 hero 内容。
- `restore(scrollPx, rowLeftIndex, rowFocusedIndex, focusedRowKey, focusedCardIndex, heroActive = false, holdLook = true)`: 进页恢复。列表停位等有数据再定;
  `heroActive` 直接到位不走过渡; `holdLook` = 要回的那张从排出来的第一帧起画成聚焦态。
- `restartRows(rows: (String) -> Boolean)`: 这些行换了新的一批, 回到第一张并淡入。先 `setItems` 再调。
- 读: `scrolledPx`、`rowLeftIndex`、`rowFocusedIndexMap`、`heroActive`、`focusedRowKey`、`focusedCardIndex`、`cardAreaHasFocus`、`pendingFocus` / `focusPending`。

焦点与 hero 命令:

- `focusCard(rowKey, index, far = false)`: 送焦到某行第几张 (-1 = 这一行上次停的那张)。`far` = 远跳, 见[远跳](#远跳)。
- `landFarJump()`: 远跳还在滚时当场落地并送焦。`settleFarJump()`: 当场落地、照落地记下行首与那张, 不送焦 (探索页的返回分层紧接着发下一层)。
- `firstRowKey()`: 第一行的行键 (返回键回首卡用)。
- `setHeroActive(active)`: 进出 hero 态。
- `cancelWallOpen()` / `endWallOpen()` / `restoreWallOpen()`: 点开对焦的取消、倒放、重建后恢复, 由 `TvNativeWallOpenEffects` 调。

`TvNativeRowWallListener` (页面实现):

| 回调 | 时机与含义 |
|---|---|
| `onCardFocused(rowKey, index, column)` | 卡真拿到焦点; `column` = 行按需挪之后它在屏上第几列 |
| `onCardClick(rowKey, index)` | hero 态里按确定 (对焦的话在到位之后); 没有 hero 态时卡片墙上按确定。卡片墙上按确定进 hero 态不回调 |
| `onCardLongPress(rowKey, index, anchor)` | 长按确定; `anchor` = 封面在窗口里的框 (菜单锚点) |
| `onBindCard(rowKey, index)` | 卡被绑定 (分页的访问提示) |
| `onExitLeft()` / `onExitRight()` | 行首按左 / 行尾按右; `onExitRight` 默认空 (吞掉) |
| `onTopRowUp(): Boolean` | 首行按上、卡片行全没了 (基类); 返回 false = 吞掉 |
| `onHeroVerticalKey(down): Boolean` | hero 态里卡片上按上 / 下 (扩展先问, 见[扩展](#扩展-页面自己的一块原生视图)); 返回 true = 页面接走, 默认 false 照常换行 |
| `onHeroActiveChanged(active)` / `onToneChanged(tone, splitY)` | 进出 hero 态; 整屏黑度与顶部区域分界线变了 |
| `onCardAreaFocusChanged(hasFocus)` | 焦点进出卡片区 |
| `onScrollingChanged(scrolling)` | 列表在不在挪 (判据同 `TvScrollActivity`) |
| `onWallOpeningChanged(opening)` / `onWallOpened()` | 点开对焦途中 (这期间返回键取消点开); 对焦到位, 紧接着是 `onCardClick`。都默认空 |

循环行 (`TvNativeExploreItem.Row.loopPeriod > 0`): 报给页面的下标折回条目下标; 页面送来的下标换成这一行停的那一圈里的位置。

子类钩子 (`protected open`), 给列表顶上的「顶部区域」用, 探索页覆盖的都在这里:

| 钩子 | 用途 |
|---|---|
| `applyFrame()` | 按 hero 进度与滚动量摆背景图、文字、各层透明度; 每帧调, 只动 RenderNode 属性 |
| `applySources(reset)` / `onShowsCardChanged(card)` | 换背景图与文字; 顶部区域与聚焦卡两路内容的交接 |
| `showsCardSummaryOverridden()` / `splitY()` | 简介宽度由子类管; 顶部区域的分界线 (报给页面画底色, 基类 0) |
| `onFirstRowUp()` / `onAllRowsGone()` / `focusEntry()` | 首行按上、卡片行全没了、从外面进来又没有上次那张时焦点去哪 |
| `handleTopAreaKey(focused, code)` | 焦点在顶部区域时的方向键 |
| `onFocusCardRequested()` / `resolveTopAreaPending()` | 作废 / 送出顶部区域挂着的落点 |
| `redirectStrayFocus` | 不是按挂着的落点来的焦点照落点重送; 基类 true, 探索页 false |
| `settleTouchAtTop(nearTop)` / `onTouchInputChanged(enabled)` | 触屏拖完停在离顶近处时交给顶部区域; 触屏处理跟着 `touchInput` 装卸 |
| `onWallOpenedAt(rowKey, index)` | 对焦到位后的动作 (探索页另有轮播「立即观看」的点开) |
| `measureTopArea()` / `layoutTopArea()` | 量、排顶部区域自己的子视图 |

子类还能用 `protected` 的 `heroBox.extra` (文字下面的附加块)、`list`、`backdrop`、`timeline`、`cardHero`、`focusCardAtColumn`、`cancelPending`、`setCardAreaFocus`、`markShowsCard`、`cardShownNow`、
`applyItemFades`、`applyHeaderEmphasis`。`applyItemFades` 不可覆盖。

### `TvNativeExploreList` 与列表项

`nativeview/TvNativeExploreList.kt`。

`TvNativeExploreItem` (sealed, 按 `key` 认):

- `Spacer(key)`: 透明空白, 高 `spacerPx`。探索页垫在轮播下面; 没有顶部区域的页不放。
- `Header(key, title)`: 组标题, 高 `headerPx`。
- `Row(key, cards: List<TvNativeCard?>, loopPeriod = 0)`: 一条横滑行, 高 `rowPx`。`null` 是还没到的占位 (可聚焦, 按确定不做什么)。卡的稳定 id 按下标。

各项定高, 停位按高度直接算 (纯函数, 单测 `TvNativeExploreListTest`), 只由聚焦行决定, 不看列表现在停在哪:

- `centeredScroll(items, index)`: 卡片墙上聚焦行停在视口垂直正中, 两头贴边 (不小于 0, 末行番名底边离视口底 `endMarginPx`)。
- `heroScroll(items, index)`: hero 态里聚焦行的组标题位置落在 hero 线 `heroHeaderTopPx` 上。
- `heroShortfall(items, index)`: 开头几行滚不到 hero 线差的那截, 由列表整片 `translationY` 补。探索页有轮播占位, 恒 0。
- `tvNativeCarouselShift(...)`: 探索页轮播背景图随列表上移的量。

列表本身 (RecyclerView, 纵向 LinearLayoutManager):

- 焦点换行时框架不自动滚 (`requestChildRectangleOnScreen` 恒 false), 由行式墙按停位调 `scrollToStop(target, pace, animated)` / `jumpTo(target)`。
  spring 与 Compose 页面同一组 (`TvScrollSpring.Step` / `Far`, 曲线见 `TvNativeScroll.kt`)。
- 视口上下各多排一屏, 连按时目标行已经排好。各行共用一个卡片回收池。
- `submit`: 行键变了整体刷新; 行键没变按位置原地重绑。同一行末尾接上新卡 (新的张数不少于旧的减 `TV_NATIVE_CARDS_TAIL_SLACK`) 只重绑换了的几张, 否则整行重绑并把行首与选中的那张放回原处。
- `heldFocus` (没焦点也画成聚焦态的那张)、`focusEffectSuppressed` (远跳途中压住聚焦效果)、`setEmphasizedHeader` (焦点所在那一组标题全亮): 屏上的行当场改, 之后排出来的绑定时补。
- `rowLeftIndex`: 各行记住的行首, 回收重绑时恢复。

### `TvNativeExploreMetrics`

data class, 在 `TvNativeRowWallView.kt`, 单位 px。视图从屏幕左缘铺起: 横坐标按让开侧边栏之后的内容区算, 纵坐标 = 页面坐标。

| 字段 | 含义 |
|---|---|
| `pageWidthPx` / `pageHeightPx` | 内容区宽 (不含侧边栏) / 页面高 |
| `bleedLeftPx` | 侧边栏底下那一截 (`TvNavigationRailDefaults.CollapsedWidth`) |
| `columns` | 屏上完整放得下几张 (上下键按屏上列号对) |
| `listTopPx` / `listTopBleedPx` / `listBottomBleedPx` | 卡片区顶线; 列表往上 / 往下多出的一截 |
| `spacerPx` / `headerPx` / `rowPx` / `rowGapPx` | 各项高度; 行高含下面的行距 |
| `viewportPx` / `endMarginPx` | 顶线到屏幕底; 末行番名底边离视口底 |
| `heroHeaderTopPx` | hero 线: hero 态聚焦行的组标题停在哪 (列表内容坐标) |
| `rowStartPx` / `endPadPx` | 行首停靠线 (离屏幕左缘) / 行尾留白 |
| `fadeDistancePx` | hero 态越过 hero 线的项在这段距离内淡没 |
| `backdropWidthPx` / `backdropHeightPx` / `cardBackdropScale` | 背景图尺寸; 聚焦卡 hero 相对它的缩放 |
| `heroStartPx` / `heroTopPx` / `heroEndPadPx` / `heroBlockPx` / `heroBlockExpandedPx` / `titleWidthPx` / `cardSummaryWidthPx` | hero 文字块的位置与高 (有附加块时用 Expanded)、标题宽、聚焦卡 hero 的简介宽 |
| `carousel*` / `overhangPx` / `buttons*` / `dot*` | 只有探索页的轮播用 |

### `TvNativeExploreView`

`nativeview/TvNativeExploreView.kt`。行式墙 + 热门轮播: 两颗 hero 按钮 (立即观看 / 新番时间表)、圆点、轮播内容。轮播与聚焦卡共用同一张背景图与同一块文字,
进 hero 态时换成聚焦卡的, 背景图在两套尺寸之间缩放。

- `listener: TvNativeExploreListener` (继承 `TvNativeRowWallListener`, 赋值时同步 `rowListener`), 多三个回调: `onHeroButtonFocused(button)`、`onHeroButtonClick(button)`、
  `onSwitchCarousel(delta): Boolean` (false = 没翻, 第一项按左时交给侧边栏)。
- `update(style, metrics, heroTextStyle, buttonStyle)`、`setButtons(...)`、`setCarousel(count, selected, color)`、`setSources(carousel, card)`、`focusHeroButton(button)` (没布局时记下, 布局后送)、
  `lastHeroButton`、`splitGate` (换页交接时乘在轮播背景图上)。
- 焦点: 首行按上回「新番时间表」; 「新番时间表」按下进首行屏上第一列; 按钮上左右翻轮播; 卡片行全没了回上次那颗按钮; 从外面进来回上次那张卡, 没有就回上次那颗按钮。
  焦点落到按钮上时退出 hero 态, 列表按 `Far` 滚回顶。
- 覆盖了整个 `onRequestFocusInDescendants`, 不走基类的挂起落点。

### `TvNativeGridPageView` 与 `TvNativeGridPageHost`

`nativeview/TvNativeGridPageView.kt`、`nativeview/TvNativeGridPageHost.kt`。

视图:

- 几何 `TvNativeGridPageMetrics` (含网格的 `TvNativeGridMetrics`)。网格停位 `TvNativeGridStops`: 卡片墙上聚焦行中线对视口中线, hero 态行顶对 hero 线, 够不到的用整片平移补。
- `showGrid(key, direction, animated)`: 换成 key 那份网格, 新旧两份水平滑过, 各自记住位置。`setCards(key, cards)`: 持焦那一格换了作品时补报 `onFocused`。
- hero: `setSource`、`setHeroActive(active, animated)`、`heroEnabled`、`confirmFocusesWall`、`heroBlur`、`heroPosterTopPx` (hero 态墙不动、换成一张海报: 卡片墙原地整片淡没, 网格自己不进 hero 态 (停位、平移都不换, 只把 hero 态的上下键先给扩展, `heroKeys`),
  聚焦那张的海报 —— 一个独立的 `TvNativeCardView`, 绑同一张卡、画成聚焦态 —— 在第一列、封面顶在给的位置淡入; `flipHero` 只换海报与页面内容, 墙不动; 退出时墙还看不见就
  `jumpTo` 当场挪到海报那张、焦点跟过去, 再淡回来; 保存位置时记海报那张, 返回本页时墙与海报都回到它. 海报跟着 hero 文字的进度 (同扩展里的字),
  进的时候还等这部番的模糊背景露出来 (`TvNativeWallBackdropView.shownTarget`, 至多 700ms) 再淡开); 新番时间表的整屏背景 `enableWallBackdrop()` / `setWallTarget(...)` / `endWallPeek()`。
- 扩展: `addExtension` / `removeExtension` (见[扩展](#扩展-页面自己的一块原生视图))。
- 焦点: `focusItem(index)`、`farJumpTo(index)`、`landFarJump()`、`holdLandingLook(index)`、`savedPositions()` / `restorePositions` / `forgetPosition(key)`。
- 换内容那一刻焦点还在换下去的那份上: 先停放在本视图自己身上, 新那份的卡拿到焦点解除。停放期间方向键与确认键吞掉; 按上、或停放超过 `TV_TRANSIT_PARK_KEY_GRACE_MILLIS` 后新按下的方向键交给 `onTopRowUp`。
- 滑动途中两份各在自己那一屏宽里画 (`clipBounds` 车道)。
- 监听 `TvNativeGridPageListener` (继承 `TvNativeGridListener`: `onFocused` / `onClick` / `onLongPress` / `onTopRowUp` / `onRowEdge` / `onHeroVerticalKey`), 另有 `onHeroActiveChanged`、`onToneChanged`、
  `onScrollingChanged`、`onGridFocusChanged`、`onFocusParkedChanged`、`onWallOpeningChanged`、`onWallOpened`、`onWallFade`、`onContentScrolled`、`onFocusedGridEmptied`
  (持焦的那份被摘空: 最后一张卡没了、没有前一张可交, 多是长按菜单、确认弹窗开着时拿掉的; 拿掉的不是最后一张时 RecyclerView 把焦点交给前一张; 焦点已在网格外不报)。

`TvNativeGridPageHost` (Compose, 两个入口: 分页 `LazyPagingItems` / 现成列表) 建视图、把 `TvGridFocusState` 的送焦请求转给原生 (`NativeSendFocusEffect`)、
接长按菜单锚点、恢复 hero 态、接整屏背景与点开、标题交接。页面给 `TvNativeGridPageState` (`rememberTvNativeGridPageState()`, 跨导航存 hero 态、各份网格位置、点开那张)
与 `TvNativeGridPageCallbacks`。现成列表那个入口还收 `source` (hero 内容)、`extensions` (建视图时挂上)、`heroPosterTop`; `menuFor` 为 null 时长按不弹菜单。

### 扩展: 页面自己的一块原生视图

`nativeview/TvNativeWallExtension.kt`。页面要在墙上放自己的原生视图 (订阅页 hero 态卡右边的信息与按钮、卡下面的列表; 追番页与订阅页顶上的标签栏) 时实现 `TvNativeWallExtension`, 挂到墙上
(`TvNativeGridPageView.addExtension` / `TvNativeRowWallView.addExtension`, 网格页经 `TvNativeGridPageHost(extensions = …)`), 不写墙的子类。两种墙对扩展做的事一样:

| 墙做的 | 扩展的回调 |
|---|---|
| 把 `views` 加在卡片上面 (网格页的加在网格框外, 不随换标签滑; 墙重建时搬到新那面) | `onAttach(wall)` |
| 量 / 排自己时一起调, 扩展自己量自己排 (坐标同墙: 页面坐标, 横向含侧边栏底下那一截) | `onMeasure` / `onLayout` |
| hero 时间线每一帧、每次排版之后 (行式墙在 `applyItemFades` 末尾, 子类的逐帧也走到) | `onFrame` |
| 切进 / 切出 hero 态 (墙的状态与页面回调都已更新) | `onHeroActiveChanged(wall, active)` |
| 焦点在扩展的视图里时方向键先给它 (网格页把方向键与确认键的按下、抬起整个事件给 `onKeyEvent`, 默认只把方向键的按下转给 `onKey`) | `onKey(wall, focused, keyCode)` / `onKeyEvent(wall, focused, event)` |
| hero 态里聚焦卡上的上下键 / 确认键先问它, 接了就不换行 / 不进详情页 | `onHeroVerticalKey` / `onHeroConfirm` |
| 焦点进出扩展的视图时告诉它 (`requestChildFocus` / `clearChildFocus` / 全局焦点监听) | `onFocusInside(wall, inside)` |

扩展经 `TvNativeWallHost` (两种墙都实现) 读墙: 页面宽高与左缘、卡片区左右缘 (`cardsStartPx` / `cardsEndPx`)、`heroActive`、`heroShown` (聚焦卡的 hero 内容显示到什么程度,
同 hero 文字那一层); 驱动墙: `focusCurrentCard()` 送回聚焦那张卡, `exitHero()` 退出 hero 态 (同按返回), `holdCardLook(hold)` 焦点不在卡上时那张卡仍画成聚焦态, `flipHero(direction)` 墙不动的 hero 态里换到上一张 / 下一张、焦点留在扩展里 (订阅页剧集列表上的左右; 只换海报, 行式墙没有这种 hero 态返回 false)。

照订阅页 (`ui/downloads/TvSubscribePanelExtension.kt`: hero 那张卡右边的信息与一排按钮 + 下面的列表) 写:

- 网格页给 `heroPosterTopPx`: hero 态卡片墙淡没、第一列换成一张海报, 右边与下面空出来给扩展; 左右翻上一部 / 下一部只换海报 (墙不动, 退出时再挪过去)。
  墙不跟着进 hero 态, 所以不会有「平移抵掉重排跳动 + 送焦时的平滑滚动」叠起来那一下。
- 只在 hero 态里能聚焦: 之外 `FOCUS_BLOCK_DESCENDANTS`; hero 态一开就 `VISIBLE` (看不见的视图拿不到焦点, 字还没淡入时也要进得去), 透明度与位移跟 `heroShown`。
- hero 态里卡上要不要落焦点由扩展定。订阅页不落: `onHeroActiveChanged(true)` 时直接把焦点送进扩展 (按钮在卡的右边, 卡上按「下」去按钮对不上位置),
  换番交给扩展里的列表 (`flipHero`), 扩展顶上按上不动; 焦点万一回到卡上 (别处送回来的), `onHeroVerticalKey` / `onHeroConfirm` 再送进扩展。
  要卡上落焦点的扩展: 卡上下与确定进扩展, 扩展顶上按上 `focusCurrentCard()` 回卡。两种都是 `onHeroActiveChanged(false)` 时焦点在扩展里就 `focusCurrentCard()`。
- 扩展里有几块能聚焦的 (订阅页: 一排按钮、列表) 时, `onKey` 按焦点在哪一块分给它; 块与块之间的上下由扩展自己接 (按钮按下进列表, 列表顶上按上回按钮)。
- 焦点进扩展时卡照常缩回不放大, 看得出焦点不在卡上; 要卡一直画成聚焦态 (当抬头) 的扩展才用 `holdCardLook(true / false)`。墙不动的 hero 态里 hero 那张是海报,
  本来就画成聚焦态, 不用按住墙上的卡。
- 扩展里的列表 (RecyclerView) 上下各多排一屏 (`calculateExtraLayoutSpace`): 往上走到滚出去的那行时它还排着, 送焦时照常平滑滚过去; 回收了就只能先跳过去再送焦。
- 推给扩展视图的字没变就不重设: 页面一重组就推一遍 (订阅页下载进度一变就重组), 每次都 `setText` 会让整面墙重排。
- 扩展里的列表换了内容后送焦, 要等列表把改动排进去 (`hasPendingAdapterUpdates()` / `isLayoutRequested` 都为 false) 再送, 不能只等「下一次画之前」:
  宿主在 Compose 里时原生视图的重排要等 Compose 下一次排版, 画之前那一下可能先来, 这时 RecyclerView 按位置一行都找不到 (`findViewHolderForAdapterPosition`
  在 `notifyDataSetChanged` 之后、排版之前恒为 null), 当成没排出来去跳着滚, 焦点那一行就跳一下 (订阅页下载中的那部番每秒都推一遍内容, 每次都跳)。
  焦点还在原行上 (行键没变) 就不再送; 行键全换了 (换番) 先把焦点停在列表自己身上, 不掉出列表。纯原生的设备测试里排版是同步的碰不到,
  测试里推完内容当场 `viewTreeObserver.dispatchOnPreDraw()` 照这个先后来。

### hero 舞台各层

| 类 | 文件 | 职责 |
|---|---|---|
| `TvNativeHeroStage` (internal) | `TvNativeHeroStage.kt` | hero「显示什么、透明到什么程度」: 背景图、hero 文字、整屏模糊背景、时间线、点开对焦、压黑策略。不管布局, 视图由宿主加、量、排。宿主实现 `Host`: `onHeroFrame` / `onHeroBlurChanged` / `applyOpenFade` / `onOpeningChanged` / `onOpened` |
| `TvNativeHeroSource` | `TvNativeHeroStage.kt` | 一路 hero 内容, 见[内容从哪来](#内容从哪来) |
| `TvNativeHeroTimeline` | `TvNativeHeroTimeline.kt` | 进出 hero 态的四段进度 |
| `TvNativeHeroTextView` | `TvNativeHeroTextView.kt` | 文字块: 标题 (或 logo) → 信息行 → 下一集行 → 简介。数据 `TvNativeHeroText`, 排版 `TvNativeHeroTextStyle`, 换字节奏 `TvNativeTextTransition` (Key / Carousel / Reset) |
| `TvNativeBackdropView` | `TvNativeBackdropView.kt` | 背景图: 换图交叉淡入、按下即压暗、遮罩、羽化 (`feather`)、剧照升档、登记放大转场的框。目标 `TvNativeBackdropTarget` |
| `TvNativeWallBackdropView` | `TvNativeWallBackdropView.kt` | 整屏背景: 模糊小图铺满, 对焦时叠清晰原图 (`sharpness`)。目标 `TvNativeWallBackdropTarget(url, subjectId, sharp)` |
| `TvNativeWallFocus` (internal) | `TvNativeWallFocus.kt` | 点开 (`open`) 与长按窥视 (`peek`) 的对焦: 卡片淡没、背景变清晰, 到位再进 |

### 横滑行与卡片

- `TvNativeStripView` (abstract, leanback `HorizontalGridView`): 按需挪 (`FOCUS_SCROLL_ITEM`, leanback-grid 1.0.0 的受限 API) 或钉死锚点 (`anchored`, `FOCUS_SCROLL_ALIGNED`)。
  行本身不可聚焦, 焦点只落在卡上。`scrollToCardSmooth(index, onSettled)` 返回 false = 没滚起来, 调用方改用 `jumpToCard`; 另有 `selectCard`、`focusCardIfLaidOut`、`leftIndex()`、`isDocked`、`entryIndex`。
  单独成行时左右键由行自己处理; 在行式墙里左右键在墙上就接住了, 到不了行。
- `TvNativeRowView`: 海报行。`cards: TvNativeCardAdapter`、`rowAlpha` (hero 态的淡没, 乘越过行首的压暗)、`bind(...)`。`tvStripLeftIndex` 是按需挪的行首公式。行外左右各多排 `TV_NATIVE_STRIP_HOLD_LEAD_CARDS` 张。
- `TvNativeCardAdapter` + `TvNativeCardListener` (`onFocused` / `onClick` / `onLongPress` / `tapConfirmsWhileFocusing`): 回收池共用, 事件按此刻绑定这张卡的适配器派发 (`holder.bindingAdapter`)。
- `TvNativeCardView` + `TvNativeCard(imageUrl, title, subtitle, progress, obscure, subjectId, subtitleColor, badge, count)`: 聚焦程度由 StateListAnimator 推, 放大、投影、番名位移都从它算。
- `TvNativeWallStyle` + `rememberTvNativeWallStyle(cardWidth, columns, badge, columnSpacing, cardHeight, labelVibrancy, countBadge, fixedAnchor)`: 原生视图只认像素, 不自己读主题。
- `TvNativeFocusCues` (internal object, 全局一份): 高光、失焦慢缩回、停手压暗、hero 态聚光。页面视图挂上 / 离开窗口时 `attachPage` / `detachPage`, 按键先过 `onKey`, 进出 hero 态 `setSpotlight`。行式墙与网格页已接好。

### 和 Compose 的接线

`nativeview/TvNativeCompose.kt`、`nativeview/TvNativeViewUtils.kt`、`nativeview/TvNativeNsfw.kt`:

- `TvNativeHost(factory, update, modifier, rebuildKey)`: 装原生页面的 AndroidView, 铺满, 单独一层 `graphicsLayer`。视图只建一次, 变化都走 `update`; `rebuildKey` 变了整块重建。
  外面包一层 `TvNativeFocusGate`: 本页不在前台 (`LocalPageIsForeground`) 时系统焦点进不来 (里面已持焦、或缩回运动中放行)。视图实现 `TvNativeAmbientAnimations` 时, 不在前台暂停跑马灯。
- `TvNativeRowHost`: 夹在 Compose 内容中间的一条原生行 (详情页那种), 上下出血。`rememberTvMenuTarget(shown)`: 长按菜单收起后还留着上一次的目标, 菜单淡完才撤。
- `rememberTvNativeHeroTextStyle(titleMaxLines, lineSpacing, statusHeight)`、`rememberTvNativeHeroButtonStyle()`、`rememberTvNativeIcon(icon, size, tint)`。
- `TvNativeBoundaryLayout`: 定尺寸的块。子视图请求重排只在自己里面排 (下一个动画帧), 不往上冒泡让 Compose 重测整个 AndroidView。
- `tvNativeWriteSnapshot { }`: 原生回调里写 Compose 快照状态后当场派发, 读它的绘制层同一帧重画。
- `TvNativeCard.withNsfw` / `List<TvNativeExploreItem>.withNsfwCards` / `TvNativeHeroSource.withNsfw`: 设为模糊时按 `subjectId` 打码。设为隐藏时在数据那头去掉, 原生这边不删卡 (按下标绑定)。

## hero 态

### 进出

- 进: 卡片墙上按确定 (`heroEnabled` 时视图自己进, 不回调); 钉死锚点版式焦点一落到卡上就进; `restore(heroActive = true)` 直接到位。
- 出: 页面的返回键调 `setHeroActive(false)`; `heroEnabled` 设 false; 探索页焦点回到轮播按钮; 触屏 hero 态里点空白处 (墙不动的 hero 态由页面退, 见 `onHeroDismissTap`)。
- 进出时报 `onHeroActiveChanged` (`restore` 不报)。停位换成 hero 线 / 视口正中, 按 `TvScrollSpring.Far` 滚。不是钉死锚点版式时同时开关聚光 (`TvNativeFocusCues.setSpotlight`)。

### 时间线

`TvNativeHeroTimeline` 四段进度, 全部线性; 时长按剩余路程折算, 半路反向从当前值接着走。三档视觉效果都走动画 (流畅档里列表照旧一步到位)。

| 段 | 内容 | 进 | 出 |
|---|---|---|---|
| `above` | 聚焦行上面的行与卡片番名淡没 | 150ms, 与 tone 同时起 | content 收完后 250ms |
| `tone` | 整屏底色压成 hero 的底 (只在压黑时可见) | 压黑 300ms / 不压黑 150ms | content 收完后, 压黑 350ms / 不压黑 250ms |
| `content` | 背景图、模糊背景 | tone 走完后 400ms | 立即, 250ms |
| `text` | 标题与简介 | content 起步 100ms 后 300ms (content 已不是 0 时不等) | 立即, 150ms |

`setActive(active, animated = false)` 四段直接到位。每走一帧回调舞台宿主的 `onHeroFrame` (行式墙: `applyFrame()` + 报黑度)。

### 停位与淡没

- 停位 = hero 态 `heroScroll`, 卡片墙 `centeredScroll`。hero 线由 `TvNativeExploreMetrics.heroHeaderTopPx` 决定。开头几行滚不到时 `shiftToStop` 用列表 `translationY` 补, 与这一段滚动同一档 spring。
- 各项淡化 (`applyItemFades`, 每帧):
  - 卡片墙上 (above = 0) 不淡;
  - 进出途中 (content < 1): 聚焦行连同紧挨着的组标题及以下不淡, 上面的项整项跟着 above 淡;
  - hero 态停稳后按位置: 越过 hero 线的项在 `fadeDistancePx` 内淡没。聚焦行下面的行不淡 (钉死锚点版式按离 hero 线的距离压暗);
  - 卡片番名跟着 above 淡 (钉死锚点恒不显示); 点开对焦时各行再乘 `1 − openFade`。
- 背景图与文字换成聚焦卡的时刻 (`cardShownNow`): 进时等上面几行淡完 (above = 1), 出时等内容淡完。换的那一刻看不见, 整个重建、不交叉淡入。
  基类不在 hero 态时背景图与文字不画; 探索页那时画轮播。

### 内容从哪来

页面在一个单独的小组合里算 `TvNativeHeroSource`, 用 `SideEffect` 交给视图: 行式墙 `setCardSource`, 探索页 `setSources(carousel, card)`, 网格页 `TvNativeGridPageView.setSource`。

| 字段 | 探索页 / 追番页的做法 |
|---|---|
| `backdrop: TvNativeBackdropTarget?` | `TvHeroMediaPipelineState` 的 `backdropUrl` / `underlayUrl` / `upgradeUrl` / `seriesBackdropUrl` (停稳后的展示目标) |
| `wall: TvNativeWallBackdropTarget?` | `seriesBackdropUrl`; 没有横版图时是竖版封面, `sharp = false` (只铺模糊版) |
| `text: TvNativeHeroText?` | 页面按字符串资源排好 (标题、评分、信息行、下一集行、简介、logo); 滚动 / 连发中给 null, 文字藏起来 |
| `rawSubjectId` / `dimming` | 此刻真实的目标; 目标已换、展示还没跟上 (按下即压暗等它放开) |
| `autoAdvanced` | 轮播自动换页 (文字用放慢的过渡) |

追番页用 `rememberTvSettledHeroProvider` (背景图) 与 `rememberTvScrollHiddenProvider` (文字) 从聚焦条目推出展示目标, 媒体经 `rememberTvHeroMediaPipeline`; 交出去前过 `withNsfw`。

### 压黑与整屏底色

- 深色主题且没开 `heroBlur` 时 hero 态整屏压黑 (`TvNativeHeroStage.heroDarkens`), 背景图等底色黑透才露面 (`contentAlpha`)。浅色主题或开了 `heroBlur` 不压黑, 报的黑度恒 0。
- 整屏底色由主壳画 (`TvPosterWallTone`, `ui/foundation/tv/TvPosterWall.kt`)。视图经 `onToneChanged(tone, splitY)` 报黑度; 页面用 `tvNativeWriteSnapshot` 写进自己的状态,
  再用 `TvPosterWallToneSource(LocalTvPosterWallTone.current) { tone }` 登记 (探索页另登记分界线 `heroBottom`)。
- 主壳只把探索与追番当海报墙页 (`TvMainScreenLayout` 的 `posterWallPage`), 别的页整屏恒为 hero 的底。

### 模糊背景与点开对焦

- `heroBlur = true`: 舞台建整屏背景 (加在宿主最底下), hero 态铺聚焦那部整部横版背景图的模糊版, 跟着时间线显隐; 背景图边缘擦成透明; 底色 `heroFloor` 跟着 above 盖住主壳的分界带;
  卡片字与 hero 文字照 vibrancy 画 (深色主题)。
- 点开: hero 态里按确定 → 按住这张的聚焦态 → 背景此刻是这张卡的、能变清晰 (目标 `sharp`、条目对得上、没在压暗) 就 `TvNativeWallFocus.open`:
  卡片、背景图、hero 文字里标题以外的几行淡没 (`TV_WALL_BACKDROP_CARDS_MILLIS`), 背景变清晰 (`TV_WALL_BACKDROP_SHARPEN_MILLIS`), 到位报 `onWallOpened`, 再 `onCardClick`。
  清晰图最多等 `TV_WALL_BACKDROP_OPEN_WAIT_MILLIS`, 等不到就直接进。对不上就当场 `onCardClick`。点开途中方向键与确认键吞掉。
- 平板的详情页没有首屏大图 (`TvHeroZoomHandoff.detailsHasHero` 为假), 对焦到清晰图接不上, 点开不对焦直接进; 墙不动的 hero 态 (订阅详情, `heroPosterTop`) 除外:
  宿主给整屏背景设 `focusBlur` = 平板详情页那一档, 对焦的终点换成这一档模糊 (清晰层照它解, 压暗同详情页那一层, 不登记放大、不取色), 到位再进, 详情页第一帧接着铺同一张;
  返回时 `restoreWallOpen` 先铺回这一档再倒放。整屏铺满的换了一档 (对焦到位 / 倒放回来) 经 `onLevelShown` 记成平板模式此刻铺着的那一张 (`tvTouchBlurredBackdropShown`),
  接着进的详情页、播放页从这一档接。
- Compose 侧 `TvNativeWallOpenEffects(view, opened, opening, left, markLeft, clear)`: 点开途中按返回取消; 进了详情页、回到前台且缩回结束后倒放 (`endWallOpen`);
  页面重建时先 `restoreWallOpen`。点开的记录由页面跨重建保存。
- 进详情页的先后: 图已经整屏铺着时 (点开的对焦走完, `TvHeroZoomHandoff.Session.inPlace`) 图不动, 停在这张图上搭首屏 (要占住主线程一百多毫秒),
  搭好后底部渐变、标题归位与首屏信息带的淡入上移 (`TvDetailsBodyRise`) 一起走 `TV_HERO_IN_PLACE_MILLIS`; 图要从 hero 框长大时先放大,
  到尾段才搭首屏, 再升上来。两种都等信息带停稳才接手 (撤放大层) 并分段放首屏以下的区块, 已经按了下键的不等。
- 返回缩回时整屏图盖着两页, 侧边栏由 `TvHeroShrinkRail` 在图上再画一次 (同一份图层; 列表页要重建时先画详情页的): 有侧边栏的列表页给它挂 `Modifier.tvHeroZoomRailSource()`,
  不挂的话侧边栏从按返回到落地之间整条不见。
- 详情页上下换页 (`TvDetailsPager`): 滚动量在第一帧就跳到目标, 画面由各页的图层补出来, 换页走 `TV_DETAILS_SWAP_MILLIS`。怎么摆由两个只做计算的类定:
  - `TvDetailsPageSwap`: 下面那一页全程不透明地滑上来 (往上翻时滑出屏底), 上面那一页原地淡。滑的页不能带透明度: 页没有底色, 整页半透明要先画进一张整屏的离屏图层,
    某一页第一次这么画时渲染线程要停几十毫秒, 而那时上一页正好淡没了。
  - `TvDetailsEpisodesPeek`: 首屏底部露着选集卡的上缘 (`TV_DETAILS_EPISODES_PEEK_HEIGHT`), 首屏 ⇄ 选集页时只有卡片那一行滑动, 选集页其余内容 (标题、简介、封面、集简介)
    在自己的位置上淡入淡出, 等卡片走过大半才显出来。露着时压暗 (还不是当前页的内容), 升上来的同时变亮。首屏信息带为它让出 `TV_DETAILS_EPISODES_PEEK_RESERVE`。触屏与播放器内嵌的详情页不露。
    进页时首屏信息带一停稳就放出选集页、让卡片上缘升上来, 升到位之后才接着放人物页等其余区块 (`sectionsStage`)。
  - 背景与换页同时变暗、变亮, 曲线缓起缓停 (`TvDetailsBackdropEasing`): 起步太猛时亮的背景图看着像闪了一下。选集页的文字显出来之前已经变了一半以上
    (浅色主题下是黑字, 背后还是原图时看不清)。模糊底盖在清晰图上面淡入淡出, 清晰图自己不淡 (`tvDetailsClearBackdropAlpha`): 两张一起半透明会透出页面底色, 途中比两头都暗。
    首屏的侧边栏从翻回首屏的第一帧起就在组合里, 透明度跟着首屏内容走 (`TvDetailsPager.applyRail`)。
- 放大转场: 铺着模糊背景时从整屏清晰图起 (背景图 `zoomSource = false`), 否则从背景图起。标题交接: 页面按 `heroText.onShownSubjectChanged` 报的条目观察 `TvHeroZoomHandoff`,
  调 `heroText.setTitleHandoff(hidden, dx, dy, settling)` (探索页与 `TvNativeGridPageHost` 里各有一份)。

## 焦点与按键

以下是行式墙的规则; 网格的在 `TvNativeGridView` (上下同列、下面没有同列落最后一张、首行按上与行缘左右交给页面)。

### 按键先后

`dispatchKeyEvent`: `TvNativeFocusCues.onKey` → 点开途中吞键 (`wallFocus.handleKey`) → 远跳途中的确认键排队 → 按下时处理方向键 (焦点在顶部区域 / 扩展里时先给它们) → 交给子视图。
四个方向都在墙上判, 不交给系统找焦点: 原生树没吃掉的方向键由 Compose 用 FocusFinder 按布局位置挑目标, 不计平移, 会落到错的卡上。

| 键 | 位置 | 行为 |
|---|---|---|
| 上 / 下 | 行间 | 落到上 / 下一行屏上同一列 (列 = 聚焦卡 − 行首), 行短了落最后一张; 上一下还在路上时从它接着算 |
| 上 / 下 | hero 态 | 先问扩展, 再问 `onHeroVerticalKey`, 接走了就不换行 |
| 上 | 首行 | `onFirstRowUp()`: 基类交 `onTopRowUp()`, 返回 true 时作废挂着的落点; 探索页送「新番时间表」 |
| 下 | 末行 | 吞掉 |
| 左 / 右 | 行内 | 上一张 / 下一张; 没排出来就挂着落点让行平滑滚过去 |
| 左 | 行首、循环行每一圈的第一张 | `onExitLeft()`。上一下还没落地时不出; 钉死锚点时按住的连发要等这一行停稳在行首才出 |
| 右 | 行尾 | `onExitRight()`; 上一下还没落地时不出 |
| 确定 | 卡片墙 | 有 hero 态就进 hero 态; 否则 `onCardClick`。占位卡上不做什么 |
| 确定 | hero 态 | 扩展接走 (`onHeroConfirm`) 就到此为止; 否则按住聚焦态, 能对焦先点开, 否则 `onCardClick` |
| 长按确定 | 卡 | `onCardLongPress` |

### 远跳

- `focusCard(row, index, far = true)`: 目标卡已经排出来 (屏上或刚出屏) 就当场送焦, 不远跳。否则焦点停放在墙自己身上 (`FOCUS_BEFORE_DESCENDANTS`, 卡的聚焦效果压住),
  列表滚到停位 (两行以内 `Step`, 再远 `Far`); 纵向到位后目标没排出来的话那一行再平滑滚过去, 停下才落地送焦。
- 途中按方向键: 当场落地 (列表与行一步到位), 这一下吞掉, 之后从目标接着走。途中按确认: 排队, 落地后点目标。
- 页面的返回分层: `landFarJump()` 当场落地并送焦 (见[新建](#新建一个行式海报墙页面)第 9 步); 探索页 `settleFarJump()` 后发下一层。
- 停放期间又按方向键: 有挂着的落点就吞掉 (落地 400ms 没成就重送), 没有就送回这一行上次那张。

### 落点挂起

程序化落点 (`focusCard`、上下键、换数据后的交接) 先挂成 `pendingRow` (+ 下标或屏上列号) 再送: 目标行没排出来就滚到它的停位; 行排好了、卡在屏外就让行平滑滚过去;
行刚绑定还没排就先选中。列表每次挪动 / 布局、行停下都再试一次。新按下的方向键 (`repeatCount == 0`) 作废挂着的落点。
不是按挂着的落点来的焦点 (系统 / 列表自己送的) 照落点重送 (`redirectStrayFocus`)。

### 从页面外进来

`onRequestFocusInDescendants`: 有挂着的落点照它送 → 上次那一行上次停的那张 → `focusEntry()` (基类: 首行上次停的那张)。
探索页整个覆盖了这个方法: 回上次那张卡, 没有就回上次那颗按钮。

与 Compose / 系统焦点的交界:

- `focusableViewAvailable` 是空的: 窗口没焦点时 (冷启动、返回重建) 系统会把焦点塞给第一个报上来的卡, 抢在页面落点之前。本页焦点一律由页面送或按键移动。
- 焦点去 Compose 控件时祖先不回调 `clearChildFocus`, 墙用 `OnGlobalFocusChangeListener` 判卡片区失焦。
- 页面根挂 `focusProperties { onEnter = … }` + `focusGroup()`, 把从外面进来的焦点改道送进原生视图 (探索页: `FocusRequester` 挂在 `TvNativeHost` 的 modifier 上, 送不进去就回 hero 按钮)。
- 主壳把进 Main 的焦点先送进内容区 (`contentFocus`)。侧边栏只认按左与显式请求进入, 上下到头吞掉; 右键 / 返回经 `contentFocus` 回内容区, 再由页面的 `onEnter` 落回上次那张。
  行首按左时页面在 `onExitLeft` 里 `LocalTvRailEnter.current?.requestFocus()`。

### 连发

- 上下: 上一格还没落地就吞掉这一发 (不然落点跑到前面, 焦点所在的卡滚出屏被回收); 限速 `TV_NATIVE_VERTICAL_REPEAT_MILLIS`。
- 左右: 限速 `TV_NATIVE_HORIZONTAL_REPEAT_MILLIS`。两个上限取自 ui-foundation 的 `TV_FOCUS_MOVE_MAX_PER_SECOND_*`, 高于系统连发。
- 按住方向键连走时封面先不解码, 停下再补 (`TvNativeCoverDefer`)。

## 新建一个行式海报墙页面

以探索页 (`ui/exploration/TvExplorationNativeWall.kt`) 为样板。

1. **定版式**: 独立 `TvNativeRowWallView` (自己的 hero); 子类 (列表顶上有自己的一块, 照 `TvNativeExploreView` 覆盖钩子)。
2. **几何**: 写一个 `@Composable` 函数算 `TvNativeExploreMetrics` (照 `tvExplorationWallLayout()`)。窗口尺寸取 `LocalWindowInfo.current.containerSize`
   (还没测量时按 960 × 540dp 算); `bleedLeftPx = TvNavigationRailDefaults.CollapsedWidth`; 列数与卡宽 `tvPosterWallGrid(...)`; `rowPx` = 卡高 + `tvPosterWallLabelHeight()` + 行距,
   按 `LocalTvPosterWallScale` 缩放; `endMarginPx = tvPosterWallEndMargin(...)`。hero 线要与别的页对齐: 按 `TV_POSTER_WALL_HERO_ROW_TOP` 算 (同探索页)。不用的轮播字段填 0。
3. **样式**: `rememberTvNativeWallStyle(cardWidth, columns, …)`、`rememberTvNativeHeroTextStyle(...)` (探索页 1 行标题 / 10dp, 网格页 2 行 / 8dp)、
   组标题 `tvPosterWallHeaderStyle().toTvNativeTextStyle(density, LocalContentColor.current)`。
4. **列表项**: `Header` + `Row`; 行键页面内唯一且稳定 (焦点簿记与恢复都按它); `remember` 住, 只在数据变时重建; 过 `withNsfwCards`。
5. **状态**: `rememberSaveable` 一个状态类 (照 `TvExplorationNativeState`): 视图引用、`scrolledPx` / `rowLeftIndex` / `rowFocusedIndexMap`、聚焦行与下标、
   `heroActive`、点开记录。`capture()` 在 Saver、卡片聚焦、滚动停下时调。存着的 hero 态在宿主建视图时 (`factory`) 就套上, 不等之后的 `LaunchedEffect`:
   重建的那一帧网格排出来、进页送焦落到卡上就会 `capture()`, 那时视图还没进 hero 态的话存着的 hero 态被盖成 false, 返回本页就落回卡片墙
   (`TvNativeGridPageHeroRestoreTest`)。
6. **建视图**:

   ```kotlin
   TvNativeHost(
       factory = { context ->
           TvNativeRowWallView(context, sketch, scope, style, metrics, heroTextStyle, headerStyle).also { view ->
               view.composeRoot = composeRoot
               view.restore(state.savedScrollPx, state.savedRowLeft, state.savedRowFocused, state.focusedRowKey, state.focusedCardIndex, state.heroActive)
               view.heroText.onShownSubjectChanged = { state.titleSubjectId = it }
               state.view = view
           }
       },
       update = { view ->
           view.rowListener = listener
           view.transitions = visualEffects.transitions
           view.animatedScroll = visualEffects.animatedScroll
           view.backdropNavigating = { scrollActivity?.isScrolling == true || navKeys?.held == true }
           view.dark = dark
           view.fadeColor = fadeColor.toArgb()
           view.treatmentFor = { mode -> tvPageBackdropTreatment(mode, topScrim = false, fadeColor = fadeColor, geometry = …) }
           view.heroEnabled = …
           view.heroBlur = heroBlur
           view.wallColor = wallColor.toArgb()
           view.headerIdleAlpha = headerIdleAlpha
           view.update(style, metrics, heroTextStyle)
           view.setItems(items)
       },
       modifier = Modifier.focusRequester(state.focusRequester),
       rebuildKey = LocalTvPosterWallScale.current,
   )
   ```

   `sketch = LocalSketch.current`, `scope = rememberCoroutineScope()`, `composeRoot = LocalView.current`。开了 `heroBlur` 时还要配 `view.wallBackdrop` 的 `maskColor` / `textColor` / `blur` 等 (照探索页)。
7. **监听**: `onCardFocused` 记簿记、把聚焦条目交给 hero 流水线、清掉已送到的落点请求、`capture()`; `onCardClick` 进详情页或播放; `onCardLongPress` 设菜单锚点;
   `onExitLeft` 进侧边栏; `onTopRowUp` 回页面的上一层 (标签行等); `onToneChanged` 用 `tvNativeWriteSnapshot` 写黑度; `onScrollingChanged` 报给 `rememberTvScrollActivityReporter()`。
8. **hero 内容**: 单独一个小组合算 `TvNativeHeroSource`, `SideEffect { view.setCardSource(source.withNsfw(nsfw)) }` (见[内容从哪来](#内容从哪来))。
9. **返回键**: 回首卡 `BackHandler(enabled = !heroActive && 卡片区有焦点 && 不在首卡)`, 里面先 `landFarJump()`, 没有在滚的远跳就 `focusCard(firstRowKey, 0, far = true)`;
   退 hero 态 `BackHandler(enabled = heroActive) { view.setHeroActive(false) }`。`BackHandler` 后注册的先拿到, 两条的 `enabled` 要互斥。
10. **焦点进出**: 页面根的 `onEnter` 改道 (见[从页面外进来](#从页面外进来)); 程序化落点用快照状态存请求, 在 `LaunchedEffect` + `snapshotFlow` 里转给 `focusCard` (照 `TvExplorationNativeWall`)。
11. **整屏底色**: `TvPosterWallToneSource(LocalTvPosterWallTone.current) { state.tone }`。是主壳的新标签时, `MainScreenPage` 加一项, `TvMainScreenLayout` 的 `posterWallPage` 也要认它。
12. **其余**: 长按菜单 (`rememberTvMenuTarget` 锚在报上来的封面框)、开了 `heroBlur` 时 `TvNativeWallOpenEffects`、标题交接、播放键短按 (`tvPlayKeyShortPress`, 探索页挂在 `TvNativeHost` 的 modifier 上)。
13. **测试**: 照 `TvNativeRowWallNavigationTest` 用 `TvNativeTestHost` 把视图直接挂上去按键; 纯几何写进 commonTest。

### 改 hero 态的样子: 现成的与缺的

- 行停在哪条线: `heroHeaderTopPx` (可以是负的: 停在列表顶线上面, 配 `listTopBleedPx` 让列表画到屏顶); 开头几行滚不到时自动整片下推。再按确定是 `onCardClick`, 按返回由页面退 hero 态。
- 上面几行淡没是现成的; 聚焦行下面的行默认照常显示, `hideRowsBelowInHero` 让它们也淡没 (钉死锚点版式另有按距离压暗)。`applyItemFades` 不可覆盖, 要别的淡法就在基类加选项。
- hero 态里上下键默认照常换行 (hero 跟着走); 页面要接走就实现 `onHeroVerticalKey`。
- 聚焦行下面放一块内容: 写成扩展 (见[扩展](#扩展-页面自己的一块原生视图)), 行式墙与网格页都能挂。
- 不要背景图与 hero 文字时, 给 `TvNativeHeroSource` 的 `backdrop` 与 `text` 传 null; 深色主题且没开 `heroBlur` 时整屏照样压黑。

订阅页另有几条页面侧的约定 (`ui/downloads/TvSubscriptionsPage.kt` 标签栏、`TvSubscribePage.kt` 一格的墙; 页面放什么、分格与列表的设计见 [订阅的界面](tv-subscribe-ui.md#订阅页)):

- 标签栏、新进 / 返回本页的落点、行缘换格、返回分层、播放键与追番页是同一套骨架 (`ui/subject/collection/TvTabWallPage.kt`, 页面只给五格、卡片、标签上的字与几样开关:
  `hideTabsInHero` 订阅详情里标签栏跟着卡片墙淡, `confirmPlays = false` 卡上按确定恒进订阅详情, `heroLanding` 返回本页时订阅详情里落按钮; 返回本页重新组合时 hero 第一帧就是要恢复焦点的那张, 不等网格建好、焦点落到卡上报回来); 每格一份网格 (`gridKey` = 格的序号, 换格时水平滑过),
  旁边那一格是空的, 骨架的判空取消让焦点落在它的标签上 (空网格的送焦请求等不来卡); 这一格最后一张在长按菜单、确认弹窗开着时没了 (取消订阅、关了新作通知),
  网格报 `onFocusedGridEmptied`, 焦点落回选中的标签 (不然弹窗一关焦点悬空, 遥控器按什么都没反应)。
- 单独一页的订阅详情 (收藏菜单的「订阅详情」进, `TvSubscriptionDetailPage`) 用同一套骨架与同一个订阅详情扩展: 墙上只有那一部, `heroOnly` 让海报墙一建好就在 hero 态
  (`rememberTvNativeGridPageState(heroActive = true)`, 进页照「从别的页返回、恢复 hero 态」那条路落焦点), hero 态里按返回离开这一页而不回卡片墙。
- 网格就是追番页的那套 (`TvNativeGridPageHost` 现成列表入口, 几何取 `tvCollectionWallLayout()`, 只把 hero 线改成卡片顶到页面顶留白处; `countBadge` 画没看几集), 下面的列表是扩展
  `TvSubscribePanelExtension` (卡右边的信息与按钮 + 下面的列表); hero 内容只给模糊背景 (整部的 TMDB 横版图, 没有时是封面, 同追番页经 hero 媒体流水线取; `backdrop` / `text` 为 null)。网格页给 `heroPosterTop` (墙不动、换成海报);
  hero 态里卡片墙冻住 (退出时数据变过就让焦点跟着那部番走); 返回只有一层 (骨架的 `BackHandler(heroActive)` 退出 hero 态, 卡上、按钮上、列表里都一样)。
- hero 态里卡片墙不换数据 (`frozen`, 连同冻的是哪一格): 海报与左右换番照墙上的顺序, 而在 hero 里改订阅会让这部番挪位置, 当场换数据海报那一张就成了别的番。回到卡片墙再换,
  焦点跟着这部番去它的新位置, 它没了 (取消了订阅) 就退出 hero 态落在原位附近 (`tvSubscribeLanding`)。
- 列表里翻过这一格的头 (扩展的 `onFlipPastEnd`) 换到旁边有番的那一格: 骨架的 `flipHeroTab` 先让网格页记下要落的那张 (`TvNativeGridPageView.flipHeroTo`),
  再照常选中那一格; 网格页换 key 时新那份停在那一张、海报跟上, 卡到了报一次聚焦 (hero 跟上), 墙在 hero 态里看不见, 背后换网格看不出来。冻住的数据换成那一格的。
- 信息、按钮与列表由一个小组合推 (`TvSubscribeHeroContent` 的 `SideEffect`): 卡右边的当场跟着翻, 统计与列表等停稳的那部的下载读出来再换; 换番时列表滚回顶;
  别的更新原地换, 焦点按行键留在原处 (行用稳定 id)。弹窗是 Compose (`TvSubscribeHeroDialogs`), 改订阅的协程用页面的 scope (弹窗一关就离开组合, 自己的会被取消)。

## 坑与约定

- **主线程**: 原生视图的 set / focus 方法只在主线程调 (Compose 的 `update`、`SideEffect`、默认 `LaunchedEffect` 都在主线程); 设备测试里对视图的操作包在 `host.onMain { }` 里。
- **构造期不调可覆盖方法**: 基类构造时子类字段还没初始化; 第一次 `applyFrame` 等布局。子类要在构造时摆一次, 在自己的 `init` 末尾调。
- **`rebuildKey` 只放建好就改不了的东西** (海报墙大小、钉死锚点): 卡片尺寸与行的滚法建行时就定了。重建会拆掉持焦节点, 停位与焦点要存在视图外面, 新视图照返回本页那样恢复。
- **样式的更新范围**: `update` 换样式时只让列表重新绑定; 已经建出来的行与卡片沿用建它们时的样式, 组标题样式只在建视图时给。
- **侧边栏让位**: 原生视图从屏幕左缘铺起, 侧边栏是盖在上面的浮层; 横坐标按内容区给, 视图自己加 `bleedLeftPx`。叠在原生视图上的 Compose 元素自己加 `TvNavigationRailDefaults.CollapsedWidth`;
  共享页读 `LocalShellContentStartInset`。不给内容区加 start padding (会把伸进栏底下的放大与投影切掉)。
- **裁切线落在屏幕边或看得见的东西上**: 列表往上出血 `listTopBleedPx`, 离场的行越过 hero 线边走边淡; 换标签滑动用框的 `clipBounds`, 不用 `clipChildren` (它按每个子视图自己的边界裁、跟着平移走)。
- **性能**: 逐帧只动 RenderNode 属性 (`translationY`、`alpha`); 页面里热状态 (焦点下标、落点请求) 用 lambda 传、在 `snapshotFlow` 里读, hero 内容放单独的小组合; 同一个 View 属性不让两处写
  (网格页 hero 文字外面套一层容器给时间线调透明度); 定尺寸的块用 `TvNativeBoundaryLayout`; 共用回收池时事件按 `holder.bindingAdapter` 派发。
- **换数据**: 行与网格的卡键是下标, 持焦的卡原地重绑不报聚焦 (视图补报)。`notifyDataSetChanged` 之后、布局之前 `scrolledPx()` 算成 0, 这时送焦会按错的距离滚: 落点挂起, 布局之后再送。
- **leanback**: 行有布局请求挂着时 `setSelectedPositionSmooth` 只改选中位置不滚 (`scrollToCardSmooth` 返回 false, 改用 `jumpToCard`); 平滑滚向远处时出发那张会被回收, 焦点要先停放;
  布局请求发在别人的布局途中可能丢, 横滑行往后几帧补请求 (`retryLayoutIfMissed`)。
- **子类覆盖 `onRequestFocusInDescendants`** 会绕过基类的挂起落点。
- **返回键分层留在页面**: 返回键走 `OnBackPressedDispatcher`, 不一定经过视图。

## 代码地图

`nativeview/` 下:

| 文件 | 职责 |
|---|---|
| `TvNativeRowWallView.kt` | 行式墙; `TvNativeExploreMetrics`、`TvNativeRowWallListener`、`TvNativeScrollTracker` |
| `TvNativeExploreList.kt` | 纵向列表、`TvNativeExploreItem`、停位公式、组标题 `TvNativeExploreHeaderView` |
| `TvNativeExploreView.kt` | 探索页: 行式墙 + 热门轮播, `TvNativeExploreListener` |
| `TvNativeGridPageView.kt` | 网格页视图、`TvNativeGridPageMetrics`、`TvNativeGridPageListener` |
| `TvNativeGridPageHost.kt` | 网格页的 Compose 接线、`TvNativeGridPageState` / `Callbacks` / `Rows` |
| `TvNativeGridView.kt` | 网格海报墙、`TvNativeGridMetrics`、停位 `TvNativeGridStops` |
| `TvNativeGridWallLayout.kt` | 网格页几何的打包 (列数、卡宽、metrics) |
| `TvNativeWallExtension.kt` | 墙的扩展 `TvNativeWallExtension`、墙给扩展的那一面 `TvNativeWallHost` (含卡片墙淡没 `heroAbove`、点开时顶栏淡没 `chromeFade`)、两种墙共用的簿记 |
| `TvNativeGlassTabs.kt` | 原生玻璃标签栏 (照 tvOS 顶部标签栏, 尺寸与配色同 Compose 的 `TvCollectionGlassTab`): 一个签 `TvNativeGlassTabView`、整排 `TvNativeGlassTabBar`、外观 `TvNativeGlassTabStyle` / `rememberTvNativeGlassTabStyle`。只画与排版, 方向键由装它的视图判; 通知弹窗的签也用它; 弹窗里的平签 `rememberTvNativePickTabStyle` (没有整条底、不放大不投影, 一排只画一个高亮 `oneHighlight`, 选中的签标 isSelected) |
| `TvNativeTabBarExtension.kt` | 标签栏挂成网格页的扩展 (追番页、订阅页、新番时间表): 焦点从外面进墙时先给记着的签 (`onEntryFocus`: 新进页落签、从签上走的回来还给签)、比给的宽度长时横向滚到居中、左右移到相邻的签 (报 `onMoved`, 聚焦即选中由页面定)、第一个签按左进侧边栏、下键 `onDown`、确认键短按 / 长按 (`TvNativeConfirmKey`)、连发限速; 摆在页面给的窗口坐标 (`setAnchor`), 透明度每帧问 `alphaOf`; 要焦点时签还没排出来先记下 |
| `TvNativeHeroStage.kt` | hero 舞台、`TvNativeHeroSource` |
| `TvNativeHeroTimeline.kt` | hero 时间线 |
| `TvNativeHeroTextView.kt` | hero 文字块、`TvNativeHeroText` / `Style` / `Status` / `TextSpan` |
| `TvNativeHeroButtons.kt` | hero 按钮 `TvNativeHeroButton`、轮播圆点 `TvNativeCarouselDotsView` |
| `TvNativeBackdropView.kt` | 背景图层、`TvNativeBackdropTarget` |
| `TvNativeWallBackdropView.kt` | 整屏背景、`TvNativeWallBackdropTarget`、`TvNativeFrameTween`、对焦时长常量 |
| `TvNativeWallFocus.kt` / `TvNativeWallOpenEffects.kt` | 点开与长按的对焦; 点开的 Compose 侧收尾、`TvNativeWallOpenable` |
| `TvBackdropBlur.kt` / `TvBackdropContrast.kt` | 模糊背景小图按哪一档解; 按图的亮度压暗, 保证字看得清 |
| `TvNativeStripView.kt` / `TvNativeRowView.kt` | 横滑行基类; 海报行、`tvStripLeftIndex`、连发限速常量 |
| `TvNativeCardView.kt` / `TvNativeCardAdapter.kt` | 海报卡与 `TvNativeCard`; 适配器、`TvNativeCardListener`、确认键长按判定 |
| `TvNativeWallStyle.kt` | `TvNativeWallStyle`、`TvNativeTextStyle`、角标样式、`rememberTvNativeWallStyle` |
| `TvNativeFocusCues.kt` / `TvNativeAnchorRing.kt` | 卡片聚焦提示 (高光、停手压暗、聚光); 钉死锚点的固定聚焦框 |
| `TvNativeCoverDefer.kt` / `TvNativeScroll.kt` | 连发时封面延后解码; 平滑滚动曲线 `TvNativeSpringScroll` |
| `TvNativeHeroBlankTap.kt` / `TvNativeHorizontalSwipe.kt` / `TvNativeTouchFling.kt` | 触屏: hero 态点空白退回、左右滑、甩动的预判距离 |
| `TvNativeCompose.kt` / `TvNativeViewUtils.kt` | `TvNativeHost` 与焦点闸、hero 文字与按钮样式; `TvNativeBoundaryLayout`、插值曲线、`tvNativeWriteSnapshot` |
| `TvNativeNsfw.kt` / `TvNativeVibrancy.kt` / `TvNativeStickerSpan.kt` | NSFW 打码; tvOS vibrancy 文字画法; 行内表情 |
| `TvNativeStrip.kt`、`TvNativeMonogramView.kt`、`TvNativeEpisodeRow*.kt`、`TvNativeEpisodeGrid.kt`、`TvNativeGalleryGrid.kt`、`TvNativeCommentList.kt` | 详情页、播放器与弹窗里的原生件: 单独成行的海报行与圆头像行、选集行、全部选集网格、「查看全部」画廊、评论列表 |
| `TvNativeDialogBodyView.kt` / `TvNativeListPanelView.kt` / `TvNativeListPanelHost.kt` / `TvNativeListNavigation.kt` / `TvNativePickNavigation.kt` | 弹窗内容 (挂在 Compose 弹窗的 AndroidView 里) 的原生件: 基类 (方向键与确定键全在根上判、确定键抬起才算与长按、落点 `TvNativeLanding` 挂着等排版与后备、停放、盖住); 列表框两种按键: 一行一项 (标题行 + 说明 + 签上面的几行 + 平签 + 提醒 + 列表, `tvNativeChooseMove`: 签上面那几行夹在标题行与签之间, 一行几颗胶囊里左右在胶囊间走、到头再到相邻的签, 上下落横着最近的那颗; 版本列表) 与勾选网格 (平签下画分隔线、网格上方几排控件、一句淡字、几列的网格照最多的签留高、分隔线、底部一句与按钮; `tvNativePickMove`: 网格往右是往前、往左是往回, 「全选」按上落选着的签、按下回刚才那一项, 最后一行按下就近, 按住只在本块里走; 改不了的项占着格子、焦点不落, 照格子位置走时跳过 (`tvNativeGridStep`: 上下落有能落的格的下一行里横着最近的那格), 一项都落不了时网格不进; 新落点在网格里时排版前先滚过去; 批量勾选、同系列、下载管理; 跳转格不带勾选框, 确认弹窗的作品列表); 挂进 Compose 的接线 `TvNativeListPanel` |
| `TvNativeOptionPanelView.kt` / `TvNativeOptionPanelHost.kt` / `TvNativeOptionNavigation.kt` / `TvNativeOptionRowView.kt` / `TvNativeOptionInfoView.kt` / `TvNativeOptionStyle.kt` | 选项框: 标题行 (右边「说明」) + 一项一行 (行名 + 一排控件, 组的小字标题; 放不下时只有行区竖着滚, 焦点到哪行整行露出来; 一行可以暂时用不了 `disabled`: 照常占地方、整行压淡、上下走跳过, 框不变形; 一颗勾选也可以改不了 `TvNativeCheck.locked`: 压淡、不聚焦、点了不报) + 说明区 (下面的对比卡照最高的那一行留高, 或右边一栏) + 下面一排 + 分隔线 + 底部一句与按钮; 给了留高的行 (`reserveRows`, 如另一个签的各行: 只量不画、不能聚焦、读屏看不见) 时行区至少它们排出来那么高, 换签不变高; 按键 `tvNativeOptionMove` (一排里左右到头不动、上下落那一行选中的那颗 `tvNativeOptionRowEntry`、跨块要新按下); 挂进 Compose 的接线 `TvNativeOptionPanel`。订阅弹窗、版本偏好用它 |
| `TvNativeDialogModel.kt` / `TvNativeDialogStyle.kt` / `TvNativePickStyle.kt` / `TvNativeDialogHeaderView.kt` / `TvNativeControlRowView.kt` / `TvNativeChipView.kt` / `TvNativeCheckView.kt` / `TvNativeNoteView.kt` / `TvNativeChoiceRowView.kt` / `TvNativeCheckItemView.kt` / `TvNativeCellItemView.kt` / `TvNativeChipRowView.kt` / `TvNativePanelGridView.kt` / `TvNativeSpinnerView.kt` / `TvNativeSelectOnFocus.kt` | 弹窗内容的数据 (控件、按钮、标题行、选项行、列表项、列表上方的几排、落点、事件) 与样子 (`rememberTvNativeDialogStyle`, 勾选网格另一份 `TvNativePickStyle`; 数值同订阅弹窗的 Compose 画法)、标题行、一排控件 (按 id 复用; 照剩下的宽收窄或横滚, 聚焦那颗滚进来离边留渐隐; 照给的宽排时 `TvNativeGap` 撑开、后面的靠右)、胶囊、勾选 (Checkable)、一段字 (可在字前转圈)、列表的一行 (节标题、一句话)、勾选网格的一项 (Checkable; 一般 / 紧凑 / 两行三种样子, 聚焦描主色边、走马灯照视觉效果的档位, 改不了的压淡、不能聚焦、点不动, 勾不勾照给的)、跳转网格的一项 (同勾选格的样子, 没有勾选框, 右边一段淡字, 正看着的铺浅主色)、 一行几颗胶囊 (左边定宽一栏名字与淡字, 右边一排胶囊横滚; 这一行不能聚焦, 焦点在胶囊上)、弹窗里的列表 (只画在框里、头尾渐隐、弹簧滚; 通知弹窗也用)、转圈、签停一下才换 |
| `TvNativeButtonView.kt` | 按钮与一排按钮 (一行横滚; 通知右栏的操作也用): 照 `TvNativeButtonSpec` 画 —— 没聚焦时描边、按了不做事 (照样能聚焦)、转圈 (宽不变)、危险操作的错误色、数字照两位留宽、按 id 报事件; 弹窗里的按钮同胶囊, 触屏上不拿焦点 |

页面与主壳:

| 文件 | 职责 |
|---|---|
| `ui/exploration/TvExplorationPage.kt` | 探索页大脑: 数据、hero 流水线、焦点簿记、返回分层; 几何 `tvExplorationWallLayout()` |
| `ui/exploration/TvExplorationNativeWall.kt` | 探索页接线: `TvExplorationNativeState`、列表项、两路 hero 内容、落点请求转发 |
| `ui/subject/collection/TvTabWallPage.kt` | 标签行 + 海报墙的骨架 (追番页、订阅页共用): 标签行 (原生 `TvNativeTabBarExtension`, 页面管选中、下键进哪里、长按排序, 原来标签行的位置留一块等高的空告诉它摆在哪)、新进本页恒落第一个标签、返回本页回上次那张卡、跨标签落点、返回分层、导航闸门、等条目离开本格的过渡、错误横幅 |
| `ui/subject/collection/TvCollectionPage.kt` | 追番页: 收藏数据、hero 媒体流水线、收藏菜单、标签顺序 |
| `ui/subject/collection/TvCollectionNativeGrid.kt` | 追番页网格的卡片与 hero 内容 |
| `ui/exploration/search/TvSearchNativeGrid.kt`、`ui/exploration/schedule/grid/TvScheduleGridPage.kt` | 搜索页、新番时间表的网格页接线 |
| `ui/downloads/TvSubscriptionsPage.kt` | 订阅页: 五格、卡片、播放键交给 `TvTabWallPage`, 每分钟重分 |
| `ui/downloads/TvSubscriptionDetailPage.kt` | 单独一页的订阅详情: 只有 hero 态的 `TvTabWallPage` (`heroOnly`), 内容同订阅页的订阅详情 |
| `ui/downloads/TvSubscribePage.kt` / `TvSubscribeHeroPanel.kt` / `TvSubscribePanelExtension.kt` / `TvSubscribeButtonRow.kt` / `TvSubscribePanelView.kt` | 一格的墙 (卡片、几何、冻结、长按菜单、hero 背景); 订阅详情的内容 (按钮与列表的动作、弹窗); 挂在网格上的扩展 (信息、按钮、统计、列表); 一排按钮的原生视图; 每集一行的原生列表 |
| `ui/downloads/TvSubscribeCards.kt` / `TvSubscribeHero.kt` / `TvSubscribeEpisodeRows.kt` / `TvSubscribePanelRows.kt` / `TvSubscribeHeroDialogs.kt` | 卡片的数据、分格与格内先后; hero 里的字与每集一行 (纯函数); 列表的行; hero 里各按钮的弹窗 (Compose) |
| `*WallPreview.kt` (探索 / 追番 / 搜索) | 「海报墙大小」里的预览页, 用同一套视图与几何 |
| `ui/main/TvMainScreenLayout.kt` | 主壳: 整屏底色、侧边栏、内容区焦点改道 |
| `ui/foundation/session/TvNavigationSideRail.kt` | 侧边栏、`buildTvRailItems`、`LocalTvRailEnter`、`TvNavigationRailDefaults` |
| `ui/foundation/tv/TvPosterWall.kt` | 海报墙常量、`TvPosterWallTone` |

## 测试

### 宿主测试 (纯函数)

`app/shared/ui-tv/src/commonTest/kotlin/ui/foundation/tv/nativeview/`: `TvNativeListNavigationTest` (列表框的按键走向、落点挑哪一项)、`TvNativePickNavigationTest` (勾选网格的列表框的按键走向: 网格里走一步落哪格、出不出去 (跳过改不了的格)、最后一行按下落哪头、各块之间、进网格落能落的格)、`TvNativeOptionNavigationTest` (选项框的按键走向、一行落哪一颗)、`TvNativeExploreListTest` (居中 / hero 停位、轮播上移、持焦行被删交给谁)、`TvNativeStripLeftIndexTest`、
`TvNativeGridStopsTest`、`TvNativeCardsTailTest`、`TvNativeGridColumnsTest`、`TvBackdropContrastTest`、`TvGalleryGridTargetTest`、`TvRevealScrollAmountTest`;
订阅页的 `ui/downloads/TvSubscribeTabsTest.kt` (分格、格内先后)、`TvSubscribeCardsTest.kt` (要处理的、回到卡片后落在哪)、`TvSubscribeHeroTest.kt` (hero 里的字、每集一行按确定做什么、换版本弹窗的先后)、`TvSubscribeVersionListRowsTest.kt` (版本列表排成原生列表的行与落点用的键) 、`TvSubscribeOptionPicksTest.kt` (选项框按了哪一颗, 版本偏好照 id 改设置)、`TvSubscribeDialogPicksTest.kt` (订阅弹窗的几行、按了哪一颗与按主按钮会怎样)、`TvSubscribeSeriesNamesTest.kt` (同系列胶囊上的短名) 与 `TvSubscribePickLandingTest.kt` (下载管理一打开落哪, 各项的 id 不相撞)。

```sh
./scripts/gradle-lock.sh :app:shared:ui-tv:testAndroidHostTest --tests "*TvNativeExploreListTest*"
```

### 设备测试

`app/shared/ui-tv/src/androidDeviceTest/kotlin/ui/foundation/tv/nativeview/`。`TvNativeTestHost` 起一个空 Activity, 把原生视图直接挂上去 (不经 Compose), 按键经 `Instrumentation` 注入。

| 测试 | 测什么 |
|---|---|
| `TvNativeRowWallNavigationTest` | 行式墙独立用 (没有顶部区域): 上下同列、首行按上、行缘出页、确定进 hero、首行下推到 hero 线、远跳回首卡、持焦行被删、从外面进来; hero 态上下键交页面、下面的行淡没 |
| `TvNativeWallExtensionTest` | 扩展挂在网格页与行式墙上: 量排与逐帧、进出 hero 态告诉扩展、扩展退出 hero 态、hero 态上下键与确认键先给扩展、焦点在扩展里时方向键给它、焦点进出与按住聚焦态、送回卡上; 网格墙不动的 hero 态 (墙原地淡没不平移、海报画聚焦那张、左右只换海报且跨行、两头不动、退出时焦点落在翻到的那张、墙淡回来) |
| `TvNativeTabBarExtensionTest` | 比页面宽的日期行 (每天一枚胶囊): 焦点在网格里时选中随字一起推进来 (海报墙跨天) 也滚到居中、只推选中也居中; 签上左右移焦点并报移动、焦点所在的签居中、按下进网格、首行按上回选中的签; 第一个签按左出页面, 从外面回来落回选中的签不落到卡上 |
| `ui/downloads/TvSubscribePanelNavigationTest` | 订阅页 (网格墙不动的 hero + 扩展): 按钮在卡片墙上拿不到焦点、进 hero 态焦点直接到按钮且当场放大好、墙淡没不平移且海报画那一部、上吞掉、左右按顺序跨行只换海报且退出落在翻到的那张、按钮两头停住与聚焦写名字、回卡再下落在上次那颗、按钮按下进列表、列表跳过说明、首行按上回按钮、不满的末行也能进、确定交页面 (按不了的没反应)、换内容焦点留位 (行键全换时焦点不离开列表)、退 hero 态焦点回卡 |
| `ui/downloads/TvSubscribePanelIconSwapFocusTest` | 订阅详情的列表认焦点所在的行按绑定时记下的行键 (不按适配器位置): 焦点在说明那行上, 同一帧里先换一份行首图标 (整张列表等着重排) 再推新那部的剧集, 焦点不掉出列表、落到新那部的入口行 (从新作通知跨格翻到剧集已读好的作品时就是这样); 一样的图标换了一份位图不算变 |
| `TvNativeGridPageHeroRestoreTest` | 网格页宿主 (Compose) 在 hero 态里离开页面、返回重建: 视图建好的同一帧卡上落焦点 (状态照视图记一次) 也回到 hero 态; 照常的与墙不动的 hero 态都测 |
| `ui/subject/collection/TvTabWallPageReturnHeroTest` | 标签页骨架离开页面、返回重新组合: 第一帧 hero 就是要恢复的那张卡, 焦点落回后还是它 |
| `TvNativeExploreNavigationTest` | 探索页: 轮播按钮 ↔ 首行、按需挪、行缘、确定两步、轮播翻页、远跳、从外面进来 |
| `TvNativeExploreFixedAnchorTest` | 钉死锚点版式: 进 hero、停靠、各行记位、行首出页、循环行与下标、下面的行压暗 |
| `TvNativeExploreHeroBlurTest` / `TvNativeGridPageHeroBlurTest` | hero 态模糊背景与点开对焦 (探索页 / 网格页) |
| `TvNativeGridPageNavigationTest` / `TvNativeGridNavigationTest` | 网格页跨标签 (停放焦点、连发不连跨); 网格的上下同列、行缘、远跳、hero 态 |
| `TvNativeGridPageWallFocusTest` / `TvNativeGridPageFocusFollowTest` / `TvNativeGridPageContentScrollTest` | 新番时间表的点开与长按对焦; 持焦格换作品补报聚焦; 顶栏跟着内容滚走 |
| `TvNativePosterConfirmTest` / `TvNativeExploreHeaderEmphasisTest` / `TvNativeExploreTouchTest` / `TvNativeGridPageTouchTest` | 没有 hero 态时确定直接交页面; 组标题跟着焦点全亮; 触屏点按与左右滑 |
| `TvNativeReturnFocusHoldTest` / `TvNativeCardFocusHoldTest` / `TvNativePosterStripRestoreTest` | 返回本页时要回的卡第一帧就是聚焦态 |
| `TvNativeHostFocusGateTest` / `TvNativeAmbientPauseTest` / `TvNativeFocusCuesTest` | 不在前台时焦点闸与跑马灯暂停; 高光、停手压暗、hero 态聚光 |
| `TvNativeBackdrop*Test` / `TvNativeWallBackdropViewTest` | 背景图换图、剧照升档、羽化、提前取色; 整屏背景的模糊层、清晰层、压暗 |
| `TvNativeHeroText*Test` / `TvNativeHeroRatingColorTest` / `TvNativeHeroTitleHandoffTest` | hero 文字: logo、vibrancy、评分颜色、标题交权 |
| `TvNativeCardBadgeTest` / `TvNativeCardLabelVibrancyTest` / `TvNativeCardProgressColorTest` / `TvNativeCoverDeferTest` / `TvNativeLerpColorTest` | 卡片角标、番名亮度、进度条; 连发延后解码; 颜色淡出不往黑里走 |
| `TvNativeListPanelChooseNavigationTest` | 列表框 (版本列表) 经 Compose 宿主挂上: 按住上停第一行、松开再按到签、再按到签上面的「自动」、再按到标题行的胶囊; 签上按住上停住; 条目左右到相邻的签、停一下才换、连按路过的不换、到头不动; 一行几颗胶囊里左右在胶囊间走、到头到相邻的签, 上下落横着最近的那颗, 按了与长按报胶囊的 id; 换批数据焦点留同键那行; 列表空时先落后备、行来了再落、按了键不再挪; 点开折叠落展开第一行; 确定键抬起才算与长按; 触屏不拿焦点、点了就做 |
| `TvNativeListPanelPickNavigationTest` / `TvNativeListPanelLockedPickTest` / `TvNativeCheckItemMarqueeTest` | 勾选网格的列表框 (批量勾选、同系列、下载管理) 经 Compose 宿主挂上: 第一行按上、最左按左到「全选」、按下回刚才那一项; 「全选」按上落选着的签、按右到主操作、按左不动; 签那一排最后一个按右到主操作; 最右按右到主操作、最后一行按下就近 (靠左到底下那一行的头), 按上回来 (网格滚过也回得来); 主操作按右、底下那一行的头按左不动; 按住只在本块里走; 换了一批后照位置进新的一批。改不了的项照样排出来、不能聚焦: 一打开落能勾的第一项 (在末尾也落得到), 走的时候跳过, 一项都勾不了时落「全选」、按下直接到主操作。网格一项放不下的名字聚焦时走马灯、移走截尾、流畅档不滚 |
| `TvNativeOptionPanelNavigationTest` / `TvNativeOptionInfoHeightTest` / `TvNativeControlRowScrollTest` / `TvSubscribeDialogHeightTest` | 选项框 (订阅弹窗、版本偏好) 经 Compose 宿主挂上: 一打开落主按钮; 一排里左右到头不动; 上下落那一行选中的那颗、跳过没有能选的行; 第一行与「说明」上下互通; 最后一行、下面一排、主按钮上下互通; 按住停在块的边上; 落点令牌; 触屏不拿焦点、勾选与选中写进读屏认的状态。对比卡第一帧就照最高的那一行留高、换行不变高。确认弹窗「已播出的 N 集」一行下载 / 不下载一样高, 版本偏好换签、「默认设置」两种样子弹窗一样高 (留高的行)。横滚的一排: 长名字截在最宽里、聚焦时整串排开, 按右每颗整颗滚进来 |
| `TvNativeRowNavigationTest` / `TvNativeMonogram*Test` / `TvNativeEpisodeRowTest` / `TvPeoplePreviewRows*Test` | 详情页与弹窗的原生行 |
| `TvFocusRailLeftEdgeTest` / `TvRailWallSelectionTest` / `TvNavigationSideRailEdgeKeysTest` / `TvHeaderActionFirstTest` / `TvRowEndKeysTest` | 标签行与侧边栏的边缘按键、胶囊行与海报墙的选中、Compose 与原生同页时的焦点边界 |

跑法 (共享测试设备先照 `AGENTS.md` 在登记表上登记):

```sh
# 测试名带空格, 测试 APK 按 minSdk 30 编
./scripts/gradle-lock.sh :app:shared:ui-tv:assembleAndroidDeviceTest -Pandroid.min.sdk=30
adb -s <设备> install -r -t app/shared/ui-tv/build/outputs/apk/androidTest/ui-tv-androidTest.apk
adb -s <设备> shell am instrument -w -r \
  -e runnerBuilder de.mannodermaus.junit5.AndroidJUnit5Builder \
  -e class me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeRowWallNavigationTest \
  me.him188.ani.app.tv.test/androidx.test.runner.AndroidJUnitRunner
```

- `-e runnerBuilder …` 不能省 (测试是 JUnit 5)。去掉 `-e class` 跑整包。
- 连着电视时不用 `connectedAndroidDeviceTest`: 它装到所有连着的设备上。
- 不少测试看动画的先后, 设备要开着系统动画 (测试断言 `ValueAnimator.areAnimatorsEnabled()`)。
- 测试名只用英文字母、数字、空格、`-` 和 `_`。
