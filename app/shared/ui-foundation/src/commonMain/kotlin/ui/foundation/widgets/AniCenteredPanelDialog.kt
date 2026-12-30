/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.LocalTvPlayPauseHandler
import me.him188.ani.app.ui.foundation.dialogs.AniDialog
import me.him188.ani.app.ui.foundation.dialogs.DialogWindowDimAmount
import me.him188.ani.app.ui.foundation.dialogs.phonePanelDialogProperties
import me.him188.ani.app.ui.foundation.theme.AniSurfacePalette
import me.him188.ani.app.ui.foundation.theme.LocalAniSurfacePalette
import me.him188.ani.app.ui.foundation.theme.ProvidePanelSurfaces
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.isTouchPhoneUpright
import me.him188.ani.app.ui.foundation.tv.touchTextSelectionHost
import me.him188.ani.app.ui.foundation.tvOverlayWindowKeys
import kotlin.math.roundToInt

/**
 * 居中面板弹窗, 「轻透玻璃」的样子 (见 AniGlass.kt): 接近实底的中性底色, 一圈白色细描边.
 * 宽按窗口比例, 高随内容 (最高 [heightFraction] 屏高); 下层内容 (视频画面 / 页面) 隐约透出.
 *
 * 用于大屏上替代贴边侧栏与底部抽屉 —— 贴边面板离视线中心远, 焦点跳到屏幕边缘的过程也难以
 * 看清. 是否改用这个形态由
 * [AniUiBehavior.panelsAsCenteredDialogs][me.him188.ani.app.ui.foundation.AniUiBehavior.panelsAsCenteredDialogs]
 * 决定.
 *
 * 返回键由 [Dialog] 自行消费 (独立窗口), 调用方无需再装 BackHandler; 面板里往里翻了一页的, 那一页的返回用 [AniPanelInnerBackHandler].
 *
 * 叠在另一个面板里开的 (内容里再开的面板弹窗) 是实底; 下面那层给了 [stackSameFrame] 时照它的框定宽高 (同宽同位置), [confirm] 的确认框照自己的大小.
 * 规矩见 AniPanelStack.kt.
 */
@Composable
fun AniCenteredPanelDialog(
    onDismissRequest: () -> Unit,
    title: (@Composable () -> Unit)? = null,
    widthFraction: Float = CENTERED_PANEL_WIDTH_FRACTION,
    /** 最高占窗口比, 内容矮时跟着内容收高; null = 只按内容收高, 不设上限. */
    heightFraction: Float? = CENTERED_PANEL_HEIGHT_FRACTION,
    /**
     * 非 null 时高度由宽度按此宽高比算, 忽略 [heightFraction] ——
     * 背景是定比例的图 (如 16:9 剧照) 时用它, 面板与图同比例, 图铺满时不会被裁掉上下或左右.
     */
    aspectRatio: Float? = null,
    /**
     * 宽度上限; 给了它就按 `min(它, 窗口宽)` 定宽, [widthFraction] 不再生效. 触屏上窗口更窄时左右各留 [CENTERED_PANEL_TOUCH_SIDE_MARGIN].
     *
     * 内容本身有天然宽度时用它 (如评分弹窗: 十颗星就那么宽, 再宽只是星星两边空一大片) ——
     * 光靠比例, 窗口越宽两边就越松.
     */
    maxWidth: Dp = Dp.Unspecified,
    /** 手机上底部面板的最宽 (横过来时居中, 不铺满); 平板与电视上不起作用 */
    phoneMaxWidth: Dp = Dp.Unspecified,
    /** 手机上底部面板高到状态栏下面 (整页盖住, 不露出下面页面的一截); 默认跟着内容、最高屏高的九成. 平板与电视上不起作用 */
    phoneCoversPage: Boolean = false,
    /**
     * 手机上底部面板的内容一直画到屏幕底边 (长内容滚动时不在系统导航条上方齐齐截断); 内容自己在末尾 (滚动区里面) 留出 [LocalAniPanelBottomPadding].
     * 平板与电视上不起作用 (那个值是 0)
     */
    phoneContentToEdge: Boolean = false,
    /**
     * 满幅铺在面板里的背景 (如剧照), 上方自动压一层遮罩保证正文可读.
     *
     * 非 null 时面板底色改为透明 (否则半透明玻璃色会盖住背景), 且内容色固定为白 ——
     * 遮罩之上永远是深底, 不能跟随主题的 onSurface (浅色主题下会变成深字压深底).
     */
    background: (@Composable BoxScope.() -> Unit)? = null,
    /**
     * 非 null 时触屏上 (平板 / iPad) 两侧加左右切换的箭头、横滑也切 (如相邻集的详情), 见 [AniPanelSideNavHost].
     * 遥控器上不画: 左右键已经由内容自己切 (如 AniScrollableTextDialog 的 onHorizontalNav), 箭头纯属占地方.
     */
    sideNav: AniPanelSideNav? = null,
    /** 点面板外面算不算 [onDismissRequest]; false = 点外面不响应 (有输入或有设置要提交的流程, 平板上免得一碰外面就丢了进度). */
    dismissOnClickOutside: Boolean = true,
    /** 内容里再开的面板弹窗与这一层同框 (宽高、位置一样, 见 [LocalAniPanelFrame]); false = 照它们各自的大小 */
    stackSameFrame: Boolean = false,
    /** 确认框 (删除、取消订阅这类): 叠在给了 [stackSameFrame] 的面板上时也照自己的大小 */
    confirm: Boolean = false,
    content: @Composable () -> Unit,
) {
    // 在哪个面板里开的 (照调用处): 叠在面板里的是实底; 下面那层要同框时照它的框
    val stacked = LocalAniGlassPanel.current
    val frame = LocalAniPanelFrame.current.takeIf { !confirm }
    val panel = PanelStackLayout(frame, stacked, stackSameFrame)
    AniDialog(
        onDismissRequest = onDismissRequest,
        properties = if (isTouchPhoneUpright()) {
            phonePanelDialogProperties(dismissOnClickOutside)
        } else {
            DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = dismissOnClickOutside)
        },
    ) {
        // 面板占掉大半个屏幕, 窗口默认那档 0.6 的压暗会把四周压得几乎全黑 (电视上尤其明显).
        // 0.35 接近 M3 给模态遮罩的 32%, 面板边界照样分得清, 下层页面/视频还透得出来
        DialogWindowDimAmount(CENTERED_PANEL_WINDOW_DIM)
        // 竖着的手机: 从底下升起的面板, 见 AniPhoneBottomPanel.kt
        if (isTouchPhoneUpright()) return@AniDialog AniPhoneBottomPanel(onDismissRequest, title, background, dismissOnClickOutside, phoneMaxWidth, phoneCoversPage, phoneContentToEdge) { content() }
        if (sideNav == null || !LocalTvTouchInputEnabled.current) {
            CenteredPanel(onDismissRequest, title, widthFraction, heightFraction, aspectRatio, maxWidth, background, panel, content)
        } else {
            AniPanelSideNavHost(sideNav, onDismissRequest) {
                CenteredPanel(onDismissRequest, title, widthFraction, heightFraction, aspectRatio, maxWidth, background, panel, content)
            }
        }
    }
}

/**
 * 一层面板叠在哪 (见 AniPanelStack.kt): 照下面那层的框 [frame] 定宽高 (null = 照自己的); 叠在面板里开的 [stacked] (实底);
 * 把自己的框交给内容 [providesFrame] (给了 stackSameFrame, 或自己就是照下面那层定框的: 再往上叠的同框).
 */
private class PanelStackLayout(val frame: AniPanelFrame?, val stacked: Boolean, stackSameFrame: Boolean) {
    val providesFrame = stackSameFrame || frame != null
}

/** [AniCenteredPanelDialog] 的面板本身. */
@Composable
private fun CenteredPanel(
    onDismissRequest: () -> Unit,
    title: (@Composable () -> Unit)?,
    widthFraction: Float,
    heightFraction: Float?,
    aspectRatio: Float?,
    maxWidth: Dp,
    background: (@Composable BoxScope.() -> Unit)?,
    layout: PanelStackLayout,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    // 交给内容的框: 量出来的这一层面板 (照下面那层定框的就是那个框)
    var measured by remember { mutableStateOf(layout.frame) }
    val frame = layout.frame
    Surface(
        // maxWidth 必须**在外层**: widthIn 会先服从传进来的约束, 而 fillMaxWidth 给的是
        // min = max = 比例宽度, 放在它后面等于没写 (实测宽度仍是整整那个比例)
        Modifier
            // 盖在播放画面上时 (播放器的二级页/一起看/详情弹窗) 遥控器播放暂停键照常可用:
            // Dialog 是独立窗口, 按键到不了播放页的根路由, 得自己接一道. 播放页之外为空操作
            .tvOverlayWindowKeys(onDismissRequest)
            .touchTextSelectionHost()
            .then(
                when {
                    // 叠在要同框的面板上: 同宽同高 (同位置)
                    frame != null -> Modifier.size(frame.width, frame.height)
                    maxWidth != Dp.Unspecified -> Modifier.touchSideMargin(LocalTvTouchInputEnabled.current).widthIn(max = maxWidth).fillMaxWidth()
                    else -> Modifier.fillMaxWidth(widthFraction)
                },
            )
            .then(
                when {
                    frame != null -> Modifier
                    aspectRatio != null -> Modifier.aspectRatio(aspectRatio)
                    heightFraction != null -> Modifier.fillMaxHeightAtMost(heightFraction)
                    else -> Modifier
                },
            )
            .then(
                if (layout.providesFrame && frame == null) {
                    Modifier.onSizeChanged { size -> measured = with(density) { AniPanelFrame(size.width.toDp(), size.height.toDp()) } }
                } else {
                    Modifier
                },
            ),
        shape = ANI_GLASS_PANEL_SHAPE,
        color = if (background != null) Color.Transparent else aniGlassPanelColor(stacked = layout.stacked),
        border = aniGlassEdge(),
        // 必须显式给: Surface 默认用 contentColorFor(color) 推内容色, 而这里的底色带了 alpha,
        // 在配色表里查不到对应的 "on" 色 -> 退回 LocalContentColor, 而它的**默认值是纯黑**
        // (material3 的 compositionLocalOf { Color.Black }). 弹窗宿主往往不在任何 Surface 里
        // (如 EditableRatingDialogsHost), 于是深色主题下标题/正文全是黑字压深底.
        contentColor = if (background != null) Color.White else MaterialTheme.colorScheme.onSurface,
    ) {
        // 面板里的项目换成玻璃底、对话框按钮画成动作按钮, 见 ProvideAniGlassPanelContent; 内容里再开的面板照这一层的框 (要同框时)
        val innerPages = rememberAniPanelInnerPages()
        CompositionLocalProvider(LocalAniPanelFrame provides measured.takeIf { layout.providesFrame }, LocalAniPanelInnerPages provides innerPages) {
            ProvideAniGlassPanelContent {
                Box(innerPages.swipeBack()) {
                    if (background != null) {
                        background()
                        // 遮罩: 背景图的亮度/花色不可控, 压到足够暗才能保证任意图上正文都读得清
                        Box(
                            Modifier.matchParentSize()
                                .background(Color.Black.copy(alpha = CENTERED_PANEL_SCRIM_ALPHA)),
                        )
                    }
                    // 内容色由上面 Surface 的 contentColor 供给 (背景图时为白, 否则 onSurface)
                    Column(Modifier.padding(CENTERED_PANEL_CONTENT_PADDING)) {
                        title?.let {
                            ProvideTextStyle(aniPanelTitleStyle) {
                                Row(Modifier.fillMaxWidth().padding(bottom = CENTERED_PANEL_TITLE_GAP)) { it() }
                            }
                        }
                        // 面板里的小块与行换成面板那一档 (手机深色下比面板底亮一档), 见 ProvidePanelSurfaces
                        ProvidePanelSurfaces(content)
                    }
                }
            }
        }
    }
}

/**
 * 高最多占给的高的 [fraction], 内容矮时跟着内容 (不撑满); 内容用 fillMaxSize 的照样撑到这个上限. 面板弹窗「高度随内容、设最大高」用它
 * (这里与「查看全部」那类自绘的玻璃弹窗).
 */
fun Modifier.fillMaxHeightAtMost(fraction: Float): Modifier = layout { measurable, constraints ->
    val placeable = if (constraints.hasBoundedHeight) {
        val max = (constraints.maxHeight * fraction).roundToInt().coerceAtLeast(constraints.minHeight)
        measurable.measure(constraints.copy(maxHeight = max))
    } else {
        measurable.measure(constraints)
    }
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/**
 * 弹窗 / 菜单 / 窗口内面板的统一圆角. 公开给不能直接套 [AniCenteredPanelDialog] 的那些 (自绘的 Dialog、Popup、
 * 下拉菜单、播放器里的窗口内面板): 各写各的数时, 同一个界面里出现过 16 / 20 / 28 / 4 四档.
 * TV 上 M3 对话框 (`AlertDialog`) 的默认圆角也改成这一档, 见 `AniTheme`.
 */
val CENTERED_PANEL_CORNER: Dp = 16.dp

/** [CENTERED_PANEL_CORNER] 的形状. */
val CENTERED_PANEL_SHAPE: Shape = RoundedCornerShape(CENTERED_PANEL_CORNER)

/** 弹窗内容的统一内边距: 左右 24、上下 20 (与 [CENTERED_PANEL_SHAPE] 同理公开). */
val CENTERED_PANEL_CONTENT_PADDING: PaddingValues = PaddingValues(horizontal = 24.dp, vertical = 20.dp)

/** 标题 (titleLarge) 与正文之间的间距. */
val CENTERED_PANEL_TITLE_GAP: Dp = 16.dp

/** 触屏上 ([touch]) 面板最宽到窗口两边各剩 [CENTERED_PANEL_TOUCH_SIDE_MARGIN], 不贴屏幕边. 只收窄约束, 不占地方: 点两侧照样算点面板外面. */
private fun Modifier.touchSideMargin(touch: Boolean): Modifier = if (!touch) this else layout { measurable, constraints ->
    val max = if (constraints.hasBoundedWidth) (constraints.maxWidth - CENTERED_PANEL_TOUCH_SIDE_MARGIN.roundToPx() * 2).coerceAtLeast(0) else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth.coerceAtMost(max), maxWidth = max))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** 平板竖着时窗口常比弹窗的定宽窄 */
internal val CENTERED_PANEL_TOUCH_SIDE_MARGIN = 16.dp

private const val CENTERED_PANEL_WIDTH_FRACTION = 0.72f
private const val CENTERED_PANEL_HEIGHT_FRACTION = 0.85f

/**
 * 面板不透明度 (页面上的弹窗), 同菜单底 (MENU_CONTAINER_ALPHA). 各平台的弹窗面板都是实心的: M3 对话框不透明, tvOS 半透明
 * 但带模糊, 背后读不出字. 这里不做模糊, 再透的话背后的字和轮廓直接透上来 (浅色主题下最明显).
 */
private const val CENTERED_PANEL_ALPHA = 0.95f

/**
 * 盖在播放器上时的面板不透明度: 半透明玻璃感, 播放画面透得出来 (知道自己没离开播放器).
 *
 * 0.94 时肉眼几乎看不出后面还在放视频 (盖在播放器上的角色/制作人员大网格被反馈"像不透明的板子");
 * 0.85 能看出画面在动, 又不至于让正文压在花色上. 弹窗外还有 [CENTERED_PANEL_WINDOW_DIM] 那层
 * 系统压暗, 实际透出的是压暗后的画面, 别只按这个数字估观感.
 */
private const val CENTERED_PANEL_ALPHA_OVER_PLAYER = 0.85f

/**
 * 面板底色 = `surfaceContainerHigh` + 半透明: 盖在播放器上 (播放页提供了 [LocalTvPlayPauseHandler], 从播放器里开的弹窗同样拿得到)
 * 按 [CENTERED_PANEL_ALPHA_OVER_PLAYER], 其余按 [CENTERED_PANEL_ALPHA].
 *
 * 手机与平板 ([AniSurfacePalette.solidPanels]) 同玻璃弹窗 ([aniGlassPanelColor]): 那里 `surfaceContainerHigh` 是按下那一档, 与面板里没选中的选项同色.
 *
 * 角色刻意与 M3 `AlertDialog` 的默认容器色一致: 所有弹窗 (这里的大面板、复用的手机端对话框、
 * 弹幕延迟这类小对话框) 底色于是同出一处, 不会一个偏亮一个偏暗.
 *
 * **2026-09-18 起半透明不再只给大面板**: 原先的取舍是"大面板盖掉大半个屏幕, 透出一点下层才知道
 * 自己没离开播放器; 小对话框不透", 但播放器上小对话框与大面板往往前后脚出现, 一个透一个不透反而
 * 显得没对齐 (用户). 现在 TV 上一律走 [aniDialogContainerColor].
 *
 * 公开是为了 TV 上其他居中大弹窗共用 (播放器评论回复弹窗 / 角色·制作人员·关联作品的"查看全部"
 * 网格 / 人物预览): 它们各有理由不能直接套 [AniCenteredPanelDialog] (评论回复要让播放器根部的
 * 唯一按键路由收得到返回键, 不能用真 [Dialog]; 网格与预览有自己的焦点域与尺寸规则), 但底色必须
 * 同出一处. 用了它的 [Surface] **必须显式给 contentColor**: 带 alpha 的底色在配色表里查不到 "on" 色.
 */
val centeredPanelColor: Color
    @Composable
    get() = if (LocalAniSurfacePalette.current.solidPanels) {
        aniGlassPanelColor()
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(
            alpha = if (LocalTvPlayPauseHandler.current != null) CENTERED_PANEL_ALPHA_OVER_PLAYER else CENTERED_PANEL_ALPHA,
        )
    }

/**
 * 弹窗 (`AlertDialog` 一族) 的容器底色: **TV 上半透明**, 其余平台保持 M3 默认.
 *
 * TV 上的弹窗多半盖在播放画面或背景大图之上, 实心底色是一块板子; 与 [centeredPanelColor] 取同一档
 * alpha, 于是"大面板 + 小对话框"前后脚出现时看着是同一套东西 (用户 2026-09-18: 播放器里的弹窗底色
 * 统一成半透明).
 *
 * 手机 / 桌面不动: 那里弹窗底下是普通页面, 透出来只会让正文更难读, 也没有"我还在播放器里"这层信息.
 *
 * 用在 `AlertDialog(containerColor = aniDialogContainerColor())`. 自己画 `Surface` 的弹窗 (如
 * `BasicAlertDialog` 的内容) 同样可以用, 但**必须显式给 contentColor** —— 带 alpha 的底色在配色表里
 * 查不到对应的 "on" 色, Surface 会退回 `LocalContentColor` (默认纯黑).
 */
@Composable
fun aniDialogContainerColor(): Color = if (LocalAniUiBehavior.current.focusDrivenNavigation) {
    centeredPanelColor
} else {
    AlertDialogDefaults.containerColor
}

/**
 * 背景图上的遮罩不透明度: 压住亮色剧照到正文读得清即可, 不必压到只剩轮廓.
 *
 * 0.72 时剧照只剩不到三成亮度, 图基本是个影子; 0.55 下还剩四成半; **0.45 留五成半** —— 按上面
 * 那条既定偏好走到底: 可读性优先靠文字投影 (见 `AniScrollableTextDialog` 的
 * `backgroundTextShadow`), 而不是把整张图压暗.
 *
 * 为什么专门往回调: 2026-08-21 把弹窗背景升到 w1280 (相对卡片档 780×439 铺进 1280×720 的框,
 * 分辨率实打实提升 1.64 倍, 日志里从 `SOURCE_LIMITED x1.50` 变成 `EXACT x1.00`) —— 而**肉眼看不出**.
 * 原因就是这层遮罩: 亮度砍掉一半多, 清晰度差异的可辨识度也跟着砍掉一半多, 再加上电视 10-foot
 * 的观看距离. 结论是"图不够清"根本不是主因, **遮罩才是**, 所以那次升级撤了, 改在这里让一步.
 */
private const val CENTERED_PANEL_SCRIM_ALPHA = 0.45f

/**
 * 弹窗窗口外的系统压暗 (见 [DialogWindowDimAmount]); 系统对话框默认 0.6, 大面板上太黑.
 *
 * 公开给共用 [centeredPanelColor] 的其他弹窗 (自绘的 Dialog 各自调一次 [DialogWindowDimAmount];
 * 播放器里不开独立窗口的面板用同一个值画自己的遮罩): 面板半透明之后, 透出来的是这层压暗之后的
 * 画面 —— 不一起改的话, 面板里透出的画面比面板四周的还黑 (0.6 压暗 + 面板自己的 85% 底色).
 */
const val CENTERED_PANEL_WINDOW_DIM = 0.35f
