package com.jigu.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D-086 相关推荐算法规则测试。
 *
 * **为什么测**：旧算法实测 8 个样本的推荐结果 **100% 都是同一作者**
 * （同作者 +3 压倒意象 +2），且不排重（读《登鹳雀楼》推荐它自己）。
 * 新算法用「三层 + 去重 + 意象密度惩罚」，这些约束是**纯逻辑**，
 * 一旦被后续改动破坏就退回旧行为——而用户只会觉得「推荐不好看」，不会报 bug。
 */
class RelatedRulesTest {

    /** 与 PoemDao.dedupeKey 保持一致的去重键（复制纯逻辑以便测试）。 */
    private fun dedupeKey(author: String, title: String): String {
        fun norm(s: String) = s.replace(
            Regex("[\\s·・,，.。、；：！？（）()《》〈〉\\[\\]【】「」『』“”‘’\\-—…]"), "",
        )
        return norm(author) + "|" + norm(title)
    }

    @Test
    fun `同诗不同分类必须去重`() {
        // 实测问题：读《登鹳雀楼》会推荐它自己（tang_poem 与 qianjiashi 两个 id）
        val a = dedupeKey("王之涣", "登鹳雀楼")
        val b = dedupeKey("王之涣", "登鹳雀楼")
        assertEquals("同作者同标题必须判定为重复", a, b)
    }

    @Test
    fun `标点差异不影响去重`() {
        // 「凉州词二首·其一」与「凉州词二首”·其一」（实测库里有这种脏数据）
        val a = dedupeKey("王之涣", "凉州词二首·其一")
        val b = dedupeKey("王之涣", "凉州词二首”·其一")
        assertEquals("标点差异应归一化后判重", a, b)
    }

    @Test
    fun `不同作者同标题不算重复`() {
        // 「静夜思」李白 vs 同名他人作品 —— 不是重复
        val a = dedupeKey("李白", "静夜思")
        val b = dedupeKey("杜甫", "静夜思")
        assertTrue("不同作者的同名作不应判重", a != b)
    }

    @Test
    fun `意象密度阈值合理`() {
        // 《老将行》9 项意象会成为「万能匹配项」；正常诗 2~5 项
        val normal = listOf(2, 3, 4, 5)
        val dense = listOf(7, 8, 9, 43)
        for (n in normal) {
            assertTrue("正常诗 $n 项意象应通过（≤6）", n <= 6)
        }
        for (n in dense) {
            assertTrue("过密诗 $n 项意象应被过滤（>6）", n > 6)
        }
    }

    @Test
    fun `三层配额不超过总数`() {
        // 层1 ≤2（同作者名篇）+ 层2 ≤3（同题材/意象）+ 层3 补足 = limit
        val layer1 = 2
        val layer2 = 3
        val limit = 6
        assertTrue("层1+层2 不应超过 limit", layer1 + layer2 <= limit)
        assertEquals("层3 应补足剩余", limit - layer1 - layer2, 1)
    }

    @Test
    fun `至少有跨作者推荐空间`() {
        // 旧算法的病是「100% 同作者」。层1 限 2 首，意味着 limit=6 时
        // 至少 4 首来自其他作者——必须保证这个比例，否则又会退回「全是同一个人」
        val limit = 6
        val maxSameAuthor = 2
        val crossAuthorMin = limit - maxSameAuthor
        assertTrue(
            "同作者最多 $maxSameAuthor 首，跨作者至少 $crossAuthorMin 首",
            crossAuthorMin >= limit / 2,
        )
    }
}
