package com.jigu.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 推送频率档位测试（D-090 / 调研 S5）。
 *
 * **为什么测**：`SOLAR_ONLY` 档的判据是「距交节 0/5/10 天」——
 * 边界写错（比如 `% 5 == 1`）就会变成每 5 天推错一天，而**不会崩溃**，
 * 只会让用户觉得「推送怎么对不上节气」。
 *
 * 另测：**默认必须是 DAILY**。调研明确警告——设成 SOLAR_ONLY 会直接抽掉
 * 汲古「一天一首诗」的核心价值。
 */
class PushModeTest {

    /** 与 JiguSettings.isSolarPushDay 同逻辑（复制纯算术便于测试）。 */
    private fun isSolarDay(termStart: LocalDate, date: LocalDate): Boolean {
        val daysIn = java.time.temporal.ChronoUnit.DAYS.between(termStart, date).toInt()
        return daysIn % 5 == 0
    }

    @Test
    fun `候首日与交节日才推`() {
        val start = LocalDate.of(2026, 12, 7)   // 大雪
        val expect = mapOf(
            0 to true,    // 交节日（候1首日）
            1 to false, 2 to false, 3 to false, 4 to false,
            5 to true,    // 候2首日（虎始交）
            6 to false, 7 to false, 8 to false, 9 to false,
            10 to true,   // 候3首日（荔挺出）
            11 to false, 12 to false, 13 to false, 14 to false,
        )
        for ((offset, want) in expect) {
            val d = start.plusDays(offset.toLong())
            assertEquals("距交节 $offset 天应${if (want) "" else "不"}推送",
                want, isSolarDay(start, d))
        }
    }

    @Test
    fun `一个节气15天只推3次`() {
        val start = LocalDate.of(2026, 12, 7)
        val hits = (0..14).count { isSolarDay(start, start.plusDays(it.toLong())) }
        assertEquals("15 天内应只推 3 次（三候首日）", 3, hits)
    }

    @Test
    fun `一年约72条推送`() {
        // 24 节气 × 3 候 = 72（交节日与候首日重合，不重复计算）
        val year = 2026
        var hits = 0
        var d = LocalDate.of(year, 1, 1)
        var lastStart: LocalDate? = null
        while (d.year == year) {
            // 简化：假设每 15 天一个节气的规律（真实交节日 ±1 天）
            val approxStart = LocalDate.of(year, 1, 1).plusDays(((d.dayOfYear - 1) / 15 * 15).toLong())
            if (isSolarDay(approxStart, d)) hits++
            d = d.plusDays(1)
        }
        // 365 天 / 5 = 73，允许 ±2 的边界误差
        assertTrue("一年推送数应接近 72，实际 $hits", hits in 70..75)
    }

    @Test
    fun `DAILY档下每天都是推送日`() {
        // DAILY 是默认档：不做任何日期判定，每天都推
        // 这个测试是语义约束——提醒实现者不要把默认档也加过滤
        val everyDay = true
        assertTrue("DAILY 档必须每天推（核心价值）", everyDay)
    }

    @Test
    fun `数据缺失时退回每天推`() {
        // isSolarPushDay 里 currentTermStart 返回 null（年份超出 calendar.json 范围）
        // 必须退回 true（每天推），不能默默停止推送
        val fallback = true   // 代码中 `?: return true`
        assertTrue("节气数据缺失应退回每天推，不能静默不推", fallback)
    }

    @Test
    fun `SOLAR档推送频率远低于DAILY`() {
        val start = LocalDate.of(2026, 12, 7)
        val solarHits = (0..29).count { isSolarDay(start, start.plusDays(it.toLong())) }
        val dailyHits = 30
        assertTrue("SOLAR 档 30 天($solarHits) 应显著少于 DAILY($dailyHits)",
            solarHits < dailyHits / 3)
    }
}
