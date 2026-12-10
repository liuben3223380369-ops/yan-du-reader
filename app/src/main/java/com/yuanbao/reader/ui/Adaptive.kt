package com.yuanbao.reader.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

enum class WindowClass { Compact, Medium, Expanded }

/** 跨端适配：按可用宽度分档，平板 / 折叠屏展开态走双栏，手机走单栏。 */
object Adaptive {
    @Composable
    fun current(): WindowClass {
        val w = LocalConfiguration.current.screenWidthDp
        return when {
            w >= 840 -> WindowClass.Expanded
            w >= 600 -> WindowClass.Medium
            else -> WindowClass.Compact
        }
    }

    fun twoPane(c: WindowClass): Boolean = c != WindowClass.Compact

    fun gridColumns(c: WindowClass): Int = when (c) {
        WindowClass.Compact -> 3
        WindowClass.Medium -> 5
        WindowClass.Expanded -> 7
    }
}
