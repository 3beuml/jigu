package com.jigu.app.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 竖排标点映射测试（D-111 / P2-2）。
 *
 * **为什么测**：竖排原本直接丢弃全部标点（`VERTICAL_DROP`），读者看到无标点正文。
 * D-111 改为映射成文楷的竖排标点形式（U+FE10–FE19 / U+FE30–FE4F）。若映射写错
 * （例如左右写反、映射到字体里不存在的码位）不会崩，只会显示成方框或方向错乱。
 */
class VerticalPunctuationTest {

    /** 从 DetailScreen.kt 提取 VERTICAL_PUNCT_MAP 的键值对。 */
    private fun mapPairs(): Map<Char, Char> {
        val src = File(
            System.getProperty("user.dir"),
            "src/main/java/com/jigu/app/ui/detail/DetailScreen.kt",
        ).readText()
        val m = Regex("""VERTICAL_PUNCT_MAP[^=]*=\s*mapOf\((.*?)\n\)""", RegexOption.DOT_MATCHES_ALL)
            .find(src) ?: return emptyMap()
        return Regex("""'(.)' to '(.)'""").findAll(m.groupValues[1])
            .associate { it.groupValues[1][0] to it.groupValues[2][0] }
    }

    /** 从 subset_font.py 确认竖排码位被收入子集。 */
    private fun subsetAddsVerticalForms(): Boolean {
        val root = generateSequence(File(System.getProperty("user.dir"))) { it.parentFile }
            .firstOrNull { File(it, "tools/fonts/subset_font.py").exists() } ?: return false
        val src = File(root, "tools/fonts/subset_font.py").readText()
        return src.contains("0xFE10") && src.contains("0xFE30")
    }

    @Test
    fun `常用标点全部有竖排映射`() {
        val map = mapPairs()
        for (ch in "，。、；：！？（）「」『』《》〈〉“”‘’【】〔〕〖〗…") {
            assertTrue("「$ch」应有竖排映射", map.containsKey(ch))
        }
    }

    @Test
    fun `映射到正确的竖排码位`() {
        val map = mapPairs()
        assertEquals("，应映射到 U+FE10", '︐', map['，'])
        assertEquals("。应映射到 U+FE12", '︒', map['。'])
        assertEquals("、应映射到 U+FE11", '︑', map['、'])
        assertEquals("；应映射到 U+FE14", '︔', map['；'])
        assertEquals("：应映射到 U+FE13", '︓', map['：'])
        assertEquals("！应映射到 U+FE15", '︕', map['！'])
        assertEquals("？应映射到 U+FE16", '︖', map['？'])
        assertEquals("（应映射到 U+FE35", '︵', map['（'])
        assertEquals("）应映射到 U+FE36", '︶', map['）'])
        assertEquals("「应映射到 U+FE41", '﹁', map['「'])
        assertEquals("」应映射到 U+FE42", '﹂', map['」'])
        assertEquals("《应映射到 U+FE3D", '︽', map['《'])
        assertEquals("》应映射到 U+FE3E", '︾', map['》'])
    }

    @Test
    fun `映射值是竖排标点区的码位`() {
        val map = mapPairs()
        for ((src, dst) in map) {
            val cp = dst.code
            assertTrue(
                "「$src」的映射目标 U+${cp.toString(16).uppercase()} 应在竖排标点区（FE10–FE4F）",
                cp in 0xFE10..0xFE4F,
            )
        }
    }

    @Test
    fun `左一右二方向不写反`() {
        val map = mapPairs()
        // 左引号/左括号 → 竖排左形式（﹁ ﹃ ︽ ︵ ︻），右 → 竖排右形式
        assertEquals('﹁', map['「'])
        assertEquals('﹂', map['」'])
        assertEquals('﹃', map['“'])
        assertEquals('﹄', map['”'])
        assertEquals('︽', map['《'])
        assertEquals('︾', map['》'])
        assertEquals('︵', map['（'])
        assertEquals('︶', map['）'])
        assertEquals('︻', map['【'])
        assertEquals('︼', map['】'])
    }

    @Test
    fun `子集字体脚本收录竖排标点码位`() {
        assertTrue(
            "subset_font.py 应把 U+FE10–FE4F 加入字符集，否则竖排码位不在字体里会出方框",
            subsetAddsVerticalForms(),
        )
    }

    @Test
    fun `竖排不再丢弃标点`() {
        val src = File(
            System.getProperty("user.dir"),
            "src/main/java/com/jigu/app/ui/detail/DetailScreen.kt",
        ).readText()
        assertTrue("不应再有 VERTICAL_DROP 丢弃标点", !src.contains("VERTICAL_DROP"))
        assertTrue("应定义 verticalChar 映射函数", src.contains("internal fun verticalChar(ch: Char)"))
        assertTrue("竖排渲染应调用 verticalChar", src.contains("val shown = verticalChar(ch)"))
    }
}
