use std::collections::BTreeMap;

use percent_encoding::{utf8_percent_encode, AsciiSet, NON_ALPHANUMERIC};
use serde_json::{Map, Value};

/// 对照 Android `XEndpoints`：公开 Web GraphQL 媒体时间线的接口常量。
pub struct XEndpoints;

pub const USER_BY_SCREEN_NAME: &str = "AMIBMjtxEEATh4z8V9GtRg/UserByScreenName";
pub const USER_BY_REST_ID: &str = "mxaYWwt52eAb6OAzYHMVzg/UserByRestId";
pub const USER_MEDIA: &str = "iTSlWbsmD00dAE7Sk9xvIw/UserMedia";
pub const BEARER: &str = "Bearer AAAAAAAAAAAAAAAAAAAAANRILgAAAAAAnNwIzUejRCOuH5E6I8xnZz4puTs%3D1Zv7ttfk8LF81IUq16cHjhLTvJu4FA33AGWWjCpTnA";
pub const USER_AGENT: &str = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

/// 与 Java URLEncoder.encode(value, UTF_8).replace("+", "%20") 对齐。
const ENCODE_SET: &AsciiSet = &NON_ALPHANUMERIC
    .remove(b'-')
    .remove(b'_')
    .remove(b'.')
    .remove(b'*');

pub const FEATURES: &[(&str, bool)] = &[
    ("articles_preview_enabled", true),
    ("c9s_tweet_anatomy_moderator_badge_enabled", true),
    ("communities_web_enable_tweet_community_results_fetch", true),
    ("creator_subscriptions_quote_tweet_preview_enabled", false),
    ("creator_subscriptions_tweet_preview_api_enabled", true),
    ("freedom_of_speech_not_reach_fetch_enabled", true),
    ("graphql_is_translatable_rweb_tweet_is_translatable_enabled", true),
    ("longform_notetweets_consumption_enabled", true),
    ("longform_notetweets_inline_media_enabled", true),
    ("longform_notetweets_rich_text_read_enabled", true),
    ("responsive_web_edit_tweet_api_enabled", true),
    ("responsive_web_enhance_cards_enabled", false),
    ("responsive_web_graphql_exclude_directive_enabled", true),
    ("responsive_web_graphql_skip_user_profile_image_extensions_enabled", false),
    ("responsive_web_grok_community_note_auto_translation_is_enabled", false),
    ("responsive_web_graphql_timeline_navigation_enabled", true),
    ("responsive_web_grok_imagine_annotation_enabled", false),
    ("responsive_web_media_download_video_enabled", false),
    ("responsive_web_profile_redirect_enabled", true),
    ("responsive_web_twitter_article_tweet_consumption_enabled", true),
    ("rweb_tipjar_consumption_enabled", true),
    ("rweb_video_timestamps_enabled", true),
    ("standardized_nudges_misinfo", true),
    ("tweet_awards_web_tipping_enabled", false),
    ("tweet_with_visibility_results_prefer_gql_limited_actions_policy_enabled", true),
    ("tweet_with_visibility_results_prefer_gql_media_interstitial_enabled", false),
    ("tweetypie_unmention_optimization_enabled", true),
    ("verified_phone_label_enabled", false),
    ("view_counts_everywhere_api_enabled", true),
    ("responsive_web_grok_analyze_button_fetch_trends_enabled", false),
    ("premium_content_api_read_enabled", false),
    ("profile_label_improvements_pcf_label_in_post_enabled", false),
    ("responsive_web_grok_share_attachment_enabled", false),
    ("responsive_web_grok_analyze_post_followups_enabled", false),
    ("responsive_web_grok_image_annotation_enabled", false),
    ("responsive_web_grok_analysis_button_from_backend", false),
    ("responsive_web_jetfuel_frame", false),
    ("rweb_video_screen_enabled", true),
    ("responsive_web_grok_show_grok_translated_post", true),
];

pub const USER_FEATURES: &[(&str, bool)] = &[
    ("highlights_tweets_tab_ui_enabled", true),
    ("hidden_profile_likes_enabled", true),
    ("creator_subscriptions_tweet_preview_api_enabled", true),
    ("hidden_profile_subscriptions_enabled", true),
    ("subscriptions_verification_info_verified_since_enabled", true),
    ("subscriptions_verification_info_is_identity_verified_enabled", false),
    ("responsive_web_twitter_article_notes_tab_enabled", false),
    ("subscriptions_feature_can_gift_premium", false),
    ("profile_label_improvements_pcf_label_in_post_enabled", false),
];

impl XEndpoints {
    pub const USER_BY_SCREEN_NAME: &'static str = crate::endpoints::USER_BY_SCREEN_NAME;
    pub const USER_BY_REST_ID: &'static str = crate::endpoints::USER_BY_REST_ID;
    pub const USER_MEDIA: &'static str = crate::endpoints::USER_MEDIA;
    pub const BEARER: &'static str = crate::endpoints::BEARER;
    pub const USER_AGENT: &'static str = crate::endpoints::USER_AGENT;

    pub fn encode(value: &str) -> String {
        utf8_percent_encode(value, ENCODE_SET).to_string()
    }

    /// 构造 GraphQL 请求地址。
    pub fn url(
        operation: &str,
        variables: &Value,
        features: &[(String, bool)],
        field_toggles: Option<&Value>,
    ) -> String {
        let mut query = String::new();
        query.push_str("variables=");
        query.push_str(&Self::encode(&variables.to_string()));
        query.push_str("&features=");
        query.push_str(&Self::encode(&features_json_string(features)));
        if let Some(toggles) = field_toggles {
            query.push_str("&fieldToggles=");
            query.push_str(&Self::encode(&toggles.to_string()));
        }
        format!("https://x.com/i/api/graphql/{}?{}", operation, query)
    }
}

pub fn features_json_string(features: &[(String, bool)]) -> String {
    let mut map = Map::new();
    for (key, value) in features {
        map.insert(key.clone(), Value::Bool(*value));
    }
    Value::Object(map).to_string()
}

/// 合并基础 features、附加基础 features 与接口要求补上的 features。
pub fn merged_features(extras: &BTreeMap<String, bool>, groups: &[&[(&str, bool)]]) -> Vec<(String, bool)> {
    let mut order: Vec<String> = Vec::new();
    let mut values: BTreeMap<String, bool> = BTreeMap::new();
    let mut insert = |key: &str, value: bool| {
        if !values.contains_key(key) {
            order.push(key.to_string());
        }
        values.insert(key.to_string(), value);
    };
    for group in groups {
        for (key, value) in *group {
            insert(key, *value);
        }
    }
    for (key, value) in extras {
        if !values.contains_key(key) {
            order.push(key.clone());
        }
        values.insert(key.clone(), *value);
    }
    order
        .into_iter()
        .map(|key| {
            let value = values.get(&key).copied().unwrap_or(false);
            (key, value)
        })
        .collect()
}
