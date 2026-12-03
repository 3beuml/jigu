package com.jigu.app.data.dao

import android.database.sqlite.SQLiteDatabase
import com.jigu.app.data.Categories
import com.jigu.app.data.PoemsDb
import com.jigu.app.data.PoemsDb.FamousLine

/**
 * 本馆元数据与计数 DAO（D-064 从 PoemsDb 拆出，197 行）。
 *
 * 职责：总数、meta 键值、按分类/朝代/体裁/题材/章节/标签的名录计数、
 * 名句表分页。带 @Volatile 缓存（分类计数与朝代计数只算一次）。
 *
 * 结构数据外置（D-059）后，本 DAO 只管「库内统计」。
 */
class CatalogDao(
    dbProvider: () -> SQLiteDatabase,
    awaitReady: () -> Unit = {},
) : BaseDao(dbProvider, awaitReady) {

    private val POETRY_ALL_CATS = Categories.POETRY_ALL_SQL


    fun count(): Int {
        awaitData()
        return rdb().rawQuery("SELECT count(*) FROM poems", null).use { c ->
            c.moveToFirst(); c.getInt(0)
        }
    }

    fun meta(key: String): String? {
        awaitData()
        return rdb().rawQuery("SELECT value FROM meta WHERE key = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }

    fun categoryCounts(): Map<String, Int> {
        awaitData()
        cachedCounts?.let { return it }
        val out = rdb().rawQuery(
            "SELECT category, count(*) FROM poems GROUP BY category", null,
        ).use { c ->
            val m = mutableMapOf<String, Int>()
            while (c.moveToNext()) m[c.getString(0)] = c.getInt(1)
            m
        }
        cachedCounts = out
        return out
    }

    @Volatile
    private var cachedCounts: Map<String, Int>? = null

    /** 朝代计数（D-030 分栏）：poetry=true 统计诗词曲类，false 统计古文类——两栏时间轴互不干扰 */
    fun eraCounts(poetry: Boolean): Map<String, Int> {
        awaitData()
        (if (poetry) cachedEraPoetry else cachedEraProse)?.let { return it }
        val poetryCats = POETRY_ALL_CATS  // D-044：与作者索引同一份诗词域清单
        val where = if (poetry) "p.category IN $poetryCats" else "p.category NOT IN $poetryCats"
        val out = rdb().rawQuery(
            "SELECT a.dynasty, count(*) FROM poems p " +
                "JOIN authors a ON a.id = p.author_id WHERE $where GROUP BY a.dynasty", null,
        ).use { c ->
            val m = mutableMapOf<String, Int>()
            while (c.moveToNext()) m[c.getString(0)] = c.getInt(1)
            m
        }
        if (poetry) cachedEraPoetry = out else cachedEraProse = out
        return out
    }

    @Volatile
    private var cachedEraPoetry: Map<String, Int>? = null

    @Volatile
    private var cachedEraProse: Map<String, Int>? = null

    fun typeCounts(): Map<String, Int> {
        awaitData()
        cachedTypes?.let { return it }
        val out = rdb().rawQuery(
            "SELECT type, count(*) FROM poems WHERE type != '' GROUP BY type ORDER BY 2 DESC", null,
        ).use { c ->
            val m = mutableMapOf<String, Int>()
            while (c.moveToNext()) m[c.getString(0)] = c.getInt(1)
            m
        }
        cachedTypes = out
        return out
    }

    @Volatile
    private var cachedTypes: Map<String, Int>? = null

    fun themeCounts(): Map<String, Int> {
        awaitData()
        cachedThemes?.let { return it }
        val out = rdb().rawQuery(
            "SELECT t.name, count(*) FROM poem_theme pt " +
                "JOIN themes t ON t.id = pt.theme_id GROUP BY t.name ORDER BY 2 DESC", null,
        ).use { c ->
            val m = mutableMapOf<String, Int>()
            while (c.moveToNext()) m[c.getString(0)] = c.getInt(1)
            m
        }
        cachedThemes = out
        return out
    }

    /** 题材两级：四门（写景/抒怀/咏物/世情）→ 细类计数（schema v6 的 themes.grp） */
    fun themeGroups(): Map<String, Map<String, Int>> {
        awaitData()
        cachedThemeGroups?.let { return it }
        val out = rdb().rawQuery(
            "SELECT t.grp, t.name, count(*) FROM poem_theme pt " +
                "JOIN themes t ON t.id = pt.theme_id GROUP BY t.grp, t.name ORDER BY 3 DESC", null,
        ).use { c ->
            val m = mutableMapOf<String, MutableMap<String, Int>>()
            while (c.moveToNext()) {
                val grp = c.getString(0)
                val name = c.getString(1)
                val cnt = c.getInt(2)
                if (grp.isBlank()) continue
                m.getOrPut(grp) { mutableMapOf() }[name] = cnt
            }
            m
        }
        cachedThemeGroups = out
        return out
    }

    @Volatile
    private var cachedThemeGroups: Map<String, Map<String, Int>>? = null

    /** 文体→文：书卷章目（体裁维"文·书卷"块）。白名单 = chapter 有值的六书；
     *  老子/幽梦影/蒙学章号在题内（chapter 全空），体裁维以书级 chip 直入（见 TypeFlatContent）。 */
    fun chapterCounts(): Map<String, Map<String, Int>> {
        awaitData()
        cachedChapters?.let { return it }
        val out = rdb().rawQuery(
            "SELECT category, chapter, count(*) FROM poems " +
                "WHERE category IN ('guwen','lunyu','sishu','zhuangzi','shiji','shishuo') AND chapter != '' " +
                "GROUP BY category, chapter", null,
        ).use { c ->
            val m = linkedMapOf<String, MutableMap<String, Int>>()
            val order = mapOf(
                "guwen" to 0, "lunyu" to 1, "sishu" to 2,
                "zhuangzi" to 3, "shiji" to 4, "shishuo" to 5,
            )
            while (c.moveToNext()) {
                val cat = c.getString(0)
                val ch = c.getString(1)
                m.getOrPut(cat) { linkedMapOf() }[ch] = c.getInt(2)
            }
            m.entries.sortedBy { order[it.key] ?: 9 }
                .associate { (cat, vol) ->
                    cat to vol.entries
                        .sortedWith(compareBy({ it.key.toVolumeKey().first }, { it.key.toVolumeKey().second }))
                        .associate { (ch, n) -> ch to n }
                }
        }
        cachedChapters = out
        return out
    }

    @Volatile
    private var cachedChapters: Map<String, Map<String, Int>>? = null

    /** "卷十二·明文" -> (0,12)；"为政篇" 等 -> (1,0)：先书类序，再卷序自然递增 */
    private fun String.toVolumeKey(): Pair<Int, Int> {
        val map = mapOf(
            "一" to 1, "二" to 2, "三" to 3, "四" to 4, "五" to 5,
            "六" to 6, "七" to 7, "八" to 8, "九" to 9, "十" to 10,
            "十一" to 11, "十二" to 12,
        )
        val match = Regex("卷([一二三四五六七八九十]+)").find(this)
        return if (match != null) 0 to (map[match.groupValues[1]] ?: 99) else 1 to 0
    }

    @Volatile
    private var cachedThemes: Map<String, Int>? = null

    fun tagCount(tag: String): Int {
        awaitData()
        return rdb().rawQuery(
            "SELECT count(*) FROM poems WHERE tags LIKE ?", arrayOf("%\"$tag\"%"),
        ).use { c -> c.moveToFirst(); c.getInt(0) }
    }

    /** 名句数（书架"名句"卡计数）：今日页同源，= famous_lines 行数 */
    fun famousCount(): Int {
        awaitData()
        return rdb().rawQuery("SELECT count(*) FROM famous_lines", null).use { c ->
            c.moveToFirst(); c.getInt(0)
        }
    }

    /** 名句分页流（种子序即名气序，1 章 = 300 条天然按诗分组；批1 书库"名句"卡） */
    fun famousLines(limit: Int, offset: Int): List<FamousLine> =
        rdb().rawQuery(
            "SELECT f.poem_id, f.line, p.title, IFNULL(a.dynasty,''), IFNULL(a.name,''), p.category " +
                "FROM famous_lines f JOIN poems p ON p.id = f.poem_id " +
                "LEFT JOIN authors a ON a.id = p.author_id ORDER BY f.id LIMIT ? OFFSET ?",
            arrayOf(limit.toString(), offset.toString()),
        ).use { c ->
            val out = mutableListOf<FamousLine>()
            while (c.moveToNext()) out += FamousLine(
                poemId = c.getInt(0),
                line = c.getString(1) ?: "",
                title = c.getString(2) ?: "",
                dynasty = c.getString(3) ?: "",
                author = c.getString(4) ?: "",
                category = c.getString(5) ?: "",
            )
            out
        }
}
