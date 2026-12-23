/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin

/**
 * 播放页此刻接哪台电视: 开着「播放到电视」时是那台的控制台地址, 否则 null (在手机上播). 播放页的会话与 ViewModel 带上它:
 * 播放页开着时切换了「播放到电视」或换了一台电视, 这一页就按新的重建, 旧页的进度交给新页 (见 TvRemoteHandoff 与
 * docs/contributing/code/tv-remote.md「中途切换」).
 */
@Composable
fun rememberTvRemotePageMode(): String? {
    val link = remember { GlobalKoin.getOrNull<TvRemoteLink>() } ?: return null
    val target by link.target.collectAsState()
    return target?.takeIf { it.enabled }?.root
}

/**
 * 启动时存着的「播放到电视」读完没有 ([TvRemoteLink.loaded]). 进程被回收后恢复出来的播放页比它先到: 没读完就建的话会先在手机上播一下、
 * 再当成切换到电视. 读一个小文件, 一眨眼的事.
 */
@Composable
fun rememberTvRemoteReady(): Boolean {
    val link = remember { GlobalKoin.getOrNull<TvRemoteLink>() } ?: return true
    val loaded by link.loaded.collectAsState()
    return loaded
}

/**
 * 没开保留会话时播放页的 ViewModel, 按此刻接哪台 ([mode], 见 [rememberTvRemotePageMode]) 取 (见 [TvRemotePageStores]):
 * 每切换一次「播放到电视」或换一台电视就是新的一个 —— 同一页里切回之前接过的那台 (电视 A → 手机 → 电视 A) 不能拿回那时的,
 * 它的遥控播放器在交接时已经关掉 (见 TvRemoteHandoff); 转屏重建界面时还是同一个。换下来的那个在新的建好后清掉 (播放器关掉)。
 * 播放器里换了集报给 [onEpisode] (同保留会话那一支, 切换时新的从这一集建); 又点开了路由写的那一集 ([reopened] 变了, 见 [PlayerPageState.reopened]) 也是新的一个。
 */
@Composable
fun tvRemotePageViewModel(
    mode: String?,
    reopened: Int,
    onEpisode: (episodeId: Int) -> Unit,
    initializer: CreationExtras.() -> EpisodeViewModel,
): EpisodeViewModel {
    val stores = viewModel { TvRemotePageStores() }
    val vm = viewModel<EpisodeViewModel>(viewModelStoreOwner = stores.ownerFor(mode, reopened), initializer = initializer)
    // 新的已经建好, 建的时候从换下来的那个接过了进度 (EpisodeViewModel 建播放器时的 TvRemoteHandoff.takeOver): 这时清掉换下来的
    SideEffect { stores.releaseRetired() }
    val currentOnEpisode by rememberUpdatedState(onEpisode)
    LaunchedEffect(vm) {
        vm.pageState
            .mapNotNull { state -> state?.episodePresentation?.episodeId?.takeIf { it > 0 } }
            .distinctUntilChanged()
            .collect { currentOnEpisode(it) }
    }
    return vm
}

/**
 * 没开保留会话时一个播放页 (挂在导航条目上) 的 ViewModel 放在哪: 此刻接哪台 (又点开路由写的那一集算另一份) 一份 [ViewModelStore], 只留当前那份。
 * 切换了就另建一份 ([ownerFor]), 换下来的等新页建好再清掉 ([releaseRetired]): 新页建播放器时要从旧页的播放器读进度 (见 TvRemoteHandoff.takeOver),
 * 先清掉就读不到了。清掉时旧页的 ViewModel 跟着清掉 (onCleared: 关掉播放器、进度落库), 不留到离开播放页。离开播放页时全清。
 */
internal class TvRemotePageStores : ViewModel() {
    private class Entry(val mode: String?, val reopened: Int, val owner: ViewModelStoreOwner)

    private var current: Entry? = null
    private val retired = mutableListOf<ViewModelStore>()

    /** 接 [mode] 那台 (null = 在手机上播) 的那一份: 跟当前的一样就是它, 不一样就另建一份, 当前的换下来 */
    fun ownerFor(mode: String?, reopened: Int = 0): ViewModelStoreOwner {
        current?.takeIf { it.mode == mode && it.reopened == reopened }?.let { return it.owner }
        current?.let { retired += it.owner.viewModelStore }
        val store = ViewModelStore()
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = store
        }
        current = Entry(mode, reopened, owner)
        return owner
    }

    /** 清掉换下来的那几份 */
    fun releaseRetired() {
        if (retired.isEmpty()) return
        retired.forEach { it.clear() }
        retired.clear()
    }

    override fun onCleared() {
        releaseRetired()
        current?.owner?.viewModelStore?.clear()
        current = null
    }
}
