"""存股獸文案檢查：禁用詞、價格、商店欄位字數。

用法：python docs/promo/check_copy.py <檔案...>
有問題就列出來並以 1 結束。

商店欄位用註解標出：
    <!-- field:副標題 max:30 -->
    文字
    <!-- /field -->
加上 `bytes` 就改用 UTF-8 位元組計算（App Store 關鍵字）：<!-- field:關鍵字 max:100 bytes -->
"""

import re
import sys
from pathlib import Path

# 舊名字與不能說的話（設計文件 3、Global Constraints）。
BANNED = ["皮膚", "口袋會員", "ETF 袋著走", "ETF袋著走", "投資袋著走", "保證獲利", "穩賺", "免費試用"]

# 只允許這四個價格出現在 NT$ 後面。
PRICES = {"150", "1,290", "390", "2,990"}

FIELD = re.compile(r"<!--\s*field:(?P<name>[^ ]+)\s+max:(?P<max>\d+)(?P<bytes>\s+bytes)?\s*-->\n(?P<body>.*?)\n<!--\s*/field\s*-->", re.S)


def check(path: Path) -> list[str]:
    text = path.read_text(encoding="utf-8")
    problems = []
    for number, line in enumerate(text.splitlines(), 1):
        for word in BANNED:
            # 「不是免費試用」這類否定說法放行：同一行有「沒有」「不是」「不開」就不算。
            if word in line and not (word == "免費試用" and re.search(r"沒有|不是|不開|不提供|無", line)):
                problems.append(f"{path}:{number}：出現「{word}」")
        for price in re.findall(r"NT\$\s?([\d,]+)", line):
            if price not in PRICES:
                problems.append(f"{path}:{number}：價格 NT${price} 不是現在的方案價格")
    for match in FIELD.finditer(text):
        body = match["body"].strip()
        size = len(body.encode("utf-8")) if match["bytes"] else len(body)
        limit = int(match["max"])
        unit = "bytes" if match["bytes"] else "字"
        if size > limit:
            problems.append(f"{path}：欄位「{match['name']}」{size} {unit}，超過上限 {limit}")
    return problems


def main(paths: list[str]) -> int:
    problems = [p for name in paths for p in check(Path(name))]
    for problem in problems:
        print(problem)
    if not problems:
        print(f"通過：{len(paths)} 個檔案")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
