# -*- coding: utf-8 -*-
"""批26 唐诗纪事整本入库（D-069）：作为诗话类读物，不做关联。

## 为什么整本入库而非关联
实测（docs/research/TANGSHI-JISHI-EVAL.md）：2,397 条条目中
- 74% 是纯引诗（零增量）
- 629 条含叙述，但只有 4 条能确定为「本诗本事」
- 大量叙述是诗人小传
→ 「按诗关联」不成立；但**整本作为诗话读物有独立价值**（40.9 万字，现存最大诗话）。

## 体例
    卷N               ← 卷锚
    《诗题》云：“…”    ← 诗题 + 引诗 + 相关记载
    诗人名             ← 诗人锚

## 输出
category="shihua", section="唐诗纪事·卷N", title="唐诗纪事·卷N·序"
按「卷 + 条目序号」切分，便于阅读（不强求按诗人/诗题，因为原文就是纪事体）。
"""
import json
import re
from pathlib import Path

SRC = Path(r"C:\Work\scratch\pingdian_src\唐诗纪事.txt")
OUT = Path(r"C:\Work\repos\Jigu\tools\datapack\corpus\tangshi_jishi_full.json")

try:
    from opencc import OpenCC
    _cc = OpenCC("t2s")
    def t2s(x): return _cc.convert(x)
except Exception:
    def t2s(x): return x

VARIANT_MAP = str.maketrans({"鼔": "鼓", "辤": "辞", "疎": "疏", "戸": "户", "徧": "遍"})


def norm(s):
    return s.replace("\ufeff", "").strip()


JUAN_RE = re.compile(r"^卷([一二三四五六七八九十百]+)$")


def main():
    lines = [norm(x) for x in SRC.read_text(encoding="utf-8").split("\n")]
    lines = [x for x in lines if x]

    # 找正文起点：结构是
    #   L4-84   卷名目录（「卷一」「卷二」…）
    #   L88-168 「第N卷 诗人列表」目录
    #   L169-171 序
    #   L172+   正文（「卷一」+ 诗人 + 《诗题》）
    # 策略：最后一个「第N卷」目录行之后，跳过「序」段，找到下一个独立卷锚
    DIR_RE = re.compile(r"^第[一二三四五六七八九十百]+卷")
    dir_idx = [i for i, x in enumerate(lines) if DIR_RE.match(x)]
    start = dir_idx[-1] + 1 if dir_idx else 0
    # 从目录结束处往后找第一个独立卷锚（正文起点）
    for i in range(start, len(lines)):
        if JUAN_RE.match(lines[i]):
            start = i
            break
    print(f"正文起点: L{start} {lines[start][:40]!r}")

    pieces = []
    cur_juan = ""
    buf = []
    seq = 0

    def flush():
        nonlocal buf, seq
        body = t2s(" ".join(x for x in buf if x).strip())
        buf = []
        if len(body) < 30:
            return
        seq += 1
        pieces.append({
            "category": "shihua",
            "title": f"唐诗纪事·{cur_juan}·{seq}" if cur_juan else f"唐诗纪事·{seq}",
            "author": "计有功",
            "dynasty": "宋",
            "section": f"唐诗纪事·{cur_juan}" if cur_juan else "唐诗纪事",
            "paragraphs": [body],
        })

    for x in lines[start:]:
        m = JUAN_RE.match(x)
        if m:
            flush()
            cur_juan = "卷" + m.group(1)
            seq = 0
            continue
        # 卷首「诗人列表」行 → 跳过，它不是正文。
        # 难点：名单里可能夹着书名/篇名（「刘商胡笳十八拍」「白居易九老」），
        # 所以判据放宽为「全角空格分隔 ≥3 段，且整行无句读标点」（正文必有标点）。
        if ("\u3000" in x and x.count("\u3000") >= 2
                and not re.search(r"[，。！？；：“”]", x)):
            continue
        buf.append(x)
        # 每积累约 500 字切一条（纪事体无固定条目边界，按长度切便于阅读）
        if sum(len(b) for b in buf) >= 500:
            flush()
    flush()

    doc = {
        "comment": (
            "批26 唐诗纪事整本（D-069）：宋·计有功撰，81 卷，殆知阁有标点本，PD-old。"
            "作为**诗话类读物**入库（category=shihua），不做「按诗关联」——"
            "实测 2,397 条中仅 4 条可确定为本诗本事（见 docs/research/TANGSHI-JISHI-EVAL.md）。"
            "按「卷 + 长度切分」便于阅读。"
        ),
        "pieces": pieces,
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(doc, ensure_ascii=False, indent=1), encoding="utf-8")

    total = sum(sum(len(x) for x in p["paragraphs"]) for p in pieces)
    print(f"条数: {len(pieces)}")
    print(f"总字数: {total:,}")
    print(f"输出: {OUT}")

    from collections import Counter
    print("\n卷分布（前 8）:")
    for j, n in Counter(p["section"] for p in pieces).most_common(8):
        print(f"  {j}: {n}")


if __name__ == "__main__":
    raise SystemExit(main())
