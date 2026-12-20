namespace HolyVideo.Windows.Core.Utilities;

public sealed record TelegramPhaseStage(string UpdateName, string Phase, string Description);

/// <summary>把 telegram.auth_phase 的阶段名映射为中文说明，并在页面展示完整状态机。</summary>
public static class TelegramAuthPhases
{
    public static IReadOnlyList<TelegramPhaseStage> Stages { get; } = new List<TelegramPhaseStage>
    {
        new("authorizationStateWaitTdlibParameters", "Connecting", "等待 TDLib 参数（连接中）"),
        new("authorizationStateWaitPhoneNumber", "NeedPhone", "需要输入手机号"),
        new("authorizationStateWaitCode", "NeedCode", "需要输入登录验证码"),
        new("authorizationStateWaitEmailAddress", "NeedEmail", "需要输入邮箱地址"),
        new("authorizationStateWaitEmailCode", "NeedEmailCode", "需要输入邮箱验证码"),
        new("authorizationStateWaitPassword", "NeedPassword", "需要输入两步验证密码"),
        new("authorizationStateWaitOtherDeviceConfirmation", "NeedOtherDevice", "需要其他设备确认登录"),
        new("authorizationStateWaitRegistration", "NeedRegistration", "需要注册 Telegram 账号"),
        new("authorizationStateWaitPremiumPurchase", "NeedPremium", "需要 Premium 订阅"),
        new("authorizationStateReady", "Ready", "已登录就绪"),
        new("authorizationStateLoggingOut", "LoggingOut", "正在退出登录"),
        new("authorizationStateClosing", "LoggingOut", "正在关闭"),
        new("authorizationStateClosed", "Closed", "已关闭"),
    };

    public static string Describe(string? phase)
    {
        if (string.IsNullOrWhiteSpace(phase))
        {
            return "未知阶段";
        }

        foreach (var stage in Stages)
        {
            if (string.Equals(stage.Phase, phase, StringComparison.OrdinalIgnoreCase))
            {
                return stage.Description;
            }
        }

        return phase switch
        {
            "NeedCredentials" => "需要 API 凭据（api_id / api_hash）",
            "ParametersFailed" => "TDLib 参数初始化失败",
            "Unsupported" => "不支持的状态",
            _ => phase!,
        };
    }
}
