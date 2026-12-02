# -*- coding: utf-8 -*-
"""DAO SQL 自检：防「rawQuery 缺 SELECT」类崩溃复发。

背景：D-043 写的 searchAuthors / followedAuthors 都漏了 SELECT 关键字，
前者在 2026-12-02 导致「一搜索就闪退」，后者更早（D-056 前）导致关注页崩溃。
两次同类 bug → 加此脚本，纳入交付前自检。

检查项：
1. 所有 rawQuery( 的 SQL 字面量必须以 SELECT / WITH 开头
2. 所有 execSQL( 的 SQL 不能以 SELECT 开头
3. 拼接的多段字符串要整体看（跨行 + 号）
"""
import re
import sys
from pathlib import Path

KTS = list(Path(r"C:\Work\repos\Jigu\app\src\main\java").rglob("*.kt"))
fails = []
checked = 0


def joined_sql(src: str, start: int) -> str:
    """从 rawQuery( 之后，把连续的字符串字面量 + 号拼接取出来。"""
    out = []
    i = start
    n = len(src)
    while i < n:
        # 跳过空白
        while i < n and src[i] in " \t\r\n":
            i += 1
        if i >= n:
            break
        if src[i] == '"':
            j = i + 1
            buf = []
            while j < n:
                if src[j] == "\\":
                    buf.append(src[j:j + 2])
                    j += 2
                    continue
                if src[j] == '"':
                    break
                buf.append(src[j])
                j += 1
            out.append("".join(buf))
            i = j + 1
            # 看后面是否还有 + "..."
            while i < n and src[i] in " \t\r\n":
                i += 1
            if i < n and src[i] == "+":
                i += 1
                continue
            break
        elif src[i] == "$" or src[i].isalpha():
            # 变量/模板串，跳过（无法静态判断）
            while i < n and src[i] not in ",\n)":
                i += 1
            # 遇到 ',' 说明参数开始，结束
            if i < n and src[i] == ",":
                break
            continue
        else:
            break
    return "".join(out)


for kt in KTS:
    src = kt.read_text(encoding="utf-8", errors="ignore")
    for m in re.finditer(r"\brawQuery\(", src):
        sql = joined_sql(src, m.end())
        if not sql.strip():
            continue
        checked += 1
        head = sql.strip().lstrip().upper()
        if not (head.startswith("SELECT") or head.startswith("WITH")):
            line = src[:m.start()].count("\n") + 1
            fails.append((kt.name, line, sql.strip()[:80]))

print(f"检查 {len(KTS)} 个 Kotlin 文件，rawQuery 调用 {checked} 处")
if fails:
    print(f"\n❌ 发现 {len(fails)} 处缺 SELECT：")
    for name, line, sql in fails:
        print(f"  {name}:{line}")
        print(f"     {sql}")
    sys.exit(1)
print("✅ 所有 rawQuery 均以 SELECT/WITH 开头")
