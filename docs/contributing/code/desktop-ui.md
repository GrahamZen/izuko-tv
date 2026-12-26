# 电脑版界面

电脑版用平板这一套界面 (同 iPad): 页面与组件只有一份, 在 `app/shared/ui-tv`。
电脑版自己才有的东西 (外壳与导航、标签式播放与多窗口、窗口与全屏、Windows 用户档、数据库迁移) 写在电脑版那边;
鼠标与窗口要在共用组件上多画、多认的东西, 经 `LocalTvPointerUi` 的口子接上。

## 模块与源集

依赖方向: `app/desktop` → `app/shared/ui-tv` → `app/shared` (及各共享界面模块)。`app/shared` 不依赖 ui-tv,
所以 `app/shared/src/desktopMain` 里看不到平板的组件, 电脑版的界面代码写在 `app/shared/ui-tv/src/desktopMain`
(包名照旧用 `me.him188.ani.app.ui.pc`)。同一个模块里, 平板的 `internal` 组件可以直接调, 不用改成 `public`, 也不用挪文件。

ui-tv 的目标: android、`jvm("desktop")`、iOS (打开 `ani.enable.ios` 时)。源集:

| 源集 | 放什么 |
| --- | --- |
| `commonMain` | 页面与组件: 遥控器版、平板 / iPad、手机都在这里 |
| `androidMain` | 只有安卓才有的: 原生 View 画面 (卡片墙、横滑行、选源面板)、Web 控制台、性能诊断 |
| `skikoMain` | iOS 与电脑版共用的 `actual`: 安卓上是原生 View 的那些地方, 这里给 Compose 版 (文件名 `*.skiko.kt`) |
| `iosMain` / `desktopMain` | 要调系统的 `actual` (文件名 `*.ios.kt` / `*.desktop.kt`) |
| `commonTest` | 只测 `commonMain` 的代码: 它也编给电脑版 (CI 跑 `desktopTest`) |
| `androidHostTest` | 测 `androidMain` 的代码 (Web 控制台、原生 View 的排法、性能诊断等) |
| `desktopTest` | 电脑版的界面测试 (`runAniComposeUiTest`, 合成输入) |

改了 `skikoMain` 的, iOS 也跟着变, 要在 Mac 上编一次 iOS。

## 入口怎么装

照 iPad 的入口 (`AniIos.kt`): `InstallTvTouchPageVariants` 把平板这套装进各共享页面的插槽 (详情页、播放页、设置页、下载选源等),
并给 `LocalTvTouchInputEnabled = true`。电脑版在它的 `content` 里再套一层, 里层给的值盖过外层:

```kotlin
AniApp(uiBehavior = PcAniUiBehavior) {
    InstallTvTouchPageVariants(navigator) {
        CompositionLocalProvider(
            LocalTvPointerUi provides PcPointerUi,
            // 电脑版自己的外壳 (标签、侧栏、标题栏); 平板的侧边栏不画
            LocalMainScreenShellVariant provides PcShellVariant,
            LocalShellNavOverlay provides {},
        ) {
            AniAppContent(navigator)
        }
    }
}
```

- `PcPointerUi` 做成 `object` (见下一节); `LocalTvPointerUi` 是 `staticCompositionLocalOf`, 换实现会让下面整棵树重组。
- `uiBehavior`: `TvTouchAniUiBehavior` 是 iPad 的 (不自动装更新、保留播放会话、离开播放页缩成应用内小窗)。电脑版另给一份 `copy`, 按电脑版的更新方式与标签式播放定这几项。
- 窗口宽度小于 600dp 时 `isTouchPhone()` 为真 (触屏且窗口窄; 手机上恒为真), 整套换成手机的排法 (底部标签栏、面板从底下升起); 电脑版不换, 见文末「电脑版与平板不同的行为」。
- `InstallTvTouchPageVariants` 里挂的 iPhone 专用部分 (开屏盖层、系统顶栏、桌面快捷操作) 在电脑版上不画: 开屏盖层只在 `TouchPhoneLaunch.begin()` 调过时出现, 其余只认手机排法。

## TvPointerUi: 组件上给电脑版的口子

`app/shared/ui-tv/src/commonMain/kotlin/ui/foundation/tv/TvPointerUi.kt`。每个口子的默认实现就是平板现在的样子 (多数是什么都不做),
平板与 iPad 用 `TvPointerUi.Touch`。组件自己的排法 (尺寸、间距、数据) 只有一份, 口子只负责在同一个组件上多画、多认一样东西。

| 口子 | 调用处 | 平板 (默认) | 电脑版要放的 |
| --- | --- | --- | --- |
| `RowHeaderActions(row)` | 详情页各横滑行的标题行最右端 (`TvPadSectionHeader(row = …)`: 选集、角色、制作人员、关联作品); 播放页视频下面「选集」「系列」的标题行 | 无 | 宽窗口时的左右翻页 |
| `RowFooter(row)` | 上面每条横滑行的下面 | 无 | 窄窗口时的横向滚动条 |
| `rowModifier(row)` | 上面每条横滑行本身 | `Modifier` | 竖着的滚轮在行上横着滚 |
| `cardModifier()` | 详情页的选集卡、人物格、关联作品卡; 播放页的选集卡、系列卡 | `Modifier` | 手形光标与悬停 |
| `EpisodeCard(watched, onShowDetails, onToggleWatched, content)` | 详情页与播放页的选集卡外面 | 直接画 `content` (看详情是长按, 卡片自己认) | 右键菜单「分集详情」「标记看过 / 取消看过」; `onToggleWatched` 为 null 时没有后一项 |
| `detailsRailWidth` | 详情页左边那一栏的宽 (内容从它右边排, 横滑行往左出血到它底下) | `TV_PAD_DETAILS_RAIL_WIDTH` | 电脑版侧栏的宽 |
| `DetailsRail(onBack)` | 详情页左边那一栏 (宽 `detailsRailWidth`, 铺满高) | `TvDetailsSideRail` (栏顶是返回) | 电脑版的二级页侧栏 |
| `DetailsListOverlay(list)` | 详情页的列表上面, 铺满列表那一块 (手机排法时不调) | 无 | 右边的竖向滚动条 |
| `PlayerSplitHandle(onDrag)` | 播放页横屏分栏时视频与右栏之间那一条 (宽 `TABLET_SPLIT_HANDLE_WIDTH`) | 不画 | 拖动把手, 拖动时报水平位移 (像素, 往左为负 = 右栏变宽) |

分栏拖动: 没拖过时右栏宽按 `TABLET_SIDE_FRACTION` (35%), 夹在 `TABLET_SIDE_MIN_WIDTH` 与 `TABLET_SIDE_MAX_WIDTH` 之间;
拖过之后按拖到的比例, 夹在「`TABLET_SIDE_MIN_WIDTH` 与半屏取小」到 `TABLET_SIDE_DRAG_MAX_FRACTION` (46%) 之间,
比例用 `rememberSaveable` 记在播放页上。几何在 `tabletPlayerGeometry(…, sideWidthPx)`, 全屏时的右侧抽屉不受拖动影响。

「标记看过」: 播放页用 `rememberTabletEpisodeWatchedToggle(vm)` (失败时出加载错误的提示), 详情页用 `onSetCollectionType`; 两边已经接进 `EpisodeCard` 的 `onToggleWatched`。

### 加新口子

1. 共用组件里不写「是不是电脑版」的判断。要在组件上多画、多认一样东西时, 在 `TvPointerUi` 里加一个方法或属性, 默认实现保持平板现在的样子, 组件里留一行调用。
2. 平板的文件不挪出 ui-tv, 也不为电脑版拆开、复制; 电脑版要整块用的组件直接调。
3. 组件要电脑版给不同数值时 (如详情页左栏宽), 同样走口子的属性。
4. 口子的接线写 `desktopTest` 测试 (例: `TvPointerUiTest` 用一个假实现验证标题行把翻页放在自己的按钮后面); 分栏宽度的测试在 `TabletPlayerGeometryTest`。

## 原型里哪些换成平板组件

`feat/izuko-pc` 的原型 (`app/shared/src/desktopMain/kotlin/ui/pc`) 搬进 `app/shared/ui-tv/src/desktopMain/kotlin/ui/pc` 时:

- **详情页换成平板的**: `PcDetailsVariant`、`PcDetailsHeader`、`PcDetailsEpisodes`、`PcDetailsPeople`、`PcDetailsEpisodeDialog`。
  平板详情页由 `InstallTvTouchPageVariants` 装上; 原型里的行翻页、滚动条、右键菜单、悬停、侧栏、列表滚动条分别放进上表对应的口子。
- **播放页换成平板的**: `PcPlayerLayout` (及为它在 `app/shared` 加的 `EpisodeContentLayout`)、`PcPlayerShelf`、`PcPlayerRail`、`PcPlayerSources`、`PcPlayerInfo`、
  `PcDownloadPickers` 里的 `PcTabletSourceHost`。平板播放页 = `TvEpisodeScreenContent` 在触屏时换成的平板外框
  (`TabletPlayerFrame` 分栏 / 全屏, 视频下面 `TabletBelowVideo`, 右栏 `TabletSideColumn` 的选源、选集、评论、弹幕、详情面板); 拖动分栏走 `PlayerSplitHandle`。
- **原型为复用而把平板代码挪进 `app/shared` 的改动都不需要** (如 `TvPadHeaderLayout`、`TabletEpisodePanels`、`TabletSourceHost`、`TabletPlayerGeometry` 的搬家), 照现在的位置直接调。
- **电脑版独有, 留下**: `PcShell`、`PcNavigationRail`、`PcNavigator`、`PcAppContent` (外壳与导航); `PcPlaybackTabs`、`PcPlaybackTabBar`、`PcTabPlayback`、`PcPlaybackHost`、`PcPlaybackWindow` (标签式与多窗口播放);
  `PcProfileSwitch` (Windows 用户档)、`PcUiScale`; `app/desktop` 里的窗口、全屏、单实例、`WindowsProfiles`; `DesktopMigrations`、`PlaybackTabProgress`。
- **第二步再比**: 探索 / 追番 / 搜索 / 时间表 / 历史 (`PcExplore*`、`PcHero*`、`PcPoster*`、`PcCollection*`、`PcSearch*`、`PcScheduleVariant`、`PcHistory`、`PcPreview*`、`PcShelfDrag`、`PcTitleArtwork`)。
  这几页平板在 iOS 与电脑版上画的是 `skikoMain` 里的 Compose 版海报墙与横滑行; 先用 `InstallTvTouchPageVariants` 装上的, 对照原型找出差异, 再定哪些开口子。

## desktopMain 现在的实现

| 文件 | 电脑版上的行为 |
| --- | --- |
| `FeedbackPlatform.desktop.kt` / `FeedbackGzip.desktop.kt` | 反馈附的日志从 `DesktopContext.logsDir` 取, 用 `GZIPOutputStream` 压 |
| `TvOnboardingGate.desktop.kt` | 首次引导走没走完记在数据目录的 `tv_onboarding.done` |
| `TvInterfaceModeGate.desktop.kt` | 没有「换电视模式」 |
| `TvPlatformBits.desktop.kt` | 没有输入法弹起; 语言显示名用 `Locale`; 没有 Web 控制台 |
| `TouchPhoneWebConsolePage.desktop.kt` | 电视的 Web 控制台在浏览器里打开 |
| `TouchPhoneShare.desktop.kt` | 「分享」复制到剪贴板并提示 |
| `TouchPhoneNearbyTv.desktop.kt` | 本机名取 `COMPUTERNAME` / 主机名 |
| `TouchPhoneScheduleWeekStrip.desktop.kt` | 一周从哪天起按系统区域 |
| `TvSourceBadges.desktop.kt` | `deviceDecodesDolbyVision = false` (mpv 能不能解杜比视界没验过) |
| `CardMenuSurface.desktop.kt` | 没有系统的卡片菜单 (`null`) |
| `TabletAirPlayButton` / `TabletLandscapeLock` / `TabletRotateToFullScreen` | 不画 / 不做 |

`skikoMain` 里与 iOS 共用、在电脑版上缺的:

- `tvCanCacheMedia = false`: 播放页没有「缓存这一集」。电脑版要的话, 把这个 `actual` 从 `skikoMain` 分成 `iosMain` 与 `desktopMain` 两份。
- `rememberTvSeekPreview` 返回 `null`: 拖进度条没有预览图。
- `TvUserProfilePicker`: 不支持换用户档 (电脑版用 `PcProfileSwitch`)。

## 电脑版与平板不同的行为

换成平板组件时, 电脑版现有的行为照旧。下面几处平板的做法与电脑版不同, 电脑版保留自己的: 在 `TvPointerUi` 加口子 (默认 = 平板现状) 或在入口给自己的值, 平板不变。

- 窗口窄于 600dp: 平板这套会换成手机的排法 (见上文 `isTouchPhone()`), 电脑版不换。
- 播放会话: iPad 离开播放页后缩成应用内小窗接着放 (`retainPlaybackSession`); 电脑版用标签式与多窗口播放。
- 视频下面: 平板放评论卡, 电脑版放评论入口。
- 选源: 平板在右栏面板里, 电脑版是弹窗。
