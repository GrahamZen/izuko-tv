/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.webkit.WebChromeClient.FileChooserParams
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts

/** 网页的 accept 可由多个条目或逗号列表组成。由网页决定能否选择多个文件。 */
internal object ConsoleImportPicker : ActivityResultContract<FileChooserParams, List<Uri>>() {
    override fun createIntent(context: Context, input: FileChooserParams): Intent {
        val types = input.acceptTypes.flatMap { it.split(',') }.mapNotNull { raw ->
            val value = raw.trim().lowercase()
            when {
                value.startsWith('.') -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(value.drop(1))
                '/' in value -> value
                else -> null
            }
        }.distinct()
        return Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = types.singleOrNull() ?: "*/*"
            if (types.size > 1 && "*/*" !in types) putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, input.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
        }
    }

    override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> =
        ActivityResultContracts.GetMultipleContents().parseResult(resultCode, intent)
}
