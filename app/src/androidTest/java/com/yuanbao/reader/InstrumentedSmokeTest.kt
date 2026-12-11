package com.yuanbao.reader

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yuanbao.reader.model.ReadConfig
import com.yuanbao.reader.store.Store
import com.yuanbao.reader.sync.ConflictResolver
import com.yuanbao.reader.sync.Resolution
import com.yuanbao.reader.model.Progress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Android 仪器测试骨架（v3.0 新增）。
 *
 * CI 用 `assembleDebugAndroidTest` 编译验证，不需要模拟器；
 * 真机 / Firebase Test Lab 上可直接执行。它验证的是真实 Android 上的
 * Store 文件读写、单本配置覆盖与冲突裁决，不是 Python 算法等价回归。
 */
@RunWith(AndroidJUnit4::class)
class InstrumentedSmokeTest {

    @get:Rule val composeRule = createComposeRule()

    private fun store(): Store {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        // 用独立档案避免污染设备上的真实数据
        return Store(ctx).apply { switchProfile("instrumented_test") }
    }

    @Test
    fun composeRendersText() {
        composeRule.setContent {
            MaterialTheme { Text("砚读仪器测试") }
        }
        composeRule.onNodeWithText("砚读仪器测试").assertIsDisplayed()
    }

    @Test
    fun perBookConfigOverridesGlobalAndCanBeCleared() {
        val s = store()
        s.saveReadConfig(ReadConfig(fontSize = 18f))
        assertFalse(s.hasBookConfig("book-1"))
        assertEquals(18f, s.readConfig("book-1").fontSize)

        s.saveBookConfig("book-1", ReadConfig(fontSize = 26f))
        assertTrue(s.hasBookConfig("book-1"))
        assertEquals(26f, s.readConfig("book-1").fontSize)
        assertEquals(18f, s.readConfig().fontSize)       // 全局不被污染

        s.clearBookConfig("book-1")
        assertFalse(s.hasBookConfig("book-1"))
        assertEquals(18f, s.readConfig("book-1").fontSize) // 恢复继承
    }

    @Test
    fun conflictResolutionKeepsBothOrTakesRemote() {
        val s = store()
        val local = Progress("bk", 3, 120, 4, "dev-a", 1000L)
        val remote = Progress("bk", 9, 800, 4, "dev-b", 1000L)
        s.saveAllProgress(listOf(local))
        ConflictResolver.record(s, listOf(local to remote))
        assertEquals(1, ConflictResolver.count(s))

        val c = ConflictResolver.list(s).first()
        ConflictResolver.resolve(s, c, Resolution.TAKE_REMOTE)
        assertEquals(0, ConflictResolver.count(s))
        val p = s.progress("bk")
        assertEquals(9, p.chapterIndex)
        assertTrue(p.version > 4)

        ConflictResolver.record(s, listOf(local to remote))
        ConflictResolver.resolve(s, ConflictResolver.list(s).first(), Resolution.KEEP_BOTH)
        assertTrue(s.allProgress().any { it.bookId == "bk#shadow" })
    }

    @Test
    fun atomicWriteSurvivesReload() {
        val s = store()
        s.saveReadConfig(ReadConfig(lineSpacing = 2.1f, pageAnim = "scroll"))
        val fresh = Store(
            ApplicationProvider.getApplicationContext<android.content.Context>()
        ).apply { switchProfile("instrumented_test") }
        assertEquals(2.1f, fresh.readConfig().lineSpacing)
        assertEquals("scroll", fresh.readConfig().pageAnim)
    }
}
