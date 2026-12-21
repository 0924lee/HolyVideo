package com.holyvideo.app.leepark

import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SourceAliasesTest {
    private lateinit var db: SQLiteDatabase

    @Before
    fun setUp() {
        db = SQLiteDatabase.create(null)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun mapsLegacySiteKeysToUpstreamKeys() {
        assertEquals("hentaiasmr", SourceAliases.normalize("Leeasmr"))
        assertEquals("hentaihaven", SourceAliases.normalize("Leehaven"))
        assertEquals("ehentai", SourceAliases.normalize("eLee"))
        assertEquals("ehentai_reverse", SourceAliases.normalize("eLee_reverse"))
        assertEquals("nhentai", SourceAliases.normalize("nLee"))
        // 非映射站点与已映射站点保持原样
        assertEquals("pornhub", SourceAliases.normalize("pornhub"))
        assertEquals("hentaiasmr", SourceAliases.normalize("hentaiasmr"))
        assertEquals("shuishi", SourceAliases.normalize("shuishi"))
    }

    @Test
    fun migratesLegacySourceColumnsInDatabase() {
        db.execSQL("CREATE TABLE works (source TEXT NOT NULL, id TEXT NOT NULL, PRIMARY KEY(source,id))")
        db.execSQL("CREATE TABLE chapters (source TEXT NOT NULL, work_id TEXT NOT NULL, chapter_id TEXT NOT NULL, PRIMARY KEY(source,work_id,chapter_id))")
        db.execSQL("CREATE TABLE history (source TEXT NOT NULL, work_id TEXT NOT NULL, PRIMARY KEY(source,work_id))")
        db.execSQL("CREATE TABLE download_tasks (uid TEXT PRIMARY KEY, source TEXT NOT NULL)")
        db.execSQL("CREATE TABLE work_categories (source TEXT NOT NULL, work_id TEXT NOT NULL, category_id INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE subscriptions (identity TEXT PRIMARY KEY, source TEXT NOT NULL)")
        db.execSQL("CREATE TABLE subscription_events (event_key TEXT PRIMARY KEY, source TEXT NOT NULL)")
        db.execSQL("CREATE TABLE unrelated (source TEXT)")

        db.execSQL("INSERT INTO works(source,id) VALUES('Leeasmr','w1'),('eLee','w2'),('pornhub','w3')")
        db.execSQL("INSERT INTO chapters(source,work_id,chapter_id) VALUES('Leeasmr','w1','c1')")
        db.execSQL("INSERT INTO history(source,work_id) VALUES('nLee','w2')")
        db.execSQL("INSERT INTO download_tasks(uid,source) VALUES('u1','eLee_reverse')")
        db.execSQL("INSERT INTO work_categories(source,work_id,category_id) VALUES('Leehaven','w4',1)")
        db.execSQL("INSERT INTO subscriptions(identity,source) VALUES('i1','Leeasmr')")
        db.execSQL("INSERT INTO subscription_events(event_key,source) VALUES('e1','eLee')")
        db.execSQL("INSERT INTO unrelated(source) VALUES('Leeasmr')")

        val changed = SourceAliases.migrateDatabase(db)
        assertEquals(8, changed)

        fun sources(table: String, column: String = "source"): Set<String> {
            val out = mutableSetOf<String>()
            db.rawQuery("SELECT DISTINCT $column FROM $table", null).use { c ->
                while (c.moveToNext()) out.add(c.getString(0))
            }
            return out
        }
        assertEquals(setOf("hentaiasmr", "pornhub", "ehentai"), sources("works"))
        assertEquals(setOf("hentaiasmr"), sources("chapters"))
        assertEquals(setOf("nhentai"), sources("history"))
        assertEquals(setOf("ehentai_reverse"), sources("download_tasks"))
        assertEquals(setOf("hentaihaven"), sources("work_categories"))
        assertEquals(setOf("hentaiasmr"), sources("subscriptions"))
        assertEquals(setOf("ehentai"), sources("subscription_events"))
        // 不在名单中的表不会被误改
        assertEquals(setOf("Leeasmr"), sources("unrelated"))
        // 幂等
        assertEquals(0, SourceAliases.migrateDatabase(db))
    }

    @Test
    fun keepsConflictingRowsInsteadOfDeletingThem() {
        db.execSQL("CREATE TABLE works (source TEXT NOT NULL, id TEXT NOT NULL, PRIMARY KEY(source,id))")
        db.execSQL("INSERT INTO works(source,id) VALUES('hentaiasmr','w1'),('Leeasmr','w1')")
        SourceAliases.migrateDatabase(db)
        val sources = mutableSetOf<String>()
        db.rawQuery("SELECT source FROM works WHERE id='w1'", null).use { c ->
            while (c.moveToNext()) sources.add(c.getString(0))
        }
        // 主键冲突时保留新记录，旧行不静默删除。
        assertEquals(setOf("hentaiasmr", "Leeasmr"), sources)
    }

    @Test
    fun migrateRegistryDropsLegacyRowsAndMapsRemovedOfficial() {
        val root = JSONObject().apply {
            put("sources", JSONArray().apply {
                put(JSONObject().put("key", "Leeasmr").put("order", 0))
                put(JSONObject().put("key", "pornhub").put("order", 1))
                put(JSONObject().put("key", "eLee").put("order", 2))
                put(JSONObject().put("key", "hentaiasmr").put("order", 3))
            })
            put("removedOfficial", JSONArray().apply {
                put("nLee")
                put("eLee_reverse")
                put("dlsite")
            })
        }
        val archived = mutableListOf<String>()
        val changed = SourceAliases.migrateRegistry(root) { archived.add(it) }
        assertTrue(changed)
        assertEquals(setOf("eLee", "Leeasmr"), archived.toSet())
        val keys = root.getJSONArray("sources").let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it).getString("key") }.toSet()
        }
        // 旧 key 条目被移除，由 load_bundled_plugins 用官方脚本重新 seed；已存在的上游条目保留。
        assertEquals(setOf("pornhub", "hentaiasmr"), keys)
        val removed = root.getJSONArray("removedOfficial").let { arr ->
            (0 until arr.length()).map { arr.getString(it) }.toSet()
        }
        assertEquals(setOf("nhentai", "ehentai_reverse", "dlsite"), removed)
        // 幂等
        assertFalse(SourceAliases.migrateRegistry(root))
    }

    @Test
    fun migratesSettingsReferencesOnly() {
        val settings = JSONObject().apply {
            put("readerMode", 2)
            put("homeHiddenSources", JSONArray().apply { put("Leeasmr"); put("pornhub") })
            put("aggregateExcluded", JSONArray().apply { put("eLee") })
            put("ignoredSourceUpdates", JSONObject().apply { put("nLee", "0.1.0") })
            put("rememberedFilters", JSONObject().apply { put("Leehaven", JSONObject().put("q", "x")) })
            put("searchHistory", JSONArray().apply { put("Leeasmr") })
        }
        assertTrue(SourceAliases.migrateReferences(settings))
        assertEquals(2, settings.getInt("readerMode"))
        assertEquals(listOf("hentaiasmr", "pornhub"), settings.getJSONArray("homeHiddenSources").let { a -> (0 until a.length()).map { a.getString(it) } })
        assertEquals("ehentai", settings.getJSONArray("aggregateExcluded").getString(0))
        assertEquals("0.1.0", settings.getJSONObject("ignoredSourceUpdates").getString("nhentai"))
        assertTrue(settings.getJSONObject("rememberedFilters").has("hentaihaven"))
        // 不触碰用户搜索词等自由输入
        assertEquals("Leeasmr", settings.getJSONArray("searchHistory").getString(0))
        assertFalse(SourceAliases.migrateReferences(settings))
    }

    @Test
    fun migrateFilesArchivesLegacyScriptsAndStateButKeepsArchiveBytes() {
        val dir = File(System.getProperty("java.io.tmpdir"), "leepark-migrate-" + System.nanoTime())
        dir.mkdirs()
        try {
            File(dir, "sources.json").writeText(
                JSONObject().put("sources", JSONArray().apply {
                    put(JSONObject().put("key", "Leeasmr"))
                    put(JSONObject().put("key", "pornhub"))
                }).toString()
            )
            File(dir, "sources").mkdirs()
            File(dir, "sources/Leeasmr.js").writeText("Park.register({key:'Leeasmr'})")
            File(dir, "sources/hentaiasmr.js").writeText("Park.register({key:'Leeasmr'})")
            File(dir, "source_state_Leeasmr.json").writeText("ciphertext-bytes")
            File(dir, "settings.json").writeText(JSONObject().put("homeHiddenSources", JSONArray().put("Leeasmr")).toString())

            assertTrue(SourceAliases.migrateFiles(dir))

            assertFalse(File(dir, "sources/Leeasmr.js").exists())
            assertFalse(File(dir, "sources/hentaiasmr.js").exists())
            assertEquals("Park.register({key:'Leeasmr'})", File(dir, "legacy_sources/Leeasmr.js").readText())
            // 加密 state 的 AAD 绑定了文件名，只能原样归档保留。
            assertFalse(File(dir, "source_state_Leeasmr.json").exists())
            assertEquals("ciphertext-bytes", File(dir, "legacy_source_state_Leeasmr.json").readText())
            val registry = JSONObject(File(dir, "sources.json").readText())
            val keys = registry.getJSONArray("sources").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("key") } }
            assertEquals(listOf("pornhub"), keys)
            val settings = JSONObject(File(dir, "settings.json").readText())
            assertEquals("hentaiasmr", settings.getJSONArray("homeHiddenSources").getString(0))
            assertFalse(SourceAliases.migrateFiles(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun bundledRustSchemaMatchesExpectedVersionAndTables() {
        val schema = listOf(
            File("../leepark-native/native/park-storage/src/schema.sql"),
            File("leepark-native/native/park-storage/src/schema.sql"),
        ).firstOrNull { it.isFile }
        assertTrue("schema.sql should exist", schema != null)
        val schemaFile = schema!!
        val text = schemaFile.readText()
        db.execSQL("PRAGMA user_version = 0")
        // SQLiteDatabase.execSQL 不支持多语句，按分号拆分（schema 中没有触发器内分号以外的复杂语句）。
        val cleaned = text.lines().filterNot { it.trimStart().startsWith("--") }.joinToString("\n")
        val withoutTriggers = cleaned.replace(Regex("(?s)CREATE TRIGGER.*?END;"), "")
        for (statement in withoutTriggers.split(";")) {
            val sql = statement.trim()
            if (sql.isNotEmpty()) db.execSQL(sql)
        }
        // 触发器与索引也属于 schema v10；上面的执行跳过触发器 body 以简化语句拆分。
        assertTrue(cleaned.contains("CREATE TRIGGER IF NOT EXISTS remember_tavern_edit"))
        assertTrue(cleaned.contains("CREATE TRIGGER IF NOT EXISTS prune_tavern_edits"))
        assertTrue(cleaned.contains("CREATE INDEX IF NOT EXISTS idx_works_favorite"))
        assertTrue(cleaned.contains("CREATE INDEX IF NOT EXISTS idx_chapters_fetch"))
        assertTrue(cleaned.contains("idx_tavern_sessions_updated"))
        val version = db.rawQuery("PRAGMA user_version", null).use { c -> if (c.moveToFirst()) c.getInt(0) else -1 }
        assertEquals(10, version)
        val tables = mutableSetOf<String>()
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
            while (c.moveToNext()) tables.add(c.getString(0))
        }
        val expected = setOf(
            "works", "categories", "work_categories", "chapters", "history", "download_tasks",
            "restore_checkpoints", "subscriptions", "subscription_checks", "subscription_seen",
            "subscription_events", "subscription_event_targets", "subscription_meta",
            "tavern_drafts", "tavern_resources", "tavern_edits", "tavern_sessions",
        )
        assertTrue("missing tables: ${expected - tables}", tables.containsAll(expected))

        fun columns(table: String): Set<String> {
            val out = mutableSetOf<String>()
            db.rawQuery("PRAGMA table_info($table)", null).use { c ->
                while (c.moveToNext()) out.add(c.getString(1))
            }
            return out
        }
        // 与 leepark/lib/data/database.dart 的 Drift 表定义逐表核对过的关键列。
        assertTrue(columns("works").containsAll(listOf(
            "source", "id", "title", "cover", "json", "favorite", "favorited_at",
            "last_update_check", "reader_mode", "one_shot",
        )))
        assertTrue(columns("chapters").containsAll(listOf(
            "source", "work_id", "chapter_id", "title", "sort", "read", "last_page",
            "page_count", "date_fetch", "date_read", "progress_updated_at", "position",
            "duration", "position_updated_at",
        )))
        assertTrue(columns("history").containsAll(listOf(
            "source", "work_id", "time", "chapter_id", "chapter_title", "page", "page_count", "position",
        )))
        assertTrue(columns("download_tasks").containsAll(listOf("uid", "source", "json", "dir", "created_at")))
        assertTrue(columns("restore_checkpoints").containsAll(listOf("id", "token")))
    }
}
