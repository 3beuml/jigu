# -*- coding: utf-8 -*-
"""批21 晏子春秋：有标点整理本解析，整本 8 卷 215 章入库。

底本：C:\Work\scratch\daizhige_p11\yanzi.txt（57,477 字 / 504 非空行）
     春秋·晏婴（旧题）《晏子春秋》，整理本，**有标点**。

## 体例（2026-12-02 侦察）
    晏子春秋                              ← 题头
    晏子春秋内篇谏上第一凡二十五章          ← 卷锚（8 卷：内篇谏上/下、问上/下、杂上/下 + 外篇）
    庄公矜勇力不顾行义晏子谏第一            ← 章题（215 章）
    庄公奋乎勇力，不顾于行义。…            ← 正文（可多段）

- 卷锚：`晏子春秋内篇X上第N凡M章` / `晏子春秋外篇X第N凡M章`
  ⚠️ 实测只有 2 个卷锚能被简单正则识别，其余卷锚形态可能不同 → 需实测
- 章题：以「晏子谏第N」「第N」结尾的短行
- 夹注 9 处（「或有其字」「或作X」）需剥

## 输出
category="yanzi", dynasty="春秋", section="晏子春秋·卷名"
**章粒度**：每章一篇（章题即 title）。
"""
import json
import re
import unicodedata
from collections import Counter
from pathlib import Path

SRC = Path(r"C:\Work\scratch\daizhige_p11\yanzi.txt")
OUT = Path(r"C:\Work\repos\Jigu\tools\datapack\corpus\yanzi_full.json")

# 卷锚：晏子春秋内篇谏上第一凡二十五章 / 晏子春秋外篇第七凡二十七章 …
JUAN_RE = re.compile(r"^晏子春秋(内篇|外篇)([^\u3000]{1,4})(第[一二三四五六七八九十]+)凡[一二三四五六七八九十百]+章\s*$")
# 章题：…晏子谏第N / …第N（短行，不含标点）
CHAPTER_RE = re.compile(r"^(.{2,40})第([一二三四五六七八九十百]+)\s*$")
# 夹注
NOTE_RE = re.compile(r"(或作[一二三四五六七八九十\w]{1,6}字?|或有[\w]{1,4}字|或曰[\w]{1,6})")


def norm_text(s):
    s = unicodedata.normalize("NFKC", s or "")
    return s.replace("\u3000", "").replace("\ufeff", "").strip()


def clean_body(s):
    return NOTE_RE.sub("", s).strip()


def main():
    lines = open(SRC, encoding="utf-8").read().split("\n")

    pieces = []
    juan = ""
    chap_title = ""
    paras = []
    dropped = Counter()
    in_toc = False   # 跳过目录（如果首段卷锚后紧跟章题列表）

    def flush():
        nonlocal chap_title, paras
        if not chap_title:
            paras = []
            return
        body = [clean_body(p) for p in paras]
        body = [p for p in body if p and re.search(r"[\u4e00-\u9fff]", p)]
        total = sum(len(p) for p in body)
        if total < 20:
            dropped["short"] += 1
        else:
            pieces.append({
                "category": "yanzi",
                "title": chap_title,
                "author": "晏婴",
                "dynasty": "春秋",
                "section": f"晏子春秋·{juan}" if juan else "晏子春秋",
                "paragraphs": body,
            })
        chap_title = ""
        paras = []

    for raw in lines:
        s = norm_text(raw)
        if not s:
            continue
        if s == "晏子春秋":
            continue

        m = JUAN_RE.match(s)
        if m:
            flush()
            # ⚠️ 底本缺陷：实测仅 2 个卷锚（内篇谏上第一 / 内篇杂下第六），
            # 其余 6 卷卷头缺失。若按此标注，中间 5 卷的章会被错误归入「谏上」。
            # 故不采用卷名标注，section 统一为「晏子春秋」（章题本身已足够定位）。
            juan = ""
            continue

        # 章题：短行且无句读，以「第N」结尾
        m = CHAPTER_RE.match(s)
        if m and "，" not in s and "。" not in s and len(s) <= 40:
            flush()
            chap_title = m.group(1).strip()
            continue

        if chap_title:
            paras.append(s)

    flush()

    doc = {"comment": (
        "批21 晏子春秋整本（D-057）：《晏子春秋》8 卷 215 章，殆知阁整理本（有标点）。"
        "按卷锚 + 章题切分，每章一篇；剥少量「或作X」夹注。与现库查重。"
    ), "pieces": pieces}
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(doc, ensure_ascii=False, indent=1), encoding="utf-8")

    total_chars = sum(sum(len(x) for x in p["paragraphs"]) for p in pieces)
    print("源行数:", len(lines))
    print("篇数（章）:", len(pieces))
    print("正文字数:", total_chars)
    print("丢弃:", dict(dropped))
    print("卷分布:")
    for sec, n in Counter(p["section"] for p in pieces).most_common():
        print(f"   {sec}: {n} 章")
    print("输出:", OUT)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
