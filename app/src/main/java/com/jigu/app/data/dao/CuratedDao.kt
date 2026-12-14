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

    /**
     * D-080 名篇池 WHERE：权威选本标记（唐诗三百首 366 + 宋词三百首 280）
     * 或 名句表覆盖（379 条权威名句）。
     *
     * **为什么单独成池**：实测旧精选池 7,006 首里**汉魏占 78%**（南朝梁 1,566、晋 1,006），
     * 唐诗仅 5.6%、宋词 4.1%——用户随机 10 天有 8 天看到汉魏冷门诗，
     * 李白/杜甫/苏轼/辛弃疾偶尔出现但概率极低。
     * 名篇并集 947 首里 **唐 421 + 宋 313 = 77%**，正是用户要的「李杜苏辛」。
     */
    private val ANTHOLOGY_WHERE =
        "p.anthology != '' " +
            "OR EXISTS (SELECT 1 FROM famous_lines f WHERE f.poem_id = p.id)"

    /** 探索池基础范围：诗词域 + 汉魏等精选类目，排除古文（古文不整篇上今日页，D-011） */
    private val CURATED_WHERE_BASE =
        "p.category IN (" +
            Categories.sqlIn(Categories.POETRY_ALL) + "," +
            "'han_wei','qianjiashi','gushi19','gushiyuan'" +
            ")"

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

    // =======================================================================
    // D-080 三档池（用户 2026-12-14：个性化 + 名篇 + 多样性）
    // =======================================================================
    // 设计：按「日期决定档位」轮流，而不是每档都按天偏移——
    //   Day % 10 → 0..3 名篇(40%) / 4..7 情境(40%) / 8,9 探索(20%)
    // 这样同一天任何时刻打开都是同一首（与旧语义一致），且长期看各档比例稳定。
    // 个性化由「情境档」承担（题材偏好/心情/状态/关注诗人），名篇档与探索档不带偏好，
    // 避免偏好把名篇池也挤成单一题材（实测汉魏占 78% 就是无约束池的病）。

    @Volatile
    private var cachedAnthologyOrder: List<Int>? = null

    /** 名篇池顺序：固定种子洗牌 + 朝代连片修复（保证不会连着十首都是唐）。 */
    fun anthologyOrder(): List<Int> {
        awaitData()
        cachedAnthologyOrder?.let { return it }
        val seq = mutableListOf<Pair<Int, String>>()
        rdb().rawQuery(
            "SELECT p.id, IFNULL(p.era,'') FROM poems p WHERE $ANTHOLOGY_WHERE", null,
        ).use { c ->
            while (c.moveToNext()) seq.add(c.getInt(0) to c.getString(1))
        }
        seq.shuffle(java.util.Random(0x9E3779B9L))
        breakEraRuns(seq)
        val order = seq.map { it.first }
        cachedAnthologyOrder = order
        return order
    }

    fun anthologyCount(): Int = anthologyOrder().size

    fun anthologyAtOffset(offset: Int): Poem? {
        val order = anthologyOrder()
        if (order.isEmpty()) return null
        return poemById(order[Math.floorMod(offset, order.size)])
    }

    /** 名篇池内按题材筛（偏好命中时用，保留名篇序与指针语义）。 */
    fun anthologyThemeAtOffset(offset: Int, themes: List<String>): Poem? {
        if (themes.isEmpty()) return anthologyAtOffset(offset)
        awaitData()
        val hit = mutableSetOf<Int>()
        val marks = themes.joinToString(",") { "?" }
        rdb().rawQuery(
            "SELECT pt.poem_id FROM poem_theme pt JOIN themes t ON t.id = pt.theme_id " +
                "WHERE t.name IN ($marks)", themes.toTypedArray(),
        ).use { c ->
            while (c.moveToNext()) hit.add(c.getInt(0))
        }
        val order = anthologyOrder().filter { it in hit }
        if (order.isEmpty()) return anthologyAtOffset(offset)
        return poemById(order[Math.floorMod(offset, order.size)])
    }

    // ---------- 探索池：按朝代分层，解决「汉魏 78%」失衡 ----------

    @Volatile
    private var cachedExploreOrder: List<Int>? = null

    /** 每朝代抽样上限（名篇池之外的长尾，保证每个朝代都有机会出现） */
    private val EXPLORE_PER_ERA = 60

    /**
     * 探索池：全库诗词按朝代分层，每层最多 [EXPLORE_PER_ERA] 首。
     *
     * **为什么分层**：全库宋诗 275,462 首（65.9%）、唐诗 61,235（14.6%），
     * 若直接全库随机，仍会被宋诗淹没且容易推到极冷门的应酬诗。
     * 分层后每朝代等量 → 南朝梁/晋这类冷门朝代有固定配额，唐/宋为主要来源但不独占。
     *
     * 抽样用固定种子按 id 排序取前 N（可复现），再整体洗牌。
     */
    fun exploreOrder(): List<Int> {
        awaitData()
        cachedExploreOrder?.let { return it }
        val eras = mutableListOf<String>()
        rdb().rawQuery(
            "SELECT DISTINCT IFNULL(p.era,'') FROM poems p WHERE $CURATED_WHERE_BASE", null,
        ).use { c ->
            while (c.moveToNext()) eras.add(c.getString(0))
        }
        val picked = mutableListOf<Pair<Int, String>>()
        for (era in eras) {
            rdb().rawQuery(
                "SELECT p.id FROM poems p WHERE $CURATED_WHERE_BASE AND IFNULL(p.era,'') = ? " +
                    "ORDER BY p.id LIMIT ?",
                arrayOf(era, EXPLORE_PER_ERA.toString()),
            ).use { c ->
                while (c.moveToNext()) picked.add(c.getInt(0) to era)
            }
        }
        picked.shuffle(java.util.Random(0x85EBCA6BL))
        breakEraRuns(picked)
        val order = picked.map { it.first }
        cachedExploreOrder = order
        return order
    }

    /** 探索池基础范围：诗词域 + 汉魏等精选类目，排除古文（古文不整篇上今日页，D-011） */

    fun exploreCount(): Int = exploreOrder().size

    fun exploreAtOffset(offset: Int): Poem? {
        val order = exploreOrder()
        if (order.isEmpty()) return null
        return poemById(order[Math.floorMod(offset, order.size)])
    }
}
