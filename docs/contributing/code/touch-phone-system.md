# 手机与 iPad 接系统的几处

触屏的手机 / 平板外壳里, 跟系统打交道的几样: 本机播放在锁屏与控制中心上的「正在播放」、桌面图标长按的快捷操作与从外面打开的链接、
追番页与时间表的下拉刷新、播放器的隔空播放 (AirPlay)、几处触感反馈。遥控电视时的系统控件见 `tv-remote.md`「系统媒体控件」。

## 代码地图

| 位置 | 职责 |
|---|---|
| `shared/.../ui/subject/episode/LocalNowPlaying.kt` | 根上的会话持有者 (`RetainedPlaybackSessionHolder`) 登记在这里, 给系统的「正在播放」用 |
| `application/src/iosMain/.../ios/IosLocalNowPlaying.kt` | iPhone / iPad 本机播放的锁屏与控制中心 |
| `application/src/iosMain/.../ios/IosNowPlayingControls.kt` | 锁屏与控制中心的公共部分 (系统的 MPNowPlayingInfoCenter / MPRemoteCommandCenter): 本机播放与遥控电视都经它, 只给写什么、按钮按下去做什么; 同一时刻只有一个在用 |
| `app-data/.../domain/nowplaying/NowPlayingImage.kt` | 系统「正在播放」控件上那张图的下载 (本机播放、遥控电视、安卓的媒体通知共用) |
| `ui-tv/.../ui/main/TouchPhoneDeepLinks.kt` | 从应用外面打开的地方: 认链接 (`parse`)、记着等主页起好再跳 (`TouchPhoneDeepLinkHost`, 挂在触屏外壳的根上) |
| `application/src/iosMain/.../ios/IosQuickActions.kt` | 桌面图标长按的快捷操作 (跟着播放记录换) 与 Swift 调的 `openIosUrl`、`openIosDrop` |
| `app/ios/Animeko/ExternalLinks.swift` | 接住别的 App 拖进来的链接与文字 (`ExternalLinkDrop`), 读剪贴板里的链接 (`CopiedLinkReader`) |
| `app/android/src/izukoTv/kotlin/tv/SharedLinkIntents.kt` | 安卓的系统分享菜单里选了 Izuko 时打开分享来的链接 |
| `ui-tv/.../ui/main/TouchCopiedLinkHost.kt` | 回到应用时提示打开剪贴板里新复制的 Bangumi 链接; 安卓的剪贴板在同名的 `.android.kt` |
| `app/ios/Animeko/iOSApp.swift` | `PhoneQuickActions`: 照 Kotlin 给的字建快捷操作; 场景代理 `QuickActionSceneDelegate`: 接快捷操作 (冷启动与开着时), 转成链接交给 `openIosUrl`; `onOpenURL` 同样交过去 |
| `ui-tv/.../ui/main/TouchPhonePullRefresh.kt` | 手机上新番时间表的下拉刷新 |
| `ui-tv/.../ui/main/TouchPhoneWallRefresh.kt` | 手机上追番页的下拉刷新: 页面 (`TvTabWallPage`) 说刷什么, 共用的网格 (`TvWallGridPage`) 每个分类各起一份, 手感与转圈用 `TouchListPullRefresh` |
| `ui-tv/.../ui/subject/episode/tv/tablet/TabletAirPlayButton.kt` | 播放器右上角的隔空播放按钮 (iOS 是系统的 `AVRoutePickerView`, 安卓不画) |
| `ui-tv/.../ui/subject/episode/tv/tablet/TabletVideoEnhancementButton.kt` | 播放器右上角的画质增强开关 (手机、平板共用); iOS 的渲染在 `app/ios/Animeko/EnhancedPlayerView.swift` |
| `app-platform/.../platform/PlatformPhoneSheets.kt` | iPhone 上系统画的半屏面板 (搜索筛选、追番标签排序): 接口与数据; Swift 实现 `PhoneSheetsHost`, 两个面板的弹出、收起、点外面算取消共用 `PhoneSheetPresenter` |
| `app-platform/.../platform/PlatformToast.kt`、`ui-foundation/.../widgets/PlatformToaster.kt` | iPhone 与 iPad 上系统样子的提示 (顶部胶囊): 接口与把它当 Toaster 用的那一层; Swift 实现在 `app/ios/Animeko/PhoneToast.swift` (`PhoneToastHost` 与胶囊 `PhoneToastPill`), 见「提示」 |
| `ui-foundation/src/skikoMain/.../layout/BoundedLayers.skiko.kt` | iOS 上弹窗、菜单、底部面板每一层的大小上限与缩放, 见「弹出层照页面的窗口」 |
| `application/src/iosMain/.../ios/IosDataEraser.kt`、`ui-settings-catalog/.../tv/EraseAllDataItem.kt` | 「调试」里的「清除所有数据」(只有 iOS, 系统没有「清除数据」): 记下来并请用户重开, 下次启动在打开任何文件之前清空沙盒与本机偏好；只留 debug 包的调试控制台地址 (`debug-console.txt`)。Bangumi 的令牌不撤 (见 [设置备份](settings-backup.md)「登录信息」) |
| `ui-foundation/.../ui/foundation/tv/TouchPhone.kt`、`.../layout/PageWindow.kt` | 是不是手机的排法 (`isTouchPhone`; 手机一直是, 横过来也是, 见下文「手机不出平板的排法」)、窗口竖没竖着 (`isTouchPhoneUpright`) 与页面那一层的窗口 (`pageWindow`) 在装配根上算一次 (`pageLayoutValues`, 放进根上的 CompositionLocalProvider), 弹窗、弹层里照它, 不重算: iOS 上弹窗那一层自己的窗口尺寸跟页面的对不上 (iPad 分屏时), 重算的话页面是手机的排法、弹窗却按平板排; 弹窗照页面的像素: 弹窗那一层的 density 可能跟页面的不一样 (`layerDensity()`: iOS 上就是页面的; 安卓上是窗口本身的, 在设置里调着界面缩放时差一截), 页面里算好的 dp 要按它折 (如底部弹层的最大宽 `AniBottomSheetDefaults.sheetMaxWidth`), `pageWindow()` 在弹窗里调时按那一层的 density 折; 窗口尺寸或 density 对不上时 `PageWindow` 记一行 |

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

**退到后台被系统停下的, 回来接着播。** 设置「切换到其他应用时」选了小窗时, 退到后台不按暂停 (进了系统小窗接着放); 拉下通知中心或锁屏时系统小窗不会起来,
系统把带画面的播放器停下, 回到前台也不会自己接着播。`watchPausesByGoingToBackground` (`BackgroundSystemPause.kt`) 认出这一下 (退到后台前后那一小段里停的、系统小窗没开着),
记在会话宿主的账上, 回到前台接着播。之后在锁屏或控制中心上按了暂停的账作废, 回来照旧停着。

**系统小窗开、收期间应用里的视频图层没有画面是正常的。** `IosVideoLayerWake` 看到时钟在走而图层 3 秒没出帧会暂停、原地 seek 再播放 (拨一下会清掉缓冲, 所以要等久一点); 应用不在最前或画面由系统小窗接走时
(`IosSystemPictureInPicture`: 从小窗要开到收完) 不算, 否则开小窗与回到应用时都会看到播放与暂停来回跳。

**系统小窗开着时换视频, 小窗留着。** 缓冲卡死后原地重开、地址过期、换源都要先清空播放器再装新的, 而播放器里一没有视频系统就当场关掉小窗
(同一轮主队列里马上装上新的也关; 直接从旧的换成新的才不关, 新的加载不出来也没事)。`PlayerSession.loadMedia` 停下旧的之前与装好 (没装成、被取消) 之后经 `PlayerMediaSwap` 说一声,
`IosPictureInPictureHold` 在这中间把小窗那块图层接到一个临时的播放器上, 里面是永远在加载的视频 (小窗里是系统的转圈; 空的或加载失败的都顶不住), 同时申请一段后台时间。
小窗开着时 `PlaybackStartGate` 照放行, 装好接着播。换集不顶: 下一集要先找资源, 不知道要等多久。

## 桌面快捷操作与从外面打开

长按桌面上的 Izuko 图标出来的快捷操作 (`startIosQuickActions`, 跟随常驻条第一页的目标，剧名或集号补齐时同步更新)。Kotlin 只给几行字, 快捷操作的对象由 Swift 建
(`IosQuickActionsHost`, iOSApp.swift 的 `PhoneQuickActions`): Kotlin/Native 直接建 `UIApplicationShortcutItem` 时偶尔拿到坏的参数, 冷启动时在主线程崩掉。

| 快捷操作 | 什么时候列 | 点了 |
|---|---|---|
| 「继续播放」, 副标题「番名 · 第 N 集」 | 有保留播放会话或可播目标时 | 有会话就回到它，否则打开常驻条的续播集或已播出的下一集。没有目标时回首页 (手机切到首页标签, iPad 回首页) |
| 「搜索」 | 一直 | 手机切到搜索标签; iPad 没有那排标签, 同侧边栏的「搜索」推进搜索页, 下面开着的页面不动 |

系统把点了的快捷操作交给场景代理 (冷启动时在 `configurationForConnecting` 的 `options.shortcutItem` 里, 开着时在 `performActionFor`),
转成 `ani://shortcut/<类型>` 交给 `openIosUrl`。`onOpenURL` 收到的链接也交给它。

`TouchPhoneDeepLinks.parse` 认的链接:

| 链接 | 去哪 |
|---|---|
| `ani://shortcut/search`、`ani://shortcut/continue` | 上表 |
| `https://bgm.tv/subject/<编号>` (也认 `bangumi.tv`、`chii.in` 与应用知道的镜像, 前面带 `www.`、后面带路径 / 查询 / 锚点的) 与 `ani://subject/<编号>` | 这部的详情页 |
| 同样写法的 `character/<编号>`、`person/<编号>` | 角色、人物的介绍页 |
| 同样写法的 `ep/<编号>` | 播放页的这一集。链接里没有条目编号, 跳之前向 Bangumi 查一次 (`openLinkedEpisode`): 超过 0.8 秒提示正在打开, 没有这一集或查不成时提示, 停在原来的页面 |
| 别的 | 不认 (`openUrl` 返回 false) |

认出来的先记着 (后来的顶替先到还没跳的), 根上的 `TouchPhoneDeepLinkHost` 等导航栈里有主页 (不在首次引导、选人页上) 再跳: 冷启动时链接比界面先到也行。

镜像照网络设置里那一份认 (内置的、更新来的清单与用户自己填的, 经 `BangumiEndpointProvider.canonicalUrl` 换回原站)。别的网站一律不认: 豆瓣的条目链接也是 `/subject/<编号>`。

**搜索框。** 触屏的搜索框里粘贴进来的字带着 Bangumi 链接时直接打开 (`openPastedLink`), 框里留着原来的词; 一个字一个字打出来的在提交搜索时打开。电视不认。

**剪贴板。** 在别的应用复制 Bangumi 链接后回到应用, 弹一条「打开《作品名》」(单集「打开《作品名》的这一集」, 角色与人物「打开「名字」」, 查不到名字时「打开复制的 Bangumi 链接」; 安卓上写成「已复制《作品名》的链接」与按钮「打开」), 点了才跳 (`TouchCopiedLinkHost`)。同一次复制只提示一次, 重开应用也算; 应用自己复制的不提示。

| | 安卓 | iOS |
|---|---|---|
| 设置「识别复制的 Bangumi 链接」 | 默认开 | 默认关 |
| 读内容时系统的反应 | 安卓 12 起在屏底弹一句已读取剪贴板 (应用关不掉), 我们的提示让开它 | iOS 16 起问允不允许粘贴 |
| 读之前先看 | 安卓 12 起系统标着内容里有没有链接, 没有就不读 | 系统认不认为里面有网址, 没有就不读; 有网址但不是 Bangumi 的也会问 |
| 应用自己复制的怎么认 | 在前台时剪贴板变了 | 离开应用那一刻的次数 |

**系统分享菜单 (安卓)。** 别的应用分享文字时菜单里列出 Izuko (`izukoTv/AndroidManifest.xml` 的 `ACTION_SEND`), 选了就打开文字里第一个认得的链接, 没有时提示一句 (`SharedLinkIntents.kt`)。
冷启动时的那一个 Intent 记在 Activity 记录里, 系统重建 Activity、从最近任务重开时再交来的不处理。iOS 的分享菜单里没有 Izuko: 要另做一个分享扩展 (单独签名、多占一个 App ID), 而且系统没有给扩展打开主应用的正式接口。

**从别的 App 拖进来。** iPad 分屏时把旁边 App 里的 Bangumi 链接拖到 Izuko 的页面上松手, iPhone 上按住链接、另一只手切到 Izuko 再松手, 就打开对应的页面 (`ExternalLinkDrop` → `openIosDrop` → `TouchPhoneDeepLinks.openReceived`)。
拖着的可以是链接, 也可以是一段带链接的文字, 打开其中第一个认得的。松手之前系统不给看拖的是什么, 所以链接与文字都接, 没有认得的就提示一句。
一个视图上只挂一个接收拖放的: iOS 26 起的 iPhone 页面上是 `ExternalLinkDropTarget`; iPad 与更早的 iPhone 上由接海报卡的 `ComposeCardDropTarget` 一起接。应用里拖起来的海报卡也带着链接, 按「是不是应用里起的拖动」分开。
弹窗开着时接不到 (Compose 的弹窗画在另一个视图里, 盖住了页面)。

点开到点的提醒 (系统通知) 用同一个等法 (`awaitTouchMain`): 应用没在运行时, 点开的那条也比导航栈先到。
「继续播放」等待触屏端确认播放目标后再消费请求。等待期间切换布局会由新的界面继续处理，后来的链接可以替换尚未执行的请求。没有可播目标时就停在首页。

## 下拉刷新

手机上 (`isTouchPhone`) 的追番页与新番时间表 (首页那份接在轮播的拉过头上, 见 `TvExplorationPhoneRefresh`): 列表停在最上面时往下拉, 顶上出转圈,
拉过触发距离时轻震一下, 这时松手就刷新, 没拉够松手弹回去。追番页同订阅、通知那几页 (`TouchListPullRefresh`): 海报跟着手指往下走, 标签行下面让出来的那一截出圈, 只有一两部的分类 (不满一屏) 也能拉 (`touchListShortPull`);
时间表是盖一个圈在上面, 列表不动 (`TouchPhonePullRefresh`)。刷的是这一页本来的「刷新本页」(动作面板那颗, 见 `TvPageRefreshHandler`):

| 页面 | 刷什么 | 什么时候收 |
|---|---|---|
| 追番 | 重拉选中的分类 | 列表重拉完 |
| 新番时间表 | 重拉整张时间表 | 时间表不再是占位 |

至少转 0.8 秒 (太快收回像是没刷), 最多转 10 秒 (刷新接着在后台做)。时间表的转圈画在标题那一行下面正中。不是手机时都不加。

## 隔空播放 (AirPlay)

iPhone / iPad 播放器右上角那一组里, 投屏 (「播放到电视」) 左边: 系统的选设备按钮, 点了出系统的设备列表, 选了 Apple TV 等设备画面就投过去,
按钮跟着投没投换颜色 (投着时是主题色), 都是系统管。遥控电视时不放 (画面本来就在电视上)。安卓不画。
它是叠在 Compose 画面上面的原生视图, 不受控制条整层透明度影响: 控制条淡入淡出时照 `TabletControlsVisibility` 给的不透明度 (`LocalTabletControlsAlpha`) 自己设。

经本机代理播的资源 (网盘多连接、改写过的 HLS) 地址是这台设备上的 127.0.0.1, 投过去的设备取不到, 放不了; 系统不让应用挑哪些能投, 照样列。

## 播放器里的画质增强

右上角「画质增强」一颗, 位置同电脑版播放器: 手机竖屏是 字幕 / 音轨 · 小窗 · 画质增强 · ⋮, 全屏与平板 (小窗在底下那一排) 是 字幕 / 音轨 · 画质增强 · ⋮。
点开选 性能优先 / 最高质量 / 关闭, 当场换; 开着时图标是主题色。只管这一次播放, 每次进播放页照设置里的「默认画质增强模式」开始。

iOS 15 以下没有要用的系统接口, 按钮与设置里那一项都不出; 遥控电视时也不出。iPhone / iPad 上开不起来 (例如选着视频自带的字幕) 就退回原画,
是点这颗开的会提示一句, 进页时按默认档位自动开的不提示。安卓上设备算不过来时自己关掉、写回设置并提示 (见 `VideoEnhancementFallback`)。

## 系统的半屏面板

iPhone 上搜索的筛选、追番标签的排序 iOS 15 起由系统画 (半屏 sheet, 两档高度、顶上拖动条, 排序时拖起来的抬起与震动是系统的), 有没有系统底栏都一样
(`PhoneSheetsHost` 在建 Compose 页面之前装好, 从窗口的根视图控制器弹出来); 开着时点外面只关面板 (`PhoneSheetShield`: 透明挡板放进窗口, 插在这次弹出的那一层正下方 —— 不压暗的半屏面板把面板外面的点按直接放给后面, 放进它的容器里接不到, 放在应用根视图 (SwiftUI 宿主) 上也接不到; 从长按菜单里点出来的面板系统要等菜单收起才弹, 挡板每 50 毫秒再看一次、至多等一秒半; 面板不在了就撤。长按卡片的「分享」面板同样盖, 盖上与点到各记一行日志 `share-shield` / `share-shield-tap`)。
安卓手机与 iOS 15 以前的 iPhone 用 Compose 照着画同一份内容 (`TouchPhoneFilterSheetPanel` 与排序面板的 Compose 版)。

## 提示 (toast)

**安卓手机与平板。** 提示都用 Material 的 Snackbar (`SnackbarToaster` 在根上当 `LocalToaster`, `SnackbarToastHost` 画): 显示 4 秒, 带按钮的、字多的 10 秒, 新的来了旧的淡出。
位置照 Material: 手机在底部正中、标签栏与正在播放条上面; 平板在左下、侧边栏右边 —— 平板的底部正中是系统自己的提示 (读了别处复制的内容时一定弹一条, 应用关不掉)。键盘开着时在键盘上面。
每条单独一层窗口, 弹窗、面板开着时也在它们上面; 窗口不拿焦点, 别处的点按照常。应用不在屏幕上或在画中画里时交给系统 Toast (没有按钮)。电视用系统 Toast。

iPhone 与 iPad 上应用里的提示交给系统样子的顶部胶囊 (iPhone 底下是标签栏与常驻条, 画在底部会被盖住; iPad 跟着一样, 照系统的习惯): 从灵动岛 / 刘海下面带回弹滑下来, iOS 26 起是系统的液态玻璃 (`UIGlassEffect`, 同系统底栏, 按住有系统的反馈),
更早是系统的毛玻璃加一圈很淡的描边与投影 (都跟窗口的深浅色), 中间一到三行字 (副标题字号、半粗, 跟系统字号设置), 带点按动作的 (如后台播放出了问题、点了回到播放页) 末尾一个 ›。
`PhoneToastHost` 在建 Compose 页面之前设好 (`platformToast`), 根上见它在就用 `PlatformToaster` 当 `LocalToaster`, 应用各处照旧调 `toast` / `toastWithAction`。
`toastWithAction` 带两种写法: 整条可点的 (iPhone、iPad、电脑)「打开《作品名》」, 带按钮的 (安卓)「已复制《作品名》的链接」+「打开」。

| 情况 | 做法 |
|---|---|
| 没在显示时来一条 | 滑下来, 显示 2.5~6 秒 (按字数: 1.5 秒 + 每字 0.08 秒) 后收回去 |
| 正显示着又来一条 | 原地淡入换字、重新计时, 不再滑一次 |
| 点了带动作的 | 先收起再做那个动作 |
| 点了不带动作的 | 收起 |
| 往上一划 | 提前收起 |
| 读屏开着 | 出现时把字念出来 |
| Compose 视图还不在窗口里 (启动最早那一下) | 这条不显示 |

胶囊画在 Compose 视图所在窗口的最上面 (iPad 分屏、台前调度时是 Izuko 那个窗口的顶上): 盖住页面、Compose 弹窗与系统底栏, 只有胶囊本身接点按。安卓照旧是系统 Toast。

## 海报卡拖到常驻条

iPhone (系统画底栏时, iOS 26 起) 按住海报卡拖起来, 拖到常驻条上松手 = 在后台播这一部, 人留在这一页 (`PhoneCardDropTarget` 接, 交给 `PhoneCardMenuSource.dropOnAccessory`):

| 时候 | 怎样 |
|---|---|
| 拖到常驻条上方 | 常驻条里那一行放大一点、垫一层主题色, 写「松手在后台播放「番名」」, 轻震一下; 拖走了回到原来那两行 |
| 松手 | 卡片缩进常驻条左边那张图的位置; 播哪一集同卡片菜单的「播放」 (看了一半的接着播, 否则下一集没看的), 已经在播别的直接换成这一部; 开着「播放到电视」时是电视播 |
| 开播了 | 轻震一下, 常驻条随后变成这一部 (正在准备 → 正在播放) |
| 没有能播的集 | 常驻条左右晃一下并提示「这部还没有能播的集」 |

只认应用里拖起来的卡 (拖动项带着 `PhoneCardDrag`); 拖到别处、别的 App 照旧是这部的链接。常驻条收起成小条时同样接得住。
系统的拖放挂在整个 Compose 视图上, 按住半秒就先把触摸收走 (之后才问拖什么): 手指按下时不在登记了的卡上 (`PhoneCardMenuSource.hasCardAt`; 海报卡、轮播、角色与制作人员那一格), 这一下就关掉拖放,
评论、选集卡这些 Compose 自己认的长按才接得到。
iOS 26 以前的 iPhone 与 iPad 窄窗口里的手机布局, 常驻条是 Compose 画的, 同样接得住 (落点见下面「Compose 画的落点」), 悬在上面时的样子同上 (淡主题色、放大一点、写提示),
松手后卡片缩进左边那张图。安卓上没有系统的拖放菜单, 不接。长按菜单最上面一排是 播放、下载 (进这一部的缓存页)、分享。

按位置找卡 (`cardAt` / `hasCardAt` / `menuButtonAt`) 时先看框, 再看这一点按下去交不交得到这张卡 (`PlacedInWindow.receivesTouchAt`): 当场问 Compose 分派触摸用的那套判断,
点按落到谁身上长按就认谁。盖在卡片上面的东西 (底栏、常驻条、顶栏的玻璃按钮、侧边栏、通知横幅、应用内小窗…) 只要接手指就不会抬起底下的卡, **不用登记**。
系统问这一句比 Compose 收到触摸还早 (手指按下、`hitTest` 时), 所以不能等触摸事件, 只能当场问。
- 自己画底、里面放几颗按钮的浮层挂 `Modifier.blockTouchBelow()` (同 Material 的 `Surface`), 按在按钮之间的缝里也不落到底下 (点按、长按都是): 手机的玻璃 (`touchPhoneGlass`)、
  顶栏的玻璃 (`tvGlassBackground`)、侧边栏那一列。
- 首页的轮播画在卡片列表底下, 点它的那一下先交给列表, 所以登记时给的是列表 (`TvCarouselCardMenuEntry` 的 `list`)。

**按着轮播时它不换。** 轮播一直是登记着的同一块, 翻页只换内容; 长按这一下, 菜单与预览、拖出去的图与链接、拖到侧边栏播的那一部各在不同时刻来问它是哪一部。
所以手指按在轮播上就停住 (`TvCarouselTouchHold`, 两套 Compose 轮播都用, 安卓平板的原生轮播没有长按菜单, 不用): 按着不自动翻页, 停在手指落下时屏上看到的那一部。
自动翻页当场换了是哪一部, 画面随后才换过去 (iPad 600 ms 淡入, 手机整排滑过去): 画面换到一半之前按下就退回上一部 (iPad 上画面当场换回去, 手机上滑回去),
过了一半留在新的一部。菜单开着、拖着时由 `TvWallCardSystemMenu.lifted` 接着停。Swift 那边拖动用的图按「同一块且同一部」认, 不拿上一次长按画的图。

长按抬起后的预览是一个公共组件 (Swift 的 `PhoneCardPreviewController`: 图、标题、原名、一行信息、评分、简介), 写什么由登记的那一块给 (`CardPreview`, 登记用 `TvWallCardSystemMenuEntry`):

| 那一块 | 一开始写 | 预览出来后补上 | 菜单 / 拖放 |
|---|---|---|---|
| 海报卡、轮播 (一部番) | 卡上的标题、那行小字、封面 | 查条目: 原名、季度与连载、评分、简介、大图 | 有 (收藏、播放、下载、分享; 拖出链接, 拖到常驻条 / 侧边栏后台播) |
| iPad 与 iPhone 详情页的角色 (`TvPadPeopleSection`, 见 `TvPadPeoplePreview.kt`) | 名字、「主角 · CV 某某」、大图 (按比例铺满时贴着上边裁, `PhoneCardMenu.coverTopAligned`: 多是全身立绘, 头在上面; 番的封面、制作人员的照片居中裁) | 原名 (那一格上就有)、简介 (只问 `/p1/characters/{id}` 一次; `[mask]` 盖着的几段写成 ████, 见 `BBCodeSummary`) | 菜单只有分享; 拖出去是它在 Bangumi 上的链接 (`bgm.tv/character/…`), 不带落点标记 (`PhoneCardMenu.isSubject` 为 false), 常驻条与侧边栏不接 |
| iPad 与 iPhone 详情页的制作人员 | 名字、职位、大图 | 原名、简介 (只问 `/p1/persons/{id}` 一次) | 同上 (链接 `bgm.tv/person/…`) |

一部番的条目信息先到、分集后到（见 [条目与分集分开到](subjects.md#条目与分集分开到)）时，预览先填条目信息，分集到了再补全「看到第几话」；至多等 30 秒，晚到的照样填进开着的预览。

点预览都同点那一块 (角色、制作人员进各自的页); 电视的详情页不接。登记了的那一块自己不认长按, 点按等系统的结果 (`TvWallCardSystemMenu.deferClick`)。
菜单只有分享那一项时照普通的一行排 (不排成图标在上的那一排)。
「分享」弹系统的分享面板, 分享的是那一页在 Bangumi 上的链接 (`PhoneCardShareItem`, 不是一段字): 面板顶上出链接预览 (标题是名字, 图是预览取过的封面 / 头像,
没有就用卡片的快照), 「拷贝」拷的是链接, 多出「添加到阅读列表」这类只有链接才有的项, 邮件的主题写名字; 外加「在 Safari 中打开」(`PhoneOpenInSafariActivity`:
系统不给别的应用这一项, 自己加, 文案 `touch_phone_card_open_in_safari` 随卡片交过去)。拖出去带三样: 链接、链接的名字 (`public.url-name`, 同 Safari 拖出的链接,
备忘录、提醒事项、邮件里照名字显示)、只收文字的地方用的「名字 链接」。

### Compose 画的落点

Compose 画的、接得住卡片的地方 (iPad 的侧边栏、Compose 画的常驻条) 共用 `CardDropTargets` (ui-tv): 各处调 `rememberCardDropTarget` 登记自己那一块
(接得住的范围、松手后卡片缩到哪), 卡片悬在上面时拿到提示语自己画。iOS 上接拖放的是挂在整个 Compose 视图上的 `ComposeCardDropTarget` (`ContentView.swift`),
每挪一下按位置问 `PhoneCardMenuSource.dropPointAt`, 在落点上才接、报 `onDropHover`, 松手后卡片缩到问来的那一点。系统画的常驻条 (iOS 26 起的 iPhone) 是原生的 `PhoneCardDropTarget`,
两边取拖着的是哪张卡都用 `PhoneCardDrag.of`。

## 手机上小窗与底栏

离开播放页缩下来的应用内小窗 (`TouchMiniPlayerHost`, 摆法与手势在 `MiniPlayerFrame`) 在手机上停在底下时有两档:

| 小窗停在 | 怎样 |
|---|---|
| 底栏上面 (默认) | 离底栏顶边 16dp; 底栏收起成一排、展开成两排时跟着滑下去、滑上来; 没有底栏的页在安全区里 |
| 盖着底栏 | 往下拖过底栏上面那一档松手, 停到与底栏底边齐; 往上拖一点回到底栏上面。记着这一档, 收起再出来还在; 键盘开着时停在键盘上面 |
| 从上面往下甩 | 只到底栏上面, 不会一甩就盖住标签 |

底栏此刻占的地方由外壳 (`TouchPhoneChromeHost`) 写进 `TouchPhoneBarArea` (ui-foundation): Compose 画的底栏照收没收起算, 系统画的由 Swift 量常驻条的顶边报回来
(`PlatformPhoneTabBarListener.onBarHeightChanged`)。小窗经 `AboveTouchPhoneBar` 画在 Compose 底栏后面, 才盖得住它; 系统画的底栏叠在整个 Compose 画面上面,
iPhone 上小窗另外放进一个不拿焦点的弹层 (`MiniPlayerFrame` 的 `aboveNativeBar`), 小窗范围以外的点按照样落到页面与底栏上
(`PopupTouchBounds`: 弹层里有原生的视频视图, 每挪一下 Compose 就把弹层接触摸的范围重设成整屏, 由紧挨在它上面的一层按小窗此刻的框放行)。

## 再点一下底栏里已选中的标签

| 当时停在 | 点了之后 |
|---|---|
| 标签里推进来的页 (详情等) | 退回这个标签的最上面一页 (`TouchPhoneTabStacks.select`) |
| 首页、追番、订阅、下载的最上面一页 | 滚回顶上; 「订阅」已经在顶上时刷新一次, 照拉下来刷新的样子出圈 |
| 「搜索」的最上面一页 | 开始打字 (同 Apple Music): 搜索框里的词全选、键盘弹出, 直接打就换掉 (`TouchPhoneSearchReselectEffect`)。停在结果上时结果留在下面, 字改了才换成候选。点状态栏仍是把结果滚回顶上 |

手机的搜索框 (`TouchPhoneSearchBar`) 在搜索页一层, 下面是候选还是搜索结果都是同一个, 换过去时焦点与键盘不断; 电视与平板的在各自的面板里, 不经它:

- 点框直接出键盘, 光标在末尾; 从别的标签点「搜索」只是换标签, 不弹键盘。
- 停在结果上点进去或全选, 结果都留着; 打字或点清除钮改了字, 下面才换成候选 (清空了是搜索历史)。没改字按键盘上的搜索键只收起键盘。
- 收起键盘、返回键、滑动结果、点开一张卡都算不打字了, 焦点当场交回框上 (中间没有焦点的话, 结果态会把列表滚回上次那张卡)。
- 打字的那一块是 `TouchPhoneSearchEditor` (Compose 的 `BasicTextField`): 选中的字两头带拖柄, 全选出来的也带 (同系统的搜索框); 没在打字时长的词末尾省略。
  触屏界面的根上每次按下都把输入模式请求成 Keyboard (`tvTouchKeyboardMode`, iOS 上也一样), 输入框拿到焦点时照它就不画拖柄, 所以这里自己给一个恒为触摸的。
- 安卓的底栏自己认下每次点按: 不认的话根上的「点空白处收起键盘」(`clearFocusOnUnhandledTap`) 会先清掉焦点, 选中的字与键盘闪一下。

## 平板上滚回顶上

| 点哪里 | 做什么 |
|---|---|
| 侧边栏里当前这一页那一项 (iPad 与安卓平板) | 滚回顶上; 海报墙停在简介 (hero 态) 时先退出简介。页面在侧边栏左上角给了「返回」(`TvShellBack`) 时改为退回那一层。「订阅」滚的是右栏正看着的那一份, 已经在顶上时刷新一次, 同手机的底栏 (`TouchSubscriptionsScrollToTopEffect`) |
| iPad 的状态栏 | 滚回顶上 |
| 安卓平板屏幕最上面 24 dp (海报墙除外) | 同 iPad 的状态栏: 平板的状态栏恒藏, 那一条归应用, 由应用自己认 (`TouchTopEdgeTap.kt`) |

页面只接一处: `TouchPhoneStatusBarScrollToTop` 同时收状态栏的信号 (`TouchPhoneStatusBar`) 与侧边栏的信号 (`TouchSidebarReselect`), 两样要分开做的给 `onReselect`。
安卓平板的海报墙是原生视图, 由宿主 (`TvExplorationNativeWall`、`TvNativeGridPageHost`) 把侧边栏的信号转给视图的 `scrollToTop`: hero 态先退回卡片墙, 焦点停放, 再滚。海报墙不认屏幕最上面那一条: 往下滚之后那里都是海报, 点了照常打开。

安卓平板最上面那一条挂两处:

- 整个应用的内容上 (`rememberTouchTopEdgeTap`): 只认没有别人要的点按, 点到那里的按钮照常是点按钮。
- 滚动时会铺到那一条底下的列表上 (`rememberTouchTopEdgeTapOverList`: 作品详情): 抢在卡片前面认, 点在滚到那里的卡片上也是回顶, 不打开卡片; 盖在列表上面的按钮不归列表。

安卓手机没有这一条: 状态栏一直显示, 点它的事件系统不给应用, 也没有接口可用 (到 SDK 37)。

## 平板海报墙停在原处

追番、搜索、新番时间表的海报墙, 点开作品再返回、换标签再换回来, 都停在手指滚到的地方 (可以在两行之间, 点过的那张也可以已经滚出屏外); 没看过的标签从头排。

- iPad (Compose 版): 存第一张露出的卡与它滑出去的像素 (`TvWallGridPage`)。
- 安卓平板 (原生网格): 存选中的那张与它的顶在网格里的位置 (`TvNativeGridPageView.savedOffsets`)。触屏上网格是「按需挪」的滚动方式, leanback 按这种方式排版时不看选中哪张, 重建后从头排;
  所以换上来时先按「对齐」从那张排起, 排好的同一次布局里挪到存着的位置再换回「按需挪」 (`TvNativeGridView.placeAt`)。电视恒为「对齐」, 不走这一段。
  墙不动的时候卡片会换内容 (返回后那一部的资料刷新、翻到下一页): 按格只报有变化的那几张 (`TvNativeGridView.submitCards`), 屏上的行留在原位;
  整份通知会让 leanback 从屏外那一行起重排, 墙就往上跳。换了一批内容 (换标签、换筛选) 时键不同, 整个网格新建, 从头排。
  设备测试 `TvNativeGridPageTouchRestoreTest`。

## 右滑返回

iOS 上左边缘右滑、页面上任意一处往右拖 (`rememberContentSwipeBack`) 都是返回, 默认由页面导航退回上一页。页面或面板自己还有一层可退时先退那一层,
要在那一层写明接手势 (`BackHandler` 只接返回键; 安卓的返回手势本来就经它):

| 那一层 | 用什么 | 有哪些 |
|---|---|---|
| 页面里的 | `BackHandlerWithGesture` | 全部订阅的多选、应用内 Web 控制台里点进去的页、首次引导的检测网络、海报墙点开的简介 (iPad)、通知的说明、播放记录与下载的多选、设置的下一层 |
| 播放页的 | `TabletPlayerBackKeys.GestureHandler` | 全屏抽屉、全屏、下面 (或右边) 打开的面板, 一次退一层, 同安卓的返回键; 都没有时离开播放页 |
| 面板弹窗里往里翻了一页的 | `AniPanelInnerBackHandler` | 「电视」面板的通知、头像面板的「网络」、搜索筛选的选项、动态里评论的整楼、网盘与 WebDAV 选文件夹时的上一层。不关整个面板; 面板里任意一处往右拖也算, 停在第一页时往右拖什么都不做 |

自己画着「←」、关掉就是退一步的弹窗 (`onDismissRequest` 里先退一层的那些, 如详情页「查看全部」、存储引导、订阅引导) 不用另写: 手势走的是弹窗自己的关闭。
面板里翻页的样子用 `TouchPanelPages` (往里从右边推进来, 退回从左边回来)。

## iPad 的侧边栏

iPad 上主页 (首页 / 追番 / 下载) 的侧边栏能展开出文字 (`TvTouchSidebar`, 只在 iPad 上开, 见 `tvTouchSidebarEnabled`; 安卓平板与电视照旧是一列图标):

| 样子 | 怎样 |
|---|---|
| 展开 (默认) | 还是电视版那一列图标, 每个图标右边写出文字 (头像旁是昵称, 同电视版聚焦时的样子), 不压遮罩、不垫面板、不标当前页; 字至多 96dp 宽, 再长截成省略号。页面往右让开这一列 (176dp; `tvShellRailInset` 经 `LocalTvRailInset` / `LocalShellContentStartInset` 交给各页) |
| 收起 | 电视版那列图标 (原样), 页面照收起的宽让 |
| 页面跟着让 | 首页轮播与海报墙顶上那块的文字起点跟着右移、宽度跟着收: 右缘不伸进右上角横图不透明的那部分 (图左缘羽化到 35% 处才不透明, `TvPadHeroLayer`), 字不压到图上。过渡途中文字一开始就照过渡完的起点与页宽排 (`tvRailInsetPending` = 过渡完的让位宽 − 此刻的, 主页经 `LocalTvRailInsetTarget` 给出终点), 换行与截断当场是最终的样子, 只有位置跟着挪 (同 iOS: 排版一次排到终态, 动画只动位置); 收起时字块比此刻能放的宽, 过渡那一下右缘会压到图上一点 |
| 海报墙跟着让 | 一排几张恒照收起时的宽定 (`tvRailInsetCollapsed`): 首页的行本来就横着滑, 卡片大小不变、整行右移 (`tvExplorationWallContentWidth`); 追番页这类铺满整排的网格张数不变、卡宽跟着过渡连续缩放 (`tvGridPageWallGrid`), 过渡途中不会重新分行 |
| 「订阅」 | 一直列着 (`touchSubscriptionsInRail`), 角上是已播没看的集数 (`rememberTouchSubscriptionsRailCount`), 点进去见 [iPad 的订阅页](#ipad-的订阅页) |
| 切换 | 左上角一颗按钮 (同 iOS 返回的圆形半透明底, 字形是边栏符号, 位置同返回, 展开收起时不动), 记在设置里 (`ThemeSettings.tabletSidebarExpanded`)。展开 / 收起照 iOS 默认的平滑弹簧 (`tvSidebarSpring`: 不回弹, 响应 0.4 秒) 过渡: 页面让开的宽跟着过去, 文字淡入、从左边滑进来 12dp (收起时反过来, 淡出完才撤); 遥控器聚焦展开照旧当场出字 |
| 「全部订阅」 | 侧边栏同主页, 原样不动 (头像、条目、左上角的按钮, 展开着就还展开着; `TvMainSidebarPage`): 列表连同它自己的导航栏从侧边栏右边排起, 点条目先退回主页再切过去 |
| 别的推进来的页 (搜索、详情) | 一律只有图标: 进这些页时文字当场撤, 不淡出 (那一页按收起的样子排, 淡出的字会压在滑进来的页上; 同 iOS 推页时藏起的标签栏跟着页面走), 回到主页时文字从没有淡入, 跟着主页回来 (文字的过渡按前台那一页重新开始, 见 `TvNavigationRailColumn` 的 `labelsPage`); 左上角的返回是页面的, 跟着页面走 |
| 页面里没有侧边栏的 (播放页、设置等) | 淡出 |

整个应用只有一份侧边栏, 由外壳画在各页之上、应用级浮层 (小窗等) 之下 (`TvShellSidebarHost`, 经 `LocalShellNavOverlay` 挂在 AniAppContent 的导航之上):
换页、返回、右滑时它不动, 只有页面在动 (同 iPadOS)。各页照旧调 `TvNavigationSideRail`, iPad 上那里只登记这一页要它显示什么 (`RegisterTvShellSidebar`),
外壳画前台那一页登记的; 换页那一刻中间空着的一两帧照旧画上一份。

iPad 上海报卡拖到侧边栏上松手同样是在后台播这一部 (落点见上面「Compose 画的落点」; iPad 窄窗口里是手机布局, 拖到常驻条上):

| 时候 | 怎样 |
|---|---|
| 拖着卡片离左缘 160dp 以内 (展开着时是写着文字的那一列以内) | 侧边栏临时展开 (不写设置, 文字同样弹簧过渡), 后面垫一块同宽的玻璃面板 (176dp 连同四周 8dp 的空, 一圈细描边): 底下是糊开的主页 (半径 30dp; 主页整页挂着 `rememberTvSidebarBackdropSource`, 面板在各页之上另起的那一层里, 糊得到主页又不会糊到自己), 垫一层 tvOS 中档材质颜色的六成透明底; 没有可糊的 (推进来的页上) 时同应用的玻璃弹窗 (接近实底的中性底色), 盖在页面上面 (页面不动, 拖动中重排会让手指下的卡片跳走); 落点变成展开的那一列, 手指还在里面就一直展开着 |
| 悬在上面 | 面板底部写主题色的 ▶ 与「松手在后台播放「番名」」 |
| 拖出去 / 拖完 / 作罢 | 面板淡出, 侧边栏回到原来的样子 (收起的收回去) |
| 松手 | 卡片缩进面板中线、手指那一高度; 播哪一集同 iPhone |
| 开播了 | 侧边栏多出「正在播放」, 右下角出应用内小窗 (收起过的也回来) |
| 没有能播的集 | 提示「这部还没有能播的集」 |

面板离屏幕左缘有一截, 不用拖到屏幕边上: 拖到屏幕边并停住是系统的分屏 (拖着的卡片带着 Bangumi 链接, 系统提供用浏览器分屏打开)。
只有前台那一页的侧边栏认 (被盖住的页上的还在组合里, 框停在原处)。
卡片与侧边栏的框按窗口本身的 density 换成点 (`LocalWindowDensity`, 不乘界面缩放): 界面缩放不是 100% 时, 用 `LocalDensity` 换出的位置按缩放比例偏。

## iPad 的订阅页

侧边栏「订阅」(`TouchSubscriptionsPadPage`), 照哔哩哔哩平板版的动态: 顶上一行, 下面两栏各滚各的; 整块在整个屏幕上居中, 会压到侧边栏时才挨着它 (`padFeedStart`), 横屏上侧边栏展开收起时多半不用挪。

| 部分 | 怎样 |
|---|---|
| 顶上一行 | 「共订阅 N 部，连载中 M 部」与一句说明; 右边「全部订阅 >」。一部都没订时整页只在正中说怎么订 |
| 左栏 | 第一行「全部动态」(写几集没看), 下面订着的作品一部一行, 最近播出新集的在前: 圆头像 (有没看的集时带点)、名字、下一集什么时候。选着的那一行与右栏的卡片同色, 连成一片。长按出系统的预览与菜单, 点预览进详情页 |
| 右栏 | 手机那一页的动态 (`rememberTouchFeedCard`, 卡片、操作面板、评论与手机共用), 一集一条, 点「看过」才拿掉。选了一部时只剩它的集, 顶上多一条名字与下一集 (点了进作品); 没有要看的集时写一句, 给「查看作品」 (同手机点头像升起的面板) |
| 宽 | `padFeedColumns`: 合起来至多 912dp, 左栏约四分之一、不窄于 200dp; 右栏不到 340dp (分屏很窄) 时换成手机那一页。分不分两栏照侧边栏过渡完的宽定, 过渡途中只缩放 |
| 字号与头像 | 照哔哩哔哩平板版的截图量 (单位 pt): 左栏名字 12、头像 40, 卡片的番名 15、时间 12、头像 40 同手机, 集名与简介都是 15 / 行距 22 (手机 17 / 28, 见 `FeedTextSize`); 时间、说明与卡片底下那一排是正文色六成。整页按窗口本身的 density 画 (`LocalWindowDensity`), 不乘界面缩放 |

「全部订阅」与 iPhone 是同一页系统的列表 (`TouchSubscriptionListNative` → Swift 的 `SubscriptionListPage`: 搜索、多选后批量取消、左右滑、长按预览), 铺满侧边栏右边整块, 两边是系统的边距 (同搜索框);
底色由外壳给 (`setPageBackground`, 同应用里别的卡片页的 `tvPosterWallBackground()`); iPad 上封面与字比 iPhone 小一档 (封面 40, 番名 15、第二行 13、组名 17、页尾 12);
顶上一行的「连载中」与它的「连载中」一组数法相同 (没完结的都算)。

### 安卓平板

安卓平板照设置「订阅方式」用哪一套 (`TabletSubscriptionsPage`, 判断在 `tabletSubscriptionsLayout`; 产品设计 [subscription-design.md](media/subscription-design.md) 4a「安卓平板的播出提醒」):
「播出提醒」是上面这一页, 「跟踪版本」是电视的海报墙。设置还没读出来时哪一套都不画。侧边栏「订阅」总列, 数字跟着换 (`rememberTvSubscribeRailCount`)。

| 部分 | 选着「播出提醒」时怎样 |
|---|---|
| 「全部订阅」 | `TouchSubscriptionListPage` 用 Compose 画的那一份 (同安卓手机), 列表至多 720dp 宽、居中 |
| 订阅 | 走 `TvSubscribeFlow` (一按就订), 连同系列的新作通知一起 (`FollowSeriesMode.WhenBasic`, 应用起来时由 `formFactorFollowSeries` 设) |
| 取消订阅 | 动态的 ⋯、「全部订阅」左滑与 ⋯ 经 `rememberTouchUnsubscribe`, 多选经 `TvSubscribeFlow.unsubscribeAll`: 照「操作前确认 · 取消订阅」出电视那套确认 (`TvUnsubscribeConfirmDialog`), 几部只确认一次; 确认里不问新作通知 (系列一部不剩时自己关) |
| 提醒 | 通知中心发 (`TvSystemNotices`); 手机那种定时通知不排 |

分屏拉到很窄时界面照手机排, 「订阅方式」与提醒照旧是平板的: `TouchSubscriptionReminderHost` 里切回基础订阅、排定时通知那几样只在只有基础订阅的设备上做 (`basicSubscriptionsOnly`), 这些设备的设置里也不列「订阅方式」。折叠屏 (`isFoldableDevice`) 合上时照手机排, 但不切回基础订阅: 展开时是平板, 「跟踪版本」是在那边选的。安卓手机在设置里从电视界面切回平板界面时, 有打开了自动下载的订阅就在确认框里写明会关掉几部 (`switchInterfaceMode`)。

追番页长按标签开盖在页面上的「自定义标签顺序」(见 `TvAdjustWindows`), 「完成」或左边缘右滑回到打开它的那一页;
这类窗口在触屏上铺到系统栏底下 (`decorFitsSystemWindows = false`、`usePlatformInsets = false`), 与底下的页面一样满屏。

## 触屏的底色

手机与平板用同一套底色；电视另有一套（照 Apple TV）。都在 `AniSurfacePalette`，用到的地方从 `LocalAniSurfacePalette` 取，不各自写死颜色。

浅色与「纯黑」照 iOS 的系统色（`AniSurfacePalette.Touch`；iOS 的深色模式只有纯黑底这一种）。「深色背景」选「深色」时照安卓的 Material 3（`AniSurfacePalette.touchMaterial`）：取应用主题配色里规定的那几档，深浅固定，色调随主题色；iPhone 与 iPad 上也是这样。两份由 `rememberTouchSurfacePalette` 选。

| 地方 | 浅色 | 纯黑 | 深色（括号里是默认主题色的值） |
|---|---|---|---|
| 页面（首页、追番、搜索、下载、设置、详情页的底） | 白 | 跟外壳（纯黑） | surface（#141218） |
| 页面上的小块（封面占位、设置右栏） | #F2F2F7 | #1C1C1E | surfaceContainer（#211F26） |
| 按下 | #E5E5EA | #2C2C2E | surfaceContainerHigh（#2B2930） |
| 顶栏的标签与日期胶囊 | #E5E5EA 底，选中黑底白字 | 半透明深灰，选中半透明浅灰（与电视同一档，见 `tvGlassColors`） | 同左 |
| 分组列表那一类页（订阅、通知、账号、「电视」、网页控制台） | #F2F2F7 底加白色的行 | 外壳的底加 #1C1C1E 的行 | surface 底加 surfaceContainer 的行 |
| 弹窗与面板 | 白底，里面的块 #F2F2F7 | #1C1C1E 底，里面的块 #2C2C2E | surfaceContainerHigh 底，里面的块 surfaceContainerHighest（#36343B） |

- `TouchTheme` 在装配根上把整个应用换成这一套；分组列表那一类页再套 `TouchGroupedTheme`。
- 平板的侧边栏没有自己的底，浮在页面上：首页的大图与海报一直铺到它底下。
- 开屏的底色同页面底：安卓 12 起在 `launch_splash_themes.xml`（白、纯黑、#141218 三份，由 `LaunchSplash` 照当前主题告诉系统；系统画它时应用还没起来，跟不了主题色）；iOS 在 `LaunchBackground.colorset`，只能跟着系统的深浅，没有「深色」那一档。改页面底时两处一起改，不然打开时会闪一下。安卓第一次打开时还没告诉过系统，按清单主题画：手机竖屏、系统是浅色时是浅色的页面底（`values-port-notnight-v31`，改底色时一起改），其余是纯黑。

## 设置里的主题选择

没选过深色模式时，手机、平板与电脑跟随系统（「自动」），电视是深色：Android TV 的系统配置恒为浅色，用户也改不了，跟随系统永远是浅色（`hasSystemDarkMode`）。首次引导的「颜色」也看它：能跟随系统的给自动、浅色、深色，电视只给深色、浅色。默认值不写进设置文件，所以改默认值时没选过的人会跟着变。

触屏的设置页与电视画的是同一份清单（`TvSettingsEntries`）。清单里的单选默认点进去一层再选；给了 `panel`（`TvChoicePanel`）的，触屏页在那一行就地画出全部选项（`TouchChoicePanels.kt`），点了的写法与进一层后点它相同。电视页不看 `panel`。

| 设置 | 触屏上的样子 |
|---|---|
| 深色模式 | 浅色、深色、自动三张配色预览图；窄屏上一起缩窄，每张都看得到。预览图的底色取触屏实际用的那几档。电视是单独一项，四档（多一档纯黑） |
| 深色背景（选了「深色」或「自动」才列，电视没有） | 深色、纯黑两个分段按钮，写的是 `useBlackBackground`，两种模式共用；换模式不改它 |
| 调色板 | 一片色块；正在用动态取色时变淡，点一个就换成它 |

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

点按: 手机上, 各层配色 (`TouchTheme`、`TvDetailsTheme`) 与上游的页 (`ProvideTouchUpstreamUi`) 里, 默认的点按效果 (列表行、设置项这类直接用 clickable 的) 换成
`TouchRowHighlight` (按下整行垫灰、松手淡掉, 同 iOS 的列表; 见 `TouchPhonePressStyle`); Material 的按钮、卡片自带的水波纹不动。开关在手机上是 `TouchSwitch` (iOS 的绿底白圆钮), 别处是 Material 的。

## 触感反馈

| 时机 | 震法 |
|---|---|
| 下拉刷新拉过触发距离 (往回推再拉过去再震) | 手势过阈值 (`GestureThresholdActivate`) |
| 常驻条左右滑翻到另一条播放记录 | 选择变化: 系统画的常驻条 `UISelectionFeedbackGenerator`, Compose 画的 (安卓、iOS 26 以前) `SegmentTick` |
| 再点已选中的标签、页面滚回顶上 (只在外壳里收一份, 不随列表数震几下; 点状态栏回顶不震) | `SegmentTick` |

长按卡片出菜单、长按复制地址这些本来就有的照旧 (系统菜单自带)。

## 弹出层照页面的窗口

iOS 上 Compose 给每个弹窗、菜单、底部面板单独一层，这一层要等系统排过版才知道自己多大。在那之前画了一帧（转屏；已经有一层开着时又从页面开一层），里面的内容就按不限宽高去量，能滚的（`verticalScroll`、列表、网格）收到无限大会抛异常，整个应用退出。

`ProvideBoundedLayers` 装在 iOS 的界面根上（`MainViewController`），接住 Compose 开新层的入口，把无限的那一边换成页面窗口的大小，有尺寸时原样往里传。菜单、弹窗、第三方组件自己弹的、弹窗里再开的都经过它，写界面时不用自己限。界面缩放也在这里接：缩放乘在页面的 `LocalDensity` 上，每一层里的 density 会回到窗口本身的，这里换成页面的，弹窗、菜单里的字与页面一样大，调了立刻跟着变。安卓上每个弹窗是单独的窗口，缩放落在 Activity 的 `densityDpi` 上（见 `UiScaleApplier`），不经过这里；那一份 Configuration 里连屏幕的方向与尺寸也在，转屏、分屏后由 `updateScaledConfiguration` 照系统给的重算，不然弹窗还按启动时的方向量。

iPad 首次安装时界面缩放定成 120%（`applyInitialPadUiScale`，设置里照实显示）：页面沿用电视的字号，100% 下比别的 iPad 应用小一圈。

它用到 Compose 的内部接口 `LocalComposeSceneContext`，升级 Compose 后编译不过时照新的接；行为由 `BoundedLayersTest` 验证。

## 手机不出平板的排法

`isTouchPhone` 看设备（`isPhoneDevice`：iPhone 的机型；安卓触屏、最短边窄于 600dp 且屏幕天生是竖的，把谎报触摸屏的电视盒子排除在外，见 `PhoneFormFactor`），不看窗口多宽：播放页全屏横过来宽过 600dp、界面缩放调小后竖着也宽过 600dp，外壳、配色、页面栈都照手机的，进出全屏不换。平板、iPad 分屏成窄窗口（不到 600dp）时也照手机排。规则是纯函数 `TouchPhoneLayout.of`。

靠竖着的窗口才放得下的写法照 `isTouchPhoneUpright`：面板从底下升起（`AniCenteredPanelDialog`、`AniBottomSheetDefaults`、`forTouchPhone`）、「一起看」的两栏改上下排。手机横着时高只有三四百 dp，这些照平板的从中间出来。

从底下升起的面板（`AniPhoneBottomPanel`）让出手势条与键盘中高的那个：键盘出来时整块面板往上移，正在填的输入框露在键盘上面。内容铺到屏幕边的面板（`contentToEdge`）由内容自己让。

播放页（`tabletPlayerGeometry`）在手机上没有横屏的右栏分栏：退出全屏、屏幕还没转回竖屏的那一段，视频照全屏铺满。

## 手机的横竖屏

播放页全屏由 `TabletLandscapeLock` 换成横屏，退出转回来。几个播放页交接时新的那页先要横屏、旧的那页后放，按个数算（`LandscapeHolds`），一处都不要了才转回来。

iPhone 上系统正转着时来的转屏请求会被丢掉（连着点全屏按钮），`ContentView.swift` 的 `PhoneOrientationCheck` 每次请求后隔半秒核对一次，没转过去就再请求，只认最后一次要的方向。

安卓手机的界面锁成竖屏，同 iPhone：`PhonePortraitLock` 挂在应用界面根部。竖着拿横过来进全屏看的是传感器，锁着照样认。没在全屏时该用的方向记在 `ShellScreenOrientation.idle`，上游的 `setRequestFullScreen(false)`（主界面出现时会调）照它还原。平板与展开的折叠屏不锁。

电视那套订阅界面（`LocalTvSubscribeFlow`、`TvSubscribeFlowEffects`）不挂在手机上（`isTouchPhone`，横屏全屏时也一样）；首次引导走完不接订阅的引导（`introAfterFirstRun(hasGuide = false)`，直接算接过了，后面的通知横幅照常弹）。

## 安卓手机的开屏

开屏是 `TvStartupLogo`（同电视与平板），撤的时机同 iPhone 的 `TouchPhoneLaunchCover`：首页轮播中间那张图画出来（`TouchPhoneLaunch.contentReady` → `AniStartupProgress.firstScreenReady`），轮播取不到或初始页不是首页时当场撤，最多盖 3 秒；不画进度条。电视与平板等的是原生海报墙的封面数，手机首页的海报墙是 Compose 画的，不记这个数。

## 首次引导在平板上

引导与它里面的订阅引导是整屏的弹窗：触屏上窗口铺到屏幕边（`onboardingDialogProperties`），由页面自己让出系统栏，否则平板的手势条底下露出一条变暗的主页。登录那一步的文案触屏另有一份（`tv_onboarding_login_*_touch`，不提电视与遥控器）；登录网页（`BangumiOAuthDialogHost`）画出第一屏之前只有网页那一块是白的，返回键与进度条一直在。

## 安卓手机的状态栏

一直显示，只在播放页全屏时藏，同 iPhone；平板上恒藏（页面背景是整屏大图）。显不显示只由 `PhoneStatusBar` 定，设系统栏的三处都照它：外壳（`ImmersiveShellSystemBarsEffect`）、播放页（`TabletSystemBarsEffect` 写全屏与否）、铺满全屏的对话框（`TvTouchDialogSystemBars`）。面板弹出收起时状态栏不变，底下那页就不会上下错位。

图标颜色跟应用的主题（`SystemBarColorEffect`）；顶上是深色画面的地方用 `DarkStatusBarAppearance` 换成白图标：作品详情页停在封面上时、平板的播放页。手机竖屏播放页的状态栏在视频上方，底色跟主题，图标也跟主题。转屏后两处都要重设：`enableEdgeToEdge` 会在配置变化时按它第一次收到的样式重放。

## 发弹幕的颜色与位置

发弹幕的输入框（`TabletDanmakuInput`，画面底下那一排与手机竖屏时视频下沿那一行）展开后，最前面是「弹幕样式」按钮（`TabletDanmakuStylePicker`），画着选中的位置与颜色；点了开一层面板（竖着的手机从屏底升起，其余在中间），内容是上游的 `DanmakuStylePanel`：顶部 / 滚动 / 底部、预设颜色与自定义颜色。选了当场生效并记进弹幕设置（`DanmakuEditorState.updateStyle`），下次发弹幕还是它。电视的发弹幕固定白色滚动。

面板放在弹窗里而不是浮在输入框上方：横着的手机弹着键盘时，输入框上面剩的高度放不下它。键盘由 `TabletDanmakuKeyboardEffect` 管：面板开着时收起、关掉后回到输入框再弹出；别的时候键盘被收起，输入框就收回胶囊。

投到电视时（`TvRemotePlayer`）没有这个按钮：发给电视的只有文字（见 [tv-remote.md](tv-remote.md)）。

安卓的窗口不随键盘调整，画面底下那一排打字时由 `TabletKeyboardLift` 抬到键盘上方（平板分栏、平板与手机横屏全屏；手机竖屏的输入框在视频下面，键盘够不着）。全屏时顶上的标题栏与右边的截图、锁定按钮在打字时收起，手机横屏弹着键盘只剩窄窄一条画面。iOS 上系统把整个界面往上推，不抬。

## 点封面看大图

详情页的封面点了看大图（`TouchCoverTapArea`）：平板是头部那张小封面；手机的封面钉在列表底下收不到点按，点按区放在头部标题区上面露着的那一截。设为打码的作品没有点按区。

大图是 `TouchImageViewerDialog`，评论面板里的图也用它：单独一层全屏窗口，盖住下面的面板与原生的顶栏、底栏；双指缩放、保存，单击或返回键关闭。电脑版的大图自己就是一个窗口。

## 海报墙的占位卡

追番页第一批卡片 250 毫秒还没读出来时画一屏灰块（`rememberWallLoadingCards`），点不动；电视上不画。
