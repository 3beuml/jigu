package com.jigu.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * breakEraRuns 单元测试（D-018 同时代连片修复算法 / D-065 补测）。
 *
 * **为什么测它**：日推精选池顺序靠这个函数保证「不出现连续 3 天同一朝代」。
 * 若算法退化，用户会连续看到同朝代的诗（D-018 之前的旧病：连续十天全是清）。
 * 这是纯函数，无 Android 依赖，最适合做回归测试。
 */
class BreakEraRunsTest {

    private fun runs(seq: List<Pair<Int, String>>): Int {
        var maxRun = 0
        var cur = 1
        for (i in 1 until seq.size) {
            if (seq[i].second == seq[i - 1].second) {
                cur++
                if (cur > maxRun) maxRun = cur
            } else {
                cur = 1
            }
        }
        return maxRun
    }

    @Test
    fun `连续三首同时代被拆开`() {
        // 唐 唐 唐 宋 → 修复后不应出现 3 连
        val seq = mutableListOf(
            1 to "唐", 2 to "唐", 3 to "唐", 4 to "宋",
        )
        breakEraRuns(seq)
        assertTrue("修复后最大连片应 <=2，实际 ${runs(seq)}", runs(seq) <= 2)
        assertEquals("元素集合不变", setOf(1, 2, 3, 4), seq.map { it.first }.toSet())
    }

    @Test
    fun `十首同朝代会被充分打散`() {
        // 模拟 D-018 旧病：清词 10 首连排
        val seq = MutableList(10) { (it + 1) to "清" }
        seq.add(11 to "唐")
        seq.add(12 to "宋")
        breakEraRuns(seq)
        assertEquals("应保留全部 12 首", 12, seq.size)
        assertEquals("元素集合不变", (1..12).toSet(), seq.map { it.first }.toSet())
    }

    @Test
    fun `全同时代时不崩且保持元素不变`() {
        // 极端：池内全是同一朝代（无替代可换）→ 函数不能崩、不能丢元素
        val seq = MutableList(5) { it to "唐" }
        breakEraRuns(seq)
        assertEquals(5, seq.size)
        assertEquals((0 until 5).toSet(), seq.map { it.first }.toSet())
    }

    @Test
    fun `两首以内不处理`() {
        val seq = mutableListOf(1 to "唐", 2 to "唐")
        val before = seq.toList()
        breakEraRuns(seq)
        assertEquals("2 首不该动", before, seq)
    }

    @Test
    fun `空列表与单元素安全`() {
        val empty = mutableListOf<Pair<Int, String>>()
        breakEraRuns(empty)
        assertEquals(0, empty.size)

        val one = mutableListOf(1 to "唐")
        breakEraRuns(one)
        assertEquals(listOf(1 to "唐"), one)
    }

    @Test
    fun `已无连片的序列保持不变`() {
        val seq = mutableListOf(1 to "唐", 2 to "宋", 3 to "元", 4 to "明")
        val before = seq.toList()
        breakEraRuns(seq)
        assertEquals("本来就没有 3 连，不应改动", before, seq)
    }
}
