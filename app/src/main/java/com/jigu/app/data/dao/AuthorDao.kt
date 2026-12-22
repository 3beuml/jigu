package com.jigu.app.data.dao

import android.database.sqlite.SQLiteDatabase
import com.jigu.app.data.Categories
import com.jigu.app.data.PoemsDb
import com.jigu.app.data.PoemsDb.Author
import com.jigu.app.data.PoemsDb.Poem

/**
 * 作者查询 DAO（D-043 / D-064 从 PoemsDb 拆出，88 行）。
 *
 * 职责：按朝代/域（诗/词/古文）索引作者、作者详情、作者作品分页、
 * 诗人主页体裁 chips。域清单来自 Categories（D-060 集中）。
 */
class AuthorDao(
    dbProvider: () -> SQLiteDatabase,
    awaitReady: () -> Unit = {},
) : BaseDao(dbProvider, awaitReady) {

    private val POEM_CATS = Categories.POEM_CATS_SQL
    private val CI_CATS = Categories.CI_CATS_SQL
    private val WEN_CATS = Categories.WEN_CATS_SQL
    private val POETRY_ALL_CATS = Categories.POETRY_ALL_SQL

    private val CORE_COLUMNS =
        "p.id, p.category, p.title, IFNULL(a.name,'佚名') AS author, IFNULL(a.brief,'') AS brief, " +
            "p.rhythmic, p.chapter, p.section, p.paragraphs, p.tags, p.notes, " +
            "IFNULL(a.dynasty,'') AS dynasty, p.type AS type, p.era AS era, p.genre AS genre, " +
            "p.popularity AS popularity, p.author_id AS author_id"
    private val IMAGERY_SUB =
        "(SELECT GROUP_CONCAT(i.name, '、') FROM poem_imagery pi " +
            "JOIN imagery i ON i.id = pi.imagery_id WHERE pi.poem_id = p.id)"
    private val FAMOUS_SUB =
        "(SELECT f.line FROM famous_lines f WHERE f.poem_id = p.id)"
    private val POEM_SELECT =
        "SELECT $CORE_COLUMNS, $IMAGERY_SUB AS imagery, $FAMOUS_SUB AS famous_line FROM poems p " +
            "LEFT JOIN authors a ON a.id = p.author_id "
    private val AUTHOR_COLUMNS =
        "a.id, a.name, a.dynasty, a.brief, a.birth_year, a.death_year, count(p.id) AS cnt"

    /** 朝代时序（D-043）：作者索引排序用——先秦→汉→魏晋→南北朝→隋→唐→五代→宋→金元→元→明→清 */
    private val ERA_RANK_SQL =
        """CASE a.dynasty
            WHEN '先秦' THEN 0 WHEN '春秋' THEN 0 WHEN '楚' THEN 0 WHEN '战国' THEN 0
            WHEN '西汉' THEN 1 WHEN '汉' THEN 1 WHEN '后汉' THEN 1
            WHEN '魏' THEN 2 WHEN '魏晋' THEN 2 WHEN '晋' THEN 2
            WHEN '南北朝' THEN 3 WHEN '梁' THEN 3 WHEN '陈' THEN 3 WHEN '齐' THEN 3 WHEN '北周' THEN 3 WHEN '北齐' THEN 3
            WHEN '隋' THEN 4
            WHEN '唐' THEN 5 WHEN '唐五代' THEN 5
            WHEN '五代' THEN 6
            WHEN '宋' THEN 7
            WHEN '金元' THEN 8
            WHEN '元' THEN 9
            WHEN '明' THEN 10
            WHEN '清' THEN 11
            ELSE 12 END"""


    fun authorsByEra(era: String, limit: Int, offset: Int): List<Author> =
        rdb().rawQuery(
            "SELECT $AUTHOR_COLUMNS FROM authors a LEFT JOIN poems p ON p.author_id = a.id " +
                "WHERE a.dynasty = ? GROUP BY a.id " +
                "ORDER BY (a.birth_year IS NULL) ASC, a.birth_year ASC, cnt DESC, a.name ASC " +
                "LIMIT ? OFFSET ?",
            arrayOf(era, limit.toString(), offset.toString()),
        ).use { c ->
            val out = mutableListOf<Author>()
            while (c.moveToNext()) out += c.toAuthor()
            out
        }

    /** 作者索引（批7"作者"维直出）；kind: all | poet(有诗) | ci(有词曲) | wen(有文)，按该体裁作品量序。
     *  D-028 修订：原"词人=纯词人、古文大家=纯文作者"把苏轼/欧阳修/韩愈这类诗词文多栖大家
     *  挡在对应分组外（"词人"搜不到苏轼、"古文大家"没有唐宋八大家）；改为"有该体裁作品即入组"。
     *  D-030 修订：wenCats 补 youmengying（幽梦影漏出"文家"组）；ciCats 补 yuan_qu（元曲名家
     *  入"词曲"组，分组名同步）。
     *  体裁 tab 排除无名氏/佚名/空名防霸榜（全宋词无名氏 1568 首会压过辛弃疾）；"全部"保留。 */
    fun authorIndex(kind: String, limit: Int, offset: Int): List<Author> {
        // D-043 逻辑修正（用户批"古文栏出现诗歌作者/作者顺序乱没逻辑"）：
        // ① kind 决定作品域——计数/过滤/展示全用域内口径（分栏后"全部"不再跨域）；
        // ② 排序改朝代时序（先秦→清）+ 域内作品量，替代混朝代的纯作品量序。
        val sumExpr = when (kind) {
            "poet" -> "SUM(CASE WHEN p.category IN $POEM_CATS THEN 1 ELSE 0 END)"
            "ci" -> "SUM(CASE WHEN p.category IN $CI_CATS THEN 1 ELSE 0 END)"
            "wen" -> "SUM(CASE WHEN p.category IN $WEN_CATS THEN 1 ELSE 0 END)"
            "poetry" -> "SUM(CASE WHEN p.category IN $POETRY_ALL_CATS THEN 1 ELSE 0 END)"
            else -> "COUNT(p.id)"  // "any"：全分类（朝代页等场景）
        }
        val having = if (kind == "any") ""
        else "HAVING cnt > 0 AND a.name NOT IN ('', '无名氏', '佚名')"
        return rdb().rawQuery(
            "SELECT a.id, a.name, a.dynasty, a.brief, a.birth_year, a.death_year, $sumExpr AS cnt " +
                "FROM authors a LEFT JOIN poems p ON p.author_id = a.id " +
                "GROUP BY a.id $having " +
                "ORDER BY $ERA_RANK_SQL ASC, cnt DESC, a.name ASC LIMIT ? OFFSET ?",
            arrayOf(limit.toString(), offset.toString()),
        ).use { c ->
            val out = mutableListOf<Author>()
            while (c.moveToNext()) out += c.toAuthor()
            out
        }
    }

    fun authorById(id: Int): Author? =
        rdb().rawQuery(
            "SELECT $AUTHOR_COLUMNS FROM authors a LEFT JOIN poems p ON p.author_id = a.id " +
                "WHERE a.id = ? GROUP BY a.id",
            arrayOf(id.toString()),
        ).use { c -> if (c.moveToFirst()) c.toAuthor() else null }

    fun poemsByAuthor(
        authorId: Int, limit: Int, offset: Int,
        type: String? = null, excludeIds: Collection<Int> = emptyList(),
    ): List<Poem> {
        val where = buildString {
            append("p.author_id = ?")
            if (type != null) append(" AND p.type = ?")
            if (excludeIds.isNotEmpty()) append(" AND p.id NOT IN (${excludeIds.joinToString(",")})")
        }
        val args = mutableListOf(authorId.toString())
        type?.let { args += it }
        args += listOf(limit.toString(), offset.toString())
        return queryPoems("$POEM_SELECT WHERE $where ORDER BY p.id LIMIT ? OFFSET ?", args.toTypedArray())
    }

    /** 诗人主页名篇置顶（D-043 R2）：名句命中优先（雨霖铃级），名气次之。 */
    fun poemsByAuthorTop(authorId: Int, limit: Int = 6): List<Poem> = queryPoems(
        "$POEM_SELECT WHERE p.author_id = ? AND (p.popularity > 0 " +
            "OR EXISTS (SELECT 1 FROM famous_lines f WHERE f.poem_id = p.id)) " +
            "ORDER BY EXISTS (SELECT 1 FROM famous_lines f WHERE f.poem_id = p.id) DESC, " +
            "p.popularity DESC LIMIT ?",
        arrayOf(authorId.toString(), limit.toString()),
    )

    /** 诗人主页体裁筛选 chips：type -> 作品数。 */
    fun authorTypeCounts(authorId: Int): Map<String, Int> = rdb().rawQuery(
        "SELECT p.type, count(*) FROM poems p WHERE p.author_id = ? GROUP BY p.type ORDER BY count(*) DESC",
        arrayOf(authorId.toString()),
    ).use { c ->
        val m = linkedMapOf<String, Int>()
        while (c.moveToNext()) m[c.getString(0)] = c.getInt(1)
        m
    }
}
