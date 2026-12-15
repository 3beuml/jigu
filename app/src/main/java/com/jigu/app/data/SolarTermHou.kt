package com.jigu.app.data

import java.time.LocalDate

/**
 * 七十二候（D-089）。
 *
 * **为什么加**：用户反馈「一直显示今日大雪，好长时间都是这个了」。
 * 查证后确认：24 节气每个持续 **15 天**，是历法本身；
 * 但中国传统历法中每个节气还细分**三候**，每候 5 天，共七十二候
 * （《逸周书·时训解》/《月令七十二候集解》）。
 *
 * 用候替代节气作今日注，时间分辨率从 **15 天 → 5 天**，
 * 用户每 5 天就能看到新内容，且不打乱节气体系。
 *
 * **为什么不用天文计算**：候序只需 `min(2, 距交节天数 / 5)`，
 * 现有 `calendar.json` 的交节日期就够，零额外数据/依赖。
 *
 * @see JiguCalendar.currentTerm 节气名
 */
object SolarTermHou {

    /**
     * 七十二候表：节气 → 三候。
     *
     * 依据《月令七十二候集解》（元代吴澄），与《逸周书·时训解》互校。
     * 候名为原文，未改写成白话——它本身就是古雅的四字短语，与 App 气质一致。
     */
    private val HOU: Map<String, List<String>> = mapOf(
        "立春" to listOf("东风解冻", "蛰虫始振", "鱼陟负冰"),
        "雨水" to listOf("獭祭鱼", "候雁北", "草木萌动"),
        "惊蛰" to listOf("桃始华", "仓庚鸣", "鹰化为鸠"),
        "春分" to listOf("玄鸟至", "雷乃发声", "始电"),
        "清明" to listOf("桐始华", "田鼠化为鴽", "虹始见"),
        "谷雨" to listOf("萍始生", "鸣鸠拂其羽", "戴胜降于桑"),
        "立夏" to listOf("蝼蝈鸣", "蚯蚓出", "王瓜生"),
        "小满" to listOf("苦菜秀", "靡草死", "麦秋至"),
        "芒种" to listOf("螳螂生", "鵙始鸣", "反舌无声"),
        "夏至" to listOf("鹿角解", "蜩始鸣", "半夏生"),
        "小暑" to listOf("温风至", "蟋蟀居壁", "鹰始挚"),
        "大暑" to listOf("腐草为萤", "土润溽暑", "大雨时行"),
        "立秋" to listOf("凉风至", "白露降", "寒蝉鸣"),
        "处暑" to listOf("鹰乃祭鸟", "天地始肃", "禾乃登"),
        "白露" to listOf("鸿雁来", "玄鸟归", "群鸟养羞"),
        "秋分" to listOf("雷始收声", "蛰虫坯户", "水始涸"),
        "寒露" to listOf("鸿雁来宾", "雀入大水为蛤", "菊有黄华"),
        "霜降" to listOf("豺乃祭兽", "草木黄落", "蛰虫咸俯"),
        "立冬" to listOf("水始冰", "地始冻", "雉入大水为蜃"),
        "小雪" to listOf("虹藏不见", "天气上升", "闭塞而成冬"),
        "大雪" to listOf("鹖鴠不鸣", "虎始交", "荔挺出"),
        "冬至" to listOf("蚯蚓结", "麋角解", "水泉动"),
        "小寒" to listOf("雁北乡", "鹊始巢", "雉始雊"),
        "大寒" to listOf("鸡始乳", "征鸟厉疾", "水泽腹坚"),
    )

    /**
     * 当前所在候名。
     *
     * @param term 当前节气名（JiguCalendar.currentTerm 的返回值）
     * @param date 当天
     * @param termStart 当前节气的交节日期（公告：由调用方从 calendar.json 反查）
     * @return 候名（如「虎始交」）；节气不识别或数据缺失时返回 null
     */
    fun houOf(term: String?, date: LocalDate, termStart: LocalDate?): String? {
        if (term == null || termStart == null) return null
        val list = HOU[term] ?: return null
        val daysIn = java.time.temporal.ChronoUnit.DAYS.between(termStart, date).toInt()
        if (daysIn < 0) return null
        // 每候 5 天；第 16 天及以后（交节日期偏差）归到第三候，不越界
        val idx = (daysIn / 5).coerceIn(0, 2)
        return list.getOrNull(idx)
    }

    /** 完整展示名：「大雪·虎始交」。 */
    fun label(term: String?, date: LocalDate, termStart: LocalDate?): String? {
        val h = houOf(term, date, termStart) ?: return null
        return if (term.isNullOrBlank()) h else "$term·$h"
    }

    /** 供测试/校验用：全部 72 候条目数。 */
    fun allHouCount(): Int = HOU.values.sumOf { it.size }

    /** 供测试/校验用：某节气的三候。 */
    fun houOfTerm(term: String): List<String> = HOU[term].orEmpty()
}
