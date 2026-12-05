package com.jigu.app.ui.theme

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 配色硬指标测试（D-074 / 配色调研 S1+S4）。
 *
 * **为什么测色值**：调研实测出两个真实缺陷——
 *   卡片对底 ΔE00 只有 2.72（<4.0 浮不出）、功能描边只有 1.67:1（<3:1 看不清）。
 * 这两个是**用户感知得到但不会崩溃**的问题，最容易被后续「随手调一下颜色」改回去。
 * 把 WCAG 对比度与 ΔE00 阈值写成断言，改坏立刻红。
 */
class ColorSchemeTest {

    // ---------- 色彩计算 ----------

    private fun hex(h: String): Triple<Double, Double, Double> {
        val s = h.removePrefix("#")
        return Triple(
            s.substring(0, 2).toInt(16) / 255.0,
            s.substring(2, 4).toInt(16) / 255.0,
            s.substring(4, 6).toInt(16) / 255.0,
        )
    }

    private fun lin(c: Double) = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

    private fun luminance(h: String): Double {
        val (r, g, b) = hex(h)
        return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
    }

    private fun contrast(a: String, b: String): Double {
        val l1 = luminance(a)
        val l2 = luminance(b)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    /** CIEDE2000 色差（用于判断「卡片能否从底上浮出」）。 */
    private fun deltaE00(h1: String, h2: String): Double {
        fun lab(h: String): Triple<Double, Double, Double> {
            val (r, g, b) = hex(h)
            val rl = lin(r); val gl = lin(g); val bl = lin(b)
            val x = rl * 0.4124564 + gl * 0.3575761 + bl * 0.1804375
            val y = rl * 0.2126729 + gl * 0.7151522 + bl * 0.0721750
            val z = rl * 0.0193339 + gl * 0.1191920 + bl * 0.9503041
            fun f(t: Double) = if (t > 0.008856) t.pow(1.0 / 3) else (7.787 * t + 16.0 / 116)
            val fx = f(x / 0.95047); val fy = f(y / 1.0); val fz = f(z / 1.08883)
            return Triple(116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz))
        }
        val (l1, a1, b1) = lab(h1)
        val (l2, a2, b2) = lab(h2)
        val c1 = sqrt(a1 * a1 + b1 * b1)
        val c2 = sqrt(a2 * a2 + b2 * b2)
        val cb = (c1 + c2) / 2
        val g = 0.5 * (1 - sqrt(cb.pow(7) / (cb.pow(7) + 25.0.pow(7))))
        val a1p = (1 + g) * a1; val a2p = (1 + g) * a2
        val c1p = sqrt(a1p * a1p + b1 * b1); val c2p = sqrt(a2p * a2p + b2 * b2)
        val h1p = Math.toDegrees(kotlin.math.atan2(b1, a1p)) % 360
        val h2p = Math.toDegrees(kotlin.math.atan2(b2, a2p)) % 360
        val dLp = l2 - l1; val dCp = c2p - c1p
        var dhp = h2p - h1p
        if (c1p * c2p == 0.0) dhp = 0.0 else if (abs(dhp) > 180) dhp += if (dhp > 0) -360.0 else 360.0
        val dHp = 2 * sqrt(c1p * c2p) * kotlin.math.sin(Math.toRadians(dhp) / 2)
        val lbp = (l1 + l2) / 2; val cbp = (c1p + c2p) / 2
        var hbp = h1p + h2p
        if (c1p * c2p != 0.0) {
            hbp = if (abs(h1p - h2p) <= 180) (h1p + h2p) / 2 else (h1p + h2p + 360) / 2
        }
        val t = 1 - 0.17 * kotlin.math.cos(Math.toRadians(hbp - 30)) +
            0.24 * kotlin.math.cos(Math.toRadians(2 * hbp)) +
            0.32 * kotlin.math.cos(Math.toRadians(3 * hbp + 6)) -
            0.20 * kotlin.math.cos(Math.toRadians(4 * hbp - 63))
        val dth = 30 * kotlin.math.exp(-((hbp - 275) / 25).pow(2))
        val rc = 2 * sqrt(cbp.pow(7) / (cbp.pow(7) + 25.0.pow(7)))
        val sl = 1 + 0.015 * (lbp - 50).pow(2) / sqrt(20 + (lbp - 50).pow(2))
        val sc = 1 + 0.045 * cbp
        val sh = 1 + 0.015 * cbp * t
        val rt = -kotlin.math.sin(Math.toRadians(2 * dth)) * rc
        return sqrt(
            (dLp / sl).pow(2) + (dCp / sc).pow(2) + (dHp / sh).pow(2) +
                rt * (dCp / sc) * (dHp / sh),
        )
    }

    // ---------- 色值（与 Theme.kt 保持一致）----------
    private val paper = "#F7F3EA"
    private val night = "#16140F"
    private val cardLight = "#EAE3D2"
    private val cardDark = "#242017"
    private val outlineLight = "#8E8168"
    private val outlineDark = "#6B6354"
    private val bodyLight = "#373530"
    private val bodyDark = "#CFC9BB"

    @Test
    fun `亮色卡片必须能从底上浮出`() {
        val de = deltaE00(paper, cardLight)
        assertTrue("卡片对底 ΔE00=$de，需 >=4.0（调研缺口1：旧值 2.72 浮不出）", de >= 4.0)
    }

    @Test
    fun `暗色卡片必须能从底上浮出`() {
        val de = deltaE00(night, cardDark)
        assertTrue("夜间卡片 ΔE00=$de，需 >=4.0（调研缺口1：旧值 3.38 浮不出）", de >= 4.0)
    }

    @Test
    fun `功能描边必须达到 WCAG 3比1`() {
        val c1 = contrast(paper, outlineLight)
        val c2 = contrast(night, outlineDark)
        assertTrue("亮色功能描边 $c1:1 需 >=3.0（旧值 1.67 看不清）", c1 >= 3.0)
        assertTrue("暗色功能描边 $c2:1 需 >=3.0（旧值 2.08 看不清）", c2 >= 3.0)
    }

    @Test
    fun `正文对比度落在长文舒适区`() {
        // 调研：14.5:1 偏高会加剧视觉疲劳，10~12.5 更舒适
        val c1 = contrast(paper, bodyLight)
        val c2 = contrast(night, bodyDark)
        assertTrue("亮色正文 $c1:1 应在 10~13 之间", c1 in 10.0..13.0)
        assertTrue("暗色正文 $c2:1 应在 10~13 之间", c2 in 10.0..13.0)
    }

    @Test
    fun `标题保留焦墨力度`() {
        // 标题需要比正文更强的对比，但不能超过 16（过刺眼）
        val c = contrast(paper, "#23211C")
        assertTrue("标题对比 $c:1 应 >=13（要有力度）", c >= 13.0)
        assertTrue("标题对比 $c:1 应 <=16（不过刺眼）", c <= 16.0)
    }

    @Test
    fun `夜间强调色够亮且不像荧光`() {
        val c = contrast(night, "#D27B82")
        assertTrue("夜间强调 $c:1 需 >=4.5", c >= 4.5)
        // 同时不能太亮（荧光感）：对底不超过 7.5
        assertTrue("夜间强调 $c:1 应 <=7.5（超了会荧光刺眼）", c <= 7.5)
    }

    @Test
    fun `五级墨阶明度单调递减`() {
        val light = listOf("#23211C", "#373530", "#5C574C", "#8A8881", "#C0BCB5")
        val lums = light.map { luminance(it) }
        for (i in 1 until lums.size) {
            assertTrue("亮色墨阶第 $i 级应更亮", lums[i] > lums[i - 1])
        }
        val dark = listOf("#E9E2D2", "#CFC9BB", "#B3AB99", "#8A857A", "#5C5950")
        val dlums = dark.map { luminance(it) }
        for (i in 1 until dlums.size) {
            assertTrue("暗色墨阶第 $i 级应更暗", dlums[i] < dlums[i - 1])
        }
    }
}
