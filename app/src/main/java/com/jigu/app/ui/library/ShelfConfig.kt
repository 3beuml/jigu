package com.jigu.app.ui.library

import android.content.Context
import org.json.JSONObject

/**
 * 书架配置（D-059）：从 assets/data/shelves.json 读取书卡定义。
 *
 * **为什么外置**：此前 47 张某卡硬编码在 LibraryScreen.kt 里，加一本新书要改 Kotlin
 * 源码、重新编译。外置后加书只改 JSON 宝宝。
 *
 * JSON 结构见 assets/data/shelves.json 的 _comment。route 两种形态：
 * 普通分类名（tang_poem）/ tag:标签名（tag:唐诗三百首）。
 */
object ShelfConfig {

    /** 书卡（字段与 LibraryScreen 的 BookModule 一一对应） */
    data class Shelf(
        val title: String,
        val route: String,
        val brief: String,
        val order: Int,
        val popular: Boolean = false,
        val part: String? = null,
    )

    @Volatile
    private var poetryCache: List<Shelf>? = null

    @Volatile
    private var proseCache: List<Shelf>? = null

    @Volatile
    private var allCache: List<Shelf>? = null

    fun poetry(context: Context): List<Shelf> {
        poetryCache?.let { return it }
        synchronized(this) {
            poetryCache?.let { return it }
            val v = load(context).first
            poetryCache = v
            return v
        }
    }

    fun prose(context: Context): List<Shelf> {
        proseCache?.let { return it }
        synchronized(this) {
            proseCache?.let { return it }
            val v = load(context).second
            proseCache = v
            return v
        }
    }

    /** 全部书卡（诗词在前、古文在后，与原 BOOK_MODULES 等价） */
    fun all(context: Context): List<Shelf> {
        allCache?.let { return it }
        synchronized(this) {
            allCache?.let { return it }
            val v = poetry(context) + prose(context)
            allCache = v
            return v
        }
    }

    fun byRoute(context: Context, route: String): Shelf? =
        all(context).firstOrNull { it.route == route }

    private fun load(context: Context): Pair<List<Shelf>, List<Shelf>> {
        return runCatching {
            val json = JSONObject(
                context.assets.open("shelves.json").bufferedReader().use { it.readText() }
            )
            parseSection(json, "poetry") to parseSection(json, "prose")
        }.getOrElse {
            android.util.Log.e("ShelfConfig", "读取 shelves.json 失败，书架将为空", it)
            emptyList<Shelf>() to emptyList()
        }
    }

    private fun parseSection(json: JSONObject, key: String): List<Shelf> {
        val arr = json.optJSONArray(key) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val title = o.optString("title", "").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val route = o.optString("route", "").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Shelf(
                title = title,
                route = route,
                brief = o.optString("brief", ""),
                order = o.optInt("order", 0),
                popular = o.optBoolean("popular", false),
                part = o.optString("part", "").takeIf { it.isNotBlank() },
            )
        }.sortedBy { it.order }
    }
}
