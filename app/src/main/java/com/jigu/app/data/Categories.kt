package com.jigu.app.data

/**
 * 分类常量与标签映射（D-060）：数据层分类名的单一事实源。
 *
 * **为什么集中**：此前分类名散落在 PoemsDb / LibraryScreen / BrowseScreens 三处共 30 次，
 * 加一个分类要全局搜改、容易漏（D-056 加 liechao_shi 时就改了 4 个地方）。
 * 集中后改分类只改这里，且 Kotlin 编译期能检查拼写。
 *
 * **与 build.py 的关系**：本文件的分类名必须与 tools/datapack/build.py 产出的
 * category 值一致。新增数据分类时两处同步（shelves.json 的 route 也指向同一批名字）。
 */
object Categories {

    // ---------- 诗词域 ----------
    const val SHIJING = "shijing"
    const val CHUCI = "chuci"
    const val HAN_WEI = "han_wei"
    const val GUSHI19 = "gushi19"
    const val GUSHIYUAN = "gushiyuan"
    const val QIANJIASHI = "qianjiashi"
    const val TANG_POEM = "tang_poem"
    const val SONG_POEM = "song_poem"
    const val YUAN_SHI = "yuan_shi"
    const val QING_SHI = "qing_shi"
    const val LIECHAO_SHI = "liechao_shi"
    const val YUEFU = "yuefu"

    // ---------- 词曲域 ----------
    const val CI = "ci"
    const val TANG_CI = "tang_ci"
    const val WUDAI_CI = "wudai_ci"
    const val QING_CI = "qing_ci"
    const val JINYUAN_CI = "jinyuan_ci"
    const val JINSANBAI_CI = "jinsanbai_ci"
    const val YUAN_QU = "yuan_qu"

    // ---------- 古文域 ----------
    const val GUWEN = "guwen"
    const val LUNYU = "lunyu"
    const val SISHU = "sishu"
    const val MENGXUE = "mengxue"
    const val SHIJI = "shiji"
    const val ZUOZHUAN = "zuozhuan"
    const val GUOYU = "guoyu"
    const val ZHANGUOCE = "zhanguoce"
    const val LAOZI = "laozi"
    const val ZHUANGZI = "zhuangzi"
    const val LIEZI = "liezi"
    const val MOZI = "mozi"
    const val XUNZI = "xunzi"
    const val HANFEIZI = "hanfeizi"
    const val SUNZI = "sunzi"
    const val HUAI_NANZI = "huainanzi"
    const val LVSHI = "lvshi"
    const val GUANZI = "guanzi"
    const val YANZI = "yanzi"
    const val SHANGJUNSHU = "shangjunshu"
    const val SHISHUO = "shishuo"
    const val YOUMENGYING = "youmengying"

    /** 诗话 / 词话（D-067 批25）：围绕诗的评论著作，作为独立书目收录。
     *  归**古文域**（不是诗作本身）——它们是「论诗之文」。 */
    const val SHIHUA = "shihua"

    // ---------- 域清单（作者索引/搜索/日推共用，D-043 逻辑修正）----------

    /** 诗词域（诗文类，不含词曲）——作者索引「诗词栏」口径 */
    val POEM_CATS: Set<String> = setOf(
        TANG_POEM, SONG_POEM, QIANJIASHI, SHIJING, CHUCI, HAN_WEI,
        GUSHI19, GUSHIYUAN, YUAN_SHI, QING_SHI, YUEFU, LIECHAO_SHI,
    )

    /** 词曲域——作者索引「词曲」口径 */
    val CI_CATS: Set<String> = setOf(
        CI, WUDAI_CI, QING_CI, YUAN_QU, JINYUAN_CI, JINSANBAI_CI, TANG_CI,
    )

    /** 古文域——作者索引「古文栏」口径 */
    val WEN_CATS: Set<String> = setOf(
        GUWEN, LAOZI, ZHUANGZI, SHISHUO, SHIJI, LUNYU, SISHU, MENGXUE, YOUMENGYING,
        ZUOZHUAN, GUOYU, ZHANGUOCE, MOZI, XUNZI, HANFEIZI, LIEZI, SUNZI,
        HUAI_NANZI, LVSHI, GUANZI, YANZI, SHANGJUNSHU, SHIHUA,
    )

    /** 全诗词域（诗文 + 词曲）——搜索「诗词栏」范围、eraCounts 口径 */
    val POETRY_ALL: Set<String> = POEM_CATS + CI_CATS

    /** 散文类目（详情页走「段落目录 + 续读」的，D-046 R8） */
    val PROSE_CATS: Set<String> = WEN_CATS

    /** 日推精选池的分类白名单（D-019 池配平；D-011 古文不整篇上今日页）：
     *  先秦经典整类 + 千家诗 + 汉魏；词曲/清词/幽梦影靠名句种子进池，不整类收。 */
    val CURATED_CATS: Set<String> = setOf(
        SHIJING, CHUCI, LUNYU, SISHU, HAN_WEI, QIANJIASHI, GUSHI19,
    )

    // ---------- SQL 片段生成（供 DAO 拼接 IN (...) 用）----------

    /** 生成 SQL 的 IN 列表字面量：setOf("a","b") → "'a','b'" */
    fun sqlIn(cats: Set<String>): String =
        cats.joinToString(",") { "'" + it.replace("'", "''") + "'" }

    /** 生成带括号的 IN 列表：→ "('a','b')" */
    fun sqlInParen(cats: Set<String>): String = "(" + sqlIn(cats) + ")"

    val POEM_CATS_SQL: String get() = sqlInParen(POEM_CATS)
    val CI_CATS_SQL: String get() = sqlInParen(CI_CATS)
    val WEN_CATS_SQL: String get() = sqlInParen(WEN_CATS)
    val POETRY_ALL_SQL: String get() = sqlInParen(POETRY_ALL)
}

