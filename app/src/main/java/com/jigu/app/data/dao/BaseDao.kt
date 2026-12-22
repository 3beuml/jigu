package com.jigu.app.data.dao

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.jigu.app.data.PoemsDb
import org.json.JSONArray

/**
 * DAO 基类（D-064）：共享查询骨架与行映射。
 *
 * **为什么要拆**：PoemsDb 原 1,231 行混杂 9 种职责（元数据/精选池/作品/作者/关注/收藏…），
 * 读代码要在大文件里翻。拆分后每个 DAO 只管一类查询。
 *
 * **设计约束（关键）**：模型类（Poem/Author/FamousLine）**保留在 PoemsDb 内**——
 * UI 层有 33 处 `PoemsDb.Poem` 引用，抽出模型要改 9 个文件、收益低风险高。
 * DAO 只负责「查询实现」，PoemsDb 保留为**门面**，对外 API 签名完全不变。
 *
 * @param dbProvider 取库的 lambda（PoemsDb 传入，保证 awaitData 语义）
 */
abstract class BaseDao(
    protected val dbProvider: () -> SQLiteDatabase,
    /** 等待库就绪（D-058 坑 4：大库解压在后台线程，查询前必须等）。 */
    private val awaitReady: () -> Unit = {},
) {

    protected fun rdb(): SQLiteDatabase = dbProvider()

    /** 大库解压在后台线程 → 每次查询前等就绪（PoemsDb 传入 awaitData）。 */
    protected fun awaitData() = awaitReady()

    // ---------- 行映射（列序与 PoemsDb.POEM_SELECT 严格对应）----------

    /**
     * Cursor → Poem。列序：CORE_COLUMNS 0..16（popularity=15，author_id=16），imagery/famous_line 为 17/18。
     * ⚠️ 此处曾整体错位一格（imagery 误读 type 列），务必与 POEM_SELECT 对齐。
     * 瘦身（SCHEMA 7）：body 列已删，正文 = paragraphs 逐行 \n 拼接。
     */
    protected fun Cursor.toPoem(): PoemsDb.Poem {
        val i = this
        val paragraphs = i.getString(8).toJsonList()
        return PoemsDb.Poem(
            id = i.getInt(0),
            category = i.getString(1),
            title = i.getString(2),
            author = i.getString(3),
            brief = i.getString(4) ?: "",
            rhythmic = i.getString(5) ?: "",
            chapter = i.getString(6) ?: "",
            section = i.getString(7) ?: "",
            paragraphs = paragraphs,
            tags = i.getString(9).toJsonList(),
            notes = i.getString(10).toJsonList(),
            body = paragraphs.joinToString("\n"),
            dynasty = i.getString(11) ?: "",
            type = i.getString(12) ?: "",
            era = i.getString(13) ?: "",
            genre = i.getString(14) ?: "",
            popularity = i.getLong(15),
            authorId = if (i.isNull(16)) 0 else i.getInt(16),
            imagery = (if (i.isNull(17)) "" else i.getString(17))
                .split('、').filter { it.isNotBlank() },
            famousLine = if (i.isNull(18)) "" else i.getString(18) ?: "",
        )
    }

    /** Cursor → Author。列序与 AUTHOR_COLUMNS 对应（id/name/dynasty/brief/birth/death/cnt）。 */
    protected fun Cursor.toAuthor(): PoemsDb.Author = PoemsDb.Author(
        id = getInt(0),
        name = getString(1),
        dynasty = getString(2) ?: "",
        brief = getString(3) ?: "",
        birthYear = if (isNull(4)) null else getInt(4),
        deathYear = if (isNull(5)) null else getInt(5),
        workCount = getInt(6),
    )

    protected fun String.toJsonList(): List<String> = runCatching {
        val arr = JSONArray(this)
        List(arr.length()) { k -> arr.optString(k) }
    }.getOrDefault(emptyList())

    // ---------- 查询骨架 ----------

    protected fun queryPoem(sql: String, args: Array<String>): PoemsDb.Poem? =
        rdb().rawQuery(sql, args).use { c -> if (c.moveToFirst()) c.toPoem() else null }

    protected fun queryPoems(sql: String, args: Array<String>): List<PoemsDb.Poem> =
        rdb().rawQuery(sql, args).use { c ->
            val out = mutableListOf<PoemsDb.Poem>()
            while (c.moveToNext()) out += c.toPoem()
            out
        }

    protected fun queryAuthors(sql: String, args: Array<String>): List<PoemsDb.Author> =
        rdb().rawQuery(sql, args).use { c ->
            val out = mutableListOf<PoemsDb.Author>()
            while (c.moveToNext()) out += c.toAuthor()
            out
        }
}
