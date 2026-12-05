package com.jigu.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.jigu.app.R
import kotlin.math.pow

// 诗文正文字体：霞鹜文楷子集（tools/fonts/subset_font.py 按语料裁剪），缺字走系统衬线兜底
val Wenkai = FontFamily(Font(R.font.wenkai_regular))

val PoemTextStyle = TextStyle(
    fontFamily = Wenkai,
    fontWeight = FontWeight.Normal,
    fontSize = 25.sp,
    lineHeight = 46.sp,
)

val PoemTitleStyle = TextStyle(
    fontFamily = Wenkai,
    fontWeight = FontWeight.Medium,
    fontSize = 18.sp,
    lineHeight = 26.sp,
)

/** 列表预览行（收藏/相关/搜索）：用文楷子集——系统字体缺生僻字会出豆腐（走查 P0-4） */
val PoemBodySmallStyle = TextStyle(
    fontFamily = Wenkai,
    fontWeight = FontWeight.Normal,
    fontSize = 13.sp,
    lineHeight = 18.sp,
)

/**
 * 全局排版体系（D-072 / UI 调研 A1）。
 *
 * **为什么建**：此前 `Typography()` 用 Material3 默认值——字体家族是系统 Roboto/思源，
 * 而详情页标题又硬编码 `FontFamily.Serif`，导致「标题、正文、界面文字」三家字体并存，
 * 层级感完全失效（UI 调研原话：「自相矛盾，不是缺美术」）。
 *
 * **设计原则**（取自微诗开发者长文）：
 * 「每一处调整都在回答一个问题：怎样让人读得更舒服，而不是看起来更古风」
 * → 所以：
 * 1. **全家族统一文楷**：中文字体只有一套，靠字号/字重/字距建层级，不靠混搭字体。
 *    文楷本身是有书写感的楷体，已足够「古」；再混宋体反而割裂。
 * 2. **行高放宽**：中文方块字比拉丁字母需要更多行距，默认 1.2~1.4 偏挤，取 1.5~1.7。
 * 3. **字重克制**：只用 Normal/Medium，不用 Bold——书法感字体加粗会显「黑体化」。
 * 4. **标题微收字距**：中文标题字距略收（-0.2sp）显紧凑庄重；正文不动。
 */
val JiguTypography = Typography(
    // 大标题（今日页年月、详情页诗题）：有意境，稍大
    displaySmall = TextStyle(
        fontFamily = Wenkai,
        fontWeight = FontWeight.Medium,
        fontSize = 32.sp,
        lineHeight = 44.sp,
        letterSpacing = 1.sp,
    ),
    // 页面标题
    headlineMedium = TextStyle(
        fontFamily = Wenkai,
        fontWeight = FontWeight.Medium,
        fontSize = 22.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.5.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = Wenkai,
        fontWeight = FontWeight.Medium,
        fontSize = 19.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.3.sp,
    ),
    // 区块标题（「注释」「评点」「相关诗词」等）
    titleLarge = TextStyle(
        fontFamily = Wenkai,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = Wenkai,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    // 正文：界面文字用 16sp/26sp（比默认宽松）
    bodyLarge = TextStyle(
        fontFamily = Wenkai,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 26.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = Wenkai,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 23.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = Wenkai,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 19.sp,
    ),
    // 标签/按钮
    labelLarge = TextStyle(
        fontFamily = Wenkai,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.3.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = Wenkai,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = Wenkai,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.2.sp,
    ),
)

// 宣纸与墨（D-004 素雅主调），主色随节气换传统色（D-004 节气换肤），印章朱红保持品牌不变
private val XuanPaper = Color(0xFFF7F3EA)
/**
 * 卡片色（D-074 / 配色调研 S1）：从宣纸向墨压 8%。
 *
 * **为什么改**：旧值 `#EFE9DC` 对底 ΔE00 仅 **2.72**，低于「浮出」阈值 4.0——
 * 卡片几乎与底同色，层次靠不住（用户感知不到「这是一张卡」）。
 * 新值 ΔE00 **4.74** ✔，色相仍在黄褐族（C=9.1），**不引入新色相**——
 * 这就是「随类赋彩」的工程版：不新造色，只调明度。
 */
private val XuanPaperDim = Color(0xFFEAE3D2)
private val Ink = Color(0xFF23211C)
private val InkSoft = Color(0xFF5C574C)
/**
 * 正文浓墨（D-074）：墨向白 9%，11.06:1。
 *
 * **为什么新增**：焦墨 `#23211C` 对纸 14.52:1 偏高，长文阅读 10~12.5 更舒适
 * （对比度过高会加剧视觉疲劳）。标题保留焦墨（需要力度），正文用这一级。
 */
private val InkBody = Color(0xFF373530)
private val Cinnabar = Color(0xFF9E2F26)
private val OnCinnabar = Color(0xFFFFF6F2)

/**
 * 淡界 / 强界（D-074）：墨分五色 → 两级边框。
 *
 * **为什么拆两级**：旧单一 outline `#C6BEAC` 对纸只有 **1.67:1**，低于 WCAG 3:1——
 * 只能做装饰线，**不能做输入框/分隔等功能线**（用户看不清「这里可以输入」）。
 * - outlineVariant `#DBD2BD`：装饰线（仅需可辨，关门/卡片描边）
 * - outline `#8E8168`：功能线（3.45:1 ✔，输入框/选中态/必要性分隔）
 */
private val OutlineDeco = Color(0xFFDBD2BD)
private val OutlineFunc = Color(0xFF8E8168)

private val NightGround = Color(0xFF16140F)
/**
 * 夜间卡片（D-074 / S4）：夜底向白 5.5%。
 * 旧值 `#201D16` ΔE00 仅 3.38，同样浮不出；新值 **4.86** ✔。
 */
private val NightSurface = Color(0xFF242017)
private val NightInk = Color(0xFFE9E2D2)
/**
 * 夜间正文（D-074）：压暗 11%，11.15:1。
 * 旧 `#E9E2D2` 14.26:1 过亮，夜读刺眼。
 */
private val NightInkBody = Color(0xFFCFC9BB)
/** 夜间次文字（D-074）：旧 `#A69E8C` 仅 6.92，提一档到 8.06:1。 */
private val NightInkSoft = Color(0xFFB3AB99)
/** 夜间强界（D-074）：旧 `#4E4A3E` 仅 2.08:1，新值 3.10:1 ✔ */
private val NightOutlineFunc = Color(0xFF6B6354)
/** 夜间强调（D-074）：玉红 `#C04851` 混白 28%——保品牌血统、进 6.04:1 舒适区。
 *  为什么不直接桃红 `#F47983`：夜底 6.93 但偏「荧光」（V=96/S=50），刺眼。 */
private val NightAccent = Color(0xFFD27B82)

private val LightScheme = lightColorScheme(
    primary = Cinnabar,
    onPrimary = OnCinnabar,
    background = XuanPaper,
    onBackground = Ink,
    surface = XuanPaper,
    onSurface = Ink,
    surfaceVariant = XuanPaperDim,
    onSurfaceVariant = InkSoft,
    outline = OutlineFunc,
    outlineVariant = OutlineDeco,
)

private val DarkScheme = darkColorScheme(
    primary = NightAccent,
    onPrimary = Color(0xFF2A1310),
    background = NightGround,
    onBackground = NightInk,
    surface = NightSurface,
    onSurface = NightInkBody,
    surfaceVariant = NightSurface,
    onSurfaceVariant = NightInkSoft,
    outline = NightOutlineFunc,
    outlineVariant = Color(0xFF2C2620),
)

/** 节气 -> (亮色主色, 暗色主色)，两节气一组共十二组，皆为低饱和传统色。
 *
 * D-070 / D-054 决策 4：色值统一取自 `TraditionalColors`（28 个标准传统色），
 * 并修正 3 处与标准色名不符的值：
 *   - 月白 #5C7C99 → 标准月白 #D6ECF0（微带青蓝的白）。
 *     ⚠️ 但月白太浅做不了主色（对比度不足），故白露/秋分主色改用「黛蓝」系深色，
 *     月白保留在调色板供浅色装饰 / 暗色亮色点缀使用。
 *   - 黛蓝 #4A5A78 → 标准 #425066（立冬/小雪）
 *   - 玄青 #3C4A66 → 标准 #3D3B4F（大雪/冬至）
 */
private val TERM_TONES: Map<String, Pair<Color, Color>> = mapOf(
    "立春" to (Color(0xFF4E8172) to Color(0xFF82B39F)),   // 苍筤
    "雨水" to (Color(0xFF4E8172) to Color(0xFF82B39F)),
    "惊蛰" to (Color(0xFFB4637A) to Color(0xFFE39AAB)),   // 桃夭
    "春分" to (Color(0xFFB4637A) to Color(0xFFE39AAB)),
    "清明" to (Color(0xFF5E8C4A) to Color(0xFF93BD7E)),   // 柳绿
    "谷雨" to (Color(0xFF5E8C4A) to Color(0xFF93BD7E)),
    "立夏" to (Color(0xFF4A8A6E) to Color(0xFF7CB8A0)),   // 梅子青
    "小满" to (Color(0xFF4A8A6E) to Color(0xFF7CB8A0)),
    "芒种" to (Color(0xFF38688C) to Color(0xFF6F9CBE)),   // 石青
    "夏至" to (Color(0xFF38688C) to Color(0xFF6F9CBE)),
    "小暑" to (Color(0xFFB04F3E) to Color(0xFFDE8A74)),   // 朱明
    "大暑" to (Color(0xFFB04F3E) to Color(0xFFDE8A74)),
    "立秋" to (Color(0xFF998A3D) to Color(0xFFC4B56E)),   // 秋香
    "处暑" to (Color(0xFF998A3D) to Color(0xFFC4B56E)),
    // 白露/秋分：旧值 #5C7C99 误标为「月白」（标准月白 #D6ECF0 太浅不能作主色）。
    // 改用「黛绿」#426666（秋季青苍，对比度 6.32 可作主色，且不与邻近组撞色）。
    "白露" to (TraditionalColors.DaiLv to Color(0xFF93AFC7)),
    "秋分" to (TraditionalColors.DaiLv to Color(0xFF93AFC7)),
    "寒露" to (Color(0xFF8A7A55) to Color(0xFFB8A87E)),   // 缃叶
    "霜降" to (Color(0xFF8A7A55) to Color(0xFFB8A87E)),
    "立冬" to (TraditionalColors.DaiLan to Color(0xFF7D8FAE)),   // 黛蓝（标准值）
    "小雪" to (TraditionalColors.DaiLan to Color(0xFF7D8FAE)),
    "大雪" to (TraditionalColors.XuanQing to Color(0xFF6F7FA0)), // 玄青（标准值）
    "冬至" to (TraditionalColors.XuanQing to Color(0xFF6F7FA0)),
    "小寒" to (Color(0xFF6E7B8E) to Color(0xFF9FACC0)),   // 素采
    "大寒" to (Color(0xFF6E7B8E) to Color(0xFF9FACC0)),
)

@Composable
fun JiguTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    term: String? = null,
    content: @Composable () -> Unit,
) {
    val tone = term?.let { TERM_TONES[it] }
    val primary = tone?.let { if (darkTheme) it.second else it.first } ?: Cinnabar
    val base = if (darkTheme) DarkScheme else LightScheme
    MaterialTheme(
        colorScheme = base.copy(
            primary = primary,
            // D-070：onPrimary 按 primary 亮度自动选深浅，防止主色偏浅时白字看不见。
            // 背景：28 色里有 9 个浅色（月白 #D6ECF0 配白字对比度仅 1.23，几乎不可读）。
            onPrimary = if (primary.luminance() > 0.5f) {
                Color(0xFF1C1A16)   // 浅主色 → 深字
            } else if (darkTheme) {
                Color(0xFF14110C)
            } else {
                OnCinnabar
            },
        ),
        typography = JiguTypography,
        content = content,
    )
}

/** 相对亮度（WCAG 公式的近似，用于判断该配深字还是浅字）。 */
private fun Color.luminance(): Float {
    fun lin(c: Float) = if (c <= 0.03928f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    return 0.2126f * lin(red) + 0.7152f * lin(green) + 0.0722f * lin(blue)
}

/**
 * 墨分五色 → UI 五级墨阶（D-074 / 配色调研 §1.4）。
 *
 * **为什么需要**：调研发现代码里有 **30 处零散 `alpha`**（`.copy(alpha = 0.55f)` 之类），
 * 各自拍脑袋定浓淡，既不统一也会叠在不同底上失控。张彦远「运墨而五色具」——
 * 层次应该用**明度**做，且五级要成体系。
 *
 * 用法：正文用 [InkLevels.Body] 或 [InkLevels.BodyDark]，
 * 而不是继续写 `color.copy(alpha = 0.6f)`。
 */
object InkLevels {
    /** 亮色五级（焦墨 → 淡墨），对宣纸对比度依次 14.52 / 11.06 / 6.49 / 3.9 / 2.2 */
    val Heading = Color(0xFF23211C)   // 焦：标题、名句
    val Body = Color(0xFF373530)      // 浓：正文（11.06:1，长文护眼）
    val Secondary = Color(0xFF5C574C) // 重：次文字、署名
    val Tertiary = Color(0xFF8A8881)  // 淡：辅助信息、时间戳
    val Faint = Color(0xFFC0BCB5)     // 清：占位符、禁用态

    /** 暗色五级（月白 → 淡墨），对夜底对比度依次 14.26 / 11.15 / 8.06 / 5.2 / 2.8 */
    val HeadingDark = Color(0xFFE9E2D2)
    val BodyDark = Color(0xFFCFC9BB)
    val SecondaryDark = Color(0xFFB3AB99)
    val TertiaryDark = Color(0xFF8A857A)
    val FaintDark = Color(0xFF5C5950)
}
