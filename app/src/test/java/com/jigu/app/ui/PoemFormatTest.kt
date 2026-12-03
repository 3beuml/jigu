package com.jigu.app.ui

import com.jigu.app.data.PoemsDb
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 署名归一单元测试（D-012 单一出口 / D-065 补测）。
 *
 * **为什么测它**：D-012 记载「今日页/详情/分享卡各写一套，还曾把意象串、异文行误读到署名位」。
 * 这是全 App 的署名唯一出口，退化会让多个页面同时显示错署名。
 * 纯函数，无 Android 依赖。
 */
class PoemFormatTest {

    private fun poem(
        dynasty: String = "",
        era: String = "",
        author: String = "",
        title: String = "静夜思",
        category: String = "tang_poem",
        chapter: String = "",
        section: String = "",
        genre: String = "",
    ) = PoemsDb.Poem(
        id = 1, category = category, title = title, author = author, brief = "",
        rhythmic = "", chapter = chapter, section = section, paragraphs = emptyList(),
        tags = emptyList(), notes = emptyList(), body = "", dynasty = dynasty,
        imagery = emptyList(), famousLine = "", type = "", era = era, genre = genre,
    )

    @Test
    fun `朝代与作者正常拼接`() {
        assertEquals("唐 · 李白", signatureOf(poem(dynasty = "唐", author = "李白")))
    }

    @Test
    fun `朝代为空只留作者`() {
        assertEquals("李白", signatureOf(poem(author = "李白")))
    }

    @Test
    fun `朝代空但 era 有值时用 era 兜底`() {
        assertEquals("唐 · 李白", signatureOf(poem(era = "唐", author = "李白")))
    }

    @Test
    fun `作者为空显示佚名`() {
        assertEquals("唐 · 佚名", signatureOf(poem(dynasty = "唐")))
    }

    @Test
    fun `带题版应含书名号`() {
        assertEquals(
            "唐 · 李白《静夜思》",
            signatureWithTitle(poem(dynasty = "唐", author = "李白", title = "静夜思")),
        )
    }

    @Test
    fun `诗经小字补卷节`() {
        val p = poem(category = "shijing", chapter = "国风", section = "周南")
        assertEquals("国风·周南", attributionSubtitle(p))
    }

    @Test
    fun `古文小字补文体`() {
        val p = poem(category = "guwen", genre = "杂记")
        assertEquals("杂记", attributionSubtitle(p))
    }

    @Test
    fun `其他分类无小字`() {
        assertEquals("", attributionSubtitle(poem(category = "tang_poem")))
    }

    @Test
    fun `署名不含意象或异文等误读字段`() {
        // 回归 D-012 的旧 bug：曾把 imagery / 异文串读进署名位
        val p = poem(dynasty = "唐", author = "李白")
        val sig = signatureOf(p)
        assertEquals("不能出现多余分隔符", 1, sig.count { it == '·' })
    }
}
