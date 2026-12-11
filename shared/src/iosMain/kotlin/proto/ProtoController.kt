package proto

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.UIKit.UIViewController

/**
 * 原生那层 (Swift 的 RootViewController) 实现: Compose 告诉它底栏该不该藏、页面滚了多少、常驻条写什么。
 */
interface NativeBar {
    /** 详情页、动作面板打开时藏起底栏, 关掉再出来。 */
    fun barHiddenChanged(hidden: Boolean)

    /** 页面内容往下滚了 [dy] 点 (往上滚为负); [atTop] = 滚回了顶上。原生那层拿它推动一个看不见的滚动视图, 让系统底栏照滑动收起。 */
    fun contentScrolled(dy: Double, atTop: Boolean)

    /** 常驻条上写的: 番名、第几集与状态、播没播着。 */
    fun nowPlayingChanged(title: String, subtitle: String, playing: Boolean)

    /** 收起底栏的喂法 (试验): 0 推偏移、1 跟手势、2 原生列表、3 包住页面 (见 RootViewController.swift)。 */
    fun collapseModeChanged(mode: Int)

    /** 动作面板从常驻条长出来、盖住它时藏起常驻条 (连同系统的玻璃外壳), 标签栏压暗; 缩回去时再露出来。同 Izuko 的 PlatformPhoneTabBar.setAccessoryHidden。 */
    fun setAccessoryHidden(hidden: Boolean)

    /** 长按常驻条用系统菜单 ([enabled]) 还是自己画的面板 (MorphPanel)。 */
    fun systemMenuEnabledChanged(enabled: Boolean)

    /** 系统菜单里该写什么 (菜单开着时也会推, 原生那层原地刷新)。 */
    fun accessoryMenuChanged(menu: AccessoryMenu)

    /** 常驻条上的投屏键: [available] = 绑定过电视 (才显示); [casting] = 正在投。 */
    fun castChanged(available: Boolean, casting: Boolean)

    /** 顶上一行系统玻璃按钮 (原生那层, 翻页只淡入淡出): [back] 左上角返回, [right] 右上角那几颗 (从左到右); 都没有时整行淡出。 */
    fun topButtonsChanged(back: Boolean, right: List<TopButton>)

    /**
     * 长按卡片的系统菜单 (UIContextMenuInteraction, 按位置问 [ProtoController.cardAt] 是哪张卡) 挂在哪 (试验):
     * 0 = 不挂, 1 = 包着 Compose 的外层视图, 2 = Compose 视图本身。
     */
    fun cardMenuHostChanged(mode: Int)
}

/** 长按菜单要的一张卡: 第几张 [index]、写的字、在 Compose 视图里的框 (点)、渐变的两色 (ARGB)。 */
class ProtoCard(
    val index: Int,
    val title: String,
    val subtitle: String,
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val colorStart: Long,
    val colorEnd: Long,
)

/**
 * 长按常驻条的系统菜单 (iOS 的 UIContextMenu, 照 Apple Music): 上面一张预览卡 (番名 [title] 与几行小字 [lines], 点了进详情页),
 * 下面顶上一排小按钮 [topRow] (图标在上、字在下), 再往下几段 [sections] (一项一行, 可带副标题)。
 */
class AccessoryMenu(
    val title: String,
    val lines: List<String>,
    val topRow: List<AccessoryMenuItem>,
    val sections: List<List<AccessoryMenuItem>>,
)

/** 菜单里的一项 (按 [key] 认; 不叫 id: 到 Swift 那边会被改名成 id_): [symbol] 是 SF Symbols 的名字; [keepsOpen] = 点了菜单不收起 (重新检测这类, 结果在菜单里更新)。 */
class AccessoryMenuItem(
    val key: String,
    val title: String,
    val subtitle: String?,
    val symbol: String,
    val destructive: Boolean,
    val keepsOpen: Boolean,
    /** 变灰、点不了 (如没有会话时的「关掉」) */
    val disabled: Boolean,
)

/** Compose 这边: 原生那层点了哪个标签、点了常驻条与播放键, 经这里告诉页面。 */
class ProtoController(private val nativeBar: NativeBar) {
    internal var tab by mutableIntStateOf(0)
    internal var panelOpen by mutableStateOf(false)
    internal var playing by mutableStateOf(false)
    internal var collapseMode by mutableIntStateOf(0)

    /** 按住常驻条: 动作面板从它长出来 (常驻条在 Compose 页面里的位置, 点); null = 没开 */
    internal var morph by mutableStateOf<MorphRequest?>(null)

    /** 面板开着时点了标签栏: 加一, 面板看到就收起 */
    internal var morphDismiss by mutableIntStateOf(0)

    /** 打开着的详情页 (第几个标签的); null = 没开 */
    internal var detail by mutableStateOf<Int?>(null)

    /** 详情页上写的那句 (从哪进来的) */
    internal var detailLabel by mutableStateOf(DETAIL_LABEL)

    /** 长按常驻条用系统菜单 (默认) 还是自己画的面板 */
    internal var systemMenu by mutableStateOf(true)

    // 系统菜单里那几样状态 (原型里是假的): 投没投到电视、会话关没关、网络检测结果 (null = 检测中)、后台任务进度 (null = 没有任务)
    private var casting = true

    /** 绑定过电视 (常驻条上才有投屏键; 原型里页面顶上切) */
    internal var tvBound by mutableStateOf(true)
    private var sessionOpen = true
    private var network: String? = null
    private var taskProgress: Int? = 45
    private val scope = MainScope()
    private var networkJob: Job? = null
    private var taskJob: Job? = null

    fun selectTab(index: Int) {
        tab = index
        if (morph != null) morphDismiss++
    }

    /** 点了已选中的那个标签 (同 iOS: 回到这一页的最上面): 加一, 页面看到就滚回顶上。 */
    internal var reselected by mutableIntStateOf(0)

    fun reselectTab(index: Int) {
        if (index == tab) reselected++
        lastEvent = "点了已选中的标签 $index"
    }

    /** 页面顶上写的最近一件事 (看原生那层的回调到没到)。 */
    internal var lastEvent by mutableStateOf("")

    /** 长按菜单挂在哪 (见 NativeBar.cardMenuHostChanged) */
    internal var cardMenuHost by mutableIntStateOf(1)

    /** 此刻排出来的卡片: 第几张 → 在 Compose 视图里的框 (像素) 与渐变色 */
    internal val cards = mutableMapOf<Int, Pair<Rect, List<Color>>>()
    internal var density = 1f

    /** 点 ([x], [y], Compose 视图里的点) 落在哪张卡上; 不在卡上是 null (系统不出菜单, 照常交给 Compose)。 */
    fun cardAt(x: Double, y: Double): ProtoCard? {
        val px = (x * density).toFloat()
        val py = (y * density).toFloat()
        val (index, entry) = cards.entries.firstOrNull { it.value.first.contains(Offset(px, py)) }?.toPair() ?: return null
        val (rect, colors) = entry
        lastEvent = "长按第 ${index + 1} 张卡"
        return ProtoCard(
            index = index,
            title = "第 ${index + 1} 张卡片",
            subtitle = "长按出的系统菜单 · 预览是原生画的",
            x = (rect.left / density).toDouble(),
            y = (rect.top / density).toDouble(),
            width = (rect.width / density).toDouble(),
            height = (rect.height / density).toDouble(),
            colorStart = colors[0].toArgb().toLong() and 0xFFFFFFFFL,
            colorEnd = colors[1].toArgb().toLong() and 0xFFFFFFFFL,
        )
    }

    /** 长按菜单里点了 [key] (第 [index] 张卡)。 */
    fun cardMenuAction(index: Int, key: String) {
        lastEvent = "菜单: 第 ${index + 1} 张卡 · $key"
        if (key == "details") {
            detailLabel = "从长按菜单进来 (第 ${index + 1} 张卡)"
            detail = tab
        }
    }

    internal fun setSystemMenu(enabled: Boolean) {
        systemMenu = enabled
        nativeBar.systemMenuEnabledChanged(enabled)
    }

    /** 系统菜单要出来了: 网络重新检测, 后台任务开始走进度 (都在菜单开着时更新进去) */
    fun accessoryMenuWillShow() {
        checkNetwork()
        taskJob?.cancel()
        taskJob = scope.launch {
            while (true) {
                delay(500)
                val p = taskProgress ?: break
                taskProgress = minOf(p + 3, 100)
                pushMenu()
                if (taskProgress == 100) break
            }
        }
        pushMenu()
    }

    fun accessoryMenuDidHide() {
        taskJob?.cancel()
    }

    /** 点了菜单里的某一项 ([AccessoryMenuItem.key]) */
    fun accessoryMenuAction(key: String) {
        when (key) {
            "close" -> { sessionOpen = false; playing = false }
            "startBackground" -> { sessionOpen = true; playing = true }
            "networkCheck" -> checkNetwork()
            "network" -> { detailLabel = "设置 · 代理 (菜单里点「网络」进来的)"; detail = tab }
            "task" -> taskProgress = null
            "details" -> { detailLabel = "详情页 (菜单顶上「详情页」进来的)"; detail = tab }
            "tvPick" -> { detailLabel = "播放到电视 (选电视那一页)"; detail = tab }
        }
        pushNowPlaying()
        pushMenu()
    }

    /** 点了菜单上面的预览卡: 进详情页 (同 Apple Music 点卡片进专辑; 进播放页是直接点常驻条) */
    fun accessoryPreviewTapped() {
        detailLabel = "详情页 (点菜单上面的预览卡进来的)"
        detail = tab
    }

    private fun checkNetwork() {
        network = null
        networkJob?.cancel()
        networkJob = scope.launch {
            delay(1500)
            network = "全部正常"
            pushMenu()
        }
        pushMenu()
    }

    internal fun pushMenu() {
        val episode = "第 10 集 · " + when {
            !sessionOpen -> "接下来播放"
            playing -> "正在播放"
            else -> "已暂停"
        }
        // 顶上三颗: 详情页 (同点预览卡) · 网络检测 (不收菜单, 结果写在下面「网络」那一项) · 关掉 (关掉之后同一个位置换成「后台播放」, 在后台把这一集起起来,
        // 同常驻条那颗键)。播放暂停不放 (常驻条自己有那颗键); 投屏也不放 (常驻条上那颗投屏键是开关)
        val topRow = listOf(
            item("details", "详情页", null, "info.circle"),
            item("networkCheck", "网络检测", null, "arrow.clockwise", keepsOpen = true),
            if (sessionOpen) item("close", "关掉", null, "xmark", destructive = true) else item("startBackground", "后台播放", null, "play.fill"),
        )
        // 副标题都压成一行: 电视写名字不写地址, 网络只写结论
        val tvSubtitle = when {
            !tvBound -> "没绑定电视"
            casting -> "正在投 · 客厅电视"
            else -> "没在投 · 客厅电视"
        }
        // 点了进播放到电视那一页 (选电视、绑电视)
        val tv = listOf(item("tvPick", "播放到电视", tvSubtitle, "tv.and.mediabox"))
        val status = listOfNotNull(
            // 点了进设置里的代理那一页 (同电视上长按网络那一行)
            item("network", "网络", network ?: "检测中…", "network"),
            taskProgress?.let { p -> item("task", "下载新版本", if (p >= 100) "已下好, 点了安装" else "$p%", "arrow.down.circle") },
        )
        nativeBar.accessoryMenuChanged(
            AccessoryMenu(
                title = "示例番名",
                lines = listOf(episode, "13:34 / 23:40"),
                topRow = topRow,
                sections = listOf(tv, status),
            ),
        )
    }

    private fun item(key: String, title: String, subtitle: String?, symbol: String, destructive: Boolean = false, keepsOpen: Boolean = false, disabled: Boolean = false) =
        AccessoryMenuItem(key, title, subtitle, symbol, destructive, keepsOpen, disabled)

    /** 按住常驻条: [x] [y] [width] [height] 是它在 Compose 页面里的位置与大小 (点)。 */
    fun accessoryLongPressed(x: Double, y: Double, width: Double, height: Double) {
        morph = MorphRequest(x, y, width, height)
    }

    /** 原生那层自己切回了某种喂法 (原生列表顶上的「回到」按钮)。 */
    fun collapseModeSetByNative(mode: Int) {
        collapseMode = mode
    }

    fun accessoryTapped() {
        panelOpen = true
    }

    fun playPauseTapped() {
        sessionOpen = true
        playing = !playing
        pushNowPlaying()
        pushMenu()
    }

    /** 常驻条上的投屏键是开关: 点一下开始投 (投到绑定的那台), 再点停止; 选电视、绑电视在菜单里的「播放到电视」那一页 */
    fun castTapped() {
        casting = !casting
        pushCast()
        pushMenu()
        pushTopButtons()
    }

    /**
     * 顶上一行: 详情页开着时 返回、投屏开关 (在投时实心) 与更多一组; 没开时 (标签的最上面一页) 右边 时间表与通知一组、再右边头像 (网上的图, 圆的)。
     * 同一组的几颗共用一块胶囊玻璃 (见 TopGlassBar)。
     */
    internal fun pushTopButtons() {
        if (detail == null) {
            nativeBar.topButtonsChanged(
                back = false,
                right = listOf(
                    TopButton("schedule", "calendar", group = 1),
                    TopButton("notices", "bell", group = 1, badge = 3),
                    TopButton("account", "person.crop.circle", imageUrl = AVATAR_URL),
                ),
            )
        } else {
            nativeBar.topButtonsChanged(
                back = true,
                right = listOf(TopButton("cast", if (casting) "tv.fill" else "tv", group = 1), TopButton("more", "ellipsis", group = 1)),
            )
        }
    }

    /** 点了顶上一行的系统玻璃按钮 ([TopButton.key]; 返回是 "back") */
    fun topButtonTapped(key: String) {
        when (key) {
            "back" -> detail = null
            "cast" -> castTapped()
            else -> lastEvent = "顶上点了 $key"
        }
    }

    internal fun pushCast() {
        nativeBar.castChanged(available = tvBound, casting = tvBound && casting)
    }

    internal fun pushNowPlaying() {
        val state = when {
            !sessionOpen -> "接下来播放"
            playing -> "正在播放"
            else -> "已暂停"
        }
        nativeBar.nowPlayingChanged("示例番名", "第 10 集 · $state", playing)
    }

    fun viewController(): UIViewController = ComposeUIViewController { ProtoApp(this, nativeBar) }
}

/** 顶上一颗系统玻璃按钮: 点了报 [key]; [symbol] 是 SF Symbols 的名字; [group] 相同 (非 0) 的挨着几颗共用一块胶囊玻璃; [imageUrl] 非空时画成圆形的图; [badge] > 0 时挂数字。 */
class TopButton(val key: String, val symbol: String, val group: Int = 0, val imageUrl: String? = null, val badge: Int = 0)

/** 试头像用的一张网上的图 (Bangumi 的默认头像) */
private const val AVATAR_URL = "https://lain.bgm.tv/pic/user/l/icon.jpg"

/** 页面顶上「进详情页」进来时详情页上写的那句 */
internal const val DETAIL_LABEL = "详情页 (推进来的整页)\n底栏应该藏起来"

/** 常驻条在 Compose 页面里的位置与大小 (点) */
internal class MorphRequest(val x: Double, val y: Double, val width: Double, val height: Double)
