use crate::catalog_models::{directly_playable, ClipBuild, FeedClip, PostRecord, VideoAsset};
use crate::error::{BizError, BizResult};
use crate::source_variants::normalize as normalize_variants;
use crate::time::{duration_label_to_millis, format_clock, parse_epoch_millis};
use serde_json::Value;

fn blank_to(value: &str, fallback: &str) -> String {
    if value.trim().is_empty() {
        fallback.to_string()
    } else {
        value.to_string()
    }
}

fn clip(post: &PostRecord, asset: Option<&VideoAsset>, index: i32) -> FeedClip {
    let media_key = match asset {
        None => String::new(),
        Some(a) => {
            if !a.media_key.trim().is_empty() {
                a.media_key.clone()
            } else {
                format!("v{}", index)
            }
        }
    };
    let key_part = if asset.is_none() { "link".to_string() } else { media_key.clone() };
    let account = blank_to(&post.account, asset.map(|a| a.account.as_str()).unwrap_or(""));
    let caption = blank_to(&post.caption, asset.map(|a| a.caption.as_str()).unwrap_or(""));
    let created = blank_to(
        &post.created_at_shanghai,
        asset.map(|a| a.created_at_shanghai.as_str()).unwrap_or(""),
    );
    let post_url = blank_to(&post.post_url, asset.map(|a| a.post_url.as_str()).unwrap_or(""));
    let duration_label = match asset {
        Some(a) if !a.duration_label.trim().is_empty() => a.duration_label.clone(),
        _ => post.duration_label.clone(),
    };
    let duration_ms = match asset {
        Some(a) if a.duration_ms > 0 => a.duration_ms,
        _ => duration_label_to_millis(&duration_label),
    };
    let variants = match asset {
        Some(a) => normalize_variants(
            a.variants.clone(),
            &a.mp4_url,
            a.width,
            a.height,
            a.bit_rate,
        ),
        None => Vec::new(),
    };
    let out_duration_label = if !duration_label.trim().is_empty() {
        duration_label.clone()
    } else if duration_ms > 0 {
        format_clock(duration_ms)
    } else {
        String::new()
    };
    FeedClip {
        item_key: format!("{}#{}", post.post_id, key_part),
        post_id: post.post_id.clone(),
        media_key,
        account,
        post_url,
        caption,
        created_at_epoch_ms: parse_epoch_millis(&created),
        created_at_shanghai: created,
        possibly_sensitive: post.possibly_sensitive || asset.map(|a| a.possibly_sensitive).unwrap_or(false),
        media_type: asset.map(|a| a.media_type.clone()).unwrap_or_default(),
        duration_ms,
        duration_label: out_duration_label,
        width: asset.map(|a| a.width).unwrap_or(0),
        height: asset.map(|a| a.height).unwrap_or(0),
        preview_image_url: asset.map(|a| a.preview_image_url.clone()).unwrap_or_default(),
        mp4_url: asset.map(|a| a.mp4_url.clone()).unwrap_or_default(),
        bit_rate: asset.map(|a| a.bit_rate).unwrap_or(0),
        variants,
        sort_index: 0,
    }
}

pub fn newest_first(clips: &[FeedClip]) -> Vec<FeedClip> {
    let mut indexed: Vec<(usize, FeedClip)> = clips.iter().cloned().enumerate().collect();
    indexed.sort_by(|(ia, a), (ib, b)| {
        b.created_at_epoch_ms
            .cmp(&a.created_at_epoch_ms)
            .then_with(|| ia.cmp(ib))
    });
    indexed
        .into_iter()
        .enumerate()
        .map(|(sort_index, (_, mut clip))| {
            clip.sort_index = sort_index as i32;
            clip
        })
        .collect()
}

pub fn build(posts: &[PostRecord], playables: &[(String, Vec<VideoAsset>)]) -> ClipBuild {
    let playable_map: std::collections::HashMap<&str, &[VideoAsset]> = playables
        .iter()
        .map(|(k, v)| (k.as_str(), v.as_slice()))
        .collect();
    let mut expanded: Vec<FeedClip> = Vec::new();
    for post in posts {
        if post.post_id.trim().is_empty() {
            continue;
        }
        let direct: Vec<&VideoAsset> = post
            .videos
            .iter()
            .filter(|v| !v.mp4_url.trim().is_empty())
            .collect();
        let indexed = playable_map
            .get(post.post_id.as_str())
            .copied()
            .unwrap_or(&[]);
        let assets: Vec<VideoAsset> = if !direct.is_empty() {
            post.videos.clone()
        } else if !indexed.is_empty() {
            indexed.to_vec()
        } else {
            post.videos.clone()
        };
        if assets.is_empty() {
            expanded.push(clip(post, None, 0));
        } else {
            for (index, asset) in assets.iter().enumerate() {
                expanded.push(clip(post, Some(asset), index as i32));
            }
        }
    }
    let mut deduped: Vec<FeedClip> = Vec::new();
    let mut index_by_key: std::collections::HashMap<String, usize> = std::collections::HashMap::new();
    let mut skipped = 0i32;
    for item in expanded {
        if let Some(&idx) = index_by_key.get(&item.item_key) {
            if !deduped[idx].playable() && item.playable() {
                deduped[idx] = item;
            } else {
                skipped += 1;
            }
        } else {
            let key = item.item_key.clone();
            index_by_key.insert(key, deduped.len());
            deduped.push(item);
        }
    }
    ClipBuild {
        clips: newest_first(&deduped),
        duplicates_skipped: skipped,
    }
}

pub fn index_of(posts: &[PostRecord]) -> Vec<(String, Vec<VideoAsset>)> {
    let mut map: Vec<(String, Vec<VideoAsset>)> = Vec::new();
    let mut index_by_post: std::collections::HashMap<String, usize> = std::collections::HashMap::new();
    for post in posts {
        let assets: Vec<VideoAsset> = post
            .videos
            .iter()
            .filter(|v| !v.mp4_url.trim().is_empty())
            .cloned()
            .collect();
        if post.post_id.trim().is_empty() || assets.is_empty() {
            continue;
        }
        let idx = *index_by_post.entry(post.post_id.clone()).or_insert_with(|| {
            let pos = map.len();
            map.push((post.post_id.clone(), Vec::new()));
            pos
        });
        let bucket = &mut map[idx].1;
        for asset in assets {
            let stamped = VideoAsset {
                account: blank_to(&asset.account, &post.account),
                post_url: blank_to(&asset.post_url, &post.post_url),
                caption: blank_to(&asset.caption, &post.caption),
                created_at_shanghai: blank_to(&asset.created_at_shanghai, &post.created_at_shanghai),
                possibly_sensitive: asset.possibly_sensitive || post.possibly_sensitive,
                ..asset
            };
            if let Some(existing) = bucket
                .iter()
                .position(|a| !a.media_key.trim().is_empty() && a.media_key == stamped.media_key)
            {
                bucket[existing] = stamped;
            } else {
                bucket.push(stamped);
            }
        }
    }
    map
}

pub fn build_from_payload(payload: &Value) -> BizResult<ClipBuild> {
    let posts: Vec<PostRecord> = serde_json::from_value(
        payload.get("posts").cloned().unwrap_or(Value::Array(Vec::new())),
    )
    .map_err(|e| BizError::native(format!("posts payload: {}", e)))?;
    let mut playables: Vec<(String, Vec<VideoAsset>)> = Vec::new();
    if let Some(entries) = payload.get("playables").and_then(Value::as_array) {
        for entry in entries {
            let Some(obj) = entry.as_object() else { continue };
            let key = obj.get("postId").and_then(Value::as_str).unwrap_or("").to_string();
            let assets: Vec<VideoAsset> =
                serde_json::from_value(obj.get("assets").cloned().unwrap_or(Value::Array(Vec::new())))
                    .map_err(|e| BizError::native(format!("assets payload: {}", e)))?;
            playables.push((key, assets));
        }
    }
    Ok(build(&posts, &playables))
}

pub fn index_from_payload(payload: &Value) -> BizResult<Vec<(String, Vec<VideoAsset>)>> {
    let posts: Vec<PostRecord> = serde_json::from_value(
        payload.get("posts").cloned().unwrap_or(Value::Array(Vec::new())),
    )
    .map_err(|e| BizError::native(format!("posts payload: {}", e)))?;
    Ok(index_of(&posts))
}

#[allow(dead_code)]
fn _keep_playable(media: &str, url: &str) -> bool {
    directly_playable(media, url)
}
