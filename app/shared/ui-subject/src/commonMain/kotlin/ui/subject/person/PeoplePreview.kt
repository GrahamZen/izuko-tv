/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.person

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.launch
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.ui.foundation.ImageViewer
import me.him188.ani.app.ui.foundation.ImageViewerBackHandler
import me.him188.ani.app.ui.foundation.ImageViewerHandler
import me.him188.ani.app.ui.foundation.rememberImageViewerHandler
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.tv.LocalTvReadableBlocks
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.widgets.aniPanelTitleStyle
import me.him188.ani.app.ui.foundation.widgets.aniVerticalScrollFade
import me.him188.ani.app.ui.foundation.ifThen
import me.him188.ani.app.ui.foundation.widgets.AniFocusIconButton
import me.him188.ani.app.ui.foundation.widgets.ModalSideSheet
import me.him188.ani.app.ui.foundation.widgets.rememberModalSideSheetState
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.person_details_open_full_page
import org.jetbrains.compose.resources.stringResource

/** 点击人物/角色时要打开的目标. */
@Immutable
sealed class PeoplePreviewTarget {
    data class Person(val personId: Int) : PeoplePreviewTarget()
    data class Character(val characterId: Int) : PeoplePreviewTarget()
}

/**
 * 非 null 时, 点击人物/角色先打开侧边预览 (中大屏, 方案C); 为 null 时直接导航到全页.
 *
 * 由 [PeoplePreviewHost] 在多栏布局下提供.
 */
val LocalPeoplePreviewHandler = staticCompositionLocalOf<((PeoplePreviewTarget) -> Unit)?> { null }

/**
 * 跨导航保留预览目标 ([PeoplePreviewHost] 用).
 *
 * 预览里的作品/角色卡片会导航到全屏的条目详情页, 那一下宿主页面被 NavHost 销毁; 用 `remember`
 * 记目标的话返回时预览不见了, 焦点也只能落回页面默认位置 —— 用户报过"点开弹窗按理说应该回到弹窗".
 * 头部「打开完整页面」是另一回事: 它先 `onDismissImmediately()` 清掉目标再导航, 返回时不会重开.
 *
 * 存的是 (类型, id) 两个 Int: commonMain 里 `rememberSaveable` 只保证基元类型可存.
 */
private val PeoplePreviewTargetSaver: Saver<PeoplePreviewTarget?, Any> = listSaver(
    save = { target ->
        when (target) {
            null -> emptyList()
            is PeoplePreviewTarget.Person -> listOf(PREVIEW_KIND_PERSON, target.personId)
            is PeoplePreviewTarget.Character -> listOf(PREVIEW_KIND_CHARACTER, target.characterId)
        }
    },
    restore = { saved ->
        val kind = saved.getOrNull(0)
        val id = saved.getOrNull(1)
        when {
            kind == null || id == null -> null // 无保存值: 交回初值 null (预览本来就没开)
            kind == PREVIEW_KIND_PERSON -> PeoplePreviewTarget.Person(id)
            else -> PeoplePreviewTarget.Character(id)
        }
    },
)

private const val PREVIEW_KIND_PERSON = 0
private const val PREVIEW_KIND_CHARACTER = 1

/** 统一的人物/角色点击行为: 有预览环境则开侧边预览, 否则导航到全页. */
@Composable
fun rememberPeopleClickHandler(): (PeoplePreviewTarget) -> Unit {
    val preview = LocalPeoplePreviewHandler.current
    val navigator = LocalNavigator.current
    return remember(preview, navigator) {
        { target ->
            when {
                preview != null -> preview(target)
                target is PeoplePreviewTarget.Person -> navigator.navigatePersonDetails(target.personId)
                target is PeoplePreviewTarget.Character -> navigator.navigateCharacterDetails(target.characterId)
            }
        }
    }
}

/**
 * 在 [content] 范围内启用人物/角色侧边预览: 提供 [LocalPeoplePreviewHandler],
 * 并在有目标时渲染右侧 modal side sheet. 仅应在中大屏布局使用.
 *
 * 电视与平板 (居中弹窗形态)、手机上的电视界面 (见 isTouchPhone) 上不开预览, 原样交给外层: 点人物直接进整页. 电视播放器里的人物页是它自己的叠层 (ui-tv 的 TvPlayerDetailLayers), 不经过这里.
 */
@Composable
fun PeoplePreviewHost(content: @Composable () -> Unit) {
    if (LocalAniUiBehavior.current.panelsAsCenteredDialogs || isTouchPhone()) return content()
    // 跨导航保留: 见 [PeoplePreviewTargetSaver]
    var target by rememberSaveable(stateSaver = PeoplePreviewTargetSaver) {
        mutableStateOf<PeoplePreviewTarget?>(null)
    }
    CompositionLocalProvider(LocalPeoplePreviewHandler provides { target = it }) {
        content()
        // 预览自己也在 provider 之内: 预览里的人物 / 角色圆头像拿得到 [LocalPeoplePreviewHandler], 点了换成看那个人的预览
        // (同一个 target, 不叠栈: 返回键一步关掉整个预览); 拿不到时 [rememberPeopleClickHandler] 会导航去整页,
        // 同一个圆头像在页面上与预览里两种行为. 进整页的入口只有 [PeoplePreviewBody] 头部的「打开完整页面」.
        target?.let { current ->
            PeoplePreviewSideSheet(current, onDismissRequest = { target = null })
        }
    }
}

/**
 * 右侧 modal side sheet, 内容复用单栏详情列; 头部提供「打开完整页面」与关闭.
 */
@Composable
private fun PeoplePreviewSideSheet(
    target: PeoplePreviewTarget,
    onDismissRequest: () -> Unit,
) {
    val state = rememberModalSideSheetState()
    val imageViewer = rememberImageViewerHandler()
    ModalSideSheet(
        onDismiss = onDismissRequest,
        modifier = Modifier.width(412.dp),
        state = state,
        shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        // 必须放在 sheet (Dialog) 内, 否则覆盖层会被 Dialog 挡住; 用 overlay 让移动端的查看器覆盖整个窗口而不只是 sheet
        overlay = {
            ImageViewer(imageViewer) { imageViewer.clear() }
            ImageViewerBackHandler(imageViewer)
        },
    ) {
        PeoplePreviewBody(target, imageViewer, onClose = { state.close() }, onDismissImmediately = onDismissRequest)
    }
}

/**
 * 预览的内容: 头部 (名字 + 「打开完整页面」, 指针设备另有关闭) 与单栏详情列. 电视播放器在胶囊上方的叠层里也用它 (ui-tv 的 TvPlayerDetailLayers).
 */
@Composable
fun PeoplePreviewBody(
    target: PeoplePreviewTarget,
    imageViewer: ImageViewerHandler,
    /** 头部关闭按钮: 侧边形态传 `state.close()` 以播退场动画; 焦点驱动的界面 (电视播放器的叠层) 不显示该按钮. */
    onClose: () -> Unit,
    /** 「打开完整页面」前立即关掉预览, 两种形态都不播退场动画 (下一帧就换页了). */
    onDismissImmediately: () -> Unit,
    /** 横滑行的另一套实现 (TV 的原生行), 见 [PeoplePreviewRows]; null = Compose 的行. */
    rows: PeoplePreviewRows? = null,
) {
    val navigator = LocalNavigator.current
    when (target) {
        is PeoplePreviewTarget.Person -> PersonPreviewContent(
            target.personId,
            imageViewer,
            onOpenFullPage = {
                onDismissImmediately()
                navigator.navigatePersonDetails(target.personId)
            },
            onDismissRequest = onClose,
            rows = rows,
        )

        is PeoplePreviewTarget.Character -> CharacterPreviewContent(
            target.characterId,
            imageViewer,
            onOpenFullPage = {
                onDismissImmediately()
                navigator.navigateCharacterDetails(target.characterId)
            },
            onDismissRequest = onClose,
            rows = rows,
        )
    }
}

@Composable
private fun PersonPreviewContent(
    personId: Int,
    imageViewer: ImageViewerHandler,
    onOpenFullPage: () -> Unit,
    onDismissRequest: () -> Unit,
    rows: PeoplePreviewRows?,
) {
    val vm = viewModel<PersonDetailsViewModel>(key = "person-preview-$personId") { PersonDetailsViewModel(personId) }
    val details by vm.details.collectAsState()
    // 焦点驱动的滚动到不了不可聚焦的头图/名字: 顶部内容块 (头图+简介) 或头部
    // 按钮获得焦点时整体滚回顶部, 露出完整头图.
    // 指针设备不能这么做: 鼠标点简介展开也会给它焦点, 不应跟着跳回顶部.
    // 长内容能停焦点翻页的地方 (LocalTvReadableBlocks) 也不回顶: 焦点在简介正文与「显示更多」之间挪也会触发, 把正在读的那段拽回顶上
    val focusDriven = LocalAniUiBehavior.current.focusDrivenNavigation
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val scrollToTop: () -> Unit = { scope.launch { scrollState.animateScrollTo(0) } }
    Column {
        PreviewSheetHeader(
            details?.person?.displayName ?: "", onOpenFullPage, onDismissRequest,
            onHeaderFocused = if (focusDriven) scrollToTop else ({}),
        )
        Column(
            Modifier.fillMaxWidth().aniVerticalScrollFade(scrollState).verticalScroll(scrollState),
        ) {
            PersonDetailsContentColumn(
                details = details,
                casts = vm.castsPager.collectAsLazyPagingItems(),
                works = vm.worksPager.collectAsLazyPagingItems(),
                commentState = vm.commentState,
                originalCommentsUrl = vm.originalCommentsUrl,
                modifier = Modifier.padding(horizontal = PEOPLE_PREVIEW_CONTENT_PADDING).padding(bottom = 16.dp),
                // 预览内点击跳转前先关闭预览
                navigation = rememberPeopleDetailsNavigation(onBeforeNavigate = onDismissRequest),
                imageViewer = imageViewer,
                onTopContentFocused = if (focusDriven && !LocalTvReadableBlocks.current) scrollToTop else null,
                previewRows = rows,
                previewRowsPadding = PEOPLE_PREVIEW_CONTENT_PADDING,
            )
        }
    }
}

@Composable
private fun CharacterPreviewContent(
    characterId: Int,
    imageViewer: ImageViewerHandler,
    onOpenFullPage: () -> Unit,
    onDismissRequest: () -> Unit,
    rows: PeoplePreviewRows?,
) {
    val vm = viewModel<CharacterDetailsViewModel>(key = "character-preview-$characterId") {
        CharacterDetailsViewModel(characterId)
    }
    val details by vm.details.collectAsState()
    // 焦点驱动的滚动归零, 同 PersonPreviewContent
    val focusDriven = LocalAniUiBehavior.current.focusDrivenNavigation
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val scrollToTop: () -> Unit = { scope.launch { scrollState.animateScrollTo(0) } }
    Column {
        PreviewSheetHeader(
            details?.character?.displayName ?: "", onOpenFullPage, onDismissRequest,
            onHeaderFocused = if (focusDriven) scrollToTop else ({}),
        )
        Column(
            Modifier.fillMaxWidth().aniVerticalScrollFade(scrollState).verticalScroll(scrollState),
        ) {
            CharacterDetailsContentColumn(
                details = details,
                subjects = vm.subjectsPager.collectAsLazyPagingItems(),
                commentState = vm.commentState,
                originalCommentsUrl = vm.originalCommentsUrl,
                modifier = Modifier.padding(horizontal = PEOPLE_PREVIEW_CONTENT_PADDING).padding(bottom = 16.dp),
                // 预览内点击跳转前先关闭预览
                navigation = rememberPeopleDetailsNavigation(onBeforeNavigate = onDismissRequest),
                imageViewer = imageViewer,
                onTopContentFocused = if (focusDriven && !LocalTvReadableBlocks.current) scrollToTop else null,
                previewRows = rows,
                previewRowsPadding = PEOPLE_PREVIEW_CONTENT_PADDING,
            )
        }
    }
}

@Composable
private fun PreviewSheetHeader(
    title: String,
    onOpenFullPage: () -> Unit,
    onDismissRequest: () -> Unit,
    /** 头部 (按钮) 获得焦点时回调: TV 用它把内容滚回顶部 (头图完整露出). */
    onHeaderFocused: () -> Unit = {},
) {
    // 焦点驱动的界面: 预览打开时焦点不会自己进来; 初始聚焦到
    // 「打开完整页面」 (此时不显示关闭按钮 —— 返回键即关闭, 右上角 ✕ 是指针设备的产物)
    val initialFocus = remember { FocusRequester() }
    val focusDriven = LocalAniUiBehavior.current.focusDrivenNavigation
    if (focusDriven) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { initialFocus.requestFocus() }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 4.dp)
            .onFocusChanged { if (it.hasFocus) onHeaderFocused() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            Modifier.weight(1f),
            style = aniPanelTitleStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        AniFocusIconButton(onOpenFullPage, Modifier.ifThen(focusDriven) { focusRequester(initialFocus) }) {
            Icon(
                Icons.Rounded.OpenInFull,
                contentDescription = stringResource(Lang.person_details_open_full_page),
            )
        }
        if (!focusDriven) {
            IconButton(onDismissRequest) {
                Icon(Icons.Rounded.Close, contentDescription = null)
            }
        }
    }
}

/** 预览内容列两侧的留白 (原生横滑行往两侧出血这么多, 到预览边上). */
private val PEOPLE_PREVIEW_CONTENT_PADDING: Dp = 16.dp
