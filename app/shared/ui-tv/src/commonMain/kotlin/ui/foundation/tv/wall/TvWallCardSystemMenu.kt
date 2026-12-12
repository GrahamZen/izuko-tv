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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.platform.PhoneAccessoryMenuItem
import me.him188.ani.app.platform.PhoneCardDetails
import me.him188.ani.app.platform.PhoneCardDetailsCallback
import me.him188.ani.app.platform.PhoneCardFrame
import me.him188.ani.app.platform.PhoneCardMenu
import me.him188.ani.app.platform.PhoneCardMenuCallback
import me.him188.ani.app.platform.PhoneCardMenuContent
import me.him188.ani.app.platform.PhoneCardMenuSource
import me.him188.ani.app.platform.PhoneCardRemoveItem
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCard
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

/**
 * 海报卡长按出系统的菜单 (iPhone iOS 26 起, 见 PhoneCardMenuSource): 此刻在屏上的卡把自己登记在这里 (封面在窗口里的框、卡的内容、点了怎么办,
 * 见 [TvWallCardSystemMenuEntry]), 系统长按时按位置来问。开着 ([enabled], 由根上的手机外壳写) 时卡片自己不认长按, 不再弹 Compose 画的收藏菜单。
 *
 * - 预览: 先写卡片上的标题与那行小字, 条目信息查到了换成原名、季度与连载、评分, 下面几行简介 (见 [cardDetails]); 点预览本身同点卡片 (进详情页)。
 * - 菜单: 想看 / 在看 / 看过 / 搁置 / 抛弃, 现在是哪种打勾, 点了改成那种; 本地用户收藏着的条目再多一项「取消追番」
 *   (Bangumi 账号取消不了收藏, 不给)。
 * - 拖出去: 这部在 Bangumi 上的链接 ([shareUrl])。
 */
internal object TvWallCardSystemMenu {
    var enabled: Boolean by mutableStateOf(false)

    /** 有卡片抬着 (系统菜单开着或拖着): 轮播这时不自动换下一部, 免得收起时落回一张已经换掉的卡上。 */
    var lifted: Boolean by mutableStateOf(false)
        private set

    /**
     * 一张登记着的卡: [card] 写什么, [cover] 封面此刻在窗口里的框 (像素), [cornerPx] 封面圆角, [onClick] 点卡片 (进详情页),
     * [foreground] 卡所在的页此刻在不在前台 (见 LocalPageIsForeground)。收着的标签页、被盖住的页面里的卡照样在组合里、照样登记着,
     * 框还停在上次摆的位置; 按位置找卡与落回时只认前台的, 不然长按会抬起别的页上同一位置的那张。
     */
    internal class Entry(
        var card: TvNativeCard,
        var cover: () -> Rect,
        var cornerPx: Float,
        var foreground: State<Boolean>,
        var onClick: () -> Unit,
    )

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
     * 菜单与预览上的字 (在组合里取好再交进来): 各收藏类型的名字与图标 (按菜单里的顺序)、取消追番的三句、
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
    ) {
        class State(val type: UnifiedCollectionType, val title: String, val symbol: String)
    }

    /**
     * 给系统的那一头: [density] 像素换点; 文案 [labels] (现取, 换语言后跟着换); 查条目 [subject] (查不到 null), 查本地记着的收藏 [collectionType],
     * 现在能不能取消收藏 [canRemove], 改收藏 [setCollectionType] (取消 = [UnifiedCollectionType.NOT_COLLECTED]); 都在 [scope] 里 (主线程)。
     */
    fun source(
        density: Float,
        labels: () -> Labels,
        scope: CoroutineScope,
        subject: suspend (subjectId: Int) -> SubjectCollectionInfo?,
        collectionType: (subjectId: Int) -> Flow<UnifiedCollectionType?>,
        canRemove: () -> Boolean,
        setCollectionType: suspend (subjectId: Int, type: UnifiedCollectionType) -> Unit,
    ): PhoneCardMenuSource = object : PhoneCardMenuSource {
        fun Rect.toFrame() = PhoneCardFrame(
            left.toDouble() / density, top.toDouble() / density, width.toDouble() / density, height.toDouble() / density,
        )

        override fun cardAt(x: Double, y: Double): PhoneCardMenu? {
            val point = Offset((x * density).toFloat(), (y * density).toFloat())
            val (key, entry) = cards.entries
                .firstOrNull { (_, e) -> e.foreground.value && e.card.subjectId != null && e.cover().contains(point) }
                ?.toPair() ?: return null
            val card = entry.card
            val subjectId = card.subjectId ?: return null
            logger.info { "Card menu for subject $subjectId ($key)" }
            return PhoneCardMenu(
                key = key,
                title = card.title,
                subtitle = card.subtitle.orEmpty(),
                coverUrl = card.imageUrl.orEmpty(),
                frame = entry.cover().toFrame(),
                cornerRadius = entry.cornerPx.toDouble() / density,
                shareUrl = shareUrl(subjectId),
                shareText = "${card.title} ${shareUrl(subjectId)}",
            )
        }

        override fun frameOf(key: String): PhoneCardFrame? =
            cards[key]?.takeIf { it.foreground.value }?.cover()?.takeIf { !it.isEmpty }?.toFrame()

        override fun details(key: String, callback: PhoneCardDetailsCallback) {
            val entry = cards[key] ?: return
            val subjectId = entry.card.subjectId ?: return
            scope.launch {
                val info = runCatching { subject(subjectId) }
                    .onFailure { logger.warn("Card menu: failed to load subject $subjectId", it) }
                    .getOrNull() ?: return@launch
                callback.onDetails(cardDetails(info, entry.card.title, labels()))
            }
        }

        override fun menu(key: String, callback: PhoneCardMenuCallback) {
            val subjectId = cards[key]?.card?.subjectId ?: return callback.onMenu(PhoneCardMenuContent(emptyList(), null))
            scope.launch {
                val current = runCatching { collectionType(subjectId).first() }.getOrNull()
                val collected = current != null && current != UnifiedCollectionType.NOT_COLLECTED
                val labels = labels()
                callback.onMenu(
                    PhoneCardMenuContent(
                        states = labels.states.map { state ->
                            PhoneAccessoryMenuItem(
                                MENU_COLLECT_PREFIX + state.type.name, state.title, null, state.symbol,
                                checked = state.type == current,
                            )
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
            if (itemKey == LIFTED || itemKey == DROPPED) {
                lifted = itemKey == LIFTED
                logger.info { "Card $itemKey ($key)" }
                return
            }
            val entry = cards[key] ?: return
            val subjectId = entry.card.subjectId ?: return
            logger.info { "Card menu action $itemKey on subject $subjectId" }
            val type = when {
                itemKey == PhoneCardMenu.PREVIEW -> return entry.onClick()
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
    }

    private fun shareUrl(subjectId: Int) = "https://bgm.tv/subject/$subjectId"

    private const val MENU_COLLECT_PREFIX = "collect:"
    private const val MENU_REMOVE = "remove"
    private const val LIFTED = "lifted"
    private const val DROPPED = "dropped"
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
 * 一张卡登记进 [TvWallCardSystemMenu] (在组合里就登记着, 离开组合时撤掉): [cover] 现取封面在窗口里的框, 所在页在不在前台取
 * LocalPageIsForeground, 其余跟着重组更新。
 */
@Composable
internal fun TvWallCardSystemMenuEntry(card: TvNativeCard, cover: () -> Rect, cornerPx: Float, onClick: () -> Unit) {
    val key = remember { TvWallCardSystemMenu.newKey() }
    val currentClick by rememberUpdatedState(onClick)
    val foreground = LocalPageIsForeground.current
    val entry = remember(key) { TvWallCardSystemMenu.Entry(card, cover, cornerPx, foreground) { currentClick() } }
    SideEffect {
        entry.card = card
        entry.cover = cover
        entry.cornerPx = cornerPx
        entry.foreground = foreground
    }
    DisposableEffect(key) {
        TvWallCardSystemMenu.put(key, entry)
        onDispose { TvWallCardSystemMenu.remove(key) }
    }
}
