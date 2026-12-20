//! 对照 HolyVideo Android 端 `xcollect/` 的 X（Twitter）媒体时间线采集器。
//!
//! 支持 UserMedia / UserTweets / TweetResultByRestId 响应解析，处理转发、
//! 引用推文、外链推文、他人来源视频开关（`keep_foreign_videos`）、最佳 MP4
//! 排序与时长/封面提取，并导出 HolyVideo 目录 JSON 与 Markdown 目录。
//! 所有网络请求经由可注入的 [`XTransport`] trait。

mod collector;
mod cookie;
mod endpoints;
mod error;
mod handles;
mod safety;
mod session;
mod timeline;
mod writer;

pub use collector::{XCollector, XCollectOutcome, XCollectRequest};
pub use cookie::{login_still_valid, LoginChoice, ParsedLogin, XCookiePaste};
pub use endpoints::XEndpoints;
pub use error::XCollectError;
pub use handles::XHandles;
pub use safety::XSafety;
pub use session::{XHttpResult, XSession, XTransport};
pub use timeline::{
    parse_tweet_result_by_rest_id, parse_user_media, parse_user_tweets, XRawPost, XRawVideo,
    XTimeline, XTimelinePage, XUserProfile,
};
pub use writer::{XCatalogDraft, XCatalogWriter};

impl From<XCollectError> for hv_model::AppError {
    fn from(value: XCollectError) -> Self {
        if value.invalidates_login {
            hv_model::AppError::LoginInvalid(value.message)
        } else if value.cancelled {
            hv_model::AppError::Cancelled
        } else if value.message.contains("限流") {
            hv_model::AppError::RateLimited(value.message)
        } else if value.message.contains("需要登录") || value.message.contains("cookie") {
            hv_model::AppError::LoginRequired(value.message)
        } else if value.message.contains("网络") {
            hv_model::AppError::Network(value.message)
        } else {
            hv_model::AppError::Network(value.message)
        }
    }
}
