# -*- coding: utf-8 -*-
"""批21 国语：有标点整理本解析，整本 21 卷入库。

底本：C:\Work\scratch\daizhige_p11\guoyu.txt（89,825 字 / 799 非空行）
     春秋·左丘明《国语》，四库整理本，**有标点**。

## 体例（2026-12-02 侦察）
    国语                          ← 题头
    卷一 周语上                    ← 目录（21 行，重复一次）
    ……
    卷一 周语上                    ← 正文卷锚（第二次出现起为正文）
    穆王将征犬戎，祭公谋父谏曰：“不可。…” ← 正文段（每段一行，有标点）

- 卷锚：`卷N 篇名`（共 21 卷，目录 21 + 正文 21 = 42 次出现）
- 正文按段分行，段以句号/引号结尾
- 夹注 0 处（底本干净）

## 输出
category="guoyu", dynasty="春秋", section="国语·卷N 篇名"
**篇粒度**：按卷拆（21 篇）。
"""
import json
import re
import unicodedata
from collections import Counter
from pathlib import Path

SRC = Path(r"C:\Work\scratch\daizhige_p11\guoyu.txt")
OUT = Path(r"C:\Work\repos\Jigu\tools\datapack\corpus\guoyu_full.json")

JUAN_RE = re.compile(r"^卷([一二三四五六七八九十]+)\s+(.+?)\s*$")


def norm_text(s):
    s = unicodedata.normalize("NFKC", s or "")
    s = s.replace("\u3000", "").replace("\ufeff", "").strip()
    # 剥网页导航残留（本底本抓自网页：「上一页 回目录 下一页」，可能出现在行首且紧跟正文）
    s = re.sub(r"(上一页|下一页|回目录)\s*", "", s)
    return s.strip()


def main():
    lines = open(SRC, encoding="utf-8").read().split("\n")

    # 第一步：找出所有卷锚行号，判断目录区与正文区
    anchors = []
    for i, raw in enumerate(lines):
        s = norm_text(raw)
        if not s:
            continue
        m = JUAN_RE.match(s)
        if m:
            anchors.append((i, m.group(1), m.group(2)))

    # 目录区 = 第一段连续锚（21 个）；正文起点 = 第 22 个锚之后
    # 依据：目录 21 卷 + 正文 21 卷，共 42 个锚
    if len(anchors) >= 42:
        body_start = anchors[len(anchors) // 2][0]
        anchors_body = anchors[len(anchors) // 2:]
    else:
        # 兜底：取后半段
        body_start = anchors[len(anchors) // 2][0] if anchors else 0
        anchors_body = anchors[len(anchors) // 2:]

    pieces = []
    juan_no = ""
    juan_name = ""
    paras = []

    def flush():
        nonlocal paras
        if not juan_name:
            paras = []
            return
        body = [p for p in paras if p and re.search(r"[\u4e00-\u9fff]", p)]
        total = sum(len(p) for p in body)
        if total >= 20:
            # 底本缺陷：正文区缺「卷五 鲁语下」卷锚，其内容并入卷四。
            # 实测卷四 85 段/9,063 字（平均 30 段/4千），确证合并 → 如实标注。
            label = juan_name
            if juan_no == "四" and juan_name == "鲁语上":
                label = "鲁语上·下"
            pieces.append({
                "category": "guoyu",
                "title": f"国语·{label}",
                "author": "左丘明",
                "dynasty": "春秋",
                "section": f"国语·卷{juan_no}",
                "paragraphs": body,
            })
        paras = []

    anchor_idx = {a[0]: (a[1], a[2]) for a in anchors_body}
    for i in range(body_start, len(lines)):
        s = norm_text(lines[i])
        if not s:
            continue
        if i in anchor_idx:
            flush()
            juan_no, juan_name = anchor_idx[i]
            continue
        if juan_name:
            paras.append(s)
    flush()

    doc = {"comment": (
        "批21 国语整本（D-057）：春秋·左丘明《国语》21 卷，殆知阁四库整理本（有标点、无夹注）。"
        "跳过目录 21 行，按正文卷锚切分，每卷一篇、段全收。与现库查重。"
    ), "pieces": pieces}
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(doc, ensure_ascii=False, indent=1), encoding="utf-8")

    total_chars = sum(sum(len(x) for x in p["paragraphs"]) for p in pieces)
    print("源行数:", len(lines))
    print("卷锚总数:", len(anchors), "| 正文锚:", len(anchors_body))
    print("篇数:", len(pieces))
    print("正文字数:", total_chars)
    print("输出:", OUT)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
