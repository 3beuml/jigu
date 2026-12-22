package com.jigu.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 版权防线测试（D-105）。
 *
 * **为什么测**：2026-12 调研实测发现 `annotations` 里 kind=note 的 1,640 条是今人辞解
 * （「镂玉雕琼--雕刻琼玉」「临邛（qiong2）酒」「（896-971）五代词人」），
 * 与 D-054「仅出处标注 + 公版评点」的红线冲突。D-105 把 note 类从数据层撤出，
 * UI 也不再渲染「注释」栏。
 *
 * 这里做**源码静态锁**：防止今后有人在 UI 恢复「注释」栏或把今人辞解加回来。
 */
class AnnotationCopyrightTest {

    private val srcRoot = File(System.getProperty("user.dir"), "src/main/java/com/jigu/app")

    private fun read(rel: String): String = File(srcRoot, rel).readText()

    @Test
    fun `详情页不得再渲染注释栏`() {
        val src = read("ui/detail/DetailScreen.kt")
        assertFalse(
            "DetailScreen 不应再出现 SectionTitle(\"注释\")（D-105 已撤出今人辞解）",
            src.contains("SectionTitle(\"注释\")"),
        )
        assertFalse(
            "DetailScreen 不应再遍历 a.notes（note 类已停用）",
            src.contains("a.notes.forEach"),
        )
        // 评点栏应保留
        assertTrue("应保留「评点」栏", src.contains("SectionTitle(\"评点\")"))
    }

    @Test
    fun `PoemDao 仍只按 kind 分组但注释层不再展示`() {
        val src = read("data/dao/PoemDao.kt")
        // notes 过滤保留（数据结构兼容），但 UI 不消费
        assertTrue("annotationsFor 应仍返回 Annotations", src.contains("fun annotationsFor"))
    }

    @Test
    fun `WudaiCi 加载器不得搬运上游 notes`() {
        // 数据层防线：it_wudai_ci 不得再把 chinese-poetry 的今人辞解 notes 搬进 poems.notes。
        // （build.py 在仓库根的 tools/datapack/；Gradle 测试的 user.dir 是 app 模块）
        val repoRoot = generateSequence(File(System.getProperty("user.dir"))) { it.parentFile }
            .firstOrNull { File(it, "tools/datapack/build.py").exists() }
            ?: error("找不到 tools/datapack/build.py（从 ${System.getProperty("user.dir")} 向上）")
        val py = File(repoRoot, "tools/datapack/build.py").readText()
        val start = py.indexOf("def it_wudai_ci(")
        assertTrue("应存在 it_wudai_ci 加载器", start >= 0)
        val end = py.indexOf("\ndef ", start + 1)
        val body = py.substring(start, if (end > 0) end else py.length)
        assertFalse(
            "it_wudai_ci 不得再搬运上游 notes（D-105：那是今人辞解，非公版）",
            Regex("""notes["']?\s*:\s*r\.get\(["']notes""").containsMatchIn(body),
        )
    }
}
