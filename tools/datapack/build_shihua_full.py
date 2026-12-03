# -*- coding: utf-8 -*-
"""批25 诗话四本：作为独立书目入库（category=shihua）。

## 为什么是独立书目而非评点层
诗话/词话是**围绕诗的评论著作**（整本书），不是「一首诗配一条评点」的结构。
塞进 annotations(gold=comment) 会把「书」错当「对某诗的评点」。
正确做法：与《世说新语》《幽梦影》同级，作为可读整本入库；
其引用诗句可在**第二步**抽取为 annotations 关联（实测 50% 引文可精确命中现库原诗）。

## 体例（实测）
- 人间词话：`一`/`二`/`三` 条号 + 内容
- 诗品：`◎卷上` 卷锚 + `◇古诗`/`◇汉都尉李陵` 条目锚 + 内容
- 沧浪诗话：`诗辩` 篇名 + `一`/`二` 条号 + 内容
- 随园诗话：`卷一` 卷锚 + `一`/`二` 条号 + 内容

## 输出
category="shihua", dynasty=作者朝代, title="人间词话·一"（书名·条号）
section=书名
"""
import json
import re
import unicodedata
from collections import Counter
from pathlib import Path

SRC = Path(r"C:\Work\scratch\shihua_src")
OUT = Path(r"C:\Work\repos\Jigu\tools\datapack\corpus\shihua_full.json")

VARIANT_MAP = str.maketrans({
    "鼔": "鼓", "辤": "辞", "疎": "疏", "戸": "户", "徧": "遍",
})

try:
    from opencc import OpenCC
    _cc = OpenCC("t2s")
    def _base(x): return _cc.convert(x)
except Exception:
    def _base(x): return x


def t2s(x): return _base(x).translate(VARIANT_MAP)


def norm(s):
    s = unicodedata.normalize("NFKC", s or "")
    return s.replace("\u3000", " ").replace("\ufeff", "").strip()


# 四本书的元信息与体例
BOOKS = [
    {
        "file": "人间词话.txt", "name": "人间词话", "author": "王国维", "dynasty": "清",
        "volume_re": None,
        # 条号行：纯中文数字（一/二/…），下一行起为内容
        "item_re": r"^([一二三四五六七八九十百]+)$",
    },
    {
        "file": "人间词话删稿.txt", "name": "人间词话删稿", "author": "王国维", "dynasty": "清",
        "volume_re": None,
        "item_re": r"^([一二三四五六七八九十百]+)$",
    },
    {
        "file": "诗品.txt", "name": "诗品", "author": "锺嵘", "dynasty": "南朝梁",
        "volume_re": r"^◎(卷[上下])$", "vol_prefix": "",
        "item_re": r"^◇(.+)$",
    },
    {
        "file": "沧浪诗话.txt", "name": "沧浪诗话", "author": "严羽", "dynasty": "宋",
        "volume_re": r"^(诗辩|诗体|诗法|诗评|考证|诗证)$", "vol_prefix": "",
        "item_re": r"^([一二三四五六七八九十百]+)$",
    },
    {
        "file": "随园诗话.txt", "name": "随园诗话", "author": "袁枚", "dynasty": "清",
        # ⚠️ 卷号正则必须用「非贪婪 + 后面不能再跟数字汉字」避免「卷十六」被读成「卷一六」：
        # 实测错误写法导致「卷十六」的 606 条全归到不存在的「卷一六」下。
        "volume_re": r"^卷([一二三四五六七八九十]+)$", "vol_prefix": "卷",
        "item_re": r"^([一二三四五六七八九十百]+)$",
    },
    {
        "file": "二十四诗品.txt", "name": "二十四诗品", "author": "司空图", "dynasty": "唐",
        "volume_re": None,
        "item_re": r"^【(.+?)】$",
    },
]


def cn_to_int(s: str) -> int:
    """中文数字 → 整数。
    支持：标准写法（十六、二十、一百）+ **阿拉伯式连写**（底本把 16 写成「一六」、11 写成「一一」）。"""
    D = {"一": 1, "二": 2, "三": 3, "四": 4, "五": 5, "六": 6, "七": 7, "八": 8, "九": 9,
         "十": 10, "百": 100, "零": 0}
    if "百" in s:
        left, _, right = s.partition("百")
        return (D.get(left, 1) if left else 1) * 100 + (cn_to_int(right) if right else 0)
    if "十" in s:
        left, _, right = s.partition("十")
        return (D.get(left, 1) if left else 1) * 10 + (D.get(right, 0) if right else 0)
    # 阿拉伯式连写：「一六」=16、「一一」=11（底本对 11 及以上的卷号这么写）
    if len(s) >= 2 and all(c in D and D[c] < 10 for c in s):
        return int("".join(str(D[c]) for c in s))
    return D.get(s, 0)


def normalize_volume(raw: str) -> str:
    """卷号归一：11→「十一」、16→「十六」（底本写成「一一」「一六」）。"""
    n = cn_to_int(raw)
    return str(int_to_cn(n)) if n > 0 else raw


def int_to_cn(n: int) -> str:
    """整数 → 标准中文数字（1..99）；卷名只需数字本身（外层再拼「卷」）。"""
    CN = "一二三四五六七八九"
    if n < 10:
        return CN[n - 1]
    if n == 10:
        return "十"
    if n < 20:
        return "十" + CN[n - 11]
    tens, ones = divmod(n, 10)
    return CN[tens - 1] + "十" + (CN[ones - 1] if ones else "")


def parse_book(meta):
    """解析一本书为若干条（每条=一个评论单元）。"""
    path = SRC / meta["file"]
    if not path.exists():
        print(f"  ⚠️ 缺文件: {meta['file']}")
        return []
    lines = [norm(x) for x in path.read_text(encoding="utf-8").split("\n")]
    lines = [x for x in lines if x]

    item_re = re.compile(meta["item_re"]) if meta["item_re"] else None
    vol_re = re.compile(meta["volume_re"]) if meta["volume_re"] else None

    pieces = []
    cur_vol = ""
    cur_item = ""
    buf = []

    def flush():
        nonlocal cur_item, buf
        body = " ".join(x for x in buf if x).strip()
        body = t2s(body)
        if len(body) >= 20:
            # ⚠️ 标题必须全局唯一：原设计「书名·条号」在每卷内条号都从「一」重来
            # （实测随园诗话 16 卷 × 每卷几十条 → 大量重复标题，会被建库去重误杀）。
            # 所以标题带上卷名：诗话·卷N·条号 / 沧浪诗话·诗评·条号。
            if cur_vol and cur_item:
                title = f"{meta['name']}·{cur_vol}·{cur_item}"
            elif cur_item:
                title = f"{meta['name']}·{cur_item}"
            else:
                title = f"{meta['name']}·{cur_vol}" if cur_vol else meta["name"]
            pieces.append({
                "category": "shihua",
                "title": title,
                "author": meta["author"],
                "dynasty": meta["dynasty"],
                "section": f"{meta['name']}·{cur_vol}" if cur_vol else meta["name"],
                "paragraphs": [body],
            })
        cur_item = ""
        buf = []

    for i, s in enumerate(lines):
        # 跳过书名/作者行
        if i < 2 and (meta["name"] in s or meta["author"] in s or len(s) < 8):
            continue
        if vol_re and vol_re.match(s):
            flush()
            raw_vol = vol_re.match(s).group(1)
            cur_vol = (meta.get("vol_prefix", "") + normalize_volume(raw_vol)) if meta.get("vol_prefix") else raw_vol
            continue
        if item_re:
            m = item_re.match(s)
            if m:
                flush()
                cur_item = m.group(1)
                continue
        buf.append(s)
    flush()
    return pieces


def main():
    all_pieces = []
    for meta in BOOKS:
        ps = parse_book(meta)
        print(f"  {meta['name']}: {len(ps)} 条")
        all_pieces.extend(ps)

    # ⚠️ 兜底：标题全局去重（底本卷内条号偶有重复，如随园诗话卷二有两个「二九」）。
    # 重名者追加 (2)/(3) 后缀，保证建库去重不会误杀不同内容。
    seen = Counter()
    for p in all_pieces:
        t = p["title"]
        seen[t] += 1
        if seen[t] > 1:
            p["title"] = f"{t}（{seen[t]}）"
    dup_fixed = sum(1 for n in seen.values() if n > 1)
    if dup_fixed:
        print(f"  ⚠️ 标题重名 {dup_fixed} 组，已追加序号后缀")

    doc = {
        "comment": (
            "批25 诗话六本（D-067）：殆知阁诗藏有标点本（cn.jic.io 镜像下载），PD-old。"
            "《人间词话》《人间词话删稿》《诗品》《沧浪诗话》《随园诗话》《二十四诗品》。"
            "**作为独立书目入库**（不是评点层）——诗话是围绕诗的评论著作，整本可读；"
            "其中引用诗句可在后续抽为 annotations 关联（实测 50% 引文可精确命中现库原诗）。"
            "繁转简 + 异体归一。"
        ),
        "pieces": all_pieces,
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(doc, ensure_ascii=False, indent=1), encoding="utf-8")

    total = sum(sum(len(x) for x in p["paragraphs"]) for p in all_pieces)
    print(f"\n合计: {len(all_pieces)} 条 / {total:,} 字")
    print("输出:", OUT)


if __name__ == "__main__":
    raise SystemExit(main())
