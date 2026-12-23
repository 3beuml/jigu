package com.jigu.app.data

import android.content.Context

/** 应用设置（原在 Artwork.kt 内；批11 拆除赏画体系后抽出独立，只余推送设置） */
object JiguSettings {

    private const val PREFS = "jigu_prefs"

    fun pushEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_PUSH, true)

    fun setPushEnabled(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_PUSH, value).apply()
    }

    fun pushHour(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("push_hour", 7)

    fun pushMinute(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("push_minute", 30)

    fun setPushTime(context: Context, hour: Int, minute: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt("push_hour", hour).putInt("push_minute", minute).apply()
    }

    private const val KEY_PUSH = "push_enabled"

    // ---------- 推送频率档位（D-090 / 调研 S5）----------
    /**
     * 推送频率：
     *  - [DAILY]      每天一条（**默认**，汲古核心价值「一天一首诗」）
     *  - [SOLAR_ONLY] 只在节气交节日与候更替日推（每 5 天最多一条）
     *
     * **为什么加**：调研发现参照产品（岁时记）「每五天最多一条，文案即内容，不做营销推送」。
     * 汲古的每日一首是核心，但应该给「觉得被打扰」的用户一个出口——
     * 而不是只能整个关掉推送（关掉就彻底失去了）。
     */
    enum class PushMode { DAILY, SOLAR_ONLY }

    fun pushMode(context: Context): PushMode {
        val v = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PUSH_MODE, null)
        return if (v == PushMode.SOLAR_ONLY.name) PushMode.SOLAR_ONLY else PushMode.DAILY
    }

    fun setPushMode(context: Context, mode: PushMode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_PUSH_MODE, mode.name).apply()
    }

    private const val KEY_PUSH_MODE = "push_mode"

    /**
     * 今天是否是「值得推送的日子」——SOLAR_ONLY 档的判定。
     *
     * 判据：**交节日** 或 **候更替日**（距交节 0/5/10 天，即每候第一天）。
     * 这样 SOLAR_ONLY 档每 5 天最多一条，一年约 72 条（对齐七十二候）。
     *
     * @return true 表示今天该推
     */
    fun isSolarPushDay(date: java.time.LocalDate): Boolean {
        // 由调用方传入 JiguCalendar 的数据；这里只做纯日期判断
        val start = JiguCalendar.currentTermStart(date) ?: return true   // 数据缺失 → 退回每天推
        val daysIn = java.time.temporal.ChronoUnit.DAYS.between(start, date).toInt()
        // 交节日(0) 或 每候首日(5,10)
        return daysIn % 5 == 0
    }

    // ---------- 正文字号档位（D-112 / P2-4）----------
    /**
     * 详情页正文字号档位。
     *
     * **为什么加**：阅读器没有字号设置，对中老年用户是硬伤（调研 P2-4）。
     * 详情页正文默认 25sp；四档覆盖「想一屏看更多」到「要大字」。
     * 只影响详情页正文（`poemFontSize` 基准值）——不改进度条/列表/标题层级。
     */
    enum class TextScale(val bp: Int) { SMALL(22), NORMAL(25), LARGE(29), XLARGE(33) }

    fun textScale(context: Context): TextScale {
        val v = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_TEXT_SCALE, TextScale.NORMAL.bp)
        return TextScale.entries.firstOrNull { it.bp == v } ?: TextScale.NORMAL
    }

    fun setTextScale(context: Context, scale: TextScale) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_TEXT_SCALE, scale.bp).apply()
    }

    private const val KEY_TEXT_SCALE = "text_scale_bp"


    // ---------- 今日诗偏好（D-030）：题材多选，逗号分隔存储 ----------
    private const val KEY_THEMES = "pref_themes"

    fun preferredThemes(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_THEMES, "")?.split(',')?.filter { it.isNotBlank() }.orEmpty()

    fun setPreferredThemes(context: Context, themes: List<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_THEMES, themes.joinToString(",")).apply()
    }

    // ---------- R4 情境（D-045）：心情多选 / 最近状态 / 天气城市 ----------
    private const val KEY_MOODS = "pref_moods"
    private const val KEY_STATUS = "pref_status"
    private const val KEY_CITY = "weather_city"

    fun moodTags(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MOODS, "")?.split(',')?.filter { it.isNotBlank() }.orEmpty()

    fun setMoodTags(context: Context, tags: List<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_MOODS, tags.joinToString(",")).apply()
    }

    fun lifeStatus(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_STATUS, "默认") ?: "默认"

    fun setLifeStatus(context: Context, value: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_STATUS, value).apply()
    }

    fun weatherCity(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CITY, "") ?: ""

    fun setWeatherCity(context: Context, value: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_CITY, value.trim()).apply()
    }

    // ---------- R9 书架自选置顶（D-046）：长按卡片置顶，置顶卡排架首 ----------
    private const val KEY_PINNED = "pinned_modules"

    fun pinnedModules(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PINNED, "")?.split(',')?.filter { it.isNotBlank() }.orEmpty()

    fun setPinnedModules(context: Context, mods: List<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_PINNED, mods.joinToString(",")).apply()
    }
}

/** 情境映射（D-045）：心情/状态/天气 → 题材池（题材词表 30 类内取交集） */
object MoodProfiles {

    /** 心情 → 题材（多选） */
    val MOODS: List<Pair<String, List<String>>> = listOf(
        "振奋豪迈" to listOf("边塞", "爱国", "咏史怀古"),
        "闲适养心" to listOf("田园", "山水", "饮酒"),
        "思念怀人" to listOf("送别", "思乡", "相思"),
        "静夜读书" to listOf("读书", "写月", "惜时"),
        "低落自慰" to listOf("田园", "山水", "写雨"),
        "天伦之乐" to listOf("儿童", "田园", "写花"),
    )

    /** 最近状态 → 题材（单选持续偏向） */
    val STATUS: List<Pair<String, List<String>>> = listOf(
        "默认" to emptyList(),
        "备考冲刺" to listOf("读书", "惜时", "爱国"),
        "近期低落" to listOf("田园", "山水", "写雨", "饮酒"),
        "闲居养心" to listOf("田园", "山水", "饮酒", "写花"),
        "求职闯荡" to listOf("边塞", "爱国", "咏史怀古"),
        "退休颐养" to listOf("田园", "山水", "儿童", "写花"),
    )

    /** 天气码（open-meteo WMO）→ 题材 */
    fun weatherThemes(code: Int): List<String> = when (code) {
        in 0..1 -> listOf("山水", "田园")
        in 2..3, 45, 48 -> listOf("咏物", "山水")
        in 51..67, in 80..82, in 95..99 -> listOf("写雨", "田园")
        in 71..77, 85, 86 -> listOf("写雪", "梅花")
        else -> emptyList()
    }

    fun weatherLabel(code: Int): String = when (code) {
        in 0..1 -> "晴"
        in 2..3, 45, 48 -> "阴"
        in 51..67, in 80..82, in 95..99 -> "雨"
        in 71..77, 85, 86 -> "雪"
        else -> ""
    }
}
