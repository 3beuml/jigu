package com.jigu.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Categories 单元测试（D-060 分类集中 / D-065 补测）。
 *
 * **为什么测它**：分类清单散落曾是 D-056 的痛点（加 liechao_shi 改了 4 处）。
 * 集中后若某个集合漏项或写错分类名，会导致「书架上没这本书」「搜索搜不到」「作者索引缺人」，
 * 且这类 bug 不会崩溃、只会静默失效——正是最需要测试锁住的类型。
 */
class CategoriesTest {

    @Test
    fun `诗词域不含词曲`() {
        assertFalse("词不应混入诗词域", Categories.POEM_CATS.contains(Categories.CI))
        assertTrue(Categories.POEM_CATS.contains(Categories.TANG_POEM))
    }

    @Test
    fun `词曲域独立`() {
        assertTrue(Categories.CI_CATS.contains(Categories.CI))
        assertTrue(Categories.CI_CATS.contains(Categories.YUAN_QU))
        assertFalse("诗不应混入词曲域", Categories.CI_CATS.contains(Categories.TANG_POEM))
    }

    @Test
    fun `诗词全域等于诗词域加词曲域加诗话`() {
        // D-078：诗话词话移入诗词域（它是诗词评论），故 POETRY_ALL 多一个 SHIHUA
        assertEquals(
            "POETRY_ALL 必须是两个子域 + 诗话的并集（D-044 作者索引同一份清单，D-078 诗话归此）",
            Categories.POEM_CATS + Categories.CI_CATS + setOf(Categories.SHIHUA),
            Categories.POETRY_ALL,
        )
    }

    @Test
    fun `三域互不重叠`() {
        assertTrue("诗与词不应重叠", (Categories.POEM_CATS intersect Categories.CI_CATS).isEmpty())
        assertTrue("诗与文不应重叠", (Categories.POEM_CATS intersect Categories.WEN_CATS).isEmpty())
        assertTrue("词与文不应重叠", (Categories.CI_CATS intersect Categories.WEN_CATS).isEmpty())
    }

    @Test
    fun `明诗列朝诗集在诗词域内`() {
        // D-056 新增分类，若漏加会导致明诗在作者索引/搜索里消失
        assertTrue(Categories.POEM_CATS.contains(Categories.LIECHAO_SHI))
        assertTrue(Categories.POETRY_ALL.contains(Categories.LIECHAO_SHI))
    }

    @Test
    fun `D-078 已下架古文集合与保留集合互斥且完整`() {
        // 批23 三本（管子/吕览/韩非）在 D-078 被下架——数据仍在库，
        // 但不再出现在古文书架/WEN_CATS；它们必须落在 WEN_RETIRED 里，
        // 否则会变成「哪边都不属于」的孤儿分类（搜索/收藏兜底会失效）。
        assertFalse("管子已下架，不应在 WEN_CATS",
            Categories.WEN_CATS.contains(Categories.GUANZI))
        assertTrue("管子应在下架集",
            Categories.WEN_RETIRED.contains(Categories.GUANZI))
        assertTrue("吕览应在下架集",
            Categories.WEN_RETIRED.contains(Categories.LVSHI))
        assertTrue("韩非应在下架集",
            Categories.WEN_RETIRED.contains(Categories.HANFEIZI))
        // 两个集合不可重叠，否则「保留又下架」自相矛盾
        assertTrue("WEN_CATS 与 WEN_RETIRED 不可重叠",
            Categories.WEN_CATS.intersect(Categories.WEN_RETIRED).isEmpty())
    }

    @Test
    fun `批22 两本在古文域内`() {
        assertTrue(Categories.WEN_CATS.contains(Categories.ZHUANGZI))
        assertTrue(Categories.WEN_CATS.contains(Categories.SHISHUO))
    }

    @Test
    fun `散文类目即古文域`() {
        assertEquals("PROSE_CATS 应与 WEN_CATS 同源（详情页段落目录用）",
            Categories.WEN_CATS, Categories.PROSE_CATS)
    }

    @Test
    fun `sqlInParen 生成合法 IN 列表`() {
        val sql = Categories.sqlInParen(Categories.CURATED_CATS)
        assertTrue("应以 ( 开头", sql.startsWith("("))
        assertTrue("应以 ) 结尾", sql.endsWith(")"))
        assertTrue("每项应加单引号", sql.contains("'shijing'"))
        assertFalse("不应有空格分隔", sql.contains(", "))
    }

    @Test
    fun `精选池白名单不含古文类`() {
        // D-011：古文不整篇上今日页，只经名句种子进池
        assertFalse(Categories.CURATED_CATS.contains(Categories.GUWEN))
        assertFalse(Categories.CURATED_CATS.contains(Categories.SHIJI))
    }

    @Test
    fun `分类常量值唯一无重复`() {
        // 收集所有 const val 的分类值，检查无重复（防复制粘贴时写错）
        val all = listOf(
            Categories.SHIJING, Categories.CHUCI, Categories.HAN_WEI, Categories.GUSHI19,
            Categories.GUSHIYUAN, Categories.QIANJIASHI, Categories.TANG_POEM,
            Categories.SONG_POEM, Categories.YUAN_SHI, Categories.QING_SHI,
            Categories.LIECHAO_SHI, Categories.YUEFU, Categories.CI, Categories.TANG_CI,
            Categories.WUDAI_CI, Categories.QING_CI, Categories.JINYUAN_CI,
            Categories.JINSANBAI_CI, Categories.YUAN_QU, Categories.GUWEN,
            Categories.LUNYU, Categories.SISHU, Categories.MENGXUE, Categories.SHIJI,
            Categories.ZUOZHUAN, Categories.GUOYU, Categories.ZHANGUOCE,
            Categories.LAOZI, Categories.ZHUANGZI, Categories.LIEZI, Categories.MOZI,
            Categories.XUNZI, Categories.HANFEIZI, Categories.SUNZI, Categories.HUAI_NANZI,
            Categories.LVSHI, Categories.GUANZI, Categories.YANZI, Categories.SHANGJUNSHU,
            Categories.SHISHUO, Categories.YOUMENGYING,
        )
        assertEquals("分类值不应有重复", all.size, all.distinct().size)
    }
}
