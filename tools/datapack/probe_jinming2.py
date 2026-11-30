# -*- coding: utf-8 -*-
"""精确验证：金诗/明诗 的「诗题→正文」配对里，正文是否为齐言（可机械断句）。

方法：识别作者锚【N首】→ 找其后的诗题（短行）→ 找诗题后的正文行，
判断正文长度是否能被 4/5/7 整除（齐言），还是杂言/古风。
"""
import re

AUTHOR = re.compile(r"【[一二三四五六七八九十百千0-9]+首")
JINSHI = r"C:\Work\scratch\daizhige_p11\jinshi.txt"
MINGSHI = r"C:\Work\scratch\daizhige_p11\mingshi.txt"
BIO_HINT = re.compile(r"字[一-龥]|仕|卒|薨|封|谥|进士|集$|诗集|遗集")


def probe(path, name, body_start):
    lines = open(path, encoding="utf-8").read().split("\n")
    n = len(lines)
    # 找所有作者锚行
    authors = [i for i in range(body_start, n) if AUTHOR.search(lines[i])]
    seg = {"五言": 0, "七言": 0, "四言": 0, "杂言/古风": 0, "未定": 0}
    samples = {"五言": [], "七言": [], "杂言": []}

    for ai in authors:
        # 从作者锚后找诗题：短行（2~15字），跳过小传/诗话/附
        title_i = None
        for j in range(ai + 1, min(ai + 12, n)):
            s = lines[j].strip()
            if not s:
                continue
            if s.startswith(("【", "附", "巻", "卷")):
                continue
            if AUTHOR.search(s):
                break  # 遇到下一个作者，说明这作者没诗题
            # 诗题特征：短、无句读、非传记
            if len(s) <= 15 and not BIO_HINT.search(s) and "。" not in s:
                title_i = j
                break
        if title_i is None:
            continue
        # 找诗题后的正文行（连续非空、非标记行），收集正文总长
        body_len = 0
        for j in range(title_i + 1, min(title_i + 8, n)):
            s = lines[j].strip()
            if not s:
                continue
            if s.startswith(("附", "【", "巻", "卷", "钦定", "御订", "明诗综", "翰林院")):
                break
            if AUTHOR.search(s):
                break  # 作者粘连 → 正文结束
            body_len += len(s)
        if body_len == 0:
            continue
        # 判断齐言：整首正文长度能被固定字数整除，且总长合理
        if body_len % 7 == 0 and body_len >= 14:
            seg["七言"] += 1
            if len(samples["七言"]) < 2:
                samples["七言"].append((lines[title_i].strip(), body_len))
        elif body_len % 5 == 0 and body_len >= 10:
            seg["五言"] += 1
            if len(samples["五言"]) < 2:
                samples["五言"].append((lines[title_i].strip(), body_len))
        elif body_len % 4 == 0 and body_len >= 8:
            seg["四言"] += 1
        else:
            seg["杂言/古风"] += 1
            if len(samples["杂言"]) < 3:
                samples["杂言"].append((lines[title_i].strip(), body_len))

    total = sum(seg.values())
    qi = seg["五言"] + seg["七言"] + seg["四言"]
    print(f"\n{name}: 可配对的诗 {total} 首")
    print(f"  五言 {seg['五言']} / 七言 {seg['七言']} / 四言 {seg['四言']} = 齐言 {qi} ({qi/total*100:.0f}%)")
    print(f"  杂言/古风 {seg['杂言/古风']} ({seg['杂言/古风']/total*100:.0f}%)")
    for k, v in samples.items():
        if v:
            print(f"  {k} 样例: {v}")


probe(JINSHI, "全金诗", 1060)
probe(MINGSHI, "明诗综", 126)
