package com.jigu.app.data.dao

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

/**
 * 收藏 DAO（D-064 拆出）。
 *
 * D-049 已下线导出/导入（favoriteRows / exportFavoritesJson / importFavoritesJson），
 * 跨版本迁移走 PoemsDb 的 readFavoritesRaw/restoreFavorites + resolvePoemId（D-047）。
 */
class FavoriteDao(dbProvider: () -> SQLiteDatabase) : BaseDao(dbProvider) {

    fun isFavorite(poemId: Int): Boolean = rdb().rawQuery(
        "SELECT 1 FROM favorites WHERE poem_id = ?", arrayOf(poemId.toString()),
    ).use { it.moveToFirst() }

    /** @return 操作后的收藏状态 */
    fun toggle(poemId: Int, now: Long = System.currentTimeMillis()): Boolean {
        val was = isFavorite(poemId)
        if (was) {
            rdb().delete("favorites", "poem_id = ?", arrayOf(poemId.toString()))
        } else {
            rdb().insert(
                "favorites", null,
                ContentValues().apply {
                    put("poem_id", poemId)
                    put("created_at", now)
                },
            )
        }
        return !was
    }

    fun favoriteIds(): List<Int> = rdb().rawQuery(
        "SELECT poem_id FROM favorites ORDER BY created_at DESC", null,
    ).use { c ->
        val out = mutableListOf<Int>()
        while (c.moveToNext()) out += c.getInt(0)
        out
    }
}
