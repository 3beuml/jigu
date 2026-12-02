# -*- coding: utf-8 -*-
"""批21 淮南子：有标点整理本解析，整本 21 卷入库。

底本：C:\Work\scratch\daizhige_p11\huainanzi.txt（160,596 字 / 480 非空行）
     西汉·刘安《淮南子》（又名《淮南鸿烈》），四库整理本，**有标点**。

## 体例（2026-12-02 侦察）
    淮南子(西汉)刘安                    ← 题头
    　　卷一　原道训                      ← 卷锚（21 卷：原道/俶真/天文/坠形/时则/览冥/精神/
    　　夫道者，覆天载地，…                ← 正文（每段一行，有标点）
    　　泰古二皇，得道之柄，…              ← 段落续

- 卷锚两种形态：`卷一　原道训`（有全角空格）/`卷二俶真训`（无空格）
- 正文按段分行，每段以句号/问号/叹号结尾
- 夹注极少（4 处「或曰」），需剥

## 输出
category="huainanzi", dynasty="西汉", section="淮南子·卷N 篇名"
**篇粒度**：按卷拆（21 篇），每篇的段落全收（整本）。
"""
import json
import re
import sqlite3
import unicodedata
from collections import Counter
from pathlib import Path

SRC = Path(r"C:\Work\scratch\daizhige_p11\huainanzi.txt")
OUT = Path(r"C:\Work\repos\Jigu\tools\datapack\corpus\huainanzi_full.json")
DB = Path(r"C:\Work\repos\Jigu\build-datapack\jigu-full.db")

# 卷锚：卷一　原道训 / 卷二俶真训 / 卷二十一要略
JUAN_RE = re.compile(r"^\u3000*卷([一二三四五六七八九十]+)\u3000*(.+?)\s*$")
# 夹注（少量）：或曰X → 保留内容，去标记；或作X字 → 整段剥
NOTE_RE = re.compile(r"或曰[一二三四五六七八九十\w]{1,6}")


def norm_text(s):
    s = unicodedata.normalize("NFKC", s or "")
    return s.replace("\u3000", "").replace("\ufeff", "").strip()


def clean_body(s):
    """正文清洗：剥少量夹注。"""
    s = NOTE_RE.sub("", s)
    return s.strip()


def main():
    lines = open(SRC, encoding="utf-8").read().split("\n")

    pieces = []
    juan_no = ""
    juan_name = ""
    paras = []
    dropped = Counter()

    def flush():
        nonlocal paras
        if not juan_name:
            paras = []
            return
        body = [clean_body(p) for p in paras]
        body = [p for p in body if p and re.search(r"[\u4e00-\u9fff]", p)]
        total = sum(len(p) for p in body)
        if total < 20:
            dropped["short"] += 1
        else:
            pieces.append({
                "category": "huainanzi",
                "title": f"淮南子·{juan_name}",
                "author": "刘安",
                "dynasty": "西汉",
                "section": f"淮南子·卷{juan_no}",
                "paragraphs": body,
            })
        paras = []

    for raw in lines:
        s = norm_text(raw)
        if not s:
            continue
        # 题头
        if s.startswith("淮南子("):
            continue
        m = JUAN_RE.match(s)
        if m:
            flush()
            juan_no = m.group(1)
            juan_name = m.group(2).strip()
            continue
        # 正文段
        if juan_name:
            paras.append(s)

    flush()

    doc = {"comment": (
        "批21 淮南子整本（D-057）：西汉·刘安《淮南子》21 卷，殆知阁四库整理本（有标点）。"
        "按卷锚切分，每卷一篇、段全收；剥少量「或曰」夹注。与现库查重。"
    ), "pieces": pieces}
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(doc, ensure_ascii=False, indent=1), encoding="utf-8")

    total_chars = sum(sum(len(x) for x in p["paragraphs"]) for p in pieces)
    print("源行数:", len(lines))
    print("篇数:", len(pieces))
    print("正文字数:", total_chars)
    print("丢弃:", dict(dropped))
    print("输出:", OUT)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
