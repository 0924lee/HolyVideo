use crate::catalog_export;
use crate::catalog_joiner;
use crate::catalog_models::{ClipBuild, FeedClip, ParsedFile, PostRecord, SourceDocument};
use crate::catalog_parsers;
use crate::catalog_source;
use crate::cms_directory;
use crate::cms_urls;
use crate::cms_hls;
use crate::cms_import;
use crate::cms_strategy;
use crate::cover_cipher;
use crate::error::{BizError, BizResult, ErrorKind};
use crate::import_router;
use crate::orchestration;
use crate::mac_cms;
use crate::plugin_package;
use crate::plugin_pages;
use crate::player_strategy;
use crate::plugin_play;
use crate::share_code;
use crate::source_variants::{self, QualityTier, SourceVariant};
use crate::subscription;
use crate::x_catalog_writer;
use crate::x_cookie;
use crate::x_handles;
use crate::x_safety;
use crate::x_timeline;
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jbyteArray, jstring};
use jni::JNIEnv;
use serde_json::{Map, Value};
use std::panic::{catch_unwind, AssertUnwindSafe};

fn envelope_ok(data: Value) -> String {
    let mut map = Map::new();
    map.insert("ok".into(), Value::Bool(true));
    map.insert("data".into(), data);
    Value::Object(map).to_string()
}

fn envelope_err(error: &BizError) -> String {
    let mut map = Map::new();
    map.insert("ok".into(), Value::Bool(false));
    map.insert("kind".into(), Value::String(error_kind_name(error.kind).into()));
    map.insert("message".into(), Value::String(error.message.clone()));
    Value::Object(map).to_string()
}

fn error_kind_name(kind: ErrorKind) -> &'static str {
    match kind {
        ErrorKind::PluginInput => "pluginInput",
        ErrorKind::CmsNotJson => "cmsNotJson",
        ErrorKind::CmsHtml => "cmsHtml",
        ErrorKind::CmsProtocol => "cmsProtocol",
        ErrorKind::CmsNoPlayable => "cmsNoPlayable",
        ErrorKind::CmsRejected => "cmsRejected",
        ErrorKind::IllegalArgument => "illegalArgument",
        ErrorKind::XCollect => "xCollect",
        ErrorKind::Fallback => "fallback",
        ErrorKind::Native => "native",
    }
}

fn payload_str<'a>(payload: &'a Value, key: &str) -> &'a str {
    payload.get(key).and_then(Value::as_str).unwrap_or("")
}

fn payload_bool(payload: &Value, key: &str) -> bool {
    payload.get(key).and_then(Value::as_bool).unwrap_or(false)
}

fn dispatch(op: &str, payload: &Value) -> BizResult<Value> {
    match op {
        "share.encode" => {
            Ok(Value::String(share_code::encode(payload_str(payload, "json"))?))
        }
        "share.decode" => {
            let json = share_code::decode(payload_str(payload, "text"))?;
            Ok(Value::String(json))
        }
        "share.decodeBody" => {
            let json = share_code::decode_body(payload_str(payload, "body"))?;
            Ok(Value::String(json))
        }
        "import.route" => {
            let decision = import_router::route(payload_str(payload, "raw"))?;
            Ok(serde_json::to_value(decision).map_err(|e| BizError::native(e.to_string()))?)
        }
        "subscription.looksLike" => {
            let result = subscription::looks_like(payload_str(payload, "text"))?;
            Ok(Value::Bool(result))
        }
        "subscription.parse" => {
            let result = subscription::parse(payload_str(payload, "text"), payload_bool(payload, "allowHttp"))?;
            Ok(serde_json::to_value(result).map_err(|e| BizError::native(e.to_string()))?)
        }
        "subscription.merge" => {
            let texts: Vec<String> = payload
                .get("texts")
                .and_then(Value::as_array)
                .map(|items| {
                    items
                        .iter()
                        .filter_map(|v| v.as_str().map(|s| s.to_string()))
                        .collect()
                })
                .unwrap_or_default();
            let result = subscription::merge(&texts, payload_bool(payload, "allowHttp"))?;
            Ok(serde_json::to_value(result).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPackage.looksLikePackage" => {
            Ok(Value::Bool(plugin_package::looks_like_package(payload_str(payload, "text"))?))
        }
        "pluginPackage.looksLikeBundle" => {
            Ok(Value::Bool(plugin_package::looks_like_bundle(payload_str(payload, "text"))?))
        }
        "pluginPackage.parse" => {
            let document = plugin_package::parse_document(payload_str(payload, "text"))?;
            Ok(serde_json::to_value(document).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPackage.parseBundle" => {
            let (documents, skipped) = plugin_package::parse_bundle(payload_str(payload, "text"))?;
            let mut map = Map::new();
            map.insert(
                "documents".into(),
                serde_json::to_value(documents).map_err(|e| BizError::native(e.to_string()))?,
            );
            map.insert(
                "skipped".into(),
                Value::Array(skipped.into_iter().map(Value::String).collect()),
            );
            Ok(Value::Object(map))
        }
        "catalog.parseFile" => {
            let parsed = catalog_parsers::parse_file(
                payload_str(payload, "fileName"),
                payload_str(payload, "text"),
            )?;
            Ok(serde_json::to_value(parsed).map_err(|e| BizError::native(e.to_string()))?)
        }
        "catalog.parseJson" => {
            let parsed = catalog_parsers::parse_json(
                payload_str(payload, "fileName"),
                payload_str(payload, "text"),
            )?;
            Ok(serde_json::to_value(parsed).map_err(|e| BizError::native(e.to_string()))?)
        }
        "catalog.parseMarkdown" => {
            let parsed = catalog_parsers::parse_markdown(
                payload_str(payload, "fileName"),
                payload_str(payload, "text"),
            );
            Ok(serde_json::to_value(parsed).map_err(|e| BizError::native(e.to_string()))?)
        }
        "catalog.parseCsv" => {
            let parsed = catalog_parsers::parse_csv(
                payload_str(payload, "fileName"),
                payload_str(payload, "text"),
            );
            Ok(serde_json::to_value(parsed).map_err(|e| BizError::native(e.to_string()))?)
        }
        "catalog.parseCsvRows" => {
            let rows = catalog_parsers::parse_csv_rows(payload_str(payload, "text"));
            let value = Value::Array(
                rows.into_iter()
                    .map(|row| Value::Array(row.into_iter().map(Value::String).collect()))
                    .collect(),
            );
            Ok(value)
        }
        "catalog.suggestName" => {
            let posts: Vec<PostRecord> = serde_json::from_value(
                payload.get("posts").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("posts payload: {}", e)))?;
            Ok(Value::String(catalog_parsers::suggest_name(
                payload_str(payload, "fileName"),
                &posts,
                payload_str(payload, "metaName"),
            )))
        }
        "catalog.groupName" => {
            let posts: Vec<PostRecord> = serde_json::from_value(
                payload.get("posts").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("posts payload: {}", e)))?;
            Ok(Value::String(catalog_parsers::group_name(&posts)))
        }
        "catalog.canonicalPostUrl" => Ok(Value::String(catalog_parsers::canonical_post_url(
            payload_str(payload, "account"),
            payload_str(payload, "postId"),
            payload_str(payload, "raw"),
        ))),
        "catalog.parseStatus" => {
            let parsed = catalog_parsers::parse_status(payload_str(payload, "raw"));
            Ok(match parsed {
                Some((user, id)) => Value::Array(vec![Value::String(user), Value::String(id)]),
                None => Value::Null,
            })
        }
        "catalogSource.resolve" => {
            let found = catalog_source::resolve_from_payload(payload)?;
            Ok(serde_json::to_value(found).map_err(|e| BizError::native(e.to_string()))?)
        }
        "catalogSource.configure" => {
            let found = catalog_source::configure(payload_str(payload, "raw"))?;
            Ok(serde_json::to_value(found).map_err(|e| BizError::native(e.to_string()))?)
        }
        "catalogSource.label" => {
            let handles: Vec<String> = payload
                .get("handles")
                .and_then(Value::as_array)
                .map(|a| a.iter().filter_map(|v| v.as_str().map(|s| s.to_string())).collect())
                .unwrap_or_default();
            Ok(Value::String(catalog_source::label(
                payload_str(payload, "platform"),
                &handles,
            )))
        }
        "catalogSource.encodeAccounts" => {
            let handles: Vec<String> = payload
                .get("handles")
                .and_then(Value::as_array)
                .map(|a| a.iter().filter_map(|v| v.as_str().map(|s| s.to_string())).collect())
                .unwrap_or_default();
            Ok(Value::String(catalog_source::encode_accounts(&handles)))
        }
        "catalogSource.decodeAccounts" => {
            let handles = catalog_source::decode_accounts(payload_str(payload, "raw"));
            Ok(Value::Array(handles.into_iter().map(Value::String).collect()))
        }
        "catalogJoiner.build" => {
            let build = catalog_joiner::build_from_payload(payload)?;
            Ok(serde_json::to_value(build).map_err(|e| BizError::native(e.to_string()))?)
        }
        "catalogJoiner.indexOf" => {
            let index = catalog_joiner::index_from_payload(payload)?;
            let mut entries = Vec::new();
            for (post_id, assets) in index {
                let mut map = Map::new();
                map.insert("postId".into(), Value::String(post_id));
                map.insert(
                    "assets".into(),
                    serde_json::to_value(assets).map_err(|e| BizError::native(e.to_string()))?,
                );
                entries.push(Value::Object(map));
            }
            Ok(Value::Array(entries))
        }
        "catalogJoiner.newestFirst" => {
            let clips: Vec<FeedClip> = serde_json::from_value(
                payload.get("clips").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("clips payload: {}", e)))?;
            let out = catalog_joiner::newest_first(&clips);
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "sourceVariants.normalize" => source_variants::normalize_json(payload),
        "sourceVariants.cleanLabel" => Ok(Value::String(source_variants::clean_label(payload_str(
            payload, "raw",
        )))),
        "sourceVariants.encode" => {
            let variants: Vec<SourceVariant> = serde_json::from_value(
                payload.get("variants").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("variants payload: {}", e)))?;
            Ok(Value::String(source_variants::encode(&variants)))
        }
        "sourceVariants.decode" => {
            let raw = payload.get("raw").and_then(Value::as_str);
            let out = source_variants::decode_strict(raw)?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "sourceVariants.select" | "sourceVariants.choose" => {
            let variants: Vec<SourceVariant> = serde_json::from_value(
                payload.get("variants").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("variants payload: {}", e)))?;
            let tier: QualityTier = serde_json::from_value(
                payload.get("tier").cloned().unwrap_or(Value::Null),
            )
            .unwrap_or_else(|_| QualityTier::highest());
            let out = if op == "sourceVariants.select" {
                source_variants::select(&variants, &tier)
            } else {
                source_variants::choose(&variants, &tier)
            };
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.page" => {
            let out = plugin_pages::page(
                payload_str(payload, "text"),
                payload.get("fallbackPage").and_then(Value::as_i64).unwrap_or(1) as i32,
                payload_bool(payload, "albums"),
            )?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.works" => {
            let out = plugin_pages::works(
                payload_str(payload, "text"),
                payload.get("fallbackPage").and_then(Value::as_i64).unwrap_or(1) as i32,
            )?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.detail" => {
            let out = plugin_pages::detail(payload_str(payload, "text"), payload_str(payload, "vodId"))?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.comments" => {
            let out = plugin_pages::comments(
                payload_str(payload, "text"),
                payload.get("episode").and_then(Value::as_i64).unwrap_or(1) as i32,
            )?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.segments" => {
            let out = plugin_pages::segments(payload_str(payload, "text"))?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.attachPlayback" => {
            let detail: crate::mac_cms::CmsDetail =
                serde_json::from_value(payload.get("detail").cloned().unwrap_or(Value::Null))
                    .map_err(|e| BizError::native(format!("detail payload: {}", e)))?;
            let out = plugin_pages::attach_playback(
                &detail,
                payload_str(payload, "postPayload"),
                payload_str(payload, "playbackPayload"),
                payload_str(payload, "origin"),
            )?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.body" => {
            let out = plugin_pages::body(payload_str(payload, "html"));
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.prose" => Ok(Value::String(plugin_pages::prose(
            payload_str(payload, "blurb"),
            payload_str(payload, "body"),
        ))),
        "pluginPages.playbackUrl" => {
            Ok(Value::String(plugin_pages::playback_url(payload_str(payload, "text"))?))
        }
        "pluginPages.runtimeCategories" => {
            let out = plugin_pages::runtime_categories(payload_str(payload, "text"))?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.tags" => {
            let out = plugin_pages::tags(payload_str(payload, "text"))?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.searchHot" => {
            let out = plugin_pages::search_hot(payload_str(payload, "text"))?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.authorDirectory" => {
            let out = plugin_pages::author_directory(payload_str(payload, "text"))?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.tagDirectory" => {
            let out = plugin_pages::tag_directory(payload_str(payload, "text"))?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.related" => {
            let out = plugin_pages::related(payload_str(payload, "text"))?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.mirrors" => {
            let out = plugin_pages::mirrors(payload_str(payload, "text"))?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.withCoversPage" => {
            let page: crate::mac_cms::CmsPage =
                serde_json::from_value(payload.get("page").cloned().unwrap_or(Value::Null))
                    .map_err(|e| BizError::native(format!("page payload: {}", e)))?;
            let out = plugin_pages::with_covers_page(&page, payload_str(payload, "origin"));
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.withCoversDetail" => {
            let detail: crate::mac_cms::CmsDetail =
                serde_json::from_value(payload.get("detail").cloned().unwrap_or(Value::Null))
                    .map_err(|e| BizError::native(format!("detail payload: {}", e)))?;
            let out = plugin_pages::with_covers_detail(&detail, payload_str(payload, "origin"));
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPages.withCoversItems" => {
            let items: Vec<crate::mac_cms::CmsItem> =
                serde_json::from_value(payload.get("items").cloned().unwrap_or(Value::Array(Vec::new())))
                    .map_err(|e| BizError::native(format!("items payload: {}", e)))?;
            let out = plugin_pages::with_covers_items(&items, payload_str(payload, "origin"));
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginInline.register" => {
            let out = plugin_play::register_from_payload(payload)?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pluginPlay.parse" => {
            let out = plugin_play::parse_from_payload(payload)?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "macCms.categories" => {
            let out = mac_cms::categories(payload_str(payload, "text"))?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "macCms.page" => {
            let out = mac_cms::page(payload_str(payload, "text"), payload_str(payload, "api"))?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "macCms.detail" => {
            let out = mac_cms::detail(
                payload_str(payload, "text"),
                payload_str(payload, "api"),
                payload_str(payload, "vodId"),
            )?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "cmsDirectoryCache.writeTags" => {
            let directory: cms_directory::CmsTagDirectory = serde_json::from_value(
                payload.get("directory").cloned().unwrap_or(Value::Null),
            )
            .map_err(|e| BizError::native(format!("tags directory payload: {}", e)))?;
            Ok(Value::String(cms_directory::write_tags(&directory)))
        }
        "cmsDirectoryCache.readTags" => {
            let out = cms_directory::read_tags(payload_str(payload, "payload"))?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "cmsDirectoryCache.writeAuthors" => {
            let directory: cms_directory::CmsAuthorDirectory = serde_json::from_value(
                payload.get("directory").cloned().unwrap_or(Value::Null),
            )
            .map_err(|e| BizError::native(format!("authors directory payload: {}", e)))?;
            Ok(Value::String(cms_directory::write_authors(&directory)))
        }
        "cmsDirectoryCache.readAuthors" => {
            let out = cms_directory::read_authors(payload_str(payload, "payload"))?;
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "xTimeline.user" => {
            let root = x_timeline::parse_root_object(payload)?;
            let user = x_timeline::user(&root)?;
            Ok(serde_json::to_value(user).map_err(|e| BizError::native(e.to_string()))?)
        }
        "xTimeline.page" => {
            let root = x_timeline::parse_root_element(payload)?;
            let result = x_timeline::page(&root, payload_bool(payload, "includeNestedReposts"))?;
            Ok(serde_json::to_value(result).map_err(|e| BizError::native(e.to_string()))?)
        }
        "xTimeline.linkedTweet" => {
            let root = x_timeline::parse_root_object(payload)?;
            let result = x_timeline::linked_tweet(&root)?;
            Ok(serde_json::to_value(result).map_err(|e| BizError::native(e.to_string()))?)
        }
        "xCookie.parse" => {
            let parsed = x_cookie::parse(
                payload_str(payload, "text"),
                payload.get("nowEpochMs").and_then(Value::as_i64).unwrap_or(0),
            )?;
            let mut map = Map::new();
            map.insert("authToken".into(), Value::String(parsed.auth_token));
            map.insert("ct0".into(), Value::String(parsed.ct0));
            map.insert(
                "expiresAtMillis".into(),
                parsed.expires_at_millis.map(Value::from).unwrap_or(Value::Null),
            );
            Ok(Value::Object(map))
        }
        "xCookie.choose" => {
            let saved = payload.get("savedAuthToken").and_then(Value::as_str).zip(
                payload.get("savedCt0").and_then(Value::as_str),
            );
            let choice = x_cookie::choose(
                payload_str(payload, "paste"),
                payload_str(payload, "authToken"),
                payload_str(payload, "ct0"),
                saved,
                payload_bool(payload, "remember"),
                payload.get("nowEpochMs").and_then(Value::as_i64).unwrap_or(0),
            )?;
            let mut map = Map::new();
            map.insert("authToken".into(), Value::String(choice.auth_token));
            map.insert("ct0".into(), Value::String(choice.ct0));
            map.insert("save".into(), Value::Bool(choice.save));
            map.insert(
                "expiresAtMillis".into(),
                choice.expires_at_millis.map(Value::from).unwrap_or(Value::Null),
            );
            Ok(Value::Object(map))
        }
        "cmsImport.plan" => cms_import::plan_payload(payload),
        "cmsImport.missing" => cms_import::missing_payload(payload),
        "cmsImport.newId" => {
            let taken: Vec<String> = payload
                .get("taken")
                .and_then(Value::as_array)
                .map(|a| a.iter().filter_map(|v| v.as_str().map(|s| s.to_string())).collect())
                .unwrap_or_default();
            let mut set: std::collections::HashSet<String> = taken.into_iter().collect();
            let id = cms_import::new_id(
                payload_str(payload, "host"),
                payload_str(payload, "api"),
                &mut set,
            );
            Ok(Value::String(id))
        }
        "cmsImport.shortHash" => Ok(Value::String(cms_import::short_hash(payload_str(payload, "api")))),
        "catalogExport.postsOf" => {
            let clips: Vec<catalog_export::ClipEntity> = serde_json::from_value(
                payload.get("clips").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("clips payload: {}", e)))?;
            let posts = catalog_export::posts_of(&clips);
            Ok(serde_json::to_value(posts).map_err(|e| BizError::native(e.to_string()))?)
        }
        "catalogExport.document" => {
            let catalog: catalog_export::CatalogExportInput = serde_json::from_value(
                payload.get("catalog").cloned().unwrap_or(Value::Null),
            )
            .map_err(|e| BizError::native(format!("catalog payload: {}", e)))?;
            let posts: Vec<PostRecord> = serde_json::from_value(
                payload.get("posts").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("posts payload: {}", e)))?;
            Ok(Value::String(catalog_export::document(&catalog, &posts)))
        }
        "catalogExport.entryName" => {
            let used: Vec<String> = payload
                .get("used")
                .and_then(Value::as_array)
                .map(|a| a.iter().filter_map(|v| v.as_str().map(|s| s.to_string())).collect())
                .unwrap_or_default();
            Ok(Value::String(catalog_export::entry_name(
                payload_str(payload, "title"),
                payload_str(payload, "fileName"),
                &used,
            )))
        }
        "cmsSearch.stableId" => {
            let item: cms_strategy::MergeItem = serde_json::from_value(
                payload.get("item").cloned().unwrap_or(Value::Null),
            )
            .map_err(|e| BizError::native(format!("merge item payload: {}", e)))?;
            Ok(Value::String(cms_strategy::stable_id(&item)))
        }
        "cmsSearch.gridKey" => {
            let item: cms_strategy::MergeItem = serde_json::from_value(
                payload.get("item").cloned().unwrap_or(Value::Null),
            )
            .map_err(|e| BizError::native(format!("merge item payload: {}", e)))?;
            let index = payload.get("index").and_then(Value::as_i64).unwrap_or(0) as i32;
            Ok(Value::String(cms_strategy::grid_key(&item, index)))
        }
        "cmsSearch.append" => {
            let existing: Vec<cms_strategy::MergeItem> = serde_json::from_value(
                payload.get("existing").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("existing items payload: {}", e)))?;
            let incoming: Vec<cms_strategy::MergeItem> = serde_json::from_value(
                payload.get("incoming").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("incoming items payload: {}", e)))?;
            let indices: Vec<Value> = cms_strategy::append_indices(&existing, &incoming)
                .into_iter()
                .map(|i| Value::from(i as i64))
                .collect();
            Ok(Value::Array(indices))
        }
        "cmsSeasons.isVideoSeason" | "cmsSeasons.sameSeries" | "cmsSeasons.label" => {
            let item: crate::mac_cms::CmsItem = serde_json::from_value(
                payload.get("item").cloned().unwrap_or(Value::Null),
            )
            .map_err(|e| BizError::native(format!("season item payload: {}", e)))?;
            match op {
                "cmsSeasons.isVideoSeason" => Ok(Value::Bool(cms_strategy::is_video_season(&item))),
                "cmsSeasons.sameSeries" => Ok(Value::Bool(cms_strategy::same_series(
                    payload_str(payload, "seriesId"),
                    &item,
                ))),
                _ => Ok(Value::String(cms_strategy::season_label(&item))),
            }
        }
        "cmsSeasons.query" => Ok(Value::String(cms_strategy::season_query(payload_str(payload, "title")))),
        "cmsSeasons.selectedIndex" => {
            let ids: Vec<String> = payload
                .get("vodIds")
                .and_then(Value::as_array)
                .map(|a| a.iter().filter_map(|v| v.as_str().map(|s| s.to_string())).collect())
                .unwrap_or_default();
            Ok(Value::from(cms_strategy::season_selected_index(
                &ids,
                payload_str(payload, "vodId"),
            )))
        }
        "cmsSeasons.options" => {
            let detail: crate::mac_cms::CmsDetail = serde_json::from_value(
                payload.get("detail").cloned().unwrap_or(Value::Null),
            )
            .map_err(|e| BizError::native(format!("detail payload: {}", e)))?;
            let extra: Vec<crate::mac_cms::CmsItem> = serde_json::from_value(
                payload.get("extra").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("extra items payload: {}", e)))?;
            let out = cms_strategy::season_options(&cms_strategy::SeasonsOptionsInput { detail, extra });
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "cmsPlayCacheKey.normalizeUrl" => {
            let out = cms_strategy::normalize_url(payload_str(payload, "url"));
            let mut map = Map::new();
            map.insert("clear".into(), Value::Bool(out.clear));
            map.insert("base".into(), Value::String(out.base));
            map.insert("stripped".into(), Value::String(out.stripped));
            Ok(Value::Object(map))
        }
        "cmsPlayCacheKey.stripClear" => Ok(Value::String(cms_strategy::strip_clear(payload_str(
            payload, "url",
        )))),
        "cmsPlayCacheKey.stripVolatileQuery" => Ok(Value::String(cms_strategy::strip_volatile_query(
            payload_str(payload, "url"),
        ))),
        "cmsPlayCacheKey.shouldPersist" => {
            let bytes = cms_strategy::decode_bytes_base64(payload, "bytesBase64")?;
            Ok(Value::Bool(cms_strategy::should_persist_to_disk(
                payload_str(payload, "url"),
                payload_str(payload, "contentType"),
                &bytes,
            )))
        }
        "cmsDiskRange.entryId" => Ok(Value::String(cms_strategy::disk_entry_id(
            payload_str(payload, "stableKey"),
            payload.get("start").and_then(Value::as_i64).unwrap_or(0),
        ))),
        "cmsMediaHead.takePlan" => {
            let plan = cms_strategy::head_take_plan(
                payload.get("position").and_then(Value::as_i64).unwrap_or(0),
                payload.get("length").and_then(Value::as_i64).unwrap_or(0),
                payload_bool(payload, "hasHead"),
                payload.get("headSize").and_then(Value::as_u64).unwrap_or(0) as usize,
                payload.get("warmHeadBytes").and_then(Value::as_i64).unwrap_or(0),
                payload.get("rangeMaxSlice").and_then(Value::as_i64).unwrap_or(0) as i32,
            );
            let mut map = Map::new();
            map.insert("useHead".into(), Value::Bool(plan.use_head));
            map.insert("from".into(), Value::from(plan.from));
            map.insert("want".into(), Value::from(plan.want));
            map.insert("rangeLimit".into(), Value::from(plan.range_limit));
            Ok(Value::Object(map))
        }
        "cmsPlayPreheat.parseCacheKey" => {
            let parsed = cms_strategy::parse_cache_key(payload_str(payload, "key"));
            Ok(match parsed {
                Some(key) => {
                    let mut map = Map::new();
                    map.insert("catalogId".into(), Value::String(key.catalog_id));
                    map.insert("vodId".into(), Value::String(key.vod_id));
                    map.insert("lineIndex".into(), Value::from(key.line_index));
                    map.insert("episodeIndex".into(), Value::from(key.episode_index));
                    Value::Object(map)
                }
                None => Value::Null,
            })
        }
        "cmsPlayPreheat.planWarm" => {
            let extra = cms_strategy::parse_headers_payload(payload, "extraHeaders")?;
            let play = cms_strategy::parse_headers_payload(payload, "playHeaders")?;
            let decrypt_kind = payload.get("decryptKind").and_then(Value::as_str);
            let plan = cms_strategy::plan_warm(
                payload_str(payload, "url"),
                decrypt_kind,
                payload.get("decryptKeySize").and_then(Value::as_u64).unwrap_or(0) as usize,
                payload_str(payload, "apiOrigin"),
                payload_bool(payload, "attachSite"),
                &extra,
                &play,
            );
            let mut map = Map::new();
            map.insert(
                "headers".into(),
                Value::Array(
                    plan.headers
                        .into_iter()
                        .map(|header| {
                            let mut row = Map::new();
                            row.insert("name".into(), Value::String(header.name));
                            row.insert("value".into(), Value::String(header.value));
                            Value::Object(row)
                        })
                        .collect(),
                ),
            );
            map.insert("useBrowser".into(), Value::Bool(plan.use_browser));
            map.insert("mode".into(), Value::String(plan.mode.to_string()));
            Ok(Value::Object(map))
        }
        "cmsHls.extractTargets" => {
            let initial = payload.get("initialSegments").and_then(Value::as_i64).unwrap_or(6) as i32;
            let out = cms_hls::extract_targets(
                payload_str(payload, "playlistText"),
                payload_str(payload, "playlistUrl"),
                initial,
            );
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "cmsHls.guessType" => Ok(Value::String(cms_hls::guess_type(
            payload_str(payload, "url"),
            payload_bool(payload, "isPlaylist"),
        ))),
        "neighbor.startupBytes" => {
            let bit_rate = payload.get("bitRate").and_then(Value::as_i64).unwrap_or(0) as i32;
            Ok(Value::from(player_strategy::startup_bytes(
                bit_rate,
                payload_bool(payload, "ahead"),
            )))
        }
        "neighbor.hole" => Ok(Value::from(player_strategy::startup_hole(
            payload.get("cachedBytes").and_then(Value::as_i64).unwrap_or(0),
            payload.get("wanted").and_then(Value::as_i64).unwrap_or(0),
        ))),
        "neighbor.httpOnly" => {
            let targets: Vec<player_strategy::NeighborTarget> = serde_json::from_value(
                payload.get("neighbors").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("neighbors payload: {}", e)))?;
            let out = player_strategy::http_only(&targets);
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "neighbor.preloadPlan" => {
            let targets: Vec<player_strategy::NeighborTarget> = serde_json::from_value(
                payload.get("targets").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("targets payload: {}", e)))?;
            let headers = cms_strategy::parse_headers_payload(payload, "headers")?;
            let plan = player_strategy::preload_plan(
                &targets,
                &headers,
                payload_str(payload, "defaultAgent"),
            );
            let mut map = Map::new();
            map.insert(
                "ordered".into(),
                serde_json::to_value(&plan.ordered).map_err(|e| BizError::native(e.to_string()))?,
            );
            map.insert("agent".into(), Value::String(plan.agent));
            map.insert(
                "requestHeaders".into(),
                serde_json::to_value(&plan.request_headers)
                    .map_err(|e| BizError::native(e.to_string()))?,
            );
            Ok(Value::Object(map))
        }
        "cmsProxy.decide" => {
            let mut selected: Vec<(String, bool, String, i32)> = Vec::new();
            if let Some(items) = payload.get("selected").and_then(Value::as_array) {
                for item in items {
                    let kind = item.get("type").and_then(Value::as_str).unwrap_or("").to_string();
                    let has_address = item.get("hasAddress").and_then(Value::as_bool).unwrap_or(false);
                    let host = item.get("host").and_then(Value::as_str).unwrap_or("").to_string();
                    let port = item.get("port").and_then(Value::as_i64).unwrap_or(0) as i32;
                    selected.push((kind, has_address, host, port));
                }
            }
            let decision = orchestration::proxy_decide(
                payload_bool(payload, "https"),
                payload_str(payload, "socksHost"),
                payload.get("socksPort").and_then(Value::as_i64).unwrap_or(1080) as i32,
                payload_str(payload, "httpHost"),
                payload.get("httpPort").and_then(Value::as_i64).unwrap_or(80) as i32,
                payload_str(payload, "httpsHost"),
                payload.get("httpsPort").and_then(Value::as_i64).unwrap_or(443) as i32,
                &selected,
            );
            let mut map = Map::new();
            map.insert("kind".into(), Value::String(decision.kind.into()));
            map.insert("host".into(), Value::String(decision.host));
            map.insert("port".into(), Value::from(decision.port));
            Ok(Value::Object(map))
        }
        "cmsUrls.host" => Ok(Value::String(cms_urls::cms_host(payload_str(payload, "raw")))),
        "cmsUrls.origin" => Ok(Value::String(cms_urls::cms_origin(payload_str(payload, "api")))),
        "cmsUrls.resolveCover" => Ok(Value::String(cms_urls::cms_resolve_cover(
            payload_str(payload, "api"),
            payload_str(payload, "raw"),
        ))),
        "cmsUrls.blockedHost" => Ok(Value::Bool(cms_urls::blocked_host(payload_str(payload, "host")))),
        "cmsUrls.classifyApi" => {
            let mut map = Map::new();
            match cms_urls::classify_api(payload_str(payload, "raw")) {
                cms_urls::ApiClass::Https(canonical) => {
                    map.insert("kind".into(), Value::String("https".into()));
                    map.insert("canonical".into(), Value::String(canonical));
                }
                cms_urls::ApiClass::Http(canonical) => {
                    map.insert("kind".into(), Value::String("http".into()));
                    map.insert("canonical".into(), Value::String(canonical));
                }
                cms_urls::ApiClass::Rejected(reason) => {
                    map.insert("kind".into(), Value::String("rejected".into()));
                    map.insert("reason".into(), Value::String(reason));
                }
            }
            Ok(Value::Object(map))
        }
        "cmsUrls.normalizeListUrl" => Ok(Value::String(cms_urls::normalize_list_url(payload_str(
            payload, "raw",
        ))?)),
        "telegram.document" => orchestration::telegram_document_payload(payload),
        "telegram.coverMediaKey" => orchestration::telegram_cover_media_key_payload(payload),
        "telegram.refreshTarget" => Ok(Value::String(orchestration::telegram_refresh_target(
            payload_str(payload, "username"),
            payload.get("chatId").and_then(Value::as_i64).unwrap_or(0),
        ))),
        "telegram.summarize" => Ok(Value::String(orchestration::telegram_summarize(
            payload_str(payload, "title"),
            payload.get("kept").and_then(Value::as_i64).unwrap_or(0),
            payload.get("blocked").and_then(Value::as_i64).unwrap_or(0),
            payload_bool(payload, "complete"),
        ))),
        "telegramThumb.ordered" => {
            let visible: Vec<String> = serde_json::from_value(
                payload.get("visible").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("visible payload: {}", e)))?;
            let nearby: Vec<String> = serde_json::from_value(
                payload.get("nearby").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("nearby payload: {}", e)))?;
            Ok(serde_json::to_value(orchestration::telegram_ordered(&visible, &nearby))
                .map_err(|e| BizError::native(e.to_string()))?)
        }
        "telegramThumb.stillSlots" => Ok(Value::from(orchestration::telegram_still_slots(
            payload_bool(payload, "gridOpen"),
            payload_bool(payload, "playbackHungry"),
        ))),
        "telegramThumb.batches" => {
            let keys: Vec<String> = serde_json::from_value(
                payload.get("keys").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("keys payload: {}", e)))?;
            let limit = payload.get("limit").and_then(Value::as_i64).unwrap_or(100) as i32;
            let out = orchestration::telegram_batches(&keys, limit);
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "telegramThumb.victims" => {
            let entries: Vec<orchestration::ThumbCached> = serde_json::from_value(
                payload.get("entries").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("entries payload: {}", e)))?;
            let max_bytes = payload.get("maxBytes").and_then(Value::as_i64).unwrap_or(0);
            let pinned: std::collections::HashSet<String> = payload
                .get("pinned")
                .and_then(Value::as_array)
                .map(|items| items.iter().filter_map(|v| v.as_str().map(|s| s.to_string())).collect())
                .unwrap_or_default();
            let out = orchestration::telegram_victims(&entries, max_bytes, &pinned);
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "telegramThumb.simulate" => {
            let out = orchestration::telegram_simulate(
                payload.get("visible").and_then(Value::as_i64).unwrap_or(0) as i32,
                payload.get("nearby").and_then(Value::as_i64).unwrap_or(0) as i32,
                payload.get("readParallel").and_then(Value::as_i64).unwrap_or(0) as i32,
                payload.get("stillSlots").and_then(Value::as_i64).unwrap_or(0) as i32,
                payload.get("keysPerRead").and_then(Value::as_i64).unwrap_or(0) as i32,
                payload_bool(payload, "visibleFirst"),
                payload.get("readDelay").and_then(Value::as_i64).unwrap_or(0) as i32,
                payload.get("stillDelay").and_then(Value::as_i64).unwrap_or(0) as i32,
            );
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pikpak.document" => orchestration::pikpak_document_payload(payload),
        "pikpakQualities.fromDrafts" => {
            let drafts = orchestration::pikpak_drafts_payload(payload)?;
            let out = orchestration::pikpak_from_drafts(&drafts);
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pikpakQualities.select" | "pikpakQualities.shown" => {
            let options = orchestration::pikpak_qualities_payload(payload)?;
            let tier_kind = payload_str(payload, "tierKind");
            let tier_value = payload.get("tierValue").and_then(Value::as_i64).unwrap_or(0) as i32;
            let index = if op == "pikpakQualities.select" {
                orchestration::pikpak_select_index(&options, tier_kind, tier_value)
            } else {
                let started = payload.get("startedUrl").and_then(Value::as_str);
                orchestration::pikpak_shown_index(&options, tier_kind, tier_value, started)
            };
            Ok(match index {
                Some(value) => Value::from(value as i64),
                None => Value::Null,
            })
        }
        "pikpakQualities.asVariants" => {
            let options = orchestration::pikpak_qualities_payload(payload)?;
            let out = orchestration::pikpak_variants(
                payload_str(payload, "gcid"),
                payload_str(payload, "fileId"),
                &options,
            );
            Ok(serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))?)
        }
        "pikpakQualities.compact" => {
            let option: orchestration::PikPakQuality = serde_json::from_value(
                payload.get("option").cloned().unwrap_or(Value::Null),
            )
            .map_err(|e| BizError::native(format!("option payload: {}", e)))?;
            Ok(Value::String(orchestration::pikpak_compact(&option)))
        }
        "pikpakQualities.playingLabel" => {
            let option: orchestration::PikPakQuality = serde_json::from_value(
                payload.get("option").cloned().unwrap_or(Value::Null),
            )
            .map_err(|e| BizError::native(format!("option payload: {}", e)))?;
            Ok(Value::String(orchestration::pikpak_strip_original_resolution(
                &orchestration::pikpak_compact(&option),
            )))
        }
        "pikpakQualities.stripOriginalResolution" => Ok(Value::String(
            orchestration::pikpak_strip_original_resolution(payload_str(payload, "label")),
        )),
        "catalogRefresh.writeFor" => orchestration::refresh_write_payload(payload),
        "catalogRefresh.rowAfter" => orchestration::refresh_row_after_payload(payload),
        "catalogRefresh.note" => orchestration::refresh_note_payload(payload),
        "cmsRepository.isFresh" => Ok(Value::Bool(orchestration::cache_is_fresh(
            payload.get("now").and_then(Value::as_i64).unwrap_or(0),
            payload.get("fetchedAt").and_then(Value::as_i64).unwrap_or(0),
            payload.get("ttl").and_then(Value::as_i64).unwrap_or(0),
            payload_bool(payload, "hasValue"),
        ))),
        "cmsRepository.overflowIds" => {
            let ids: Vec<String> = serde_json::from_value(
                payload.get("ids").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("ids payload: {}", e)))?;
            let cap = payload.get("cap").and_then(Value::as_i64).unwrap_or(0) as i32;
            Ok(serde_json::to_value(orchestration::overflow_ids(&ids, cap))
                .map_err(|e| BizError::native(e.to_string()))?)
        }
        "cmsRepository.browsePlan" => {
            let type_id = payload.get("typeId").and_then(Value::as_str);
            let page = payload.get("page").and_then(Value::as_i64).unwrap_or(1) as i32;
            let plan = orchestration::cms_browse_plan(type_id, page);
            let mut map = Map::new();
            map.insert("kind".into(), Value::String(plan.kind.into()));
            map.insert("query".into(), Value::String(plan.query));
            map.insert("params".into(), Value::Array(plan.params));
            Ok(Value::Object(map))
        }
        "cmsRepository.searchPlan" => {
            let page = payload.get("page").and_then(Value::as_i64).unwrap_or(1) as i32;
            let plan = orchestration::cms_search_plan(payload_str(payload, "word"), page)?;
            let mut map = Map::new();
            map.insert("word".into(), Value::String(plan.word));
            map.insert("params".into(), Value::Array(plan.params));
            Ok(Value::Object(map))
        }
        "pluginRepo.acceptedPlaybackUrl" => {
            Ok(Value::String(orchestration::accepted_playback_url(payload_str(payload, "url"))?))
        }
        "pluginRepo.cacheQuery" => Ok(Value::String(orchestration::plugin_cache_query(
            payload_str(payload, "raw"),
            payload_str(payload, "sort"),
        ))),
        "pluginRepo.cacheVod" => Ok(Value::String(orchestration::plugin_cache_vod(
            payload_str(payload, "vodId"),
            payload_str(payload, "stream"),
        ))),
        "pluginRepo.jsonQuote" => Ok(Value::String(orchestration::plugin_json_quote(
            payload_str(payload, "text"),
        ))),
        "pluginRepo.splitLines" => Ok(serde_json::to_value(orchestration::plugin_split_lines(
            payload_str(payload, "raw"),
        ))
        .map_err(|e| BizError::native(e.to_string()))?),
        "libraryRepository.dedupe" => orchestration::library_dedupe_payload(payload),
        "libraryRepository.sideShelf" => Ok(Value::Bool(orchestration::library_side_shelf(
            payload_str(payload, "platform"),
        ))),
        "libraryRepository.preferredCatalogId" => {
            let catalogs: Vec<orchestration::CatalogChoice> = serde_json::from_value(
                payload.get("catalogs").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("catalogs payload: {}", e)))?;
            Ok(Value::String(orchestration::library_preferred_catalog_id(&catalogs)))
        }
        "cmsCacheFirst.retriable" => Ok(Value::Bool(orchestration::cms_cache_retriable(
            payload_bool(payload, "cancellation"),
            payload_bool(payload, "timeout"),
            payload_bool(payload, "network"),
            payload_bool(payload, "cmsError"),
            payload_bool(payload, "recoverable"),
        ))),
        "catalogExport.zip" => {
            let listed: Vec<catalog_export::ListedCatalogInput> = serde_json::from_value(
                payload.get("listed").cloned().unwrap_or(Value::Array(Vec::new())),
            )
            .map_err(|e| BizError::native(format!("listed payload: {}", e)))?;
            Ok(Value::String(catalog_export::zip_payload(&listed)?))
        }
        "xHandles.normalize" => {
            Ok(Value::String(x_handles::normalize(payload_str(payload, "raw"))?))
        }
        "xHandles.userId" => Ok(Value::String(x_handles::user_id(payload_str(payload, "raw"))?)),
        "xSafety.disallowed" => {
            let parts: Vec<String> = payload
                .get("parts")
                .and_then(Value::as_array)
                .map(|a| a.iter().filter_map(|v| v.as_str().map(|s| s.to_string())).collect())
                .unwrap_or_default();
            let refs: Vec<&str> = parts.iter().map(|s| s.as_str()).collect();
            Ok(Value::Bool(x_safety::disallowed(&refs)))
        }
        "xCatalogWriter.build" => {
            let draft = x_catalog_writer::build_from_payload(payload)?;
            Ok(serde_json::to_value(draft).map_err(|e| BizError::native(e.to_string()))?)
        }
        _ => Err(BizError::native(format!("unknown host business op: {}", op))),
    }
}

const MAX_COVER_BYTES: usize = 16 * 1024 * 1024;

fn return_string(env: &mut JNIEnv, text: String) -> jstring {
    env.new_string(text)
        .map(|value| value.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_holyvideo_app_business_HostBusinessNative_nativeCall<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    op: JString<'local>,
    payload: JString<'local>,
) -> jstring {
    let outcome = catch_unwind(AssertUnwindSafe(|| {
        let op: String = match env.get_string(&op) {
            Ok(value) => value.into(),
            Err(_) => return None,
        };
        let payload_text: String = match env.get_string(&payload) {
            Ok(value) => value.into(),
            Err(_) => return None,
        };
        let payload_value: Value = match serde_json::from_str(&payload_text) {
            Ok(value) => value,
            Err(error) => {
                let err = BizError::native(format!("payload json: {}", error));
                return Some(envelope_err(&err));
            }
        };
        match dispatch(&op, &payload_value) {
            Ok(data) => Some(envelope_ok(data)),
            Err(error) => Some(envelope_err(&error)),
        }
    }));
    match outcome {
        Ok(Some(text)) => return_string(&mut env, text),
        Ok(None) => std::ptr::null_mut(),
        Err(_) => {
            let err = BizError::native("host business panic");
            return_string(&mut env, envelope_err(&err))
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_holyvideo_app_business_HostBusinessNative_nativeExportCatalogZip<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    payload: JString<'local>,
) -> jbyteArray {
    let outcome = catch_unwind(AssertUnwindSafe(|| {
        let payload_text: String = match env.get_string(&payload) {
            Ok(value) => value.into(),
            Err(_) => return Ok(None),
        };
        let payload_value: Value = serde_json::from_str(&payload_text)
            .map_err(|e| BizError::native(format!("payload json: {}", e)))?;
        let listed: Vec<catalog_export::ListedCatalogInput> = serde_json::from_value(
            payload_value.get("listed").cloned().unwrap_or(Value::Array(Vec::new())),
        )
        .map_err(|e| BizError::native(format!("listed payload: {}", e)))?;
        let bytes = catalog_export::zip_bytes(&listed)?;
        Ok::<Option<Vec<u8>>, BizError>(Some(bytes))
    }));
    match outcome {
        Ok(Ok(Some(bytes))) => match env.byte_array_from_slice(&bytes) {
            Ok(array) => array.into_raw(),
            Err(_) => std::ptr::null_mut(),
        },
        Ok(Ok(None)) => std::ptr::null_mut(),
        Ok(Err(error)) if error.kind == ErrorKind::IllegalArgument => {
            let _ = env.throw_new("java/lang/IllegalArgumentException", error.message);
            std::ptr::null_mut()
        }
        Ok(Err(_)) => std::ptr::null_mut(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_holyvideo_app_business_HostBusinessNative_nativeDecryptCover<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    encrypted: JByteArray<'local>,
    algorithm: JString<'local>,
    key: JString<'local>,
    iv: JString<'local>,
) -> jbyteArray {
    let outcome = catch_unwind(AssertUnwindSafe(|| {
        let len = match env.get_array_length(&encrypted) {
            Ok(n) if n >= 0 => n as usize,
            _ => return Ok(None),
        };
        if len > MAX_COVER_BYTES {
            return Err(BizError::illegal_argument("封面数据过大。"));
        }
        let bytes = match env.convert_byte_array(&encrypted) {
            Ok(bytes) => bytes,
            Err(_) => return Ok(None),
        };
        let algorithm: String = match env.get_string(&algorithm) {
            Ok(value) => value.into(),
            Err(_) => return Ok(None),
        };
        let key: String = match env.get_string(&key) {
            Ok(value) => value.into(),
            Err(_) => return Ok(None),
        };
        let iv: String = match env.get_string(&iv) {
            Ok(value) => value.into(),
            Err(_) => return Ok(None),
        };
        let plain = cover_cipher::decrypt(&bytes, &algorithm, &key, &iv)?;
        Ok::<Option<Vec<u8>>, BizError>(Some(plain))
    }));
    match outcome {
        Ok(Ok(Some(plain))) => match env.byte_array_from_slice(&plain) {
            Ok(array) => array.into_raw(),
            Err(_) => std::ptr::null_mut(),
        },
        Ok(Ok(None)) => std::ptr::null_mut(),
        Ok(Err(error)) => {
            let _ = env.throw_new("java/lang/IllegalArgumentException", error.message);
            std::ptr::null_mut()
        }
        Err(_) => std::ptr::null_mut(),
    }
}

// Expose types for unit tests in other modules without warnings.
#[allow(dead_code)]
fn _keep_types(_: Option<ClipBuild>, _: Option<ParsedFile>, _: Option<SourceDocument>) {}
