package com.jigu.app.ui.theme

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 语义色规范测试（D-075）。
 *
 * **为什么测**：调研发现 49 处零散 `copy(alpha=…)`，光分割线就 5 种 alpha。
 * 收敛为语义槽位后，最容易的退化是「有人又随手写 copy(alpha=0.18f)」。
 * 这里用**源码扫描**断言：分割线必须走 SemanticColors，不允许再出现裸 alpha。
 *
 * 注：这是静态检查（读源码文本），不需要 Compose 运行时。
 */
class SemanticColorsTest {

    private val srcRoot = java.io.File(
        System.getProperty("user.dir"), "src/main/java/com/jigu/app",
    )

    private fun allKotlinFiles(): List<java.io.File> =
        srcRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test
    fun `分割线不得再出现裸 alpha`() {
        val offenders = mutableListOf<String>()
        val rx = Regex(
            """HorizontalDivider\(color\s*=\s*MaterialTheme\.colorScheme\.\w+\.copy\(alpha""",
        )
        for (f in allKotlinFiles()) {
            val text = f.readText()
            if (rx.containsMatchIn(text)) offenders += f.name
        }
        assertTrue(
            "以下文件的分割线仍用裸 alpha，应改用 SemanticColors.divider/dividerFaint: $offenders",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `语义色对象存在且命名符合约定`() {
        val f = java.io.File(srcRoot, "ui/theme/SemanticColors.kt")
        assertTrue("SemanticColors.kt 应存在", f.exists())
        val text = f.readText()
        // 分割线三档
        assertTrue("应有 dividerFaint", text.contains("val dividerFaint"))
        assertTrue("应有 divider", text.contains("val divider:"))
        assertTrue("应有 dividerStrong", text.contains("val dividerStrong"))
        // 面两档 + 选中
        assertTrue("应有 cardSurface", text.contains("val cardSurface"))
        assertTrue("应有 chipIdle", text.contains("val chipIdle"))
        assertTrue("应有 chipSelected", text.contains("val chipSelected"))
    }

    @Test
    fun `语义色必须是随主题变化的Composable属性`() {
        // 不能写成硬编码 Color(0xFF...)——那样暗色模式会失效
        val f = java.io.File(srcRoot, "ui/theme/SemanticColors.kt")
        val text = f.readText()
        val hardcoded = Regex("""val \w+:\s*Color\s*=.*Color\(0x""").findAll(text).count()
        assertTrue(
            "SemanticColors 不应硬编码色值（暗色模式会失效），发现 $hardcoded 处",
            hardcoded == 0,
        )
        // 必须用 MaterialTheme.colorScheme 派生
        assertTrue(
            "语义色应从 colorScheme 派生",
            text.contains("MaterialTheme.colorScheme"),
        )
    }
}
