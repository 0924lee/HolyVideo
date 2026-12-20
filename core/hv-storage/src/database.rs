use std::path::Path;
use std::time::Duration;

use rusqlite::{params, Connection, OptionalExtension, Row};
use serde::de::DeserializeOwned;
use serde::Serialize;

use hv_model::{
    AppError, CatalogRecord, ClipRecord, Favorite, History, PlayableRecord, PluginSource,
    PluginStorageEntry,
};

use crate::schema;

/// 面向 core 的 SQLite 存储层。打开时自动迁移到 `SCHEMA_VERSION`。
pub struct Database {
    conn: Connection,
}

impl Database {
    pub fn open(path: impl AsRef<Path>) -> Result<Self, AppError> {
        let conn = Connection::open(path).map_err(map_sqlite)?;
        Self::from_connection(conn)
    }

    pub fn open_in_memory() -> Result<Self, AppError> {
        let conn = Connection::open_in_memory().map_err(map_sqlite)?;
        Self::from_connection(conn)
    }

    fn from_connection(mut conn: Connection) -> Result<Self, AppError> {
        conn.busy_timeout(Duration::from_secs(5))
            .map_err(map_sqlite)?;
        schema::migrate(&mut conn)?;
        Ok(Self { conn })
    }

    pub fn schema_version(&self) -> Result<i64, AppError> {
        schema::user_version(&self.conn)
    }

    /// 仅供测试/诊断使用：直接访问底层连接。
    pub fn connection(&self) -> &Connection {
        &self.conn
    }

    // ── catalogs ──────────────────────────────────────────────

    pub fn upsert_catalog(&self, catalog: &CatalogRecord) -> Result<(), AppError> {
        self.conn
            .execute(
                r#"INSERT INTO catalogs (
                    id, name, sourceKind, fileName, storedPath, importedAt, clipCount, playableCount,
                    customName, sourcePlatform, sourceAccounts, refreshedAt, coverUrl, listOrder
                ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14)
                ON CONFLICT(id) DO UPDATE SET
                    name=excluded.name,
                    sourceKind=excluded.sourceKind,
                    fileName=excluded.fileName,
                    storedPath=excluded.storedPath,
                    importedAt=excluded.importedAt,
                    clipCount=excluded.clipCount,
                    playableCount=excluded.playableCount,
                    customName=excluded.customName,
                    sourcePlatform=excluded.sourcePlatform,
                    sourceAccounts=excluded.sourceAccounts,
                    refreshedAt=excluded.refreshedAt,
                    coverUrl=excluded.coverUrl,
                    listOrder=excluded.listOrder"#,
                params![
                    catalog.id,
                    catalog.name,
                    catalog.source_kind,
                    catalog.file_name,
                    catalog.stored_path,
                    catalog.imported_at,
                    catalog.clip_count,
                    catalog.playable_count,
                    catalog.custom_name,
                    catalog.source_platform,
                    catalog.source_accounts,
                    catalog.refreshed_at,
                    catalog.cover_url,
                    catalog.list_order,
                ],
            )
            .map_err(map_sqlite)?;
        Ok(())
    }

    pub fn catalog(&self, id: &str) -> Result<Option<CatalogRecord>, AppError> {
        self.conn
            .query_row(
                "SELECT id, name, sourceKind, fileName, storedPath, importedAt, clipCount, playableCount, customName, sourcePlatform, sourceAccounts, refreshedAt, coverUrl, listOrder FROM catalogs WHERE id = ?1",
                params![id],
                row_to_catalog,
            )
            .optional()
            .map_err(map_sqlite)
    }

    pub fn catalog_by_name(&self, name: &str) -> Result<Option<CatalogRecord>, AppError> {
        self.conn
            .query_row(
                "SELECT id, name, sourceKind, fileName, storedPath, importedAt, clipCount, playableCount, customName, sourcePlatform, sourceAccounts, refreshedAt, coverUrl, listOrder FROM catalogs WHERE name = ?1 LIMIT 1",
                params![name],
                row_to_catalog,
            )
            .optional()
            .map_err(map_sqlite)
    }

    pub fn catalogs(&self) -> Result<Vec<CatalogRecord>, AppError> {
        let mut stmt = self
            .conn
            .prepare("SELECT id, name, sourceKind, fileName, storedPath, importedAt, clipCount, playableCount, customName, sourcePlatform, sourceAccounts, refreshedAt, coverUrl, listOrder FROM catalogs ORDER BY listOrder ASC, importedAt DESC, id ASC")
            .map_err(map_sqlite)?;
        let rows = stmt
            .query_map([], row_to_catalog)
            .map_err(map_sqlite)?;
        collect_rows(rows)
    }

    pub fn delete_catalog(&self, id: &str) -> Result<bool, AppError> {
        let changed = self
            .conn
            .execute("DELETE FROM catalogs WHERE id = ?1", params![id])
            .map_err(map_sqlite)?;
        Ok(changed > 0)
    }

    pub fn delete_bundled_catalogs(&self) -> Result<usize, AppError> {
        self.conn
            .execute("DELETE FROM catalogs WHERE sourceKind = 'bundled'", [])
            .map_err(map_sqlite)
    }

    // ── clips ────────────────────────────────────────────────

    pub fn upsert_clips(&self, clips: &[ClipRecord]) -> Result<usize, AppError> {
        let tx = self.conn.unchecked_transaction().map_err(map_sqlite)?;
        {
            let mut stmt = tx
                .prepare(
                    r#"INSERT INTO clips (
                        catalogId, itemKey, postId, mediaKey, account, postUrl, caption,
                        createdAtShanghai, createdAtEpochMs, possiblySensitive, mediaType,
                        durationMs, durationLabel, width, height, previewImageUrl, mp4Url,
                        bitRate, sortIndex, variantsJson
                    ) VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9,?10,?11,?12,?13,?14,?15,?16,?17,?18,?19,?20)
                    ON CONFLICT(catalogId, itemKey) DO UPDATE SET
                        postId=excluded.postId, mediaKey=excluded.mediaKey, account=excluded.account,
                        postUrl=excluded.postUrl, caption=excluded.caption,
                        createdAtShanghai=excluded.createdAtShanghai, createdAtEpochMs=excluded.createdAtEpochMs,
                        possiblySensitive=excluded.possiblySensitive, mediaType=excluded.mediaType,
                        durationMs=excluded.durationMs, durationLabel=excluded.durationLabel,
                        width=excluded.width, height=excluded.height,
                        previewImageUrl=excluded.previewImageUrl, mp4Url=excluded.mp4Url,
                        bitRate=excluded.bitRate, sortIndex=excluded.sortIndex,
                        variantsJson=excluded.variantsJson"#,
                )
                .map_err(map_sqlite)?;
            for clip in clips {
                stmt.execute(params![
                    clip.catalog_id,
                    clip.item_key,
                    clip.post_id,
                    clip.media_key,
                    clip.account,
                    clip.post_url,
                    clip.caption,
                    clip.created_at_shanghai,
                    clip.created_at_epoch_ms,
                    clip.possibly_sensitive as i64,
                    clip.media_type,
                    clip.duration_ms,
                    clip.duration_label,
                    clip.width,
                    clip.height,
                    clip.preview_image_url,
                    clip.mp4_url,
                    clip.bit_rate,
                    clip.sort_index,
                    clip.variants_json,
                ])
                .map_err(map_sqlite)?;
            }
        }
        tx.commit().map_err(map_sqlite)?;
        Ok(clips.len())
    }

    pub fn clips_for_catalog(&self, catalog_id: &str) -> Result<Vec<ClipRecord>, AppError> {
        let mut stmt = self
            .conn
            .prepare("SELECT catalogId, itemKey, postId, mediaKey, account, postUrl, caption, createdAtShanghai, createdAtEpochMs, possiblySensitive, mediaType, durationMs, durationLabel, width, height, previewImageUrl, mp4Url, bitRate, sortIndex, variantsJson FROM clips WHERE catalogId = ?1 ORDER BY sortIndex ASC")
            .map_err(map_sqlite)?;
        let rows = stmt.query_map(params![catalog_id], row_to_clip).map_err(map_sqlite)?;
        collect_rows(rows)
    }

    pub fn all_clips(&self) -> Result<Vec<ClipRecord>, AppError> {
        let mut stmt = self
            .conn
            .prepare("SELECT catalogId, itemKey, postId, mediaKey, account, postUrl, caption, createdAtShanghai, createdAtEpochMs, possiblySensitive, mediaType, durationMs, durationLabel, width, height, previewImageUrl, mp4Url, bitRate, sortIndex, variantsJson FROM clips ORDER BY createdAtEpochMs DESC, sortIndex ASC")
            .map_err(map_sqlite)?;
        let rows = stmt.query_map([], row_to_clip).map_err(map_sqlite)?;
        collect_rows(rows)
    }

    pub fn unresolved_clips(&self) -> Result<Vec<ClipRecord>, AppError> {
        let mut stmt = self
            .conn
            .prepare("SELECT catalogId, itemKey, postId, mediaKey, account, postUrl, caption, createdAtShanghai, createdAtEpochMs, possiblySensitive, mediaType, durationMs, durationLabel, width, height, previewImageUrl, mp4Url, bitRate, sortIndex, variantsJson FROM clips WHERE mp4Url = ''")
            .map_err(map_sqlite)?;
        let rows = stmt.query_map([], row_to_clip).map_err(map_sqlite)?;
        collect_rows(rows)
    }

    pub fn delete_clips_for_catalog(&self, catalog_id: &str) -> Result<usize, AppError> {
        self.conn
            .execute("DELETE FROM clips WHERE catalogId = ?1", params![catalog_id])
            .map_err(map_sqlite)
    }

    pub fn delete_unresolved_clips(&self, catalog_id: &str, post_id: &str) -> Result<usize, AppError> {
        self.conn
            .execute(
                "DELETE FROM clips WHERE catalogId = ?1 AND postId = ?2 AND mp4Url = ''",
                params![catalog_id, post_id],
            )
            .map_err(map_sqlite)
    }

    pub fn clip_accounts(&self, catalog_id: &str) -> Result<Vec<String>, AppError> {
        let mut stmt = self
            .conn
            .prepare("SELECT DISTINCT account FROM clips WHERE account != '' AND (?1 = '' OR catalogId = ?1) ORDER BY account")
            .map_err(map_sqlite)?;
        let rows = stmt
            .query_map(params![catalog_id], |row| row.get::<_, String>(0))
            .map_err(map_sqlite)?;
        collect_rows(rows)
    }

    pub fn count_clips_for_post(&self, post_id: &str) -> Result<i64, AppError> {
        self.conn
            .query_row(
                "SELECT COUNT(*) FROM clips WHERE postId = ?1",
                params![post_id],
                |row| row.get(0),
            )
            .map_err(map_sqlite)
    }

    // ── playables ────────────────────────────────────────────

    pub fn upsert_playables(&self, rows: &[PlayableRecord]) -> Result<usize, AppError> {
        let tx = self.conn.unchecked_transaction().map_err(map_sqlite)?;
        {
            let mut stmt = tx
                .prepare(
                    r#"INSERT INTO playables (
                        postId, mediaKey, account, postUrl, caption, createdAtShanghai,
                        possiblySensitive, mediaType, durationMs, durationLabel, width, height,
                        previewImageUrl, mp4Url, bitRate, updatedAt, variantsJson
                    ) VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9,?10,?11,?12,?13,?14,?15,?16,?17)
                    ON CONFLICT(postId, mediaKey) DO UPDATE SET
                        account=excluded.account, postUrl=excluded.postUrl, caption=excluded.caption,
                        createdAtShanghai=excluded.createdAtShanghai, possiblySensitive=excluded.possiblySensitive,
                        mediaType=excluded.mediaType, durationMs=excluded.durationMs,
                        durationLabel=excluded.durationLabel, width=excluded.width, height=excluded.height,
                        previewImageUrl=excluded.previewImageUrl, mp4Url=excluded.mp4Url,
                        bitRate=excluded.bitRate, updatedAt=excluded.updatedAt, variantsJson=excluded.variantsJson"#,
                )
                .map_err(map_sqlite)?;
            for row in rows {
                stmt.execute(params![
                    row.post_id,
                    row.media_key,
                    row.account,
                    row.post_url,
                    row.caption,
                    row.created_at_shanghai,
                    row.possibly_sensitive as i64,
                    row.media_type,
                    row.duration_ms,
                    row.duration_label,
                    row.width,
                    row.height,
                    row.preview_image_url,
                    row.mp4_url,
                    row.bit_rate,
                    row.updated_at,
                    row.variants_json,
                ])
                .map_err(map_sqlite)?;
            }
        }
        tx.commit().map_err(map_sqlite)?;
        Ok(rows.len())
    }

    pub fn all_playables(&self) -> Result<Vec<PlayableRecord>, AppError> {
        let mut stmt = self
            .conn
            .prepare("SELECT postId, mediaKey, account, postUrl, caption, createdAtShanghai, possiblySensitive, mediaType, durationMs, durationLabel, width, height, previewImageUrl, mp4Url, bitRate, updatedAt, variantsJson FROM playables")
            .map_err(map_sqlite)?;
        let rows = stmt.query_map([], row_to_playable).map_err(map_sqlite)?;
        collect_rows(rows)
    }

    pub fn playables_for_post(&self, post_id: &str) -> Result<Vec<PlayableRecord>, AppError> {
        let mut stmt = self
            .conn
            .prepare("SELECT postId, mediaKey, account, postUrl, caption, createdAtShanghai, possiblySensitive, mediaType, durationMs, durationLabel, width, height, previewImageUrl, mp4Url, bitRate, updatedAt, variantsJson FROM playables WHERE postId = ?1")
            .map_err(map_sqlite)?;
        let rows = stmt
            .query_map(params![post_id], row_to_playable)
            .map_err(map_sqlite)?;
        collect_rows(rows)
    }

    pub fn delete_playables_for_post(&self, post_id: &str) -> Result<usize, AppError> {
        self.conn
            .execute("DELETE FROM playables WHERE postId = ?1", params![post_id])
            .map_err(map_sqlite)
    }

    // ── favorites ────────────────────────────────────────────

    pub fn upsert_favorite(&self, favorite: &Favorite) -> Result<(), AppError> {
        self.conn
            .execute(
                r#"INSERT INTO favorites (
                    siteKey, dramaId, title, coverUrl, rating, categoryTag, totalEpisodes, finished, stream, createdAt
                ) VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9,?10)
                ON CONFLICT(siteKey, dramaId) DO UPDATE SET
                    title=excluded.title, coverUrl=excluded.coverUrl, rating=excluded.rating,
                    categoryTag=excluded.categoryTag, totalEpisodes=excluded.totalEpisodes,
                    finished=excluded.finished, stream=excluded.stream, createdAt=excluded.createdAt"#,
                params![
                    favorite.site_key,
                    favorite.drama_id,
                    favorite.title,
                    favorite.cover_url,
                    favorite.rating,
                    favorite.category_tag,
                    favorite.total_episodes,
                    favorite.finished,
                    favorite.stream,
                    favorite.created_at,
                ],
            )
            .map_err(map_sqlite)?;
        Ok(())
    }

    pub fn favorites(&self) -> Result<Vec<Favorite>, AppError> {
        let mut stmt = self
            .conn
            .prepare("SELECT siteKey, dramaId, title, coverUrl, rating, categoryTag, totalEpisodes, finished, stream, createdAt FROM favorites ORDER BY createdAt DESC")
            .map_err(map_sqlite)?;
        let rows = stmt.query_map([], row_to_favorite).map_err(map_sqlite)?;
        collect_rows(rows)
    }

    pub fn favorite(&self, site_key: &str, drama_id: &str) -> Result<Option<Favorite>, AppError> {
        self.conn
            .query_row(
                "SELECT siteKey, dramaId, title, coverUrl, rating, categoryTag, totalEpisodes, finished, stream, createdAt FROM favorites WHERE siteKey = ?1 AND dramaId = ?2",
                params![site_key, drama_id],
                row_to_favorite,
            )
            .optional()
            .map_err(map_sqlite)
    }

    pub fn delete_favorite(&self, site_key: &str, drama_id: &str) -> Result<bool, AppError> {
        let changed = self
            .conn
            .execute(
                "DELETE FROM favorites WHERE siteKey = ?1 AND dramaId = ?2",
                params![site_key, drama_id],
            )
            .map_err(map_sqlite)?;
        Ok(changed > 0)
    }

    // ── history ──────────────────────────────────────────────

    pub fn upsert_history(&self, history: &History) -> Result<(), AppError> {
        self.conn
            .execute(
                r#"INSERT INTO watch_history (
                    siteKey, dramaId, title, coverUrl, episodeIndex, episodeTitle, lineIndex, lineName,
                    totalEpisodes, positionMs, durationMs, lastWatchedAt, stream, score, categoryTag, finished
                ) VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9,?10,?11,?12,?13,?14,?15,?16)
                ON CONFLICT(siteKey, dramaId) DO UPDATE SET
                    title=excluded.title, coverUrl=excluded.coverUrl, episodeIndex=excluded.episodeIndex,
                    episodeTitle=excluded.episodeTitle, lineIndex=excluded.lineIndex, lineName=excluded.lineName,
                    totalEpisodes=excluded.totalEpisodes, positionMs=excluded.positionMs,
                    durationMs=excluded.durationMs, lastWatchedAt=excluded.lastWatchedAt,
                    stream=excluded.stream, score=excluded.score, categoryTag=excluded.categoryTag,
                    finished=excluded.finished"#,
                params![
                    history.site_key,
                    history.drama_id,
                    history.title,
                    history.cover_url,
                    history.episode_index,
                    history.episode_title,
                    history.line_index,
                    history.line_name,
                    history.total_episodes,
                    history.position_ms,
                    history.duration_ms,
                    history.last_watched_at,
                    history.stream,
                    history.score,
                    history.category_tag,
                    history.finished,
                ],
            )
            .map_err(map_sqlite)?;
        Ok(())
    }

    pub fn history(&self) -> Result<Vec<History>, AppError> {
        let mut stmt = self
            .conn
            .prepare("SELECT siteKey, dramaId, title, coverUrl, episodeIndex, episodeTitle, lineIndex, lineName, totalEpisodes, positionMs, durationMs, lastWatchedAt, stream, score, categoryTag, finished FROM watch_history ORDER BY lastWatchedAt DESC")
            .map_err(map_sqlite)?;
        let rows = stmt.query_map([], row_to_history).map_err(map_sqlite)?;
        collect_rows(rows)
    }

    pub fn history_item(&self, site_key: &str, drama_id: &str) -> Result<Option<History>, AppError> {
        self.conn
            .query_row(
                "SELECT siteKey, dramaId, title, coverUrl, episodeIndex, episodeTitle, lineIndex, lineName, totalEpisodes, positionMs, durationMs, lastWatchedAt, stream, score, categoryTag, finished FROM watch_history WHERE siteKey = ?1 AND dramaId = ?2",
                params![site_key, drama_id],
                row_to_history,
            )
            .optional()
            .map_err(map_sqlite)
    }

    pub fn delete_history(&self, site_key: &str, drama_id: &str) -> Result<bool, AppError> {
        let changed = self
            .conn
            .execute(
                "DELETE FROM watch_history WHERE siteKey = ?1 AND dramaId = ?2",
                params![site_key, drama_id],
            )
            .map_err(map_sqlite)?;
        Ok(changed > 0)
    }

    pub fn clear_history(&self) -> Result<usize, AppError> {
        self.conn
            .execute("DELETE FROM watch_history", [])
            .map_err(map_sqlite)
    }

    // ── plugin sources / storage ─────────────────────────────

    pub fn upsert_plugin_source(&self, source: &PluginSource) -> Result<(), AppError> {
        self.conn
            .execute(
                r#"INSERT INTO plugin_sources (
                    catalogId, manifestId, version, apiVersion, capabilities, origins, mediaOrigins,
                    publishOrigins, updateUrls, installedAt, sourceUrl, previousVersion, activeOrigin,
                    coverAlgorithm, coverKey, coverIv
                ) VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9,?10,?11,?12,?13,?14,?15,?16)
                ON CONFLICT(catalogId) DO UPDATE SET
                    manifestId=excluded.manifestId, version=excluded.version, apiVersion=excluded.apiVersion,
                    capabilities=excluded.capabilities, origins=excluded.origins,
                    mediaOrigins=excluded.mediaOrigins, publishOrigins=excluded.publishOrigins,
                    updateUrls=excluded.updateUrls, installedAt=excluded.installedAt,
                    sourceUrl=excluded.sourceUrl, previousVersion=excluded.previousVersion,
                    activeOrigin=excluded.activeOrigin, coverAlgorithm=excluded.coverAlgorithm,
                    coverKey=excluded.coverKey, coverIv=excluded.coverIv"#,
                params![
                    source.catalog_id,
                    source.manifest_id,
                    source.version,
                    source.api_version,
                    source.capabilities,
                    source.origins,
                    source.media_origins,
                    source.publish_origins,
                    source.update_urls,
                    source.installed_at,
                    source.source_url,
                    source.previous_version,
                    source.active_origin,
                    source.cover_algorithm,
                    source.cover_key,
                    source.cover_iv,
                ],
            )
            .map_err(map_sqlite)?;
        Ok(())
    }

    pub fn plugin_source(&self, catalog_id: &str) -> Result<Option<PluginSource>, AppError> {
        self.conn
            .query_row(
                "SELECT catalogId, manifestId, version, apiVersion, capabilities, origins, mediaOrigins, publishOrigins, updateUrls, installedAt, sourceUrl, previousVersion, activeOrigin, coverAlgorithm, coverKey, coverIv FROM plugin_sources WHERE catalogId = ?1",
                params![catalog_id],
                row_to_plugin_source,
            )
            .optional()
            .map_err(map_sqlite)
    }

    pub fn plugin_sources(&self) -> Result<Vec<PluginSource>, AppError> {
        let mut stmt = self
            .conn
            .prepare("SELECT catalogId, manifestId, version, apiVersion, capabilities, origins, mediaOrigins, publishOrigins, updateUrls, installedAt, sourceUrl, previousVersion, activeOrigin, coverAlgorithm, coverKey, coverIv FROM plugin_sources ORDER BY installedAt ASC, catalogId ASC")
            .map_err(map_sqlite)?;
        let rows = stmt.query_map([], row_to_plugin_source).map_err(map_sqlite)?;
        collect_rows(rows)
    }

    pub fn delete_plugin_source(&self, catalog_id: &str) -> Result<bool, AppError> {
        let changed = self
            .conn
            .execute(
                "DELETE FROM plugin_sources WHERE catalogId = ?1",
                params![catalog_id],
            )
            .map_err(map_sqlite)?;
        Ok(changed > 0)
    }

    pub fn set_plugin_storage(
        &self,
        plugin_id: &str,
        key: &str,
        value: &str,
    ) -> Result<(), AppError> {
        self.conn
            .execute(
                r#"INSERT INTO plugin_storage (pluginId, "key", value) VALUES (?1, ?2, ?3)
                ON CONFLICT(pluginId, "key") DO UPDATE SET value = excluded.value"#,
                params![plugin_id, key, value],
            )
            .map_err(map_sqlite)?;
        Ok(())
    }

    pub fn plugin_storage(&self, plugin_id: &str, key: &str) -> Result<Option<String>, AppError> {
        self.conn
            .query_row(
                r#"SELECT value FROM plugin_storage WHERE pluginId = ?1 AND "key" = ?2"#,
                params![plugin_id, key],
                |row| row.get(0),
            )
            .optional()
            .map_err(map_sqlite)
    }

    pub fn plugin_storage_all(&self, plugin_id: &str) -> Result<Vec<PluginStorageEntry>, AppError> {
        let mut stmt = self
            .conn
            .prepare(
                r#"SELECT pluginId, "key", value FROM plugin_storage WHERE pluginId = ?1 ORDER BY "key" ASC"#,
            )
            .map_err(map_sqlite)?;
        let rows = stmt
            .query_map(params![plugin_id], |row| {
                Ok(PluginStorageEntry {
                    plugin_id: row.get(0)?,
                    key: row.get(1)?,
                    value: row.get(2)?,
                })
            })
            .map_err(map_sqlite)?;
        collect_rows(rows)
    }

    pub fn delete_plugin_storage_key(&self, plugin_id: &str, key: &str) -> Result<bool, AppError> {
        let changed = self
            .conn
            .execute(
                r#"DELETE FROM plugin_storage WHERE pluginId = ?1 AND "key" = ?2"#,
                params![plugin_id, key],
            )
            .map_err(map_sqlite)?;
        Ok(changed > 0)
    }

    // ── settings (key-value) ────────────────────────────────

    pub fn set_setting(&self, key: &str, value: &str) -> Result<(), AppError> {
        if key.trim().is_empty() {
            return Err(AppError::InvalidInput("设置键不能为空。".to_string()));
        }
        self.conn
            .execute(
                r#"INSERT INTO settings ("key", value) VALUES (?1, ?2)
                ON CONFLICT("key") DO UPDATE SET value = excluded.value"#,
                params![key, value],
            )
            .map_err(map_sqlite)?;
        Ok(())
    }

    pub fn get_setting(&self, key: &str) -> Result<Option<String>, AppError> {
        self.conn
            .query_row(
                r#"SELECT value FROM settings WHERE "key" = ?1"#,
                params![key],
                |row| row.get(0),
            )
            .optional()
            .map_err(map_sqlite)
    }

    pub fn delete_setting(&self, key: &str) -> Result<bool, AppError> {
        let changed = self
            .conn
            .execute(r#"DELETE FROM settings WHERE "key" = ?1"#, params![key])
            .map_err(map_sqlite)?;
        Ok(changed > 0)
    }

    pub fn all_settings(&self) -> Result<std::collections::BTreeMap<String, String>, AppError> {
        let mut stmt = self
            .conn
            .prepare(r#"SELECT "key", value FROM settings ORDER BY "key" ASC"#)
            .map_err(map_sqlite)?;
        let rows = stmt
            .query_map([], |row| {
                Ok((row.get::<_, String>(0)?, row.get::<_, String>(1)?))
            })
            .map_err(map_sqlite)?;
        let mut out = std::collections::BTreeMap::new();
        for row in rows {
            let (key, value) = row.map_err(map_sqlite)?;
            out.insert(key, value);
        }
        Ok(out)
    }

    pub fn set_setting_json<T: Serialize>(&self, key: &str, value: &T) -> Result<(), AppError> {
        let text = serde_json::to_string(value)?;
        self.set_setting(key, &text)
    }

    pub fn get_setting_json<T: DeserializeOwned>(&self, key: &str) -> Result<Option<T>, AppError> {
        match self.get_setting(key)? {
            Some(text) => Ok(Some(serde_json::from_str(&text)?)),
            None => Ok(None),
        }
    }
}

fn map_sqlite(error: rusqlite::Error) -> AppError {
    AppError::Storage(error.to_string())
}

fn collect_rows<T>(
    rows: rusqlite::MappedRows<'_, impl FnMut(&Row<'_>) -> rusqlite::Result<T>>,
) -> Result<Vec<T>, AppError> {
    let mut out = Vec::new();
    for row in rows {
        out.push(row.map_err(map_sqlite)?);
    }
    Ok(out)
}

fn row_to_catalog(row: &Row<'_>) -> rusqlite::Result<CatalogRecord> {
    Ok(CatalogRecord {
        id: row.get(0)?,
        name: row.get(1)?,
        source_kind: row.get(2)?,
        file_name: row.get(3)?,
        stored_path: row.get(4)?,
        imported_at: row.get(5)?,
        clip_count: row.get(6)?,
        playable_count: row.get(7)?,
        custom_name: row.get(8)?,
        source_platform: row.get(9)?,
        source_accounts: row.get(10)?,
        refreshed_at: row.get(11)?,
        cover_url: row.get(12)?,
        list_order: row.get(13)?,
    })
}

fn row_to_clip(row: &Row<'_>) -> rusqlite::Result<ClipRecord> {
    Ok(ClipRecord {
        catalog_id: row.get(0)?,
        item_key: row.get(1)?,
        post_id: row.get(2)?,
        media_key: row.get(3)?,
        account: row.get(4)?,
        post_url: row.get(5)?,
        caption: row.get(6)?,
        created_at_shanghai: row.get(7)?,
        created_at_epoch_ms: row.get(8)?,
        possibly_sensitive: row.get::<_, i64>(9)? != 0,
        media_type: row.get(10)?,
        duration_ms: row.get(11)?,
        duration_label: row.get(12)?,
        width: row.get(13)?,
        height: row.get(14)?,
        preview_image_url: row.get(15)?,
        mp4_url: row.get(16)?,
        bit_rate: row.get(17)?,
        sort_index: row.get(18)?,
        variants_json: row.get(19)?,
    })
}

fn row_to_playable(row: &Row<'_>) -> rusqlite::Result<PlayableRecord> {
    Ok(PlayableRecord {
        post_id: row.get(0)?,
        media_key: row.get(1)?,
        account: row.get(2)?,
        post_url: row.get(3)?,
        caption: row.get(4)?,
        created_at_shanghai: row.get(5)?,
        possibly_sensitive: row.get::<_, i64>(6)? != 0,
        media_type: row.get(7)?,
        duration_ms: row.get(8)?,
        duration_label: row.get(9)?,
        width: row.get(10)?,
        height: row.get(11)?,
        preview_image_url: row.get(12)?,
        mp4_url: row.get(13)?,
        bit_rate: row.get(14)?,
        updated_at: row.get(15)?,
        variants_json: row.get(16)?,
    })
}

fn row_to_favorite(row: &Row<'_>) -> rusqlite::Result<Favorite> {
    Ok(Favorite {
        site_key: row.get(0)?,
        drama_id: row.get(1)?,
        title: row.get(2)?,
        cover_url: row.get(3)?,
        rating: row.get(4)?,
        category_tag: row.get(5)?,
        total_episodes: row.get(6)?,
        finished: row.get(7)?,
        stream: row.get(8)?,
        created_at: row.get(9)?,
    })
}

fn row_to_history(row: &Row<'_>) -> rusqlite::Result<History> {
    Ok(History {
        site_key: row.get(0)?,
        drama_id: row.get(1)?,
        title: row.get(2)?,
        cover_url: row.get(3)?,
        episode_index: row.get(4)?,
        episode_title: row.get(5)?,
        line_index: row.get(6)?,
        line_name: row.get(7)?,
        total_episodes: row.get(8)?,
        position_ms: row.get(9)?,
        duration_ms: row.get(10)?,
        last_watched_at: row.get(11)?,
        stream: row.get(12)?,
        score: row.get(13)?,
        category_tag: row.get(14)?,
        finished: row.get(15)?,
    })
}

fn row_to_plugin_source(row: &Row<'_>) -> rusqlite::Result<PluginSource> {
    Ok(PluginSource {
        catalog_id: row.get(0)?,
        manifest_id: row.get(1)?,
        version: row.get(2)?,
        api_version: row.get(3)?,
        capabilities: row.get(4)?,
        origins: row.get(5)?,
        media_origins: row.get(6)?,
        publish_origins: row.get(7)?,
        update_urls: row.get(8)?,
        installed_at: row.get(9)?,
        source_url: row.get(10)?,
        previous_version: row.get(11)?,
        active_origin: row.get(12)?,
        cover_algorithm: row.get(13)?,
        cover_key: row.get(14)?,
        cover_iv: row.get(15)?,
    })
}
