package com.jigu.app.data.dao

import android.database.sqlite.SQLiteDatabase
import com.jigu.app.data.Categories
import com.jigu.app.data.PoemsDb
import com.jigu.app.data.PoemsDb.Poem
import com.jigu.app.data.breakEraRuns

/**
 * 精选池 DAO（D-018 / D-030 / D-043 R3，D-064 从 PoemsDb 拆出，69 行）。
 *
 * 日推「普通日子」的候选池：固定种子洗牌 + 同时代连片修复（breakEraRuns，
 * 修「连续十天全是清」的旧病）；支持题材偏好池与关注诗人轻加权池。
 *
 * @param poemById 按 id 取诗（委托回 PoemDao，避免 DAO 间硬依赖）
 */
class CuratedDao(
    dbProvider: () -> SQLiteDatabase,
    awaitReady: () -> Unit = {},
    private val poemById: (Int) -> Poem?,
) : BaseDao(dbProvider, awaitReady) {

    private val CURATED_WHERE =
        "category IN ${Categories.sqlInParen(Categories.CURATED_CATS)} " +
            "OR tags LIKE '%\"唐诗三百首\"%' " +
            "OR tags LIKE '%\"宋词三百首\"%' " +
            "OR EXISTS (SELECT 1 FROM famous_lines f WHERE f.poem_id = p.id)"

    // POEM_SELECT 从 PoemDao 复制（精选池的关注加权查询要用）
    private val CORE_COLUMNS =
        "p.id, p.category, p.title, IFNULL(a.name,'佚名') AS author, IFNULL(a.brief,'') AS brief, " +
            "p.rhythmic, p.chapter, p.section, p.paragraphs, p.tags, p.notes, " +
            "IFNULL(a.dynasty,'') AS dynasty, p.type AS type, p.era AS era, p.genre AS genre, " +
            "p.popularity AS popularity"
    private val IMAGERY_SUB =
        "(SELECT GROUP_CONCAT(i.name, '、') FROM poem_imagery pi " +
            "JOIN imagery i ON i.id = pi.imagery_id WHERE pi.poem_id = p.id)"
    private val FAMOUS_SUB =
        "(SELECT f.line FROM famous_lines f WHERE f.poem_id = p.id)"
    private val POEM_SELECT =
        "SELECT $CORE_COLUMNS, $IMAGERY_SUB AS imagery, $FAMOUS_SUB AS famous_line FROM poems p " +
            "LEFT JOIN authors a ON a.id = p.author_id "


    @Volatile
    private var cachedCuratedOrder: List<Int>? = null

    /**
     * 精选池日推顺序：固定种子整体洗牌 + 同时代连片修复。
     * 旧实现 LIMIT/OFFSET 无 ORDER BY，轮转指针按 rowid 爬数据源连片
     * （「清」477 首一片，连续十天/换一首十次全是清）。洗牌序确定可复现，
     * 进程内与跨重开一致；PoemOfDay 与「换一首」的 (day+顺位) 指针语义不变。
     */
    private fun curatedOrder(): List<Int> {
        awaitData()
        cachedCuratedOrder?.let { return it }
        val seq = mutableListOf<Pair<Int, String>>()
        rdb().rawQuery("SELECT id, IFNULL(era,'') FROM poems p WHERE $CURATED_WHERE", null).use { c ->
            while (c.moveToNext()) seq.add(c.getInt(0) to c.getString(1))
        }
        seq.shuffle(java.util.Random(0x4A1C55L))
        breakEraRuns(seq)
        val order = seq.map { it.first }
        cachedCuratedOrder = order
        return order
    }

    fun curatedCount(): Int = curatedOrder().size

    fun curatedAtOffset(offset: Int): Poem? {
        val order = curatedOrder()
        if (order.isEmpty()) return null
        return poemById(order[Math.floorMod(offset, order.size)])
    }

    /** 偏好题材池（D-030「今日诗偏好」）：精选池序内筛出命中题材的作品——
     *  保留洗牌/连片修复后的顺位，(day+顺位) 指针语义与全池一致；themes 空即全池。 */
    fun curatedThemeOrder(themes: List<String>): List<Int> {
        if (themes.isEmpty()) return curatedOrder()
        awaitData()
        val hit = mutableSetOf<Int>()
        val marks = themes.joinToString(",") { "?" }
        rdb().rawQuery(
            "SELECT pt.poem_id FROM poem_theme pt JOIN themes t ON t.id = pt.theme_id " +
                "WHERE t.name IN ($marks)", themes.toTypedArray(),
        ).use { c ->
            while (c.moveToNext()) hit.add(c.getInt(0))
        }
        return curatedOrder().filter { it in hit }
    }

    fun curatedThemeCount(themes: List<String>): Int = curatedThemeOrder(themes).size

    /** 关注诗人精选池（D-043 R3 轻加权）：关注作者 ∩ 精选条件，名气序取头部。 */
    fun curatedByFollowed(authorIds: Set<Int>): List<Poem> {
        if (authorIds.isEmpty()) return emptyList()
        awaitData()
        val marks = authorIds.joinToString(",") { "?" }
        return queryPoems(
            "$POEM_SELECT WHERE p.author_id IN ($marks) AND ($CURATED_WHERE) " +
                "ORDER BY p.popularity DESC LIMIT 200",
            authorIds.map { it.toString() }.toTypedArray(),
        )
    }

    fun curatedThemeAtOffset(offset: Int, themes: List<String>): Poem? {
        val order = curatedThemeOrder(themes)
        if (order.isEmpty()) return null
        return poemById(order[Math.floorMod(offset, order.size)])
    }
}
