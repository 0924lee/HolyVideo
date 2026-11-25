package com.holyvideo.app.telegram

import kotlinx.coroutines.CancellationException
import org.drinkless.tdlib.TdApi

/**
 * What the import page can show for one TDLib authorization state.
 * Copy comes from the fields TDLib actually returned. Nothing here is a log.
 */
enum class TelegramInput {
    None,
    Credentials,
    Phone,
    Code,
    Email,
    EmailCode,
    Password,
    RecoveryCode,
    Channel,
}

data class TelegramLoginGuide(
    val phase: TelegramPhase,
    val step: Int,
    val title: String,
    val body: String,
    val field: TelegramInput,
    val fieldLabel: String = "",
    val submitLabel: String? = null,
    val resendLabel: String? = null,
    val resendWaitSeconds: Int = 0,
    val alternateLabel: String? = null,
    val footnote: String = "",
    val maskField: Boolean = false,
) {
    val resendKey: String = "$phase:$field:$resendLabel:$resendWaitSeconds:$footnote"
}

object TelegramChannelList {
    const val LISTING = "正在列出已加入的频道。"
    const val EMPTY = "还没有已加入的频道。"
    const val FAILED = "没有列出频道。"

    /** A second tap keeps the request already running. */
    fun start(alreadyRunning: Boolean): Boolean = !alreadyRunning

    /** Leaving the screen cancels the request. That is not a message for the user. */
    fun visibleFailure(error: Throwable): String? = when (error) {
        is CancellationException -> null
        is TelegramException -> error.message?.takeIf { it.isNotBlank() } ?: FAILED
        else -> FAILED
    }
}

object TelegramAuthGuide {
    fun credentials(): TelegramLoginGuide = forPhase(TelegramPhase.NeedCredentials)

    fun phone(): TelegramLoginGuide = forPhase(TelegramPhase.NeedPhone)

    fun ready(): TelegramLoginGuide = forPhase(TelegramPhase.Ready)

    fun forPhase(phase: TelegramPhase): TelegramLoginGuide = when (phase) {
        TelegramPhase.NeedCredentials -> guide(
            phase = phase,
            step = 1,
            title = "应用密钥",
            body = "api_id 和 api_hash 是你在 my.telegram.org 申请的应用密钥，不是验证码、密码，也不是机器人 token。",
            field = TelegramInput.Credentials,
            submitLabel = "保存并继续",
        )
        TelegramPhase.Connecting -> guide(
            phase = phase,
            step = 2,
            title = "登录账号",
            body = "正在用已保存的应用密钥连接 Telegram。",
        )
        TelegramPhase.ParametersFailed -> parametersFailed(0, "")
        TelegramPhase.NeedPhone -> guide(
            phase = phase,
            step = 2,
            title = "登录账号",
            body = "输入带国际区号的手机号。这里不用二维码、通行密钥或机器人 token。验证码不一定是短信，发出之后会按 Telegram 的返回说明渠道和能否重发。",
            field = TelegramInput.Phone,
            fieldLabel = "手机号，含国际区号",
            submitLabel = "发送验证码",
            alternateLabel = "修改应用密钥",
        )
        TelegramPhase.NeedCode -> guide(
            phase = phase,
            step = 2,
            title = "登录账号",
            body = "Telegram 要求验证码，但还没有说明发送渠道。这里不猜测具体方式。",
            field = TelegramInput.Code,
            fieldLabel = "验证码",
            submitLabel = "提交验证码",
            alternateLabel = "修改手机号",
        )
        TelegramPhase.NeedEmail -> guide(
            phase = phase,
            step = 2,
            title = "登录账号",
            body = "Telegram 要求一个邮箱才能继续。这里不能用 Apple 或 Google 账号代替。",
            field = TelegramInput.Email,
            fieldLabel = "邮箱",
            submitLabel = "提交邮箱",
            alternateLabel = "修改手机号",
        )
        TelegramPhase.NeedEmailCode -> guide(
            phase = phase,
            step = 2,
            title = "登录账号",
            body = "输入邮箱里的验证码。",
            field = TelegramInput.EmailCode,
            fieldLabel = "邮箱验证码",
            submitLabel = "提交邮箱验证码",
            resendLabel = "重发邮箱验证码",
            alternateLabel = "修改手机号",
        )
        TelegramPhase.NeedPassword -> guide(
            phase = phase,
            step = 2,
            title = "登录账号",
            body = "这个账号开了两步验证。输入你在 Telegram 里设的密码，不是验证码，也不是应用密钥。",
            field = TelegramInput.Password,
            fieldLabel = "两步验证密码",
            submitLabel = "提交密码",
            maskField = true,
            alternateLabel = "修改手机号",
        )
        TelegramPhase.NeedOtherDevice -> otherDevice()
        TelegramPhase.NeedRegistration -> registration()
        TelegramPhase.NeedPremium -> premium(null)
        TelegramPhase.Ready -> guide(
            phase = phase,
            step = 3,
            title = "选择频道",
            body = "已登录。填写 @用户名或 t.me 链接，或从已加入的频道里选。邀请链接会先问你，不会自动加入。",
            field = TelegramInput.Channel,
            fieldLabel = "@用户名 或 t.me 链接",
            submitLabel = "读取频道",
        )
        TelegramPhase.LoggingOut -> guide(
            phase = phase,
            step = 2,
            title = "登录账号",
            body = "正在退出这台手机上的 Telegram 登录。应用密钥还在。",
        )
        TelegramPhase.Closed -> guide(
            phase = phase,
            step = 2,
            title = "登录账号",
            body = "这台手机上的登录会话已关闭。",
        )
        TelegramPhase.Unsupported -> unknown(0)
    }

    fun fromAuthorization(state: TdApi.AuthorizationState): TelegramLoginGuide = when (state) {
        is TdApi.AuthorizationStateWaitTdlibParameters -> forPhase(TelegramPhase.Connecting)
        is TdApi.AuthorizationStateWaitPhoneNumber -> forPhase(TelegramPhase.NeedPhone)
        is TdApi.AuthorizationStateWaitCode -> code(state.codeInfo)
        is TdApi.AuthorizationStateWaitEmailAddress -> emailAddress(state.allowAppleId, state.allowGoogleId)
        is TdApi.AuthorizationStateWaitEmailCode -> emailCode(state)
        is TdApi.AuthorizationStateWaitPassword -> password(state)
        is TdApi.AuthorizationStateWaitOtherDeviceConfirmation -> otherDevice()
        is TdApi.AuthorizationStateWaitRegistration -> registration()
        is TdApi.AuthorizationStateWaitPremiumPurchase -> premium(state.supportEmailAddress)
        is TdApi.AuthorizationStateReady -> forPhase(TelegramPhase.Ready)
        is TdApi.AuthorizationStateLoggingOut,
        is TdApi.AuthorizationStateClosing,
        -> forPhase(TelegramPhase.LoggingOut)
        is TdApi.AuthorizationStateClosed -> forPhase(TelegramPhase.Closed)
        else -> unknown(state.constructor)
    }

    fun parametersFailed(code: Int, message: String): TelegramLoginGuide {
        val reason = when {
            message.contains("API_ID_INVALID") || message.contains("API_HASH_INVALID") ->
                "应用密钥不被接受。请核对 my.telegram.org 上的 api_id 和 api_hash。"
            message.contains("API_ID_PUBLISHED_FLOOD") -> "这个 api_id 暂时不能用。"
            code != 0 -> "Telegram 没有接受应用密钥（$code）。"
            else -> "Telegram 没有接受应用密钥。"
        }
        return guide(
            phase = TelegramPhase.ParametersFailed,
            step = 1,
            title = "应用密钥",
            body = reason + "可以重试，或修改后重新保存。原始返回没有显示在这里。",
            submitLabel = "重试连接",
            alternateLabel = "修改应用密钥",
        )
    }

    fun unknown(constructor: Int): TelegramLoginGuide {
        val which = if (constructor == 0) "一个不认识的授权状态" else "不认识的授权状态 $constructor"
        return guide(
            phase = TelegramPhase.Unsupported,
            step = 2,
            title = "登录账号",
            body = "Telegram 返回了$which。这个版本没有对应的输入，也不能替你提交。可以放弃这次登录，回到手机号。应用密钥还在。",
            alternateLabel = "回到手机号",
        )
    }

    fun allowSubmit(guide: TelegramLoginGuide, busy: Boolean, running: Boolean): Boolean {
        if (busy || running) return false
        return guide.submitLabel != null
    }

    private fun code(info: TdApi.AuthenticationCodeInfo?): TelegramLoginGuide {
        val delivery = describe(info?.type)
        val next = info?.nextType
        val wait = (info?.timeout ?: 0).coerceAtLeast(0)
        val nextUsable = next != null && !officialOnly(next)
        val resend = if (nextUsable) resendLabel(next) else null
        val extra = when {
            next == null -> ""
            officialOnly(next) -> "Telegram 的下一种方式只发给官方应用，这里不发起重发。"
            wait > 0 -> ""
            else -> ""
        }
        val phone = info?.phoneNumber?.trim().orEmpty().let { if (it.length in 8..20 && it.none { ch -> ch.isWhitespace() }) it else "" }
        val lead = if (phone.isNotEmpty()) "号码 $phone。" else ""
        return guide(
            phase = TelegramPhase.NeedCode,
            step = 2,
            title = "登录账号",
            body = lead + delivery.summary + extra,
            field = if (delivery.canType) TelegramInput.Code else TelegramInput.None,
            fieldLabel = delivery.label,
            submitLabel = if (delivery.canType) "提交验证码" else null,
            resendLabel = resend,
            resendWaitSeconds = if (resend != null) wait else 0,
            alternateLabel = "修改手机号",
            footnote = delivery.footnote,
        )
    }

    private fun emailAddress(allowApple: Boolean, allowGoogle: Boolean): TelegramLoginGuide {
        val blocked = when {
            allowApple && allowGoogle -> "这里不能用 Apple 或 Google 账号代替。"
            allowApple -> "这里不能用 Apple 账号代替。"
            allowGoogle -> "这里不能用 Google 账号代替。"
            else -> "这里只接受你输入的邮箱。"
        }
        return guide(
            phase = TelegramPhase.NeedEmail,
            step = 2,
            title = "登录账号",
            body = "Telegram 要求一个邮箱才能继续。$blocked",
            field = TelegramInput.Email,
            fieldLabel = "邮箱",
            submitLabel = "提交邮箱",
            alternateLabel = "修改手机号",
        )
    }

    private fun emailCode(state: TdApi.AuthorizationStateWaitEmailCode): TelegramLoginGuide {
        val info = state.codeInfo
        val pattern = info?.emailAddressPattern?.trim().orEmpty().let { if (it.length in 3..80 && it.none { ch -> ch.isWhitespace() }) it else "" }
        val length = info?.length ?: 0
        val where = if (pattern.isNotEmpty()) "验证码发到了 $pattern。" else "输入邮箱里的验证码。"
        val digits = if (length > 0) "共 $length 位。" else ""
        val reset = when (val waiting = state.emailAddressResetState) {
            is TdApi.EmailAddressResetStateAvailable -> {
                val wait = waiting.waitPeriod.coerceAtLeast(0)
                if (wait == 0) "Telegram 允许立即重置邮箱。这个应用不发起重置。"
                else "Telegram 允许等待 $wait 秒后重置邮箱。这个应用不发起重置。"
            }
            is TdApi.EmailAddressResetStatePending ->
                "邮箱重置已在进行，剩余 ${waiting.resetIn.coerceAtLeast(0)} 秒。这个应用不继续这项操作。"
            else -> ""
        }
        return guide(
            phase = TelegramPhase.NeedEmailCode,
            step = 2,
            title = "登录账号",
            body = where + digits + "重发要等 Telegram 允许，这里不另设倒计时。" + reset,
            field = TelegramInput.EmailCode,
            fieldLabel = "邮箱验证码",
            submitLabel = "提交邮箱验证码",
            resendLabel = "重发邮箱验证码",
            alternateLabel = "修改手机号",
        )
    }

    private fun password(state: TdApi.AuthorizationStateWaitPassword): TelegramLoginGuide {
        val hint = state.passwordHint?.trim().orEmpty().let { if (it.length in 1..80) it else "" }
        val pattern = state.recoveryEmailAddressPattern?.trim().orEmpty().let { if (it.contains('@') && it.length <= 80 && it.none { ch -> ch.isWhitespace() }) it else "" }
        if (pattern.isNotEmpty()) {
            return guide(
                phase = TelegramPhase.NeedPassword,
                step = 2,
                title = "登录账号",
                body = "恢复码已发到 $pattern。输入邮件里的验证码，不是两步验证密码。",
                field = TelegramInput.RecoveryCode,
                fieldLabel = "恢复邮件验证码",
                submitLabel = "确认恢复码",
                alternateLabel = "修改手机号",
            )
        }
        val recovery = if (state.hasRecoveryEmailAddress) "发送恢复邮件" else null
        return guide(
            phase = TelegramPhase.NeedPassword,
            step = 2,
            title = "登录账号",
            body = "这个账号开了两步验证。输入你在 Telegram 里设的密码，不是验证码，也不是应用密钥。",
            field = TelegramInput.Password,
            fieldLabel = "两步验证密码",
            submitLabel = "提交密码",
            maskField = true,
            alternateLabel = "修改手机号",
            footnote = listOfNotNull(
                hint.takeIf { it.isNotEmpty() }?.let { "提示：$it。" },
                recovery?.let { "可以$it，发到你在 Telegram 留的恢复邮箱。" },
            ).joinToString(""),
        )
    }

    fun recoveryAction(guide: TelegramLoginGuide): String? {
        if (guide.phase != TelegramPhase.NeedPassword || guide.field != TelegramInput.Password) return null
        if (!guide.footnote.contains("发送恢复邮件")) return null
        return "发送恢复邮件"
    }

    private fun otherDevice(): TelegramLoginGuide = guide(
        phase = TelegramPhase.NeedOtherDevice,
        step = 2,
        title = "登录账号",
        body = "Telegram 要求在另一台已经登录的设备上扫码确认。这个应用不显示二维码，也不打开确认链接，避免登录被旁人确认。可以放弃这次扫码，改回用手机号登录。",
        alternateLabel = "改用手机号登录",
    )

    private fun registration(): TelegramLoginGuide = guide(
        phase = TelegramPhase.NeedRegistration,
        step = 2,
        title = "登录账号",
        body = "这个手机号还没有 Telegram 账号。这个应用不代为注册，也不在这里展示或同意服务条款。可以换一个已经注册的号码。",
        alternateLabel = "换一个手机号",
    )

    private fun premium(supportEmail: String?): TelegramLoginGuide {
        val email = supportAddress(supportEmail)
        val support = if (email.isNotEmpty()) "Telegram 提供的支持邮箱是 $email。" else "Telegram 没有返回可用的支持邮箱。"
        return guide(
            phase = TelegramPhase.NeedPremium,
            step = 2,
            title = "登录账号",
            body = "Telegram 要求先在应用商店购买 Premium 才能继续这次登录。这个应用没有商店购买，不能代付。${support}可以放弃这次登录，回到手机号。",
            alternateLabel = "回到手机号",
        )
    }

    private fun describe(type: TdApi.AuthenticationCodeType?): Delivery = when (type) {
        is TdApi.AuthenticationCodeTypeTelegramMessage -> Delivery(
            "验证码发到了另一个已登录的 Telegram 会话里，不是短信。",
            "验证码",
            lengthNote(type.length),
            canType = true,
        )
        is TdApi.AuthenticationCodeTypeSms -> Delivery(
            "验证码通过短信发到这个手机号。非官方应用有时收不到短信。",
            "短信验证码",
            lengthNote(type.length),
            canType = true,
        )
        is TdApi.AuthenticationCodeTypeSmsWord -> Delivery(
            "验证码是短信里的一个单词。",
            "短信里的单词",
            prefixNote("开头", type.firstLetter),
            canType = true,
        )
        is TdApi.AuthenticationCodeTypeSmsPhrase -> Delivery(
            "验证码是短信里的短语。",
            "短信里的短语",
            prefixNote("第一个词", type.firstWord),
            canType = true,
        )
        is TdApi.AuthenticationCodeTypeCall -> Delivery(
            "验证码在一通来电里，听数字即可。",
            "来电里的数字",
            lengthNote(type.length),
            canType = true,
        )
        is TdApi.AuthenticationCodeTypeFlashCall -> Delivery(
            "Telegram 会打来并马上挂断。来电号码就是验证码。这个应用不读取通话记录，需要你自己看号码后填入。",
            "来电号码",
            prefixNote("号码样式", type.pattern),
            canType = true,
        )
        is TdApi.AuthenticationCodeTypeMissedCall -> Delivery(
            "来电会马上挂断，末尾几位是验证码。",
            "来电末几位",
            listOf(prefixNote("来电开头", type.phoneNumberPrefix), lengthNote(type.length)).filter { it.isNotEmpty() }.joinToString(""),
            canType = true,
        )
        is TdApi.AuthenticationCodeTypeFragment -> Delivery(
            "验证码在 Fragment 网站，需要用持有这个号码的钱包登录后查看。",
            "Fragment 验证码",
            listOf(lengthNote(type.length), publicHttps(type.url).let { if (it.isEmpty()) "" else "打开 $it" }).filter { it.isNotEmpty() }.joinToString(""),
            canType = true,
        )
        is TdApi.AuthenticationCodeTypeFirebaseAndroid -> Delivery(
            "这种验证码只发给 Telegram 官方 Android 应用，这里收不到，也不能代收。",
            "",
            "",
            canType = false,
        )
        is TdApi.AuthenticationCodeTypeFirebaseIos -> Delivery(
            "这种验证码只发给 Telegram 官方 iOS 应用，这里收不到，也不能代收。",
            "",
            "",
            canType = false,
        )
        null -> Delivery(
            "Telegram 要求验证码，但没有说明发送渠道。这里不猜测具体方式。",
            "验证码",
            "",
            canType = true,
        )
        else -> Delivery(
            "Telegram 返回了这里不认识的验证码渠道。不猜测具体方式，也不能代收。",
            "",
            "",
            canType = false,
        )
    }

    private fun officialOnly(type: TdApi.AuthenticationCodeType?): Boolean =
        type is TdApi.AuthenticationCodeTypeFirebaseAndroid || type is TdApi.AuthenticationCodeTypeFirebaseIos

    private fun resendLabel(type: TdApi.AuthenticationCodeType?): String = when (type) {
        is TdApi.AuthenticationCodeTypeTelegramMessage -> "改由 Telegram 会话重发"
        is TdApi.AuthenticationCodeTypeSms -> "改用短信重发"
        is TdApi.AuthenticationCodeTypeSmsWord -> "改用短信单词重发"
        is TdApi.AuthenticationCodeTypeSmsPhrase -> "改用短信短语重发"
        is TdApi.AuthenticationCodeTypeCall -> "改用来电重发"
        is TdApi.AuthenticationCodeTypeFlashCall -> "改用闪断来电重发"
        is TdApi.AuthenticationCodeTypeMissedCall -> "改用未接来电重发"
        is TdApi.AuthenticationCodeTypeFragment -> "改由 Fragment 重发"
        else -> "按 Telegram 的下一种方式重发"
    }

    private fun lengthNote(length: Int): String = if (length > 0) "共 $length 位。" else ""

    private fun prefixNote(name: String, raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.length > 40 || text.any { it == '\n' || it == '\r' }) return ""
        return "$name：$text。"
    }

    private fun supportAddress(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.length !in 3..80 || text.any { it.isWhitespace() }) return ""
        val at = text.indexOf('@')
        if (at <= 0 || at == text.lastIndex || text.count { it == '@' } != 1) return ""
        return text
    }

    private fun publicHttps(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (!text.startsWith("https://") || text.length > 200 || text.any { it.isWhitespace() }) return ""
        return text
    }

    private fun guide(
        phase: TelegramPhase,
        step: Int,
        title: String,
        body: String,
        field: TelegramInput = TelegramInput.None,
        fieldLabel: String = "",
        submitLabel: String? = null,
        resendLabel: String? = null,
        resendWaitSeconds: Int = 0,
        alternateLabel: String? = null,
        footnote: String = "",
        maskField: Boolean = false,
    ) = TelegramLoginGuide(
        phase = phase,
        step = step,
        title = title,
        body = body,
        field = field,
        fieldLabel = fieldLabel,
        submitLabel = submitLabel,
        resendLabel = resendLabel,
        resendWaitSeconds = resendWaitSeconds,
        alternateLabel = alternateLabel,
        footnote = footnote,
        maskField = maskField,
    )

    private data class Delivery(
        val summary: String,
        val label: String,
        val footnote: String,
        val canType: Boolean,
    )
}
