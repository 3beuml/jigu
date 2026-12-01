# -*- coding: utf-8 -*-
"""批20 列朝诗集 质量抽检：断句、作者剥号、题名、残留夹注、样本。"""
import json
import random
import re
from collections import Counter

OUT = r"C:\Work\repos\Jigu\tools\datapack\corpus\liechao_shi.json"
d = json.load(open(OUT, encoding="utf-8"))
ps = d["pieces"]

print("总条数:", len(ps))
print("作者数:", len({p["author"] for p in ps}))
print("正文字数:", sum(sum(len(x) for x in p["paragraphs"]) for p in ps))

# 1) 句读完整性：每段应以标点结尾
bad_end = [p for p in ps for x in p["paragraphs"] if x and x[-1] not in "。！？；"]
print(f"\n段末无标点: {len(bad_end)}")

# 2) 作者名检查
authors = Counter(p["author"] for p in ps)
print("\n作者 Top10:", authors.most_common(10))
susp = [a for a in authors if re.search(r"[，。！？；：《》]", a) or len(a) > 12]
print(f"可疑作者（含标点/过长）: {len(susp)}")
for x in susp[:8]:
    print("   ", repr(x))

# 3) 题名检查
long_t = [(p["author"], p["title"]) for p in ps if len(p["title"]) > 30]
print(f"\n超长题名(>30字): {len(long_t)}")
for x in long_t[:5]:
    print("   ", x[0], "|", x[1][:50])

# 4) 残留夹注
note = [p for p in ps for x in p["paragraphs"] if "【" in x or "〖" in x]
print(f"残留【】/〖〗夹注: {len(note)}")

# 5) 段落数分布
print("\n段落数分布:", Counter(len(p["paragraphs"]) for p in ps).most_common(6))

# 6) 随机样本
print("\n=== 随机 12 条 ===")
random.seed(42)
for p in random.sample(ps, 12):
    print(f"\n[{p['section'][:22]}] {p['author']} 《{p['title']}》")
    print("   " + " ".join(p["paragraphs"][:4]))
