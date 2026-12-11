package com.yuanbao.reader

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.yuanbao.reader.core.AppContainer
import com.yuanbao.reader.ui.A11y
import com.yuanbao.reader.ui.PerfectReaderTheme
import com.yuanbao.reader.ui.ReaderRoot
import com.yuanbao.reader.ui.ThemeStore

class MainActivity : ComponentActivity() {
    /** 音量键翻页：Activity 层拦截，以计数器下发给阅读页，Compose 抢不到硬件键。 */
    private val volumeTurn = mutableStateOf(0)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            volumeTurn.value += if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) -1 else 1
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Android 15 (targetSdk 35+) 起强制 edge-to-edge；Android 16 (36) 起连 opt-out 都禁用。
        // 这里显式声明全屏，并让内容自行精确消费 insets，而不是靠系统留白。
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        super.onCreate(savedInstanceState)

        val container = (application as ReaderApp).container
        setContent {
            var dark by remember { mutableStateOf(container.store.darkMode()) }
            var themeId by remember { mutableStateOf(ThemeStore.load(container.store)) }
            var a11y by remember { mutableStateOf(A11y.load(container.store)) }
            val view = LocalView.current

            // 系统栏图标随主题反转，避免浅色背景下白色图标看不见
            LaunchedEffect(dark, themeId) {
                val c = WindowCompat.getInsetsController(window, view)
                c.isAppearanceLightStatusBars = !dark
                c.isAppearanceLightNavigationBars = !dark
            }

            PerfectReaderTheme(
                dark = dark, themeId = themeId, highContrast = a11y.highContrast
            ) {
                ReaderRoot(
                    container = container,
                    dark = dark,
                    volumeTurn = volumeTurn.value,
                    onDarkChange = { dark = it; container.store.saveDarkMode(it) },
                    onAppearanceChanged = {
                        themeId = ThemeStore.load(container.store)
                        a11y = A11y.load(container.store)
                    }
                )
            }
        }
    }
}
