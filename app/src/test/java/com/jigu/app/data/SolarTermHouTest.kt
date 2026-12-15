package com.jigu.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 七十二候测试（D-089）。
 *
 * **为什么测**：用户反馈「一直显示今日大雪，好长时间都是这个了」——
 * 节气持续 15 天导致角标/今日注不动。用七十二候把分辨率提到 5 天。
 *
 * 这是纯日期算术（`min(2, 距交节天数/5)`），极易写错边界：
 * 第 5 天是候1还是候2？第 16 天会不会越界？这些错都不会崩，只会静默错。
 */
class SolarTermHouTest {

    private val termStart = LocalDate.of(2026, 12, 7)   // 大雪交节

    @Test
    fun `七十二候共72条`() {
        assertEquals("应是 24 节气 × 3 候 = 72", 72, SolarTermHou.allHouCount())
    }

    @Test
    fun `每个节气恰好三候`() {
        for (term in listOf("立春", "大雪", "冬至", "大寒", "夏至")) {
            assertEquals("「$term」应有三候", 3, SolarTermHou.houOfTerm(term).size)
        }
    }

    @Test
    fun `候序每5天变化一次`() {
        // 大雪：第 1-5 天 → 鹖鴠不鸣；6-10 → 虎始交；11-15 → 荔挺出
        val expect = mapOf(
            0 to "鹖鴠不鸣", 4 to "鹖鴠不鸣",     // 第1-5天
            5 to "虎始交", 9 to "虎始交",        // 第6-10天
            10 to "荔挺出", 14 to "荔挺出",      // 第11-15天
        )
        for ((offset, want) in expect) {
            val d = termStart.plusDays(offset.toLong())
            assertEquals("距交节 ${offset} 天应是「$want」", want, SolarTermHou.houOf("大雪", d, termStart))
        }
    }

    @Test
    fun `第16天及以后不越界`() {
        // 交节日期若有 1 天偏差，第 15-16 天必须仍落在第三候，不能崩或返回 null
        for (offset in listOf(15, 16, 17, 20)) {
            val d = termStart.plusDays(offset.toLong())
            assertEquals(
                "距交节 $offset 天应归入第三候（不越界）",
                "荔挺出", SolarTermHou.houOf("大雪", d, termStart),
            )
        }
    }

    @Test
    fun `未知节气与缺失数据安全返回null`() {
        val d = termStart.plusDays(3)
        assertNull("未知节气应返回 null", SolarTermHou.houOf("不存在", d, termStart))
        assertNull("节气为 null 应返回 null", SolarTermHou.houOf(null, d, termStart))
        assertNull("交节日期缺失应返回 null", SolarTermHou.houOf("大雪", d, null))
    }

    @Test
    fun `负偏移安全返回null`() {
        // 日期早于交节日（不该发生，但要安全）
        val before = termStart.minusDays(3)
        assertNull("早于交节日应返回 null", SolarTermHou.houOf("大雪", before, termStart))
    }

    @Test
    fun `完整标签格式为节气候名`() {
        val d = termStart.plusDays(7)   // 第8天 = 候2 = 虎始交
        assertEquals("大雪·虎始交", SolarTermHou.label("大雪", d, termStart))
    }

    @Test
    fun `15天内至少变化2次`() {
        // 核心诉求：原有 15 天不变 → 现在必须至少变化 2 次
        val labels = (0..14).map { off ->
            SolarTermHou.houOf("大雪", termStart.plusDays(off.toLong()), termStart)
        }
        val distinct = labels.filterNotNull().toSet()
        assertTrue("15 天内应出现 3 种不同候名，实际 $distinct", distinct.size == 3)
    }

    @Test
    fun `全部24节气都有三候且非空`() {
        val terms = listOf(
            "立春", "雨水", "惊蛰", "春分", "清明", "谷雨", "立夏", "小满",
            "芒种", "夏至", "小暑", "大暑", "立秋", "处暑", "白露", "秋分",
            "寒露", "霜降", "立冬", "小雪", "大雪", "冬至", "小寒", "大寒",
        )
        for (t in terms) {
            val h = SolarTermHou.houOfTerm(t)
            assertEquals("「$t」应有三候", 3, h.size)
            assertTrue("「$t」候名不可为空", h.all { it.isNotBlank() })
        }
        assertEquals("24 节气全覆盖", 24, terms.size)
    }
}
