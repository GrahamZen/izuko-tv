/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.person

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import dev.chrisbanes.haze.rememberHazeState
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.data.models.person.CharacterDetailsInfo
import me.him188.ani.app.data.models.person.CharacterSubjectInfo
import me.him188.ani.app.data.models.person.InfoboxRowInfo
import me.him188.ani.app.data.models.person.PersonCastInfo
import me.him188.ani.app.data.models.person.PersonDetailsInfo
import me.him188.ani.app.data.models.person.PersonWorkInfo
import me.him188.ani.app.data.models.subject.nameCn
import me.him188.ani.app.ui.comment.CommentState
import me.him188.ani.app.ui.external.placeholder.placeholder
import me.him188.ani.app.ui.foundation.ImageViewer
import me.him188.ani.app.ui.foundation.ImageViewerHandler
import me.him188.ani.app.ui.foundation.rememberImageViewerHandler
import me.him188.ani.app.ui.foundation.AsyncImage
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.ProvideTouchShellUiBehavior
import me.him188.ani.app.ui.foundation.touchShellUiBehavior
import me.him188.ani.app.ui.foundation.focus.tvBringIntoViewOnFocus
import me.him188.ani.app.ui.foundation.ifThen
import me.him188.ani.app.ui.foundation.animation.AniAnimatedVisibility
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.foundation.theme.LocalAppChromeHazeState
import me.him188.ani.app.ui.foundation.theme.appChromeFrostedGlass
import me.him188.ani.app.ui.foundation.theme.appChromeHazeSource
import me.him188.ani.app.ui.foundation.theme.isAppChromeFrostedGlassActive
import me.him188.ani.app.ui.foundation.focus.tvWindowInitialFocus
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.person_details_basic_info
import me.him188.ani.app.ui.lang.person_details_casts
import me.him188.ani.app.ui.lang.person_details_character_subjects
import me.him188.ani.app.ui.lang.person_details_voice_actors
import me.him188.ani.app.ui.lang.person_details_works
import me.him188.ani.app.ui.lang.subject_details_summary
import me.him188.ani.app.ui.subject.details.components.PersonCard
import me.him188.ani.app.ui.subject.details.layout.SubjectDetailsLayoutParams
import me.him188.ani.app.ui.subject.details.sections.CharacterSubjectsGalleryDialog
import me.him188.ani.app.ui.subject.details.sections.PersonCastsGalleryDialog
import me.him188.ani.app.ui.subject.details.sections.PersonWorksGalleryDialog
import me.him188.ani.app.ui.subject.details.sections.SectionHeader
import me.him188.ani.app.ui.subject.details.sections.ViewAllSheet
import org.jetbrains.compose.resources.stringResource

/**
 * 人物 (声优/制作人员) 详情页. 布局断点与条目详情一致 (Compact 单栏 / Medium 双栏 / Expanded 三栏).
 */
@Composable
fun PersonDetailsScreen(
    vm: PersonDetailsViewModel,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
) {
    val details by vm.details.collectAsState()
    val casts = vm.castsPager.collectAsLazyPagingItems()
    val works = vm.worksPager.collectAsLazyPagingItems()

    PeopleDetailsScaffold(
        topBarTitle = details?.person?.displayName ?: "",
        navigationIcon = navigationIcon,
        windowInsets = windowInsets,
        isPlaceholder = details == null,
        sidebarImageUrl = details?.person?.imageLarge,
        sidebarInfo = details?.infobox.orEmpty(),
        titleBlock = { isPlaceholder ->
            PeopleTitleBlock(
                displayName = details?.person?.displayName ?: "",
                originalName = details?.person?.name,
                metaLine = peopleMetaLine(personKindLabel(details?.career.orEmpty()), details?.collects ?: 0),
                isPlaceholder = isPlaceholder,
            )
        },
        summary = details?.person?.summary.orEmpty(),
        // 电视上两排换成原生行 (同预览弹窗): 行往两侧出血中栏给的留白; 平板上页面照上游写法时照上游的行 (点一下就打开)
        centerStrips = { rowsPadding ->
            PersonStrips(casts, works, previewRows = LocalPeoplePreviewRows.current.takeIf { LocalAniUiBehavior.current.focusDrivenNavigation }, previewRowsPadding = rowsPadding)
        },
        commentState = vm.commentState,
        originalCommentsUrl = vm.originalCommentsUrl,
        compactContent = { imageViewer ->
            PersonDetailsContentColumn(
                details, casts, works, vm.commentState,
                originalCommentsUrl = vm.originalCommentsUrl,
                imageViewer = imageViewer,
            )
        },
        modifier = modifier,
    )
}

/**
 * 角色详情页. 布局同 [PersonDetailsScreen].
 */
@Composable
fun CharacterDetailsScreen(
    vm: CharacterDetailsViewModel,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
) {
    val details by vm.details.collectAsState()
    val subjects = vm.subjectsPager.collectAsLazyPagingItems()

    PeopleDetailsScaffold(
        topBarTitle = details?.character?.displayName ?: "",
        navigationIcon = navigationIcon,
        windowInsets = windowInsets,
        isPlaceholder = details == null,
        sidebarImageUrl = details?.character?.imageLarge,
        sidebarInfo = details?.infobox.orEmpty(),
        titleBlock = { isPlaceholder ->
            PeopleTitleBlock(
                displayName = details?.character?.displayName ?: "",
                originalName = details?.character?.name,
                metaLine = peopleMetaLine(characterRoleLabel(details?.role ?: 1), details?.collects ?: 0),
                isPlaceholder = isPlaceholder,
            )
        },
        summary = details?.summary.orEmpty(),
        // 电视上两排换成原生行 (同预览弹窗): 行往两侧出血中栏给的留白; 平板上页面照上游写法时照上游的行 (点一下就打开)
        centerStrips = { rowsPadding ->
            CharacterStrips(details, subjects, previewRows = LocalPeoplePreviewRows.current.takeIf { LocalAniUiBehavior.current.focusDrivenNavigation }, previewRowsPadding = rowsPadding)
        },
        commentState = vm.commentState,
        originalCommentsUrl = vm.originalCommentsUrl,
        compactContent = { imageViewer ->
            CharacterDetailsContentColumn(
                details, subjects, vm.commentState,
                originalCommentsUrl = vm.originalCommentsUrl,
                imageViewer = imageViewer,
            )
        },
        modifier = modifier,
    )
}

/**
 * 人物/角色详情页共用的自适应骨架:
 * - Compact: 单栏 (由 [compactContent] 渲染, 含头部行);
 * - Medium: 左栏 (图片 + 基本信息) + 中栏 (标题/简介/横滑条/评论预览);
 * - Expanded: 评论卡移到右栏.
 *
 * 整页一起滚动, 与条目详情多栏布局一致.
 */
@Composable
internal fun PeopleDetailsScaffold(
    topBarTitle: String,
    navigationIcon: @Composable () -> Unit,
    windowInsets: WindowInsets,
    isPlaceholder: Boolean,
    sidebarImageUrl: String?,
    sidebarInfo: List<InfoboxRowInfo>,
    titleBlock: @Composable (isPlaceholder: Boolean) -> Unit,
    summary: String,
    /**
     * 中栏的横滑条; 参数 = 横滑行 (原生行) 最多往两侧出血多少: 中栏与侧栏之间的栏距. 最左一张聚焦放大时不在中栏边上被裁, 滑过行首的
     * 卡不画进侧栏.
     */
    centerStrips: @Composable (rowsPadding: Dp) -> Unit,
    commentState: CommentState,
    compactContent: @Composable (imageViewer: ImageViewerHandler) -> Unit,
    modifier: Modifier = Modifier,
    originalCommentsUrl: String? = null,
) {
    var showAllComments by rememberSaveable { mutableStateOf(false) }
    // 页面级图片放大: 覆盖整个骨架, 供左栏大图与单栏头部行图片 (经 compactContent 传下去) 点击放大
    val imageViewer = rememberImageViewerHandler()

    BoxWithConstraints(modifier.fillMaxSize()) {
        val layoutParams = SubjectDetailsLayoutParams.calculate(maxWidth)
        // 简介为空的人物 (冷门条目常见) 中栏顶部仍然没有焦点目标, 那就退而落在左栏大图上 —— 它同样在
        // 首屏顶部, 而且本来就可点 (放大看图). 两处只能有一个, 否则两个请求互相抢.
        val entryFocusOnSidebarImage =
            LocalAniUiBehavior.current.focusDrivenNavigation && summary.isBlank()
        val scrollState = rememberScrollState()
        val density = LocalDensity.current
        // 页内标题滚出可视区后切换到粘性标题栏 (M3), 与条目详情多栏一致.
        // 单栏的名字在头部行 (110x147 图片右侧垂直居中), 多栏在中栏标题块首行.
        val titleScrollOutHeight =
            if (layoutParams.isMultiColumn) MULTI_COLUMN_TITLE_HEIGHT else COMPACT_HEADER_TITLE_HEIGHT
        // 单栏: 透明 top bar 已占据顶部空间, 内容直接贴其下方 (与条目详情单栏一致); 不再额外加顶距.
        val contentTopPadding = if (layoutParams.isMultiColumn) layoutParams.contentTopPadding else 0.dp
        val stickyTopBarVisible by remember(scrollState, density, layoutParams) {
            derivedStateOf {
                scrollState.value >
                        with(density) { (contentTopPadding + titleScrollOutHeight).toPx() }
            }
        }
        val topAppBarWindowInsets = windowInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
        val backgroundColor = AniThemeDefaults.pageContentBackgroundColor
        // 沉浸式外壳 (电视 / 平板) 里顶栏与页面同底 (同 AniThemeDefaults.topAppBarColors): surfaceContainer 不在电视换掉的页面底色里, 浅色下是压在灰页面上的一条白带
        val stickyTopBarColor =
            if (LocalAniUiBehavior.current.immersiveShell) backgroundColor else AniThemeDefaults.navigationContainerColor

        // 本页自带一个独立的毛玻璃作用域: 粘性顶栏模糊其下方滚过的内容.
        CompositionLocalProvider(LocalAppChromeHazeState provides rememberHazeState()) {
        val frostedGlassActive = isAppChromeFrostedGlassActive()
        Scaffold(
            topBar = {
                // 返回按钮隐藏时, 顶栏只剩占位 (正文自带大标题块), 整块不渲染
                if (LocalAniUiBehavior.current.showNavigationTopAppBar) {
                Box {
                    // 透明背景的, 总是显示
                    TopAppBar(
                        title = {},
                        navigationIcon = navigationIcon,
                        colors = AniThemeDefaults.topAppBarColors().copy(containerColor = Color.Transparent),
                        windowInsets = topAppBarWindowInsets,
                    )
                    // 有背景和标题的, 仅在页内标题滚出后显示.
                    AniAnimatedVisibility(stickyTopBarVisible && topBarTitle.isNotBlank()) {
                        TopAppBar(
                            title = {
                                Text(topBarTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            modifier = Modifier.appChromeFrostedGlass(
                                enabled = frostedGlassActive,
                                containerColor = stickyTopBarColor,
                            ),
                            navigationIcon = navigationIcon,
                            colors = if (frostedGlassActive) {
                                AniThemeDefaults.topAppBarColors().copy(containerColor = Color.Transparent)
                            } else {
                                AniThemeDefaults.topAppBarColors(containerColor = stickyTopBarColor)
                            },
                            windowInsets = topAppBarWindowInsets,
                        )
                    }
                }
                }
            },
            containerColor = backgroundColor,
            contentWindowInsets = windowInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
        ) { padding ->
            if (!layoutParams.isMultiColumn) {
                val layoutDirection = LocalLayoutDirection.current
                Column(
                    Modifier
                        .fillMaxSize()
                        // 毛玻璃粘性顶栏的模糊来源.
                        .appChromeHazeSource(backgroundColor = backgroundColor)
                        // top padding 放在滚动内容内, 让内容可以滚动到顶栏下方 (与条目详情单栏一致).
                        .padding(
                            start = padding.calculateStartPadding(layoutDirection),
                            end = padding.calculateEndPadding(layoutDirection),
                        )
                        .verticalScroll(scrollState, flingBehavior = tvTouchFlingBehavior())
                        .padding(top = padding.calculateTopPadding())
                        .padding(horizontal = layoutParams.contentHorizontalPadding)
                        // 底部让开的 (手势条、手机的底栏) 也放在滚动内容内: 内容能滚到底栏下面透着, 最后一行滚得上来
                        .padding(
                            top = contentTopPadding,
                            bottom = layoutParams.contentBottomPadding + padding.calculateBottomPadding(),
                        ),
                ) {
                    compactContent(imageViewer)
                }
            } else {
                Row(
                    Modifier
                        .fillMaxSize()
                        // 毛玻璃粘性顶栏的模糊来源 (多栏内容不延伸到顶栏下方, 采样到页面背景).
                        .appChromeHazeSource(backgroundColor = backgroundColor)
                        .padding(padding)
                        .verticalScroll(scrollState, flingBehavior = tvTouchFlingBehavior())
                        .padding(
                            start = layoutParams.contentHorizontalPadding,
                            end = layoutParams.contentHorizontalPadding,
                            top = contentTopPadding,
                            bottom = layoutParams.contentBottomPadding,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(layoutParams.columnSpacing),
                ) {
                    // 左栏: 图片 + 基本信息
                    Column(
                        Modifier.width(layoutParams.sidebarWidth),
                        verticalArrangement = Arrangement.spacedBy(layoutParams.sidebarItemSpacing),
                    ) {
                        // 定稿: 固定宽度, 高按原图比例自适应 (加载前用 340:482 占位)
                        var coverAspect by remember(sidebarImageUrl) { mutableStateOf(340f / 482f) }
                        val onClickSidebarImage = imageViewer.viewImageOrNull(sidebarImageUrl)
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(coverAspect.coerceIn(0.4f, 1.6f))
                                .clip(MaterialTheme.shapes.medium)
                                .then(
                                    if (onClickSidebarImage != null) {
                                        Modifier.clickable(onClick = onClickSidebarImage)
                                    } else {
                                        Modifier
                                    },
                                )
                                // 没有简介时这张图就是进页落点 (见中栏顶部块那处的说明)
                                .ifThen(entryFocusOnSidebarImage && onClickSidebarImage != null) {
                                    tvWindowInitialFocus()
                                }
                                .placeholder(isPlaceholder),
                        ) {
                            AsyncImage(
                                model = sidebarImageUrl,
                                contentDescription = null,
                                modifier = Modifier.matchParentSize(),
                                contentScale = ContentScale.Fit,
                                onSuccess = { result ->
                                    if (result.width > 0 && result.height > 0) {
                                        coverAspect = result.width.toFloat() / result.height
                                    }
                                },
                            )
                        }
                        if (sidebarInfo.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    stringResource(Lang.person_details_basic_info),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                PeopleInfoTable(sidebarInfo)
                            }
                        }
                    }

                    // 中栏
                    Column(
                        Modifier.weight(1f).widthIn(max = 840.dp),
                        verticalArrangement = Arrangement.spacedBy(layoutParams.sectionSpacing),
                    ) {
                        // 焦点驱动形态: 顶部内容块 (标题/简介) 获得焦点时滚动归零, 露出左栏大图与
                        // 标题顶部 (滚动纯靠焦点驱动, 到不了不可聚焦的图片/标题; 同人物预览弹窗的处理).
                        // 指针设备不能这么做: 鼠标点简介展开也会给它焦点, 不应跟着跳回顶部
                        val focusDriven = LocalAniUiBehavior.current.focusDrivenNavigation
                        val scope = rememberCoroutineScope()
                        Column(
                            Modifier.ifThen(focusDriven) {
                                onFocusChanged {
                                    if (it.hasFocus) scope.launch { scrollState.animateScrollTo(0) }
                                }
                            },
                            verticalArrangement = Arrangement.spacedBy(layoutParams.sectionSpacing),
                        ) {
                            titleBlock(isPlaceholder)
                            if (summary.isNotBlank()) {
                                // **进页落点**. 本页是从移动端迁过来的, 原先没有落点, 焦点由 AniAppContent
                                // 的全局兜底按几何挑一个送进来 —— 而这一页在数据到达前中栏**一个焦点目标都
                                // 没有** (标题块是纯文字; 出演 / 作品两条在 `itemCount == 0` 时整块 return),
                                // 只有页底的评论区恒有一个"查看全部". 于是兜底只能挑它, 表现就是"进页看不到
                                // 焦点框 (它在视口外), 一按下键画面瞬间跳到最底下" (用户 2026-09-17).
                                //
                                // 落点挂在**简介**上而不是外层那个 Column: 请求悬挂到锚点附着事件, 挂在恒在的
                                // 容器上会在数据到达前就被消化掉 (那一刻它进不去任何子节点, 失败且不会重来),
                                // 挂在"数据到了才组合"的节点上才正好赶上. 简介落焦还会触发上面那个
                                // animateScrollTo(0), 画面一并回到顶部.
                                PeopleSummarySection(
                                    summary,
                                    Modifier.ifThen(focusDriven) { tvWindowInitialFocus() },
                                )
                            }
                        }
                        centerStrips(layoutParams.columnSpacing)
                        if (!layoutParams.showRail) {
                            PersonCommentsSection(commentState, onShowAll = { showAllComments = true })
                        }
                    }

                    // 右栏 (仅三栏): 评论卡
                    if (layoutParams.showRail) {
                        Surface(
                            Modifier.width(layoutParams.railWidth),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            PersonCommentsSection(
                                commentState,
                                onShowAll = { showAllComments = true },
                                // 对齐修正后的设计稿 rail 卡 (视觉: 标题字形距顶 ~21, 距侧 20):
                                // 标题行自带 ~17dp 顶空 (TextButton min 40dp 居中 + 行框留白, 截图实测),
                                // 故 top=4; 左右 20 / 下 18 与设计稿一致.
                                Modifier.padding(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 18.dp),
                            )
                        }
                    }
                }
            }
        }
        }

        // 页面级大图查看器, 覆盖整个骨架 (含顶栏).
        ImageViewer(imageViewer) { imageViewer.clear() }
    }

    if (showAllComments) {
        PersonCommentsSheet(
            commentState,
            onDismissRequest = { showAllComments = false },
            originalCommentsUrl = originalCommentsUrl,
        )
    }
}

/**
 * 图片 URL 非空且提供了查看器时, 返回打开该图片的点击回调; 否则返回 `null` (图片不可点击).
 */
private fun ImageViewerHandler?.viewImageOrNull(imageUrl: String?): (() -> Unit)? {
    val handler = this ?: return null
    val url = imageUrl?.takeIf { it.isNotBlank() } ?: return null
    return { handler.viewImage(url) }
}

/** 单栏头部行里名字的大致底部位置 (110x147 图片右侧垂直居中), 用于估算标题滚出的时机. */
private val COMPACT_HEADER_TITLE_HEIGHT = 96.dp

/** 多栏中栏标题块首行 (headlineMedium) 约一行的高度. */
private val MULTI_COLUMN_TITLE_HEIGHT = 40.dp

/**
 * 人物详情单栏内容列 (Compact 页与侧边预览共用). 不含滚动.
 */
@Composable
internal fun PersonDetailsContentColumn(
    details: PersonDetailsInfo?,
    casts: LazyPagingItems<PersonCastInfo>,
    works: LazyPagingItems<PersonWorkInfo>,
    commentState: CommentState,
    originalCommentsUrl: String? = null,
    modifier: Modifier = Modifier,
    navigation: PeopleDetailsNavigation = rememberPeopleDetailsNavigation(),
    /** 页面级图片放大; 由调用方 (详情页骨架 / 预览弹窗) 持有. */
    imageViewer: ImageViewerHandler? = null,
    /**
     * 顶部内容块 (头图行 + 简介) 获得焦点时回调. TV 预览弹窗用它把滚动归零:
     * 头图/名字不可聚焦, 焦点驱动的滚动到不了它们, 上移聚焦到简介时若不整体滚回
     * 顶部, 头图只露出一截 (与详情页"焦点回 Hero 滚回顶部"同一处理).
     */
    onTopContentFocused: (() -> Unit)? = null,
    /** 预览弹窗 (TV) 的原生横滑行, 见 [PeoplePreviewRows]; null = Compose 的行. */
    previewRows: PeoplePreviewRows? = null,
    /** 调用方给这一列的水平留白: [previewRows] 的行往两侧出血这么多, 到弹窗边上. */
    previewRowsPadding: Dp = 0.dp,
) {
    var showAllComments by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(
            Modifier.onFocusChanged { if (it.hasFocus) onTopContentFocused?.invoke() },
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            PeopleHeaderRow(
                imageUrl = details?.person?.imageLarge,
                displayName = details?.person?.displayName ?: "",
                originalName = details?.person?.name,
                metaLine = peopleMetaLine(personKindLabel(details?.career.orEmpty()), details?.collects ?: 0),
                isPlaceholder = details == null,
                onClickImage = imageViewer.viewImageOrNull(details?.person?.imageLarge),
            )
            details?.person?.summary?.takeIf { it.isNotBlank() }?.let { summaryText ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(stringResource(Lang.subject_details_summary))
                    PeopleSummarySection(summaryText)
                }
            }
        }
        details?.infobox?.takeIf { it.isNotEmpty() }?.let { rows ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionHeader(stringResource(Lang.person_details_basic_info))
                PeopleInfoTable(rows)
            }
        }
        PersonStrips(casts, works, navigation, previewRows, previewRowsPadding)
        PersonCommentsSection(commentState, onShowAll = { showAllComments = true })
    }
    if (showAllComments) {
        PersonCommentsSheet(
            commentState,
            onDismissRequest = { showAllComments = false },
            originalCommentsUrl = originalCommentsUrl,
        )
    }
}

/**
 * 人物详情的两个横滑条: 出演角色 / 参与作品 (+ 各自的查看全部 sheet). [previewRows] 非 null 时 (电视: 预览弹窗与整页) 两条都换成原生行:
 * 出演角色是圆头像 (角色头像 + 名字 + 作品名), 参与作品是海报 (作品 + 职位).
 */
@Composable
private fun PersonStrips(
    casts: LazyPagingItems<PersonCastInfo>,
    works: LazyPagingItems<PersonWorkInfo>,
    navigation: PeopleDetailsNavigation = rememberPeopleDetailsNavigation(),
    previewRows: PeoplePreviewRows? = null,
    previewRowsPadding: Dp = 0.dp,
) {
    var showAllCasts by rememberSaveable { mutableStateOf(false) }
    var showAllWorks by rememberSaveable { mutableStateOf(false) }
    val nsfw = rememberNsfwPolicy()

    PeopleStripSection(
        stringResource(Lang.person_details_casts),
        casts,
        onViewAll = { showAllCasts = true },
        nativeRow = previewRows?.let { rows ->
            {
                val snapshot = casts.itemSnapshotList
                val items = remember(snapshot) {
                    snapshot.map { cast ->
                        cast?.let { PeopleRowItem(it.character.imageMedium, it.character.displayName, it.subject.displayName) }
                    }
                }
                rows.PeopleRow(
                    items,
                    onClick = { i -> casts.peek(i)?.let { navigation.onClickCharacter(it.character.id) } },
                    onBind = { i -> if (i < casts.itemCount) casts[i] },
                    contentPadding = previewRowsPadding,
                    modifier = Modifier,
                )
            }
        },
    ) { cast, itemModifier ->
        PeoplePortraitCard(
            imageUrl = cast.character.imageMedium,
            name = cast.character.displayName,
            caption = cast.subject.displayName,
            onClick = { navigation.onClickCharacter(cast.character.id) },
            modifier = itemModifier,
            preview = cast.character.cardPreview(cast.subject.displayName),
        )
    }
    PeopleStripSection(
        stringResource(Lang.person_details_works),
        works,
        onViewAll = { showAllWorks = true },
        nativeRow = previewRows?.let { rows ->
            {
                val snapshot = works.itemSnapshotList
                val items = remember(snapshot) {
                    snapshot.map { work ->
                        work?.let {
                            PosterRowItem(
                                it.subject.imageLarge, it.subject.displayName, it.positions.firstNotNullOfOrNull { p -> p.nameCn },
                                subjectId = it.subject.subjectId,
                            )
                        }
                    }
                }
                rows.PosterRow(
                    items,
                    onClick = { i -> works.peek(i)?.let { navigation.onClickSubject(it.subject) } },
                    onBind = { i -> if (i < works.itemCount) works[i] },
                    contentPadding = previewRowsPadding,
                    modifier = Modifier,
                )
            }
        },
    ) { work, itemModifier ->
        PeopleSubjectCard(
            subject = work.subject,
            caption = work.positions.firstNotNullOfOrNull { it.nameCn },
            onClick = { navigation.onClickSubject(work.subject) },
            modifier = itemModifier,
            preview = work.subject.cardPreview(work.positions.firstNotNullOfOrNull { it.nameCn }, nsfw.blurs(work.subject.subjectId)),
        )
    }

    // 电视 / 平板的居中弹窗形态是圆头像 / 海报画廊 (平板上页面照上游写法, 弹窗仍同详情页, 见 touchShellUiBehavior)
    if (touchShellUiBehavior.panelsAsCenteredDialogs) {
        ProvideTouchShellUiBehavior {
            if (showAllCasts) PersonCastsGalleryDialog(casts, navigation, onDismissRequest = { showAllCasts = false })
            if (showAllWorks) PersonWorksGalleryDialog(works, navigation, onDismissRequest = { showAllWorks = false })
        }
        return
    }
    if (showAllCasts) {
        ViewAllSheet(
            title = stringResource(Lang.person_details_casts),
            items = casts,
            onDismissRequest = { showAllCasts = false },
        ) { cast ->
            PersonCard(
                avatarUrl = cast.character.imageMedium,
                name = cast.character.displayName,
                relation = cast.subject.displayName,
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .clickable { navigation.onClickCharacter(cast.character.id) },
            )
        }
    }
    if (showAllWorks) {
        ViewAllSheet(
            title = stringResource(Lang.person_details_works),
            items = works,
            onDismissRequest = { showAllWorks = false },
        ) { work ->
            PersonCard(
                avatarUrl = work.subject.imageLarge,
                name = work.subject.displayName,
                relation = work.positions.mapNotNull { it.nameCn }.distinct().joinToString(stringResource(Lang.list_separator)),
                avatarDownsampleLongEdgePx = rememberNsfwPolicy().coverDownsample(work.subject.subjectId),
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .clickable { navigation.onClickSubject(work.subject) },
            )
        }
    }
}

/**
 * 角色详情单栏内容列 (Compact 页与侧边预览共用). 不含滚动.
 */
@Composable
internal fun CharacterDetailsContentColumn(
    details: CharacterDetailsInfo?,
    subjects: LazyPagingItems<CharacterSubjectInfo>,
    commentState: CommentState,
    originalCommentsUrl: String? = null,
    modifier: Modifier = Modifier,
    navigation: PeopleDetailsNavigation = rememberPeopleDetailsNavigation(),
    /** 页面级图片放大; 由调用方 (详情页骨架 / 预览弹窗) 持有. */
    imageViewer: ImageViewerHandler? = null,
    /** 顶部内容块获得焦点时回调, 语义见 [PersonDetailsContentColumn]. */
    onTopContentFocused: (() -> Unit)? = null,
    /** 同 [PersonDetailsContentColumn] 的同名参数. */
    previewRows: PeoplePreviewRows? = null,
    previewRowsPadding: Dp = 0.dp,
) {
    var showAllComments by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(
            Modifier.onFocusChanged { if (it.hasFocus) onTopContentFocused?.invoke() },
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            PeopleHeaderRow(
                imageUrl = details?.character?.imageLarge,
                displayName = details?.character?.displayName ?: "",
                originalName = details?.character?.name,
                metaLine = peopleMetaLine(characterRoleLabel(details?.role ?: 1), details?.collects ?: 0),
                isPlaceholder = details == null,
                onClickImage = imageViewer.viewImageOrNull(details?.character?.imageLarge),
            )
            details?.summary?.takeIf { it.isNotBlank() }?.let { summaryText ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(stringResource(Lang.subject_details_summary))
                    PeopleSummarySection(summaryText)
                }
            }
        }
        details?.infobox?.takeIf { it.isNotEmpty() }?.let { rows ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionHeader(stringResource(Lang.person_details_basic_info))
                PeopleInfoTable(rows)
            }
        }
        CharacterStrips(details, subjects, navigation, previewRows, previewRowsPadding)
        PersonCommentsSection(commentState, onShowAll = { showAllComments = true })
    }
    if (showAllComments) {
        PersonCommentsSheet(
            commentState,
            onDismissRequest = { showAllComments = false },
            originalCommentsUrl = originalCommentsUrl,
        )
    }
}

/**
 * 角色详情的两个横滑条: 声优 / 出演作品 (+ 查看全部 sheet). [previewRows] 非 null 时 (电视: 预览弹窗与整页) 两条都换成原生行:
 * 声优是圆头像 (原版在前, 见 sortedByOriginalCast), 出演作品是海报 (作品 + 主角 / 配角).
 */
@Composable
private fun CharacterStrips(
    details: CharacterDetailsInfo?,
    subjects: LazyPagingItems<CharacterSubjectInfo>,
    navigation: PeopleDetailsNavigation = rememberPeopleDetailsNavigation(),
    previewRows: PeoplePreviewRows? = null,
    previewRowsPadding: Dp = 0.dp,
) {
    var showAllSubjects by rememberSaveable { mutableStateOf(false) }
    val nsfw = rememberNsfwPolicy()

    val actors = details?.character?.actors.orEmpty()
    if (actors.isNotEmpty()) {
        Column(
            Modifier.ifThen(previewRows != null) { tvBringIntoViewOnFocus() },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionHeader(stringResource(Lang.person_details_voice_actors))
            if (previewRows != null) {
                val items = remember(actors) { actors.map { PeopleRowItem(it.imageMedium, it.displayName, "") } }
                previewRows.PeopleRow(
                    items,
                    onClick = { i -> actors.getOrNull(i)?.let { navigation.onClickPerson(it.id) } },
                    onBind = {},
                    contentPadding = previewRowsPadding,
                    modifier = Modifier,
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (actor in actors) {
                        PeoplePortraitCard(
                            imageUrl = actor.imageMedium,
                            name = actor.displayName,
                            caption = null,
                            onClick = { navigation.onClickPerson(actor.id) },
                            width = 76.dp,
                            circleCrop = true,
                            preview = actor.cardPreview(null),
                        )
                    }
                }
            }
        }
    }
    PeopleStripSection(
        stringResource(Lang.person_details_character_subjects),
        subjects,
        onViewAll = { showAllSubjects = true },
        nativeRow = previewRows?.let { rows ->
            {
                val snapshot = subjects.itemSnapshotList
                val items = remember(snapshot) {
                    snapshot.map { item ->
                        item?.let { PosterRowItem(it.subject.imageLarge, it.subject.displayName, it.role.nameCn, subjectId = it.subject.subjectId) }
                    }
                }
                rows.PosterRow(
                    items,
                    onClick = { i -> subjects.peek(i)?.let { navigation.onClickSubject(it.subject) } },
                    onBind = { i -> if (i < subjects.itemCount) subjects[i] },
                    contentPadding = previewRowsPadding,
                    modifier = Modifier,
                )
            }
        },
    ) { item, itemModifier ->
        PeopleSubjectCard(
            subject = item.subject,
            caption = item.role.nameCn,
            onClick = { navigation.onClickSubject(item.subject) },
            modifier = itemModifier,
            preview = item.subject.cardPreview(item.role.nameCn, nsfw.blurs(item.subject.subjectId)),
        )
    }

    // 平板上页面照上游写法, 弹窗仍同详情页 (见 touchShellUiBehavior)
    if (touchShellUiBehavior.panelsAsCenteredDialogs) {
        ProvideTouchShellUiBehavior {
            if (showAllSubjects) CharacterSubjectsGalleryDialog(subjects, navigation, onDismissRequest = { showAllSubjects = false })
        }
        return
    }
    if (showAllSubjects) {
        ViewAllSheet(
            title = stringResource(Lang.person_details_character_subjects),
            items = subjects,
            onDismissRequest = { showAllSubjects = false },
        ) { item ->
            PersonCard(
                avatarUrl = item.subject.imageLarge,
                name = item.subject.displayName,
                relation = item.role.nameCn,
                avatarDownsampleLongEdgePx = rememberNsfwPolicy().coverDownsample(item.subject.subjectId),
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .clickable { navigation.onClickSubject(item.subject) },
            )
        }
    }
}
