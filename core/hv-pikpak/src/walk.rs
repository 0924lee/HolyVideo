use std::collections::{HashSet, VecDeque};

use crate::catalog::PikPakNode;
use crate::errors::PikPakError;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PikPakWalkStop {
    Folders,
    Depth,
    Time,
    Pages,
    Cancelled,
    Error,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct PikPakWalkLimits {
    pub max_folders: usize,
    pub max_depth: usize,
    pub max_millis: i64,
}

impl Default for PikPakWalkLimits {
    fn default() -> Self {
        Self {
            max_folders: 2_000,
            max_depth: 16,
            max_millis: 180_000,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PikPakWalkResult {
    pub videos: Vec<PikPakNode>,
    pub folders_listed: usize,
    pub stop: Option<PikPakWalkStop>,
    pub skipped_without_hash: usize,
}

pub struct PikPakWalk;

impl PikPakWalk {
    const EXTENSIONS: [&'static str; 13] = [
        "mp4", "mkv", "webm", "mov", "m4v", "avi", "ts", "m2ts", "flv", "wmv", "mpeg", "mpg",
        "3gp",
    ];

    pub fn is_video(node: &PikPakNode) -> bool {
        if node.folder {
            return false;
        }
        let mime = node.mime.to_lowercase();
        if mime.starts_with("video/") {
            return true;
        }
        if mime.contains("matroska") || mime.contains("mp4") || mime.contains("mpeg") {
            return true;
        }
        if Self::EXTENSIONS.contains(&Self::extension_of(node).as_str()) {
            return true;
        }
        if node.duration_sec > 0 {
            return true;
        }
        if node.width > 0 && node.height > 0 {
            return true;
        }
        node.variants
            .iter()
            .any(|variant| variant.original || variant.media_id.as_deref().map(|id| !id.is_empty()).unwrap_or(false))
    }

    pub fn extension_of(node: &PikPakNode) -> String {
        let direct = node
            .extension
            .to_lowercase()
            .trim_start_matches('.')
            .to_string();
        if !direct.is_empty() && direct.len() <= 5 && !direct.contains('.') {
            return direct;
        }
        match node.name.rsplit_once('.') {
            Some((_, ext)) if !ext.is_empty() && ext.len() <= 5 && ext != node.name => {
                ext.to_lowercase()
            }
            _ => String::new(),
        }
    }

    pub fn collect(
        root_id: &str,
        list: &mut dyn FnMut(&str) -> Result<Vec<PikPakNode>, PikPakError>,
        limits: PikPakWalkLimits,
        now: &dyn Fn() -> i64,
        should_continue: &dyn Fn() -> bool,
    ) -> PikPakWalkResult {
        let started = now();
        let mut videos = Vec::new();
        let mut skipped = 0usize;
        let mut listed = 0usize;
        let mut seen = HashSet::new();
        let mut queue: VecDeque<(String, usize)> = VecDeque::new();
        queue.push_back((root_id.to_string(), 0));
        while let Some((parent, depth)) = queue.pop_front() {
            if !should_continue() {
                return PikPakWalkResult {
                    videos,
                    folders_listed: listed,
                    stop: Some(PikPakWalkStop::Cancelled),
                    skipped_without_hash: skipped,
                };
            }
            if limits.max_millis >= 0 && now() - started > limits.max_millis {
                return PikPakWalkResult {
                    videos,
                    folders_listed: listed,
                    stop: Some(PikPakWalkStop::Time),
                    skipped_without_hash: skipped,
                };
            }
            if listed >= limits.max_folders {
                return PikPakWalkResult {
                    videos,
                    folders_listed: listed,
                    stop: Some(PikPakWalkStop::Folders),
                    skipped_without_hash: skipped,
                };
            }
            if !seen.insert(parent.clone()) {
                continue;
            }
            if depth > limits.max_depth {
                return PikPakWalkResult {
                    videos,
                    folders_listed: listed,
                    stop: Some(PikPakWalkStop::Depth),
                    skipped_without_hash: skipped,
                };
            }
            let children = match list(&parent) {
                Ok(children) => children,
                Err(_) => {
                    return PikPakWalkResult {
                        videos,
                        folders_listed: listed,
                        stop: Some(PikPakWalkStop::Error),
                        skipped_without_hash: skipped,
                    }
                }
            };
            listed += 1;
            for child in children {
                if child.folder {
                    if depth + 1 > limits.max_depth {
                        return PikPakWalkResult {
                            videos,
                            folders_listed: listed,
                            stop: Some(PikPakWalkStop::Depth),
                            skipped_without_hash: skipped,
                        };
                    }
                    if !child.id.is_empty() {
                        queue.push_back((child.id, depth + 1));
                    }
                } else if Self::is_video(&child) {
                    if child.hash.is_empty() || child.id.is_empty() {
                        skipped += 1;
                    } else {
                        videos.push(child);
                    }
                }
            }
        }
        PikPakWalkResult {
            videos,
            folders_listed: listed,
            stop: None,
            skipped_without_hash: skipped,
        }
    }

    pub fn message(title: &str, result: &PikPakWalkResult) -> String {
        let name = if title.trim().is_empty() {
            "这个文件夹"
        } else {
            title
        };
        if result.stop == Some(PikPakWalkStop::Cancelled) {
            return format!("「{}」已取消，这次没有写入目录。", name);
        }
        let seen = format!(
            "看到 {} 个视频，列出 {} 个文件夹。",
            result.videos.len(),
            result.folders_listed
        );
        let skipped = if result.skipped_without_hash > 0 {
            format!(
                "另有 {} 个视频没有内容编号，没有收入。",
                result.skipped_without_hash
            )
        } else {
            String::new()
        };
        if result.stop.is_none() {
            let body = if result.videos.is_empty() {
                format!("「{}」这个文件夹和子文件夹已经列完。没有视频。", name)
            } else {
                format!(
                    "「{}」这个文件夹和子文件夹已经列完。收入 {} 个视频。",
                    name,
                    result.videos.len()
                )
            };
            return [body, skipped]
                .into_iter()
                .filter(|line| !line.is_empty())
                .collect::<Vec<_>>()
                .join("\n");
        }
        let why = match result.stop.unwrap() {
            PikPakWalkStop::Folders => "文件夹数量到了上限，没有列完。",
            PikPakWalkStop::Depth => "子文件夹层数到了上限，没有列完。",
            PikPakWalkStop::Time => "列出时间到了，没有列完。",
            PikPakWalkStop::Pages => "有一个文件夹的页数到了上限，没有列完。",
            PikPakWalkStop::Error => "有一个文件夹没有读到，没有列完。",
            PikPakWalkStop::Cancelled => "已取消。",
        };
        [
            format!("「{}」{}", name, why),
            seen,
            "这次没有写入目录，原来的目录还在。".to_string(),
            skipped,
        ]
        .into_iter()
        .filter(|line| !line.is_empty())
        .collect::<Vec<_>>()
        .join("\n")
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PikPakPageBatch {
    pub nodes: Vec<PikPakNode>,
    pub next_token: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PikPakPageGather {
    pub nodes: Vec<PikPakNode>,
    pub pages: usize,
    pub folders: usize,
    pub videos: usize,
    pub other: usize,
    pub stop: Option<PikPakWalkStop>,
}

pub struct PikPakPages;

impl PikPakPages {
    pub fn gather(
        load: &mut dyn FnMut(&str) -> Result<PikPakPageBatch, PikPakError>,
        should_continue: &dyn Fn() -> bool,
        max_pages: usize,
        on_page: &mut dyn FnMut(&PikPakPageBatch),
    ) -> PikPakPageGather {
        let mut nodes = Vec::new();
        let mut seen = HashSet::new();
        let mut token = String::new();
        let mut pages = 0usize;
        loop {
            if !should_continue() {
                return pack(nodes, pages, Some(PikPakWalkStop::Cancelled));
            }
            if !seen.insert(token.clone()) {
                return pack(nodes, pages, Some(PikPakWalkStop::Error));
            }
            let batch = match load(&token) {
                Ok(batch) => batch,
                Err(_) => return pack(nodes, pages, Some(PikPakWalkStop::Error)),
            };
            pages += 1;
            nodes.extend(batch.nodes.iter().cloned());
            on_page(&batch);
            let next = batch.next_token.clone();
            if next.is_empty() {
                return pack(nodes, pages, None);
            }
            if seen.contains(&next) {
                return pack(nodes, pages, Some(PikPakWalkStop::Error));
            }
            if pages >= max_pages {
                return pack(nodes, pages, Some(PikPakWalkStop::Pages));
            }
            token = next;
        }
    }
}

fn pack(nodes: Vec<PikPakNode>, pages: usize, stop: Option<PikPakWalkStop>) -> PikPakPageGather {
    let mut folders = 0usize;
    let mut videos = 0usize;
    let mut other = 0usize;
    for node in &nodes {
        if node.folder {
            folders += 1;
        } else if PikPakWalk::is_video(node) {
            videos += 1;
        } else {
            other += 1;
        }
    }
    PikPakPageGather {
        nodes,
        pages,
        folders,
        videos,
        other,
        stop,
    }
}

/// 运行中的导入已读进度。
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PikPakProgress {
    pub pages: usize,
    pub folders: usize,
    pub videos: usize,
}

impl PikPakProgress {
    pub fn page(&mut self, batch: &PikPakPageBatch) {
        self.pages += 1;
        self.videos += batch
            .nodes
            .iter()
            .filter(|node| PikPakWalk::is_video(node))
            .count();
    }

    pub fn folder_done(&mut self) {
        self.folders += 1;
    }

    pub fn line(&self) -> String {
        if self.pages == 0 {
            return "正在列出".to_string();
        }
        format!(
            "正在列出：已读 {} 页、{} 个文件夹，看到 {} 个视频",
            self.pages, self.folders, self.videos
        )
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PikPakFolder {
    pub id: String,
    pub name: String,
}

impl PikPakFolder {
    pub fn new(id: impl Into<String>, name: impl Into<String>) -> Self {
        Self {
            id: id.into(),
            name: name.into(),
        }
    }
}

/// 文件夹选择器分页：每页先显示，最后按名称排序；重复 page token 视为错误。
pub struct PikPakFolderPages;

impl PikPakFolderPages {
    pub const PAGE_SIZE: usize = 200;
    pub const MAX_PAGES: usize = 200;

    pub fn collect(
        load: &mut dyn FnMut(&str) -> Result<(Vec<PikPakFolder>, String), PikPakError>,
        on_page: &mut dyn FnMut(&[PikPakFolder], bool),
        max_pages: usize,
    ) -> Result<Vec<PikPakFolder>, PikPakError> {
        let mut shown: Vec<PikPakFolder> = Vec::new();
        let mut ids = HashSet::new();
        let mut tokens = HashSet::new();
        let mut token = String::new();
        let mut pages = 0usize;
        loop {
            if !tokens.insert(token.clone()) {
                return Err(PikPakError::new("文件夹列表重复翻页，没有列完。"));
            }
            let (folders, next) = load(&token)?;
            pages += 1;
            for folder in folders {
                if ids.insert(folder.id.clone()) {
                    shown.push(folder);
                }
            }
            let more = !next.is_empty() && pages < max_pages;
            on_page(&shown, more);
            if !more {
                break;
            }
            token = next;
        }
        Ok(Self::sorted(shown))
    }

    pub fn sorted(mut folders: Vec<PikPakFolder>) -> Vec<PikPakFolder> {
        folders.sort_by(|a, b| a.name.to_lowercase().cmp(&b.name.to_lowercase()));
        folders
    }
}
