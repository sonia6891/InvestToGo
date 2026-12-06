#!/usr/bin/env python3
"""Build the 圖鑑 facts snapshot (PocketCore/Sources/PocketCore/Resources/dex-facts.json) from official open data.

    python Scripts/build_dex_facts.py fetch CACHE_DIR YYYY-MM-DD   # download the raw responses (resumable)
    python Scripts/build_dex_facts.py build CACHE_DIR YYYY-MM-DD   # compute and write dex-facts.json

The card's 規模, 殖利率 and 波動 bars rank every ETF on the same footing, so all three come from one snapshot instead
of whatever this phone happens to have downloaded. Sources, all public and free:
  * 規模 (億元) and 受益人數, listed ETFs: TWSE ETF e添富 投資篩選器 (POST /zh/ETFortune/ajaxProductsResult).
  * 規模, OTC ETFs: TPEx 上櫃ETF成交資料及發行規模月報表 (POST /www/zh-tw/ETFReport/monthly), the latest month.
  * Cash distributions: TWSE 除權除息計算結果表 (TWT49U) and TPEx 除權息計算結果表 (exDailyQ) for the year.
  * Daily closes: TWSE 每日收盤行情 ETF (MI_INDEX type 0099P) and TPEx 上櫃股票每日收盤行情 (afterTrading/otc), one
    request per weekday for the year.
Computed per fund:
  * yield    = cash distributions with an ex-date in the last 365 days / the latest close * 100, for funds listed a year
               or more (a younger fund's year is not a year yet);
  * volatility = the annualised standard deviation of daily returns (sqrt 252) over the year, a distribution added
               back on its ex-date; a day moving more than 35% (a split) is left out; needs 120 returns.
"""
from __future__ import annotations

import json
import math
import re
import sys
import threading
import time
import urllib.parse
import urllib.request
from datetime import date, timedelta
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "PocketCore" / "Sources" / "PocketCore" / "Resources" / "dex-facts.json"
CATALOG = ROOT / "PocketCore" / "Sources" / "PocketCore" / "Resources" / "catalog.json"
UA = "Mozilla/5.0 (ETFToGo data snapshot)"
PAUSE = 2.5  # seconds between requests to one exchange
SPLIT = 0.35
MIN_RETURNS = 120

# ---------------------------------------------------------------- parsing (pure, unit-tested)

def number(text) -> float | None:
    """'1,234.5' -> 1234.5; '', '--', 'N/A' and HTML-only cells -> None."""
    if text is None:
        return None
    raw = re.sub(r"<[^>]*>", "", str(text)).replace(",", "").strip()
    try:
        value = float(raw)
    except ValueError:
        return None
    return value if math.isfinite(value) else None


def roc_day(text: str) -> date | None:
    """'115年01月22日', '114/12/03' or '115/12/02' (ROC years) -> date."""
    digits = re.findall(r"\d+", text or "")
    if len(digits) != 3:
        return None
    y, m, d = (int(x) for x in digits)
    return date(y + 1911 if y < 1000 else y, m, d)


def twse_distributions(payload: dict) -> list[tuple[str, date, float]]:
    rows = []
    for r in payload.get("data") or []:
        code, kind = r[1].strip(), r[6].strip()
        amount, day = number(r[5]), roc_day(r[0])
        if code.startswith("00") and "息" in kind and amount and day:
            rows.append((code, day, amount))
    return rows


def tpex_distributions(payload: dict) -> list[tuple[str, date, float]]:
    rows = []
    for table in payload.get("tables") or []:
        for r in table.get("data") or []:
            code, amount, day = r[1].strip(), number(r[6]), roc_day(r[0])
            if code.startswith("00") and amount and day:
                rows.append((code, day, amount))
    return rows


def twse_closes(payload: dict) -> dict[str, float]:
    out = {}
    for table in payload.get("tables") or []:
        fields = table.get("fields") or []
        if "收盤價" not in fields:
            continue
        i = fields.index("收盤價")
        for r in table.get("data") or []:
            close = number(r[i])
            if r[0].strip().startswith("00") and close and close > 0:
                out[r[0].strip()] = close
    return out


def tpex_closes(payload: dict) -> dict[str, float]:
    out = {}
    for table in payload.get("tables") or []:
        for r in table.get("data") or []:
            close = number(r[2])
            if r[0].strip().startswith("00") and close and close > 0:
                out[r[0].strip()] = close
    return out


def twse_sizes(payload: dict) -> dict[str, dict]:
    out = {}
    for r in payload.get("data") or []:
        aum = number(r.get("totalAv"))
        if aum is not None:
            out[r["stockNo"].strip()] = {"aum": aum, "holders": number(r.get("holders"))}
    return out


def tpex_sizes(payload: dict) -> dict[str, dict]:
    out = {}
    for table in payload.get("tables") or []:
        fields = table.get("fields") or []
        i = next((k for k, f in enumerate(fields) if "基金規模" in f), None)
        if i is None:
            continue
        for r in table.get("data") or []:
            value = number(r[i])
            if value is not None:
                out[r[0].strip()] = {"aum": round(value / 1e8, 2), "holders": None}
    return out


def volatility(closes: list[tuple[date, float]], cash: dict[date, float]) -> float | None:
    """Annualised % from (day, close) in date order, distributions added back on their ex-date."""
    returns = []
    for (_, before), (day, after) in zip(closes, closes[1:]):
        r = (after + cash.get(day, 0.0)) / before - 1
        if abs(r) <= SPLIT:
            returns.append(math.log1p(r))
    if len(returns) < MIN_RETURNS:
        return None
    mean = sum(returns) / len(returns)
    var = sum((x - mean) ** 2 for x in returns) / (len(returns) - 1)
    return round(math.sqrt(var) * math.sqrt(252) * 100, 2)


def facts(end: date, listed: dict[str, date], sizes: dict[str, dict], distributions: list[tuple[str, date, float]],
          daily: dict[date, dict[str, float]]) -> dict[str, dict]:
    start = end - timedelta(days=365)
    cash: dict[str, dict[date, float]] = {}
    for code, day, amount in distributions:
        if start < day <= end:
            cash.setdefault(code, {})
            cash[code][day] = cash[code].get(day, 0.0) + amount
    series: dict[str, list[tuple[date, float]]] = {}
    for day in sorted(daily):
        if start < day <= end:
            for code, close in daily[day].items():
                series.setdefault(code, []).append((day, close))
    out = {}
    for code in sorted(set(listed) | set(sizes) | set(series)):
        row: dict = {}
        if code in sizes:
            row["aum"] = sizes[code]["aum"]
            if sizes[code].get("holders"):
                row["holders"] = int(sizes[code]["holders"])
        closes = series.get(code, [])
        old = code in listed and listed[code] <= start
        if old and closes:
            row["yield"] = round(sum(cash.get(code, {}).values()) / closes[-1][1] * 100, 2)
        vol = volatility(closes, cash.get(code, {}))
        if vol is not None:
            row["volatility"] = vol
        if row:
            out[code] = row
    return out

# ---------------------------------------------------------------- fetching

def request(url: str, form: dict | None = None) -> bytes:
    data = urllib.parse.urlencode(form).encode() if form is not None else None
    req = urllib.request.Request(url, data=data, headers={"User-Agent": UA})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                return r.read()
        except Exception as error:  # noqa: BLE001 - retried, then raised
            if attempt == 3:
                raise
            print(f"retry {url}: {error}", flush=True)
            time.sleep(10 * (attempt + 1))
    raise RuntimeError("unreachable")


def save(cache: Path, name: str, fetch) -> None:
    path = cache / name
    if path.exists():
        return
    body = fetch()
    json.loads(body)  # only valid JSON is kept
    path.write_bytes(body)
    print("saved", name, flush=True)
    time.sleep(PAUSE)


def weekdays(end: date):
    day = end - timedelta(days=366)
    while day <= end:
        if day.weekday() < 5:
            yield day
        day += timedelta(days=1)


def fetch(cache: Path, end: date) -> None:
    cache.mkdir(parents=True, exist_ok=True)
    (cache / "twse").mkdir(exist_ok=True)
    (cache / "tpex").mkdir(exist_ok=True)
    first = end - timedelta(days=400)

    def twse():
        save(cache, "twse-sizes.json", lambda: request("https://www.twse.com.tw/zh/ETFortune/ajaxProductsResult",
             {"rangeTotalAv": "", "stkNo": "", "sort": "", "orderBy": "", "id": ""}))
        save(cache, "twse-distributions.json", lambda: request(
            f"https://www.twse.com.tw/rwd/zh/exRight/TWT49U?startDate={first:%Y%m%d}&endDate={end:%Y%m%d}&response=json"))
        for day in weekdays(end):
            save(cache, f"twse/{day:%Y%m%d}.json", lambda day=day: request(
                f"https://www.twse.com.tw/rwd/zh/afterTrading/MI_INDEX?date={day:%Y%m%d}&type=0099P&response=json"))

    def tpex():
        month = end.replace(day=1)
        for _ in range(3):  # the latest month whose report is out
            name = f"tpex-sizes-{month:%Y%m}.json"
            save(cache, name, lambda month=month: request("https://www.tpex.org.tw/www/zh-tw/ETFReport/monthly",
                 {"date": f"{month:%Y/%m/%d}", "response": "json"}))
            if tpex_sizes(json.loads((cache / name).read_bytes())):
                break
            month = (month - timedelta(days=1)).replace(day=1)
        save(cache, "tpex-distributions.json", lambda: request("https://www.tpex.org.tw/www/zh-tw/bulletin/exDailyQ",
             {"startDate": f"{first:%Y/%m/%d}", "endDate": f"{end:%Y/%m/%d}", "response": "json"}))
        for day in weekdays(end):
            save(cache, f"tpex/{day:%Y%m%d}.json", lambda day=day: request("https://www.tpex.org.tw/www/zh-tw/afterTrading/otc",
                 {"date": f"{day:%Y/%m/%d}", "type": "EW", "response": "json"}))

    threads = [threading.Thread(target=twse), threading.Thread(target=tpex)]
    for t in threads:
        t.start()
    for t in threads:
        t.join()

# ---------------------------------------------------------------- building

def build(cache: Path, end: date) -> dict:
    load = lambda name: json.loads((cache / name).read_bytes().removeprefix(b"\xef\xbb\xbf"))
    sizes = twse_sizes(load("twse-sizes.json"))
    tpex_month = sorted(p.name for p in cache.glob("tpex-sizes-*.json") if tpex_sizes(load(p.name)))
    if not tpex_month:
        raise SystemExit("no TPEx size report with data")
    sizes.update(tpex_sizes(load(tpex_month[-1])))
    distributions = twse_distributions(load("twse-distributions.json")) + tpex_distributions(load("tpex-distributions.json"))
    daily: dict[date, dict[str, float]] = {}
    for folder, parse in (("twse", twse_closes), ("tpex", tpex_closes)):
        for path in sorted((cache / folder).glob("*.json")):
            day = date(int(path.stem[:4]), int(path.stem[4:6]), int(path.stem[6:]))
            daily.setdefault(day, {}).update(parse(json.loads(path.read_bytes())))
    catalog = json.loads(CATALOG.read_text(encoding="utf-8"))["funds"]
    listed = {f["id"]: date.fromisoformat(f["listingDate"]) for f in catalog if f.get("listingDate")}
    for row in load("twse-sizes.json").get("data") or []:  # newer listings than the bundled catalogue
        day = re.findall(r"\d+", row.get("listingDate") or "")
        if len(day) == 3:
            listed.setdefault(row["stockNo"].strip(), date(*(int(x) for x in day)))
    result = facts(end, listed, sizes, distributions, daily)
    trading_days = sum(1 for d in daily if daily[d])
    if trading_days < 200:
        raise SystemExit(f"only {trading_days} trading days in the cache")
    snapshot = {
        "asOf": end.isoformat(),
        "sizeMonth": tpex_month[-1][11:17],
        "tradingDays": trading_days,
        "sources": {
            "twseSize": "https://www.twse.com.tw/zh/ETFortune/products",
            "tpexSize": "https://www.tpex.org.tw/zh-tw/product/etf/info/month-stat.html",
            "twseDistributions": "https://www.twse.com.tw/zh/announcement/ex-right/twt49u.html",
            "tpexDistributions": "https://www.tpex.org.tw/zh-tw/announce/market/exright.html",
            "twseCloses": "https://www.twse.com.tw/zh/trading/historical/mi-index.html",
            "tpexCloses": "https://www.tpex.org.tw/zh-tw/mainboard/trading/info/pricing.html",
        },
        "funds": result,
    }
    OUT.write_text(json.dumps(snapshot, ensure_ascii=False, separators=(",", ":"), sort_keys=True) + "\n", encoding="utf-8")
    print(f"{len(result)} funds, {trading_days} trading days ->", OUT.relative_to(ROOT))
    return snapshot


if __name__ == "__main__":
    if len(sys.argv) != 4 or sys.argv[1] not in ("fetch", "build"):
        raise SystemExit(__doc__)
    cache, end = Path(sys.argv[2]), date.fromisoformat(sys.argv[3])
    (fetch if sys.argv[1] == "fetch" else build)(cache, end)
