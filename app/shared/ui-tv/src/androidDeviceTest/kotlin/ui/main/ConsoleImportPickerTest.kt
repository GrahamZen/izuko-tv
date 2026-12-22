/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient.FileChooserParams
import android.webkit.WebView
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.ActivityOptionsCompat
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.NoOpToaster
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConsoleImportPickerTest {
    @Test
    fun danmakuPickerAllowsXmlAndJson() {
        val intent = choose(arrayOf(".xml", ".json", "text/xml", "application/json"), FileChooserParams.MODE_OPEN_MULTIPLE)
        val types = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES).orEmpty()
        assertTrue("text/xml" in types && "application/json" in types, "type=${intent.type}, extras=${types.toList()}")
        assertTrue(intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
    }

    @Test
    fun backupPickerAllowsOneFile() {
        val intent = choose(arrayOf("application/json,text/plain"), FileChooserParams.MODE_OPEN)
        assertFalse(intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
        val types = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES).orEmpty()
        assertTrue("text/plain" in types && "application/json" in types)
    }

    private fun choose(types: Array<String>, mode: Int): Intent {
        val host = TvNativeTestHost()
        host.launch()
        try {
            var sent: Intent? = null
            val owner = object : ActivityResultRegistryOwner {
                override val activityResultRegistry = object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(
                        requestCode: Int,
                        contract: ActivityResultContract<I, O>,
                        input: I,
                        options: ActivityOptionsCompat?,
                    ) {
                        sent = contract.createIntent(host.activity, input)
                    }
                }
            }
            val controller = TvWebConsoleController()
            host.onMain {
                val view = ComposeView(host.activity)
                host.root.addView(view)
                view.setContent {
                    CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner, LocalToaster provides NoOpToaster) {
                        TvWebConsoleView("about:blank", controller, Modifier)
                    }
                }
            }
            host.waitUntil("WebView", 10000) { webView(host.root)?.webChromeClient != null }
            return host.onMain {
                val view = checkNotNull(webView(host.root))
                val parameters = object : FileChooserParams() {
                    override fun getAcceptTypes() = types
                    override fun getMode() = mode
                    override fun isCaptureEnabled() = false
                    override fun getTitle(): CharSequence? = null
                    override fun getFilenameHint(): String? = null
                    override fun createIntent() = Intent(Intent.ACTION_GET_CONTENT)
                }
                assertTrue(checkNotNull(view.webChromeClient).onShowFileChooser(view, {}, parameters))
                checkNotNull(sent)
            }
        } finally {
            host.close()
        }
    }

    private fun webView(view: View): WebView? {
        if (view is WebView) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) {
            webView(view.getChildAt(index))?.let { return it }
        }
        return null
    }
}
