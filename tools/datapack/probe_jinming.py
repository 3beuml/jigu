# -*- coding: utf-8 -*-
"""金诗/明诗 底本侦察：作者锚识别 + 正文形态（齐言/杂言）统计，判断断句可行性。

两本体例（2026-11-30 侦察）：
- 卷头：「御订全金诗增补中州集巻N」/「明诗综巻N」
- 作者行：「XX【N首】」「XX【N首　补N首】」——含【】且内是 数字+首
- 小传：紧跟作者行的长文本（字/仕/卒/封/薨 等传记特征）
- 明诗独有：【诗话】/【静志居诗话】夹注（【】包裹）
- 金诗独有：附录「附XXX」开头
- 诗题：短行（紧跟小传/诗话后）
- 正文：连续无标点白文，齐言（四/五/七言）或杂言/古风
- 明诗坑：正文末尾与下一作者行粘连（「…林下尽幽期鲁靖王肇煇【二首】」）
"""
import re
from collections import Counter

JINSHI = r"C:\Work\scratch\daizhige_p11\jinshi.txt"
MINGSHI = r"C:\Work\scratch\daizhige_p11\mingshi.txt"

AUTHOR_ANCHOR = re.compile(r"【[一二三四五六七八九十百千0-9]+首[^】]*】")


def analyze(path, name, body_start):
    lines = open(path, encoding="utf-8").read().split("\n")
    print(f"\n{'='*60}\n{name}: {len(lines)} 行，正文自 {body_start}")

    # 统计作者锚
    author_lines = [i for i in range(body_start, len(lines)) if AUTHOR_ANCHOR.search(lines[i])]
    print(f"作者锚【N首】命中: {len(author_lines)} 行")

    # 正文形态：识别诗题后紧跟的正文行，看长度分布判断齐言/杂言
    # 简法：收集「非作者行/非小传/非诗话/非附/非卷头」的正文行，看字符长度
    lengths = Counter()
    for i in range(body_start, len(lines)):
        s = lines[i].strip()
        if not s or len(s) < 4:
            continue
        # 排除明显非正文
        if s.startswith(("附", "【", "巻", "卷", "钦定", "明诗综", "御订", "翰林院")):
            continue
        if AUTHOR_ANCHOR.search(s):
            continue
        # 小传特征：含「字」「封」「薨」「谥」等且无诗意 → 难判，先按长度粗分
        lengths[len(s)] += 1

    # 齐言判定：五言句=5字(可能带标点后6)，七言=7字。白文无标点，整行长度是句长×句数
    # 看长度分布的前 15 档
    print("正文行长度分布 Top15（字数:行数）:")
    for ln, n in lengths.most_common(15):
        print(f"  {ln:3d} 字 × {n:4d} 行")

    # 判断：能被 5 或 7 整除的长度（齐言多句连排）
    five = sum(n for ln, n in lengths.items() if ln % 5 == 0)
    seven = sum(n for ln, n in lengths.items() if ln % 7 == 0)
    total = sum(lengths.values())
    print(f"可被5整除长度行: {five} / {total} ({five/total*100:.0f}%)")
    print(f"可被7整除长度行: {seven} / {total} ({seven/total*100:.0f}%)")


analyze(JINSHI, "全金诗 jinshi.txt", 1060)
analyze(MINGSHI, "明诗综 mingshi.txt", 126)
