/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.wall

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.platform.PhoneAccessoryMenuItem
import me.him188.ani.app.platform.PhoneCardDetails
import me.him188.ani.app.platform.PhoneCardDetailsCallback
import me.him188.ani.app.platform.PhoneCardDropCallback
import me.him188.ani.app.platform.PhoneCardFrame
import me.him188.ani.app.platform.PhoneCardMenu
import me.him188.ani.app.platform.PhoneCardMenuCallback
import me.him188.ani.app.platform.PhoneCardMenuContent
import me.him188.ani.app.platform.PhoneCardMenuSource
import me.him188.ani.app.platform.PhoneCardRemoveItem
import me.him188.ani.app.ui.foundation.PlacedInWindow
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground
import me.him188.ani.app.ui.subject.person.PeoplePreviewTarget
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeHeroText
import me.him188.ani.app.ui.rating.renderScore
import me.him188.ani.app.ui.subject.AiringLabelState
import me.him188.ani.app.ui.subject.SubjectStatusStrings
import me.him188.ani.app.ui.subject.details.sections.groupThousands
import me.him188.ani.app.ui.subject.getSubjectSeasonText
import me.him188.ani.app.ui.subject.renderTotalEpisodeText
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * 海报卡长按出系统的菜单 (iPhone 与 iPad, iOS 14 起; 见 PhoneCardMenuSource): 此刻在屏上的卡把自己登记在这里 (封面在窗口里的框、卡的内容、点了怎么办,
 * 见 [TvWallCardSystemMenuEntry]), 系统长按时按位置来问。开着 ([enabled], 由根上的手机外壳写) 时卡片自己不认长按, 不再弹 Compose 画的收藏菜单。
 *
 * - 预览: 先写卡片上的标题与那行小字, 条目信息查到了换成原名、季度与连载、评分, 下面几行简介 (见 [cardDetails]); 点预览本身同点卡片 (进详情页)。
 * - 详情页的角色与制作人员那一格同样登记 (预览是同一个, 写什么见 [CardPreview]): 菜单只有分享, 拖出去是它在 Bangumi 上的链接 (常驻条与侧边栏不接)。
 * - 订阅动态里一集的剧照同样登记 ([CardPreviewTarget.Episode]): 预览只是那张图, 菜单是播放与图片那几项, 拖出去是这一集的链接。
 * - 菜单: 想看 / 在看 / 看过 / 搁置 / 抛弃, 现在是哪种打勾, 点了改成那种; 本地用户收藏着的条目再多一项「取消追番」
 *   (Bangumi 账号取消不了收藏, 不给)。
 * - 菜单最上面一排: 播放、下载 (进这一部的缓存页)、分享。
 * - 拖出去: 这部在 Bangumi 上的链接 ([shareUrl]); 拖到常驻条或 iPad 的侧边栏上 (Compose 画的落点见 [CardDropTargets]) 松手: 在后台播这一部 (见 PhoneCardMenuSource.dropOnAccessory)。
 */
internal object TvWallCardSystemMenu {
    var enabled: Boolean by mutableStateOf(false)

    /** 主界面画在哪一层 (见 [cardMenuSurface]), 由 TouchCardMenuSync 写: 不在这一层上的卡片在弹窗里 */
    var pageSurface: Any? by mutableStateOf(null)

    /** 给弹窗那一层也挂上菜单 (挂过的不再挂), 由 TouchCardMenuSync 写; null = 平台只有主界面那一份 */
    var attachLayer: ((layer: Any) -> Unit)? by mutableStateOf(null)

    /** 有卡片抬着 (系统菜单开着或拖着): 轮播这时不自动换下一部, 免得收起时落回一张已经换掉的卡上。 */
    var lifted: Boolean by mutableStateOf(false)
        private set

    /**
     * 一块登记着的 (海报卡、轮播、角色 / 制作人员那一格): [preview] 预览写什么, [cover] 那一块此刻在窗口里的框 (像素), [cornerPx] 圆角,
     * [onClick] 点那一块 (点预览同点它), [foreground] 所在的页此刻在不在前台 (见 LocalPageIsForeground)。收着的标签页、被盖住的页面里的照样在组合里、
     * 照样登记着, 框还停在上次摆的位置; 按位置找与落回时只认前台的, 不然长按会抬起别的页上同一位置的那块。
     * [layer] = 在哪个弹窗层上 (null = 主界面): 弹窗盖着的那一页仍是前台的, 两层的卡位置重叠, 各层的长按只认自己那层的卡。
     * [hitArea] 长按认的那一块 (null = 同 [cover]; 列表的一行: 整行认长按, 预览仍从封面抬起)。
     * [menuButton] = 这一块是「⋯」那样的菜单按钮: 长按不出预览 (落在它上面的长按谁都不认), 点了由平台弹这一部的菜单 (见 menuButtonAt)。
     */
    internal class Entry(
        var preview: CardPreview,
        var cover: () -> Rect,
        var cornerPx: Float,
        var foreground: State<Boolean>,
        var layer: Any?,
        var hitArea: (() -> Rect)? = null,
        val menuButton: Boolean = false,
        var onClick: () -> Unit,
    ) {
        /** 是一部番时它的条目 (菜单有收藏、下载); 一集、角色、人物为 null */
        val subjectId: Int? get() = (preview.target as? CardPreviewTarget.Subject)?.subjectId

        /** 拖到常驻条或侧边栏上能播: 一部番或一集 */
        val playable: Boolean get() = preview.target !is CardPreviewTarget.People
    }

    private val cards = mutableMapOf<String, Entry>()
    private var nextKey = 0

    fun newKey(): String = "card-${nextKey++}"

    fun put(key: String, entry: Entry) {
        cards[key] = entry
    }

    fun remove(key: String) {
        cards.remove(key)
    }

    /**
     * 盖在卡片上面的东西 (Compose 画的底栏、常驻条, 见 [cardMenuOccluder]): 按在它们上面不算按在底下的卡上 —— 列表从它们底下滚过,
     * 只按位置找卡的话, 长按常驻条或标签会抬起底下那张卡。只认前台的 (同卡片)。
     */
    internal class Occluder(var foreground: State<Boolean>) {
        val placed = PlacedInWindow()
    }

    private val occluders = mutableListOf<Occluder>()

    fun addOccluder(occluder: Occluder) {
        occluders += occluder
    }

    fun removeOccluder(occluder: Occluder) {
        occluders -= occluder
    }

    private fun occluded(point: Offset): Boolean = occluders.any { it.foreground.value && it.placed.bounds.contains(point) }

    /** 这一下按住到哪了 (见 [deferClick]) */
    private sealed interface Press {
        data object None : Press

        /** 系统来问过要不要出菜单, 还没结果; [click] = 这期间点了卡片, 等结果再做 */
        class Pending(val at: TimeMark, var click: (() -> Unit)? = null) : Press

        /** 菜单出来了 (或拖着): 这一下的点按不算 */
        data object Menu : Press
    }

    private var press: Press = Press.None
    private var clickScope: CoroutineScope? = null

    /**
     * 点了卡片 (或首页轮播画面): 同 iOS 的做法, 系统的菜单与点按不同时发生 —— 按住到菜单出来就只出菜单、松手不算点, 没等菜单出来就松手才算点。
     * 卡片的点按由 Compose 认, 菜单由系统认, 各认各的: 恰好在菜单要出来的那一刻松手时两样都来。所以系统来问过这一下要不要出菜单 (按位置找到了卡) 之后,
     * 这一下的点按先不做, 等系统的结果: 菜单出来了 ([LIFTED]) 丢掉; 没出菜单就结束了 ([ENDED_EARLY]) 再做; 等 [CLICK_HOLD] 还没结果照常做 (不吞点按)。
     * 很快的轻点系统不会来问, 照常当场做。平台没接系统菜单时一律当场做。
     */
    fun deferClick(click: () -> Unit) {
        when (val current = press) {
            Press.None -> click()
            Press.Menu -> logger.info { "Card click ignored: the system menu took this press" }
            is Press.Pending -> {
                // 很久以前问过、一直没结果的 (系统没报回来): 不算这一下的
                val scope = clickScope
                if (current.at.elapsedNow() > PRESS_STALE || scope == null) {
                    press = Press.None
                    click()
                    return
                }
                current.click = click
                scope.launch {
                    delay(CLICK_HOLD)
                    if (press === current && current.click === click) {
                        press = Press.None
                        click()
                    }
                }
            }
        }
    }

    private fun onPressResult(itemKey: String) {
        when (itemKey) {
            LIFTED -> press = Press.Menu
            DROPPED -> press = Press.None
            ENDED_EARLY -> {
                val deferred = (press as? Press.Pending)?.click
                press = Press.None
                deferred?.invoke()
            }
        }
    }

    /**
     * 菜单与预览上的字 (在组合里取好再交进来): 最上面那一排 (播放、下载、分享) 的名字, 分享面板里「在 Safari 中打开」([openInSafari]), 拖到常驻条上方时那句 ([accessoryDropHint], 一个参数: 番名), 各收藏类型的名字与图标 (按菜单里的顺序)、取消追番的三句、
     * 排名与评分人数的格式 ([ratingSummaryFormat] 两个参数: 排名、人数; [ratingCountFormat] 一个参数: 人数)、连载状态的字 [status]。
     */
    class Labels(
        val states: List<State>,
        val remove: String,
        val removeConfirm: String,
        val removeNote: String,
        val ratingSummaryFormat: String,
        val ratingCountFormat: String,
        val status: SubjectStatusStrings,
        val share: String,
        val openInSafari: String,
        val play: String,
        val download: String,
        val accessoryDropHint: String,
        /** 「订阅」那一项的名字 (基础订阅的地方才列, 见 source 的 subscribed) */
        val subscribe: String = "",
        /** 图片那几项的名字与做完后的提示 (一集的剧照) */
        val image: ImageLabels = ImageLabels(),
    ) {
        class State(val type: UnifiedCollectionType, val title: String, val symbol: String)

        class ImageLabels(
            val share: String = "",
            val save: String = "",
            val copy: String = "",
            val saved: String = "",
            val denied: String = "",
            val failed: String = "",
        )
    }

    /**
     * 给系统的那一头: [density] 像素换点 (窗口本身的, 不乘界面缩放, 见 LocalWindowDensity); 文案 [labels] (现取, 换语言后跟着换); 查条目 [subject] (查不到 null), 查本地记着的收藏 [collectionType],
     * 现在能不能取消收藏 [canRemove], 改收藏 [setCollectionType] (取消 = [UnifiedCollectionType.NOT_COLLECTED]), 播这一部 [play]
     * ([background] = 在后台播, 人留在这一页; 播哪一集由它定; 没有能播的集时提示一句并返回 false), 进这一部的缓存页 [download],
     * 查角色 / 人物的简介 [peopleSummary] (查不到 null); 都在 [scope] 里 (主线程)。分享由平台那边自己弹分享面板。
     * [layer] = 这一头管哪个弹窗层上的卡 (null = 主界面, 见 [Entry])。
     */
    fun source(
        density: Float,
        labels: () -> Labels,
        scope: CoroutineScope,
        subject: suspend (subjectId: Int) -> SubjectCollectionInfo?,
        collectionType: (subjectId: Int) -> Flow<UnifiedCollectionType?>,
        canRemove: () -> Boolean,
        setCollectionType: suspend (subjectId: Int, type: UnifiedCollectionType) -> Unit,
        play: suspend (subjectId: Int, background: Boolean) -> Boolean,
        download: (subjectId: Int) -> Unit,
        peopleSummary: suspend (target: PeoplePreviewTarget) -> String?,
        /** 这一部订没订 (还没读出来 null); null = 菜单里不列「订阅」(电视那套订阅界面有自己的入口, 电脑版没有订阅) */
        subscribed: ((subjectId: Int) -> Boolean?)? = null,
        /** 订上 / 取消 (同 TouchBasicSubscribeMenuItem) */
        setSubscribed: (subjectId: Int, subscribe: Boolean, name: String) -> Unit = { _, _, _ -> },
        /** 在后台播这一集 (一集的剧照拖到常驻条或侧边栏上); 播不了时返回 false */
        playEpisode: suspend (subjectId: Int, episodeId: Int) -> Boolean = { _, _ -> false },
        /** 提示一句 (图存好了、没有权限、取不到) */
        toast: (text: String) -> Unit = {},
        layer: Any? = null,
    ): PhoneCardMenuSource = object : PhoneCardMenuSource {
        init {
            // 点按等系统的结果时在这里计时 (见 deferClick)
            clickScope = scope
        }

        fun Rect.toFrame() = PhoneCardFrame(
            left.toDouble() / density, top.toDouble() / density, width.toDouble() / density, height.toDouble() / density,
        )

        /** Swift 那边的点换成窗口里的像素 */
        fun pixels(x: Double, y: Double) = Offset((x * density).toFloat(), (y * density).toFloat())

        override fun hasCardAt(x: Double, y: Double): Boolean {
            val point = pixels(x, y)
            // 盖着卡片的底栏、常驻条在主界面上, 弹窗在它们上面
            if (layer == null && occluded(point)) return false
            if (onMenuButton(point)) return false
            return cards.values.any { isAt(it, point) }
        }

        /** 长按认不认这一块: 这一层、前台的、不是菜单按钮, 点落在它的长按区 (没给时是封面) 里 */
        fun isAt(entry: Entry, point: Offset): Boolean =
            entry.layer == layer && entry.foreground.value && !entry.menuButton && (entry.hitArea ?: entry.cover)().contains(point)

        /** 点落在这一层前台的某个菜单按钮 (「⋯」) 上 */
        fun menuButtonOf(point: Offset): Pair<String, Entry>? = cards.entries
            .firstOrNull { (_, e) -> e.menuButton && e.layer == layer && e.foreground.value && e.cover().contains(point) }
            ?.toPair()

        /** 按在菜单按钮上的长按谁都不认 (那一行的长按区盖着它, 也不出那一行的预览) */
        fun onMenuButton(point: Offset): Boolean = menuButtonOf(point) != null

        override fun cardAt(x: Double, y: Double): PhoneCardMenu? {
            val point = pixels(x, y)
            if (layer == null && occluded(point)) return null
            if (onMenuButton(point)) return null
            // 叠着的取最小的那块 (iPad 的轮播区底下压着首行的卡片: 按在卡片上是那张卡)
            val (key, entry) = cards.entries
                .filter { (_, e) -> isAt(e, point) }
                .minByOrNull { (_, e) -> (e.hitArea ?: e.cover)().let { it.width * it.height } }
                ?.toPair() ?: return null
            logger.info { "Card menu for ${entry.preview.target} ($key)" }
            press = Press.Pending(TimeSource.Monotonic.markNow())
            return menuOf(key, entry)
        }

        override fun menuButtonAt(x: Double, y: Double): PhoneCardMenu? {
            val point = pixels(x, y)
            if (layer == null && occluded(point)) return null
            val (key, entry) = menuButtonOf(point) ?: return null
            logger.info { "Menu button for ${entry.preview.target} ($key)" }
            return menuOf(key, entry)
        }

        override fun cardOf(key: String): PhoneCardMenu? = cards[key]?.let { menuOf(key, it) }

        fun menuOf(key: String, entry: Entry): PhoneCardMenu {
            val preview = entry.preview
            val episode = preview.target as? CardPreviewTarget.Episode
            val share = shareUrl(preview.target)
            return PhoneCardMenu(
                key = key,
                title = preview.title,
                subtitle = preview.subtitle,
                coverUrl = preview.imageUrl.orEmpty(),
                frame = entry.cover().toFrame(),
                cornerRadius = entry.cornerPx.toDouble() / density,
                shareUrl = share,
                shareText = "${preview.title} $share",
                accessoryDropHint = if (entry.playable) labels().accessoryDropHint.replace("%1\$s", preview.title) else "",
                playable = entry.playable,
                imageOnly = episode != null,
                originalImageUrl = episode?.originalImageUrl.orEmpty(),
                coverTopAligned = (preview.target as? CardPreviewTarget.People)?.target is PeoplePreviewTarget.Character,
                openInSafariTitle = labels().openInSafari,
            )
        }

        override fun frameOf(key: String): PhoneCardFrame? =
            cards[key]?.takeIf { it.foreground.value }?.cover()?.takeIf { !it.isEmpty }?.toFrame()

        override fun details(key: String, callback: PhoneCardDetailsCallback) {
            val entry = cards[key] ?: return
            val people = entry.preview.target as? CardPreviewTarget.People
            if (people != null) {
                scope.launch {
                    // 查不到简介也交: 原名照样写上
                    val summary = runCatching { peopleSummary(people.target) }
                        .onFailure { logger.warn("Card menu: failed to load the summary of ${people.target}", it) }
                        .getOrNull()
                    callback.onDetails(peopleDetails(people, summary))
                }
                return
            }
            val subjectId = entry.subjectId ?: return
            scope.launch {
                val info = runCatching { subject(subjectId) }
                    .onFailure { logger.warn("Card menu: failed to load subject $subjectId", it) }
                    .getOrNull() ?: return@launch
                val details = cardDetails(info, entry.preview.title, labels())
                // 打码的卡不换成条目的大图 (预览留着那一块糊的快照)
                callback.onDetails(if (entry.preview.obscured) details.copy(coverUrl = "") else details)
            }
        }

        override fun menu(key: String, callback: PhoneCardMenuCallback) {
            val entry = cards[key] ?: return callback.onMenu(PhoneCardMenuContent(emptyList(), null))
            val subjectId = entry.subjectId
            if (subjectId == null) {
                val episode = entry.preview.target as? CardPreviewTarget.Episode
                if (episode != null) return callback.onMenu(episodeMenu(episode, labels()))
                // 角色、制作人员: 只有分享 (它在 Bangumi 上的页面)
                return callback.onMenu(PhoneCardMenuContent(states = emptyList(), remove = null, actions = listOf(shareItem(labels()))))
            }
            scope.launch {
                val current = runCatching { collectionType(subjectId).first() }.getOrNull()
                val collected = current != null && current != UnifiedCollectionType.NOT_COLLECTED
                val labels = labels()
                callback.onMenu(
                    PhoneCardMenuContent(
                        actions = listOf(
                            // 同 iOS 自带的 app: 最常用的在最左, 分享在最右
                            PhoneAccessoryMenuItem(PhoneCardMenu.PLAY, labels.play, null, "play.fill"),
                            PhoneAccessoryMenuItem(PhoneCardMenu.DOWNLOAD, labels.download, null, "arrow.down.circle"),
                            shareItem(labels),
                        ),
                        states = labels.states.map { state ->
                            PhoneAccessoryMenuItem(
                                MENU_COLLECT_PREFIX + state.type.name, state.title, null, state.symbol,
                                checked = state.type == current,
                            )
                        },
                        subscribe = subscribed?.invoke(subjectId)?.let { on ->
                            PhoneAccessoryMenuItem(MENU_SUBSCRIBE, labels.subscribe, null, if (on) "bell.fill" else "bell", checked = on)
                        },
                        remove = if (collected && canRemove()) {
                            PhoneCardRemoveItem(MENU_REMOVE, labels.remove, labels.removeConfirm, labels.removeNote)
                        } else {
                            null
                        },
                    ),
                )
            }
        }

        override fun onCardMenuAction(key: String, itemKey: String) {
            if (itemKey == LIFTED || itemKey == DROPPED || itemKey == ENDED_EARLY) {
                onPressResult(itemKey)
                lifted = itemKey == LIFTED
                logger.info { "Card $itemKey ($key)" }
                return
            }
            // 图片那几项做完报回来时卡片可能已经不在屏上了, 照样提示
            imageResultText(itemKey, labels)?.let { text ->
                logger.info { "Card $itemKey ($key)" }
                return toast(text)
            }
            val entry = cards[key] ?: return
            logger.info { "Card menu action $itemKey on ${entry.preview.target}" }
            if (itemKey == PhoneCardMenu.PREVIEW) return entry.onClick()
            // 一集: 「播放」同点那一块 (图片那几项与分享由平台那边做)
            if (entry.preview.target is CardPreviewTarget.Episode) {
                if (itemKey == PhoneCardMenu.PLAY) entry.onClick()
                return
            }
            // 以下是一部番的菜单 (角色、人物只有预览)
            val subjectId = entry.subjectId ?: return
            val type = when {
                // 分享面板由平台那边自己弹, 这里只记一行
                itemKey == PhoneCardMenu.SHARE -> return
                itemKey == PhoneCardMenu.PLAY -> {
                    scope.launch { play(subjectId, false) }
                    return
                }

                itemKey == PhoneCardMenu.DOWNLOAD -> return download(subjectId)
                itemKey == MENU_SUBSCRIBE -> {
                    val on = subscribed?.invoke(subjectId) ?: return
                    return setSubscribed(subjectId, !on, entry.preview.title)
                }

                itemKey == MENU_REMOVE -> UnifiedCollectionType.NOT_COLLECTED
                itemKey.startsWith(MENU_COLLECT_PREFIX) ->
                    UnifiedCollectionType.entries.firstOrNull { it.name == itemKey.removePrefix(MENU_COLLECT_PREFIX) } ?: return
                else -> return
            }
            scope.launch {
                runCatching { setCollectionType(subjectId, type) }
                    .onFailure { logger.warn("Failed to set collection of subject $subjectId to $type", it) }
            }
        }

        override fun dropOnAccessory(key: String, callback: PhoneCardDropCallback) {
            val target = cards[key]?.preview?.target
            logger.info { "Card dropped to play in the background: $target ($key)" }
            when (target) {
                is CardPreviewTarget.Subject -> scope.launch { callback.onResult(play(target.subjectId, true)) }
                is CardPreviewTarget.Episode -> scope.launch { callback.onResult(playEpisode(target.subjectId, target.episodeId)) }
                is CardPreviewTarget.People, null -> callback.onResult(false)
            }
        }

        override fun dropPointAt(x: Double, y: Double): PhoneCardFrame? =
            CardDropTargets.dropPointAt(pixels(x, y))?.let { PhoneCardFrame(it.x.toDouble() / density, it.y.toDouble() / density, 0.0, 0.0) }

        override fun onDropHover(key: String?, x: Double, y: Double) {
            val entry = key?.let { cards[it] }?.takeIf { it.playable }
            CardDropTargets.hover = entry?.let {
                CardDropTargets.Hover(
                    hint = labels().accessoryDropHint.replace("%1\$s", it.preview.title),
                    finger = pixels(x, y),
                )
            }
        }
    }

    /** 预览的那一样在 Bangumi 上的页面 (分享、拖出去的链接) */
    private fun shareUrl(target: CardPreviewTarget): String = when (target) {
        is CardPreviewTarget.Subject -> "https://bgm.tv/subject/${target.subjectId}"
        is CardPreviewTarget.Episode -> "https://bgm.tv/ep/${target.episodeId}"
        is CardPreviewTarget.People -> when (val people = target.target) {
            is PeoplePreviewTarget.Person -> "https://bgm.tv/person/${people.personId}"
            is PeoplePreviewTarget.Character -> "https://bgm.tv/character/${people.characterId}"
        }
    }

    private fun shareItem(labels: Labels) = PhoneAccessoryMenuItem(PhoneCardMenu.SHARE, labels.share, null, "square.and.arrow.up")

    /** 一集的菜单: 播放; 有剧照时下面一段是图片那几项 (同 Safari 里长按图片), 没有 (或打着码) 时是分享这一集的链接 */
    private fun episodeMenu(episode: CardPreviewTarget.Episode, labels: Labels): PhoneCardMenuContent {
        val play = PhoneAccessoryMenuItem(PhoneCardMenu.PLAY, labels.play, null, "play.fill")
        if (episode.originalImageUrl == null) {
            return PhoneCardMenuContent(states = emptyList(), remove = null, actions = listOf(play, shareItem(labels)))
        }
        return PhoneCardMenuContent(
            states = emptyList(),
            remove = null,
            actions = listOf(play),
            image = listOf(
                PhoneAccessoryMenuItem(PhoneCardMenu.SHARE_IMAGE, labels.image.share, null, "square.and.arrow.up"),
                PhoneAccessoryMenuItem(PhoneCardMenu.SAVE_IMAGE, labels.image.save, null, "square.and.arrow.down"),
                PhoneAccessoryMenuItem(PhoneCardMenu.COPY_IMAGE, labels.image.copy, null, "doc.on.doc"),
            ),
        )
    }

    /** 平台那边报回来的图片操作的结果写什么; 不是这几样为 null */
    private fun imageResultText(itemKey: String, labels: () -> Labels): String? = when (itemKey) {
        PhoneCardMenu.IMAGE_SAVED -> labels().image.saved
        PhoneCardMenu.IMAGE_DENIED -> labels().image.denied
        PhoneCardMenu.IMAGE_FAILED -> labels().image.failed
        else -> null
    }

    private const val MENU_COLLECT_PREFIX = "collect:"
    private const val MENU_REMOVE = "remove"
    private const val MENU_SUBSCRIBE = "subscribe"
    private const val LIFTED = "lifted"
    private const val DROPPED = "dropped"

    /** 系统的菜单没出来就结束了 (Swift 那边在 willEnd 时菜单没显示过时报) */
    private const val ENDED_EARLY = "menu-ended-early"

    /** 点按至多等系统的结果这么久 */
    private val CLICK_HOLD = 700.milliseconds

    /** 问过之后这么久还没结果的不算这一下的 */
    private val PRESS_STALE = 3.seconds
    private val logger = logger<TvWallCardSystemMenu>()
}

/**
 * 预览上的详细信息: 原名 (卡片标题是中文名时写原名, 反之写中文名; 同标题不写)、「季度 · 连载到 / 看到第几话 · 共几话」(同首页大图那一行)、
 * 评分与「#排名 · 人数 人评分」(没人评过不写)、大图、简介 (同一份条目信息里就有, 不另查)。
 */
internal suspend fun cardDetails(info: SubjectCollectionInfo, cardTitle: String, labels: TvWallCardSystemMenu.Labels): PhoneCardDetails {
    val subject = info.subjectInfo
    val original = listOf(subject.name, subject.nameCn).firstOrNull { it.isNotBlank() && it != cardTitle }.orEmpty()
    val season = if (subject.airDate == PackedDate.Invalid) null else getSubjectSeasonText(subject.airDate)
    val progress = AiringLabelState(info.airingInfo, info.progressInfo).progressText(labels.status)
    val total = renderTotalEpisodeText(info.airingInfo, labels.status)
    val rating = subject.ratingInfo
    val rated = rating.total > 0
    val people = groupThousands(rating.total)
    return PhoneCardDetails(
        originalTitle = original,
        meta = listOfNotNull(season, progress, total).filter { it.isNotBlank() }.distinct().joinToString(" · "),
        score = if (rated) renderScore(rating.score) else "",
        ratingSummary = when {
            !rated -> ""
            rating.rank > 0 -> labels.ratingSummaryFormat.replace("%1\$s", rating.rank.toString()).replace("%2\$s", people)
            else -> labels.ratingCountFormat.replace("%1\$s", people)
        },
        coverUrl = subject.imageLarge,
        summary = cardSummary(subject.summary),
    )
}

/** 预览上的简介: 只排几行, 换行与连着的空白收成一个空格, 截前 [CARD_SUMMARY_MAX_CHARS] 个字。 */
internal fun cardSummary(summary: String): String = summary.replace(WHITESPACE_RUN, " ").trim().take(CARD_SUMMARY_MAX_CHARS)

private val WHITESPACE_RUN = Regex("\\s+")

/** 交给预览的简介最多这么长 (预览上至多排三行) */
internal const val CARD_SUMMARY_MAX_CHARS = 240

/**
 * 这一块盖在海报卡上面: 按在这里不抬起底下的卡 (见 [TvWallCardSystemMenu.Occluder])。手机上的玻璃底栏、常驻条、顶上的玻璃按钮与分类签都经 touchPhoneGlass 挂上;
 * iPad 上是顶栏的玻璃控件 (标签栏、搜索词、筛选钮, 经 tvGlassBackground)、侧边栏那一列、左上角的按钮、轮播的按钮。
 * 在树上就登记着、跟着摆放更新框, 离开时撤掉; 不经重组。平台没接系统菜单时不挂。在组合里调。
 */
internal fun Modifier.cardMenuOccluder(): Modifier = if (TvWallCardSystemMenu.enabled) this then CardMenuOccluderElement else this

private data object CardMenuOccluderElement : ModifierNodeElement<CardMenuOccluderNode>() {
    override fun create(): CardMenuOccluderNode = CardMenuOccluderNode()

    override fun update(node: CardMenuOccluderNode) {}
}

private class CardMenuOccluderNode : Modifier.Node(), GlobalPositionAwareModifierNode, CompositionLocalConsumerModifierNode {
    private val occluder = TvWallCardSystemMenu.Occluder(mutableStateOf(true))

    override fun onAttach() {
        occluder.foreground = currentValueOf(LocalPageIsForeground)
        TvWallCardSystemMenu.addOccluder(occluder)
    }

    override fun onDetach() {
        TvWallCardSystemMenu.removeOccluder(occluder)
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        occluder.placed.place(coordinates)
    }
}

/**
 * 这一块长按出系统的预览 (公共的那一个, 写 [preview], 见 [CardPreview]; 一部番的再带菜单与拖放): 登记进 [TvWallCardSystemMenu]
 * (在组合里就登记着, 离开组合时撤掉)。[cover] 现取那一块在窗口里的框 (像素), [cornerPx] 圆角, [onClick] 点预览 (同点那一块);
 * 所在页在不在前台取 LocalPageIsForeground, 其余跟着重组更新。在弹窗里的 (画在另一层, 见 [cardMenuSurface]) 给那一层也挂上菜单。
 * 平台没接系统菜单时 (见 [TvWallCardSystemMenu.enabled]) 调用方不调。
 * 调了它的那一块自己不认长按 (系统认), 点按经 [TvWallCardSystemMenu.deferClick]。[hitArea] 长按认的那一块 (列表的一行: 整行; 不给同 [cover])。
 * [menuButton] = 登记的是「⋯」那样的菜单按钮 ([cover] 是它的框): 长按不认, 平台在点到它时弹这一部的菜单 (iPhone、iPad 上系统的菜单按钮接住这一下,
 * Compose 那颗收不到点按)。
 */
@Composable
internal fun TvWallCardSystemMenuEntry(
    preview: CardPreview,
    cover: () -> Rect,
    cornerPx: Float,
    onClick: () -> Unit,
    hitArea: (() -> Rect)? = null,
    menuButton: Boolean = false,
) {
    val key = remember { TvWallCardSystemMenu.newKey() }
    val currentClick by rememberUpdatedState(onClick)
    val foreground = LocalPageIsForeground.current
    val surface = cardMenuSurface()
    val layer = surface?.takeIf { it != TvWallCardSystemMenu.pageSurface }
    val entry = remember(key) { TvWallCardSystemMenu.Entry(preview, cover, cornerPx, foreground, layer, hitArea, menuButton) { currentClick() } }
    SideEffect {
        entry.preview = preview
        entry.cover = cover
        entry.cornerPx = cornerPx
        entry.foreground = foreground
        entry.layer = layer
        entry.hitArea = hitArea
    }
    val attachLayer = TvWallCardSystemMenu.attachLayer
    if (layer != null && attachLayer != null) DisposableEffect(layer, attachLayer) {
        attachLayer(layer)
        onDispose { }
    }
    DisposableEffect(key) {
        TvWallCardSystemMenu.put(key, entry)
        onDispose { TvWallCardSystemMenu.remove(key) }
    }
}

/**
 * 轮播这一部登记成一张横卡 (iPhone 的卡片轮播只登记中间那张、iPad 的整幅轮播登记整个轮播区, 都用它; 平台没接系统菜单时不登记):
 * 横卡的预览排成横的 (见 Swift 的 PhoneCardPreviewController), 上面的大图 [imageUrl] 是轮播画着的那张横图 (竖封面裁的、要打码的给 null,
 * 预览只用那一块的快照); 文字 [text] 是这一部 ([subjectId]) 的才用。[area] 现取那一块在窗口里的框 (轮播淡没时给空框, 不认); 点预览 = [onOpen]。
 */
@Composable
internal fun TvCarouselCardMenuEntry(
    subjectId: Int,
    text: TvNativeHeroText?,
    imageUrl: String?,
    area: () -> Rect,
    cornerPx: Float,
    onOpen: () -> Unit,
) {
    if (!TvWallCardSystemMenu.enabled) return
    val own = text?.takeIf { it.subjectId == subjectId }
    TvWallCardSystemMenuEntry(
        preview = CardPreview(
            CardPreviewTarget.Subject(subjectId),
            title = own?.title.orEmpty(),
            subtitle = own?.meta?.joinToString("") { it.text }.orEmpty(),
            imageUrl = imageUrl,
        ),
        cover = area,
        cornerPx = cornerPx,
        onClick = onOpen,
    )
}
