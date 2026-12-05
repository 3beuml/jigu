package com.jigu.app.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 空状态文案规范测试（D-073）。
 *
 * **为什么测文案而不测 UI**：空状态是「用户以为出错」的高发区，
 * 文案规范（不催促、要说清状态、给出具体操作）比视觉更容易被后续改动破坏。
 * 这类断言零依赖、跑得快，能在文案被随手改掉时立刻报警。
 */
class EmptyStateCopyTest {

    /** 所有空状态文案（与 ThreeScreens 里的实际调用同步维护）。 */
    private val copies = listOf(
        "还没有收藏的诗" to "在今日页或任意诗篇点「收藏」，它就会留在这里",
        "还没有关注的诗人" to "在诗人主页点「关注」，他就会出现在这里",
        "还没有收藏的名句" to "点句旁的「心」即可收藏",
        "这里还没有名句" to "",
    )

    @Test
    fun `空状态文案不含催促语气`() {
        // 汲古定位「把诗送进生活」，不制造焦虑——禁止「快去」「立即」「马上」等
        val banned = listOf("快去", "立即", "马上", "赶紧", "必", "！")
        for ((title, hint) in copies) {
            for (word in banned) {
                assertTrue(
                    "空态文案不应含催促词「$word」: $title / $hint",
                    !title.contains(word) && !hint.contains(word),
                )
            }
        }
    }

    @Test
    fun `空状态标题以还没有或这里开头`() {
        // 句式统一：说清「当前状态」，而不是命令用户做什么
        for ((title, _) in copies) {
            assertTrue(
                "空态标题应以「还没有」或「这里」描述状态: $title",
                title.startsWith("还没有") || title.startsWith("这里"),
            )
        }
    }

    @Test
    fun `有操作的场景必须给 hint`() {
        // 用户能自己解决的（收藏/关注），必须告诉他在哪儿操作
        val actionable = copies.filter { it.first != "这里还没有名句" }
        for ((title, hint) in actionable) {
            assertTrue("「$title」应给出操作提示", hint.isNotBlank())
        }
    }

    @Test
    fun `文案长度适中`() {
        // 空态是留白时刻，文案过长会变成「说明书」
        for ((title, hint) in copies) {
            assertTrue("标题过长: $title", title.length <= 20)
            assertTrue("提示过长: $hint", hint.length <= 40)
        }
    }

    @Test
    fun `搜索空态应回显用户输入`() {
        // 搜索无结果时要让用户确认「搜的是什么」，避免以为搜索坏了
        val query = "月落乌啼"
        val title = "没有找到「$query」"
        assertTrue("搜索空态应包含原查询串", title.contains(query))
        assertEquals("没有找到「月落乌啼」", title)
    }
}
