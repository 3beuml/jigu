package com.jigu.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第一梯队修补的防回退测试（D-106~D-108）。
 *
 * 这些是「用户一眼能看出不对」的小问题：
 *  - D-106：详情页作者名可点 → 诗人主页（Poem 需带 authorId）
 *  - D-107：名句页点进去高亮（FamousLinesScreen 需接 onOpenHighlight）
 *  - D-108：书卡/文案硬编码数字收编（「曹操诗集」改名、数字读运行时）
 *  - D-105b：「曹操诗集」卡名改为真名（实际是《先秦汉魏晋南北朝诗》）
 */
class FirstBatchFixTest {

    private val root = File(System.getProperty("user.dir"))
    private val srcRoot = File(root, "src/main/java/com/jigu/app")
    private val assets = File(root, "src/main/assets")

    private fun read(path: String) = File(srcRoot, path).readText()

    @Test
    fun `曹操诗集卡名已改为先秦汉魏晋南北朝诗`() {
        val shelves = File(assets, "shelves.json").readText()
        assertTrue("书卡应改名「先秦汉魏晋南北朝诗」", shelves.contains("先秦汉魏晋南北朝诗"))
        assertTrue("不应再有「曹操诗集」卡名", !shelves.contains("曹操诗集"))
        // 来源标签同步
        val lib = read("ui/library/LibraryScreen.kt")
        assertTrue("CATEGORY_LABELS 的 han_wei 也应同步改名", !lib.contains("\"han_wei\" to \"曹操诗集\""))
    }

    @Test
    fun `书卡 brief 不再写死篇数`() {
        val shelves = File(assets, "shelves.json").readText()
        for (bad in listOf("五万八千首", "二十五万首", "二万一千首", "万余首", "五千八百家", "一万五千首")) {
            assertTrue("brief 不应再含硬编码数字「$bad」", !shelves.contains(bad))
        }
    }

    @Test
    fun `名句入口条数运行时读取`() {
        val mine = read("ui/mine/MineScreen.kt")
        assertTrue("名句条数应运行时读取 famousCount", mine.contains("famousCount"))
        assertTrue("不应再有硬编码「四百条」", !mine.contains("四百条"))
    }

    @Test
    fun `700MB 解压文案改为运行时读 db_mb`() {
        val main = File(srcRoot, "MainActivity.kt").readText()
        assertTrue("不应再硬编码「约 700MB」", !main.contains("约 700MB"))
        assertTrue("应读 PoemsDb.readDbSizeMb", main.contains("readDbSizeMb"))
        val db = read("data/PoemsDb.kt")
        assertTrue("PoemsDb 应提供 readDbSizeMb", db.contains("fun readDbSizeMb"))
    }

    @Test
    fun `Poem 模型应带 authorId 且映射列序对齐`() {
        val db = read("data/PoemsDb.kt")
        assertTrue("Poem 应有 authorId 字段", db.contains("val authorId: Int = 0"))
        // CORE_COLUMNS 应含 author_id，且 imagery/famous_line 在 17/18
        assertTrue("CORE_COLUMNS 应含 author_id 列", db.contains("p.author_id AS author_id"))
        assertTrue("toPoem 应读 isNull(16) 作为 authorId", db.contains("authorId = if (i.isNull(16)) 0 else i.getInt(16)"))
        assertTrue("imagery 应在 17", db.contains("if (i.isNull(17)) \"\" else i.getString(17)"))
        assertTrue("famousLine 应在 18", db.contains("if (i.isNull(18)) \"\" else i.getString(18)"))
        // BaseDao 同步
        val base = read("data/dao/BaseDao.kt")
        assertTrue("BaseDao.toPoem 也应读 authorId(16)", base.contains("authorId = if (i.isNull(16)) 0 else i.getInt(16)"))
        assertTrue("BaseDao imagery 应在 17", base.contains("if (i.isNull(17)) \"\" else i.getString(17)"))
        assertTrue("BaseDao famousLine 应在 18", base.contains("if (i.isNull(18)) \"\" else i.getString(18)"))
    }

    @Test
    fun `详情页作者名可点进诗人主页`() {
        val detail = read("ui/detail/DetailScreen.kt")
        assertTrue("详情页应调用 onOpenAuthor", detail.contains("onOpenAuthor(authorId)"))
        val main = File(srcRoot, "MainActivity.kt").readText()
        assertTrue("MainActivity 应给 DetailScreen 传 onOpenAuthor", main.contains("onOpenAuthor = { aid -> nav.navigate(\"author/\$aid\") }"))
    }

    @Test
    fun `名句页点进去应高亮`() {
        val browse = read("ui/library/BrowseScreens.kt")
        assertTrue("FamousLinesScreen 应有 onOpenHighlight 参数", browse.contains("onOpenHighlight: ((Int, String) -> Unit)? = null"))
        assertTrue("名句行点击应走 onOpenHighlight", browse.contains("onOpenHighlight?.invoke(f.poemId, f.line) ?: onOpen(f.poemId)"))
        val main = File(srcRoot, "MainActivity.kt").readText()
        assertTrue("MainActivity famous 路由应传 onOpenHighlight", main.contains("onOpenHighlight = openDetailHighlight"))
    }
}
