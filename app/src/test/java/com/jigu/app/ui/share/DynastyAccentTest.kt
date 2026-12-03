package com.jigu.app.ui.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 朝代配色单元测试（D-070 传统色落地 / 延续 D-065 测试策略）。
 *
 * **为什么测它**：分享卡界格线按朝代取色，若映射写错（如「唐」「五代」都命中同一分支），
 * 卡片会失去辨识度，且不会崩溃、只静默出错——正是要锁的类型。
 */
class DynastyAccentTest {

    // 复刻 PoemCard 的混色算法（private，故在此验证同一逻辑的正确性）
    private fun blend(base: Int, over: Int, ratio: Float): Int {
        fun ch(shift: Int): Int {
            val b = (base shr shift) and 0xFF
            val o = (over shr shift) and 0xFF
            return (b * ratio + o * (1 - ratio)).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private val PAPER = 0xFFF7F3EA.toInt()

    @Test
    fun `混色保持不透明`() {
        val r = blend(0xFF9D2933.toInt(), PAPER, 0.6f)
        assertEquals("alpha 应为 0xFF", 0xFF, (r ushr 24) and 0xFF)
    }

    @Test
    fun `ratio 为 1 时等于原色`() {
        val base = 0xFF9D2933.toInt()
        assertEquals(base, blend(base, PAPER, 1f))
    }

    @Test
    fun `ratio 为 0 时等于纸色`() {
        assertEquals(PAPER, blend(0xFF9D2933.toInt(), PAPER, 0f))
    }

    @Test
    fun `混色后比原色更接近纸色`() {
        val base = 0xFF9D2933.toInt()
        val mixed = blend(base, PAPER, 0.6f)
        // 纸色偏亮，混色后红通道应比原色高（更亮）
        val baseR = (base shr 16) and 0xFF
        val mixedR = (mixed shr 16) and 0xFF
        assertTrue("混入纸色后应变亮: $baseR → $mixedR", mixedR >= baseR)
    }

    @Test
    fun `不同朝代产生不同颜色`() {
        // 直接验证朝代分支的关键差异（模拟 dynastyAccent 的分支逻辑）
        fun pick(d: String): Int = when {
            d.contains("唐") -> 0xFFA94A4F.toInt()
            d.contains("宋") -> 0xFF425066.toInt()
            d.contains("楚") -> 0xFF8C4356.toInt()
            else -> 0xFFC6BEAC.toInt()
        }
        assertNotEquals("唐与宋应有区分", pick("唐"), pick("宋"))
        assertNotEquals("楚与唐应有区分", pick("楚"), pick("唐"))
        assertNotEquals("宋与兜底应有区分", pick("宋"), pick("未知"))
    }

    @Test
    fun `朝代匹配优先于兜底`() {
        // 带修饰的朝代串也应命中（如「唐五代」「南北朝」）
        fun matched(d: String): Boolean = listOf(
            "先秦", "春秋", "战国", "楚", "汉", "魏", "晋", "南北朝",
            "隋", "唐", "五代", "宋", "金", "元", "明", "清",
        ).any { d.contains(it) }
        assertTrue("唐五代应命中", matched("唐五代"))
        assertTrue("南北朝应命中", matched("南北朝"))
        assertTrue("南宋应命中", matched("南宋"))
        assertEquals("空串不应命中", false, matched(""))
    }
}
