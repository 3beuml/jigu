package com.jigu.app.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigu.app.ui.theme.PoemTextStyle
import com.jigu.app.ui.theme.Wenkai

/**
 * 统一诗文排版（P排-1~3 落地；规则草案与外部参照见 docs/RESEARCH-2026-11-04-诗文排版参照.md）：
 * - 诗词/词曲/楚辞：断句 → 句读组（。！？收束的整句）整句成行（≤18 字；词按韵断成行，
 *   取法龙榆生谱式，根治 「转朱阁，／低绮户，／照无眠。」 式碎行，P排-1）
 *   超长句（衬字/长调）退回逐逗拆行 → 全诗居中成柱。
 * - 章/段两级间距：多行段=诗经章/组诗一首，段距 22dp > 行距 6dp（P排-1）。
 * - 行尾句读行右移 1/4 字校轴：全角句读墨迹居字面左半，居中轴观感偏左，回正不加悬挂（P排-2）。
 * - 字号统一由最长行+屏宽定（下限 18sp，保证一行不折行）；单段长篇（歌行/长序）保留行数降档（P1-5）。
 * - 小序/长段：缩进两字、小一档的左对齐块（P排-3）。
 * - 古文/语录/蒙学（PROSE）：逐段左对齐、段首缩进两字（P排-3），段距大于行距。
 * 标题与署名由调用方居中。
 */

/** 散文类目（D-046 R8 / D-060 集中）：走「段落目录 + 续读」的分类。
 *  与 Categories.PROSE_CATS 同源——改分类只改 Categories.kt。 */
internal val PROSE_CATEGORIES: Set<String> = com.jigu.app.data.Categories.PROSE_CATS

private val TERM = setOf('，', '。', '！', '？', '；', '：', '、', ',', '.', ';', ':',
    '"', '\u201d', '\u2019', '）', '》', '」', '』', '）', '］', '】')

/** 段首缩进用两枚全角空格：离线只读，复制带缩进可接受（P排-3 实现备案） */
internal const val INDENT = "　　"

private fun String.plainLen(): Int = count { it !in TERM && !it.isWhitespace() }

/** 一段 → 展示行列表：句读组整句成行（P排-1，句长 ≤ maxSentence 实字），超长句逐逗拆行（非末逗保留），
 * 无逗可拆的衬字长句按定长硬切兜底 */
fun paragraphToLines(paragraph: String, maxSentence: Int = 18): List<String> {
    // 句 = 以 。！？ 收束的整句（保留标点）
    val sentences = Regex("(?<=[。！？])").split(paragraph.trim())
        .map { it.trim() }.filter { it.isNotEmpty() }
    // 纯闭合标点碎片（如句末引号被切断）并回前句，不单独成行也不丢弃
    val merged = mutableListOf<String>()
    for (s in sentences) {
        if (s.plainLen() == 0 && merged.isNotEmpty()) merged[merged.size - 1] += s
        else merged += s
    }
    val out = mutableListOf<String>()
    for (sentence in merged) {
        val plain = sentence.plainLen()
        when {
            plain == 0 -> {}
            plain <= maxSentence -> out += sentence
            else -> {
                val parts = sentence.split('，').filter { it.isNotBlank() }
                if (parts.size == 1) {
                    out += sentence.chunked(maxSentence + 2)
                } else {
                    parts.forEachIndexed { i, part ->
                        out += if (i < parts.lastIndex) part.trim().trimEnd('，') + "，" else part.trim()
                    }
                }
            }
        }
    }
    return out
}

/** D-112：按字号档位算「一行最多几个实字」（句读组大小）。
 *
 * **为什么需要**：`poemFontSize` 会按屏宽把字号往下压（`fit = (屏宽-48)/(最长行+1.5)`）——
 * 用户选了「大/特大」，如果行还是 12 字，fit 只有 ~25sp，字号会被压回默认值（实测
 * 大/特大 行高都是 69px 没变化）。所以大字号下必须**把每行拆短**，让 fit 放得下目标字号。
 *
 * - 默认/小字（≤25）：保持 P排-1 的 18 字句读组不变（不破坏既有排版）；
 * - 大/特大（>25）：按屏宽÷(字号×1.08) 收窄每行字数，下限 6 字、上限 18 字。
 */
internal fun lineBudgetFor(screenWidthDp: Float, baseSize: Int): Int {
    if (baseSize <= 25) return 18
    val budget = ((screenWidthDp - 48f) / (baseSize * 1.08f)).toInt()
    return budget.coerceIn(6, 18)
}

/** 字号自适应：屏宽放不下最长行（含标点列）时收缩；长篇（行数降档，P1-5）仅当整篇为单段歌行体
 * 才启用（组诗/词句组建行不受行数影响，避免误缩）；下限 18sp——20 列句 @18sp 仍不折行。
 *
 * @param baseSize 用户字号档位（D-112：22/25/29/33，默认 25）——长篇降档按相对差值
 *                 （-6/-4）缩放，保证大字号下仍保持「长篇小一档」的层级差。
 */
fun poemFontSize(
    screenWidthDp: Float,
    maxLineLen: Int,
    lineCount: Int,
    longForm: Boolean = false,
    baseSize: Int = 25,
): Int {
    var size = baseSize
    if (longForm && lineCount > 28) size = baseSize - 6 else if (longForm && lineCount > 18) size = baseSize - 4
    val fit = ((screenWidthDp - 48f) / (maxLineLen + 1.5f)).toInt()
    if (fit > 0) size = size.coerceAtMost(fit)
    return size.coerceAtLeast(18)
}

/** 高亮匹配（D-043 R1 名句直达）：忽略句读差异比较；命中行整行标记 */
private fun normForHighlight(s: String): String =
    s.filter { it !in "，。！？；：、·''\"\"「」『』（）()《》〈〉—…–" }

private fun lineMatches(line: String, highlight: String): Boolean {
    if (highlight.isBlank()) return false
    val n = normForHighlight(line)
    val h = normForHighlight(highlight)
    return h.isNotEmpty() && n.contains(h)
}

@Composable
fun PoemBody(
    paragraphs: List<String>,
    category: String,
    highlight: String = "",
    baseSize: Int = 25,
    modifier: Modifier = Modifier,
) {
    if (category in PROSE_CATEGORIES) {
        // 段距 20dp（D-032）：论语/孟子语录体每则 1-3 句独立成段——刻本"每则另起"的呼吸感，
        // 原 12dp 使短段连成一片（用户真机反馈"句子紧挨着"）
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            paragraphs.forEach { para ->
                Text(
                    text = highlightText(INDENT + para, highlight),
                    style = PoemTextStyle.copy(
                        fontSize = baseSize.sp,
                        lineHeight = (baseSize * 1.72).sp,
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        return
    }
    BoxWithConstraints(modifier = modifier) {
        // D-112：大字号（>25）时按屏宽收窄每行字数（句读组大小），否则 fit 会把字号压回 25
        val budget = lineBudgetFor(maxWidth.value, baseSize)
        val linesList = paragraphs.map { paragraphToLines(it, maxSentence = budget) }
        val lineCount = linesList.sumOf { it.size }
        val maxColumns = linesList.flatten().maxOfOrNull { it.length } ?: 10
        // 长篇判定：总长超 P1-5 的 160 且平均每段 >3 行（歌行/长序），组诗/词仍走统一 fit
        val longForm = paragraphs.sumOf { it.length } > 160 && lineCount > 3 * paragraphs.size
        val size = poemFontSize(maxWidth.value, maxColumns, lineCount, longForm, baseSize)
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            linesList.forEachIndexed { index, lines ->
                Column(
                    modifier = if (index > 0 && lines.size > 1) Modifier.padding(top = 16.dp) else Modifier,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (lines.size > 10) {
                        // 小序/长段：小一档、缩进两字的左对齐块（P排-3），不打碎
                        val proseSize = (size - 4).coerceAtLeast(16)
                        Text(
                            text = highlightText(INDENT + paragraphs[index], highlight),
                            style = PoemTextStyle.copy(
                                fontSize = proseSize.sp,
                                lineHeight = (proseSize * 1.7).sp,
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        lines.forEach { line -> PoemLine(line, size, highlight) }
                    }
                }
            }
        }
    }
}

/** 命中段整段标记（prose/小序分支用） */
@Composable
private fun highlightText(text: String, highlight: String): AnnotatedString {
    val base = buildAnnotatedString { append(text) }
    if (!lineMatches(text, highlight)) return base
    return buildAnnotatedString {
        append(text)
        addStyle(
            SpanStyle(background = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
            0,
            text.length,
        )
    }
}

/** 居中诗行（P排-2）：行尾句读的墨迹占字面左半，右半空格把视觉重心拖偏——整行右移 1/4 字回正，
 * 与居中标题/署名的墨迹中轴对齐；非悬挂做法（clreq：中文出版界主流不悬挂）。
 * highlight（D-043 R1）：名句直达时命中行整行淡朱底标记 */
/**
 * 缺字框弱化（D-076 / D-071 遗留项）。
 *
 * **为什么**：`□` 是古籍整理的标准学术标记（表示「底本此处残损，无法辨认原字」），
 * 数据层必须保留（实测 3,431 处，全唐诗补编底本本身就有 1,838）。
 * 但直接用正文字色渲染，会和真实汉字一样醒目——读者会以为是乱码。
 *
 * **做法**：把 `□`/`囗` 渲染成**更淡的颜色**，视觉上退到背景，
 * 读者一眼能看出「这里有个空缺」而不是「这里有个怪字」。
 *
 * 注意：只调颜色，**不替换字符**——保留 `□` 才能如实反映底本状态，
 * 也便于日后比对更好的底本时定位。
 */
@Composable
private fun PoemLine(line: String, size: Int, highlight: String = "") {
    val tail = line.lastOrNull()
    val shift = with(LocalDensity.current) { (size / 4).sp.toDp() }
    val matched = lineMatches(line, highlight)
    val highlightBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
    // 缺字框：淡到接近纸色，但仍可辨（仅作「有处空缺」的视觉提示）
    val faintColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    val text = buildAnnotatedString {
        if (matched) {
            pushStyle(SpanStyle(background = highlightBg))
        }
        line.forEach { ch ->
            if (ch == '□' || ch == '囗') {
                pushStyle(SpanStyle(color = faintColor))
                append(ch)
                pop()
            } else {
                append(ch)
            }
        }
        if (matched) pop()
    }
    Text(
        text = text,
        style = PoemTextStyle.copy(
            fontSize = size.sp,
            lineHeight = (size * 1.9).sp,  // R7：行距 1.8→1.9（用户批"太密/机械"）
        ),
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
        modifier = if (tail != null && tail in TERM) Modifier.offset(x = shift) else Modifier,
    )
}
