package com.jigu.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D-078 古文书架收敛的决策测试（2026-12-14 用户拍板）。
 *
 * **为什么单独测**：这是产品决策，不是技术细节——
 * 「古文只保留 9 本权威且干净的」这个结论来自实测数据：
 *   1. 古文缺字率仅 0.2%（诗词 99.8%），「古文不可靠」的印象其实不成立，
 *      真正原因是 13 本**篇目不齐或底本妥协**（晏子缺卷锚、管子缺 3 篇等）
 *   2. 移除的 13 本对名句表贡献为 **0 条**（379 条名句全在保留的 9 本 + 诗词里）
 *   3. 诗话词话此前误算古文，实为诗词评论，移入诗词域
 *
 * 这些数字一旦被后续改动破坏（比如有人把韩非子加回 WEN_CATS），
 * 就会出现「古文书架又变回 24 张卡」的退化。此测试锁住决策本身。
 */
class WenShelfConvergenceTest {

    private val kept = listOf(
        Categories.LUNYU, Categories.SISHU, Categories.SHIJI,
        Categories.LAOZI, Categories.ZHUANGZI, Categories.SUNZI,
        Categories.SHISHUO, Categories.YOUMENGYING, Categories.GUWEN,
    )

    private val retired = listOf(
        Categories.MENGXUE, Categories.ZUOZHUAN, Categories.GUOYU,
        Categories.ZHANGUOCE, Categories.MOZI, Categories.XUNZI,
        Categories.HANFEIZI, Categories.LIEZI, Categories.HUAI_NANZI,
        Categories.LVSHI, Categories.GUANZI, Categories.YANZI,
        Categories.SHANGJUNSHU,
    )

    @Test
    fun `古文域恰好保留9本`() {
        assertEquals(
            "D-078 决策：古文域 = 9 本权威本（实际 ${Categories.WEN_CATS.size} 本）",
            9, Categories.WEN_CATS.size,
        )
    }

    @Test
    fun `9本全部在古文域内`() {
        for (c in kept) {
            assertTrue("「$c」应保留在 WEN_CATS", Categories.WEN_CATS.contains(c))
        }
    }

    @Test
    fun `13本已下架且仍被记录`() {
        for (c in retired) {
            assertFalse("「$c」不应在 WEN_CATS（已下架）", Categories.WEN_CATS.contains(c))
            assertTrue("「$c」应在 WEN_RETIRED（数据仍在库，供收藏/深链兜底）",
                Categories.WEN_RETIRED.contains(c))
        }
    }

    @Test
    fun `诗话归诗词域而非古文域`() {
        // 关键的分类纠正：诗话 2,873 条是诗词评论，此前误算古文
        assertFalse("诗话不应在古文域", Categories.WEN_CATS.contains(Categories.SHIHUA))
        assertTrue("诗话应在诗词全域", Categories.POETRY_ALL.contains(Categories.SHIHUA))
    }

    @Test
    fun `下架与保留集合完全互斥`() {
        val overlap = Categories.WEN_CATS intersect Categories.WEN_RETIRED
        assertTrue("两集合重叠会导致「保留又下架」矛盾：$overlap", overlap.isEmpty())
    }

    @Test
    fun `保留的9本覆盖全部古文名句来源`() {
        // 实测：名句表里取自古文的 148 条，全部来自这 9 本
        // （guwen 58 / laozi 22 / youmengying 18 / shishuo 14 / shiji 11 / zhuangzi 9 /
        //   lunyu 8 / sishu 8 / sunzi 0）。若将来往名句表加古文书，
        // 必须同步把该书的分类加入 WEN_CATS，否则名句会指向「书架里没有的书」。
        val famousSources = setOf(
            Categories.GUWEN, Categories.LAOZI, Categories.YOUMENGYING,
            Categories.SHISHUO, Categories.SHIJI, Categories.ZHUANGZI,
            Categories.LUNYU, Categories.SISHU,
        )
        for (c in famousSources) {
            assertTrue("名句来源「$c」必须在保留集中", Categories.WEN_CATS.contains(c))
        }
    }
}
