package com.jigu.app.data.dao

import android.database.sqlite.SQLiteDatabase
import com.jigu.app.data.Categories
import com.jigu.app.data.PoemsDb
import com.jigu.app.data.PoemsDb.Author
import com.jigu.app.data.PoemsDb.FamousLine
import com.jigu.app.data.PoemsDb.Annotations
import com.jigu.app.data.PoemsDb.Poem

/**
 * 作品查询 DAO（D-064 从 PoemsDb 1,231 行中拆出，363 行）。
 *
 * 职责：按分类/体裁/标签/题材/词牌/章节取列表、名篇榜、搜索（FTS + LIKE 兜底）、相关推荐。
 * 模型类仍留在 PoemsDb（UI 层 33 处 `PoemsDb.Poem` 引用，抽出要改 9 个文件、收益低）。
 * PoemsDb 保留同名方法委托到此，对外 API 签名完全不变。
 */
class PoemDao(
    dbProvider: () -> SQLiteDatabase,
    awaitReady: () -> Unit = {},
) : BaseDao(dbProvider, awaitReady) {

    // ---------- SQL 骨架（从 PoemsDb companion 复制，DAO 自持避免跨类依赖）----------
    // ⚠️ 声明顺序：被引用的常量必须先声明（POEM_SELECT 依赖后三个）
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


    fun poemById(id: Int): Poem? = queryPoem(
        "$POEM_SELECT WHERE p.id = ?", arrayOf(id.toString()),
    )

    /** 赏析层（D-066）：一首诗的评点，按 kind 分组、seq 排序。
     *  D-105 起数据层只产出 comment（公版评点），notes 恒为空。 */
    fun annotationsFor(poemId: Int): Annotations {
        val rows = rdb().rawQuery(
            "SELECT kind, source, author, body FROM annotations WHERE poem_id = ? ORDER BY seq",
            arrayOf(poemId.toString()),
        ).use { c ->
            val out = mutableListOf<PoemsDb.Annotation>()
            while (c.moveToNext()) {
                out += PoemsDb.Annotation(
                    kind = c.getString(0),
                    source = c.getString(1) ?: "",
                    author = c.getString(2) ?: "",
                    body = c.getString(3) ?: "",
                )
            }
            out
        }
        return Annotations(
            notes = rows.filter { it.kind == "note" },
            comments = rows.filter { it.kind == "comment" },
        )
    }

    fun poemAtOffset(offset: Int): Poem? = queryPoem(
        "${POEM_SELECT}LIMIT 1 OFFSET ?", arrayOf(offset.toString()),
    )

    fun calendarPoemIds(kind: String, key: String): List<Int> =
        rdb().rawQuery(
            "SELECT poem_id FROM calendar_map WHERE kind = ? AND key = ? ORDER BY id",
            arrayOf(kind, key),
        ).use { c ->
            val out = mutableListOf<Int>()
            while (c.moveToNext()) out += c.getInt(0)
            out
        }

    fun listByCategory(category: String, limit: Int, offset: Int): List<Poem> = queryPoems(
        "$POEM_SELECT WHERE p.category = ? ORDER BY p.id LIMIT ? OFFSET ?",
        arrayOf(category, limit.toString(), offset.toString()),
    )

    /** 全藏类按热度名家优先（批7 书架"全唐诗/全宋诗/全宋词"卡；D-010"列表名家优先"落地） */
    fun listByCategoryPopular(category: String, limit: Int, offset: Int): List<Poem> = queryPoems(
        "$POEM_SELECT WHERE p.category = ? ORDER BY p.popularity DESC, p.id LIMIT ? OFFSET ?",
        arrayOf(category, limit.toString(), offset.toString()),
    )

    /** 名篇榜（D-031）：全库按搜索热度序（rank/ 四引擎之和回填；残卷/摘句题负热度沉底、
     *  短题热度弃用归 0——只取正热度，即"可信热度"排序）。 */
    fun listByPopularity(limit: Int, offset: Int): List<Poem> = queryPoems(
        "$POEM_SELECT WHERE p.popularity > 0 ORDER BY p.popularity DESC, p.id LIMIT ? OFFSET ?",
        arrayOf(limit.toString(), offset.toString()),
    )

    fun popularCount(): Int {
        awaitData()
        return rdb().rawQuery("SELECT COUNT(*) FROM poems WHERE popularity > 0", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    /** 古文观止出处书聚合（D-032"经史名段"）：观止 222 篇内藏 左传 34/战国策 14/史记 14/
     *  国语 11/礼记·檀弓 6/公羊 3/谷梁 2——按出处浮出水面；无出处者归"历代文集"。
     *  返回 [(出处书, 篇数)]，传世顺序优先（左传→战国策→…），其余按篇数序。 */
    fun guwenSourceCounts(): List<Pair<String, Int>> {
        awaitData()
        val raw = rdb().rawQuery(
            "SELECT IFNULL(NULLIF(section,''),'历代文集') AS src, count(*) FROM poems " +
                "WHERE category='guwen' GROUP BY src", null,
        ).use { c ->
            val m = mutableMapOf<String, Int>()
            while (c.moveToNext()) m[c.getString(0)] = c.getInt(1)
            m
        }
        val order = listOf("左传", "战国策", "史记", "国语", "礼记·檀弓", "公羊传", "谷梁传")
        return (order.mapNotNull { it to (raw[it] ?: 0) }.filter { it.second > 0 } +
            raw.entries.filter { it.key !in order }
                .sortedByDescending { it.value }.map { it.key to it.value })
    }

    /** 某出处书的观止篇目（D-032）：source="历代文集" 映射 section=''，按库序（原书卷次） */
    fun listByGuwenSection(source: String, limit: Int, offset: Int): List<Poem> {
        val sec = if (source == "历代文集") "" else source
        return queryPoems(
            "$POEM_SELECT WHERE p.category='guwen' AND IFNULL(p.section,'') = ? ORDER BY p.id LIMIT ? OFFSET ?",
            arrayOf(sec, limit.toString(), offset.toString()),
        )
    }

    /** 文体 13 类计数（批7 题材维"古文文体"块；范围=13 类已标注的散文类） */
    fun genreCounts(): Map<String, Int> {
        awaitData()
        val out = rdb().rawQuery(
            "SELECT genre, COUNT(*) FROM poems WHERE genre != '' " +
                "AND category IN ('guwen','laozi','zhuangzi','shiji') GROUP BY genre", null,
        ).use { c ->
            val m = mutableMapOf<String, Int>()
            while (c.moveToNext()) m[c.getString(0)] = c.getInt(1)
            m
        }
        return out
    }

    private val GENRE_CATS = "('guwen','laozi','zhuangzi','shiji')"

    /** 某诗的题材标签（批8 配画按题材匹配用） */
    fun themesFor(poemId: Int): List<String> = rdb().rawQuery(
        "SELECT t.name FROM poem_theme pt JOIN themes t ON t.id = pt.theme_id " +
            "WHERE pt.poem_id = ? ORDER BY t.id",
        arrayOf(poemId.toString()),
    ).use { c ->
        val out = mutableListOf<String>()
        while (c.moveToNext()) out += c.getString(0)
        out
    }

    fun listByGenre(genre: String, limit: Int, offset: Int): List<Poem> = queryPoems(
        "$POEM_SELECT WHERE p.genre = ? AND p.category IN $GENRE_CATS ORDER BY p.id LIMIT ? OFFSET ?",
        arrayOf(genre, limit.toString(), offset.toString()),
    )

    fun listByTag(tag: String, limit: Int, offset: Int): List<Poem> = queryPoems(
        "$POEM_SELECT WHERE p.tags LIKE ? ORDER BY p.id LIMIT ? OFFSET ?",
        arrayOf("%\"$tag\"%", limit.toString(), offset.toString()),
    )

    /** 体裁列表（全藏层大池）：名家优先（D-010/D-028），长尾自然沉底；书卷/书架卡列表保持编者 id 序 */
    fun listByType(type: String, limit: Int, offset: Int): List<Poem> = queryPoems(
        "$POEM_SELECT WHERE p.type = ? ORDER BY p.popularity DESC, p.id LIMIT ? OFFSET ?",
        arrayOf(type, limit.toString(), offset.toString()),
    )

    /** 题材列表：名家优先（D-010/D-028，与全藏卡 listByCategoryPopular 同口径） */
    fun listByTheme(theme: String, limit: Int, offset: Int): List<Poem> = queryPoems(
        "$POEM_SELECT JOIN poem_theme pt ON pt.poem_id = p.id " +
            "JOIN themes t ON t.id = pt.theme_id WHERE t.name = ? " +
            "ORDER BY p.popularity DESC, p.id LIMIT ? OFFSET ?",
        arrayOf(theme, limit.toString(), offset.toString()),
    )

    /** 词牌/曲牌索引（批3）：同一体裁下按调名分组计数，篇数降序。
     *  词的数据源自带 rhythmic；曲的曲牌由 title 解析回填（build.py it_yuanqu/批 2）。
     *  纳兰题形"牌名·题"亦在批 2 拆出。 */
    fun rhythmicCounts(type: String, limit: Int, offset: Int): List<Pair<String, Int>> =
        rdb().rawQuery(
            "SELECT rhythmic, COUNT(*) FROM poems WHERE type = ? AND rhythmic != '' " +
                "GROUP BY rhythmic ORDER BY 2 DESC, rhythmic LIMIT ? OFFSET ?",
            arrayOf(type, limit.toString(), offset.toString()),
        ).use { c ->
            val out = mutableListOf<Pair<String, Int>>()
            while (c.moveToNext()) out += c.getString(0) to c.getInt(1)
            out
        }

    /** 调名过滤（P1-12 词牌页筛选框）：1477 调长尾靠滚动难找，页内检索直达 */
    fun rhythmicCountsSearch(type: String, q: String, limit: Int = 100): List<Pair<String, Int>> =
        rdb().rawQuery(
            "SELECT rhythmic, COUNT(*) FROM poems WHERE type = ? AND rhythmic != '' AND rhythmic LIKE ? " +
                "GROUP BY rhythmic ORDER BY 2 DESC, rhythmic LIMIT ?",
            arrayOf(type, "%$q%", limit.toString()),
        ).use { c ->
            val out = mutableListOf<Pair<String, Int>>()
            while (c.moveToNext()) out += c.getString(0) to c.getInt(1)
            out
        }

    /** 同调列表：名家优先（D-010/D-028） */
    fun listByRhythmic(type: String, rhythmic: String, limit: Int, offset: Int): List<Poem> = queryPoems(
        "$POEM_SELECT WHERE p.type = ? AND p.rhythmic = ? ORDER BY p.popularity DESC, p.id LIMIT ? OFFSET ?",
        arrayOf(type, rhythmic, limit.toString(), offset.toString()),
    )

    /** 词/曲调名数（体裁维"词牌/曲牌"chip 计数单位=调，非篇——篇数在索引页内看） */
    fun rhythmicTypeCounts(): Map<String, Int> {
        awaitData()
        return rdb().rawQuery(
            "SELECT type, count(DISTINCT rhythmic) FROM poems " +
                "WHERE type IN ('词','曲') AND rhythmic != '' GROUP BY type", null,
        ).use { c ->
            val m = mutableMapOf<String, Int>()
            while (c.moveToNext()) m[c.getString(0)] = c.getInt(1)
            m
        }
    }

    fun listByChapter(chapter: String, limit: Int, offset: Int): List<Poem> = queryPoems(
        "$POEM_SELECT WHERE p.chapter = ? ORDER BY p.id LIMIT ? OFFSET ?",
        arrayOf(chapter, limit.toString(), offset.toString()),
    )

    fun listByGenres(categories: List<String>, limit: Int, offset: Int): List<Poem> {
        val marks = categories.joinToString(",") { "?" }
        return queryPoems(
            "$POEM_SELECT WHERE p.category IN ($marks) ORDER BY p.id LIMIT ? OFFSET ?",
            (categories + listOf(limit.toString(), offset.toString())).toTypedArray(),
        )
    }

    /** 搜索作者命中（D-043 R1）：搜"柳永"出作者卡，修"搜得到词搜不到人"。
     *  精确名 > 前缀 > 包含，再按作品量序；只出有作品的作者。 */
    fun searchAuthors(query: String, limit: Int = 3): List<Author> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return rdb().rawQuery(
            "SELECT $AUTHOR_COLUMNS FROM authors a LEFT JOIN poems p ON p.author_id = a.id " +
                "WHERE a.name LIKE ? GROUP BY a.id HAVING cnt > 0 " +
                "ORDER BY (a.name = ?) DESC, (a.name LIKE ? || '%') DESC, cnt DESC, a.name LIMIT ?",
            arrayOf("%$q%", q, q, limit.toString()),
        ).use { c ->
            val out = mutableListOf<Author>()
            while (c.moveToNext()) out += c.toAuthor()
            out
        }
    }

    /** 名句命中（D-043 R1）：搜名句行 → 原诗（UI 直达详情并高亮该句）。 */
    fun searchFamousLines(query: String, limit: Int = 8): List<FamousLine> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return rdb().rawQuery(
            "SELECT f.poem_id, f.line, p.title, IFNULL(a.dynasty,''), IFNULL(a.name,'佚名') " +
                "FROM famous_lines f JOIN poems p ON p.id = f.poem_id " +
                "LEFT JOIN authors a ON a.id = p.author_id " +
                "WHERE f.line LIKE ? " +
                "ORDER BY (f.line LIKE ? || '%') DESC, f.source = 'manual' DESC, length(f.line) LIMIT ?",
            arrayOf("%$q%", q, limit.toString()),
        ).use { c ->
            val out = mutableListOf<FamousLine>()
            while (c.moveToNext()) {
                out += FamousLine(
                    poemId = c.getInt(0), line = c.getString(1), title = c.getString(2) ?: "",
                    dynasty = c.getString(3) ?: "", author = c.getString(4) ?: "",
                )
            }
            out
        }
    }

    fun search(query: String, limit: Int = 30): List<Poem> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        // 抓四倍候选：去重（D-015）+ 名气重排后结果不偏少
        val fetch = limit * 4
        // D-058：FTS5(unicode61) 索引 title + author_name。
        // 取消 q.length >= 3 门槛——unicode61 支持 2 字中文词（「柳永」「高启」），
        // 这正是旧 trigram 的致命限制（trigram 需 3 字，2 字人名永 0 命中）。
        val raw = runCatching {
            queryPoems(
                "SELECT $CORE_COLUMNS, $IMAGERY_SUB AS imagery, $FAMOUS_SUB AS famous_line " +
                    "FROM poems_fts JOIN poems p ON p.id = poems_fts.rowid " +
                    "LEFT JOIN authors a ON a.id = p.author_id " +
                    "WHERE poems_fts MATCH ? LIMIT ?",
                arrayOf(ftsQuery(q), fetch.toString()),
            )
        }.getOrDefault(emptyList())
            // 正文片段命中（FTS 不索引正文，靠 famous_lines 名句表 + LIKE 兜底）
            .let { base ->
                if (base.size >= limit) base
                else base + searchByLike(q, fetch, exclude = base.mapTo(HashSet()) { it.id })
            }
        // 匹配度×名气混合排序（D-043 R1）：题名/词牌/作者/名句命中升权，popularity 归一封顶
        return dedupeSearchResults(raw)
            .sortedWith(
                compareByDescending<Poem> { searchScore(it, q) }
                    .thenComparator { a, b -> compareSearchRank(a, b) },
            )
            .take(limit)
    }

    /** FTS5 查询串：加引号做短语匹配；转义内部双引号防语法错。 */
    private fun ftsQuery(q: String): String = "\"" + q.replace("\"", "\"\"") + "\""

    /** 搜索得分（匹配度 × 名气）：题名 10000 / 词牌 6000 / 作者 8000 / 名句 3000，
     *  popularity（3~5,000,000）归一为 0..40 的名气加分。 */
    private fun searchScore(p: Poem, q: String): Long {
        var s = 0L
        if (p.title.contains(q)) s += 10000
        if (p.rhythmic.contains(q)) s += 6000
        if (p.author.contains(q)) s += 8000
        if (p.famousLine.isNotBlank() && p.famousLine.contains(q)) s += 3000
        s += (p.popularity.coerceAtMost(5_000_000L) / 125_000L)  // 0..40
        return s
    }

    /** 陈列层（书架/选本与名句收录的类），同名同文时优先保留（D-015） */
    private val CURATED_CATS =
        setOf("shijing", "chuci", "qing_ci", "youmengying", "lunyu", "sishu", "han_wei",
            "qianjiashi", "wudai_ci", "guwen", "laozi", "gushi19",
            "zhuangzi", "shishuo", "shiji", "mengxue")

    /** 保留优先序：家塾课本 > 陈列层 > 题短者 > id 小者 */
    private fun compareSearchRank(a: Poem, b: Poem): Int {
        val ac = if (a.tags.contains("唐诗三百首")) 0 else 1
        val bc = if (b.tags.contains("唐诗三百首")) 0 else 1
        if (ac != bc) return ac - bc
        val al = if (a.category in CURATED_CATS) 0 else 1
        val bl = if (b.category in CURATED_CATS) 0 else 1
        if (al != bl) return al - bl
        if (a.title.length != b.title.length) return a.title.length - b.title.length
        return a.id - b.id
    }

    /** 同作者 + 同正文视为同篇（跨越全唐诗/杂曲歌辞等异名行），胜者优先保留（D-015） */
    private fun dedupeSearchResults(list: List<Poem>): List<Poem> {
        val best = HashMap<String, Poem>()
        for (p in list) {
            val key = p.author + "|" + p.body.replace(Regex("\\s"), "")
            val prev = best[key]
            if (prev == null || compareSearchRank(p, prev) < 0) best[key] = p
        }
        val out = mutableListOf<Poem>()
        val done = HashSet<String>()
        for (p in list) {
            val key = p.author + "|" + p.body.replace(Regex("\\s"), "")
            if (done.add(key)) best[key]?.let { out += it }
        }
        return out
    }

    /** 正文/题名/作者 LIKE 兜底（D-058 起也搜作者名）：
     *  FTS 只索引 title+author，正文片段靠这里；排除已由 FTS 命中的 id 防重复。 */
    private fun searchByLike(q: String, limit: Int, exclude: Set<Int> = emptySet()): List<Poem> {
        val rows = queryPoems(
            "$POEM_SELECT WHERE p.paragraphs LIKE ? OR p.title LIKE ? OR a.name LIKE ? LIMIT ?",
            arrayOf("%$q%", "%$q%", "%$q%", limit.toString()),
        )
        return if (exclude.isEmpty()) rows else rows.filterNot { it.id in exclude }
    }

    /**
     * 相关诗词（D-086 重写）。
     *
     * **旧实现的问题**（实测 8 个样本全部踩中）：
     *  1. **同作者 +3 压倒一切**：李白 1,318 首里只有 55 首是名篇，但旧算法按
     *     `popularity` 取同作者前 12 首 → 推荐出《上之回》《君马黄》《入朝曲》
     *     这类冷门应酬诗。
     *  2. **8 个样本的推荐结果 100% 都是同一作者**，读李白还想看别的诗人，做不到。
     *  3. **不排重**：读《登鹳雀楼》会推荐它自己（qianjiashi 分类的另一个 id）。
     *  4. **名篇标记 anthology 完全没用上**（632 首权威选本）。
     *
     * **新设计（三层，语义清晰）**：
     *  - **层 1 同一诗人的名篇**（最多 2 首）：读者读完李白，最想看李白还有什么好诗。
     *    但**只用名篇池**（anthology/famous），不用 popularity——后者是搜索热度，不可靠。
     *  - **层 2 同题材/同意象的佳篇**（最多 3 首）：**跨作者**，优先名篇池。
     *    如《静夜思》(月+思乡) → 杜甫《月夜忆舍弟》、韦庄《章台夜思》。
     *  - **层 3 同时代/同体裁补足**（最多 1~2 首）：优先名篇池。
     *
     * **硬保证**：去重（按归一化标题+作者，防同诗不同分类）、排除自身、
     *    名篇优先、层次交错（不会 6 首全是同一个作者）。
     */
    fun related(poem: Poem, limit: Int = 6): List<Poem> {
        val picked = mutableListOf<Poem>()
        val seen = mutableSetOf<String>()      // 归一化「作者|标题」去重
        val seenIds = mutableSetOf<Int>()
        seenIds.add(poem.id)
        seen.add(dedupeKey(poem.author, poem.title))

        fun tryAdd(p: Poem): Boolean {
            if (p.id in seenIds) return false
            val k = dedupeKey(p.author, p.title)
            if (k in seen) return false
            seenIds.add(p.id)
            seen.add(k)
            picked.add(p)
            return true
        }

        // 名篇条件（与 CuratedDao.ANTHOLOGY_WHERE 同口径，但这里独立写以免循环依赖）
        val isGood = "IFNULL(p.type,'') != 'nonlit' AND (" +
            "p.anthology != '' OR EXISTS (SELECT 1 FROM famous_lines f WHERE f.poem_id = p.id))"

        // ---------- 层 1：同一诗人的名篇（最多 2 首）----------
        // ⚠️ D-086a：排序不用 popularity（搜索热度不可靠，6,911 首卡上限）；
        // 且**收紧到 anthology 名篇**——实测只要求 $isGood 时名篇占比仅 40%
        // （因为名句仅 379 条，覆盖不到大多数名篇）。
        if (poem.author.isNotBlank() && poem.author !in setOf("佚名", "无名氏")) {
            queryPoems(
                "$POEM_SELECT WHERE p.id != ? AND p.anthology != '' " +
                    "AND IFNULL(p.type,'') != 'nonlit' AND p.author_id IN " +
                    "(SELECT author_id FROM poems WHERE id = ?) AND p.author_id != 0 " +
                    "ORDER BY ($FAMOUS_SUB IS NULL), (p.id * 2654435761) % 1000000 LIMIT 8",
                arrayOf(poem.id.toString(), poem.id.toString()),
            ).forEach { if (picked.size < 2) tryAdd(it) }
        }

        // ---------- 层 2：同题材的佳篇（跨作者，最多 3 首）----------
        // ⚠️ D-086a 修正：这一层实测名篇占比只有 17%（L1 40% / L2b 100%），
        // 因为它只要求 `$isGood`（名篇或名句），但名句仅 379 条覆盖不够，
        // 散列排序会筛出大量「有名句但不是名篇」的次一级作品。
        // → 收紧为**只选题材匹配的名篇**（anthology 标记 632 首），名句不再单独放宽。
        val themeCandidates = mutableListOf<Poem>()
        runCatching {
            queryPoems(
                "$POEM_SELECT WHERE p.id != ? AND p.anthology != '' " +
                    "AND IFNULL(p.type,'') != 'nonlit' AND EXISTS (" +
                    "SELECT 1 FROM poem_theme pt JOIN themes t ON t.id = pt.theme_id " +
                    "WHERE pt.poem_id = p.id AND t.name IN (" +
                    "SELECT t2.name FROM poem_theme pt2 JOIN themes t2 ON t2.id = pt2.theme_id " +
                    "WHERE pt2.poem_id = ?)) " +
                    // 名句优先，其余按稳定散列（不用不可靠的 popularity）
                    "ORDER BY ($FAMOUS_SUB IS NULL), (p.id * 2654435761) % 1000000 LIMIT 16",
                arrayOf(poem.id.toString(), poem.id.toString()),
            )
        }.onSuccess { themeCandidates.addAll(it) }
        themeCandidates.forEach { if (picked.size < 5) tryAdd(it) }

        // 意象兜底（题材不足时）
        // ⚠️ D-086 修正：意象匹配要**排除「意象过密」的诗**——实测王维《老将行》、
        // 《横吹曲辞·出塞》这类意象标注 7~9 项的诗会变成「万能匹配项」，
        // 同时出现在静夜思/枫桥夜泊/登鹳雀楼的推荐里，语义上毫无关系。
        // 判据：共享意象数 ≥ 2 且 目标诗意象总数 ≤ 6（正常诗 2~5 项）。
        if (poem.imagery.isNotEmpty() && picked.size < 5) {
            val marks = poem.imagery.joinToString(",") { "?" }
            queryPoems(
                "SELECT DISTINCT $CORE_COLUMNS, $IMAGERY_SUB AS imagery, $FAMOUS_SUB AS famous_line " +
                    "FROM poems p LEFT JOIN authors a ON a.id = p.author_id " +
                    "JOIN poem_imagery pi ON pi.poem_id = p.id " +
                    "JOIN imagery i ON i.id = pi.imagery_id " +
                    "WHERE i.name IN ($marks) AND p.id != ? AND $isGood " +
                    // 意象密度惩罚：只取意象数 ≤6 的诗，避免「标签多的万能匹配项」
                    "AND (SELECT COUNT(*) FROM poem_imagery pi2 WHERE pi2.poem_id = p.id) <= 6 " +
                    "ORDER BY p.popularity DESC, p.id LIMIT 20",
                (poem.imagery + listOf(poem.id.toString())).toTypedArray(),
            ).forEach { cand ->
                // 要求至少共享 2 个意象（只共享「月」太宽泛，会把所有写月诗都拉进来）
                if (picked.size < 5 && cand.imagery.count { it in poem.imagery } >= 2) {
                    tryAdd(cand)
                }
            }
        }

        // ---------- 层 2c：意象稀有度修正（D-086a）----------
        // 实测批量验证发现新的「万能匹配项」：张乔《书边事》在 12 首样本里出现 7 次。
        // 根因不是意象密度（它只有 5 项），而是**意象太大众**——
        // 「风」覆盖 13.7 万首、「春」8.3 万首，任何写春秋风楼的诗都能匹配上。
        // 而 popularity 又是搜索热度（不可靠），三者叠加就锁死在同几首上。
        //
        // 修正：优先选**共享意象稀有度高**的候选——用「共享意象的词频倒数和」排序。
        // 例：共享「边塞」(3.5万) 比 共享「风」(13.7万) 更有区分度。
        if (poem.imagery.isNotEmpty() && picked.size < limit) {
            val marks = poem.imagery.joinToString(",") { "?" }
            val rare = queryPoems(
                "SELECT DISTINCT $CORE_COLUMNS, $IMAGERY_SUB AS imagery, $FAMOUS_SUB AS famous_line " +
                    "FROM poems p LEFT JOIN authors a ON a.id = p.author_id " +
                    "JOIN poem_imagery pi ON pi.poem_id = p.id " +
                    "JOIN imagery i ON i.id = pi.imagery_id " +
                    "WHERE i.name IN ($marks) AND p.id != ? AND $isGood " +
                    "AND (SELECT COUNT(*) FROM poem_imagery pi2 WHERE pi2.poem_id = p.id) <= 6 " +
                    "LIMIT 60",
                (poem.imagery + listOf(poem.id.toString())).toTypedArray(),
            )
            // 按「共享意象稀有度」降序（词频越小越稀有）
            val freq = imageryFrequency(poem.imagery)
            rare.filter { it.imagery.count { g -> g in poem.imagery } >= 2 }
                .sortedByDescending { cand ->
                    cand.imagery.filter { it in poem.imagery }
                        .sumOf { g -> 1_000_000L / (freq[g] ?: 1L) }
                }
                .forEach { if (picked.size < limit) tryAdd(it) }
        }

        // ---------- 层 3：同体裁/同分类的佳篇（最多补到 limit）----------
        // ⚠️ D-086 修正：这一层**必须排除「意象过密」的诗**——
        // 实测王维《老将行》有 9 项意象（雪/云/山/柳/兰/燕/马/酒/边塞），
        // 会同时被静夜思、枫桥夜泊、登鹳雀楼、念奴娇的「同体裁」层选入，
        // 造成「万能匹配项」污染。正常诗 2~5 项，>6 项说明标签过密、语义不聚焦。
        //
        // ⚠️ D-086a：排序**不能只按 popularity**——它是搜索热度，不可靠
        // （实测 6,911 首卡 500 万上限无法区分）。改为随机打散 + 名气微调，
        // 保证同样的诗不会在每个人的推荐里反复出现同一批。
        if (picked.size < limit) {
            queryPoems(
                "$POEM_SELECT WHERE p.id != ? AND $isGood AND " +
                    "(p.type = ? OR p.category = ?) " +
                    "AND (SELECT COUNT(*) FROM poem_imagery pi2 WHERE pi2.poem_id = p.id) <= 6 " +
                    "ORDER BY (p.id * 2654435761) % 1000000, p.id LIMIT 12",
                arrayOf(poem.id.toString(), poem.type, poem.category),
            ).forEach { if (picked.size < limit) tryAdd(it) }
        }

        // ---------- 兜底：全库精选（极少数冷门且无关联的情况）----------
        if (picked.isEmpty()) {
            queryPoems(
                "$POEM_SELECT WHERE p.id != ? AND $isGood ORDER BY p.popularity DESC LIMIT ?",
                arrayOf(poem.id.toString(), limit.toString()),
            ).forEach { if (picked.size < limit) tryAdd(it) }
        }
        return picked.take(limit)
    }

    /** 去重键：作者|标题（归一化），防「同诗不同分类」重复出现（如登鹳雀楼 tang/qianjiashi 两版）。 */
    private fun dedupeKey(author: String, title: String): String {
        fun norm(s: String) = s.replace(Regex("[\\s·・,，.。、；：！？（）()《》〈〉\\[\\]【】「」『』“”‘’\\-—…]"), "")
        return norm(author.orEmpty()) + "|" + norm(title.orEmpty())
    }

    /** 意象词频缓存（D-086a）：{意象名: 覆盖诗数}。用于稀有度加权，避免大众意象反复命中。 */
    @Volatile
    private var imageryFreqCache: Map<String, Long>? = null

    private fun imageryFrequency(names: List<String>): Map<String, Long> {
        imageryFreqCache?.let { return it }
        val map = mutableMapOf<String, Long>()
        runCatching {
            rdb().rawQuery(
                "SELECT i.name, COUNT(*) FROM poem_imagery pi " +
                    "JOIN imagery i ON i.id = pi.imagery_id GROUP BY i.name", null,
            ).use { c ->
                while (c.moveToNext()) map[c.getString(0)] = c.getLong(1)
            }
        }
        imageryFreqCache = map
        return map
    }
}
