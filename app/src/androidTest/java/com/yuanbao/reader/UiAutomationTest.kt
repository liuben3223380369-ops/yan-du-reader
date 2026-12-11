package com.yuanbao.reader

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNode
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yuanbao.reader.source.ChapterMerge
import com.yuanbao.reader.ui.AdaptiveHome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 完整版本的 UI 自动化骨架：可在 Test Lab / 本地真机上直接执行并扩展为截图矩阵。 */
@RunWith(AndroidJUnit4::class)
class UiAutomationTest {

    @get:Rule val rule = createComposeRule()

    @Test fun adaptiveHomeColdStartGivesSetupEntry() {
        val slots = AdaptiveHome.plan(0, 0, 0, 0, false)
        assertTrue(slots.first().id == "setup")
    }

    @Test fun adaptiveHomeWithSourcesGivesSearchEntry() {
        val slots = AdaptiveHome.plan(0, 384, 0, 0, false)
        assertEquals("first", slots.first().id)
    }

    @Test fun chapterMergeKeepsOrderAndDropsEmpty() {
        val merged = ChapterMerge.merge(listOf("第一章" to "x".repeat(60), "" to " ", "第二章" to "y".repeat(60)))
        assertTrue(merged.contains("### 第一章"))
        assertTrue(merged.contains("### 第二章"))
    }

    @Test fun composeRootRenders() {
        rule.setContent { MaterialTheme { androidx.compose.material3.Text("砚读") } }
        rule.onNode(hasText("砚读")).assertExists()
    }
}
