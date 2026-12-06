"""Unit tests for build_dex_facts.py's parsing and arithmetic (no network)."""
import math
import unittest
from datetime import date, timedelta

import build_dex_facts as b


class Parsing(unittest.TestCase):
    def test_number(self):
        self.assertEqual(b.number("1,234.5"), 1234.5)
        self.assertEqual(b.number(" 0.063000 "), 0.063)
        for blank in ("", "--", "N/A", None, "<p style= color:green>-</p>"):
            self.assertIsNone(b.number(blank))

    def test_roc_day(self):
        self.assertEqual(b.roc_day("115年01月22日"), date(2026, 1, 22))
        self.assertEqual(b.roc_day("114/12/03"), date(2025, 12, 3))
        self.assertIsNone(b.roc_day("soon"))

    def test_twse_distributions_keep_etf_cash_only(self):
        payload = {"data": [
            ["115年01月22日", "0050", "元大台灣50", "71.85", "70.85", "1.000000", "息"],
            ["115年07月01日", "2330", "台積電", "1", "1", "5.0", "息"],
            ["115年07月02日", "00939", "x", "1", "1", "0.5", "權"],
        ]}
        self.assertEqual(b.twse_distributions(payload), [("0050", date(2026, 1, 22), 1.0)])

    def test_tpex_rows(self):
        dist = {"tables": [{"data": [["114/12/03", "00950B", "凱基A級公司債 ", "14.47", "14.41", "0", "0.063000"]]}]}
        self.assertEqual(b.tpex_distributions(dist), [("00950B", date(2025, 12, 3), 0.063)])
        closes = {"tables": [{"data": [["00679B", "元大美債20年", "26.04"], ["6488", "環球晶", "500"], ["00687B", "x", "---"]]}]}
        self.assertEqual(b.tpex_closes(closes), {"00679B": 26.04})
        sizes = {"tables": [{"fields": ["證券代號", "名稱", "基金規模(元)"], "data": [["006201", "元大富櫃50", "946,822,515"]]}]}
        self.assertEqual(b.tpex_sizes(sizes), {"006201": {"aum": 9.47, "holders": None}})

    def test_twse_closes_by_field_name(self):
        payload = {"tables": [{}, {"fields": ["證券代號", "證券名稱", "收盤價"], "data": [["0050", "元大台灣50", "99.2"], ["00632R", "x", "--"]]}]}
        self.assertEqual(b.twse_closes(payload), {"0050": 99.2})


class Arithmetic(unittest.TestCase):
    def days(self, n, start=date(2026, 1, 1)):
        return [start + timedelta(days=i) for i in range(n)]

    def test_volatility_adds_the_distribution_back(self):
        days = self.days(200)
        flat = [(d, 10.0) for d in days]
        self.assertEqual(b.volatility(flat, {}), 0.0)
        # A 1.0 distribution on day 100: the price drops by it, the return does not.
        dropped = [(d, 10.0 if i < 100 else 9.0) for i, d in enumerate(days)]
        self.assertEqual(b.volatility(dropped, {days[100]: 1.0}), 0.0)
        self.assertGreater(b.volatility(dropped, {}), 0.0)

    def test_volatility_skips_a_split_and_needs_enough_days(self):
        days = self.days(200)
        split = [(d, 40.0 if i < 50 else 10.0) for i, d in enumerate(days)]
        self.assertEqual(b.volatility(split, {}), 0.0)
        self.assertIsNone(b.volatility(split[:100], {}))

    def test_volatility_is_annualised(self):
        days = self.days(201)
        closes, price = [], 100.0
        for i, d in enumerate(days):
            closes.append((d, price))
            price *= 1.01 if i % 2 == 0 else 1 / 1.01
        expected = math.log(1.01) * math.sqrt(200 / 199) * math.sqrt(252) * 100
        self.assertAlmostEqual(b.volatility(closes, {}), expected, places=1)

    def test_facts_yield_only_for_a_full_year(self):
        end = date(2026, 12, 3)
        daily = {end - timedelta(days=i): {"0050": 100.0, "00999A": 10.0} for i in range(0, 300)}
        listed = {"0050": date(2003, 6, 30), "00999A": date(2026, 6, 1)}
        dist = [("0050", date(2026, 1, 22), 1.0), ("0050", date(2026, 7, 21), 0.6),
                ("0050", date(2025, 7, 1), 9.0), ("00999A", date(2026, 9, 1), 0.2)]
        out = b.facts(end, listed, {"0050": {"aum": 26332.0, "holders": 4121503.0}}, dist, daily)
        self.assertEqual(out["0050"]["yield"], 1.6, "Only the last 365 days count")
        self.assertEqual(out["0050"]["aum"], 26332.0)
        self.assertEqual(out["0050"]["holders"], 4121503)
        self.assertNotIn("yield", out["00999A"], "Listed under a year: no yield")


if __name__ == "__main__":
    unittest.main()
