package com.jigu.app.data.dao

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.jigu.app.data.PoemsDb

/**
 * 关注诗人 DAO（D-043 R2 / D-064 拆出）。
 *
 * follows 表存 author_id + 姓名/朝代快照——跨版本重建库后 id 会漂移，
 * 靠 姓名+朝代 重解析（PoemsDb 的 restoreFollows 负责，此处只管读写）。
 */
class FollowDao(dbProvider: () -> SQLiteDatabase) : BaseDao(dbProvider) {

    private val authorColumns =
        "a.id, a.name, a.dynasty, a.brief, a.birth_year, a.death_year, count(p.id) AS cnt"

    fun follow(authorId: Int, name: String, dynasty: String) {
        rdb().insertWithOnConflict(
            "follows", null,
            ContentValues().apply {
                put("author_id", authorId)
                put("name", name)
                put("dynasty", dynasty)
                put("created_at", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun unfollow(authorId: Int) {
        rdb().delete("follows", "author_id = ?", arrayOf(authorId.toString()))
    }

    fun isFollowing(authorId: Int): Boolean = rdb().rawQuery(
        "SELECT 1 FROM follows WHERE author_id = ?", arrayOf(authorId.toString()),
    ).use { it.moveToFirst() }

    fun followedIds(): Set<Int> = rdb().rawQuery(
        "SELECT author_id FROM follows", null,
    ).use { c ->
        val out = mutableSetOf<Int>()
        while (c.moveToNext()) out += c.getInt(0)
        out
    }

    /** 关注列表（独立页）：按关注时间倒序，作者带作品量。 */
    fun followedAuthors(): List<PoemsDb.Author> = queryAuthors(
        "SELECT $authorColumns FROM follows fo JOIN authors a ON a.id = fo.author_id " +
            "LEFT JOIN poems p ON p.author_id = a.id " +
            "GROUP BY a.id ORDER BY fo.created_at DESC",
        emptyArray(),
    )
}
