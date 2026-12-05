# -*- coding: utf-8 -*-
"""D-071 二期清洗：处理隐蔽污染。

新增问题：
1. 网页源码混入（元曲《双调·蟾宫曲》尾部有 HTTP 响应头 + 网站导航）
2. OCR 页码残留未清干净（墨子）
3. 重复标点（1,395 条）— 但需谨慎：有的是原文（如「！。」表强调）
4. 连续空格 3+（139 条）— 多为原文排版，谨慎处理

策略：
- 网页源码：从「中国诗歌库」这类导航文字起截断
- OCR 页眉：删「非儒上第三十八----」这类
- 重复标点：只处理「明显错误」的（如 。。”、！。」），不动正常叠用
- 连续空格：折叠为 1 个（中文排版不需要 3+ 空格）
"""
import json
import re
from pathlib import Path

CORPUS = Path(r"C:\Work\repos\Jigu\tools\datapack\corpus")

# 1) 网页导航/源码污染：从这些标记起，后面全部截掉
WEB_JUNK = re.compile(
    r"(中国诗歌库|中华诗库|中国诗典|中国诗坛|中国诗人首页"
    r"|\{Connection=|Content-Type=\[text/html|Last-Modified=\[)"
)

# 2) OCR 页眉页脚
OCR_HEADER = re.compile(r"非儒上第三十八-{4,}[^。！？]*")

# 3) 重复标点（只清「句末标点 + 后接标点」的异常）
DOUBLE_PUNCT = re.compile(r"([。！？；])([。！？；，、])")

# 4) 连续空格 3+
MULTI_SPACE = re.compile(r"[ \u3000]{3,}")


def clean_text(s: str) -> tuple[str, list[str]]:
    fixes = []
    # 网页源码：截断
    m = WEB_JUNK.search(s)
    if m:
        s = s[:m.start()].rstrip()
        fixes.append("web_junk")
    # OCR 页眉
    if OCR_HEADER.search(s):
        s = OCR_HEADER.sub("", s)
        fixes.append("ocr_header")
    # 重复标点
    if DOUBLE_PUNCT.search(s):
        s = DOUBLE_PUNCT.sub(r"\1", s)
        fixes.append("double_punct")
    # 连续空格折叠
    if MULTI_SPACE.search(s):
        s = MULTI_SPACE.sub(" ", s)
        fixes.append("multi_space")
    return s, fixes


def main():
    total = 0
    for f in sorted(CORPUS.glob("*.json")):
        try:
            d = json.load(open(f, encoding="utf-8"))
        except Exception:
            continue
        pieces = d.get("pieces") if isinstance(d, dict) else d
        if not isinstance(pieces, list):
            continue
        changed = 0
        for x in pieces:
            if not isinstance(x, dict):
                continue
            new_paras = []
            piece_changed = False
            for p in x.get("paragraphs", []):
                if not isinstance(p, str):
                    continue
                np_, fixes = clean_text(p)
                if fixes:
                    piece_changed = True
                if np_.strip():
                    new_paras.append(np_)
            if piece_changed:
                x["paragraphs"] = new_paras
                changed += 1
        if changed:
            f.write_text(json.dumps(d, ensure_ascii=False, indent=1), encoding="utf-8")
            print(f"  {f.name}: {changed} 条")
            total += changed
    print(f"\n合计清洗 {total} 条")


if __name__ == "__main__":
    raise SystemExit(main())
