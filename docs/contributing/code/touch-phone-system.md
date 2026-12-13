# 手机与 iPad 接系统的几处

触屏的手机 / 平板外壳里, 跟系统打交道的几样: 本机播放在锁屏与控制中心上的「正在播放」、桌面图标长按的快捷操作与从外面打开的链接、
追番页与时间表的下拉刷新、播放器的隔空播放 (AirPlay)、几处触感反馈。遥控电视时的系统控件见 `tv-remote.md`「系统媒体控件」。

## 代码地图

| 位置 | 职责 |
|---|---|
| `shared/.../ui/subject/episode/LocalNowPlaying.kt` | 根上的会话持有者 (`RetainedPlaybackSessionHolder`) 登记在这里, 给系统的「正在播放」用 |
| `application/src/iosMain/.../ios/IosLocalNowPlaying.kt` | iPhone / iPad 本机播放的锁屏与控制中心 |
| `ui-tv/.../ui/main/TouchPhoneDeepLinks.kt` | 从应用外面打开的地方: 认链接 (`parse`)、记着等主页起好再跳 (`TouchPhoneDeepLinkHost`, 挂在触屏外壳的根上) |
| `application/src/iosMain/.../ios/IosQuickActions.kt` | 桌面图标长按的快捷操作 (跟着播放记录换) 与 Swift 调的 `openIosUrl` |
| `app/ios/Animeko/iOSApp.swift` | `PhoneQuickActions`: 照 Kotlin 给的字建快捷操作; 场景代理 `QuickActionSceneDelegate`: 接快捷操作 (冷启动与开着时), 转成链接交给 `openIosUrl`; `onOpenURL` 同样交过去 |
| `ui-tv/.../ui/main/TouchPhonePullRefresh.kt` | 手机上列表页的下拉刷新 (追番页、新番时间表用) |
| `ui-tv/.../ui/subject/episode/tv/tablet/TabletAirPlayButton.kt` | 播放器右上角的隔空播放按钮 (iOS 是系统的 `AVRoutePickerView`, 安卓不画) |
| `app-platform/.../platform/PlatformPhoneSheets.kt` | iPhone 上系统画的半屏面板 (搜索筛选、追番标签排序): 接口与数据; Swift 实现 `PhoneSheetsHost` |

## 锁屏与控制中心 (本机播放)

根上的会话持有者建起来时登记进 `LocalNowPlaying`, 销毁时撤掉; iOS 这一头 (`startIosLocalNowPlaying`, 应用启动时开) 跟着持有者此刻的会话
(播放页、退出播放页后保留着的那一个, 换集就地换) 写系统的「正在播放」, 接系统的按钮。播放器 (AVPlayer) 自己在出声, 系统本来就把应用当作在播的那个, 不另放无声音频。

| 项 | 写什么 / 做什么 |
|---|---|
| 标题 | 番名 (会话记着的) |
| 第二行 | 「第 N 集」; 还不知道集号时空着 |
| 图 | 同遥控电视时那张: 这一集的 TMDB 剧照, 没有就整部的横图 (都只查本机缓存, 播放页、详情页会查进去); 两样都还没有时先放这部番的封面, 每 10 秒再查一次, 至多 4 次。经应用的网络客户端取 (每张最多等 15 秒); 同一部番换集时新图到之前留着上一张; NSFW 作品照本机设置, 不是「显示」就不放 |
| 进度、时长、倍速 | 照播放器; 系统按倍速往前推, 播放 / 暂停 / 时长变了当场写, 另外每 5 秒校一次 |
| 播放 / 暂停 (含耳机、车载的播放键) | 经持有者 (`setPlayingFromSystem`): 播放时同常驻条的播放键, 记一次 `resumeRequests`, 收起的会话出来, 不会被当成「不在眼前的播放」按回暂停 |
| 前后跳 | ±10 秒 |
| 拖进度条 | 跳到那里 |

不归这里的: 遥控电视的会话 (播放器是 `TvRemotePlayer`) 与有接着电视的播放器时 (`TvRemoteNowPlaying` 不为空) —— 那时系统控件跟着电视, 这里撤掉按钮、清掉「正在播放」。
没有会话 (关掉了小窗) 时同样撤掉。上一集 / 下一集不接 (系统在有前后跳的按钮时不画它们)。安卓没有本机播放的媒体通知。

## 桌面快捷操作与从外面打开

长按桌面上的 Izuko 图标出来的快捷操作 (`startIosQuickActions`, 跟着播放记录换, 每次最近一条变了就重设)。Kotlin 只给几行字, 快捷操作的对象由 Swift 建
(`IosQuickActionsHost`, iOSApp.swift 的 `PhoneQuickActions`): Kotlin/Native 直接建 `UIApplicationShortcutItem` 时偶尔拿到坏的参数, 冷启动时在主线程崩掉。

| 快捷操作 | 什么时候列 | 点了 |
|---|---|---|
| 「继续播放」, 副标题「番名 · 第 N 集」 | 有带番剧的播放记录时 | 进最近那一条的那一集 (同常驻条上的那一条) |
| 「搜索」 | 一直 | 切到搜索标签 |

系统把点了的快捷操作交给场景代理 (冷启动时在 `configurationForConnecting` 的 `options.shortcutItem` 里, 开着时在 `performActionFor`),
转成 `ani://shortcut/<类型>` 交给 `openIosUrl`。`onOpenURL` 收到的链接也交给它。

`TouchPhoneDeepLinks.parse` 认的链接:

| 链接 | 去哪 |
|---|---|
| `ani://shortcut/search`、`ani://shortcut/continue` | 上表 |
| `https://bgm.tv/subject/<编号>` (也认 `bangumi.tv`、`chii.in`, 前面带 `www.`、后面带路径 / 查询 / 锚点的) 与 `ani://subject/<编号>` | 这部的详情页 |
| 别的 | 不认 (`openUrl` 返回 false) |

认出来的先记着 (后来的顶替先到还没跳的), 根上的 `TouchPhoneDeepLinkHost` 等导航栈里有主页 (不在首次引导、选人页上) 再跳: 冷启动时链接比界面先到也行。
「继续播放」时没有播放记录 (被删光了) 就停在首页。

## 下拉刷新

手机上 (`isTouchPhone`) 的追番页与新番时间表 (首页那份接在轮播的拉过头上, 见 `TvExplorationPhoneRefresh`): 列表停在最上面时往下拉, 顶上出转圈,
拉过触发距离时轻震一下, 这时松手就刷新, 没拉够松手弹回去。刷的是这一页本来的「刷新本页」(动作面板那颗, 见 `TvPageRefreshHandler`):

| 页面 | 刷什么 | 什么时候收 |
|---|---|---|
| 追番 | 重拉选中的分类 (「追更」是同步在看与想看两类) | 列表重拉完 |
| 新番时间表 | 重拉整张时间表 | 时间表不再是占位 |

至少转 0.8 秒 (太快收回像是没刷), 最多转 10 秒 (刷新接着在后台做)。转圈画在页面顶上正中 (时间表在标题那一行下面)。不是手机时都不加。

## 隔空播放 (AirPlay)

iPhone / iPad 播放器右上角那一组里, 投屏 (「播放到电视」) 左边: 系统的选设备按钮, 点了出系统的设备列表, 选了 Apple TV 等设备画面就投过去,
按钮跟着投没投换颜色 (投着时是主题色), 都是系统管。遥控电视时不放 (画面本来就在电视上)。安卓不画。

经本机代理播的资源 (网盘多连接、改写过的 HLS) 地址是这台设备上的 127.0.0.1, 投过去的设备取不到, 放不了; 系统不让应用挑哪些能投, 照样列。

## 系统的半屏面板

iPhone 上搜索的筛选、追番标签的排序 iOS 15 起由系统画 (半屏 sheet, 两档高度、顶上拖动条, 排序时拖起来的抬起与震动是系统的), 有没有系统底栏都一样
(`PhoneSheetsHost` 在建 Compose 页面之前装好, 从窗口的根视图控制器弹出来); 开着时点外面只关面板 (见 `PhoneSheetShield`)。
安卓手机与 iOS 15 以前的 iPhone 用 Compose 照着画同一份内容 (`TouchPhoneFilterSheetPanel` 与排序面板的 Compose 版)。

## 海报卡拖到常驻条

iPhone (系统画底栏时, iOS 26 起) 按住海报卡拖起来, 拖到常驻条上松手 = 在后台播这一部, 人留在这一页 (`PhoneCardDropTarget` 接, 交给 `PhoneCardMenuSource.dropOnAccessory`):

| 时候 | 怎样 |
|---|---|
| 拖到常驻条上方 | 常驻条里那一行放大一点、垫一层主题色, 写「松手在后台播放「番名」」, 轻震一下; 拖走了回到原来那两行 |
| 松手 | 卡片缩进常驻条左边那张图的位置; 播哪一集同卡片菜单的「播放」 (看了一半的接着播, 否则下一集没看的), 已经在播别的直接换成这一部; 开着「播放到电视」时是电视播 |
| 开播了 | 轻震一下, 常驻条随后变成这一部 (正在准备 → 正在播放) |
| 没有能播的集 | 常驻条左右晃一下并提示「这部还没有能播的集」 |

只认应用里拖起来的卡 (拖动项带着 `PhoneCardDrag`); 拖到别处、别的 App 照旧是这部的链接。常驻条收起成小条时同样接得住。
安卓手机与 iOS 26 以前的 iPhone 的常驻条是 Compose 画的, 不接。长按菜单最上面一排是 播放、下载 (进这一部的缓存页)、分享。

## 顶栏按钮、点按与开关照 iOS

手机上不是电视版的页 (上游的播放记录、下载、某一部的缓存、下载详情、人物与角色、编辑数据源, 以及触屏设置) 的顶栏按钮统一由 ui-foundation 的 `TouchTopBar.kt` 接:
页面把左边那一颗 (返回, 或多选时的「退出」) 与右边几颗当数据交上来 (`TouchTopBarLeading` / `TouchTopBarActions`, 原来的写法留作不是手机时的画法), 只有前台那一页登记得上。

| 形态 | 怎么画 |
|---|---|
| iPhone iOS 26 起 | 系统顶栏画成液态玻璃 (`TouchPhoneNativeTopBarHost` 照 `TouchTopBarItems` 推过去; 返回键长按照旧列出往回的几页); 图标照 Material 图标名字换成 SF Symbols (`sfSymbolOf`), 表里没有的那颗页面自己画 |
| 安卓手机、iOS 26 以前的 iPhone | 同底栏的玻璃圆钮 (`TouchPhoneGlassTopBarStyle`, 38 的圆、44 的点按区), 灰着的变淡 |
| 电视、平板 | 照原来的 Material 按钮 |

返回键都经 `BackNavigationIconButton`, 不用每页改; 右边的按钮要页面改成登记的写法 (播放记录、下载页、某一部的缓存页、触屏设置已改)。
整屏的页 (播放页、授权、首次引导、Web 控制台) 顶上没有这一行; 详情页、时间表、通知、各标签最上面一页各有自己的那一套。

点按: 手机上各层配色 (`TouchPhoneTheme`、`TvDetailsTheme`) 与上游的页 (`ProvideTouchUpstreamUi`) 里, 默认的点按效果 (列表行、设置项这类直接用 clickable 的) 换成
`TouchRowHighlight` (按下整行垫灰、松手淡掉, 同 iOS 的列表; 见 `TouchPhonePressStyle`); Material 的按钮、卡片自带的水波纹不动。开关在手机上是 `TouchSwitch` (iOS 的绿底白圆钮), 别处是 Material 的。

## 触感反馈

| 时机 | 震法 |
|---|---|
| 下拉刷新拉过触发距离 (往回推再拉过去再震) | 手势过阈值 (`GestureThresholdActivate`) |
| 常驻条左右滑翻到另一条播放记录 | 选择变化: 系统画的常驻条 `UISelectionFeedbackGenerator`, Compose 画的 (安卓、iOS 26 以前) `SegmentTick` |
| 再点已选中的标签、页面滚回顶上 (只在外壳里收一份, 不随列表数震几下; 点状态栏回顶不震) | `SegmentTick` |

长按卡片出菜单、长按复制地址这些本来就有的照旧 (系统菜单自带)。
