package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class BankAutomationAndMarketTest {

    @Test
    fun bankMarketAreAllPrivateRejectsEmptyAndMixedPublicRecords() {
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        val lan = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 10))
        val pub = InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8))

        assertFalse(BankMarket.areAllPrivate(emptyArray()))
        assertTrue(BankMarket.areAllPrivate(arrayOf(loopback)))
        assertTrue(BankMarket.areAllPrivate(arrayOf(loopback, lan)))
        assertFalse(BankMarket.areAllPrivate(arrayOf(loopback, pub)))
        assertFalse(BankMarket.areAllPrivate(arrayOf(pub)))
    }

    @Test
    fun bankAutomationFormatFailureMessagePreservesRootCauseDetail() {
        val withDetail = BankAutomation.formatFailureMessage(
            "同步失败",
            "本地题库已保留",
            IllegalArgumentException("远程题库存在重复 ID 或题干")
        )
        assertTrue(withDetail.contains("远程题库存在重复 ID 或题干"))
        assertTrue(withDetail.contains("本地题库已保留"))

        val withoutDetail = BankAutomation.formatFailureMessage(
            "自动补题失败",
            "已有题目保留",
            RuntimeException()
        )
        assertEquals("自动补题失败，已有题目保留", withoutDetail)
    }

    @Test
    fun bankAutomationDetectsPermanentFailuresAndBacksOffTransientErrors() {
        assertTrue(BankAutomation.isPermanentAutoAiFailure(IllegalStateException("API Key 无效或没有权限，请检查密钥是否填写正确")))
        assertTrue(BankAutomation.isPermanentAutoAiFailure(IllegalStateException("账户余额不足，请先到服务商平台充值后再试")))
        assertTrue(BankAutomation.isPermanentAutoAiFailure(IllegalStateException("接口地址或模型名称不存在（HTTP 404）")))
        assertFalse(BankAutomation.isPermanentAutoAiFailure(IllegalStateException("连接 api.deepseek.com 超时")))
        assertFalse(BankAutomation.isPermanentAutoAiFailure(IllegalStateException("模型没有按要求返回 JSON：")))

        assertEquals(15 * 60_000L, BankAutomation.computeAutoAiBackoffMs(1))
        assertEquals(30 * 60_000L, BankAutomation.computeAutoAiBackoffMs(2))
        assertEquals(60 * 60_000L, BankAutomation.computeAutoAiBackoffMs(3))
        assertEquals(120 * 60_000L, BankAutomation.computeAutoAiBackoffMs(4))
        assertEquals(240 * 60_000L, BankAutomation.computeAutoAiBackoffMs(5))
        assertEquals(240 * 60_000L, BankAutomation.computeAutoAiBackoffMs(10))
    }

    @Test
    fun webShellDetectsMissingWebViewCauseChain() {
        val leaf = RuntimeException("android.webkit.WebViewFactory\$MissingWebViewPackageException: com.google.android.webview")
        val wrapped = RuntimeException("Unable to start activity", leaf)
        assertTrue(WebShell.isWebViewUnavailable(wrapped))
        assertTrue(WebShell.isWebViewUnavailable(UnsatisfiedLinkError("libwebviewchromium.so")))

        // HarmonyOS SDK 28 缺少 WebView Provider 时在 ensureProviderCreated 读取空 PackageInfo.packageName 抛 NPE
        val harmonyNpe = NullPointerException(
            "Attempt to read from field 'java.lang.String android.content.pm.PackageInfo.packageName' on a null object reference"
        )
        assertTrue(WebShell.isWebViewUnavailable(RuntimeException("Unable to start activity", harmonyNpe)))

        val providerStackNpe = NullPointerException("provider null").apply {
            stackTrace = arrayOf(
                StackTraceElement("android.webkit.WebView", "ensureProviderCreated", "WebView.java", 2678)
            )
        }
        assertTrue(WebShell.isWebViewUnavailable(providerStackNpe))

        assertFalse(WebShell.isWebViewUnavailable(IllegalStateException("normal runtime error")))
        assertFalse(WebShell.isWebViewUnavailable(NullPointerException("unrelated null dereference")))
    }

    @Test
    fun overlayAccessDeduplicatesRepeatedProbeWarningsUntilOutcomeChanges() {
        OverlayAccess.invalidate()
        assertTrue(OverlayAccess.shouldLogProbeOutcome("fail:bad-token:err"))
        assertFalse(OverlayAccess.shouldLogProbeOutcome("fail:bad-token:err"))
        assertTrue(OverlayAccess.shouldLogProbeOutcome("ok:true:TYPE_APPLICATION_OVERLAY"))
        assertFalse(OverlayAccess.shouldLogProbeOutcome("ok:true:TYPE_APPLICATION_OVERLAY"))
        OverlayAccess.invalidate()
        assertTrue(OverlayAccess.shouldLogProbeOutcome("ok:true:TYPE_APPLICATION_OVERLAY"))
    }
}
