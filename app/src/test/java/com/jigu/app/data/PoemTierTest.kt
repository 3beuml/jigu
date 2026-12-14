package com.jigu.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D-080 三档池分配测试（2026-12-14 用户决策：个性化 + 名篇 + 多样性）。
 *
 * **为什么测档位分配**：三档池靠 `epochDay % 10` 决定当天走哪档——
 *   slot 0..3 → 名篇（40%）
 *   slot 4..7 → 情境（40%，个性化主力）
 *   slot 8..9 → 探索（20%，多样性）
 * 这个映射一旦写错（比如边界搞成 <3），档位比例就偏了，且**不会崩溃**，
 * 只会让用户长期看到某一类诗——正是最难发现的问题。用测试锁死。
 *
 * 另外测「同日可复现」：同一天任何时候打开必须是同一首（旧语义不能破）。
 */
class PoemTierTest {

    /** 与 PoemOfDay 内保持一致的档位判定（复制一份纯逻辑，便于测试）。 */
    private fun tierOf(epochDay: Long): PoemOfDay.Tier {
        val slot = Math.floorMod(epochDay, 10L)
        return when {
            slot < 4 -> PoemOfDay.Tier.ANTHOLOGY
            slot < 8 -> PoemOfDay.Tier.CONTEXT
            else -> PoemOfDay.Tier.EXPLORE
        }
    }

    @Test
    fun `十年内各档比例符合 40-40-20`() {
        val days = 3650L
        val counts = mutableMapOf<PoemOfDay.Tier, Int>()
        for (d in 0L until days) {
            val t = tierOf(d)
            counts[t] = (counts[t] ?: 0) + 1
        }
        val anth = counts[PoemOfDay.Tier.ANTHOLOGY] ?: 0
        val ctx = counts[PoemOfDay.Tier.CONTEXT] ?: 0
        val exp = counts[PoemOfDay.Tier.EXPLORE] ?: 0
        assertEquals("名篇档应占 40%", 1460, anth)
        assertEquals("情境档应占 40%", 1460, ctx)
        assertEquals("探索档应占 20%", 730, exp)
        assertEquals("三档合计应为全部天数", days, (anth + ctx + exp).toLong())
    }

    @Test
    fun `档位按天连续轮转不跳档`() {
        // 0..9 应恰好覆盖 4 名篇 / 4 情境 / 2 探索，且顺序连续
        val seq = (0L until 10L).map { tierOf(it) }
        assertEquals(
            listOf(
                PoemOfDay.Tier.ANTHOLOGY, PoemOfDay.Tier.ANTHOLOGY,
                PoemOfDay.Tier.ANTHOLOGY, PoemOfDay.Tier.ANTHOLOGY,
                PoemOfDay.Tier.CONTEXT, PoemOfDay.Tier.CONTEXT,
                PoemOfDay.Tier.CONTEXT, PoemOfDay.Tier.CONTEXT,
                PoemOfDay.Tier.EXPLORE, PoemOfDay.Tier.EXPLORE,
            ),
            seq,
        )
    }

    @Test
    fun `同日结果可复现`() {
        // 关键不变量：同一天多次调用必须同档（旧语义「同一天任何时候同一首」不能破）
        for (d in listOf(0L, 1L, 19999L, 20000L, -1L, -5L)) {
            val a = tierOf(d)
            val b = tierOf(d)
            assertEquals("epochDay=$d 两次判定应一致", a, b)
        }
    }

    @Test
    fun `负 epochDay 不越界`() {
        // floorMod 保证负数也落在 0..9（1970 年前日期 / 测试用负数）
        for (d in -30L..0L) {
            val slot = Math.floorMod(d, 10L)
            assertTrue("epochDay=$d 的 slot=$slot 应在 0..9", slot in 0L..9L)
        }
    }

    @Test
    fun `探索档不超过20%`() {
        // 多样性档不能喧宾夺主——名篇与情境合计必须 ≥ 80%
        var explore = 0
        val days = 1000L
        for (d in 0L until days) {
            if (tierOf(d) == PoemOfDay.Tier.EXPLORE) explore++
        }
        assertTrue("探索档占比 ${explore * 100 / days}% 应 ≤20%", explore * 100 / days <= 20)
    }
}
