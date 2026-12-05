# -*- coding: utf-8 -*-
"""D-071 数据卫生：清洗 corpus 里的数字/符号污染。

## 问题（用户报告「数字有遮挡」，实际排查是数据污染）
全库 423,990 条中有 35 条含脏数据：
1. 注释编号 `[1]` `[2]` —— 26 条（人间词话删稿为主）
2. 圈码 `①②` —— 3 条
3. 分页符 `-------07-------` —— 3 条（墨子）
4. HTTP 错误页 `HTTP/1.0502` —— 1 条（荀子性恶篇）
5. 井号标记 `#1` —— 2 条（老子，道藏底本特有）

## 清洗策略（保守：只洗脏点，不整条剔除）
- `[N]` / `[N]` 复杂编号 → 删
- `【注释】: ...` 段 → 删（那是底本注释，非正文）
- `------NN------` 分页符段 → 删
- `HTTP/1.0` `502` → 删该串
- `#N` → 删
- `①②③` → 删
- `?NNN?` 页码标记 → 删
- 清洗后若段落变空或过短 → 删该段

## 输出
原地更新 corpus 文件（幂等：再跑一次无变化）
"""
import json
import re
from pathlib import Path

CORPUS = Path(r"C:\Work\repos\Jigu\tools\datapack\corpus")

# 清洗规则（按顺序应用）
RULES = [
    # 1) 整段删除：分页符段 / 底本注释段 / 页码残段
    ("drop_paragraph", re.compile(
        r"^-{4,}\s*\d*\s*-{4,}"          # 纯分页符
        r"|^【注释】"                      # 底本注释段
        r"|^\?{1,2}\d+\?{0,2}$"           # 纯页码 ?102?
        r"|^非儒上第三十八-{4,}"           # 墨子卷尾残行
    )),
    # 2) 行内删除：注释编号 / 圈码 / 井号 / HTTP 串 / 页码标记
    ("inline", re.compile(
        r"\[\d+\]"                        # [1]
        r"|[①②③④⑤⑥⑦⑧⑨⑩]"                # 圈码
        r"|#\d+"                          # #1
        r"|HTTP/\d\.\d?"                  # HTTP/1.0
        r"|\b50[234]\b"                   # 502
        r"|\?{1,2}\d+\?{0,2}"             # ?125?
        r"|-{4,}\s*\d*\s*-{4,}"           # 行内分页符
    )),
]


def clean_text(s: str) -> str:
    for kind, rx in RULES:
        if kind == "inline":
            s = rx.sub("", s)
    return s


def clean_piece(piece: dict) -> tuple[dict, bool]:
    """清洗一个 piece 的段落。返回 (新piece, 是否改动)。"""
    changed = False
    new_paras = []
    drop_rx = RULES[0][1]
    for p in piece.get("paragraphs", []):
        if not isinstance(p, str):
            continue
        if drop_rx.search(p.strip()):
            changed = True
            continue
        cleaned = clean_text(p)
        if cleaned != p:
            changed = True
        # 清洗后过短（< 8 字）且原本更长 → 视为残段丢弃
        if cleaned.strip() and len(cleaned.strip()) >= 8:
            new_paras.append(cleaned)
        elif p.strip() and len(p.strip()) >= 8:
            changed = True   # 清洗后变空，丢弃
    if changed:
        piece = dict(piece)
        piece["paragraphs"] = new_paras
    return piece, changed


def main():
    total_changed = 0
    for f in sorted(CORPUS.glob("*.json")):
        try:
            d = json.load(open(f, encoding="utf-8"))
        except Exception:
            continue
        pieces = d.get("pieces") if isinstance(d, dict) else d
        if not isinstance(pieces, list):
            continue
        n_changed = 0
        new_pieces = []
        for x in pieces:
            if not isinstance(x, dict):
                new_pieces.append(x)
                continue
            nx, ch = clean_piece(x)
            if ch:
                n_changed += 1
                # 清洗后正文全空 → 整条剔除
                if not nx.get("paragraphs"):
                    continue
            new_pieces.append(nx)
        if n_changed:
            if isinstance(d, dict):
                d["pieces"] = new_pieces
            else:
                d = new_pieces
            f.write_text(json.dumps(d, ensure_ascii=False, indent=1), encoding="utf-8")
            print(f"  {f.name}: 清洗 {n_changed} 条")
            total_changed += n_changed
    print(f"\n合计清洗 {total_changed} 条")


if __name__ == "__main__":
    raise SystemExit(main())
