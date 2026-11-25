package com.holyvideo.app.telegram

import kotlinx.coroutines.CancellationException
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramAuthGuideTest {
    @Test
    fun everyTdlibAuthorizationBranchHasAGuide() {
        val states = listOf(
            TdApi.AuthorizationStateWaitTdlibParameters(),
            TdApi.AuthorizationStateWaitPhoneNumber(),
            TdApi.AuthorizationStateWaitPremiumPurchase("premium_month", 30, "support@telegram.org", "premium"),
            TdApi.AuthorizationStateWaitEmailAddress(true, true),
            TdApi.AuthorizationStateWaitEmailCode(false, false, TdApi.EmailAddressAuthenticationCodeInfo("a***@x.com", 6), null),
            TdApi.AuthorizationStateWaitCode(TdApi.AuthenticationCodeInfo("+15550001111", TdApi.AuthenticationCodeTypeSms(5), TdApi.AuthenticationCodeTypeCall(5), 30)),
            TdApi.AuthorizationStateWaitOtherDeviceConfirmation("tg://login?token=secret-token"),
            TdApi.AuthorizationStateWaitRegistration(TdApi.TermsOfService(TdApi.FormattedText("terms-secret", emptyArray()), 0, false)),
            TdApi.AuthorizationStateWaitPassword("hint-secret", true, false, ""),
            TdApi.AuthorizationStateReady(),
            TdApi.AuthorizationStateLoggingOut(),
            TdApi.AuthorizationStateClosing(),
            TdApi.AuthorizationStateClosed(),
        )
        val phases = states.map { TelegramAuthGuide.fromAuthorization(it).phase }.toSet()
        assertEquals(13, states.size)
        assertEquals(12, phases.size)
        assertTrue(phases.contains(TelegramPhase.LoggingOut))
        assertFalse(phases.contains(TelegramPhase.Unsupported))
    }

    @Test
    fun unknownStateHasNoSubmitAndDoesNotGuess() {
        val guide = TelegramAuthGuide.unknown(42)
        assertEquals(TelegramPhase.Unsupported, guide.phase)
        assertNull(guide.submitLabel)
        assertEquals(TelegramInput.None, guide.field)
        assertEquals("回到手机号", guide.alternateLabel)
        assertFalse(guide.body.contains("验证码"))
        assertFalse(guide.body.contains("密码"))
        assertFalse(guide.body.contains("先停在这里"))
        assertTrue(guide.body.contains("42"))
        assertFalse(TelegramAuthGuide.allowSubmit(guide, busy = false, running = false))
        assertNull(TelegramAuth.phase("authorizationStateSomethingNew"))
    }

    @Test
    fun blockedStatesExplainTheNextStepWithoutASubmit() {
        val qr = TelegramAuthGuide.fromAuthorization(TdApi.AuthorizationStateWaitOtherDeviceConfirmation("tg://login?token=secret-token"))
        assertNull(qr.submitLabel)
        assertEquals("改用手机号登录", qr.alternateLabel)
        assertFalse(qr.body.contains("tg://"))
        assertFalse(qr.body.contains("secret-token"))

        val register = TelegramAuthGuide.fromAuthorization(
            TdApi.AuthorizationStateWaitRegistration(TdApi.TermsOfService(TdApi.FormattedText("terms-secret", emptyArray()), 0, false)),
        )
        assertNull(register.submitLabel)
        assertEquals("换一个手机号", register.alternateLabel)
        assertFalse(register.body.contains("terms-secret"))

        val premium = TelegramAuthGuide.fromAuthorization(
            TdApi.AuthorizationStateWaitPremiumPurchase("sku-secret", 30, "support@telegram.org", "subject"),
        )
        assertEquals(TelegramPhase.NeedPremium, premium.phase)
        assertNull(premium.submitLabel)
        assertEquals("回到手机号", premium.alternateLabel)
        assertTrue(premium.body.contains("support@telegram.org"))
        assertFalse(premium.body.contains("sku-secret"))
        assertFalse(premium.body.contains("商店商品"))
    }

    @Test
    fun codeChannelCountdownAndResendComeFromTdlib() {
        val smsThenCall = TelegramAuthGuide.fromAuthorization(
            TdApi.AuthorizationStateWaitCode(
                TdApi.AuthenticationCodeInfo("+15550001111", TdApi.AuthenticationCodeTypeSms(5), TdApi.AuthenticationCodeTypeCall(4), 17),
            ),
        )
        assertEquals(TelegramInput.Code, smsThenCall.field)
        assertEquals("提交验证码", smsThenCall.submitLabel)
        assertEquals("改用来电重发", smsThenCall.resendLabel)
        assertEquals(17, smsThenCall.resendWaitSeconds)
        assertTrue(smsThenCall.body.contains("短信"))
        assertTrue(smsThenCall.body.contains("+15550001111"))
        assertFalse(TelegramAuth.prompt(TelegramPhase.NeedCode).contains("短信"))

        val noNext = TelegramAuthGuide.fromAuthorization(
            TdApi.AuthorizationStateWaitCode(
                TdApi.AuthenticationCodeInfo("", TdApi.AuthenticationCodeTypeTelegramMessage(6), null, 90),
            ),
        )
        assertNull(noNext.resendLabel)
        assertEquals(0, noNext.resendWaitSeconds)
        assertTrue(noNext.body.contains("不是短信"))

        val officialNext = TelegramAuthGuide.fromAuthorization(
            TdApi.AuthorizationStateWaitCode(
                TdApi.AuthenticationCodeInfo(
                    "",
                    TdApi.AuthenticationCodeTypeTelegramMessage(5),
                    TdApi.AuthenticationCodeTypeFirebaseAndroid(null, 5),
                    0,
                ),
            ),
        )
        assertNull(officialNext.resendLabel)
        assertTrue(officialNext.body.contains("不发起重发"))

        val firebase = TelegramAuthGuide.fromAuthorization(
            TdApi.AuthorizationStateWaitCode(
                TdApi.AuthenticationCodeInfo("", TdApi.AuthenticationCodeTypeFirebaseIos("receipt-secret", 12, 6), TdApi.AuthenticationCodeTypeSms(5), 12),
            ),
        )
        assertEquals(TelegramInput.None, firebase.field)
        assertNull(firebase.submitLabel)
        assertEquals("改用短信重发", firebase.resendLabel)
        assertEquals(12, firebase.resendWaitSeconds)
        assertFalse(firebase.body.contains("receipt-secret"))
    }

    @Test
    fun passwordHintAndRecoveryStayOutOfTheSubmitUntilTelegramSendsThem() {
        val password = TelegramAuthGuide.fromAuthorization(TdApi.AuthorizationStateWaitPassword("我的提示", true, false, ""))
        assertEquals(TelegramInput.Password, password.field)
        assertTrue(password.maskField)
        assertEquals("提交密码", password.submitLabel)
        assertEquals("发送恢复邮件", TelegramAuthGuide.recoveryAction(password))
        assertTrue(password.footnote.contains("我的提示"))
        assertFalse(password.body.contains("我的提示"))

        val recovery = TelegramAuthGuide.fromAuthorization(TdApi.AuthorizationStateWaitPassword("", false, false, "a***@mail.com"))
        assertEquals(TelegramInput.RecoveryCode, recovery.field)
        assertEquals("确认恢复码", recovery.submitLabel)
        assertNull(TelegramAuthGuide.recoveryAction(recovery))
        assertTrue(recovery.body.contains("a***@mail.com"))

        val email = TelegramAuthGuide.fromAuthorization(
            TdApi.AuthorizationStateWaitEmailCode(
                false,
                false,
                TdApi.EmailAddressAuthenticationCodeInfo("a***@x.com", 6),
                TdApi.EmailAddressResetStateAvailable(120),
            ),
        )
        assertTrue(email.body.contains("等待 120 秒后重置邮箱"))
        assertTrue(email.body.contains("不发起重置"))
        assertNull(email.alternateLabel?.let { if (it.contains("重置")) it else null })
    }

    @Test
    fun parameterFailureDoesNotEchoTheSecretAndBusyBlocksSubmit() {
        val failed = TelegramAuthGuide.parametersFailed(400, "API_ID_INVALID api_hash=secretvalue")
        assertEquals(TelegramPhase.ParametersFailed, failed.phase)
        assertEquals("重试连接", failed.submitLabel)
        assertEquals("修改应用密钥", failed.alternateLabel)
        assertFalse(failed.body.contains("secretvalue"))
        assertFalse(failed.body.contains("api_hash="))
        assertTrue(TelegramAuthGuide.allowSubmit(failed, busy = false, running = false))
        assertFalse(TelegramAuthGuide.allowSubmit(failed, busy = true, running = false))
        assertFalse(TelegramAuthGuide.allowSubmit(TelegramAuthGuide.phone(), busy = false, running = true))
    }

    @Test
    fun savedKeyAndSessionSkipToTheRightStep() {
        assertEquals(1, TelegramAuthGuide.credentials().step)
        assertEquals(TelegramInput.Credentials, TelegramAuthGuide.credentials().field)
        assertTrue(TelegramAuthGuide.credentials().body.contains("my.telegram.org"))
        assertTrue(TelegramAuthGuide.credentials().body.contains("不是验证码"))
        assertEquals(2, TelegramAuthGuide.phone().step)
        assertEquals("修改应用密钥", TelegramAuthGuide.phone().alternateLabel)
        assertEquals(3, TelegramAuthGuide.ready().step)
        assertEquals("读取频道", TelegramAuthGuide.ready().submitLabel)
        assertEquals(TelegramPhase.Connecting, TelegramAuth.phase("authorizationStateWaitTdlibParameters"))
        assertEquals(TelegramPhase.NeedPremium, TelegramAuth.phase("authorizationStateWaitPremiumPurchase"))
    }

    @Test
    fun repeatedJoinedTapsKeepOneRequestAndLeavingIsNotShown() {
        var running = false
        var started = 0
        repeat(7) {
            if (TelegramChannelList.start(running)) {
                running = true
                started += 1
            }
        }
        assertEquals(1, started)
        assertEquals(TelegramChannelList.LISTING, "正在列出已加入的频道。")
        val left = CancellationException("rememberCoroutineScope left the composition")
        assertNull(TelegramChannelList.visibleFailure(left))
        val wrapped = RuntimeException("rememberCoroutineScope left the composition")
        assertEquals(TelegramChannelList.FAILED, TelegramChannelList.visibleFailure(wrapped))
        assertFalse(TelegramChannelList.visibleFailure(wrapped)!!.contains("rememberCoroutineScope"))
        assertFalse(TelegramChannelList.visibleFailure(wrapped)!!.contains("ForgottenCoroutineScope"))
        assertEquals("频道暂时列不出来。", TelegramChannelList.visibleFailure(TelegramException("频道暂时列不出来。")))
    }
}
