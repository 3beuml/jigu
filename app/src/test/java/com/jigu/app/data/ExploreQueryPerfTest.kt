package com.jigu.app.data

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 探索池查询性能回归测试（D-099）。
 *
 * **为什么测**：`exploreOrder()` 曾用 SQL 相关子查询统计作者作品数：
 * ```
 * ORDER BY ((SELECT COUNT(*) FROM poems p2 WHERE p2.author_id = p.author_id) < 5)
 * ```
 * 这导致**每行都执行一次全表 COUNT**。实测：
 *   - 宋诗层（254,187 首）：8,210 ms
 *   - 全池 28 朝代：**19,278 ms（19 秒）**
 * 探索档占今日推送 25%，用户每 4 天撞一次「今日页转圈 19 秒」。
 *
 * 修法：预聚合作者作品数到 Map + 一次查询全部候选 + 内存分组排序 →
 * **1,708 ms（11.3× 提速）**。
 *
 * 这个测试是**源码静态检查**：禁止在探索池查询里再出现相关子查询。
 */
class ExploreQueryPerfTest {

    private val srcRoot = File(System.getProperty("user.dir"), "src/main/java/com/jigu/app")
    private val curatedDao = File(srcRoot, "data/dao/CuratedDao.kt").readText()

    @Test
    fun `探索池不得使用相关子查询统计作者作品数`() {
        // 匹配形如 (SELECT COUNT(*) ... p2.author_id = p.author_id)
        val badPattern = Regex(
            """SELECT\s+COUNT\(\*\)\s+FROM\s+poems\s+p2\s+WHERE\s+p2\.author_id\s*=\s*p\.author_id""",
            RegexOption.IGNORE_CASE,
        )
        assertTrue(
            "CuratedDao 里不应再有「每行一次全表 COUNT」的相关子查询（D-099 已改为预聚合）",
            !badPattern.containsMatchIn(curatedDao),
        )
    }

    @Test
    fun `探索池应预聚合作者作品数`() {
        assertTrue(
            "应有一次 GROUP BY 预聚合作者作品数",
            curatedDao.contains("GROUP BY author_id"),
        )
    }

    @Test
    fun `探索池排序用内存比较器而非SQL`() {
        assertTrue(
            "应有 exploreComparator（内存排序）",
            curatedDao.contains("exploreComparator"),
        )
        assertTrue(
            "应有 ExploreCand 候选数据类",
            curatedDao.contains("data class ExploreCand"),
        )
    }

    @Test
    fun `探索池只查一次不应按朝代循环查询`() {
        // 检查 exploreOrder 函数体内不应再有 `for (era in eras)` 里嵌 rawQuery
        val fnStart = curatedDao.indexOf("fun exploreOrder()")
        assertTrue("应存在 exploreOrder", fnStart > 0)
        val fnBody = curatedDao.substring(fnStart, minOf(fnStart + 4000, curatedDao.length))
        // 允许一个全量查询 + 内存分组；不允许循环内 rawQuery
        val loopQueryPattern = Regex(
            """for\s*\(\s*era\s+in\s+eras\s*\)[^{]*\{[^}]{0,400}rawQuery""",
            RegexOption.DOT_MATCHES_ALL,
        )
        assertTrue(
            "exploreOrder 不应在朝代循环内反复执行 rawQuery（29 次 SQL 固定开销 = 7 秒）",
            !loopQueryPattern.containsMatchIn(fnBody),
        )
    }
}
