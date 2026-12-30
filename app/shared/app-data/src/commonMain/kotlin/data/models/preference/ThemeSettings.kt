/*
 * Copyright (C) 2024-2025 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.models.preference

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import me.him188.ani.app.platform.hasSystemDarkMode
import me.him188.ani.app.platform.isTouchDevice
import me.him188.ani.app.ui.theme.DefaultSeedColor
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

@Serializable
enum class DarkMode {
    AUTO, LIGHT, DARK,
}

/**
 * TV 探索页的风格 (设置「探索页风格」), 见 [ThemeSettings.tvExploreLayout]. 平板触屏一律是海报墙.
 */
@Serializable
enum class TvExploreLayout {
    /** 海报墙 (默认): 焦点在卡片之间移动, 聚焦的海报放大, 按确定照「海报上按确定」. */
    PosterWall,

    /**
     * 固定焦点 (照 Prime Video): 聚焦卡恒在行首锚点、整行从固定的聚焦框下滑过, 卡片不放大、不显示番名, 焦点在卡上时 hero 一直显示,
     * 按一下确定就打开 (照「海报上按确定」: 直接播放, 另两档进详情页); 未登录时的推荐行按右循环.
     */
    FixedFocus,
}

/**
 * TV: 海报墙 (探索 / 追番 / 搜索, 以及新番时间表) 的卡片上按确定做什么. 见 [ThemeSettings.tvPosterConfirm].
 * 播放键、长按 (收藏菜单) 三档都不变.
 */
@Serializable
enum class TvPosterConfirmAction {
    /**
     * 先看简介: 探索 / 追番 / 搜索页先切到 hero 态 (背景大图与简介), 再按确定进详情页 (从大图放大, 或铺着模糊背景时对焦);
     * 新番时间表 (没有 hero 态) 直接进详情页. 电视的默认.
     */
    Hero,

    /** 直接播放: 同播放键 —— 有观看进度接着播下一集, 没有从第一集开始; 分集信息还没取到时进详情页. 四页都是. */
    Play,

    /** 直接进详情页: 不进 hero 态. 卡片墙上没有大图, 进详情页走普通的页面切换; 新番时间表照旧对焦后进. 手机与平板的默认. */
    Details,
}

/**
 * TV: 整屏模糊背景糊到什么程度. 海报墙 (hero 态与新番时间表, 见 [ThemeSettings.tvWallBackdropBlur]) 与详情页 ([ThemeSettings.tvDetailsBackdropBlur]) 各一档,
 * 两边选同一档时从海报墙进详情页, 那张模糊图是现成的.
 */
@Serializable
enum class TvBackdropBlurLevel {
    /** 不模糊: 不铺模糊背景 (各处的含义见用它的字段). */
    None,

    /** 轻: 看得出原图画的是什么. */
    Light,

    /** 中: 认得出大块的形状与颜色. 默认. */
    Medium,

    /** 重: 只剩颜色. */
    Strong,
}

/**
 * TV: 标题 logo 显示不显示、压在背景上看不清时怎么办 (见 [ThemeSettings.tvTitleLogoDisplay]). 看不清的判法见 ui-tv 的 TvTitleLogoContrast:
 * 列表页 hero 按模糊背景 (没铺模糊背景时按标题的底色)、详情页首屏按自己的清晰背景图各判各的; 播放器上画面一直在变, 不判.
 */
@Serializable
enum class TvTitleLogoDisplay {
    /** 显示 logo, 看不清时自动调色 (黑白灰的部分翻色, 或在背后加一点柔光). 默认. */
    Auto,

    /** 显示 logo, 列表页或详情页只要有一处看不清, 这部各处 (连播放器) 都换成文字标题. 不调色. */
    TextWhenUnreadable,

    /** 显示 logo, 原样不调色. */
    Original,

    /** 不显示 logo, 一律文字标题. */
    Off,
}

/** TV: 标题 logo 用哪种语言的 (见 [ThemeSettings.tvTitleLogoLanguage]); 某种语言没有合适的 logo 就显示文字. */
@Serializable
enum class TvTitleLogoLanguage {
    /** 作品原语言的 (日本动画日文、美国动画英文). */
    Original,

    /** 界面语言的 (中文界面用中文 logo; 界面语言跟随系统时就是系统语言). 默认. */
    AppLanguage,
}

/** TV: 在主页 (探索页 hero) 上按返回键那一下做什么. 见 [ThemeSettings.tvExitBehavior]. */
@Serializable
enum class TvExitBehavior {
    /** 直接退出应用 —— 加确认之前的老行为. */
    Direct,

    /** 弹出动作面板 (焦点落「退出应用」), 顺带能看到后台在播什么. */
    Panel,

    /** 连按两次: 第一次只提示"再按一次退出", 窗口内再按一下才真退. */
    DoubleBack,
}

/**
 * TV: 某个键**长按**时做什么.
 *
 * 两个键各配各的 (见 [ThemeSettings.tvBackLongPress] / [ThemeSettings.tvPlayLongPress]), 而不是
 * 一个"哪些键能开面板"的三选一 —— 后者有个空档: 选"只有返回键开面板"时, 长按播放键就闲置了,
 * 而那个手势本身是有用的 (它原先就是"一步回到正在播放").
 */
@Serializable
enum class TvLongPressAction {
    /** 打开动作面板. */
    Panel,

    /** 直接回到后台正在播的那一集 (没有会话时什么都不做). */
    Resume,

    /**
     * 不认领, 保持这个键的普通语义.
     *
     * 只给返回键用: 播放键长按不认领的话那个手势就彻底空了, 没有意义.
     * 注意选它之后, 若遥控器又没有播放键 (Chromecast 那类精简遥控器), 动作面板就没有入口了 ——
     * 设置项的说明里写着这句.
     */
    None,
}

/**
 * TV: 视觉效果三档 (见 [ThemeSettings.tvVisualEffects]; 读取走 [ThemeSettings.visualEffects]).
 *
 * 按**开销的性质**分, 不是按"好看的程度":
 * - 按一下动一次的转场 (追番页换分类卡片滑动、hero 文字分行错落): 只在操作那一刻花, 看得见, 性能好的机器值得开 ——
 *   均衡档起;
 * - 一直在动的装饰 (加载占位脉动、hero 长标题一直滚): 用户不按也在重画, 页面进不了静止态, 远看收益又小 —— 只给完整档;
 * - 高清原图 ("继续观看"剧照停稳后升原图、详情页停留后加清): 同时花流量、解码内存 (原图位图约 33MB, w1280 约 3.7MB)
 *   与 GPU 上传, 且只有 4K 界面看得出 —— 只给完整档, 调用方另外要求 4K 界面.
 *
 * 设备 × 网络的四种组合落到三档: 性能好网络好 = 完整; 性能好网络差 = 均衡; 性能差 (不论网络) = 流畅. 原图的解码
 * 对弱机本身就是负担, 网络再快也不该升, 所以"性能差"那两格是同一档.
 *
 * **不分档** (三档相同): 滚动与连发期间藏起 hero 文字、背景图停稳再换 (ui-foundation 的 TvScrollActivity, Shield 上
 * 不做就 janky 8~10%, 强机也要); 网络相关的等待 (封面兜底 / 重发 / 预热并发, 按实测网速自动, 见 TvImageNetworkTier);
 * 按键时背景压暗; 海报墙上进出 hero 态的淡入淡出 (流畅档里聚焦行照旧直接跳到位: 贵的是行的滚动动画, 淡入淡出只改几层透明度)、
 * 模糊背景点开时的对焦 (回来的倒放流畅档照旧直接到位)、轮播按钮与圆点的淡入;
 * **进详情页的背景放大** —— 它比流畅档原来用的交叉淡入还顺 (2026-09-13 同包同条目对照: 淡入期间三帧
 * 39~56ms 落在透明度变化最快的一段, 放大运动中每帧 3~6ms, 重活挪到落地尾段与静止之后), 弱机更该用它.
 *
 * 默认均衡: 转场实测与交叉淡入同价 (放大转场 Shield 上无长帧), 真正的常驻开销 (装饰 / 原图) 只在完整档;
 * 弱机仍卡的用户在设置里降一档.
 */
@Serializable
enum class TvVisualEffectsLevel {
    /**
     * 流畅: 只保留三档都有的那几样 (进详情页的背景放大、hero 态的淡入淡出、模糊背景点开的对焦、轮播按钮的淡入); 没有其余转场、没有常驻装饰、不用原图,
     * **焦点滚动也不带动画** (瞬时跳位, 见 [animatedScroll])。给主线程吃紧的弱机。
     */
    Smooth,

    /** 均衡: 在流畅之上开其余转场 (卡片滑动 / 文字错落). */
    Balanced,

    /** 完整: 在均衡之上开常驻装饰 (占位脉动 / 长标题一直滚) 与 4K 界面上的原图. */
    Full,
    ;

    /**
     * 按一下动一次的转场: 均衡档起. 除了页面之间的切换, 还包含**导航期间的内容替换** ——
     * hero 文字进出、行压暗与两态渐变的插值、图片加载淡入 (见 `tvContentSwapAnimated`).
     * 流畅档一律直接换到终态, 静止画面逐像素一致.
     *
     * **背景图的交叉淡入不在内**: 它还兼着"旧图撑到新图就位", 砍掉会空一段, 理由见 `tvContentSwapAnimated`.
     */
    val transitions: Boolean get() = this >= Balanced

    /**
     * 焦点滚动带不带动画 (吸顶 / 锚位条的 spring): 均衡档起; **流畅档瞬时跳位**。
     *
     * 这是流畅档上最要紧的一条, 理由是弱机的瓶颈不在绘制而在主线程: 报告者那台投影仪
     * (mt5877 / Mali-G57, 1080p) 上下切卡片时 GPU 只有 3~15ms, 而"等主线程 80~140ms + 重组 40~73ms",
     * 按住时 11~14fps、主线程近乎满核 (2026-09-14 诊断日志)。spring 滚动会把**一次按键摊成二十几帧**,
     * 每帧都重新测量新进入的项 + 重组 —— 瞬时跳位之后一次按键只有一帧有内容变化, 其余帧无事可做。
     * 静止画面完全一致, 只是没有了滑动过程。
     */
    val animatedScroll: Boolean get() = this >= Balanced

    /**
     * 跑马灯挂不挂 (完整档无限滚, 均衡档滚几趟就停, **流畅档根本不挂**)。
     *
     * 不是"滚得少一点"的问题: `basicMarquee` 为了判断要不要滚, 每次测量都要把整串文字按**不换行**
     * 量一遍 (`getMaxIntrinsicWidth`) —— 弱机诊断里"文字测宽与断行"占主线程卡顿采样的 19%, 仅次于
     * 重组。流畅档干脆不挂这个 modifier, 长标题直接截断。
     */
    val marquee: Boolean get() = this >= Balanced

    /** 一直在动的装饰动画: 只有完整档. */
    val ambient: Boolean get() = this == Full

    /** 高清原图: 只有完整档 (调用方另外要求 4K 界面, 见 AniDisplayTier). */
    val originalImages: Boolean get() = this == Full
}

/**
 * TV: 竖版卡片聚焦时怎么突出. 海报墙 (探索 / 搜索 / 追番 / 时间表) 照 Apple TV 固定用 [Scale] (见 ui-tv 的
 * `TV_POSTER_WALL_CARD_FOCUS_STYLE`); 选集轮播是钉在锚位的固定聚焦框, 不用它.
 *
 * 网格页的焦点是在一屏几十张封面之间瞬移的, 细描边在封面颜色接近主题色时容易看丢 —— 放大同时给出
 * 尺寸差与"变大那一下"的运动, 两样都能把视线拉过去. 两种放大样式的框与放大都按"聚焦格"画, 上下翻页时框不动
 * (见 ui-tv 的 `TvGridFocusSlot`).
 */
@Serializable
enum class TvCardFocusStyle {
    /** 原版: 主题色描边画在聚焦的卡片上、跟着焦点走, 不放大. */
    Ring,

    /** 放大 + 主题色描边 (默认). */
    ScaleAndRing,

    /** 只放大不描边 (Apple TV / Infuse 式), 倍数比 [ScaleAndRing] 大一档, 补上没有描边的那份醒目. */
    Scale,
}

/**
 * TV: 「Web 控制台」入口放哪 (见 [ThemeSettings.tvRemoteEntryPlacement]). **已不再使用** (2026-09-12): 入口改成动作面板
 * 右侧常驻的二维码, 侧边栏与头像菜单的条目都删了. 类型与字段留着只为读得懂旧设置 (设置 JSON 里存过它的人).
 */
@Serializable
enum class TvRemoteEntryPlacement {
    /** 侧边栏常驻一个图标 (默认): 一眼能看到这个功能. */
    Rail,

    /** 收进头像上方的浮出菜单: 焦点移到头像上才出现. */
    Avatar,
}

@Serializable
@Immutable
data class ThemeSettings(
    /** 没选过时跟随系统; 电视的系统没有深色 (见 [hasSystemDarkMode]), 默认深色. */
    val darkMode: DarkMode = if (hasSystemDarkMode()) DarkMode.AUTO else DarkMode.DARK,
    val useDynamicTheme: Boolean = false, // only supported on Android with Build.VERSION.SDK_INT >= 31
    /** 高对比度 (纯黑背景), 只在深色主题下生效. */
    val useBlackBackground: Boolean = true,
    val alwaysDarkInEpisodePage: Boolean = false,
    val useDynamicSubjectPageTheme: Boolean = false,
    val seedColorValue: ULong = DefaultSeedColor.value,
    val enableAnimatedGradientSubjectPage: Boolean = false,
    val enableFrostedGlassEffect: Boolean = false,
    /**
     * TV: 探索 / 搜索 / 追番三页的 hero 背景模式 (聚焦卡片的背景大图与简介常显). 三页现在只有海报墙一种画面, 本字段不被读取,
     * 设置里也不显示; 字段留着给以后的 hero 模式.
     *
     * @since 1.0.4
     */
    val tvHeroBackdrop: Boolean = true,
    /**
     * TV: 探索 / 追番 / 搜索三页海报墙的 hero 态 (卡片上按一下确定之后) 在整页底下铺聚焦那部的模糊背景 (整部的横版背景图), 糊到什么程度;
     * 右上角的 hero 图 (继续观看的条目是单集剧照) 与文字照旧画在上面, 整屏底色不压黑 (深色主题也是, 一直是卡片墙的灰). 再按确定时卡片与
     * hero 图淡没、模糊背景对焦变清晰后进详情页, 返回时倒放. [TvBackdropBlurLevel.None] = hero 态整页是纯色底 (深色主题压成近黑),
     * 进出详情页从 hero 图放大 / 缩回. 轮播与卡片墙不受影响. 新番时间表的背景 (恒铺) 也按这一档, 见 [tvScheduleBlurLevel].
     *
     * 默认重: 铺在卡片墙后面当底, 糊重一点不抢眼; 详情页那一档 ([tvDetailsBackdropBlur]) 默认轻. 两处要的程度不同, 设置里按搭配一起选.
     *
     * @since 1.0.4
     */
    val tvWallBackdropBlur: TvBackdropBlurLevel = TvBackdropBlurLevel.Strong,
    /**
     * TV: 详情页翻离首屏后, 底下铺这部背景图的模糊版 (与海报墙铺的是同一种小图), 糊到什么程度; 上面的字照对比度压暗, 首屏不变.
     * 默认轻: 同一张图, 糊轻一点认得出画面 (见 [tvWallBackdropBlur]). [TvBackdropBlurLevel.None] = 不铺, 照旧把清晰的背景图淡到一档留着.
     *
     * @since 1.0.4
     */
    val tvDetailsBackdropBlur: TvBackdropBlurLevel = TvBackdropBlurLevel.Light,
    /**
     * TV: hero 标题 (探索 / 追番 / 搜索三页海报墙上方的文字块、详情页首屏与播放器左上角) 用不用 TMDB 的标题 logo、看不清时怎么办
     * (见 [TvTitleLogoDisplay]); 用哪种语言的见 [tvTitleLogoLanguage], 没有就照旧文字标题. 用了 logo 的条目, 详情页首屏标题下面的原名挪到第二页.
     *
     * @since 1.0.4
     */
    val tvTitleLogoDisplay: TvTitleLogoDisplay = TvTitleLogoDisplay.Auto,
    /**
     * TV: 标题 logo 用哪种语言的 (见 [TvTitleLogoLanguage]). 每种语言用哪张由对应表定 (bangumi-tmdb-map, 自动挑的叠上人工修正),
     * 不对的在详情页报告.
     *
     * @since 1.0.4
     */
    val tvTitleLogoLanguage: TvTitleLogoLanguage = TvTitleLogoLanguage.AppLanguage,
    /**
     * TV: 海报墙的卡片上按确定做什么 (见 [TvPosterConfirmAction]). 只有 [TvPosterConfirmAction.Hero] 有 hero 态, [tvWallBackdropBlur] 的 hero 态部分也只对它有用.
     * 没选过时手机与平板 (见 [isTouchDevice]) 上直接进详情页, 电视先看简介.
     *
     * @since 1.0.4
     */
    val tvPosterConfirm: TvPosterConfirmAction = if (isTouchDevice()) TvPosterConfirmAction.Details else TvPosterConfirmAction.Hero,
    /**
     * TV: 追番页顶部那排收藏分类标签的先后顺序 (想看 / 在看 / 搁置 / 看过 / 抛弃).
     *
     * **空 = 没排过**, 用页面自己的默认顺序; 排过之后存的也只是一份"用户排出来的顺序", 与当前版本的
     * 分类集合未必一致 —— 读取一律走 [resolveSavedOrder] 对齐 (缺的按默认位置补回, 不认识的丢掉).
     *
     * 为什么值得让用户排: 各人常用的分类差得远 —— 只看在追的那几部的人希望「在看」在最左 (进页焦点
     * 落第一个非空标签), 补旧番的人则更常开「想看」. 顺序只影响这一页的展示与左右导航, 选中项仍按
     * 类型存取, 重排不会把内容切走.
     *
     * @since 1.0.2
     */
    val tvCollectionTabOrder: List<UnifiedCollectionType> = emptyList(),
    /**
     * TV: 追番页标签行上「追更」那一格排在第几 (0 = 最前); 与 [tvCollectionTabOrder] 排的分类一起组成整排, 超出按排在最后.
     * 「追更」不是收藏分类, 位置单独存, 分类顺序那份不变.
     */
    val tvCollectionProgressTabIndex: Int = 0,
    /**
     * TV: 订阅页顶部那排标签的先后顺序, 存标签的名字 (订阅页的几格在界面层定义). **空 = 没排过**, 用页面的默认顺序;
     * 读取经 [resolveSavedOrder] 对齐到当前那几格 (缺的按默认位置补回, 不认识的丢掉).
     */
    val tvSubscribeTabOrder: List<String> = emptyList(),
    /**
     * TV: 退出播放页后保留播放会话 (播放器与整条"搜索数据源 → 选源 → 起播"的流水线),
     * 由侧边栏"正在播放"条目回去; 数据源在后台就绪时弹一次提示.
     *
     * 默认开: 它解决的是"等数据源要十几秒"这个真实痛点 —— 退出去干别的, 加载好了再回来.
     * 关掉则回到上游行为: 退出即销毁, 每次进来从头搜索. 想省内存 (保留的会话占着一个
     * 暂停中的解码器与缓冲区) 或觉得"退出了还占着资源"不放心的用户可以关.
     */
    val tvRetainPlaybackSession: Boolean = true,
    /**
     * TV: [tvRetainPlaybackSession] 的后台提示响哪一声 ([NoticeSoundKind.None] = 只弹 toast 不出声).
     *
     * 存在这里而不是 `VideoScaffoldConfig`: 它跟着上面那条开关走, 同一个功能的两个参数放一起.
     */
    val tvNoticeSound: NoticeSoundKind = NoticeSoundKind.Default,
    /**
     * **已被 [tvExitBehavior] 取代, 只留着做迁移** —— 判断行为一律用 [exitBehavior], 别读这个.
     *
     * 它原先是个布尔: 开 = 在主页按返回先弹确认框, 关 = 直接退出. 升级成三选一之后不能直接删:
     * 这套设置的 JSON 是 `encodeDefaults = false`, 显式关过它的人存着 `{"tvExitConfirmation":false}`,
     * 字段一没这份选择就丢了 (表现为"我明明关了确认, 更新完又回来了").
     */
    val tvExitConfirmation: Boolean = true,
    /**
     * TV: 在主页按返回键那一下的行为 (三选一, 见 [TvExitBehavior]).
     *
     * **`null` = 还没显式选过**, 这时按老的布尔开关 [tvExitConfirmation] 推导 —— 读取一律走
     * [exitBehavior], 别直接读这个字段. 这套设置的 JSON 是 `encodeDefaults = false`, 显式关过
     * 旧开关的人存着 `{"tvExitConfirmation":false}`, 直接换字段会把他们的选择丢掉.
     */
    val tvExitBehavior: TvExitBehavior? = null,
    /**
     * TV: **长按返回键**做什么 (见 [TvLongPressAction]).
     *
     * 默认开面板. 它是精简遥控器 (没有播放键) 唯一够得到面板的入口, 所以三档里唯独它允许 [TvLongPressAction.None].
     */
    val tvBackLongPress: TvLongPressAction = TvLongPressAction.Panel,
    /**
     * TV: **长按播放键**做什么 (见 [TvLongPressAction]).
     *
     * 默认开面板. 选 [TvLongPressAction.Resume] 就是旧行为"一步跳回正在播放" —— 与返回键配成
     * "返回开面板 / 播放直接回去"的分工, 两个手势各司其职而不是重复.
     */
    val tvPlayLongPress: TvLongPressAction = TvLongPressAction.Panel,
    /**
     * **已被 [tvVisualEffects] 取代, 只留着做迁移** —— 判断一律用 [visualEffects], 别读这个.
     *
     * 它原先是个两档开关 (开 = 完整视觉效果, 关 = 为低端设备让步). 升级成三档之后不能直接删: 这套设置的 JSON 是
     * `encodeDefaults = false`, 开过它的人存着 `{"tvFullVisualEffects":true}`, 字段一没这份选择就丢了.
     */
    val tvFullVisualEffects: Boolean = false,
    /**
     * TV: 视觉效果档 (见 [TvVisualEffectsLevel]).
     *
     * **`null` = 还没显式选过**, 这时按老开关 [tvFullVisualEffects] 推导 (开过 = 完整, 否则均衡) —— 读取一律走
     * [visualEffects], 别直接读这个字段.
     */
    val tvVisualEffects: TvVisualEffectsLevel? = null,
    /** **已不再使用**, 见 [TvRemoteEntryPlacement]; 留着只为读得懂旧设置. */
    val tvRemoteEntryPlacement: TvRemoteEntryPlacement = TvRemoteEntryPlacement.Rail,
    /**
     * TV: 打开应用时弹一次「Web 控制台」二维码 (2026-09-12, 用户要默认开). 设置-界面与弹窗里「启动时不再显示」都能关.
     * 一个进程只弹一次, 没连局域网 (拿不到地址) 不弹, 见 `TvRemoteControl.showDialogOnLaunch`.
     */
    val tvRemoteShowOnLaunch: Boolean = true,
    /**
     * TV: 设置「有新通知时弹出提示」: 有没看过的通知时在页面顶上弹通知横幅 (进应用时、用着时来了新的; 见 docs/contributing/code/notices.md);
     * 关着时只在「通知」图标上写条数. 字段名沿用 (设置里早就存着).
     */
    val tvNoticesOnLaunch: Boolean = true,
    /**
     * 设置「系统通知」: 应用不在前台时新来的通知 (反馈回复等) 也发到系统通知里 (只有有系统通知的平台列这一项: iPad 与平板模式的安卓,
     * 见 ui-tv TvSystemNotices). 默认关: 开的时候才向系统要权限.
     */
    val systemNotifications: Boolean = false,
    /**
     * 设置「识别复制的 Bangumi 链接」(只有触屏的列): 回到应用时剪贴板里有新复制的 Bangumi 链接就提示打开. null = 没改过, 照平台的默认 (见 `recognizesCopiedLinks`).
     */
    val recognizeCopiedLinks: Boolean? = null,
    /**
     * 装了 TV 包的平板 / 手机: 播放页以外的页面也藏起导航栏 (从屏幕边缘滑一下临时出来). 默认关: 这种形态界面内没有返回按钮,
     * 导航栏是返回的途径. 播放页不看它, 两条栏都藏. 没有触摸屏的设备 (电视) 不列这一项也不读它, 见 `ImmersiveShellSystemBars.kt`.
     */
    val tvHideNavigationBar: Boolean = false,
    /**
     * TV: 界面整体缩放系数, 叠加在系统 density 之上 (1f = 跟随系统).
     *
     * 不少电视 / 盒子上报的 densityDpi 与实际面板不匹配 (常见于强制 4K UI、厂商魔改 ROM),
     * 导致界面整体偏大或偏小, 而这在系统设置里无从调整. 这里给用户一个纯客户端的补偿系数.
     *
     * 缩放的是 density 而非 fontScale: `sp -> px` 本身就要乘 density, 所以只改 density
     * 就能让文字和布局等比缩放; 两个都改会导致文字被缩放两次.
     */
    val uiScale: Float = 1f,
    /**
     * TV: 海报墙三页 (探索 / 追番 / 搜索结果) 卡片的缩放系数, 叠在 [uiScale] 之上: 海报、番名与卡片之间的间距一起按比例变 (一排放几张随之变);
     * hero 的标题与简介、轮播、组标题、标签行、搜索栏与侧边栏不变, 只跟 [uiScale]. 1f = 与其余界面一样大. 读取走 [effectivePosterWallScale].
     *
     * @since 1.0.4
     */
    val tvPosterWallScale: Float = 1f,
    /**
     * TV: 选集里特别篇 (SP / OP / ED 等) 怎么放, 见 [TvEpisodeSpecialsPlacement].
     *
     * @since 1.0.6
     */
    val tvEpisodeSpecials: TvEpisodeSpecialsPlacement = TvEpisodeSpecialsPlacement.AfterMain,
    /**
     * TV: 海报墙 (探索 / 追番 / 搜索 / 新番时间表) 停在一张海报上 3 秒后其余海报压暗、这张再放大一点, 按方向键就撤; 进简介 (hero 态) 时当场压暗,
     * 一直暗到退出. 默认开; 在设置「主题与色彩」里改.
     *
     * @since 1.0.6
     */
    val tvPosterIdleDim: Boolean = true,
    /**
     * TV: 探索页的风格 (海报墙 / 固定焦点, 见 [TvExploreLayout]). 默认海报墙; 在设置「主题与色彩」里改.
     *
     * @since 1.0.9
     */
    val tvExploreLayout: TvExploreLayout = TvExploreLayout.PosterWall,
    /**
     * TV: 「继续观看」放什么 (在看 / 订阅 / 订阅的下一集, 见 [TvContinueWatching]). 默认在看; 在设置「主题与色彩」里改.
     *
     * @since 1.0.9
     */
    val tvContinueWatching: TvContinueWatching = TvContinueWatching.Doing,
    /**
     * iPad: 主页 (首页 / 追番 / 下载) 的侧边栏展开成带文字的宽栏 (页面让开), 还是收成一列图标. 侧边栏左上角那颗按钮切换, 默认展开.
     */
    val tabletSidebarExpanded: Boolean = true,
    @Suppress("PropertyName") @Transient val _placeholder: Int = 0,
) {
    @Transient
    val seedColor: Color = Color(seedColorValue).let {
        // 4.4.0-alpha01 的默认是 Color.Unspecified, 4.4.0-alpha02 默认是 DEFAULT_SEED_COLOR. 所以要替换一下
        if (it == Color.Unspecified) DefaultSeedColor else it
    }

    /**
     * 已 clamp 的 [uiScale], 供渲染直接使用: 持久化的值可能来自旧版本或损坏的配置.
     *
     * clamp 用的是 [UI_SCALE_MIN] / [UI_SCALE_MAX] 这两个 `const` 而不是 [UI_SCALE_RANGE]:
     * `const` 在编译期就内联成字面量, 而 companion 里的 `val` 是运行期字段 —— 构造函数若去读它,
     * 就会和同一个 companion 里的 [Default] 抢初始化顺序 (`Default` 先初始化 → range 还是 null → NPE).
     */
    @Transient
    val effectiveUiScale: Float =
        if (uiScale.isFinite()) uiScale.coerceIn(UI_SCALE_MIN, UI_SCALE_MAX) else 1f

    /** 已 clamp 的 [tvPosterWallScale] (理由同 [effectiveUiScale]). */
    @Transient
    val effectivePosterWallScale: Float =
        if (tvPosterWallScale.isFinite()) tvPosterWallScale.coerceIn(POSTER_WALL_SCALE_MIN, POSTER_WALL_SCALE_MAX) else 1f

    /**
     * 实际生效的"主页按返回"行为 —— **读这个, 别读 [tvExitBehavior]**.
     *
     * 没显式选过时 (`null`) 由老的布尔开关推导: 显式关过确认的人继续得到"直接退出", 其余人得到
     * 新的默认 [TvExitBehavior.DoubleBack]. 之所以默认从"弹面板"改成"连按两次": 它比直接退出安全
     * (挡住单次误按), 又比面板快 (不用看、不用挪焦点), 而面板本身并没有因此失去 —— 长按随时能开.
     */
    @Transient
    val exitBehavior: TvExitBehavior =
        tvExitBehavior ?: if (tvExitConfirmation) TvExitBehavior.DoubleBack else TvExitBehavior.Direct

    /**
     * 实际生效的视觉效果档 —— **读这个, 别读 [tvVisualEffects] / [tvFullVisualEffects]**. 没显式选过时由老开关推导:
     * 开过完整视觉效果的人得到完整档, 其余人得到默认的均衡档.
     */
    @Transient
    val visualEffects: TvVisualEffectsLevel =
        tvVisualEffects ?: if (tvFullVisualEffects) TvVisualEffectsLevel.Full else TvVisualEffectsLevel.Balanced

    /** 新番时间表的背景 (恒铺模糊背景) 糊到什么程度: 海报墙那一档 ([tvWallBackdropBlur]), 选了不模糊时按中. */
    @Transient
    val tvScheduleBlurLevel: TvBackdropBlurLevel =
        tvWallBackdropBlur.takeIf { it != TvBackdropBlurLevel.None } ?: TvBackdropBlurLevel.Medium

    companion object {
        @Stable
        val Default = ThemeSettings()

        /**
         * [uiScale] 的下界. 够小到能救回"全是巨型卡片"的机器.
         */
        const val UI_SCALE_MIN = 0.5f

        /**
         * [uiScale] 的上界.
         *
         * 2.5 是留了余量的 2.0: 最典型的故障是 4K 面板仍上报 1080p 的 densityDpi (320 而非 640),
         * 需要的补偿恰好是 2.0 —— 若把上界就设成 2.0, 这类设备只能顶着满档用, 想再大一点都没有余地.
         */
        const val UI_SCALE_MAX = 2.5f

        /** [uiScale] 的步进, 即一次方向键 / 一格刻度的变化量. */
        const val UI_SCALE_STEP = 0.1f

        /** [UI_SCALE_MIN]..[UI_SCALE_MAX], 供 Slider 之类需要 range 的调用方使用. */
        @Stable
        val UI_SCALE_RANGE = UI_SCALE_MIN..UI_SCALE_MAX

        /** [tvPosterWallScale] 的下界: 1080p 下一行十一二张卡. */
        const val POSTER_WALL_SCALE_MIN = 0.5f

        /** [tvPosterWallScale] 的上界: 再大首屏就只剩一行卡. */
        const val POSTER_WALL_SCALE_MAX = 1.5f

        /**
         * [tvPosterWallScale] 取值的网格: 存下来的值都在这一格一格上. 滑块不是一格一格走, 而是一按换一种每排张数 (见 ui-tv 的
         * tvPosterWallScaleStops), 落在这张网格上离 100% 最近的那一格.
         */
        const val POSTER_WALL_SCALE_STEP = 0.05f
    }
}
