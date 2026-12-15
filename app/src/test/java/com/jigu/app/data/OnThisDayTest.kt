package com.jigu.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 「往年今天」测试（D-092 / 调研 S6）。
 *
 * **为什么测**：这是纯日期比较（同月同日 + 年份更早），
 * 边界极易错：闰年 2 月 29 日、跨年、同年同日（不该算「往年」）。
 * 错了不会崩，只会「往年今日」要么永不显示、要么显示今年自己。
 */
class OnThisDayTest {

    private fun isPast(entry: LocalDate, today: LocalDate) =
        PoemOfDay.isFromPreviousYear(entry, today)

    @Test
    fun `去年同日应命中`() {
        val today = LocalDate.of(2026, 12, 15)
        val lastYear = LocalDate.of(2025, 12, 15)
        assertTrue("去年同日应算往年今天", isPast(lastYear, today))
    }

    @Test
    fun `今年同日不算往年`() {
        val today = LocalDate.of(2026, 12, 15)
        val sameDay = LocalDate.of(2026, 12, 15)
        assertFalse("今年同日不该算「往年」", isPast(sameDay, today))
    }

    @Test
    fun `今年其他日不算往年`() {
        val today = LocalDate.of(2026, 12, 15)
        assertFalse(isPast(LocalDate.of(2026, 12, 16), today))
        assertFalse(isPast(LocalDate.of(2026, 11, 15), today))
    }

    @Test
    fun `月日不同不命中`() {
        val today = LocalDate.of(2026, 12, 15)
        assertFalse("月不同", isPast(LocalDate.of(2025, 11, 15), today))
        assertFalse("日不同", isPast(LocalDate.of(2025, 12, 14), today))
    }

    @Test
    fun `两年内都能命中`() {
        // LOG_CAP = 730 天 ≈ 2 年，所以最多能回溯 2 年
        val today = LocalDate.of(2026, 12, 15)
        assertTrue("去年", isPast(LocalDate.of(2025, 12, 15), today))
        assertTrue("前年", isPast(LocalDate.of(2024, 12, 15), today))
    }

    @Test
    fun `闰年2月29日不崩`() {
        // 2024 是闰年，2-29 存在；2025/2026 不是闰年
        val today = LocalDate.of(2026, 2, 28)
        // 不应抛异常
        val r = runCatching { isPast(LocalDate.of(2024, 2, 29), today) }
        assertTrue("闰年日期不应抛异常", r.isSuccess)
        assertFalse("2-29 与 2-28 不同日，不应命中", r.getOrDefault(false))

        // 若今年是闰年 2-29
        val leapToday = LocalDate.of(2028, 2, 29)
        assertTrue("2024-02-29 应是 2028-02-29 的往年今天",
            isPast(LocalDate.of(2024, 2, 29), leapToday))
    }

    @Test
    fun `跨年边界1月1日`() {
        val today = LocalDate.of(2027, 1, 1)
        assertTrue("去年 1-1 应命中", isPast(LocalDate.of(2026, 1, 1), today))
        assertFalse("去年 12-31 不命中", isPast(LocalDate.of(2026, 12, 31), today))
    }

    @Test
    fun `排序按年份倒序`() {
        val today = LocalDate.of(2026, 12, 15)
        val entries = listOf(
            LocalDate.of(2024, 12, 15) to "前年",
            LocalDate.of(2025, 12, 15) to "去年",
        ).filter { isPast(it.first, today) }.sortedByDescending { it.first.year }
        assertEquals("最近的年份应在前", "去年", entries[0].second)
        assertEquals("前年", entries[1].second)
    }
}
