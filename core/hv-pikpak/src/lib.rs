//! 对照 HolyVideo Android 端 `pikpak/`：分享链接解析、目录/媒体响应解析、
//! 鉴权与 PikPak API 请求封装（可注入 HTTP trait）。目录只保存文件引用，
//! 不保存登录密码或会过期的 CDN 签名地址。

mod api;
mod catalog;
mod errors;
mod refs;
mod walk;

pub use api::{
    parse_file_detail, parse_file_list, parse_node, parse_share_info, PikPakClient, PikPakConfig,
    PikPakDownloadLink, PikPakFileDetail, PikPakFileList, PikPakHttp, PikPakHttpRequest,
    PikPakHttpResponse, PikPakMediaDetail, PikPakSession, PikPakShareInfo, PikPakVideoInfo,
};
pub use catalog::{
    PikPakCatalog, PikPakNode, PikPakQuality, PikPakQualities, PikPakTier, PikPakVariantDraft,
};
pub use errors::{PikPakError, PikPakErrors, PikPakSecrets};
pub use refs::{PikPakLinks, PikPakPlayback, PikPakRef, PikPakShareLink};
pub use walk::{
    PikPakFolder, PikPakFolderPages, PikPakPageBatch, PikPakPageGather, PikPakPages, PikPakProgress,
    PikPakWalk, PikPakWalkLimits, PikPakWalkResult, PikPakWalkStop,
};

impl From<PikPakError> for hv_model::AppError {
    fn from(value: PikPakError) -> Self {
        if value.captcha_required {
            hv_model::AppError::LoginRequired(value.message)
        } else if value.refresh_token_invalid || value.interactive_login_required {
            hv_model::AppError::LoginInvalid(value.message)
        } else if value.network {
            hv_model::AppError::Network(value.message)
        } else if value.status == 404 {
            hv_model::AppError::NotFound(value.message)
        } else if value.status == 429 {
            hv_model::AppError::RateLimited(value.message)
        } else if value.status == 0 {
            hv_model::AppError::Config(value.message)
        } else {
            hv_model::AppError::Network(value.message)
        }
    }
}
