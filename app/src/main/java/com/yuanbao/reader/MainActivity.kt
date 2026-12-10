package com.yuanbao.reader

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.yuanbao.reader.ui.A11y
import com.yuanbao.reader.ui.PerfectReaderTheme
import com.yuanbao.reader.ui.ReaderRoot
import com.yuanbao.reader.ui.ThemeStore

class MainActivity : ComponentActivity() {
    /** 音量键翻页：Activity 层拦截后以计数器下发给阅读页，避免 Compose 抢不到硬件键。 */
    private val volumeTurn = mutableStateOf(0)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            volumeTurn.value += if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) -1 else 1
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as ReaderApp
        setContent {
            var dark by remember { mutableStateOf(app.store.darkMode()) }
            var themeId by remember { mutableStateOf(ThemeStore.load(app.store)) }
            var a11y by remember { mutableStateOf(A11y.load(app.store)) }
            PerfectReaderTheme(
                dark = dark,
                themeId = themeId,
                highContrast = a11y.highContrast
            ) {
                ReaderRoot(
                    store = app.store,
                    engine = app.engine,
                    dark = dark,
                    volumeTurn = volumeTurn.value,
                    onDarkChange = { dark = it; app.store.saveDarkMode(it) },
                    onAppearanceChanged = {
                        themeId = ThemeStore.load(app.store)
                        a11y = A11y.load(app.store)
                    }
                )
            }
        }
    }
}
