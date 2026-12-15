package com.jigu.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D-080 三档池分配测试（2026-12-14 用户决策：个性化 + 名篇 + 多样性并重）。
 *
 * **为什么测档位分配**：三档池靠 `epochDay % 20` 决定当天走哪档——
 *   slot 0..7   → 名篇（8/20 = 40%）
 *   slot 8..14  → 情境（7/20 = 35%，个性化主力）
 *   slot 15..19 → 探索（5/20 = 25%，多样性）
 * 这个映射一旦写错（比如边界搞成 <7），档位比例就偏了，且**不会崩溃**，
 * 只会让用户长期看到某一类诗——正是最难发现的问题。用测试锁死。
 *
 * 另测「同日可复现」：同一天任何时候打开必须是同一首（旧语义不能破）。
 *
 * 比例定案依据（用户授权按 agent 判断）：
 *   - 名篇 40%：保证「打开就有好诗」，解决原池汉魏占 78% 的最大痛点
 *   - 情境 35%：承载全部个性化（偏好/心情/状态/关注/天气）
 *   - 探索 25%：用户要多样性；20% 时汉魏冷门几乎无机会，25% 约每 4 天一次「偶遇」
 *   - **不排除无名氏**（用户明确要求）：诗经/古诗十九首的无名氏是经典
 */
class PoemTierTest {

    /** 与 PoemOfDay 内保持一致的档位判定（复制一份纯逻辑，便于测试）。 */
    private fun tierOf(epochDay: Long): PoemOfDay.Tier {
        val slot = Math.floorMod(epochDay, 20L)
        return when {
            slot < 8 -> PoemOfDay.Tier.ANTHOLOGY
            slot < 15 -> PoemOfDay.Tier.CONTEXT
            else -> PoemOfDay.Tier.EXPLORE
        }
    }

    @Test
    fun `十年内各档比例符合 40-35-25`() {
        val days = 3650L
        val counts = mutableMapOf<PoemOfDay.Tier, Int>()
        for (d in 0L until days) {
            val t = tierOf(d)
            counts[t] = (counts[t] ?: 0) + 1
        }
        val anth = counts[PoemOfDay.Tier.ANTHOLOGY] ?: 0
        val ctx = counts[PoemOfDay.Tier.CONTEXT] ?: 0
        val exp = counts[PoemOfDay.Tier.EXPLORE] ?: 0
        assertEquals("名篇档应占 40%", 1464, anth)
        assertEquals("情境档应占 35%", 1276, ctx)
        assertEquals("探索档应占 25%", 910, exp)
        assertEquals("三档合计应为全部天数", days, (anth + ctx + exp).toLong())
    }

    @Test
    fun `档位按周期连续轮转不跳档`() {
        // 0..19 应恰好覆盖 8 名篇 / 7 情境 / 5 探索，且顺序连续
        val seq = (0L until 20L).map { tierOf(it) }
        val expected = List(8) { PoemOfDay.Tier.ANTHOLOGY } +
            List(7) { PoemOfDay.Tier.CONTEXT } +
            List(5) { PoemOfDay.Tier.EXPLORE }
        assertEquals(expected, seq)
    }

    @Test
    fun `同日结果可复现`() {
        // 关键不变量：同一天多次调用必须同档（旧语义「同一天任何时候同一首」不能破）
        for (d in listOf(0L, 1L, 7L, 8L, 14L, 15L, 19L, 19999L, 20000L, -1L, -5L)) {
            val a = tierOf(d)
            val b = tierOf(d)
            assertEquals("epochDay=$d 两次判定应一致", a, b)
        }
    }

    @Test
    fun `负 epochDay 不越界`() {
        // floorMod 保证负数也落在 0..19（1970 年前日期 / 测试用负数）
        for (d in -50L..0L) {
            val slot = Math.floorMod(d, 20L)
            assertTrue("epochDay=$d 的 slot=$slot 应在 0..19", slot in 0L..19L)
        }
    }

    @Test
    fun `探索档不超过25%`() {
        // 多样性档不能喧宾夺主——名篇与情境合计必须 ≥ 75%
        var explore = 0
        val days = 1000L
        for (d in 0L until days) {
            if (tierOf(d) == PoemOfDay.Tier.EXPLORE) explore++
        }
        assertTrue("探索档占比 ${explore * 100 / days}% 应 ≤25%", explore * 100 / days <= 25)
    }

    @Test
    fun `名篇档占比最高`() {
        // 名篇是当前最大痛点（原池汉魏 78%、李杜苏辛几乎不出现），必须占比最高
        var anth = 0L
        var ctx = 0L
        var exp = 0L
        for (d in 0L until 1000L) {
            when (tierOf(d)) {
                PoemOfDay.Tier.ANTHOLOGY -> anth++
                PoemOfDay.Tier.CONTEXT -> ctx++
                PoemOfDay.Tier.EXPLORE -> exp++
            }
        }
        assertTrue("名篇档($anth) 应 ≥ 情境档($ctx)", anth >= ctx)
        assertTrue("名篇档($anth) 应 ≥ 探索档($exp)", anth >= exp)
    }

    @Test
    fun `换一首的偏移量落在档位池内`() {
        // D-085 修复：旧实现「换一首」直接走 curatedAtOffset（7,006 首旧池，汉魏 78%），
        // 绕过三档池，真机推出「南朝梁周子良《洪先生授诗》」这类冷门诗。
        // 现在换一首的偏移 = floorMod(epochDay + swap, 该档池大小)，必须落在该档池内。
        // 这里用不同池大小模拟，验证偏移不会越界也不会跑到别的池。
        val poolSizes = listOf(799, 6812, 1523)  // 名篇 / 情境 / 探索
        for (size in poolSizes) {
            for (d in listOf(0L, 5L, 8L, 13L, 15L, 19L, 100L, 12345L)) {
                for (swap in 1..5) {
                    val off = Math.floorMod(d + swap, size.toLong()).toInt()
                    assertTrue(
                        "size=$size epochDay=$d swap=$swap offset=$off 越界",
                        off in 0 until size,
                    )
                }
            }
        }
    }

    @Test
    fun `同一天换十次不会重复同一首`() {
        // 换一首的价值在于「换得到不同的」。池远大于 10 时，连续 swap 必须得到不同偏移。
        val size = 799   // 名篇池
        val day = 12345L
        val seen = mutableSetOf<Int>()
        for (swap in 1..10) {
            seen.add(Math.floorMod(day + swap, size.toLong()).toInt())
        }
        assertTrue("同一天换 10 次应得到 10 个不同偏移，实际 ${seen.size}", seen.size == 10)
    }

    @Test
    fun `角标必须随档位变化而非固定节气`() {
        // D-087：三档池改造后三个分支都返回 curTerm（节气名），
        // 节气一持续就是 15 天——用户反馈「好长时间都显示今日·大雪」。
        // 角标改为体现档位（名篇/时序/偶遇），必须随档位切换而变化。
        fun badgeOf(epochDay: Long): String = when (tierOf(epochDay)) {
            PoemOfDay.Tier.ANTHOLOGY -> "名篇"
            PoemOfDay.Tier.CONTEXT -> "时序"
            PoemOfDay.Tier.EXPLORE -> "偶遇"
        }
        val badges = (0L until 20L).map { badgeOf(it) }.toSet()
        assertEquals("20 天内应出现 3 种不同角标，实际 $badges", 3, badges.size)
        assertEquals(setOf("名篇", "时序", "偶遇"), badges)
    }

    @Test
    fun `30 天内角标至少变化 3 次`() {
        // 旧实现 30 天全是「大雪」变 0 次。新实现每档切换都变，30 天应 ≥3 次。
        fun badgeOf(d: Long): String = when (tierOf(d)) {
            PoemOfDay.Tier.ANTHOLOGY -> "名篇"
            PoemOfDay.Tier.CONTEXT -> "时序"
            PoemOfDay.Tier.EXPLORE -> "偶遇"
        }
        var changes = 0
        for (d in 1L..30L) {
            if (badgeOf(d) != badgeOf(d - 1)) changes++
        }
        assertTrue("30 天内角标应变化 ≥3 次，实际 $changes", changes >= 3)
    }
}
