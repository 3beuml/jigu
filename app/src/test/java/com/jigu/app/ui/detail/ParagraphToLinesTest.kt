package com.jigu.app.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 排版分句单元测试（P排-1 句读成行 / D-065 补测）。
 *
 * **为什么测它**：`paragraphToLines` 决定详情页每一行显示什么。若分句退化，
 * 会出现「一行太长撑破屏幕」「标点被切到行首」「内容丢失」——这些不崩但很显眼。
 * 纯函数，无 Android 依赖。
 */
class ParagraphToLinesTest {

    @Test
    fun `短句整句成行`() {
        val lines = paragraphToLines("床前明月光，疑是地上霜。")
        assertEquals(1, lines.size)
        assertEquals("床前明月光，疑是地上霜。", lines[0])
    }

    @Test
    fun `多句按句号拆行`() {
        val lines = paragraphToLines("白日依山尽。黄河入海流。", maxSentence = 6)
        assertEquals("两句应拆成两行", 2, lines.size)
        assertEquals("白日依山尽。", lines[0])
        assertEquals("黄河入海流。", lines[1])
    }

    @Test
    fun `超长句按逗号拆行且保留逗号`() {
        val long = "这是一句非常非常长的句子，长到必须拆开，否则会撑破屏幕。"
        val lines = paragraphToLines(long, maxSentence = 10)
        assertTrue("应拆成多行", lines.size > 1)
        lines.forEach { assertTrue("每行不应超长太多: $it", it.length <= 20) }
        // 除末行外，每行应以逗号结尾（拆分时保留逗号）
        lines.dropLast(1).forEach {
            assertTrue("拆分行应以逗号结尾: $it", it.endsWith("，"))
        }
    }

    @Test
    fun `内容不丢失`() {
        val text = "落霞与孤鹜齐飞，秋水共长天一色。渔舟唱晚，响穷彭蠡之滨。"
        val lines = paragraphToLines(text, maxSentence = 8)
        val joined = lines.joinToString("")
        // 去掉标点与空白后应完全一致（只允许拆分点变化）
        val norm = { s: String -> s.filter { it !in "，。！？；：、,.!?;:" && !it.isWhitespace() } }
        assertEquals("拆分后正文不应丢失", norm(text), norm(joined))
    }

    @Test
    fun `空串与纯标点安全`() {
        assertEquals(0, paragraphToLines("").size)
        assertEquals(0, paragraphToLines("　　").size)
        assertEquals(0, paragraphToLines("。").size)
    }

    @Test
    fun `句末引号不单独成行`() {
        // 古文常以「。」收尾，切分会把闭合引号切成碎片 → 应并回前句
        val lines = paragraphToLines("学而时习之，不亦说乎？」", maxSentence = 20)
        assertTrue("不应产生只有引号的行: $lines", lines.none { it.trim() == "」" })
    }

    @Test
    fun `无标点长串按定长硬切`() {
        val noPunct = "天地玄黄宇宙洪荒日月盈昃辰宿列张寒来暑往秋收冬藏"
        val lines = paragraphToLines(noPunct, maxSentence = 8)
        assertTrue("无标点长串应硬切成多行", lines.size > 1)
        val joined = lines.joinToString("")
        assertEquals("硬切不应丢字", noPunct, joined)
    }
}
