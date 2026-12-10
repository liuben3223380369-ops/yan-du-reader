package com.yuanbao.reader

import android.os.Bundle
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
