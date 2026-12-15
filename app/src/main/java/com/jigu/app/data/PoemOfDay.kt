package com.jigu.app.data

import android.content.Context
import java.time.LocalDate

/**
 * 今日一首（D-006 日推引擎 v0）：
 * 1) 当天有节日 -> 节日配诗池
 * 2) 当天恰逢交节 -> 该节气配诗池
 * 3) 其余日子 -> 精选库全池按日期稳定轮转（池序为时代打散序，D-018/P1-8：
 *    旧实现按 rowid 爬片导致连续多日全是清代；现固定种子洗牌+同时代连片修复）
 * 池内取诗用 epochDay 做确定性偏移：同一天任何时候打开都是同一首。
 * 「换一首」偏移（P0-6 修复）：swap_$day 持久化计数 >0 时，当日一切读取都落到
 * 精选池的偏移位——此前偏移只写不读（死代码），换一首在切页/重开后回退。
 * R3 几枝化（D-044）：pick 统一记"每日一句"日志（诗历时间线数据源）；
 * 关注诗人轻加权——每 5 天 1 天优先关注作者的名气作，主体仍是全库池。
 */
object PoemOfDay {

    /** why = 「为什么是今天」（D-052，借鉴 Poem-a-Day/单向历的"今日注"）：
     *  一行 ≤24 字，供今日页出处下方灰字展示，让日推从"随机感"变成"被编排的一天"。 */
    data class Result(val poem: PoemsDb.Poem, val badge: String?, val why: String? = null)

    /** 每日一句日志条目（诗历时间线） */
    data class LogEntry(val date: LocalDate, val poemId: Int, val badge: String?, val why: String? = null)

    private const val LOG_KEY = "daily_log"
    private const val LOG_CAP = 730

    fun pick(context: Context, db: PoemsDb, today: LocalDate): Result? {
        val r = computePick(context, db, today)
        r?.let { logShown(context, today, it) }
        return r
    }

    /**
     * 只算不记（D-095）。
     *
     * **为什么需要**：`pick()` 会写「每日一句」日志（诗历时间线）。
     * 但桌面 **widget 每 30 分钟刷新一次**、推送 Worker 每天也会调——
     * 它们**不是用户打开 App 的行为**，却会把当天记为「已读」，
     * 污染诗历时间线（用户没看也会留下记录）。
     *
     * widget / Worker 应使用本方法；只有今日页（用户真的在看）才用 [pick]。
     */
    fun preview(context: Context, db: PoemsDb, today: LocalDate): Result? =
        computePick(context, db, today)

    private fun computePick(context: Context, db: PoemsDb, today: LocalDate): Result? {
        val swap = context.getSharedPreferences("jigu_prefs", android.content.Context.MODE_PRIVATE)
            .getInt("swap_${today.toEpochDay()}", 0)
        // 今日诗偏好（D-030）+ R4 情境（D-045）：题材 = 偏好 ∪ 心情 ∪ 最近状态，
        // 并集后走同一同构池（洗牌顺位/指针机制不变，池空自然回退全池）；
        // 节日/节气配诗池不受偏好影响——时序感优先。
        val themes = (
            JiguSettings.preferredThemes(context) +
                JiguSettings.moodTags(context) +
                (MoodProfiles.STATUS.find { it.first == JiguSettings.lifeStatus(context) }?.second ?: emptyList())
            ).distinct()
        val count = {
            if (themes.isEmpty()) db.curatedCount()
            else db.curatedThemeCount(themes).takeIf { it > 0 } ?: db.curatedCount()
        }
        val atOffset = { off: Int ->
            if (themes.isEmpty()) db.curatedAtOffset(off)
            else db.curatedThemeAtOffset(off, themes) ?: db.curatedAtOffset(off)
        }
        // ===== D-085「换一首」也必须走三档池 =====
        // 旧实现：swap>0 时直接走 curatedAtOffset（7,006 首旧池，汉魏占 78%），
        // 绕过了三档池 —— 真机实测「换的第 1 句」推出了
        // 南朝梁周子良《洪先生授诗》这类冷门诗。
        // 现在：先算出当天档位，再在该档内做偏移，保证换一首仍落在好池子里。
        val swapSlot = Math.floorMod(today.toEpochDay(), 20L)
        val swapTier = when {
            swapSlot < 8 -> Tier.ANTHOLOGY
            swapSlot < 15 -> Tier.CONTEXT
            else -> Tier.EXPLORE
        }
        if (swap > 0) {
            val term = JiguCalendar.currentTerm(today)
            // 各档在自己的池内做偏移：day+swap 保证「换一首」是确定性可复现的
            val p = when (swapTier) {
                Tier.ANTHOLOGY -> {
                    val n = db.anthologyCount()
                    if (n > 0) {
                        db.anthologyPriorityAtOffset(
                            Math.floorMod(today.toEpochDay() + swap, n.toLong()).toInt(), themes,
                        )
                    } else null
                }
                Tier.EXPLORE -> {
                    val n = db.exploreCount()
                    if (n > 0) {
                        db.exploreAtOffset(
                            Math.floorMod(today.toEpochDay() + swap, n.toLong()).toInt(),
                        )
                    } else null
                }
                Tier.CONTEXT -> {
                    val n = count()
                    if (n > 0) {
                        atOffset(Math.floorMod(today.toEpochDay() + swap, n.toLong()).toInt())
                    } else null
                }
            }
            if (p != null) {
                // D-087：换一首的角标也跟档位走（此前用 term=节气名，会与三档池角标不一致，
                // 且节气 15 天不变——用户换一首后角标又变回「大雪」）
                val tierBadge = when (swapTier) {
                    Tier.ANTHOLOGY -> TIER_BADGE_ANTHOLOGY
                    Tier.EXPLORE -> TIER_BADGE_EXPLORE
                    Tier.CONTEXT -> TIER_BADGE_CONTEXT
                }
                val tierLabel = when (swapTier) {
                    Tier.ANTHOLOGY -> "名篇"
                    Tier.EXPLORE -> "偶遇"
                    Tier.CONTEXT -> if (themes.isNotEmpty()) "按你的偏好" else "时序"
                }
                return Result(p, tierBadge, "$tierLabel·换的第 $swap 句")
            }
        }
        val festival = JiguCalendar.festival(today)
        if (festival != null) {
            db.calendarPoemIds("festival", festival).takeIf { it.isNotEmpty() }
                ?.let { ids ->
                    db.poemById(ids[absIndex(today, ids.size)])?.let {
                        return Result(it, festival, "今天是$festival")
                    }
                }
        }
        val termToday = JiguCalendar.termOn(today)
        if (termToday != null) {
            db.calendarPoemIds("solar_term", termToday).takeIf { it.isNotEmpty() }
                ?.let { ids ->
                    db.poemById(ids[absIndex(today, ids.size)])?.let {
                        return Result(it, termToday, "今日交$termToday")
                    }
                }
        }
        val n = count()
        if (n <= 0) return null
        val curTerm = JiguCalendar.currentTerm(today)
        // 季节情境（D-019，对齐今日诗词思路）：每 4 天里 1 天优先当前节气配诗池，
        // 其余日子走配平后的精选池；节气池空则自然回退精选池。
        if (curTerm != null && Math.floorMod(today.toEpochDay(), 4L) == 0L) {
            db.calendarPoemIds("solar_term", curTerm).takeIf { it.isNotEmpty() }
                ?.let { ids ->
                    db.poemById(ids[absIndex(today, ids.size)])?.let {
                        // D-087：角标用「应时」而非节气名（节气 15 天不变），节气入 why
                        return Result(it, "应时", "$curTerm·候物")
                    }
                }
        }
        // 天气情境槽（R4/D-045，可选联网）：城市已配置且当日天气在手 → 每 3 天里 1 天走天气题材池；
        // 角标沿用节气，无节气时用天气（今日·雨/晴/雪）。
        val weather = WeatherService.weatherToday(context)
        val weatherThemes = weather?.let { MoodProfiles.weatherThemes(it.code) }.orEmpty()
        if (weather != null && weatherThemes.isNotEmpty() && Math.floorMod(today.toEpochDay(), 3L) == 1L) {
            db.curatedThemeOrder(weatherThemes).takeIf { it.isNotEmpty() }
                ?.let { ids ->
                    db.poemById(ids[absIndex(today, ids.size)])?.let {
                        val label = MoodProfiles.weatherLabel(weather.code)
                        return Result(
                            it,
                            curTerm ?: label,
                            if (weather.city.isNotBlank()) "$label·${weather.city}" else "今日$label",
                        )
                    }
                }
        }
        // 关注诗人轻加权（D-043 R3，用户定案"适度加权，不要太大"）：每 5 天 1 天优先
        // 关注作者的名气作（精选池内），其余日子仍是全库——主体不被关注人挤占。
        val followed = db.followedAuthorIds()
        if (followed.isNotEmpty() && Math.floorMod(today.toEpochDay(), 5L) == 2L) {
            db.curatedByFollowed(followed).takeIf { it.isNotEmpty() }
                ?.let { list ->
                    val p = list[absIndex(today, list.size)]
                    // D-087：角标改为「关注」而非节气名——这条每 5 天才触发，
                    // 若用 curTerm 会让角标零星跳回「大雪」，与档位角标不一致。
                    return Result(p, "关注", "你关注的诗人")
                }
        }
        // ===================================================================
        // D-080 三档池（用户 2026-12-14：个性化 + 名篇 + 多样性）
        // ===================================================================
        // 诊断依据：旧池 7,006 首里汉魏占 78%（南朝梁 1566/晋 1006），
        // 唐诗仅 5.6%、宋词 4.1% —— 随机 10 天有 8 天看到汉魏冷门诗。
        // 三档按「日期决定档位」轮转，长期比例稳定，且同日可复现：
        //   名篇档 40%（0,1,2,3）  权威选本 632 + 名句 379 → 并集 947，唐 44%/宋 33%
        //   情境档 35%（4,5,6）    题材偏好/心情/状态/关注/节气（个性化主力）
        //   探索档 25%（7,8,9）    全库按朝代分层每层 ≤60（多样性，拉平汉魏失衡）
        //
        // **比例定案说明（2026-12-14 用户授权按 agent 判断）**：
        // 用户要「个性化 + 名篇 + 多样性」三者兼顾，且明确**不排除无名氏**
        // （诗经/古诗十九首的无名氏是经典，不能因「无名」而弃）。
        // 定 40/35/25 的理由：
        //   - 名篇 40% 保证「打开就有好诗」——这是当前最大痛点（原池汉魏 78%）
        //   - 情境 35% 承载全部个性化能力（偏好/心情/状态/关注/天气）
        //   - 探索 25% 从 20% 上调：用户要多样性，20% 时汉魏冷门几乎无机会，
        //     25% 约每 4 天一次「偶遇」，既新鲜又不喧宾夺主
        val slot = Math.floorMod(today.toEpochDay(), 20L)
        val tier = when {
            slot < 8 -> Tier.ANTHOLOGY   // 8/20 = 40%
            slot < 15 -> Tier.CONTEXT    // 7/20 = 35%
            else -> Tier.EXPLORE         // 5/20 = 25%
        }
        when (tier) {
            Tier.ANTHOLOGY -> {
                // D-082：用「大家优先」顺序（4:3:2 三层交错），保证李白/杜甫/苏轼等
                // 顶级名家在头一个月就出现，而不是排在随机洗牌的后半段。
                val p = db.anthologyPriorityAtOffset(
                    slot.toInt() + today.toEpochDay().toInt(), themes,
                )
                if (p != null) {
                    val why = when {
                        themes.isNotEmpty() -> "名篇·按你的偏好"
                        else -> "历代选本公认的佳作"
                    }
                    // D-087：badge 曾固定返回 curTerm（节气名）→ 15 天都是「大雪」，
                    // 用户明确反馈「好长时间都显示这个」。改为体现**当天档位**，
                    // 让角标本身有信息量（今天是名篇/情境/偶遇），节气则退到 why。
                    return Result(p, TIER_BADGE_ANTHOLOGY, why)
                }
            }
            Tier.EXPLORE -> {
                val p = db.exploreAtOffset(today.toEpochDay().toInt())
                if (p != null) {
                    val why = if (curTerm != null) "$curTerm·换个口味" else "不常读到的角落"
                    return Result(p, TIER_BADGE_EXPLORE, why)
                }
            }
            Tier.CONTEXT -> {
                // 情境档下方继续走原有的偏好/全池逻辑（保持既有行为）
            }
        }
        val poem = atOffset(absIndex(today, n)) ?: return null
        // D-087：情境档角标改为「时序」+ 节气/偏好移入 why，避免 15 天都是同一个节气名。
        // D-089：why 里的节气进一步细化为**七十二候**（每 5 天一变），
        //        时间分辨率从 15 天 → 5 天。见 SolarTermHou。
        val houLabel = SolarTermHou.label(curTerm, today, JiguCalendar.currentTermStart(today))
        val ctxWhy = buildString {
            if (themes.isNotEmpty()) {
                append("按你的题材偏好")
                if (houLabel != null) append(" · ").append(houLabel)
            } else if (houLabel != null) {
                append(houLabel)
            } else if (curTerm != null) {
                append("$curTerm·时序")
            } else {
                append("时序流转")
            }
        }
        return Result(poem, TIER_BADGE_CONTEXT, ctxWhy)
    }

    /** D-080 三档池 */
    enum class Tier { ANTHOLOGY, CONTEXT, EXPLORE }

    /**
     * 档位角标（D-087）。
     *
     * **为什么改**：三档池改造后三个分支都返回 `curTerm`（节气名），
     * 而节气一持续就是 15 天——用户反馈「好长时间都显示今日·大雪」。
     * 角标本该每天有变化（原是节日/天气/偏好/节气四种），退化成只剩节气。
     * 现改为体现**当天档位**，角标本身就有信息量，节气则移入 why（今日注）。
     */
    private const val TIER_BADGE_ANTHOLOGY = "名篇"
    private const val TIER_BADGE_CONTEXT = "时序"
    private const val TIER_BADGE_EXPLORE = "偶遇"

    private fun absIndex(date: LocalDate, size: Int): Int =
        ((date.toEpochDay() % size + size) % size).toInt()

    /** 每日一句日志（诗历）：prefs JSON {epochDay: {id, badge, why}}，保留 730 天。
     *  每次覆盖当日条目（换一首后记最后展示的一句）。 */
    fun logShown(context: Context, today: LocalDate, r: Result) {
        runCatching {
            val prefs = context.getSharedPreferences("jigu_prefs", android.content.Context.MODE_PRIVATE)
            val obj = org.json.JSONObject(prefs.getString(LOG_KEY, "{}") ?: "{}")
            val entry = org.json.JSONObject().put("id", r.poem.id)
            r.badge?.let { entry.put("badge", it) }
            r.why?.let { entry.put("why", it) }
            obj.put(today.toEpochDay().toString(), entry)
            while (obj.length() > LOG_CAP) {
                val oldest = obj.keys().asSequence().minByOrNull { it.toLongOrNull() ?: 0L } ?: break
                obj.remove(oldest)
            }
            prefs.edit().putString(LOG_KEY, obj.toString()).apply()
        }
    }

    /** 诗历时间线：按天倒序；poem_id 跨版本漂移时该条目自然失联（读取时跳过）。 */
    fun history(context: Context): List<LogEntry> {
        return runCatching {
            val prefs = context.getSharedPreferences("jigu_prefs", android.content.Context.MODE_PRIVATE)
            val obj = org.json.JSONObject(prefs.getString(LOG_KEY, "{}") ?: "{}")
            obj.keys().asSequence()
                .mapNotNull { key ->
                    val day = key.toLongOrNull() ?: return@mapNotNull null
                    val e = obj.optJSONObject(key) ?: return@mapNotNull null
                    val id = e.optInt("id", -1)
                    if (id < 0) return@mapNotNull null
                    LogEntry(
                        LocalDate.ofEpochDay(day),
                        id,
                        e.optString("badge").ifBlank { null },
                        e.optString("why").ifBlank { null },
                    )
                }
                .sortedByDescending { it.date.toEpochDay() }
                .toList()
        }.getOrDefault(emptyList())
    }

    /**
     * 往年今天（D-092 / 调研 S6）。
     *
     * 找出与 [today] **同月同日**、但年份更早的记录（最多回溯 2 年，
     * 因为 LOG_CAP=730 正好覆盖两年）。
     *
     * **设计取舍**：
     *  - **不做推送提醒**——会与「今天有新诗」的语义冲突（调研明确红线）
     *  - 只在诗历页内展示，且**只在与今天同月同日时显示**，平时完全不出现
     *  - 没有往年记录时返回空列表（不显示空壳）
     *
     * @return 往年同日的记录，按年份倒序（最近的年份在前）
     */
    fun onThisDayPast(context: Context, today: LocalDate): List<LogEntry> =
        history(context).filter {
            it.date.monthValue == today.monthValue &&
                it.date.dayOfMonth == today.dayOfMonth &&
                it.date.year < today.year
        }.sortedByDescending { it.date.year }

    /** 判断某一条记录是否是「往年今天」（供列表条目标注用）。 */
    fun isFromPreviousYear(entryDate: LocalDate, today: LocalDate): Boolean =
        entryDate.monthValue == today.monthValue &&
            entryDate.dayOfMonth == today.dayOfMonth &&
            entryDate.year < today.year
}
