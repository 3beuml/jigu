package com.jigu.app.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 字号调节测试（D-112 / P2-4）。
 *
 * **为什么测**：`poemFontSize` 的 `baseSize` 是用户字号档位（22/25/29/33），
 * 长篇降档按相对差值、屏宽拟合有下限 18sp。档位/降档/拟合三者叠加易算错，
 * 错了不崩，只是「调了大字没变大」或「太小看不清」。
 */
class TextScaleTest {

    @Test
    fun `默认档位保持 25sp 行为不变`() {
        // 普通诗（4 句 5 言）：屏宽 400dp、最长 7 字 → 25sp
        assertEquals(25, poemFontSize(400f, 7, 4))
        // 长篇：>28 行 → 19sp；>18 行 → 21sp（与旧行为一致）
        assertEquals(19, poemFontSize(400f, 7, 30, longForm = true))
        assertEquals(21, poemFontSize(400f, 7, 20, longForm = true))
    }

    @Test
    fun `四档字号各有对应基准值`() {
        assertEquals(22, poemFontSize(400f, 7, 4, baseSize = 22))
        assertEquals(25, poemFontSize(400f, 7, 4, baseSize = 25))
        assertEquals(29, poemFontSize(400f, 7, 4, baseSize = 29))
        assertEquals(33, poemFontSize(400f, 7, 4, baseSize = 33))
    }

    @Test
    fun `大字号下长篇仍保持小一档`() {
        // baseSize=29：长篇 >28 行 → 29-6=23；>18 行 → 29-4=25
        assertEquals(23, poemFontSize(400f, 7, 30, longForm = true, baseSize = 29))
        assertEquals(25, poemFontSize(400f, 7, 20, longForm = true, baseSize = 29))
    }

    @Test
    fun `屏宽拟合对大字号仍生效且下限 18sp`() {
        // 屏宽 300dp / 最长 20 字 → fit = (300-48)/(20+1.5)=11 → 但下限 18
        val size = poemFontSize(300f, 20, 4, baseSize = 33)
        assertTrue("超大字号遇到窄屏应被拟合压小，且不低于 18: $size", size in 18..33)
        assertEquals(18, size)
    }

    @Test
    fun `默认与小字号保持原句读组不变`() {
        // 小/标准字号（≤25）：每行预算仍是 18 字（P排-1 原行为）
        assertEquals(18, lineBudgetFor(400f, 22))
        assertEquals(18, lineBudgetFor(400f, 25))
    }

    @Test
    fun `大字号按屏宽收窄每行字数`() {
        // 大（29）→ 约 11 字/行；特大（33）→ 约 9 字/行（400dp 屏）
        val big = lineBudgetFor(400f, 29)
        val xbig = lineBudgetFor(400f, 33)
        assertTrue("大字号每行应比默认短: $big", big in 6..14)
        assertTrue("特大字号每行应更短: $xbig", xbig < big && xbig >= 6)
    }

    @Test
    fun `超窄屏下每行预算有下限`() {
        // 极窄屏 + 特大字号：预算不得低于 6（否则一字一行，无法阅读）
        assertEquals(6, lineBudgetFor(200f, 33))
    }

    @Test
    fun `字号档位读写已接到设置`() {
        val s = File(
            System.getProperty("user.dir"),
            "src/main/java/com/jigu/app/data/JiguSettings.kt",
        ).readText()
        assertTrue("JiguSettings 应有 TextScale 枚举", s.contains("enum class TextScale"))
        assertTrue("应有 textScale() 读取", s.contains("fun textScale(context: Context)"))
        assertTrue("应有 setTextScale() 保存", s.contains("fun setTextScale(context: Context"))
        assertTrue("四档 22/25/29/33", s.contains("SMALL(22), NORMAL(25), LARGE(29), XLARGE(33)"))
    }

    @Test
    fun `详情页工具栏有字号入口且传入正文`() {
        val d = File(
            System.getProperty("user.dir"),
            "src/main/java/com/jigu/app/ui/detail/DetailScreen.kt",
        ).readText()
        assertTrue("工具栏应有「字号」按钮", d.contains("TextButton2(text = \"字号\")") || d.contains("text = \"字号\""))
        assertTrue("应有字号弹窗 TextScaleSheet", d.contains("fun TextScaleSheet"))
        assertTrue("正文应接收 bodySize", d.contains("baseSize = bodySize"))
        assertTrue("竖排也应接收 bodySize", d.contains("VerticalPoem(p.paragraphs, bodySize)"))
    }
}
