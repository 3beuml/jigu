package com.jigu.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 朝代维度覆盖测试（D-101）。
 *
 * **为什么测**：`LibraryScreen` 用 `filterKeys { it in ERA_ORDER }` 过滤朝代列表，
 * 不在 `ERA_ORDER` 里的朝代在**朝代维度完全不可达**（但数据还在，用户找不到入口）。
 *
 * 实测缺口（2026-12-15）：诗词域 **13,763 篇（3.3%）**、古文域 **1,327 篇** 不可达，
 * 其中《世说新语》全本 1,130 篇（era=南朝宋）、金元 7,309 篇（元好问等）。
 *
 * 本测试读源码断言 ERA_ORDER 覆盖了已知的全部朝代，防回退。
 * （无 SQLite JDBC 依赖，故用源码常量而非实时查库。）
 */
class EraCoverageTest {

    private val srcRoot = File(System.getProperty("user.dir"), "src/main/java/com/jigu/app")

    private fun eraOrder(): Set<String> {
        val src = File(srcRoot, "ui/library/BrowseScreens.kt").readText()
        val m = Regex("""val ERA_ORDER = listOf\(([^)]*)\)""", RegexOption.DOT_MATCHES_ALL)
            .find(src) ?: return emptySet()
        return Regex(""""([^"]+)"""").findAll(m.groupValues[1]).map { it.groupValues[1] }.toSet()
    }

    private fun eraYears(): Set<String> {
        val src = File(srcRoot, "ui/library/BrowseScreens.kt").readText()
        val m = Regex("""val ERA_YEARS = mapOf\(((?s).*?)\n\)""").find(src) ?: return emptySet()
        return Regex(""""([^"]+)"\s+to""").findAll(m.groupValues[1]).map { it.groupValues[1] }.toSet()
    }

    @Test
    fun `ERA_ORDER 应包含实测曾不可达的朝代`() {
        val order = eraOrder()
        // 这些是 2026-12-15 实测「因不在 ERA_ORDER 而不可达」的朝代，逐个断言防回退
        val critical = mapOf(
            "金元" to "7,309 篇（元好问等）",
            "南朝梁" to "1,566 篇",
            "晋" to "1,082 篇",
            "南朝宋" to "479 篇 + 《世说新语》1,130 篇",
            "魏" to "388 篇",
            "梁" to "318 篇",
            "北周" to "273 篇",
            "南朝齐" to "265 篇",
            "陈" to "160 篇",
            "唐五代" to "157 篇",
            "北齐" to "127 篇",
            "北魏" to "117 篇",
            "齐" to "55 篇",
        )
        val missing = critical.keys.filter { it !in order }
        assertTrue(
            "ERA_ORDER 缺少这些朝代，会导致数据在朝代维度不可达: " +
                missing.joinToString { "$it(${critical[it]})" },
            missing.isEmpty(),
        )
    }

    @Test
    fun `ERA_YEARS 应覆盖 ERA_ORDER 全部项`() {
        val order = eraOrder()
        val years = eraYears()
        val missing = order - years
        assertTrue(
            "ERA_YEARS 缺少这些朝代的纪年（时间轴会显示空白）: $missing",
            missing.isEmpty(),
        )
    }

    @Test
    fun `ERA_ORDER 数量应覆盖数据库的 29 个朝代`() {
        // 实测 jigu-full.db 里 distinct era 有 29 个（含空串）
        // ERA_ORDER 应至少覆盖 28 个具名朝代
        val order = eraOrder()
        assertTrue(
            "ERA_ORDER 只有 ${order.size} 项，应 ≥28（数据库 29 个朝代）",
            order.size >= 28,
        )
    }

    @Test
    fun `ERA_ORDER 无重复项`() {
        val src = File(srcRoot, "ui/library/BrowseScreens.kt").readText()
        val m = Regex("""val ERA_ORDER = listOf\(([^)]*)\)""", RegexOption.DOT_MATCHES_ALL)
            .find(src)?.groupValues?.get(1) ?: ""
        val list = Regex(""""([^"]+)"""").findAll(m).map { it.groupValues[1] }.toList()
        assertEquals("ERA_ORDER 不应有重复", list.size, list.distinct().size)
    }
}
