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

    /**
     * 情境档 WHERE（D-080 调整）：
     *
     * 原口径只有 `CURATED_CATS`（诗经/楚辞/论语/四书/汉魏/千家诗/古诗十九首），
     * 其中**汉魏 5,462 首占 78%**——模拟 60 天发现情境档仍在推
     * 「梁昭明太子萧统《东斋听讲诗》」这类冷门诗，因为池子本身就失衡。
     *
     * 调整：**并入名篇池**（选本 + 名句），并把汉魏裁到「有名气者」，
     * 让情境档也以名家名作为主，只是按题材/心情/关注做个性化筛选。
     *   - 名篇池 947 首：全部纳入（选本 + 名句）
     *   - 汉魏：只留 popularity > 0 或 有作者名字的（排除「无名氏」宗教歌辞）
     *   - 诗经/楚辞/千家诗/古诗十九首：整类保留（都是经典）
     */
    /**
     * D-081 非文学内容排除条件（必须加进所有选诗池）。
     *
     * **为什么必须**：实测全库混入 **1,451 条唐代兵书《兵要望江南》**（易静著，
     * 讲占卜/用兵/医方），占 `tang_ci` 分类 **82%**。模拟推送时连续推出
     * 「《其二》统军帅。不可比盐梅」「《医方第二十九》」这类非诗内容。
     * 构建期已标 `type='nonlit'`，选诗池在此排除（搜索/书架仍可见，不删数据）。
     */
    private val NOT_NONLIT = "IFNULL(p.type,'') != 'nonlit'"

    /** 情境档里「整类保留」的经典小类（体量小、质量稳） */
    private val CURATED_CLASSICS = setOf(
        Categories.SHIJING, Categories.CHUCI, Categories.LUNYU,
        Categories.SISHU, Categories.QIANJIASHI, Categories.GUSHI19,
    )

    /**
     * 情境档（个性化主力，占今日推送 35%）。
     *
     * **D-096 修正**：此前实测该池 **汉魏占 80.2%、名篇率仅 9.3%、无名氏 22.9%**——
     * 因为 `CURATED_CATS` 里含 `han_wei`，把 **5,462 首汉魏诗整类**放了进来。
     * 结果情境档推出「孔德绍《登白马山护明寺诗》」「伍辑之《春芳诗》」这类冷门诗，
     * **等于用户最初抱怨的「汉魏霸屏」问题在情境档完全没解决**。
     *
     * 调整：**汉魏不再整类纳入**，只保留其中「有名篇标记/有名句或有具名作者且有名气」的作品。
     * 其余 6 类（诗经/楚辞/论语/四书/千家诗/古诗十九首）保留——它们是经典，体量也小。
     */
    private val CURATED_WHERE =
        "(p.anthology != '' " +
            "OR EXISTS (SELECT 1 FROM famous_lines f WHERE f.poem_id = p.id) " +
            // 经典小类整类保留（诗经 305 / 楚辞 65 / 千家诗 226 / 古诗十九首 19 等，共约 650 首）
            "OR p.category IN (${Categories.sqlIn(CURATED_CLASSICS)}) " +
            // 汉魏：只留有名气且有具名作者的（排除 5,462 首整类涌入 + 无名氏歌辞）
            "OR (p.category = 'han_wei' " +
            "    AND p.popularity > 0 " +
            "    AND IFNULL(a.name,'') NOT IN ('', '无名氏', '佚名'))" +
            ") AND $NOT_NONLIT AND p.category IN (" +
            Categories.sqlIn(Categories.POETRY_PICK) + ",'han_wei','qianjiashi','gushi19','gushiyuan')"

    /**
     * D-080 名篇池 WHERE：权威选本标记（唐诗三百首 366 + 宋词三百首 280）
     * 或 名句表覆盖（379 条权威名句）。
     *
     * **为什么单独成池**：实测旧精选池 7,006 首里**汉魏占 78%**（南朝梁 1,566、晋 1,006），
     * 唐诗仅 5.6%、宋词 4.1%——用户随机 10 天有 8 天看到汉魏冷门诗，
     * 李白/杜甫/苏轼/辛弃疾偶尔出现但概率极低。
     * 名篇并集 947 首里 **唐 421 + 宋 313 = 77%**，正是用户要的「李杜苏辛」。
     *
     * **必须排除古文**（2026-12-14 模拟发现）：famous_lines 里 148 条取自古文
     * （老子/庄子/古文观止等），若不排除会推「《老子·第四十一章》」这类非诗内容，
     * 与「今日一首诗」定位冲突（D-011 明确古文不整篇上今日页）。
     */
    private val ANTHOLOGY_ONLY_OR_FAMOUS =
        "p.anthology != '' OR EXISTS (SELECT 1 FROM famous_lines f WHERE f.poem_id = p.id)"

    private val ANTHOLOGY_WHERE =
        "($ANTHOLOGY_ONLY_OR_FAMOUS) AND $NOT_NONLIT AND p.category IN (" +
            Categories.sqlIn(Categories.POETRY_PICK) + ",'han_wei','qianjiashi','gushi19','gushiyuan')"

    /** 探索池基础范围：诗词域 + 汉魏等精选类目，排除古文（古文不整篇上今日页，D-011）
     *  并排除非文学（D-081 兵书 1451 条） */
    private val CURATED_WHERE_BASE =
        "$NOT_NONLIT AND p.category IN (" +
            Categories.sqlIn(Categories.POETRY_PICK) + "," +
            "'han_wei','qianjiashi','gushi19','gushiyuan'" +
            ")"

    // POEM_SELECT 从 PoemDao 复制（精选池的关注加权查询要用）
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
        rdb().rawQuery(
            "SELECT p.id, IFNULL(p.era,'') FROM poems p " +
                "LEFT JOIN authors a ON a.id = p.author_id WHERE $CURATED_WHERE", null,
        ).use { c ->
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

    /**
     * 名篇池「大家优先」顺序（D-082）。
     *
     * **为什么需要**：名篇池 799 首整体洗牌后，模拟 90 天发现前 36 天抽到的多是
     * 「韩翃《酬程延秋夜即事见赠》」「刘长卿《听弹琴》」这类次一级作品，
     * 而李白/杜甫/苏轼/辛弃疾/李清照的顶级名作排在洗牌后半段——
     * 用户前一个月几乎见不到最该见到的人。
     *
     * 解决：按作者在「唐诗三百首 + 宋词三百首」中**入选首数**分三层交错——
     *   一层（≥8 首，李白 52/杜甫 35/王维 26/李商隐 23/吴文英 23/周邦彦 20…）
     *   二层（3~7 首）
     *   三层（1~2 首）
     * 用 4:3:2 的密度交错：每 9 位里 4 位一层、3 位二层、2 位三层。
     * 既保证大家高频出现，又不至于「总是那几个人」（每 9 天才有 4 天是大家）。
     */
    fun anthologyPriorityOrder(): List<Int> {
        awaitData()
        val rows = mutableListOf<Triple<Int, String, Int>>()  // id, era, 作者入选数
        rdb().rawQuery(
            "SELECT p.id, IFNULL(p.era,''), IFNULL(a.name,'') FROM poems p " +
                "LEFT JOIN authors a ON a.id = p.author_id WHERE $ANTHOLOGY_WHERE", null,
        ).use { c ->
            while (c.moveToNext()) rows.add(Triple(c.getInt(0), c.getString(1), 0))
        }
        // 统计每个作者在名篇池里的作品数
        val authorCount = mutableMapOf<String, Int>()
        val idAuthor = mutableMapOf<Int, String>()
        rdb().rawQuery(
            "SELECT p.id, IFNULL(a.name,'') FROM poems p " +
                "LEFT JOIN authors a ON a.id = p.author_id WHERE $ANTHOLOGY_WHERE", null,
        ).use { c ->
            while (c.moveToNext()) {
                val pid = c.getInt(0)
                val name = c.getString(1)
                idAuthor[pid] = name
                authorCount[name] = (authorCount[name] ?: 0) + 1
            }
        }
        // 按作者入选数分三层
        val tier1 = mutableListOf<Pair<Int, String>>()  // >=8 首
        val tier2 = mutableListOf<Pair<Int, String>>()  // 3..7
        val tier3 = mutableListOf<Pair<Int, String>>()  // 1..2
        for (r in rows) {
            val n = authorCount[idAuthor[r.first] ?: ""] ?: 1
            val pair = r.first to r.second
            when {
                n >= 8 -> tier1.add(pair)
                n >= 3 -> tier2.add(pair)
                else -> tier3.add(pair)
            }
        }
        val rnd = java.util.Random(0x2545F491L)
        tier1.shuffle(rnd)
        tier2.shuffle(rnd)
        tier3.shuffle(rnd)
        // 4:3:2 交错
        val merged = mutableListOf<Pair<Int, String>>()
        var i1 = 0
        var i2 = 0
        var i3 = 0
        while (i1 < tier1.size || i2 < tier2.size || i3 < tier3.size) {
            repeat(4) { if (i1 < tier1.size) merged.add(tier1[i1++]) }
            repeat(3) { if (i2 < tier2.size) merged.add(tier2[i2++]) }
            repeat(2) { if (i3 < tier3.size) merged.add(tier3[i3++]) }
        }
        breakEraRuns(merged)
        return merged.map { it.first }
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

    @Volatile
    private var cachedPriorityOrder: List<Int>? = null

    /** D-082「大家优先」顺序（缓存，避免每次重建三层交错）。 */
    fun priorityOrder(): List<Int> {
        cachedPriorityOrder?.let { return it }
        val o = anthologyPriorityOrder()
        cachedPriorityOrder = o
        return o
    }

    fun anthologyPriorityAtOffset(offset: Int, themes: List<String>): Poem? {
        awaitData()
        val order = priorityOrder()
        if (order.isEmpty()) return anthologyAtOffset(offset)
        // 有偏好时优先在偏好命中项里找，找不到回退全序（保持指针语义）
        if (themes.isNotEmpty()) {
            val hit = mutableSetOf<Int>()
            val marks = themes.joinToString(",") { "?" }
            rdb().rawQuery(
                "SELECT pt.poem_id FROM poem_theme pt JOIN themes t ON t.id = pt.theme_id " +
                    "WHERE t.name IN ($marks)", themes.toTypedArray(),
            ).use { c ->
                while (c.moveToNext()) hit.add(c.getInt(0))
            }
            val filtered = order.filter { it in hit }
            if (filtered.isNotEmpty()) {
                return poemById(filtered[Math.floorMod(offset, filtered.size)])
            }
        }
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
     * **D-097 修正抽样顺序**：原实现 `ORDER BY p.id LIMIT 60` 取的是「最早入库的 60 首」，
     * 实测导致探索档 **popularity=0 占 98%、名篇率仅 3.5%**——
     * 抽到「北魏节闵帝元恭《诗》」「北齐郑公超《送庖羽骑抱诗》」这类冷门。
     *
     * **为什么不能只靠 popularity**：实测 `popularity` 只覆盖唐（35,019）和宋（118,001），
     * 其余 **27 个朝代的 popularity 几乎全为 0**——对这些朝代该条件完全失效。
     *
     * 新排序（三级，全部可跨朝代生效）：
     *   1. **名篇标记**（anthology，632 首，权威选本）
     *   2. **作者在库内作品数**（≥5 首说明是重要诗人；无名氏/佚名排后）
     *   3. **稳定散列**打散（不用 id 序，避免总取同一批）
     *
     * **D-099 性能修复（关键）**：上述「作者作品数」曾被写成 SQL 相关子查询
     * （在 ORDER BY 里内联一个按 author_id 统计的全表 COUNT —— 具体写法见 git 历史），
     * 导致**每行都执行一次全表 COUNT**。实测：
     *   | 场景 | 带子查询 | 修复后 |
     *   |---|---|---|
     *   | 宋诗层（254,187 首） | **8,210 ms** | 377 ms |
     *   | 全池 28 朝代 | **19,278 ms（19 秒）** | 5,064 ms |
     * 探索档占今日推送 25%，用户每 4 天就会撞一次「今日页转圈 19 秒」。
     *
     * 修法：**预聚合一次**作者作品数到内存 Map（一次 `GROUP BY` 扫描），
     * 再用它做 Kotlin 侧排序——把 N 次全表扫描降为 1 次。
     */
    fun exploreOrder(): List<Int> {
        awaitData()
        cachedExploreOrder?.let { return it }

        // ① 预聚合：作者作品数（一次 GROUP BY，避免每行子查询）
        val authorWorks = mutableMapOf<Int, Int>()
        runCatching {
            rdb().rawQuery(
                "SELECT author_id, COUNT(*) FROM poems WHERE author_id != 0 " +
                    "GROUP BY author_id", null,
            ).use { c ->
                while (c.moveToNext()) authorWorks[c.getInt(0)] = c.getInt(1)
            }
        }

        val eras = mutableListOf<String>()
        rdb().rawQuery(
            "SELECT DISTINCT IFNULL(p.era,'') FROM poems p WHERE $CURATED_WHERE_BASE", null,
        ).use { c ->
            while (c.moveToNext()) eras.add(c.getString(0))
        }
        val picked = mutableListOf<Pair<Int, String>>()
        // D-099b 性能修复（关键）：原实现「每个朝代查一次」——
        // 29 个朝代 × 每次 ~230ms SQL 固定开销 = **7.4 秒**。
        // 实测读取本身不慢（宋 27 万首只要 632ms），慢的是**反复解析大 SQL**
        // （CURATED_WHERE_BASE 含 19 个 category 的 IN 列表 + type 判断）。
        // → 改为**一次查出全部候选，内存里按朝代分组**：1 次查询替代 29 次。
        val byEra = mutableMapOf<String, MutableList<ExploreCand>>()
        rdb().rawQuery(
            "SELECT p.id, p.anthology != '', p.author_id, IFNULL(a.name,''), " +
                "p.popularity, IFNULL(p.era,'') " +
                "FROM poems p LEFT JOIN authors a ON a.id = p.author_id " +
                "WHERE $CURATED_WHERE_BASE", null,
        ).use { c ->
            while (c.moveToNext()) {
                val era = c.getString(5) ?: ""
                byEra.getOrPut(era) { mutableListOf() }.add(
                    ExploreCand(
                        id = c.getInt(0),
                        isAnthology = c.getInt(1) != 0,
                        authorId = c.getInt(2),
                        authorName = c.getString(3) ?: "",
                        popularity = c.getInt(4),
                    ),
                )
            }
        }
        val cmp = exploreComparator(authorWorks)
        for (era in eras) {
            val cands = byEra[era] ?: continue
            cands.sortWith(cmp)
            cands.take(EXPLORE_PER_ERA).forEach { picked.add(it.id to era) }
        }
        picked.shuffle(java.util.Random(0x85EBCA6BL))
        breakEraRuns(picked)
        val order = picked.map { it.first }
        cachedExploreOrder = order
        return order
    }

    /** 探索档候选（D-099：预聚合排序用，避免 SQL 相关子查询）。 */
    private data class ExploreCand(
        val id: Int,
        val isAnthology: Boolean,
        val authorId: Int,
        val authorName: String,
        val popularity: Int,
    )

    /**
     * 探索档排序规则（D-099）：与改前 SQL ORDER BY 语义一致，但用内存预聚合值。
     *
     * @param authorWorks 作者作品数（预聚合一次，避免每行子查询）
     */
    private fun exploreComparator(authorWorks: Map<Int, Int>) =
        Comparator<ExploreCand> { x, y ->
            // ① 名篇优先（anthology != ''）
            if (x.isAnthology != y.isAnthology) return@Comparator if (x.isAnthology) -1 else 1
            // ② 重要诗人优先（作者作品数 ≥5）
            val xMajor = (authorWorks[x.authorId] ?: 0) >= 5
            val yMajor = (authorWorks[y.authorId] ?: 0) >= 5
            if (xMajor != yMajor) return@Comparator if (xMajor) -1 else 1
            // ③ 具名作者优先（排除空/无名氏/佚名）
            val xNamed = x.authorName.isNotBlank() &&
                x.authorName != "无名氏" && x.authorName != "佚名"
            val yNamed = y.authorName.isNotBlank() &&
                y.authorName != "无名氏" && y.authorName != "佚名"
            if (xNamed != yNamed) return@Comparator if (xNamed) -1 else 1
            // ④ 有名气优先
            val xPop = x.popularity > 0
            val yPop = y.popularity > 0
            if (xPop != yPop) return@Comparator if (xPop) -1 else 1
            // ⑤ 稳定散列（不用 id 序，避免总取同一批）
            ((x.id.toLong() * 2654435761L) % 1000000L)
                .compareTo((y.id.toLong() * 2654435761L) % 1000000L)
        }

    /** 探索池基础范围：诗词域 + 汉魏等精选类目，排除古文（古文不整篇上今日页，D-011） */

    fun exploreCount(): Int = exploreOrder().size

    fun exploreAtOffset(offset: Int): Poem? {
        val order = exploreOrder()
        if (order.isEmpty()) return null
        return poemById(order[Math.floorMod(offset, order.size)])
    }
}
