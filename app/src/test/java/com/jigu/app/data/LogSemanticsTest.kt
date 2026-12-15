package com.jigu.app.data

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 日志写入语义测试（D-095）。
 *
 * **为什么测**：`pick()` 会写「每日一句」诗历时间线，`preview()` 不会。
 * 如果 widget / Worker 误用 `pick()`，会**每 30 分钟污染一次时间线**——
 * 用户没看的诗也被记成「那天读过的」，且不会崩，只会让诗历数据慢慢变脏。
 */
class LogSemanticsTest {

    private val srcRoot = File(System.getProperty("user.dir"), "src/main/java/com/jigu/app")

    private fun read(rel: String): String = File(srcRoot, rel).readText()

    @Test
    fun `preview 与 pick 定义正确`() {
        val src = read("data/PoemOfDay.kt")
        assertTrue("应定义 pick()", src.contains("fun pick(context: Context"))
        assertTrue("应定义 preview()", src.contains("fun preview(context: Context"))
        // pick 的文档/实现里应有 logShown（简化检查：整个文件里两者都出现）
        assertTrue("pick 必须调用 logShown", src.contains("logShown(context, today, it)"))
        // preview 必须是「只算不记」——它调 computePick
        val previewIdx = src.indexOf("fun preview(context: Context")
        assertTrue("preview 应存在", previewIdx > 0)
        val after = src.substring(previewIdx, minOf(previewIdx + 400, src.length))
        assertTrue("preview 应调用 computePick（只算不记）", after.contains("computePick"))
    }

    @Test
    fun `widget 必须用 preview 不用 pick`() {
        val src = read("widget/TodayWidget.kt")
        assertTrue("TodayWidget 应调用 preview", src.contains("PoemOfDay.preview"))
        assertTrue(
            "TodayWidget 不得调用 pick（否则每次刷新都写诗历）",
            !src.contains("PoemOfDay.pick"),
        )
    }

    @Test
    fun `推送 Worker 必须用 preview 不用 pick`() {
        val src = read("data/DailyPush.kt")
        assertTrue("DailyPush 应调用 preview", src.contains("PoemOfDay.preview"))
        assertTrue(
            "DailyPush 不得调用 pick（用户未必点开通知，不该记已读）",
            !src.contains("PoemOfDay.pick"),
        )
    }

    @Test
    fun `今日页必须用 pick 保证记录`() {
        val src = read("ui/today/TodayScreen.kt")
        assertTrue(
            "TodayScreen 必须用 pick（用户真的在看，应写入诗历）",
            src.contains("PoemOfDay.pick"),
        )
    }
}
