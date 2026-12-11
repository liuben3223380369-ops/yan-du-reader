package com.yuanbao.reader

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yuanbao.reader.ai.CompanionSettings
import com.yuanbao.reader.ai.LocalModelBridge
import com.yuanbao.reader.core.CredentialVault
import com.yuanbao.reader.format.HuffCdic
import com.yuanbao.reader.format.OcrEngine
import com.yuanbao.reader.source.RuleHttpClient
import com.yuanbao.reader.source.SourceMarket
import com.yuanbao.reader.store.Store
import com.yuanbao.reader.sync.SyncE2EE
import com.yuanbao.reader.ui.Compliance
import com.yuanbao.reader.ui.ComplianceBanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * v4.0 真机仪器测试：红色合规、凭证加密容器、端到端加密、评分订阅、
 * 本机模型覆盖、HUFF/CDIC 防御、通用 HTTP 非法地址兜底。
 * CI 用 assembleDebugAndroidTest 编译；真机 / Test Lab 可直接执行。
 */
@RunWith(AndroidJUnit4::class)
class InstrumentedFullTest {

    @get:Rule val composeRule = createComposeRule()

    private fun ctx(): android.content.Context =
        ApplicationProvider.getApplicationContext()

    private fun store(): Store = Store(ctx()).apply { switchProfile("instrumented_full") }

    @Test
    fun complianceGateRequiresExplicitAcceptance() {
        val s = store()
        Compliance.accept(s, false)
        assertFalse(Compliance.accepted(s))
        Compliance.accept(s)
        assertTrue(Compliance.accepted(s))
        assertTrue(Compliance.SHORT.contains("合法访问权"))
        assertTrue(Compliance.FULL.contains("自行承担"))
    }

    @Test
    fun redBannerIsActuallyDisplayed() {
        composeRule.setContent {
            MaterialTheme { ComplianceBanner() }
        }
        composeRule.onNodeWithText("仅限你有权使用的内容").assertIsDisplayed()
    }

    @Test
    fun credentialVaultEncryptsAndIsHostIsolated() {
        val v = CredentialVault(ctx())
        v.clear()
        v.put(CredentialVault.Entry("example.org", "sid=abc", "{\"X-Test\":\"1\"}"))
        val (cookie, headers) = v.forUrl("https://example.org/search?q=1")
        assertEquals("sid=abc", cookie)
        assertEquals("1", headers["X-Test"])
        val other = v.forUrl("https://other.org/")
        assertEquals("", other.first)
        v.remove("example.org")
        assertEquals("", v.forUrl("https://example.org/").first)
    }

    @Test
    fun e2eeWrapsAndUnwrapsBackup() {
        val s = store()
        val v = CredentialVault(ctx())
        SyncE2EE.setEnabled(s, v, true, "correct horse".toCharArray())
        assertTrue(SyncE2EE.enabled(s))
        val plain = "{\"books\":[]}"
        val (wrapped, encrypted) = SyncE2EE.wrap(plain, s, v)
        assertTrue(encrypted)
        assertTrue(wrapped != plain)
        assertEquals(plain, SyncE2EE.unwrap(wrapped, s, v))
        SyncE2EE.setEnabled(s, v, false, null)
        assertFalse(SyncE2EE.enabled(s))
    }

    @Test
    fun sourceMarketRatingsAndSubscriptionsAreLocal() {
        val s = store()
        SourceMarket.rate(s, "src-1", 4)
        assertEquals(4, SourceMarket.ratings(s)["src-1"])
        SourceMarket.addSubscription(s, "https://user.example/sources.json")
        assertTrue(SourceMarket.subscriptions(s).contains("https://user.example/sources.json"))
        SourceMarket.removeSubscription(s, "https://user.example/sources.json")
        assertFalse(SourceMarket.subscriptions(s).contains("https://user.example/sources.json"))
    }

    @Test
    fun ocrAndLocalModelConfigsPersist() {
        val s = store()
        OcrEngine.save(s, OcrEngine.Config("http://127.0.0.1:9000/ocr", "", "/models/ocr", true))
        assertTrue(OcrEngine.load(s).usable)
        LocalModelBridge.save(s, LocalModelBridge.Config(
            "http://127.0.0.1:8080/v1/chat/completions", "/weights/ggml.bin", "local", true))
        val ai = CompanionSettings.load(s)
        assertEquals("http://127.0.0.1:8080/v1/chat/completions", ai.endpoint)
        assertEquals("local", ai.model)
    }

    @Test
    fun huffCdicRejectsMalformedInputCleanly() {
        var threw = false
        try { HuffCdic.build(ByteArray(0), emptyList()) }
        catch (e: HuffCdic.FormatException) { threw = true }
        assertTrue(threw)
    }

    @Test
    fun ruleHttpClientRejectsNonHttpUrls() {
        val r = RuleHttpClient.call("ftp://example.org/x")
        assertFalse(r.ok)
        assertTrue(r.error.isNotBlank())
    }
}
