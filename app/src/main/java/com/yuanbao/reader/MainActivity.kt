package com.yuanbao.reader

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.yuanbao.reader.ui.PerfectReaderTheme
import com.yuanbao.reader.ui.ReaderRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as ReaderApp
        setContent {
            var dark by remember { mutableStateOf(app.store.darkMode()) }
            PerfectReaderTheme(dark = dark) {
                ReaderRoot(
                    store = app.store,
                    engine = app.engine,
                    dark = dark,
                    onDarkChange = { dark = it; app.store.saveDarkMode(it) }
                )
            }
        }
    }
}
