/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TvRemotePageStoresTest {
    /** 代替播放页的 ViewModel: 记下有没有被清掉 */
    private class Page : ViewModel() {
        var cleared = false
            private set

        override fun onCleared() {
            cleared = true
        }
    }

    private fun pageIn(owner: ViewModelStoreOwner): Page =
        ViewModelProvider.create(owner, viewModelFactory { initializer { Page() } })["page", Page::class]

    /** 导航条目的 store 里放着的那一个 (离开播放页 = 条目的 store 清掉) */
    private class Entry : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
        val stores: TvRemotePageStores =
            ViewModelProvider.create(this, viewModelFactory { initializer { TvRemotePageStores() } })["stores", TvRemotePageStores::class]
    }

    @Test
    fun `same mode keeps the same page`() {
        val stores = Entry().stores
        val page = pageIn(stores.ownerFor(null))
        assertSame(page, pageIn(stores.ownerFor(null)))
        stores.releaseRetired()
        assertFalse(page.cleared)
    }

    @Test
    fun `switching keeps the old page until the new one is built`() {
        val stores = Entry().stores
        val phone = pageIn(stores.ownerFor(null))
        val tv = pageIn(stores.ownerFor("http://tv/token/"))
        assertNotSame(phone, tv)
        // 新页建好之前旧页还在 (新页建播放器时要从它读进度)
        assertFalse(phone.cleared)
        stores.releaseRetired()
        assertTrue(phone.cleared)
        assertFalse(tv.cleared)
    }

    @Test
    fun `opening the episode again gets a new page`() {
        val stores = Entry().stores
        val page = pageIn(stores.ownerFor(null))
        assertNotSame(page, pageIn(stores.ownerFor(null, reopened = 1)))
        stores.releaseRetired()
        assertTrue(page.cleared)
    }

    @Test
    fun `switching back to a tv gets a new page`() {
        val stores = Entry().stores
        val first = pageIn(stores.ownerFor("http://tv/token/"))
        stores.ownerFor(null)
        val again = pageIn(stores.ownerFor("http://tv/token/"))
        assertNotSame(first, again)
        stores.releaseRetired()
        assertTrue(first.cleared)
        assertFalse(again.cleared)
    }

    @Test
    fun `leaving the page clears everything`() {
        val entry = Entry()
        val phone = pageIn(entry.stores.ownerFor(null))
        val tv = pageIn(entry.stores.ownerFor("http://tv/token/"))
        entry.viewModelStore.clear()
        assertTrue(phone.cleared)
        assertTrue(tv.cleared)
    }
}
