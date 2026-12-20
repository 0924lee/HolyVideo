use rusqlite::Connection;

use hv_model::AppError;

/// 当前跨端数据库版本（对应 Android Room version 10，并在 9→10 同时创建 settings 表）。
pub const SCHEMA_VERSION: i64 = 10;

/// v1 初始 schema，对应 Room 1 版本（后续迁移逐项对齐 `HolyVideoDatabase`）。
pub const V1_BASE_SQL: &str = r#"
CREATE TABLE IF NOT EXISTS catalogs (
  id TEXT NOT NULL PRIMARY KEY,
  name TEXT NOT NULL,
  sourceKind TEXT NOT NULL,
  fileName TEXT NOT NULL,
  storedPath TEXT NOT NULL,
  importedAt INTEGER NOT NULL,
  clipCount INTEGER NOT NULL,
  playableCount INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS clips (
  catalogId TEXT NOT NULL,
  itemKey TEXT NOT NULL,
  postId TEXT NOT NULL,
  mediaKey TEXT NOT NULL,
  account TEXT NOT NULL,
  postUrl TEXT NOT NULL,
  caption TEXT NOT NULL,
  createdAtShanghai TEXT NOT NULL,
  createdAtEpochMs INTEGER NOT NULL,
  possiblySensitive INTEGER NOT NULL,
  mediaType TEXT NOT NULL,
  durationMs INTEGER NOT NULL,
  durationLabel TEXT NOT NULL,
  width INTEGER NOT NULL,
  height INTEGER NOT NULL,
  previewImageUrl TEXT NOT NULL,
  mp4Url TEXT NOT NULL,
  bitRate INTEGER NOT NULL,
  sortIndex INTEGER NOT NULL,
  PRIMARY KEY(catalogId, itemKey)
);
CREATE INDEX IF NOT EXISTS index_clips_catalogId ON clips(catalogId);
CREATE INDEX IF NOT EXISTS index_clips_postId ON clips(postId);
CREATE INDEX IF NOT EXISTS index_clips_account ON clips(account);
CREATE TABLE IF NOT EXISTS playables (
  postId TEXT NOT NULL,
  mediaKey TEXT NOT NULL,
  account TEXT NOT NULL,
  postUrl TEXT NOT NULL,
  caption TEXT NOT NULL,
  createdAtShanghai TEXT NOT NULL,
  possiblySensitive INTEGER NOT NULL,
  mediaType TEXT NOT NULL,
  durationMs INTEGER NOT NULL,
  durationLabel TEXT NOT NULL,
  width INTEGER NOT NULL,
  height INTEGER NOT NULL,
  previewImageUrl TEXT NOT NULL,
  mp4Url TEXT NOT NULL,
  bitRate INTEGER NOT NULL,
  updatedAt INTEGER NOT NULL,
  PRIMARY KEY(postId, mediaKey)
);
"#;

/// 迁移脚本数组：index 0 对应 1→2，依次到 9→10。
pub const MIGRATIONS: &[&str] = &[
    // 1 -> 2
    r#"
ALTER TABLE clips ADD COLUMN variantsJson TEXT NOT NULL DEFAULT '';
ALTER TABLE playables ADD COLUMN variantsJson TEXT NOT NULL DEFAULT '';
"#,
    // 2 -> 3
    r#"
ALTER TABLE catalogs ADD COLUMN customName TEXT NOT NULL DEFAULT '';
"#,
    // 3 -> 4
    r#"
ALTER TABLE catalogs ADD COLUMN sourcePlatform TEXT NOT NULL DEFAULT '';
ALTER TABLE catalogs ADD COLUMN sourceAccounts TEXT NOT NULL DEFAULT '';
ALTER TABLE catalogs ADD COLUMN refreshedAt INTEGER NOT NULL DEFAULT 0;
"#,
    // 4 -> 5
    r#"
ALTER TABLE catalogs ADD COLUMN coverUrl TEXT NOT NULL DEFAULT '';
UPDATE catalogs SET coverUrl = COALESCE((
    SELECT CASE
        WHEN lower(substr(trim(previewImageUrl), 1, 8)) = 'https://'
          OR lower(substr(trim(previewImageUrl), 1, 7)) = 'http://'
        THEN trim(previewImageUrl)
        ELSE ''
    END
    FROM clips
    WHERE catalogId = catalogs.id AND sortIndex = 0
    LIMIT 1
), '');
"#,
    // 5 -> 6 (Telegram cover fallback)
    r#"
UPDATE catalogs
SET coverUrl = (
    SELECT 'tg:' || trim(mediaKey)
    FROM clips
    WHERE clips.catalogId = catalogs.id
      AND clips.sortIndex = 0
      AND lower(clips.mediaType) = 'telegram'
      AND trim(clips.mediaKey) != ''
    LIMIT 1
)
WHERE trim(coverUrl) = ''
  AND EXISTS (
    SELECT 1 FROM clips
    WHERE clips.catalogId = catalogs.id
      AND clips.sortIndex = 0
      AND lower(clips.mediaType) = 'telegram'
      AND trim(clips.mediaKey) != ''
  );
"#,
    // 6 -> 7
    r#"
CREATE TABLE IF NOT EXISTS cms_sources (
  catalogId TEXT NOT NULL,
  apiUrl TEXT NOT NULL,
  host TEXT NOT NULL,
  probeStatus TEXT NOT NULL,
  probedAt INTEGER NOT NULL,
  batchId TEXT NOT NULL,
  PRIMARY KEY(catalogId)
);
CREATE TABLE IF NOT EXISTS cms_categories (
  catalogId TEXT NOT NULL,
  typeId TEXT NOT NULL,
  typeName TEXT NOT NULL,
  sortIndex INTEGER NOT NULL,
  fetchedAt INTEGER NOT NULL,
  PRIMARY KEY(catalogId, typeId)
);
CREATE TABLE IF NOT EXISTS cms_listing_cache (
  catalogId TEXT NOT NULL,
  kind TEXT NOT NULL,
  query TEXT NOT NULL,
  page INTEGER NOT NULL,
  payload TEXT NOT NULL,
  fetchedAt INTEGER NOT NULL,
  PRIMARY KEY(catalogId, kind, query, page)
);
CREATE TABLE IF NOT EXISTS cms_detail_cache (
  catalogId TEXT NOT NULL,
  vodId TEXT NOT NULL,
  payload TEXT NOT NULL,
  fetchedAt INTEGER NOT NULL,
  PRIMARY KEY(catalogId, vodId)
);
"#,
    // 7 -> 8
    r#"
CREATE TABLE IF NOT EXISTS plugin_sources (
  catalogId TEXT NOT NULL,
  manifestId TEXT NOT NULL,
  version TEXT NOT NULL,
  apiVersion TEXT NOT NULL,
  capabilities TEXT NOT NULL,
  origins TEXT NOT NULL,
  mediaOrigins TEXT NOT NULL,
  publishOrigins TEXT NOT NULL,
  updateUrls TEXT NOT NULL,
  installedAt INTEGER NOT NULL,
  sourceUrl TEXT NOT NULL,
  previousVersion TEXT NOT NULL,
  activeOrigin TEXT NOT NULL,
  coverAlgorithm TEXT NOT NULL,
  coverKey TEXT NOT NULL,
  coverIv TEXT NOT NULL,
  PRIMARY KEY(catalogId)
);
CREATE TABLE IF NOT EXISTS plugin_storage (
  pluginId TEXT NOT NULL,
  "key" TEXT NOT NULL,
  value TEXT NOT NULL,
  PRIMARY KEY(pluginId, "key")
);
CREATE TABLE IF NOT EXISTS plugin_listing_cache (
  catalogId TEXT NOT NULL,
  kind TEXT NOT NULL,
  query TEXT NOT NULL,
  page INTEGER NOT NULL,
  payload TEXT NOT NULL,
  fetchedAt INTEGER NOT NULL,
  PRIMARY KEY(catalogId, kind, query, page)
);
CREATE TABLE IF NOT EXISTS plugin_detail_cache (
  catalogId TEXT NOT NULL,
  vodId TEXT NOT NULL,
  payload TEXT NOT NULL,
  fetchedAt INTEGER NOT NULL,
  PRIMARY KEY(catalogId, vodId)
);
"#,
    // 8 -> 9
    r#"
ALTER TABLE catalogs ADD COLUMN listOrder INTEGER NOT NULL DEFAULT 0;
UPDATE catalogs
SET listOrder = (
    SELECT COUNT(*)
    FROM catalogs AS older
    WHERE CASE WHEN older.sourceKind = 'bundled' THEN 0 ELSE 1 END
            < CASE WHEN catalogs.sourceKind = 'bundled' THEN 0 ELSE 1 END
        OR (
            CASE WHEN older.sourceKind = 'bundled' THEN 0 ELSE 1 END
                = CASE WHEN catalogs.sourceKind = 'bundled' THEN 0 ELSE 1 END
            AND (
                older.importedAt > catalogs.importedAt
                OR (
                    older.importedAt = catalogs.importedAt
                    AND older.id < catalogs.id
                )
            )
        )
);
"#,
    // 9 -> 10
    r#"
CREATE TABLE IF NOT EXISTS watch_history (
  siteKey TEXT NOT NULL,
  dramaId TEXT NOT NULL,
  title TEXT NOT NULL,
  coverUrl TEXT NOT NULL,
  episodeIndex INTEGER NOT NULL,
  episodeTitle TEXT NOT NULL,
  lineIndex INTEGER NOT NULL,
  lineName TEXT NOT NULL,
  totalEpisodes INTEGER NOT NULL,
  positionMs INTEGER NOT NULL,
  durationMs INTEGER NOT NULL,
  lastWatchedAt INTEGER NOT NULL,
  stream TEXT NOT NULL,
  score TEXT NOT NULL,
  categoryTag TEXT NOT NULL,
  finished INTEGER NOT NULL,
  PRIMARY KEY(siteKey, dramaId)
);
CREATE TABLE IF NOT EXISTS favorites (
  siteKey TEXT NOT NULL,
  dramaId TEXT NOT NULL,
  title TEXT NOT NULL,
  coverUrl TEXT NOT NULL,
  rating TEXT NOT NULL,
  categoryTag TEXT NOT NULL,
  totalEpisodes INTEGER NOT NULL,
  finished INTEGER NOT NULL,
  stream TEXT NOT NULL,
  createdAt INTEGER NOT NULL,
  PRIMARY KEY(siteKey, dramaId)
);
CREATE TABLE IF NOT EXISTS settings (
  "key" TEXT NOT NULL PRIMARY KEY,
  value TEXT NOT NULL
);
"#,
];

/// 读取 `PRAGMA user_version`。
pub fn user_version(conn: &Connection) -> Result<i64, AppError> {
    conn.query_row("PRAGMA user_version", [], |row| row.get(0))
        .map_err(|error| AppError::Storage(error.to_string()))
}

/// 执行迁移到最新版本；每一步都放在事务里并更新 `user_version`。
pub fn migrate(conn: &mut Connection) -> Result<(), AppError> {
    let mut version = user_version(conn)?;
    if version > SCHEMA_VERSION {
        return Err(AppError::Storage(format!(
            "数据库版本 {} 高于当前支持的 {}。",
            version, SCHEMA_VERSION
        )));
    }
    if version == 0 {
        let tx = conn
            .transaction()
            .map_err(|error| AppError::Storage(error.to_string()))?;
        tx.execute_batch(V1_BASE_SQL)
            .map_err(|error| AppError::Storage(error.to_string()))?;
        tx.pragma_update(None, "user_version", 1)
            .map_err(|error| AppError::Storage(error.to_string()))?;
        tx.commit()
            .map_err(|error| AppError::Storage(error.to_string()))?;
        version = 1;
    }
    while version < SCHEMA_VERSION {
        let target = version + 1;
        let sql = MIGRATIONS[(target - 2) as usize];
        let tx = conn
            .transaction()
            .map_err(|error| AppError::Storage(error.to_string()))?;
        tx.execute_batch(sql)
            .map_err(|error| AppError::Storage(format!("迁移到 v{} 失败：{}", target, error)))?;
        tx.pragma_update(None, "user_version", target)
            .map_err(|error| AppError::Storage(error.to_string()))?;
        tx.commit()
            .map_err(|error| AppError::Storage(error.to_string()))?;
        version = target;
    }
    Ok(())
}
