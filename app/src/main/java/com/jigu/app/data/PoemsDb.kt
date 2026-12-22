package com.jigu.app.data

import android.content.Context
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch

/**
 * 预构建库（assets/data/jigu.zip 内 jigu.db，由 tools/datapack/build.py 产出）的访问层。
 *
 * 设计要点：
 * - 首启/升级在后台线程解压拷库（保留收藏），所有查询经 awaitData() 等待就绪
 * - 不继承 SQLiteOpenHelper：库是预构建整体替换的，升级=重拷，没有原地 schema 迁移；
 *   版本号从数据包自带的 data/version.json 读取，杜绝 Kotlin 侧硬编码版本与管线脱节
 */
class PoemsDb private constructor(context: Context) {

    companion object {
        const val DB_NAME = "jigu.db"

        /** 精选池（日推普通日子）：先秦经典整类 + 三百首 tag + 千家诗 + 名句/名段命中。
         *  清词/幽梦影/五代词/古文由此经名句种子精选进池（D-019 池配平：清 34%→2.4%），
         *  不再整类全收；guwen 不在分类白名单——古文只有收录了名段（famous_lines）才进日推，
         *  避免"整篇长文上今日页"（D-011）。
         *  D-060：分类清单集中到 Categories.CURATED_CATS（改分类只改一处）。 */
        private val CURATED_WHERE =
            "category IN ${Categories.sqlInParen(Categories.CURATED_CATS)} " +
                "OR tags LIKE '%\"唐诗三百首\"%' " +
                "OR tags LIKE '%\"宋词三百首\"%' " +
                "OR EXISTS (SELECT 1 FROM famous_lines f WHERE f.poem_id = p.id)"

        private const val CORE_COLUMNS =
            "p.id, p.category, p.title, IFNULL(a.name,'佚名') AS author, IFNULL(a.brief,'') AS brief, " +
                "p.rhythmic, p.chapter, p.section, p.paragraphs, p.tags, p.notes, " +
                "IFNULL(a.dynasty,'') AS dynasty, p.type AS type, p.era AS era, p.genre AS genre, " +
                "p.popularity AS popularity, p.author_id AS author_id"

        private const val IMAGERY_SUB =
            "(SELECT GROUP_CONCAT(i.name, '、') FROM poem_imagery pi " +
                "JOIN imagery i ON i.id = pi.imagery_id WHERE pi.poem_id = p.id)"

        private const val FAMOUS_SUB =
            "(SELECT f.line FROM famous_lines f WHERE f.poem_id = p.id)"

        private const val AUTHOR_COLUMNS =
            "a.id, a.name, a.dynasty, a.brief, a.birth_year, a.death_year, count(p.id) AS cnt"

        // 作者域清单（D-043 逻辑修正 / D-060 集中到 Categories）：kind 决定作者索引的作品域
        private val POEM_CATS = Categories.POEM_CATS_SQL
        private val CI_CATS = Categories.CI_CATS_SQL
        private val WEN_CATS = Categories.WEN_CATS_SQL
        private val POETRY_ALL_CATS = Categories.POETRY_ALL_SQL

        /** 朝代时序（D-043）：作者索引排序用——先秦→汉→魏晋→南北朝→隋→唐→五代→宋→金元→元→明→清 */
        private val ERA_RANK_SQL = """CASE a.dynasty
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

        @Volatile
        private var instance: PoemsDb? = null

        /** 书库准备状态：首启/升级解压拷库期间给 UI 明示（D-034"空入口"误判的结构性修复） */
        private val _prepState = MutableStateFlow(PrepState.Checking)
        val prepState: StateFlow<PrepState> = _prepState.asStateFlow()

        fun get(context: Context): PoemsDb =
            instance ?: synchronized(this) { instance ?: PoemsDb(context).also { instance = it } }

        /** D-108：解压后库体积（MB），由 build.py 写进 version.json。
         *  首启进度文案「首次启动需解压约 N MB 书库」改读它，不再硬编码 700MB。
         *  放 companion：MainActivity 在库就绪前（解压覆盖层）就要读它。 */
        fun readDbSizeMb(context: Context): Int = runCatching {
            JSONObject(context.assets.open("data/version.json").bufferedReader().readText())
                .optInt("db_mb", 0)
        }.getOrDefault(0)
    }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("jigu_data", Context.MODE_PRIVATE)
    private val readyLatch = CountDownLatch(1)

    @Volatile
    private var database: SQLiteDatabase? = null

    // ---------- DAO（D-064 拆分）：门面持有，对外 API 不变 ----------
    // 每个 DAO 通过 lambda 取库，保留 awaitData() 语义（大库解压在后台线程）。
    private val poemDao by lazy {
        com.jigu.app.data.dao.PoemDao({ wdb() }, { awaitData() })
    }
    private val catalogDao by lazy {
        com.jigu.app.data.dao.CatalogDao({ wdb() }, { awaitData() })
    }
    private val curatedDao by lazy {
        com.jigu.app.data.dao.CuratedDao({ wdb() }, { awaitData() }) { id -> poemDao.poemById(id) }
    }
    private val authorDao by lazy {
        com.jigu.app.data.dao.AuthorDao({ wdb() }, { awaitData() })
    }
    private val followDao by lazy { com.jigu.app.data.dao.FollowDao { wdb() } }
    private val favoriteDao by lazy { com.jigu.app.data.dao.FavoriteDao { wdb() } }

    init {
        Thread {
            try {
                val dbFile = appContext.getDatabasePath(DB_NAME)
                val required = readAssetDataVersion(appContext)
                val installed = prefs.getInt("data_version", -1)
                if (!dbFile.exists() || installed != required) {
                    _prepState.value = PrepState.Copying
                    val keptFav = if (dbFile.exists()) readFavoritesRaw(dbFile) else emptyList()
                    val keptFollows = if (dbFile.exists()) readFollowsRaw(dbFile) else emptyList()
                    copyFromAssets(dbFile)
                    if (keptFav.isNotEmpty()) restoreFavorites(dbFile, keptFav)
                    if (keptFollows.isNotEmpty()) restoreFollows(dbFile, keptFollows)
                    prefs.edit().putInt("data_version", required).apply()
                }
                database = SQLiteDatabase.openDatabase(
                    dbFile.path, null, SQLiteDatabase.OPEN_READWRITE,
                )
                _prepState.value = PrepState.Ready
            } catch (t: Throwable) {
                _prepState.value = PrepState.Failed
                android.util.Log.e("PoemsDb", "数据拷库失败", t)
            } finally {
                readyLatch.countDown()
            }
        }.start()
    }

    private fun readAssetDataVersion(context: Context): Int = runCatching {
        JSONObject(context.assets.open("data/version.json").bufferedReader().readText())
            .getInt("data_version")
    }.getOrDefault(-1)

    private fun awaitData() {
        readyLatch.await()
    }

    private fun rdb(): SQLiteDatabase {
        awaitData()
        return database ?: throw IllegalStateException("数据库未就绪（拷库失败？见 logcat PoemsDb）")
    }

    private fun wdb(): SQLiteDatabase {
        awaitData()
        return database ?: throw IllegalStateException("数据库未就绪（拷库失败？见 logcat PoemsDb）")
    }

    private fun copyFromAssets(dbFile: File) {
        dbFile.parentFile?.mkdirs()
        appContext.assets.open("data/jigu.zip").use { input ->
            java.util.zip.ZipInputStream(input).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.name == "jigu.db") {
                        dbFile.outputStream().use { zis.copyTo(it) }
                    }
                    zis.closeEntry()
                }
            }
        }
    }

    /** 收藏跨版本迁移（D-047）：favorites 表只存 poem_id，重建库后 id 会漂移（旧隐患）。
     *  读旧库时连同 题名/作者/分类/内容哈希 快照一起带出，新库按内容重解析；
     *  老库结构异常读不到快照时退化为仅 id（旧行为），宁可少迁也不指错诗。 */
    private data class FavoriteSnapshot(
        val id: Int,
        val title: String,
        val author: String,
        val category: String,
        val hash: String,
        val createdAt: Long,
    )

    private fun readFavoritesRaw(dbFile: File): List<FavoriteSnapshot> = runCatching {
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val out = mutableListOf<FavoriteSnapshot>()
            db.rawQuery(
                "SELECT f.poem_id, IFNULL(p.title,''), IFNULL(a.name,'佚名'), IFNULL(p.category,''), " +
                    "IFNULL(p.hash,''), f.created_at " +
                    "FROM favorites f JOIN poems p ON p.id = f.poem_id " +
                    "LEFT JOIN authors a ON a.id = p.author_id",
                null,
            ).use { c ->
                while (c.moveToNext()) {
                    out += FavoriteSnapshot(
                        c.getInt(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getLong(5),
                    )
                }
            }
            out
        }
    }.recoverCatching {
        // 结构兜底：只要得到 id 与时间（快照为空 → restore 走 id 相容性检查）
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val out = mutableListOf<FavoriteSnapshot>()
            db.rawQuery("SELECT poem_id, created_at FROM favorites", null).use { c ->
                while (c.moveToNext()) {
                    out += FavoriteSnapshot(c.getInt(0), "", "", "", "", c.getLong(1))
                }
            }
            out
        }
    }.getOrDefault(emptyList())

    private fun restoreFavorites(dbFile: File, rows: List<FavoriteSnapshot>) {
        runCatching {
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.execSQL("DELETE FROM favorites")
                var dropped = 0
                rows.forEach { f ->
                    val id = resolvePoemId(db, f)
                    if (id == null) {
                        dropped++
                    } else {
                        db.execSQL(
                            "INSERT OR IGNORE INTO favorites(poem_id, created_at) VALUES (?,?)",
                            arrayOf(id, f.createdAt),
                        )
                    }
                }
                if (dropped > 0) {
                    android.util.Log.w("PoemsDb", "收藏迁移：${rows.size} 条中 $dropped 条在新库无对应诗文（已跳过）")
                }
            }
        }
    }

    /** 旧收藏 → 新库 poem_id（D-047）。依次：内容哈希（题名+作者+正文 md5，最稳）→
     *  题名+作者+分类（须唯一）→ 题名+作者（须唯一）→ 旧 id 相容性（无快照老库）。
     *  都对不上返回 null——宁可丢一条收藏，也不把收藏挂到别人的诗上。 */
    private fun resolvePoemId(db: SQLiteDatabase, f: FavoriteSnapshot): Int? {
        if (f.hash.isNotBlank()) {
            db.rawQuery("SELECT p.id FROM poems p WHERE p.hash = ? ORDER BY p.id LIMIT 1", arrayOf(f.hash))
                .use { if (it.moveToFirst()) return it.getInt(0) }
        }
        if (f.title.isNotBlank()) {
            uniquePoemId(
                db,
                "FROM poems p LEFT JOIN authors a ON a.id = p.author_id " +
                    "WHERE p.title = ? AND IFNULL(a.name,'佚名') = ? AND p.category = ?",
                arrayOf(f.title, f.author, f.category),
            )?.let { return it }
            uniquePoemId(
                db,
                "FROM poems p LEFT JOIN authors a ON a.id = p.author_id " +
                    "WHERE p.title = ? AND IFNULL(a.name,'佚名') = ?",
                arrayOf(f.title, f.author),
            )?.let { return it }
        }
        db.rawQuery(
            "SELECT p.title, IFNULL(a.name,'佚名') FROM poems p LEFT JOIN authors a ON a.id = p.author_id WHERE p.id = ?",
            arrayOf(f.id.toString()),
        ).use { c ->
            if (!c.moveToFirst()) return null
            if (f.title.isBlank()) return f.id
            val same = c.getString(0) == f.title && c.getString(1) == f.author
            return if (same) f.id else null
        }
    }

    /** 唯一命中才返回 id：同条件多行（如同题同人的"失调名"）视为歧义，交给下一级重解析。 */
    private fun uniquePoemId(db: SQLiteDatabase, where: String, args: Array<String>): Int? =
        db.rawQuery("SELECT p.id $where LIMIT 2", args).use { c ->
            if (!c.moveToFirst()) return null
            val first = c.getInt(0)
            if (c.moveToNext()) null else first
        }

    /** 关注诗人跨版本迁移（D-043 R2）：follows 表自带 name/dynasty 快照，
     *  新库按 姓名+朝代 重解析 author_id（版本重建后 id 会漂移，id 直迁会指错人）。 */
    private data class FollowSnapshot(val name: String, val dynasty: String, val createdAt: Long)

    private fun readFollowsRaw(dbFile: File): List<FollowSnapshot> = runCatching {
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val out = mutableListOf<FollowSnapshot>()
            db.rawQuery("SELECT name, dynasty, created_at FROM follows", null).use { c ->
                while (c.moveToNext()) out += FollowSnapshot(c.getString(0), c.getString(1) ?: "", c.getLong(2))
            }
            out
        }
    }.getOrDefault(emptyList())

    private fun restoreFollows(dbFile: File, rows: List<FollowSnapshot>) {
        runCatching {
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.execSQL("DELETE FROM follows")
                rows.forEach { f ->
                    val id = db.rawQuery(
                        "SELECT id FROM authors WHERE name = ? AND dynasty = ? LIMIT 1",
                        arrayOf(f.name, f.dynasty),
                    ).use { c -> if (c.moveToFirst()) c.getInt(0) else null }
                    if (id != null) {
                        db.execSQL(
                            "INSERT OR IGNORE INTO follows(author_id, name, dynasty, created_at) VALUES (?,?,?,?)",
                            arrayOf(id, f.name, f.dynasty, f.createdAt),
                        )
                    }
                }
            }
        }
    }

    // ---------- 模型 ----------

    data class Poem(
        val id: Int,
        val category: String,
        val title: String,
        val author: String,
        val brief: String,
        val rhythmic: String,
        val chapter: String,
        val section: String,
        val paragraphs: List<String>,
        val tags: List<String>,
        val notes: List<String>,
        val body: String,
        val dynasty: String,
        val imagery: List<String>,
        val famousLine: String,
        val type: String,
        val era: String,
        val genre: String,
        val popularity: Long = 0,
        // D-106：作者 id（详情页作者名可点 → 诗人主页）。0 = 无作者（佚名）
        val authorId: Int = 0,
    )

    data class Author(
        val id: Int,
        val name: String,
        val dynasty: String,
        val brief: String,
        val birthYear: Int?,
        val deathYear: Int?,
        val workCount: Int,
    )

    /** 赏析条目（D-066 / D-054 决策 3；**D-105 起只保留公版评点**）。
     *  kind = "comment"（公版评点，带评者/出处）。
     *  ⚠️ 不收今人辞解/鉴赏文字——原 kind="note" 的 1,640 条今人辞解已于 D-105 撤出数据层。 */
    data class Annotation(
        val kind: String,
        val source: String,
        val author: String,
        val body: String,
    )

    /** 一首诗的赏析层（详情页展示「评点」）。
     *  notes 字段保留但**恒为空**（D-105 撤出今人辞解后不再有 note 类），
     *  仅为将来接入公版注本预留；UI 只渲染 comments。 */
    data class Annotations(
        val notes: List<Annotation>,
        val comments: List<Annotation>,
    ) {
        val isEmpty: Boolean get() = notes.isEmpty() && comments.isEmpty()
    }

    /** 名句条目（书库"名句"卡，批1）：名句行 + 出处（今日页同源数据，D-011）；
     *  category（R5 名句体系）：来源卡分类，供 经典/诗词/古文 分组筛选用。 */
    data class FamousLine(
        val poemId: Int,
        val line: String,
        val title: String,
        val dynasty: String,
        val author: String,
        val category: String = "",
    ) {
        /** 「朝代 · 作者《题》」（D-012 出口之外的第二处拼接近亲——名句模块数据非 Poem 对象） */
        val signature: String =
            listOfNotNull(dynasty.ifBlank { null }, author.ifBlank { "佚名" }).joinToString(" · ")
    }

    // ---------- 行映射 ----------

    private fun android.database.Cursor.toPoem(): Poem {
        val i = this
        // 列序与 POEM_SELECT 严格对应：CORE_COLUMNS 0..16（popularity=15，author_id=16），
        // imagery/famous_line 为 17/18。
        // 此处曾整体错位一格（imagery 误读 type 列、era 误读 imagery 串等），务必对齐。
        // 瘦身（SCHEMA 7）：body 列已删，正文 = paragraphs 逐行 \n 拼接（与建库端同构）。
        val paragraphs = i.getString(8).toJsonList()
        return Poem(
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

    private fun android.database.Cursor.toAuthor(): Author {
        val c = this
        return Author(
            id = c.getInt(0),
            name = c.getString(1),
            dynasty = c.getString(2) ?: "",
            brief = c.getString(3) ?: "",
            birthYear = if (c.isNull(4)) null else c.getInt(4),
            deathYear = if (c.isNull(5)) null else c.getInt(5),
            workCount = c.getInt(6),
        )
    }

    private fun String.toJsonList(): List<String> = runCatching {
        val arr = JSONArray(this)
        List(arr.length()) { k -> arr.optString(k) }
    }.getOrDefault(emptyList())

    // ---------- 查询骨架 ----------

    private fun queryPoem(sql: String, args: Array<String>): Poem? =
        rdb().rawQuery(sql, args).use { c -> if (c.moveToFirst()) c.toPoem() else null }

    private fun queryPoems(sql: String, args: Array<String>): List<Poem> =
        rdb().rawQuery(sql, args).use { c ->
            val out = mutableListOf<Poem>()
            while (c.moveToNext()) out += c.toPoem()
            out
        }

    private val POEM_SELECT =
        "SELECT $CORE_COLUMNS, $IMAGERY_SUB AS imagery, $FAMOUS_SUB AS famous_line FROM poems p " +
            "LEFT JOIN authors a ON a.id = p.author_id "

    // ---------- 元数据与计数（D-064 已拆至 dao/CatalogDao.kt，此处仅门面委托）----------

    fun count(): Int = catalogDao.count()

    fun meta(key: String): String? = catalogDao.meta(key)

    fun categoryCounts(): Map<String, Int> = catalogDao.categoryCounts()

    fun eraCounts(poetry: Boolean): Map<String, Int> = catalogDao.eraCounts(poetry)

    fun typeCounts(): Map<String, Int> = catalogDao.typeCounts()

    fun themeCounts(): Map<String, Int> = catalogDao.themeCounts()

    fun themeGroups(): Map<String, Map<String, Int>> = catalogDao.themeGroups()

    fun chapterCounts(): Map<String, Map<String, Int>> = catalogDao.chapterCounts()

    fun tagCount(tag: String): Int = catalogDao.tagCount(tag)

    fun famousCount(): Int = catalogDao.famousCount()

    fun famousLines(limit: Int, offset: Int): List<FamousLine> =
        catalogDao.famousLines(limit, offset)

    // ---------- 精选池（D-064 已拆至 dao/CuratedDao.kt，此处仅门面委托）----------

    fun curatedCount(): Int = curatedDao.curatedCount()

    fun curatedAtOffset(offset: Int): Poem? = curatedDao.curatedAtOffset(offset)

    fun curatedThemeOrder(themes: List<String>): List<Int> =
        curatedDao.curatedThemeOrder(themes)

    fun curatedThemeCount(themes: List<String>): Int = curatedDao.curatedThemeCount(themes)

    fun curatedByFollowed(authorIds: Set<Int>): List<Poem> =
        curatedDao.curatedByFollowed(authorIds)

    fun curatedThemeAtOffset(offset: Int, themes: List<String>): Poem? =
        curatedDao.curatedThemeAtOffset(offset, themes)

    // ---------- D-080 三档池（名篇 / 探索）----------

    fun anthologyCount(): Int = curatedDao.anthologyCount()

    fun anthologyAtOffset(offset: Int): Poem? = curatedDao.anthologyAtOffset(offset)

    fun anthologyThemeAtOffset(offset: Int, themes: List<String>): Poem? =
        curatedDao.anthologyThemeAtOffset(offset, themes)

    /** D-082「大家优先」名篇（4:3:2 三层交错） */
    fun anthologyPriorityAtOffset(offset: Int, themes: List<String>): Poem? =
        curatedDao.anthologyPriorityAtOffset(offset, themes)

    fun exploreCount(): Int = curatedDao.exploreCount()

    fun exploreAtOffset(offset: Int): Poem? = curatedDao.exploreAtOffset(offset)

    // ---------- 作品查询（D-064 已拆至 dao/PoemDao.kt，此处仅门面委托）----------

    fun poemById(id: Int): Poem? = poemDao.poemById(id)

    /** 赏析层（D-066）：一首诗的注释与公版评点。 */
    fun annotationsFor(poemId: Int): Annotations = poemDao.annotationsFor(poemId)

    fun poemAtOffset(offset: Int): Poem? = poemDao.poemAtOffset(offset)

    fun calendarPoemIds(kind: String, key: String): List<Int> = poemDao.calendarPoemIds(kind, key)

    fun listByCategory(category: String, limit: Int, offset: Int): List<Poem> =
        poemDao.listByCategory(category, limit, offset)

    fun listByCategoryPopular(category: String, limit: Int, offset: Int): List<Poem> =
        poemDao.listByCategoryPopular(category, limit, offset)

    fun listByPopularity(limit: Int, offset: Int): List<Poem> =
        poemDao.listByPopularity(limit, offset)

    fun popularCount(): Int = poemDao.popularCount()

    fun guwenSourceCounts(): List<Pair<String, Int>> = poemDao.guwenSourceCounts()

    fun listByGuwenSection(source: String, limit: Int, offset: Int): List<Poem> =
        poemDao.listByGuwenSection(source, limit, offset)

    fun genreCounts(): Map<String, Int> = poemDao.genreCounts()

    fun themesFor(poemId: Int): List<String> = poemDao.themesFor(poemId)

    fun listByGenre(genre: String, limit: Int, offset: Int): List<Poem> =
        poemDao.listByGenre(genre, limit, offset)

    fun listByTag(tag: String, limit: Int, offset: Int): List<Poem> =
        poemDao.listByTag(tag, limit, offset)

    fun listByType(type: String, limit: Int, offset: Int): List<Poem> =
        poemDao.listByType(type, limit, offset)

    fun listByTheme(theme: String, limit: Int, offset: Int): List<Poem> =
        poemDao.listByTheme(theme, limit, offset)

    fun rhythmicCounts(type: String, limit: Int, offset: Int): List<Pair<String, Int>> =
        poemDao.rhythmicCounts(type, limit, offset)

    fun rhythmicCountsSearch(type: String, q: String, limit: Int = 100): List<Pair<String, Int>> =
        poemDao.rhythmicCountsSearch(type, q, limit)

    fun listByRhythmic(type: String, rhythmic: String, limit: Int, offset: Int): List<Poem> =
        poemDao.listByRhythmic(type, rhythmic, limit, offset)

    fun rhythmicTypeCounts(): Map<String, Int> = poemDao.rhythmicTypeCounts()

    fun listByChapter(chapter: String, limit: Int, offset: Int): List<Poem> =
        poemDao.listByChapter(chapter, limit, offset)

    fun listByGenres(categories: List<String>, limit: Int, offset: Int): List<Poem> =
        poemDao.listByGenres(categories, limit, offset)

    fun searchAuthors(query: String, limit: Int = 3): List<Author> =
        poemDao.searchAuthors(query, limit)

    fun searchFamousLines(query: String, limit: Int = 8): List<FamousLine> =
        poemDao.searchFamousLines(query, limit)

    fun search(query: String, limit: Int = 30): List<Poem> = poemDao.search(query, limit)

    fun related(poem: Poem, limit: Int = 6): List<Poem> = poemDao.related(poem, limit)

    // ---------- 作者（D-064 已拆至 dao/AuthorDao.kt，此处仅门面委托）----------

    fun authorsByEra(era: String, limit: Int, offset: Int): List<Author> =
        authorDao.authorsByEra(era, limit, offset)

    fun authorIndex(kind: String, limit: Int, offset: Int): List<Author> =
        authorDao.authorIndex(kind, limit, offset)

    fun authorById(id: Int): Author? = authorDao.authorById(id)

    fun poemsByAuthor(
        authorId: Int, limit: Int, offset: Int,
        type: String? = null, excludeIds: Collection<Int> = emptyList(),
    ): List<Poem> = authorDao.poemsByAuthor(authorId, limit, offset, type, excludeIds)

    /** 诗人主页名篇置顶（D-043 R2）：名句命中优先（雨霖铃级），名气次之。 */
    fun poemsByAuthorTop(authorId: Int, limit: Int = 6): List<Poem> =
        authorDao.poemsByAuthorTop(authorId, limit)

    /** 诗人主页体裁筛选 chips：type -> 作品数。 */
    fun authorTypeCounts(authorId: Int): Map<String, Int> =
        authorDao.authorTypeCounts(authorId)

    // ---------- 关注诗人（D-043 R2） ----------

    fun followAuthor(authorId: Int, name: String, dynasty: String) =
        followDao.follow(authorId, name, dynasty)

    fun unfollowAuthor(authorId: Int) = followDao.unfollow(authorId)

    fun isFollowing(authorId: Int): Boolean = followDao.isFollowing(authorId)

    fun followedAuthorIds(): Set<Int> = followDao.followedIds()

    /** 关注列表（独立页）：按关注时间倒序，作者带作品量。 */
    fun followedAuthors(): List<Author> = followDao.followedAuthors()

    // ---------- 收藏 ----------

    fun isFavorite(poemId: Int): Boolean {
        awaitData()
        return favoriteDao.isFavorite(poemId)
    }

    /** @return 操作后的收藏状态 */
    fun toggleFavorite(poemId: Int, now: Long = System.currentTimeMillis()): Boolean =
        favoriteDao.toggle(poemId, now)

    fun favoriteIds(): List<Int> {
        awaitData()
        return favoriteDao.favoriteIds()
    }

    fun poemsByIds(ids: List<Int>): List<Poem> = ids.mapNotNull { poemById(it) }

    // D-049：收藏导出/导入（favoriteRows / exportFavoritesJson / importFavoritesJson）已下线。
    // 跨版本迁移仍走 readFavoritesRaw/restoreFavorites + resolvePoemId（D-047）。
}

/** 书库准备状态：Checking=启动检查（秒开路径不打扰）；Copying=首启/升级解压拷库；Ready；Failed。 */
enum class PrepState { Checking, Copying, Ready, Failed }

/** 同时代连片 >2 修复：连片第 3 位与后方最近异时代位交换（纯函数便于单测，D-018）。 */
internal fun breakEraRuns(seq: MutableList<Pair<Int, String>>) {
    var i = 0
    while (i < seq.size - 2) {
        if (seq[i].second == seq[i + 1].second && seq[i].second == seq[i + 2].second) {
            val j = (i + 3 until seq.size).firstOrNull { seq[it].second != seq[i].second }
                ?: return  // 剩余全是同时代（池内 era 多样，实际到不了）
            val tmp = seq[i + 2]
            seq[i + 2] = seq[j]
            seq[j] = tmp
        }
        i++
    }
}
