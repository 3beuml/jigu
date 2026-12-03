# -*- coding: utf-8 -*-
"""批26 唐诗纪事：按「诗人 + 诗题」解析，产出可关联现库的名篇评点。

## 体例（实测）
    卷二                      ← 卷锚
    明皇　德宗　文宗　宣宗　昭宗  ← 本卷诗人目录（名字间用全角空格）
    明皇                      ← 诗人锚（单独一行）
    《轩游宫十五夜》云：“行迈离秦国，巡方赴洛师。”  ← 诗题 + 引诗
    帝幸蜀，西至剑门，题诗曰：“剑阁横云峻…”          ← 散句 + 引诗

## 解析策略
- 卷锚：`^卷[一二三四五六七八九十]+$`
- 诗人目录行：含全角空格分隔的多人名（在一行）
- 诗人锚：单独一行的 2-4 字人名（且不在目录行里）
- 诗题：`《题名》` 开头
- 评点：诗题后的「云/曰/诗云」等内容

## 输出
产出两用：
1. 整本作为 po literature 入库（category=shihua，属诗话）
2. **抽取「诗人+诗题+诗句」三元组**，供关联现库名篇生成 annotations
"""
import json
import re
import unicodedata
from pathlib import Path

SRC = Path(r"C:\Work\scratch\pingdian_src\唐诗纪事.txt")
OUT = Path(r"C:\Work\repos\Jigu\tools\datapack\corpus\tangshi_jishi.json")

try:
    from opencc import OpenCC
    _cc = OpenCC("t2s")
    def t2s(x): return _cc.convert(x)
except Exception:
    def t2s(x): return x


def norm(s):
    s = unicodedata.normalize("NFKC", s or "")
    return s.replace("\ufeff", "").strip()


JUAN_RE = re.compile(r"^卷([一二三四五六七八九十百]+)$")
TITLE_RE = re.compile(r"^《([^》]{1,40})》")   # 诗题
# 诗人目录行：多个 2-4 字人名用全角空格隔开
POETS_DIR_RE = re.compile(r"^([\u4e00-\u9fff]{2,4}(?:[\u3000\s]+[\u4e00-\u9fff]{2,4}){2,})$")
# 单独诗人名：2-4 字，无标点
POET_RE = re.compile(r"^[\u4e00-\u9fff]{2,4}$")


def main():
    text = SRC.read_text(encoding="utf-8")
    lines = [norm(x) for x in text.split("\n") if x.strip()]

    # 跳过提要/目录/序
    start = 0
    for i, x in enumerate(lines):
        if JUAN_RE.match(x) and i > 5:
            # 目录结束后第一个卷锚
            start = i
            break
    print(f"正文起点: L{start} {lines[start]!r}")

    items = []
    cur_juan = ""
    cur_poet = ""
    cur_title = ""
    buf = []

    def flush():
        nonlocal cur_title, buf
        if cur_title and buf:
            body = " ".join(buf).strip()
            if len(body) >= 10:
                items.append({
                    "juan": cur_juan, "poet": cur_poet,
                    "title": cur_title, "body": t2s(body),
                })
        cur_title = ""
        buf = []

    for x in lines[start:]:
        m = JUAN_RE.match(x)
        if m:
            flush()
            cur_juan = "卷" + m.group(1)
            continue
        # 诗人目录行（多人名）→ 跳过
        if POETS_DIR_RE.match(x):
            flush()
            continue
        # 诗题行
        m = TITLE_RE.match(x)
        if m:
            flush()
            cur_title = m.group(1)
            rest = x[m.end():].strip()
            if rest:
                buf.append(rest)
            continue
        # 单独诗人名
        if POET_RE.match(x):
            flush()
            cur_poet = x
            continue
        if cur_title:
            buf.append(x)
    flush()

    print(f"解析出「诗题+评点」条目: {len(items)}")
    from collections import Counter
    print(f"涉及诗人: {len({i['poet'] for i in items})}")
    print(f"涉及卷数: {len({i['juan'] for i in items})}")

    # 抽样
    print("\n=== 抽样（前 8）===")
    for it in items[:8]:
        print(f"\n[{it['juan']}] {it['poet']} 《{it['title']}》")
        print(f"  {it['body'][:100]}")

    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps({
        "comment": "批26 唐诗纪事（D-069）：宋·计有功撰，81 卷，殆知阁有标点本，PD-old。"
                   "按「诗人+诗题」解析出诗题与本事评点，用于关联现库名篇。",
        "items": items,
    }, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"\n输出: {OUT}")


if __name__ == "__main__":
    raise SystemExit(main())
