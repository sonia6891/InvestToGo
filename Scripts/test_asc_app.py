"""Unit tests for `asc_app.py subscription`, `yearly`, `pocket`, `intro`, `listing` and `resubmit2`: no network. `call` and `send_part` are replaced
by a small in-memory App Store Connect (FakeASC) that answers the paths the script uses the way the API does, pages
included."""
import base64
import contextlib
import hashlib
import io
import json
import os
import pathlib
import struct
import sys
import tempfile
import types
import unittest
import urllib.error
import urllib.parse
import zlib
from unittest import mock

_temp = tempfile.mkdtemp()
os.environ["RUNNER_TEMP"] = _temp
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
try:
    import asc_signing  # noqa: F401  (needs `cryptography`; asc_app only takes ApiError and call from it)
    _stub = False
except ImportError:
    # Without the ASC packages: a stand-in with the two names asc_app imports, removed again right after, so a later
    # `import asc_signing` (test_asc_signing.py) still gets the real module or its real ImportError.
    _module = types.ModuleType("asc_signing")
    _module.ApiError = type("ApiError", (Exception,), {})
    _module.call = lambda *args, **kwargs: (_ for _ in ()).throw(AssertionError("network call in a unit test"))
    sys.modules["asc_signing"] = _module
    _stub = True
import asc_app  # noqa: E402
if _stub:
    del sys.modules["asc_signing"]

BASE = "https://api.appstoreconnect.apple.com/"
SUBMISSIONS = ("reviewSubmissions", "reviewSubmissionItems", "subscriptionSubmissions", "subscriptionGroupSubmissions")


def png(width=1206, height=2622, colour=2):
    """A plain PNG built with zlib alone (colour type 2 is RGB, 6 is RGBA)."""
    channels = {2: 3, 6: 4}[colour]
    row = b"\x00" + b"\x20" * (width * channels)

    def chunk(kind, body):
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body) & 0xFFFFFFFF)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, colour, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(row * height)) + chunk(b"IEND", b""))


def point_id(subscription, territory, price):
    return base64.b64encode(json.dumps({"s": subscription, "t": territory, "p": price}).encode()).decode().rstrip("=")


def decode(point):
    return json.loads(base64.b64decode(point + "=" * (-len(point) % 4)))


class FakeASC:
    """怪獸會員 in group G1 of app A1, available in `territories`, with a zh-Hant localization (and any others in
    `pocket_locales`).
    Levels are plain numbers (`shifting=True`: setting one moves the others down, the other way Apple might do it).
    `plan_api=False` is an App Store Connect without plan availabilities (怪獸會員 then has the deprecated kind)."""

    def __init__(self, *, pocket=True, territories=("TWN", "USA", "JPN", "HKG", "SGP"), taiwan_prices=("120.0", "150.0", "360", "390.0", "420", "1290.0", "2990.0"),
                 pocket_locales=("zh-Hant",), page_size=2, shifting=False, refuse_full_width=False, refuse_prices=False,
                 refuse_price_in=None, no_equalization=(), adjusted=None, no_adjusted=False, plan_api=True,
                 pocket_new=True, refuse_plan=None, plan_appears=False, v2_localizations=None, refuse_upload=False,
                 pocket_name="怪獸會員", group_name="怪獸會員", pocket_prices=None, price_needs_date=False,
                 pocket_shot=None, refuse_rename=None):
        self.calls, self.uploads, self.page_size = [], {}, page_size
        self.shifting, self.refuse_full_width, self.refuse_prices = shifting, refuse_full_width, refuse_prices
        self.refuse_price_in, self.no_equalization = dict(refuse_price_in or {}), tuple(no_equalization)
        self.adjusted, self.no_adjusted = dict(adjusted or {}), no_adjusted
        self.plan_api, self.refuse_plan, self.plan_appears = plan_api, refuse_plan, plan_appears
        self.v2_localizations, self.refuse_upload = v2_localizations, refuse_upload
        self.territories, self.taiwan_prices = list(territories), list(taiwan_prices)
        self.price_needs_date, self.refuse_rename = price_needs_date, refuse_rename
        self.groups = {"G1": "怪獸會員"}
        self.group_locs = {"GL1": {"locale": "zh-Hant", "name": group_name}}
        self.subs, self.plans, self.old, self.prices, self.versions, self.locs, self.shots = {}, {}, {}, {}, {}, {}, {}
        self.next_id = 0
        # intro: {offer id: {sub, territory, point, offerMode, duration, numberOfPeriods, endDate}}; territories whose
        # POST is refused with {territory: HTTP code}.
        self.intros, self.refuse_intro_in = {}, {}
        if pocket:
            self.subs["P1"] = {"group": "G1", "attributes": {"productId": asc_app.POCKET_PRODUCT, "name": "怪獸會員 月費",
                               "state": "READY_TO_SUBMIT", "groupLevel": 1, "subscriptionPeriod": "ONE_MONTH",
                               "familySharable": False, "reviewNote": "怪獸會員的備註"}}
            if plan_api:
                self.plans["PA1"] = {"sub": "P1", "planType": "UPFRONT", "new": pocket_new, "territories": list(territories)}
            else:
                self.old["OA1"] = {"sub": "P1", "new": pocket_new, "territories": list(territories)}
            self.versions["PV1"] = {"sub": "P1", "state": "APPROVED"}
            names = {"zh-Hant": pocket_name, "zh-Hans": "怪兽会员", "en-US": "Monster Member"}
            for locale in pocket_locales:
                self.locs[self.new("PL")] = {"version": "PV1", "locale": locale, "name": names.get(locale, "Pocket"), "description": "x"}
            # {territory: customer price} 怪獸會員（月繳） already has: Taiwan's from its price list, the others "old".
            for territory, price in (pocket_prices or {}).items():
                self.prices[self.new("PR")] = {"sub": "P1", "territory": territory, "point": point_id("P1", territory, price)}
            if pocket_shot:
                self.shots["SS0"] = {"id": "SS0", "sub": "P1", "fileName": pocket_shot, "fileSize": 10, "state": "COMPLETE", "polls": 0}

    def new(self, prefix):
        self.next_id += 1
        return f"{prefix}{self.next_id}"

    def error(self, method, route, code):
        return asc_app.ApiError(f"App Store Connect {method} {route}: HTTP {code}. ")

    def page(self, items, route, query):
        start = int(query.get("cursor", "0"))
        answer = {"data": items[start:start + self.page_size]}
        if start + self.page_size < len(items):
            rest = urllib.parse.urlencode({**query, "cursor": start + self.page_size}, safe="[],")
            answer["links"] = {"next": f"{BASE}{route}?{rest}"}
        return answer

    def sub_json(self, sid):
        return {"type": "subscriptions", "id": sid, "attributes": dict(self.subs[sid]["attributes"])}

    def loc_json(self, lid):
        loc = self.locs[lid]
        return {"type": "subscriptionLocalizations", "id": lid,
                "attributes": {"locale": loc["locale"], "name": loc["name"], "description": loc["description"]}}

    def owner(self, loc):
        """The subscription a localization belongs to, through its version or (v1) directly."""
        return loc.get("sub") or self.versions[loc["version"]]["sub"]

    def available(self, sid):
        """The territories a subscription is available in, whichever kind of availability it has."""
        return [t for v in [*self.plans.values(), *self.old.values()] if v["sub"] == sid for t in v["territories"]]

    def equalized(self, sid, adjusted):
        # JPN's row comes without the relationship; FRA is outside 怪獸會員's territories.
        return [{"type": "subscriptionPricePoints",
                 "id": point_id(sid, t, self.adjusted.get(t, "eq") if adjusted else "eq"),
                 **({} if t == "JPN" else {"relationships": {"territory": {"data": {"type": "territories", "id": t}}}})}
                for t in self.territories + ["FRA"] if t != "TWN" and t not in self.no_equalization]

    def set_level(self, sid, level):
        if self.shifting:
            for other, value in self.subs.items():
                level_now = value["attributes"].get("groupLevel")
                if other != sid and value["group"] == self.subs[sid]["group"] and level_now is not None and level_now >= level:
                    value["attributes"]["groupLevel"] = level_now + 1
        self.subs[sid]["attributes"]["groupLevel"] = level

    def __call__(self, method, path, body=None):
        whole = path if path.startswith("https://") else BASE + "v1/" + path
        assert whole.startswith(BASE), whole
        route, _, raw = whole[len(BASE):].partition("?")
        query = dict(urllib.parse.parse_qsl(raw))
        self.calls.append((method, route, query, body))
        parts = route.split("/")
        data = (body or {}).get("data")
        attrs = (data.get("attributes") or {}) if isinstance(data, dict) else {}
        rel = (data.get("relationships") or {}) if isinstance(data, dict) else {}
        target = lambda name: rel[name]["data"]["id"]  # noqa: E731
        match (method, parts):
            case ("GET", ["v1", "apps"]):
                assert query["filter[bundleId]"] == "com.sonia.etftogo"
                return {"data": [{"type": "apps", "id": "A1", "attributes": {"bundleId": "com.sonia.etftogo", "name": "存股獸"}}]}
            case ("GET", ["v1", "apps", "A1", "subscriptionGroups"]):
                return self.page([{"type": "subscriptionGroups", "id": g, "attributes": {"referenceName": n}}
                                  for g, n in self.groups.items()], route, query)
            case ("GET", ["v1", "subscriptionGroups", gid, "subscriptions"]):
                return self.page([self.sub_json(s) for s, v in self.subs.items() if v["group"] == gid], route, query)
            case ("GET", ["v1", "subscriptionGroups", gid, "subscriptionGroupLocalizations"]):
                return {"data": [{"type": "subscriptionGroupLocalizations", "id": g, "attributes": dict(v)}
                                 for g, v in self.group_locs.items()]}
            case ("PATCH", ["v1", "subscriptionGroupLocalizations", gid]):
                self.group_locs[gid].update(attrs)
                return {"data": {"type": "subscriptionGroupLocalizations", "id": gid, "attributes": dict(self.group_locs[gid])}}
            case ("DELETE", ["v1", "subscriptionAppStoreReviewScreenshots", shot_id]):
                del self.shots[shot_id]
                return {}
            case ("POST", ["v1", "subscriptions"]):
                if any(s["attributes"]["productId"] == attrs["productId"] for s in self.subs.values()):
                    raise self.error(method, route, 409)
                sid = self.new("S")
                levels = [s["attributes"]["groupLevel"] for s in self.subs.values() if s["group"] == target("group")]
                self.subs[sid] = {"group": target("group"), "attributes": {**attrs, "state": "MISSING_METADATA",
                                                                           "groupLevel": max(levels, default=0) + 1}}
                return {"data": self.sub_json(sid)}
            case ("GET", ["v1", "subscriptions", sid]):
                return {"data": self.sub_json(sid)}
            case ("PATCH", ["v1", "subscriptions", sid]):
                for key, value in attrs.items():
                    if key == "groupLevel":
                        self.set_level(sid, value)
                    else:
                        self.subs[sid]["attributes"][key] = value
                return {"data": self.sub_json(sid)}
            case ("GET", ["v1", "subscriptions", sid, "planAvailabilities"]):
                if not self.plan_api:
                    raise self.error(method, route, 404)
                return {"data": [{"type": "subscriptionPlanAvailabilities", "id": p,
                                  "attributes": {"planType": v["planType"], "availableInNewTerritories": v["new"]}}
                                 for p, v in self.plans.items() if v["sub"] == sid]}
            case ("GET", ["v1", "subscriptions", sid, "subscriptionAvailability"]):
                found = next(({"type": "subscriptionAvailabilities", "id": a, "attributes": {"availableInNewTerritories": v["new"]}}
                              for a, v in self.old.items() if v["sub"] == sid), None)
                return {"data": found}
            case ("GET", ["v1", "subscriptionPlanAvailabilities", pid, "availableTerritories"]):
                return self.page([{"type": "territories", "id": t} for t in self.plans[pid]["territories"]], route, query)
            case ("GET", ["v1", "subscriptionAvailabilities", aid, "availableTerritories"]):
                return self.page([{"type": "territories", "id": t} for t in self.old[aid]["territories"]], route, query)
            case ("POST", ["v1", "subscriptionPlanAvailabilities"]):
                if not self.plan_api:
                    raise self.error(method, route, 404)
                if self.refuse_plan:
                    raise self.error(method, route, self.refuse_plan)
                sid = target("subscription")
                assert isinstance(attrs["availableInNewTerritories"], bool)
                territories = [t["id"] for t in rel["availableTerritories"]["data"]]
                if self.plan_appears:  # made meanwhile (another run, or by hand), with one territory
                    self.plans[self.new("PA")] = {"sub": sid, "planType": "UPFRONT", "new": False, "territories": territories[:1]}
                if any(v["sub"] == sid for v in self.plans.values()):
                    raise self.error(method, route, 409)
                self.plans[self.new("PA")] = {"sub": sid, "planType": attrs["planType"], "new": attrs["availableInNewTerritories"],
                                              "territories": territories}
                return {"data": {"type": "subscriptionPlanAvailabilities", "id": "x"}}
            case ("PATCH", ["v1", "subscriptionPlanAvailabilities", pid, "relationships", "availableTerritories"]):
                self.plans[pid]["territories"] = [t["id"] for t in data]
                return {}
            case ("POST", ["v1", "subscriptionAvailabilities"]):
                sid = target("subscription")
                assert isinstance(attrs.get("availableInNewTerritories"), bool), "required on the deprecated request"
                assert not any(v["sub"] == sid for v in self.old.values())
                self.old[self.new("OA")] = {"sub": sid, "new": attrs["availableInNewTerritories"],
                                            "territories": [t["id"] for t in rel["availableTerritories"]["data"]]}
                return {"data": {"type": "subscriptionAvailabilities", "id": "x"}}
            case ("GET", ["v1", "subscriptions", sid, "prices"]):
                rows = [{"type": "subscriptionPrices", "id": p, "attributes": {"startDate": v.get("start")},
                         "relationships": {"territory": {"data": {"type": "territories", "id": v["territory"]}},
                                           "subscriptionPricePoint": {"data": {"type": "subscriptionPricePoints", "id": v["point"]}}}}
                        for p, v in self.prices.items() if v["sub"] == sid
                        and v["territory"] == query.get("filter[territory]", v["territory"])]
                answer = self.page(rows, route, query)
                if "subscriptionPricePoint" in query.get("include", ""):
                    # The price point of each row with its customer price (the fake keeps it in the id).
                    answer["included"] = [{"type": "subscriptionPricePoints", "id": point, "attributes": {"customerPrice": decode(point)["p"]}}
                                          for point in {r["relationships"]["subscriptionPricePoint"]["data"]["id"] for r in answer["data"]}]
                return answer
            case ("GET", ["v1", "subscriptions", sid, "pricePoints"]):
                assert query["filter[territory]"] == "TWN", "the territory filter on every price point request"
                return {"data": [{"type": "subscriptionPricePoints", "id": point_id(sid, "TWN", price),
                                  "attributes": {"customerPrice": price}} for price in self.taiwan_prices]}
            case ("GET", ["v1", "subscriptionPricePoints", pid, "equalizations"]):
                return self.page(self.equalized(decode(pid)["s"], adjusted=False), route, query)
            case ("GET", ["v1", "subscriptionPricePoints", pid, "adjustedEqualizations"]):
                if self.no_adjusted:
                    raise self.error(method, route, 404)
                assert (query["filter[planType]"], query["filter[upfrontPricePointId]"]) == ("UPFRONT", pid)
                return self.page(self.equalized(decode(pid)["s"], adjusted=True), route, query)
            case ("POST", ["v1", "subscriptionPrices"]):
                sid, point = target("subscription"), target("subscriptionPricePoint")
                territory = decode(point)["t"]
                assert target("territory") == territory and attrs["planType"] == "UPFRONT"
                assert territory in self.available(sid), "UNSUPPORTED_TERRITORY"
                if territory in self.refuse_price_in:
                    raise self.error(method, route, self.refuse_price_in[territory])
                replacing = "preserveCurrentPrice" in attrs  # a new price beside one already there (pocket)
                if self.price_needs_date and replacing and attrs["startDate"] is None:
                    raise self.error(method, route, 409)
                if self.refuse_prices or (not replacing and any(v["sub"] == sid and v["territory"] == territory for v in self.prices.values())):
                    raise self.error(method, route, 409)
                self.prices[self.new("PR")] = {"sub": sid, "territory": territory, "point": point, "start": attrs.get("startDate")}
                return {"data": {"type": "subscriptionPrices", "id": "x"}}
            case ("GET", ["v1", "subscriptions", sid, "versions"]):
                return self.page([{"type": "subscriptionVersions", "id": v, "attributes": {"state": d["state"]}}
                                  for v, d in self.versions.items() if d["sub"] == sid], route, query)
            case ("POST", ["v1", "subscriptionVersions"]):
                vid = self.new("V")
                self.versions[vid] = {"sub": target("subscription"), "state": "PREPARE_FOR_SUBMISSION"}
                return {"data": {"type": "subscriptionVersions", "id": vid, "attributes": {"state": "PREPARE_FOR_SUBMISSION"}}}
            case ("GET", ["v1", "subscriptionVersions", vid, "localizations"]):
                return self.page([self.loc_json(l) for l, v in self.locs.items() if v.get("version") == vid], route, query)
            case ("GET", ["v1", "subscriptions", sid, "subscriptionLocalizations"]):
                return self.page([self.loc_json(l) for l in self.locs if self.owner(self.locs[l]) == sid], route, query)
            case ("POST", [api, "subscriptionLocalizations"]):
                # v2 on a version; v1 (deprecated) on the subscription itself. Apple's checks are the same for both.
                if api == "v2" and self.v2_localizations:
                    raise self.error(method, route, self.v2_localizations)
                owner = {"version": target("version")} if api == "v2" else {"sub": target("subscription")}
                if self.refuse_full_width and "＋" in attrs["name"]:
                    raise self.error(method, route, 409)
                assert len(attrs["description"]) <= 45 and 2 <= len(attrs["name"]) <= 30
                sid = owner.get("sub") or self.versions[owner["version"]]["sub"]
                if any(self.owner(v) == sid and v["locale"] == attrs["locale"] for v in self.locs.values()):
                    raise self.error(method, route, 409)
                self.locs[self.new("L")] = {**owner, **attrs}
                return {"data": {"type": "subscriptionLocalizations", "id": "x"}}
            case ("PATCH", [_, "subscriptionLocalizations", lid]):
                if self.refuse_rename:
                    raise self.error(method, route, self.refuse_rename)
                self.locs[lid].update(attrs)
                return {"data": self.loc_json(lid)}
            case ("GET", ["v1", "subscriptions", sid, "appStoreReviewScreenshot"]):
                shot = next((s for s in self.shots.values() if s["sub"] == sid), None)
                return {"data": shot and self.shot_json(shot)}
            case ("POST", ["v1", "subscriptionAppStoreReviewScreenshots"]):
                shot_id, size = self.new("SS"), attrs["fileSize"]
                half = size // 2
                self.shots[shot_id] = {"id": shot_id, "sub": target("subscription"), "fileName": attrs["fileName"],
                                       "fileSize": size, "state": "AWAITING_UPLOAD", "polls": 0}
                operations = [{"method": "PUT", "url": f"https://store.example/{shot_id}/{i}", "offset": offset, "length": length,
                               "requestHeaders": [{"name": "Content-Type", "value": "image/png"}]}
                              for i, (offset, length) in enumerate(((0, half), (half, size - half)))]
                return {"data": {**self.shot_json(self.shots[shot_id]), "attributes": {"uploadOperations": operations}}}
            case ("PATCH", ["v1", "subscriptionAppStoreReviewScreenshots", shot_id]):
                shot = self.shots[shot_id]
                received = b"".join(self.uploads.get(f"https://store.example/{shot_id}/{i}", b"") for i in (0, 1))
                assert attrs["uploaded"] is True and len(received) == shot["fileSize"]
                assert attrs["sourceFileChecksum"] == hashlib.md5(received).hexdigest()
                shot["state"] = "UPLOAD_COMPLETE"
                return {"data": self.shot_json(shot)}
            case ("GET", ["v1", "subscriptionAppStoreReviewScreenshots", shot_id]):
                shot = self.shots[shot_id]
                shot["polls"] += 1
                if shot["state"] == "UPLOAD_COMPLETE" and shot["polls"] > 1:
                    shot["state"] = "COMPLETE"
                return {"data": self.shot_json(shot)}
            case ("GET", ["v1", "apps", "A1", "appStoreVersions"]):
                return self.page([{"type": "appStoreVersions", "id": "AV1", "attributes": {
                    "versionString": "1.0", "platform": "IOS", "appVersionState": "WAITING_FOR_REVIEW",
                    "appStoreState": "WAITING_FOR_REVIEW"}}], route, query)
            case ("GET", ["v1", "reviewSubmissions"]):
                assert query["filter[app]"] == "A1"
                return self.page([{"type": "reviewSubmissions", "id": "RS1", "attributes": {
                    "state": "WAITING_FOR_REVIEW", "platform": "IOS", "submittedDate": "2026-12-10T00:00:00Z"}},
                    {"type": "reviewSubmissions", "id": "RS0", "attributes": {"state": "COMPLETE", "platform": "IOS"}}], route, query)
            case ("GET", ["v1", "subscriptions", sid, "introductoryOffers"]):
                return self.page([self.intro_json(o) for o, v in self.intros.items() if v["sub"] == sid], route, query)
            case ("POST", ["v1", "subscriptionIntroductoryOffers"]):
                # SubscriptionIntroductoryOfferCreateRequest: three required attributes, no dates (starts now, no end).
                assert data["type"] == "subscriptionIntroductoryOffers"
                assert attrs == {"offerMode": "PAY_AS_YOU_GO", "duration": "ONE_MONTH", "numberOfPeriods": 1,
                                 "endDate": "2027-01-01"}, attrs
                assert {k: v["data"]["type"] for k, v in rel.items()} == {
                    "subscription": "subscriptions", "territory": "territories", "subscriptionPricePoint": "subscriptionPricePoints"}
                sid, territory, point = target("subscription"), target("territory"), target("subscriptionPricePoint")
                assert decode(point)["t"] == territory and decode(point)["s"] == sid, "a point of this plan in this territory"
                assert any(v["sub"] == sid and v["territory"] == territory for v in self.prices.values()), "only where it has a price"
                if territory in self.refuse_intro_in:
                    raise self.error(method, route, self.refuse_intro_in[territory])
                if any(v["sub"] == sid and v["territory"] == territory for v in self.intros.values()):
                    raise self.error(method, route, 409)
                oid = self.new("IO")
                self.intros[oid] = {"sub": sid, "territory": territory, "point": point, **attrs}
                return {"data": self.intro_json(oid)}
            case ("PATCH", ["v1", "subscriptionIntroductoryOffers", oid]):
                # SubscriptionIntroductoryOfferUpdateRequest: endDate is the only attribute.
                assert data["type"] == "subscriptionIntroductoryOffers" and data["id"] == oid and set(attrs) == {"endDate"}, data
                self.intros[oid]["endDate"] = attrs["endDate"]
                return {"data": self.intro_json(oid)}
            case ("DELETE", ["v1", "subscriptionIntroductoryOffers", oid]):
                assert body is None, body
                del self.intros[oid]
                return {}
        raise AssertionError(f"unexpected call: {method} {route}")

    def intro_json(self, oid):
        v = self.intros[oid]
        return {"type": "subscriptionIntroductoryOffers", "id": oid,
                "attributes": {k: v.get(k) for k in ("offerMode", "duration", "numberOfPeriods", "startDate", "endDate")},
                "relationships": {"territory": {"data": {"type": "territories", "id": v["territory"]}},
                                  "subscriptionPricePoint": {"data": {"type": "subscriptionPricePoints", "id": v["point"]}}}}

    def shot_json(self, shot):
        return {"type": "subscriptionAppStoreReviewScreenshots", "id": shot["id"],
                "attributes": {"fileName": shot["fileName"], "fileSize": shot["fileSize"],
                               "assetDeliveryState": {"state": shot["state"]}}}

    def send_part(self, operation, data):
        self.calls.append(("UPLOAD", operation["url"], {}, None))
        assert {h["name"]: h["value"] for h in operation["requestHeaders"]} == {"Content-Type": "image/png"}
        if self.refuse_upload:
            raise asc_app.ApiError("上傳審查截圖失敗：HTTP Error 500")
        self.uploads[operation["url"]] = data[operation["offset"]:operation["offset"] + operation["length"]]

    def writes(self, since=0):
        return [(m, r) for m, r, _, _ in self.calls[since:] if m != "GET"]

    def ai(self):
        return next((sid for sid, s in self.subs.items() if s["attributes"]["productId"] == asc_app.AI_PRODUCT), None)

    def ai_prices(self):
        return {v["territory"]: v["point"] for v in self.prices.values() if v["sub"] == self.ai()}

    def ai_locales(self):
        return {v["locale"]: (v["name"], v["description"]) for v in self.locs.values() if self.owner(v) == self.ai()}

    def ai_plan(self):
        return next(v for v in self.plans.values() if v["sub"] == self.ai())

    def sid(self, product):
        return next((sid for sid, s in self.subs.items() if s["attributes"]["productId"] == product), None)

    def prices_of(self, product):
        return {v["territory"]: v["point"] for v in self.prices.values() if v["sub"] == self.sid(product)}

    def locales_of(self, product):
        return {v["locale"]: (v["name"], v["description"]) for v in self.locs.values() if self.owner(v) == self.sid(product)}

    def level(self, product):
        return self.subs[self.sid(product)]["attributes"]["groupLevel"]


class SubscriptionTests(unittest.TestCase):
    def setUp(self):
        folder = pathlib.Path(tempfile.mkdtemp())
        self.picture = folder / "store-member-ai.png"
        self.picture.write_bytes(png())
        os.environ["ETF_BUNDLE_ID"] = "com.sonia.etftogo"
        self.addCleanup(os.environ.pop, "ETF_BUNDLE_ID", None)
        sleep = mock.patch.object(asc_app.time, "sleep", lambda seconds: None)
        sleep.start()
        self.addCleanup(sleep.stop)

    def run_subscription(self, fake, picture=True):
        """(what it printed, the ApiError it ended with or None). `picture`: True for the test's picture, None for
        none (as the CI job runs it), else a path."""
        output, ended = io.StringIO(), None
        path = str(self.picture) if picture is True else (str(picture) if picture else None)
        with mock.patch.object(asc_app, "call", fake), mock.patch.object(asc_app, "send_part", fake.send_part), \
                contextlib.redirect_stdout(output):
            try:
                asc_app.subscription(path)
            except asc_app.ApiError as error:
                ended = error
        return output.getvalue(), ended

    def run_with(self, fake, picture=True):
        out, ended = self.run_subscription(fake, picture)
        self.assertIsNone(ended, out)
        return out

    def fails_with(self, fake, picture=True):
        """The message of a run that stopped on an error (not one that finished with work left)."""
        out, ended = self.run_subscription(fake, picture)
        self.assertIsNotNone(ended, out)
        self.assertNotIsInstance(ended, asc_app.Unfinished, out)
        return str(ended)

    def unfinished(self, fake, picture=True):
        """What a run printed that did all it could and ended with work left for the owner (exit 1 in CI)."""
        out, ended = self.run_subscription(fake, picture)
        self.assertIsInstance(ended, asc_app.Unfinished, out)
        return out

    def assert_never_submits_or_deletes(self, fake):
        for method, route, _, _ in fake.calls:
            self.assertNotEqual(method, "DELETE", route)
            self.assertFalse(any(s in route for s in SUBMISSIONS), route)

    def test_a_fresh_group_gets_everything(self):
        fake = FakeASC(pocket_locales=("zh-Hant", "zh-Hans", "en-US"))
        out = self.run_with(fake)
        ai = fake.ai()
        attrs = fake.subs[ai]["attributes"]
        self.assertEqual(fake.subs[ai]["group"], "G1")
        self.assertEqual((attrs["name"], attrs["subscriptionPeriod"], attrs["familySharable"], attrs["reviewNote"]),
                         ("會員＋AI 月費", "ONE_MONTH", False, asc_app.AI_REVIEW_NOTE))
        self.assertLess(attrs["groupLevel"], fake.subs["P1"]["attributes"]["groupLevel"])
        # Availability copied from 怪獸會員 (all pages of its territories), then the prices.
        plan = fake.ai_plan()
        self.assertEqual((plan["planType"], plan["new"], plan["territories"]), ("UPFRONT", True, fake.territories))
        prices = fake.ai_prices()
        self.assertEqual(prices["TWN"], point_id(ai, "TWN", "390.0"))
        # Every territory is priced, JPN read from the point's id; nothing outside 怪獸會員's territories (FRA) is.
        self.assertEqual(set(prices), set(fake.territories))
        self.assertEqual(prices["USA"], point_id(ai, "USA", "eq"))
        locs = fake.ai_locales()
        self.assertEqual(locs["zh-Hant"], asc_app.AI_TEXTS["zh-Hant"])
        # The app is in Traditional Chinese only: a language 怪獸會員 has beside it is left alone, and the run still
        # finishes.
        self.assertEqual(set(locs), {"zh-Hant"})
        for other in ("zh-Hans", "en-US"):
            self.assertIn(f"本地化 {other}：App 只有繁體中文，這個語言不加。", out)
        self.assertIn("（v2，加在版本裡）", out)
        shot = next(s for s in fake.shots.values() if s["sub"] == ai)
        self.assertEqual((shot["fileName"], shot["state"]), ("store-member-ai.png", "COMPLETE"))
        self.assert_never_submits_or_deletes(fake)
        self.assertIn("沒有送審", out)
        self.assertIn("會員＋AI 現在的狀態", out)
        self.assertIn("都做好了", out)

    def test_without_a_picture_nothing_is_uploaded_and_the_run_ends_unfinished(self):
        # The CI job passes no picture: the App Store screens' store-member.png shows only 怪獸會員.
        fake = FakeASC()
        out = self.unfinished(fake, picture=None)
        self.assertEqual(fake.shots, {})
        self.assertFalse(any("ReviewScreenshots" in r for _, r in fake.writes()))
        self.assertIn("::warning::還沒完成：審查截圖", out)
        self.assertIn("store-member.png", out)
        # Everything else is done.
        self.assertEqual(set(fake.ai_prices()), set(fake.territories))
        self.assertIn("zh-Hant", fake.ai_locales())
        # Once the owner has uploaded one in App Store Connect, a run without a picture is green and writes nothing.
        fake.shots["SS99"] = {"id": "SS99", "sub": fake.ai(), "fileName": "mine.png", "fileSize": 1, "state": "COMPLETE", "polls": 0}
        before = len(fake.calls)
        self.run_with(fake, picture=None)
        self.assertEqual(fake.writes(before), [])

    def test_a_second_run_changes_nothing(self):
        fake = FakeASC(pocket_locales=("zh-Hant", "zh-Hans"))
        self.run_with(fake)
        before = len(fake.calls)
        snapshot = json.dumps([fake.subs, fake.plans, fake.prices, fake.versions, fake.locs], sort_keys=True)
        out = self.run_with(fake)
        self.assertEqual(fake.writes(before), [])
        self.assertEqual(json.dumps([fake.subs, fake.plans, fake.prices, fake.versions, fake.locs], sort_keys=True), snapshot)
        self.assertIn("已經有了", out)
        self.assert_never_submits_or_deletes(fake)

    def test_a_rerun_after_a_failed_upload_still_fails(self):
        fake = FakeASC(refuse_upload=True)
        self.assertIn("上傳審查截圖失敗", self.fails_with(fake))
        fake.refuse_upload = False
        before = len(fake.calls)
        out = self.unfinished(fake)
        # The half-made screenshot is left (never deleted) and named, with what the owner can do about it.
        self.assertIn("AWAITING_UPLOAD", out)
        self.assertIn("換一張", out)
        self.assertNotIn("刪掉", out)
        self.assertFalse(any("ReviewScreenshots" in r or "store.example" in r for _, r in fake.writes(before)))
        self.assert_never_submits_or_deletes(fake)

    def test_without_the_pocket_product_it_stops_before_creating_anything(self):
        fake = FakeASC(pocket=False)
        message = self.fails_with(fake)
        self.assertIn(asc_app.POCKET_PRODUCT, message)
        self.assertIn("群組", message)
        self.assertEqual(fake.writes(), [])

    def test_the_ai_product_in_another_group_stops_it(self):
        fake = FakeASC()
        fake.groups["G2"] = "別的群組"
        fake.subs["S9"] = {"group": "G2", "attributes": {"productId": asc_app.AI_PRODUCT, "groupLevel": 1}}
        self.assertIn("別的群組", self.fails_with(fake))
        self.assertEqual(fake.writes(), [])

    def test_without_a_390_point_it_fails_and_names_the_nearest(self):
        fake = FakeASC(taiwan_prices=("360", "380.0", "400", "1990"))
        message = self.fails_with(fake)
        self.assertIn("NT$390", message)
        self.assertIn("NT$380", message)
        self.assertIn("NT$400", message)
        self.assertFalse(any(r == "v1/subscriptionPrices" for _, r in fake.writes()))

    def test_a_refused_price_is_not_taken_for_one_already_there(self):
        # 409 is let pass only when the territory really has a price; any other 409 is left for the owner.
        fake = FakeASC(refuse_prices=True)
        out = self.unfinished(fake)
        self.assertEqual(fake.ai_prices(), {})
        self.assertEqual(sum(1 for m, r in fake.writes() if r == "v1/subscriptionPrices"), len(fake.territories))
        self.assertIn("手動訂價：TWN、USA、JPN、HKG、SGP", out)
        self.assertNotIn("已經有一個排定的價格", out)

    def test_one_refused_territory_does_not_stop_the_rest(self):
        fake = FakeASC(territories=("USA", "TWN", "JPN", "HKG", "SGP"), refuse_price_in={"USA": 422})
        out = self.unfinished(fake)
        posted = [decode(b["data"]["relationships"]["subscriptionPricePoint"]["data"]["id"])["t"]
                  for m, r, _, b in fake.calls if (m, r) == ("POST", "v1/subscriptionPrices")]
        self.assertEqual(posted, ["TWN", "USA", "JPN", "HKG", "SGP"])  # Taiwan first, whatever 怪獸會員's order
        self.assertEqual(set(fake.ai_prices()), {"TWN", "JPN", "HKG", "SGP"})
        self.assertIn("::warning::價格：USA 沒有設成", out)
        self.assertIn("手動訂價：USA", out)
        # The steps after the prices still ran.
        self.assertIn("zh-Hant", fake.ai_locales())
        self.assertEqual([s["state"] for s in fake.shots.values()], ["COMPLETE"])
        # A rerun tries only the territory still without a price, and is still not green.
        before = len(fake.calls)
        self.unfinished(fake)
        self.assertEqual([r for m, r in fake.writes(before)], ["v1/subscriptionPrices"])

    def test_a_refused_key_stops_the_prices(self):
        fake = FakeASC(refuse_price_in={"TWN": 403})
        self.assertIn("HTTP 403", self.fails_with(fake))
        self.assertEqual(sum(1 for m, r in fake.writes() if r == "v1/subscriptionPrices"), 1)

    def test_adjusted_equalizations_are_preferred_and_the_plain_ones_are_the_fallback(self):
        fake = FakeASC(adjusted={"HKG": "adj"})
        out = self.run_with(fake)
        ai = fake.ai()
        self.assertEqual(fake.ai_prices()["HKG"], point_id(ai, "HKG", "adj"))
        self.assertEqual(fake.ai_prices()["USA"], point_id(ai, "USA", "eq"))
        self.assertIn("調整後的等值價：HKG", out)
        fake = FakeASC(adjusted={"HKG": "adj"}, no_adjusted=True)
        out = self.run_with(fake)
        self.assertEqual(fake.ai_prices()["HKG"], point_id(fake.ai(), "HKG", "eq"))
        self.assertIn("讀不到調整後的等值價", out)

    def test_a_territory_without_an_equalized_point_is_left_for_the_owner(self):
        fake = FakeASC(no_equalization=("SGP",))
        out = self.unfinished(fake)
        self.assertEqual(set(fake.ai_prices()), {"TWN", "USA", "JPN", "HKG"})
        self.assertIn("手動訂價：SGP", out)

    def test_a_partial_availability_is_completed_only_by_adding(self):
        fake = FakeASC()
        fake.subs["S50"] = {"group": "G1", "attributes": {"productId": asc_app.AI_PRODUCT, "groupLevel": 2,
                                                          "reviewNote": "已有", "state": "MISSING_METADATA"}}
        fake.plans["PA50"] = {"sub": "S50", "planType": "UPFRONT", "new": False, "territories": ["JPN", "FRA"]}
        out = self.run_with(fake)
        patches = [b for m, r, _, b in fake.calls if m == "PATCH" and r.endswith("/relationships/availableTerritories")]
        self.assertEqual(patches, [{"data": [{"type": "territories", "id": t} for t in ("JPN", "FRA", "TWN", "USA", "HKG", "SGP")]}])
        self.assertEqual(fake.plans["PA50"]["new"], False)  # nothing else about its availability changes
        self.assertEqual(set(fake.ai_prices()), {"JPN", "FRA", "TWN", "USA", "HKG", "SGP"})
        self.assertIn("補上怪獸會員有、它沒有的 4 個", out)
        self.assertNotIn(("POST", "v1/subscriptionPlanAvailabilities"), fake.writes())

    def test_an_availability_with_no_territories_is_filled(self):
        fake = FakeASC()
        fake.subs["S50"] = {"group": "G1", "attributes": {"productId": asc_app.AI_PRODUCT, "groupLevel": 2,
                                                          "reviewNote": "已有", "state": "MISSING_METADATA"}}
        fake.plans["PA50"] = {"sub": "S50", "planType": "UPFRONT", "new": True, "territories": []}
        self.run_with(fake)
        self.assertEqual(fake.plans["PA50"]["territories"], fake.territories)
        self.assertEqual(set(fake.ai_prices()), set(fake.territories))

    def test_an_availability_that_appears_meanwhile_is_completed_not_made_twice(self):
        fake = FakeASC(plan_appears=True)
        out = self.run_with(fake)
        self.assertEqual(sum(1 for v in fake.plans.values() if v["sub"] == fake.ai()), 1)
        self.assertEqual(fake.ai_plan()["territories"], fake.territories)
        self.assertNotIn(("POST", "v1/subscriptionAvailabilities"), fake.writes())
        self.assertIn("改成補齊它", out)

    def test_a_refused_plan_availability_is_not_retried_the_deprecated_way(self):
        for code in (409, 422):
            with self.subTest(code=code):
                fake = FakeASC(refuse_plan=code)
                self.assertIn(f"HTTP {code}", self.fails_with(fake))
                self.assertNotIn(("POST", "v1/subscriptionAvailabilities"), fake.writes())
                self.assertEqual(fake.ai_prices(), {})

    def test_without_plan_availabilities_the_deprecated_way_gets_a_boolean(self):
        fake = FakeASC(plan_api=False, pocket_new=None)
        out = self.run_with(fake)
        old = next(v for v in fake.old.values() if v["sub"] == fake.ai())
        self.assertEqual((old["new"], old["territories"]), (False, fake.territories))
        self.assertEqual(set(fake.ai_prices()), set(fake.territories))
        self.assertIn("改用舊的方式", out)

    def test_an_existing_localization_is_not_rewritten_and_an_empty_one_is_filled(self):
        fake = FakeASC(pocket_locales=("zh-Hant", "zh-Hans"))
        fake.subs["S50"] = {"group": "G1", "attributes": {"productId": asc_app.AI_PRODUCT, "name": "自訂", "groupLevel": 2,
                                                          "state": "MISSING_METADATA", "subscriptionPeriod": "ONE_MONTH",
                                                          "familySharable": False, "reviewNote": ""}}
        fake.versions["V51"] = {"sub": "S50", "state": "PREPARE_FOR_SUBMISSION"}
        fake.locs["L52"] = {"version": "V51", "locale": "zh-Hant", "name": "我自己的名字", "description": ""}
        fake.locs["L53"] = {"version": "V51", "locale": "zh-Hans", "name": "简体", "description": ""}
        self.run_with(fake)
        self.assertEqual((fake.locs["L52"]["name"], fake.locs["L52"]["description"]),
                         ("我自己的名字", asc_app.AI_TEXTS["zh-Hant"][1]))
        # Simplified Chinese is not the app's: left as it is, its empty description too.
        self.assertEqual((fake.locs["L53"]["name"], fake.locs["L53"]["description"]), ("简体", ""))
        patches = [(r, b["data"]["attributes"]) for m, r, _, b in fake.calls if m == "PATCH" and "Localizations" in r]
        self.assertEqual(patches, [("v2/subscriptionLocalizations/L52", {"description": asc_app.AI_TEXTS["zh-Hant"][1]})])
        # The existing subscription is reused (not created again), and only its empty review note is filled in.
        self.assertNotIn(("POST", "v1/subscriptions"), fake.writes())
        self.assertNotIn(("POST", "v1/subscriptionVersions"), fake.writes())
        self.assertEqual(fake.subs["S50"]["attributes"]["reviewNote"], asc_app.AI_REVIEW_NOTE)
        self.assertEqual(fake.subs["S50"]["attributes"]["name"], "自訂")

    def test_a_v2_refusal_is_not_retried_on_the_subscription(self):
        # A 409 from the version is about the data: a v1 localization beside the version would miss the review draft.
        fake = FakeASC(v2_localizations=409, pocket_locales=("zh-Hant", "zh-Hans"))
        self.assertIn("HTTP 409", self.fails_with(fake))
        self.assertNotIn(("POST", "v1/subscriptionLocalizations"), fake.writes())
        self.assertEqual(fake.ai_locales(), {})

    def test_without_v2_localizations_v1_is_used_and_said(self):
        fake = FakeASC(v2_localizations=404)
        out = self.run_with(fake)
        self.assertIn(("POST", "v1/subscriptionLocalizations"), fake.writes())
        self.assertEqual(fake.ai_locales()["zh-Hant"], asc_app.AI_TEXTS["zh-Hant"])
        self.assertIn("（v1 舊方式，加在訂閱本身）", out)

    def test_levels_put_ai_above_pocket_whichever_way_apple_numbers_them(self):
        for shifting in (False, True):
            with self.subTest(shifting=shifting):
                fake = FakeASC(shifting=shifting)
                fake.subs["P2"] = {"group": "G1", "attributes": {"productId": "tw.sonia.etftogo.member.pocket.yearly",
                                                                 "groupLevel": 1, "name": "怪獸會員 年費"}}
                out = self.run_with(fake)
                level = {sid: s["attributes"]["groupLevel"] for sid, s in fake.subs.items()}
                ai = fake.ai()
                self.assertEqual(level[ai], 1)
                self.assertLess(level[ai], level["P1"])
                # 怪獸會員's yearly plan keeps sharing 怪獸會員's level.
                self.assertEqual(level["P1"], level["P2"])
                self.assertNotIn("先後順序變了", out)
                # Nothing but groupLevel is sent for 怪獸會員.
                for method, route, _, body in fake.calls:
                    if method == "PATCH" and route in ("v1/subscriptions/P1", "v1/subscriptions/P2"):
                        self.assertEqual(set(body["data"]["attributes"]), {"groupLevel"})

    def test_levels_already_in_order_are_left_alone(self):
        fake = FakeASC()
        fake.subs["P1"]["attributes"]["groupLevel"] = 2
        fake.subs["S50"] = {"group": "G1", "attributes": {"productId": asc_app.AI_PRODUCT, "groupLevel": 1,
                                                          "reviewNote": "已有", "state": "MISSING_METADATA"}}
        out = self.run_with(fake)
        self.assertFalse(any(m == "PATCH" and r.startswith("v1/subscriptions/") for m, r in fake.writes()))
        self.assertIn("不用改", out)

    def test_the_screenshot_is_reserved_uploaded_in_parts_then_committed_with_its_md5(self):
        fake = FakeASC()
        self.run_with(fake)
        sequence = [(m, r) for m, r, _, _ in fake.calls if "ReviewScreenshot" in r or m == "UPLOAD"]
        shot_id = next(iter(fake.shots))
        self.assertEqual(sequence[:5], [("GET", f"v1/subscriptions/{fake.ai()}/appStoreReviewScreenshot"),
                                        ("POST", "v1/subscriptionAppStoreReviewScreenshots"),
                                        ("UPLOAD", f"https://store.example/{shot_id}/0"),
                                        ("UPLOAD", f"https://store.example/{shot_id}/1"),
                                        ("PATCH", f"v1/subscriptionAppStoreReviewScreenshots/{shot_id}")])
        self.assertTrue(all(step == ("GET", f"v1/subscriptionAppStoreReviewScreenshots/{shot_id}") for step in sequence[5:]))
        data = self.picture.read_bytes()
        reserve = next(b for m, r, _, b in fake.calls if (m, r) == ("POST", "v1/subscriptionAppStoreReviewScreenshots"))
        self.assertEqual(reserve["data"]["attributes"], {"fileName": "store-member-ai.png", "fileSize": len(data)})
        commit = next(b for m, r, _, b in fake.calls if m == "PATCH" and "ReviewScreenshots/" in r)
        self.assertEqual(commit["data"]["attributes"], {"uploaded": True, "sourceFileChecksum": hashlib.md5(data).hexdigest()})
        self.assertEqual(b"".join(fake.uploads[f"https://store.example/{shot_id}/{i}"] for i in (0, 1)), data)

    def test_an_attached_screenshot_is_left_alone(self):
        fake = FakeASC()
        self.run_with(fake)
        before = len(fake.calls)
        other = self.picture.with_name("other.png")
        other.write_bytes(png(1320, 2868))
        self.run_with(fake, other)
        self.assertFalse(any(m in ("POST", "PATCH", "UPLOAD") and ("Screenshot" in r or "store.example" in r)
                             for m, r, _, _ in fake.calls[before:]))

    def test_a_refused_full_width_plus_is_retried_with_an_ascii_one(self):
        fake = FakeASC(refuse_full_width=True)
        out = self.run_with(fake)
        names = [v["name"] for v in fake.locs.values() if fake.owner(v) == fake.ai()]
        self.assertEqual(names, ["會員+AI"])
        self.assertIn("半形", out)
        self.assertNotIn(("POST", "v1/subscriptionLocalizations"), fake.writes())

    def test_a_screenshot_of_the_wrong_size_stops_it_before_any_call(self):
        fake = FakeASC()
        small = self.picture.with_name("small.png")
        small.write_bytes(png(1000, 2000))
        self.assertIn("1000×2000", self.fails_with(fake, small))
        self.assertEqual(fake.calls, [])

    def test_a_screenshot_with_alpha_is_flattened_or_refused_without_pillow(self):
        rgba = self.picture.with_name("rgba.png")
        rgba.write_bytes(png(colour=6))
        try:
            import PIL  # noqa: F401
        except ImportError:
            # CI installs Pillow (native-ui.yml, core job): there the flattening itself must be tested, not skipped.
            self.assertFalse(os.environ.get("CI"), "Pillow is missing in CI, so the flattening is not tested")
            with self.assertRaises(asc_app.ApiError) as caught:
                asc_app.review_png(str(rgba))
            self.assertIn("Pillow", str(caught.exception))
            return
        flat = asc_app.review_png(str(rgba))
        self.assertEqual(flat[25], 2)  # colour type 2: RGB, no alpha
        self.assertFalse(asc_app.png_has_alpha(flat))
        self.assertEqual(struct.unpack(">II", flat[16:24]), (1206, 2622))

    def test_every_wording_fits_apples_limits(self):
        for locale, (name, description) in asc_app.AI_TEXTS.items():
            asc_app.check_texts(locale, name, description)
        self.assertEqual(asc_app.texts_for("zh-Hant-TW"), asc_app.AI_TEXTS["zh-Hant"])
        # The seven tools are all named in Traditional Chinese.
        for tool in ("問怪獸", "組合體檢", "配息", "怪獸戰報", "說明書重點", "集保", "語音記帳"):
            self.assertIn(tool, asc_app.AI_TEXTS["zh-Hant"][1])
        self.assertLessEqual(len(asc_app.AI_REVIEW_NOTE), 4000)
        for other in ("ko", "en-US", "ja", "zh", "zh-Hans", "zh-Hans-CN"):
            self.assertIsNone(asc_app.texts_for(other), other)
        with self.assertRaises(asc_app.ApiError):
            asc_app.check_texts("zh-Hant", "會員＋AI", "字" * 46)

    def test_a_language_other_than_traditional_chinese_is_left_alone(self):
        # 使用者 2026-12-08: the app is in Traditional Chinese only, for Taiwan's ETFs, so Simplified Chinese, English,
        # Japanese or Korean is neither written nor unfinished.
        fake = FakeASC(pocket_locales=("zh-Hant", "zh-Hans", "en-US", "ja", "ko"))
        out = self.run_with(fake)
        self.assertEqual(set(fake.ai_locales()), {"zh-Hant"})
        self.assertNotIn("::warning::", out)
        for other in ("zh-Hans", "en-US", "ja", "ko"):
            self.assertIn(f"本地化 {other}：App 只有繁體中文，這個語言不加。", out)

    # yearly: 會員＋AI（年繳） and 怪獸會員（年繳） (使用者 2026-12-07).

    def run_yearly(self, fake, ai=True, pocket=True):
        """(what it printed, the ApiError it ended with or None). True for a picture of the right size, None for none."""
        folder = pathlib.Path(tempfile.mkdtemp())
        paths = []
        for name, given in (("review-member-ai-yearly.png", ai), ("store-member.png", pocket)):
            if given is True:
                (folder / name).write_bytes(png())
                paths.append(str(folder / name))
            else:
                paths.append(given)
        output, ended = io.StringIO(), None
        with mock.patch.object(asc_app, "call", fake), mock.patch.object(asc_app, "send_part", fake.send_part), \
                contextlib.redirect_stdout(output):
            try:
                asc_app.yearly(*paths)
            except asc_app.ApiError as error:
                ended = error
        return output.getvalue(), ended

    def with_monthly(self, **options):
        """A group where `subscription` already ran: 怪獸會員 and 會員＋AI by the month."""
        fake = FakeASC(**options)
        self.run_with(fake)
        return fake

    def test_yearly_adds_both_plans_beside_their_monthly_ones(self):
        fake = self.with_monthly(pocket_locales=("zh-Hant", "zh-Hans", "en-US", "ja"))
        monthly = json.dumps({s: fake.subs[s] for s in ("P1", fake.ai())}, sort_keys=True)
        before = len(fake.calls)
        out, ended = self.run_yearly(fake)
        self.assertIsNone(ended, out)
        ai, pocket = fake.sid(asc_app.AI_YEARLY_PRODUCT), fake.sid(asc_app.POCKET_YEARLY_PRODUCT)
        for sid, name, note in ((ai, "會員＋AI（年繳）", asc_app.AI_YEARLY.review_note),
                                (pocket, "怪獸會員（年繳）", asc_app.POCKET_YEARLY.review_note)):
            attrs = fake.subs[sid]["attributes"]
            self.assertEqual(fake.subs[sid]["group"], "G1")
            self.assertEqual((attrs["name"], attrs["subscriptionPeriod"], attrs["familySharable"], attrs["reviewNote"]),
                             (name, "ONE_YEAR", False, note))
        # Each at its monthly plan's level, 會員＋AI above 怪獸會員; the monthly plans themselves are not written to.
        self.assertEqual(fake.level(asc_app.AI_YEARLY_PRODUCT), fake.level(asc_app.AI_PRODUCT))
        self.assertEqual(fake.level(asc_app.POCKET_YEARLY_PRODUCT), fake.level(asc_app.POCKET_PRODUCT))
        self.assertLess(fake.level(asc_app.AI_PRODUCT), fake.level(asc_app.POCKET_PRODUCT))
        self.assertEqual(json.dumps({s: fake.subs[s] for s in ("P1", fake.ai())}, sort_keys=True), monthly)
        self.assertFalse(any(r in ("v1/subscriptions/P1", f"v1/subscriptions/{fake.ai()}") for _, r in fake.writes(before)))
        # NT$2,990 and NT$1,290 in Taiwan, Apple's equalized prices in 怪獸會員's other territories.
        self.assertEqual(fake.prices_of(asc_app.AI_YEARLY_PRODUCT)["TWN"], point_id(ai, "TWN", "2990.0"))
        self.assertEqual(fake.prices_of(asc_app.POCKET_YEARLY_PRODUCT)["TWN"], point_id(pocket, "TWN", "1290.0"))
        for product in (asc_app.AI_YEARLY_PRODUCT, asc_app.POCKET_YEARLY_PRODUCT):
            self.assertEqual(set(fake.prices_of(product)), set(fake.territories))
            plan = next(v for v in fake.plans.values() if v["sub"] == fake.sid(product))
            self.assertEqual((plan["planType"], plan["new"], plan["territories"]), ("UPFRONT", True, fake.territories))
        self.assertEqual(fake.locales_of(asc_app.AI_YEARLY_PRODUCT), {
            "zh-Hant": ("會員＋AI（年繳）", asc_app.AI_TEXTS["zh-Hant"][1])})
        # 怪獸會員 by the year: 怪獸會員's own name with the period, and its own description.
        self.assertEqual(fake.locales_of(asc_app.POCKET_YEARLY_PRODUCT), {
            "zh-Hant": ("怪獸會員（年繳）", "x")})
        shots = {fake.shots[s]["sub"]: (fake.shots[s]["fileName"], fake.shots[s]["state"]) for s in fake.shots}
        self.assertEqual(shots[ai], ("review-member-ai-yearly.png", "COMPLETE"))
        self.assertEqual(shots[pocket], ("store-member.png", "COMPLETE"))
        self.assert_never_submits_or_deletes(fake)
        self.assertIn("會員＋AI（年繳） 現在的狀態", out)
        self.assertIn("都做好了", out)
        self.assertNotIn("::warning::", out)

    def test_yearly_twice_changes_nothing(self):
        fake = self.with_monthly(pocket_locales=("zh-Hant", "zh-Hans"))
        self.assertIsNone(self.run_yearly(fake)[1])
        before = len(fake.calls)
        snapshot = json.dumps([fake.subs, fake.plans, fake.prices, fake.versions, fake.locs], sort_keys=True)
        out, ended = self.run_yearly(fake)
        self.assertIsNone(ended, out)
        self.assertEqual(fake.writes(before), [])
        self.assertEqual(json.dumps([fake.subs, fake.plans, fake.prices, fake.versions, fake.locs], sort_keys=True), snapshot)
        self.assertIn("同在第", out)
        # And `subscription` after it still finds 會員＋AI above 怪獸會員.
        before = len(fake.calls)
        self.run_with(fake)
        self.assertEqual(fake.writes(before), [])

    def test_yearly_does_not_copy_the_old_name_of_the_monthly_plan(self):
        fake = self.with_monthly(pocket_locales=("zh-Hant", "zh-Hans"))
        for loc in fake.locs.values():
            if loc["version"] == "PV1" and loc["locale"] == "zh-Hant":
                loc["name"] = "口袋會員"
        out, ended = self.run_yearly(fake)
        self.assertIsInstance(ended, asc_app.Unfinished, out)
        self.assertIn("::warning::還沒完成：zh-Hant：怪獸會員在 App Store Connect 的顯示名稱還是舊的「口袋會員」", out)
        self.assertNotIn("zh-Hant", fake.locales_of(asc_app.POCKET_YEARLY_PRODUCT))
        self.assertIn("zh-Hant", fake.locales_of(asc_app.AI_YEARLY_PRODUCT), "會員＋AI's own wording does not use it")

    def test_yearly_needs_the_monthly_ai_plan_first(self):
        fake = FakeASC()
        out, ended = self.run_yearly(fake)
        self.assertIsNotNone(ended, out)
        self.assertIn("asc_app.py subscription", str(ended))
        self.assertEqual(fake.writes(), [])

    def test_yearly_without_pictures_ends_unfinished_naming_each_plan(self):
        fake = self.with_monthly()
        out, ended = self.run_yearly(fake, ai=None, pocket=None)
        self.assertIsInstance(ended, asc_app.Unfinished, out)
        self.assertIn("::warning::還沒完成：審查截圖：還沒有會員＋AI（年繳）的截圖", out)
        self.assertIn("::warning::還沒完成：審查截圖：還沒有怪獸會員（年繳）的截圖", out)
        self.assertIn("review-member-ai-yearly.png", out)
        self.assertEqual(len(fake.shots), 1, "only the monthly plan's")
        # Everything else is done.
        self.assertEqual(set(fake.prices_of(asc_app.POCKET_YEARLY_PRODUCT)), set(fake.territories))

    def test_yearly_where_apple_moves_the_others_it_says_so_and_keeps_ai_above(self):
        fake = self.with_monthly(shifting=True)
        out, ended = self.run_yearly(fake)
        self.assertIsNone(ended, out)
        self.assertIn("沒有排在同一級", out)
        ai = [fake.level(p) for p in (asc_app.AI_PRODUCT, asc_app.AI_YEARLY_PRODUCT)]
        pocket = [fake.level(p) for p in (asc_app.POCKET_PRODUCT, asc_app.POCKET_YEARLY_PRODUCT)]
        self.assertLess(max(ai), min(pocket))
        # Only the yearly plans' levels were sent.
        patched = {r for m, r, _, b in fake.calls if m == "PATCH" and "groupLevel" in (b["data"].get("attributes") or {})
                   and r != f"v1/subscriptions/{fake.ai()}"}
        self.assertEqual(patched, {f"v1/subscriptions/{fake.sid(p)}" for p in (asc_app.AI_YEARLY_PRODUCT, asc_app.POCKET_YEARLY_PRODUCT)})

    def test_yearly_without_a_1290_point_fails_naming_it(self):
        fake = self.with_monthly(taiwan_prices=("390.0", "2990.0", "1250", "1300"))
        out, ended = self.run_yearly(fake)
        self.assertIsNotNone(ended, out)
        self.assertNotIsInstance(ended, asc_app.Unfinished)
        self.assertIn("NT$1,290", str(ended))
        self.assertIn("NT$1250", str(ended))
        self.assertIn("NT$1300", str(ended))
        self.assertIn("怪獸會員（年繳）", str(ended))
        self.assertIn("POCKET_YEARLY.taiwan_price", str(ended))
        self.assertEqual(fake.prices_of(asc_app.POCKET_YEARLY_PRODUCT), {})

    def test_an_order_with_ai_below_pocket_is_left_for_the_owner(self):
        products = {asc_app.AI_PRODUCT: "S1", asc_app.POCKET_PRODUCT: "P1", asc_app.AI_YEARLY_PRODUCT: "S2",
                    asc_app.POCKET_YEARLY_PRODUCT: "S3"}
        missing = []
        with mock.patch.object(asc_app, "group_levels", return_value={"S1": 1, "P1": 2, "S2": 2, "S3": 2}), \
                contextlib.redirect_stdout(io.StringIO()):
            asc_app.check_order("G1", products, missing)
        self.assertEqual(len(missing), 1)
        self.assertIn("會員＋AI（年繳）第 2 級", missing[0])
        missing = []
        with mock.patch.object(asc_app, "group_levels", return_value={"S1": 1, "P1": 2, "S2": 1, "S3": 2}), \
                contextlib.redirect_stdout(io.StringIO()):
            asc_app.check_order("G1", products, missing)
        self.assertEqual(missing, [])

    def test_yearly_wordings(self):
        for plan in asc_app.YEARLY:
            name, description = plan.texts("zh-Hant", {"name": "怪獸會員", "description": "x"})
            self.assertTrue(name.endswith("（年繳）"), name)
            asc_app.check_texts("zh-Hant", name, description)
            self.assertIsNone(plan.texts("ko", {"name": "포켓", "description": "x"}))
            self.assertEqual(plan.period, "ONE_YEAR")
            self.assertEqual(plan.partner, asc_app.AI_PRODUCT if plan.ai else asc_app.POCKET_PRODUCT)
        for plan in asc_app.YEARLY:
            self.assertIsNone(plan.texts("zh-Hans", {"name": "怪兽会员", "description": "x"}))
        self.assertEqual(asc_app.AI_YEARLY.texts("zh-Hant-TW", {})[0], "會員＋AI（年繳）")
        # Without 怪獸會員's own wording, Traditional Chinese still has one.
        self.assertEqual(asc_app.POCKET_YEARLY.texts("zh-Hant", {}), asc_app.POCKET_YEARLY_ZH)
        asc_app.check_texts("zh-Hant", *asc_app.POCKET_YEARLY_ZH)
        self.assertIsNone(asc_app.POCKET_YEARLY.texts("en-US", {}))
        self.assertEqual((asc_app.AI_YEARLY.price_text, asc_app.POCKET_YEARLY.price_text), ("NT$2,990", "NT$1,290"))
        for plan in asc_app.YEARLY:
            self.assertLessEqual(len(plan.review_note), asc_app.REVIEW_NOTE_LENGTH)

    def test_a_yearly_name_too_long_is_left_for_the_owner(self):
        fake = self.with_monthly(pocket_locales=("zh-Hant",))
        fake.locs[next(l for l, v in fake.locs.items() if v.get("locale") == "zh-Hant" and fake.owner(v) == "P1")]["name"] = "怪" * 27
        out, ended = self.run_yearly(fake)
        self.assertIsInstance(ended, asc_app.Unfinished, out)
        self.assertEqual(fake.locales_of(asc_app.POCKET_YEARLY_PRODUCT), {})
        self.assertIn("zh-Hant", fake.locales_of(asc_app.AI_YEARLY_PRODUCT), "會員＋AI's own wording is short enough")
        self.assertIn("怪獸會員（年繳）的寫法超出 App Store Connect 的限制", out)

    def test_point_ids_carry_their_territory(self):
        self.assertEqual(asc_app.point_territory(point_id("S1", "USA", "10")), "USA")
        self.assertIsNone(asc_app.point_territory("not base64 json"))
        self.assertEqual(asc_app.status(asc_app.ApiError("App Store Connect POST x: HTTP 409. ")), 409)


class PocketTests(unittest.TestCase):
    """`asc_app.py pocket`: 怪獸會員（月繳） renamed from 口袋會員, NT$120 → NT$150, its review screenshot replaced."""
    OLD = {"TWN": "120.0", "USA": "old", "JPN": "old", "HKG": "old", "SGP": "old"}

    def setUp(self):
        folder = pathlib.Path(tempfile.mkdtemp())
        self.picture = folder / asc_app.POCKET_PICTURE
        self.picture.write_bytes(png())
        os.environ["ETF_BUNDLE_ID"] = "com.sonia.etftogo"
        self.addCleanup(os.environ.pop, "ETF_BUNDLE_ID", None)
        sleep = mock.patch.object(asc_app.time, "sleep", lambda seconds: None)
        sleep.start()
        self.addCleanup(sleep.stop)

    def old_pocket(self, **kwargs):
        options = dict(pocket_name="口袋會員", group_name="口袋會員", pocket_prices=self.OLD, pocket_shot="old-pocket.png",
                       pocket_locales=("zh-Hant", "en-US"))
        options.update(kwargs)
        return FakeASC(**options)

    def run_pocket(self, fake, picture=True):
        output, ended = io.StringIO(), None
        path = str(self.picture) if picture else None
        with mock.patch.object(asc_app, "call", fake), mock.patch.object(asc_app, "send_part", fake.send_part), \
                contextlib.redirect_stdout(output):
            try:
                asc_app.pocket(path)
            except asc_app.ApiError as error:
                ended = error
        return output.getvalue(), ended

    def newest(self, fake, territory):
        return [v["point"] for v in fake.prices.values() if v["sub"] == "P1" and v["territory"] == territory][-1]

    def test_the_old_pocket_plan_is_renamed_repriced_and_gets_the_new_picture(self):
        fake = self.old_pocket()
        out, ended = self.run_pocket(fake)
        self.assertIsNone(ended, out)
        self.assertEqual(fake.locales_of(asc_app.POCKET_PRODUCT)["zh-Hant"][0], "怪獸會員")
        self.assertEqual(fake.locales_of(asc_app.POCKET_PRODUCT)["en-US"][0], "Monster Member", "other languages untouched")
        self.assertEqual(fake.group_locs["GL1"]["name"], "怪獸會員")
        self.assertEqual(decode(self.newest(fake, "TWN"))["p"], "150.0")
        for territory in ("USA", "JPN", "HKG", "SGP"):
            self.assertEqual(decode(self.newest(fake, territory)), {"s": "P1", "t": territory, "p": "eq"})
        self.assertNotIn("SS0", fake.shots, "the 口袋會員 picture is replaced")
        self.assertEqual([s["fileName"] for s in fake.shots.values()], [asc_app.POCKET_PICTURE])
        self.assertIn("立即生效", out)
        # Nothing else is deleted, and nothing goes to review.
        self.assertEqual([r for m, r in fake.writes() if m == "DELETE"], ["v1/subscriptionAppStoreReviewScreenshots/SS0"])
        self.assertFalse(any(s in r for _, r in fake.writes() for s in SUBMISSIONS))

    def test_a_second_run_changes_nothing(self):
        fake = self.old_pocket()
        self.assertIsNone(self.run_pocket(fake)[1])
        since = len(fake.calls)
        out, ended = self.run_pocket(fake)
        self.assertIsNone(ended, out)
        self.assertEqual(fake.writes(since), [])

    def test_where_a_date_ahead_is_wanted_the_price_starts_tomorrow(self):
        fake = self.old_pocket(price_needs_date=True)
        out, ended = self.run_pocket(fake)
        self.assertIsNone(ended, out)
        starts = {v["start"] for v in fake.prices.values() if v.get("start")}
        self.assertEqual(len(starts), 1)
        self.assertIn(starts.pop(), out)
        self.assertEqual(decode(self.newest(fake, "TWN"))["p"], "150.0")

    def test_without_a_picture_the_old_one_stays_and_is_listed(self):
        fake = self.old_pocket()
        out, ended = self.run_pocket(fake, picture=False)
        self.assertIsInstance(ended, asc_app.Unfinished, out)
        self.assertIn("SS0", fake.shots)
        self.assertIn("old-pocket.png", out)
        self.assertEqual(fake.group_locs["GL1"]["name"], "怪獸會員", "the rest is still done")

    def test_a_refused_rename_is_left_for_the_owner_and_the_rest_goes_on(self):
        fake = self.old_pocket(refuse_rename=409)
        out, ended = self.run_pocket(fake)
        self.assertIsInstance(ended, asc_app.Unfinished, out)
        self.assertIn("口袋會員", out)
        self.assertEqual(decode(self.newest(fake, "TWN"))["p"], "150.0")

    def test_already_renamed_and_repriced_is_left_alone(self):
        fake = FakeASC(pocket_prices={"TWN": "150.0", "USA": "eq", "JPN": "eq", "HKG": "eq", "SGP": "eq"},
                       pocket_shot=asc_app.POCKET_PICTURE)
        out, ended = self.run_pocket(fake)
        self.assertIsNone(ended, out)
        self.assertEqual(fake.writes(), [])

    def test_the_old_name_inside_a_longer_name_is_replaced(self):
        self.assertEqual(asc_app.without_old_name("name", "口袋會員 月繳"), "怪獸會員 月繳")
        self.assertEqual(asc_app.without_old_name("name", "口袋"), "怪獸會員")
        self.assertIsNone(asc_app.without_old_name("description", "口袋方案"))


class IntroTests(unittest.TestCase):
    """`asc_app.py intro`: half price for the first month on the two monthly plans, never on the yearly ones."""
    PRICED = ("TWN", "USA", "JPN", "HKG")  # SGP is available but has no price; FRA is equalized but not available
    POINTS = ("70.0", "75.0", "80.0", "150.0", "190.0", "195.0", "390.0", "1290.0")

    def setUp(self):
        os.environ["ETF_BUNDLE_ID"] = "com.sonia.etftogo"
        self.addCleanup(os.environ.pop, "ETF_BUNDLE_ID", None)

    def fake(self, taiwan_prices=POINTS):
        fake = FakeASC(taiwan_prices=taiwan_prices)
        for sid, product, period, state, level in (("AI1", asc_app.AI_PRODUCT, "ONE_MONTH", "WAITING_FOR_REVIEW", 1),
                                                   ("AY1", asc_app.AI_YEARLY_PRODUCT, "ONE_YEAR", "WAITING_FOR_REVIEW", 1)):
            fake.subs[sid] = {"group": "G1", "attributes": {"productId": product, "name": product, "state": state,
                                                            "groupLevel": level, "subscriptionPeriod": period}}
            fake.plans[fake.new("PA")] = {"sub": sid, "planType": "UPFRONT", "new": True, "territories": list(fake.territories)}
        prices = {"P1": "150.0", "AI1": "390.0", "AY1": "2990.0"}
        for sid, taiwan in prices.items():
            for territory in self.PRICED:
                fake.prices[fake.new("PR")] = {"sub": sid, "territory": territory,
                                               "point": point_id(sid, territory, taiwan if territory == "TWN" else "old")}
        return fake

    def run_intro(self, fake, dry_run=False):
        output, ended = io.StringIO(), None
        with mock.patch.object(asc_app, "call", fake), contextlib.redirect_stdout(output):
            try:
                asc_app.intro(dry_run)
            except asc_app.ApiError as error:
                ended = error
        return output.getvalue(), ended

    def offers(self, fake, sid):
        return {v["territory"]: decode(v["point"])["p"] for v in fake.intros.values() if v["sub"] == sid}

    def assert_untouched_yearly_and_nothing_deleted(self, fake):
        for method, route, _, body in fake.calls:
            self.assertNotIn(method, ("DELETE", "PATCH"), route)
            self.assertFalse(any(s in route for s in SUBMISSIONS if s != "reviewSubmissions") or
                             (method != "GET" and "reviewSubmissions" in route), route)
            self.assertNotIn("AY1", route)
            if method == "POST":
                self.assertEqual(route, "v1/subscriptionIntroductoryOffers")
                self.assertNotEqual(body["data"]["relationships"]["subscription"]["data"]["id"], "AY1")

    def test_exact_half_in_taiwan_and_equalized_prices_only_where_each_plan_is_priced(self):
        fake = self.fake()
        out, ended = self.run_intro(fake)
        self.assertIsNone(ended, out)
        self.assertEqual(self.offers(fake, "P1"), {"TWN": "75.0", "USA": "eq", "JPN": "eq", "HKG": "eq"})
        self.assertEqual(self.offers(fake, "AI1"), {"TWN": "195.0", "USA": "eq", "JPN": "eq", "HKG": "eq"})
        self.assertEqual(self.offers(fake, "AY1"), {})
        self.assert_untouched_yearly_and_nothing_deleted(fake)
        # What is live, read only: each plan's state, the app's versions, the open review submission (not the done one).
        self.assertIn("狀態 WAITING_FOR_REVIEW", out)
        self.assertIn("appVersionState WAITING_FOR_REVIEW", out)
        self.assertIn("RS1", out)
        self.assertNotIn("RS0", out)
        self.assertIn(asc_app.INTRO_REVIEW_NOTE, out)
        self.assertNotIn("::warning::", out)

    def test_without_an_exact_half_the_highest_point_below_it_is_taken_with_a_warning(self):
        fake = self.fake(taiwan_prices=("70.0", "72.0", "80.0", "150.0", "195.0", "390.0"))
        out, ended = self.run_intro(fake)
        self.assertIsNone(ended, out)
        self.assertEqual(self.offers(fake, "P1")["TWN"], "72.0")
        self.assertEqual(self.offers(fake, "AI1")["TWN"], "195.0")
        warning = next(line for line in out.splitlines() if line.startswith("::warning::"))
        self.assertIn("NT$72", warning)
        self.assertIn("NT$75", warning)

    def test_without_any_point_below_half_nothing_is_created_and_the_run_is_unfinished(self):
        fake = self.fake(taiwan_prices=("390.0", "1290.0"))
        out, ended = self.run_intro(fake)
        self.assertIsInstance(ended, asc_app.Unfinished, out)
        self.assertEqual(fake.writes(), [])

    def test_an_equivalent_offer_is_kept_and_another_kind_is_left_for_the_owner(self):
        fake = self.fake()
        fake.intros["OLD1"] = {"sub": "P1", "territory": "USA", "point": point_id("P1", "USA", "mine"),
                               "offerMode": "PAY_AS_YOU_GO", "duration": "ONE_MONTH", "numberOfPeriods": 1}
        fake.intros["OLD2"] = {"sub": "P1", "territory": "JPN", "point": point_id("P1", "JPN", "free"),
                               "offerMode": "FREE_TRIAL", "duration": "ONE_WEEK", "numberOfPeriods": 1}
        # An offer that has ended does not count.
        fake.intros["OLD3"] = {"sub": "P1", "territory": "HKG", "point": point_id("P1", "HKG", "gone"),
                               "offerMode": "FREE_TRIAL", "duration": "ONE_WEEK", "numberOfPeriods": 1, "endDate": "2020-01-01"}
        out, ended = self.run_intro(fake)
        self.assertIsInstance(ended, asc_app.Unfinished, out)
        posted = [(b["data"]["relationships"]["subscription"]["data"]["id"], b["data"]["relationships"]["territory"]["data"]["id"])
                  for m, r, _, b in fake.calls if m == "POST"]
        self.assertNotIn(("P1", "USA"), posted)
        self.assertNotIn(("P1", "JPN"), posted)
        self.assertIn(("P1", "HKG"), posted)
        self.assertEqual({o for o, v in fake.intros.items() if v["sub"] == "P1" and v["territory"] in ("USA", "JPN")}, {"OLD1", "OLD2"})
        self.assertIn("FREE_TRIAL/ONE_WEEK", out)
        self.assertEqual(set(self.offers(fake, "AI1")), set(self.PRICED))
        self.assert_untouched_yearly_and_nothing_deleted(fake)

    def test_a_refused_territory_is_reported_and_the_others_go_on(self):
        fake = self.fake()
        fake.refuse_intro_in = {"USA": 409}
        out, ended = self.run_intro(fake)
        self.assertIsInstance(ended, asc_app.Unfinished, out)
        self.assertEqual(set(self.offers(fake, "P1")), {"TWN", "JPN", "HKG"})
        self.assertEqual(set(self.offers(fake, "AI1")), {"TWN", "JPN", "HKG"})
        self.assertIn("USA", str(out.split("::warning::還沒完成")[1]))

    def test_a_refused_key_stops_it(self):
        fake = self.fake()
        fake.refuse_intro_in = {"TWN": 403}
        out, ended = self.run_intro(fake)
        self.assertIsNotNone(ended, out)
        self.assertNotIsInstance(ended, asc_app.Unfinished)

    def test_a_dry_run_writes_nothing_and_a_second_run_changes_nothing(self):
        fake = self.fake()
        out, ended = self.run_intro(fake, dry_run=True)
        self.assertIsNone(ended, out)
        self.assertEqual(fake.writes(), [])
        self.assertIn("會建立 4 個地區", out)
        self.run_intro(fake)
        since = len(fake.calls)
        out, ended = self.run_intro(fake)
        self.assertIsNone(ended, out)
        self.assertEqual(fake.writes(since), [])
        self.assertIn("原本就有 4", out)


class MainTests(unittest.TestCase):
    def main(self, argv, effect=None):
        output = io.StringIO()
        with mock.patch.object(asc_app, "subscription", side_effect=effect) as run, contextlib.redirect_stdout(output):
            code = asc_app.main(argv)
        return code, output.getvalue(), run

    def test_the_picture_is_optional(self):
        code, _, run = self.main(["asc_app.py", "subscription"])
        self.assertEqual(code, 0)
        run.assert_called_once_with(None)
        self.main(["asc_app.py", "subscription", "x.png"])[2].assert_called_once_with("x.png")

    def test_work_left_and_lost_connections_end_with_exit_1_and_a_readable_error(self):
        for effect, words in ((asc_app.Unfinished("會員＋AI 還有 1 項要處理"), "還有 1 項"),
                              (urllib.error.URLError(TimeoutError("timed out")), "連不上 App Store Connect"),
                              (TimeoutError("The read operation timed out"), "連不上 App Store Connect"),
                              (ConnectionResetError(104, "reset"), "連不上 App Store Connect")):
            with self.subTest(effect=type(effect).__name__):
                code, out, _ = self.main(["asc_app.py", "subscription"], effect)
                self.assertEqual(code, 1)
                self.assertIn("::error::", out)
                self.assertIn(words, out)

    def test_an_unknown_command_prints_the_usage(self):
        with self.assertRaises(SystemExit) as caught:
            asc_app.main(["asc_app.py", "nonsense"])
        self.assertIn("subscription [review.png]", str(caught.exception))
        self.assertIn("yearly [ai-yearly.png|-] [pocket-yearly.png|-]", str(caught.exception))
        self.assertIn("pocket [review-member-pocket.png]", str(caught.exception))
        self.assertIn("intro [--dry-run]", str(caught.exception))

    def test_intro_takes_only_dry_run(self):
        for argv, expected in ((["asc_app.py", "intro"], False), (["asc_app.py", "intro", "--dry-run"], True)):
            with self.subTest(argv=argv), mock.patch.object(asc_app, "intro") as run, \
                    contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(asc_app.main(argv), 0)
                run.assert_called_once_with(expected)
        with mock.patch.object(asc_app, "intro") as run, self.assertRaises(SystemExit):
            asc_app.main(["asc_app.py", "intro", "--force"])
        run.assert_not_called()

    def test_resubmit2_takes_dry_run_and_a_texts_folder(self):
        for argv, expected in ((["asc_app.py", "resubmit2"], (False, None)),
                               (["asc_app.py", "resubmit2", "--dry-run"], (True, None)),
                               (["asc_app.py", "resubmit2", "--texts", "d"], (False, "d")),
                               (["asc_app.py", "resubmit2", "--texts", "d", "--dry-run"], (True, "d"))):
            with self.subTest(argv=argv), mock.patch.object(asc_app, "resubmit2") as run, \
                    contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(asc_app.main(argv), 0)
                run.assert_called_once_with(*expected)
        for argv in (["asc_app.py", "resubmit2", "--texts"], ["asc_app.py", "resubmit2", "--force"],
                     ["asc_app.py", "resubmit2", "--dry-run", "--dry-run"]):
            with self.subTest(argv=argv), mock.patch.object(asc_app, "resubmit2") as run, self.assertRaises(SystemExit):
                asc_app.main(argv)
            run.assert_not_called()

    def test_yearly_pictures_are_optional_and_dash_is_none(self):
        for argv, expected in ((["asc_app.py", "yearly"], (None, None)),
                               (["asc_app.py", "yearly", "a.png"], ("a.png", None)),
                               (["asc_app.py", "yearly", "-", "p.png"], (None, "p.png")),
                               (["asc_app.py", "yearly", "a.png", "p.png"], ("a.png", "p.png"))):
            with self.subTest(argv=argv), mock.patch.object(asc_app, "yearly") as run, \
                    contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(asc_app.main(argv), 0)
                run.assert_called_once_with(*expected)



class IntroEndTests(unittest.TestCase):
    """`asc_app.py intro-end`: the half-price offers end on 2027-01-01 (12/31 still half price); yearly untouched."""
    PRICED, POINTS = IntroTests.PRICED, IntroTests.POINTS
    setUp = IntroTests.setUp
    fake = IntroTests.fake

    def made(self):
        fake = self.fake()
        with mock.patch.object(asc_app, "call", fake), contextlib.redirect_stdout(io.StringIO()):
            asc_app.intro()
        for v in fake.intros.values():
            v["endDate"] = None   # as the offers made before the end date existed
        return fake

    def end(self, fake, dry_run=False):
        before = len(fake.calls)
        with mock.patch.object(asc_app, "call", fake), contextlib.redirect_stdout(io.StringIO()):
            asc_app.intro_end(dry_run=dry_run)
        return fake.calls[before:]

    def test_existing_offers_get_the_end_date_and_a_second_run_changes_nothing(self):
        fake = self.made()
        calls = self.end(fake)
        self.assertTrue(fake.intros and all(v["endDate"] == "2027-01-01" for v in fake.intros.values()))
        self.assertFalse(any("AY1" in r for _, r, *_ in calls))
        self.assertFalse(any(m in ("POST", "DELETE") for m, *_ in calls))
        self.assertFalse(any(m == "PATCH" for m, *_ in self.end(fake)))

    def test_dry_run_writes_nothing(self):
        fake = self.made()
        self.assertFalse(any(m in ("PATCH", "POST", "DELETE") for m, *_ in self.end(fake, dry_run=True)))
        self.assertTrue(all(v["endDate"] is None for v in fake.intros.values()))


class IntroDeleteTests(unittest.TestCase):
    """`asc_app.py intro-delete` (owner 2026-12-18, 年底限定 called off): every half-price offer of the monthly plans is
    deleted; the yearly plans are never touched; a dry run writes nothing; a second run finds nothing left."""
    PRICED, POINTS = IntroTests.PRICED, IntroTests.POINTS
    setUp = IntroTests.setUp
    fake = IntroTests.fake
    made = IntroEndTests.made

    def delete(self, fake, dry_run=False):
        before = len(fake.calls)
        out = io.StringIO()
        with mock.patch.object(asc_app, "call", fake), contextlib.redirect_stdout(out):
            asc_app.intro_delete(dry_run=dry_run)
        return fake.calls[before:], out.getvalue()

    def test_every_half_price_offer_is_deleted_and_nothing_else_is_written(self):
        fake = self.made()
        self.assertTrue(fake.intros)
        calls, out = self.delete(fake)
        self.assertEqual(fake.intros, {})
        self.assertTrue(all(m in ("GET", "DELETE") for m, *_ in calls))
        self.assertTrue(all(r.startswith("v1/subscriptionIntroductoryOffers/") for m, r, *_ in calls if m == "DELETE"))
        self.assertFalse(any("AY1" in r for m, r, *rest in calls if m != "GET"))
        self.assertIn("台灣在內", out)
        again, out = self.delete(fake)
        self.assertFalse(any(m == "DELETE" for m, *_ in again))

    def test_dry_run_writes_nothing(self):
        fake = self.made()
        kept = dict(fake.intros)
        calls, out = self.delete(fake, dry_run=True)
        self.assertFalse(any(m in ("PATCH", "POST", "DELETE") for m, *_ in calls))
        self.assertEqual(fake.intros, kept)
        self.assertIn("會刪", out)

    def test_main_takes_intro_delete(self):
        for argv, dry in ((["asc_app.py", "intro-delete"], False), (["asc_app.py", "intro-delete", "--dry-run"], True)):
            with self.subTest(argv=argv), mock.patch.object(asc_app, "intro_delete") as run, \
                    contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(asc_app.main(argv), 0)
                run.assert_called_once_with(dry_run=dry)


class ProductPageTests(unittest.TestCase):
    """asc_app.py listing: the 1.0 version's text and screenshot sets, never a version that is not editable."""

    def run_page(self, state="PREPARE_FOR_SUBMISSION", old_shots=1):
        calls = []

        def fake(method, path, body=None):
            calls.append((method, path.split("?")[0], body))
            p = path.split("?")[0]
            if p == "apps":
                return {"data": [{"id": "A1", "attributes": {"bundleId": "tw.test", "name": "存股獸"}}]}
            if p == "apps/A1/appStoreVersions":
                return {"data": [{"id": "V1", "attributes": {"versionString": "1.0", "appStoreState": state}}]}
            if p == "appStoreVersions/V1/appStoreVersionLocalizations":
                return {"data": [{"id": "L1", "attributes": {"locale": "zh-Hant"}}]}
            if p == "appStoreVersionLocalizations/L1/appScreenshotSets":
                return {"data": [{"id": "S67", "attributes": {"screenshotDisplayType": "APP_IPHONE_67"}}]}
            if method == "POST" and p == "appScreenshotSets":
                return {"data": {"id": "S61", "attributes": {}}}
            if p.endswith("/appScreenshots") and method == "GET":
                return {"data": [{"id": f"old{i}"} for i in range(old_shots)] if "S67" in p else []}
            if method == "POST" and p == "appScreenshots":
                return {"data": {"id": "N" + body["data"]["attributes"]["fileName"], "attributes": {"uploadOperations": [
                    {"url": "https://up.example/x", "offset": 0, "length": body["data"]["attributes"]["fileSize"]}]}}}
            if method == "GET" and p.startswith("appScreenshots/"):
                return {"data": {"attributes": {"assetDeliveryState": {"state": "COMPLETE"}}}}
            return {}

        with tempfile.TemporaryDirectory() as folder:
            root = pathlib.Path(folder)
            (root / "description.txt").write_text("描述\n", encoding="utf-8")
            (root / "promo.txt").write_text("宣傳", encoding="utf-8")
            for sub, size in (("6.9", (1320, 2868)), ("6.3", (1206, 2622))):
                (root / sub).mkdir()
                for name in ("02-b.png", "01-a.png", "_overview.png"):
                    (root / sub / name).write_bytes(png(*size))
            sent = []
            with mock.patch.dict(os.environ, {"ETF_BUNDLE_ID": "tw.test"}), \
                    mock.patch.object(asc_app, "call", side_effect=fake), \
                    mock.patch.object(asc_app, "send_part", side_effect=lambda op, data: sent.append(len(data))), \
                    contextlib.redirect_stdout(io.StringIO()):
                asc_app.product_page(folder)
        return calls, sent

    def test_text_and_both_sets_go_up_in_file_order_and_old_pictures_go(self):
        calls, sent = self.run_page()
        patch = next(c for c in calls if c[0] == "PATCH" and c[1] == "appStoreVersionLocalizations/L1")
        self.assertEqual(patch[2]["data"]["attributes"], {"description": "描述", "promotionalText": "宣傳"})
        self.assertIn(("DELETE", "appScreenshots/old0", None), calls)
        made = [c[2]["data"]["attributes"]["fileName"] for c in calls if c[0] == "POST" and c[1] == "appScreenshots"]
        self.assertEqual(made, ["01-a.png", "02-b.png", "01-a.png", "02-b.png"])
        new_set = next(c for c in calls if c[0] == "POST" and c[1] == "appScreenshotSets")
        self.assertEqual(new_set[2]["data"]["attributes"]["screenshotDisplayType"], "APP_IPHONE_61")
        order = [c for c in calls if c[1] == "appScreenshotSets/S67/relationships/appScreenshots"]
        self.assertEqual([d["id"] for d in order[0][2]["data"]], ["N01-a.png", "N02-b.png"])
        self.assertEqual(len(sent), 4)

    def test_a_version_in_review_is_never_touched(self):
        with self.assertRaises(asc_app.ApiError):
            self.run_page(state="WAITING_FOR_REVIEW")


class FakeReview:
    """存股獸's App Store Connect for `resubmit2`: version 1.0 (V1, build 3.32) waiting for review in OLD_SUBMISSION
    with four subscriptions and their group, the never-sent draft, and TestFlight builds of 2.0."""
    OLD, DRAFT = asc_app.OLD_SUBMISSION, asc_app.DRAFT_SUBMISSION

    def __init__(self, *, builds=(("2.0", "4.10", "VALID"), ("2.0", "4.11", "VALID")), extra_version=None,
                 refuse_subscriptions=False, draft_items=(), old_state="WAITING_FOR_REVIEW", polls_until_editable=1):
        self.calls = []
        self.builds = [{"type": "builds", "id": f"B{number}", "attributes": {"version": number, "processingState": state,
                        "expired": False, "uploadedDate": f"2026-12-13T0{i}:00:00Z", "marketing": marketing}}
                       for i, (marketing, number, state) in enumerate(builds)]
        self.versions = {"V1": {"versionString": "1.0", "appStoreState": "WAITING_FOR_REVIEW", "build": "B332"}}
        if extra_version:
            self.versions["V2"] = {"versionString": extra_version, "appStoreState": "PREPARE_FOR_SUBMISSION", "build": None}
        old_items = [("appStoreVersion", "appStoreVersions", "V1")]
        old_items += [("subscriptionVersion", "subscriptionVersions", f"SV{n}") for n in range(1, 5)]
        old_items += [("subscriptionGroupVersion", "subscriptionGroupVersions", "GV1")]
        self.submissions = {self.OLD: {"state": old_state, "items": old_items},
                            self.DRAFT: {"state": "READY_FOR_REVIEW", "items": list(draft_items)}}
        self.refuse_subscriptions, self.polls_until_editable = refuse_subscriptions, polls_until_editable
        self.loc = {"description": "舊描述", "keywords": "舊", "promotionalText": "舊宣傳"}
        self.notes = "舊備註"

    def error(self, method, path, code):
        return asc_app.ApiError(f"App Store Connect {method} {path}: HTTP {code}. ")

    def writes(self):
        return [(m, p) for m, p, _ in self.calls if m != "GET"]

    def items_json(self, sid):
        return [{"type": "reviewSubmissionItems", "id": f"{sid}-{i}", "attributes": {"state": "READY_FOR_REVIEW"},
                 "relationships": {key: {"data": {"type": kind, "id": rid}}}}
                for i, (key, kind, rid) in enumerate(self.submissions[sid]["items"])]

    def version_json(self, vid):
        v = self.versions[vid]
        return {"type": "appStoreVersions", "id": vid,
                "attributes": {"versionString": v["versionString"], "appStoreState": v["appStoreState"], "platform": "IOS"}}

    def __call__(self, method, path, body=None):
        route, _, query = path.partition("?")
        self.calls.append((method, route, body))
        parts = route.split("/")
        q = urllib.parse.parse_qs(query)
        match (method, parts):
            case ("GET", ["apps"]):
                return {"data": [{"id": "A1", "attributes": {"bundleId": "tw.test", "name": "存股獸"}}]}
            case ("GET", ["builds"]):
                wanted = q["filter[preReleaseVersion.version]"][0]
                found = [b for b in self.builds if b["attributes"]["marketing"] == wanted
                         and ("filter[processingState]" not in q or b["attributes"]["processingState"] == q["filter[processingState]"][0])]
                return {"data": sorted(found, key=lambda b: b["attributes"]["uploadedDate"], reverse=True)}
            case ("GET", ["apps", "A1", "appStoreVersions"]):
                return {"data": [self.version_json(v) for v in self.versions]}
            case ("GET", ["reviewSubmissions"]):
                return {"data": [{"type": "reviewSubmissions", "id": s, "attributes": {"state": d["state"], "platform": "IOS"}}
                                 for s, d in self.submissions.items()]}
            case ("GET", ["reviewSubmissions", sid]):
                if sid not in self.submissions:
                    raise self.error(method, route, 404)
                return {"data": {"type": "reviewSubmissions", "id": sid,
                                 "attributes": {"state": self.submissions[sid]["state"], "platform": "IOS"}}}
            case ("GET", ["reviewSubmissions", sid, "items"]):
                return {"data": self.items_json(sid)}
            case ("PATCH", ["reviewSubmissions", sid]):
                attributes = body["data"]["attributes"]
                if attributes.get("canceled"):
                    self.submissions[sid]["state"] = "CANCELING"
                if attributes.get("submitted"):
                    self.submissions[sid]["state"] = "WAITING_FOR_REVIEW"
                    for key, _, rid in self.submissions[sid]["items"]:
                        if key == "appStoreVersion":
                            self.versions[rid]["appStoreState"] = "WAITING_FOR_REVIEW"
                return {"data": {"type": "reviewSubmissions", "id": sid, "attributes": {"state": self.submissions[sid]["state"]}}}
            case ("POST", ["reviewSubmissions"]):
                self.submissions["NEW"] = {"state": "READY_FOR_REVIEW", "items": []}
                return {"data": {"type": "reviewSubmissions", "id": "NEW", "attributes": {"state": "READY_FOR_REVIEW"}}}
            case ("POST", ["reviewSubmissionItems"]):
                rel = body["data"]["relationships"]
                sid = rel["reviewSubmission"]["data"]["id"]
                (key, ref), = [(k, v["data"]) for k, v in rel.items() if k != "reviewSubmission"]
                if key != "appStoreVersion" and self.refuse_subscriptions:
                    raise self.error(method, route, 409)
                self.submissions[sid]["items"].append((key, ref["type"], ref["id"]))
                if key == "appStoreVersion":
                    self.versions[ref["id"]]["appStoreState"] = "READY_FOR_REVIEW"
                return {"data": {"type": "reviewSubmissionItems", "id": "I1"}}
            case ("GET", ["appStoreVersions", vid]):
                v = self.versions[vid]
                if self.submissions[self.OLD]["state"] == "CANCELING":
                    self.polls_until_editable -= 1
                    if self.polls_until_editable <= 0:
                        self.submissions[self.OLD]["state"] = "COMPLETE"
                        v["appStoreState"] = "DEVELOPER_REJECTED"
                return {"data": self.version_json(vid)}
            case ("PATCH", ["appStoreVersions", vid]):
                if self.versions[vid]["appStoreState"] not in asc_app.EDITABLE:
                    raise self.error(method, route, 409)
                self.versions[vid]["versionString"] = body["data"]["attributes"]["versionString"]
                return {"data": self.version_json(vid)}
            case ("GET", ["appStoreVersions", vid, "build"]):
                build = self.versions[vid]["build"]
                return {"data": {"type": "builds", "id": build, "attributes": {"version": build[1:]}} if build else None}
            case ("PATCH", ["appStoreVersions", vid, "relationships", "build"]):
                if self.versions[vid]["versionString"] != "2.0":
                    raise self.error(method, route, 409)
                self.versions[vid]["build"] = body["data"]["id"]
                return {}
            case ("GET", ["appStoreVersions", vid, "appStoreVersionLocalizations"]):
                return {"data": [{"type": "appStoreVersionLocalizations", "id": "L1", "attributes": {"locale": "zh-Hant", **self.loc}}]}
            case ("PATCH", ["appStoreVersionLocalizations", "L1"]):
                self.loc.update(body["data"]["attributes"])
                return {}
            case ("GET", ["appStoreVersions", vid, "appStoreReviewDetail"]):
                return {"data": {"type": "appStoreReviewDetails", "id": "RD1", "attributes": {"notes": self.notes}}}
            case ("PATCH", ["appStoreReviewDetails", "RD1"]):
                self.notes = body["data"]["attributes"]["notes"]
                return {}
        raise AssertionError(f"unexpected {method} {path}")


class Resubmit2Tests(unittest.TestCase):
    def setUp(self):
        for patcher in (mock.patch.object(asc_app.time, "sleep", lambda seconds: None),
                        mock.patch.dict(os.environ, {"ETF_BUNDLE_ID": "tw.test"})):
            patcher.start()
            self.addCleanup(patcher.stop)

    def run_resubmit(self, fake, dry_run=False, texts=None):
        output, ended = io.StringIO(), None
        with mock.patch.object(asc_app, "call", fake), contextlib.redirect_stdout(output):
            try:
                asc_app.resubmit2(dry_run, texts)
            except asc_app.ApiError as error:
                ended = error
        return output.getvalue(), ended

    def texts(self, notes="審查備註 CHALLENGE-123456"):
        folder = tempfile.mkdtemp()
        root = pathlib.Path(folder)
        (root / "description.txt").write_text("新描述\n", encoding="utf-8")
        (root / "keywords.txt").write_text("高股息,ETF", encoding="utf-8")
        (root / "promo.txt").write_text("新宣傳", encoding="utf-8")
        if notes is not None:
            (root / "review-notes.txt").write_text(notes, encoding="utf-8")
        return folder

    def test_a_dry_run_reads_everything_and_writes_nothing(self):
        fake = FakeReview()
        out, ended = self.run_resubmit(fake, dry_run=True, texts=self.texts())
        self.assertIsNone(ended, out)
        self.assertEqual(fake.writes(), [])
        self.assertIn("會撤回", out)
        self.assertIn("會把 versionString 改成 2.0", out)
        self.assertIn("會換成組建 4.11（B4.11）", out)
        self.assertIn("試跑完成，沒有寫入", out)
        self.assertNotIn("CHALLENGE-123456", out)

    def test_no_valid_2_0_build_stops_before_anything_changes(self):
        for builds in ((), (("2.0", "4.12", "PROCESSING"),), (("1.0", "3.33", "VALID"),)):
            with self.subTest(builds=builds):
                fake = FakeReview(builds=builds)
                out, ended = self.run_resubmit(fake)
                self.assertIsInstance(ended, asc_app.ApiError, out)
                self.assertIn("沒有版本 2.0", str(ended))
                self.assertEqual(fake.writes(), [])

    def test_cancel_then_rename_then_attach_then_submit_with_the_subscriptions(self):
        fake = FakeReview(polls_until_editable=3)
        out, ended = self.run_resubmit(fake, texts=self.texts())
        self.assertIsNone(ended, out)
        writes = [(m, p) for m, p in fake.writes()]
        order = [writes.index(w) for w in (("PATCH", f"reviewSubmissions/{FakeReview.OLD}"), ("PATCH", "appStoreVersions/V1"),
                                           ("PATCH", "appStoreVersions/V1/relationships/build"))]
        self.assertEqual(order, sorted(order))
        cancel = next(b for m, p, b in fake.calls if m == "PATCH" and p == f"reviewSubmissions/{FakeReview.OLD}")
        self.assertEqual(cancel["data"]["attributes"], {"canceled": True})
        self.assertEqual(fake.versions["V1"]["versionString"], "2.0")
        self.assertEqual(fake.versions["V1"]["build"], "B4.11")
        self.assertEqual(fake.loc, {"description": "新描述", "keywords": "高股息,ETF", "promotionalText": "新宣傳"})
        self.assertEqual(fake.notes, "審查備註 CHALLENGE-123456")
        self.assertNotIn("CHALLENGE-123456", out)
        # The draft is used (no second submission), it gets the version and all five subscription items, then goes.
        self.assertNotIn(("POST", "reviewSubmissions"), writes)
        self.assertEqual(sorted(i[2] for i in fake.submissions[FakeReview.DRAFT]["items"]),
                         ["GV1", "SV1", "SV2", "SV3", "SV4", "V1"])
        self.assertEqual(fake.submissions[FakeReview.DRAFT]["state"], "WAITING_FOR_REVIEW")
        self.assertEqual(writes[-1], ("PATCH", f"reviewSubmissions/{FakeReview.DRAFT}"))
        self.assertNotIn("DELETE", [m for m, _ in writes])
        # A second run changes nothing.
        since = len(fake.calls)
        out, ended = self.run_resubmit(fake, texts=self.texts())
        self.assertIsNone(ended, out)
        self.assertEqual([c for c in fake.calls[since:] if c[0] != "GET"], [])
        self.assertIn("已經重新送審過了", out)

    def test_refused_subscriptions_stop_before_the_version_is_submitted_alone(self):
        fake = FakeReview(refuse_subscriptions=True)
        out, ended = self.run_resubmit(fake)
        self.assertIsInstance(ended, asc_app.Unfinished, out)
        submitted = [b for m, p, b in fake.calls if m == "PATCH" and p.startswith("reviewSubmissions/")
                     and b["data"]["attributes"].get("submitted")]
        self.assertEqual(submitted, [])
        self.assertEqual(fake.submissions[FakeReview.DRAFT]["items"], [("appStoreVersion", "appStoreVersions", "V1")])
        self.assertEqual(fake.versions["V1"]["versionString"], "2.0")
        self.assertIn("新增以供審查", out)
        self.assertIn("subscription-groups/22575783", out)
        self.assertNotIn("DELETE", [m for m, _ in fake.writes()])
        # Run again: it says the version waits for the web step and changes nothing.
        since = len(fake.calls)
        out, ended = self.run_resubmit(fake)
        self.assertIsInstance(ended, asc_app.Unfinished, out)
        self.assertEqual([c for c in fake.calls[since:] if c[0] != "GET"], [])

    def test_a_separate_2_0_version_stops_before_anything_changes(self):
        fake = FakeReview(extra_version="2.0")
        out, ended = self.run_resubmit(fake)
        self.assertIsInstance(ended, asc_app.ApiError, out)
        self.assertIn("已經另外有一個 2.0 版本", str(ended))
        self.assertEqual(fake.writes(), [])

    def test_a_draft_holding_something_else_is_not_touched_and_the_send_is_left_to_the_web(self):
        fake = FakeReview(draft_items=[("appEvent", "appEvents", "E1")])
        out, ended = self.run_resubmit(fake)
        self.assertIsInstance(ended, asc_app.Unfinished, out)
        self.assertIn("網頁", str(ended))
        writes = fake.writes()
        self.assertFalse(any("reviewSubmissions/4874c465" in r or (m == "POST" and "reviewSubmission" in r)
                             for m, r in writes), writes)
        self.assertNotIn("submitted", str([c for c in fake.calls if c[0] == "PATCH"]))

    def test_dry_run_with_such_a_draft_writes_nothing(self):
        fake = FakeReview(draft_items=[("appEvent", "appEvents", "E1")])
        out, ended = self.run_resubmit(fake, dry_run=True)
        self.assertIsNone(ended, out)
        self.assertIn("網頁", out)
        self.assertEqual(fake.writes(), [])

    def test_a_submission_in_an_unexpected_state_is_not_canceled(self):
        fake = FakeReview(old_state="UNRESOLVED_ISSUES")
        out, ended = self.run_resubmit(fake)
        self.assertIsInstance(ended, asc_app.ApiError, out)
        self.assertEqual(fake.writes(), [])

    def test_review_notes_over_4000_bytes_stop_before_app_store_connect_is_asked(self):
        fake = FakeReview()
        out, ended = self.run_resubmit(fake, texts=self.texts(notes="字" * 1400))
        self.assertIsInstance(ended, asc_app.ApiError, out)
        self.assertIn("4000 bytes", str(ended))
        self.assertEqual(fake.calls, [])

    def test_without_review_notes_the_notes_stay_and_a_warning_says_so(self):
        fake = FakeReview()
        out, ended = self.run_resubmit(fake, texts=self.texts(notes=None))
        self.assertIsNone(ended, out)
        self.assertEqual(fake.notes, "舊備註")
        self.assertIn("::warning::沒有審查備註", out)

class Finish2Tests(unittest.TestCase):
    def test_item_ids_decode_to_kind_and_id(self):
        self.assertEqual(asc_app.decoded_item("NmNkYzdjYWQtOTNjYy00N2NlLTljOWYtZjFkMjVhYzM1OTE3fDE5fDc2NWY0OWJiLTVlMjctNDNkMi1hMzQ2LTA4ZWU1YzZiMDRlMA"),
                         ("19", "765f49bb-5e27-43d2-a346-08ee5c6b04e0"))
        self.assertIsNone(asc_app.decoded_item("@@@"))

    def test_notes_take_the_one_code_from_the_old_notes(self):
        notes = asc_app.filled_notes("Challenge waiting for you: 123456 (valid until 2026-12-16) ... type 123456")
        self.assertIn("123456", notes)
        self.assertNotIn("{CHALLENGE_CODE}", notes)
        self.assertLessEqual(len(notes.encode("utf-8")), 4000)
        self.assertIsNone(asc_app.filled_notes("two codes 123456 and 654321"))
        self.assertIsNone(asc_app.filled_notes("no code"))


class CustomPagesTests(unittest.TestCase):
    """asc_app.py custom-pages: the three pages of docs/listing-2.0/custom-pages.json, only after a version is live."""

    def run_pages(self, *, released=True, existing=(), offered=None, dry_run=False, visible_refused=False):
        calls = []
        locale, pages = asc_app.custom_pages_plan()
        words = offered if offered is not None else [w for p in pages for w in p["keywords"]] + ["0050"]

        def fake(method, path, body=None):
            p = path.split("?")[0]
            calls.append((method, p, body))
            if p == "apps":
                return {"data": [{"id": "A1", "attributes": {"bundleId": "tw.test", "name": "存股獸"}}]}
            if p == "apps/A1/appStoreVersions":
                state = "READY_FOR_SALE" if released else "WAITING_FOR_REVIEW"
                return {"data": [{"id": "V1", "attributes": {"versionString": "2.0", "appStoreState": state}}]}
            if p == "apps/A1/searchKeywords":
                return {"data": [{"type": "appKeywords", "id": w} for w in words]}
            if p == "apps/A1/appCustomProductPages":
                return {"data": [{"id": f"P-{n}", "attributes": {"name": n, "visible": False}} for n in existing]}
            if method == "POST" and p == "appCustomProductPages":
                return {"data": {"id": "P-" + body["data"]["attributes"]["name"], "attributes": {"name": body["data"]["attributes"]["name"]}}}
            if method == "PATCH" and p.startswith("appCustomProductPages/") and visible_refused:
                raise asc_app.ApiError("App Store Connect PATCH x: HTTP 409. not yet")
            if p.endswith("/appCustomProductPageVersions"):
                return {"data": [{"id": "CV-" + p.split("/")[1], "attributes": {"state": "PREPARE_FOR_SUBMISSION"}}]}
            if p.endswith("/appCustomProductPageLocalizations"):
                return {"data": [{"id": "CL-" + p.split("/")[1], "attributes": {"locale": locale, "promotionalText": ""}}]}
            if p.endswith("/appScreenshotSets") and method == "GET":
                return {"data": []}
            if method == "POST" and p == "appScreenshotSets":
                return {"data": {"id": "S-" + str(len(calls)), "attributes": {}}}
            if p.endswith("/appScreenshots") and method == "GET":
                return {"data": []}
            if method == "POST" and p == "appScreenshots":
                return {"data": {"id": "N" + body["data"]["attributes"]["fileName"], "attributes": {"uploadOperations": []}}}
            if method == "GET" and p.startswith("appScreenshots/"):
                return {"data": {"attributes": {"assetDeliveryState": {"state": "COMPLETE"}}}}
            if p.endswith("/relationships/searchKeywords") and method == "GET":
                return {"data": [{"type": "appKeywords", "id": "舊字"}]}
            if p == "reviewSubmissions" and method == "GET":
                return {"data": []}
            if p == "reviewSubmissions" and method == "POST":
                return {"data": {"id": "R1"}}
            return {}

        with tempfile.TemporaryDirectory() as folder:
            names = {n for page in pages for n in page["screenshots"]}
            for sub, size in (("6.9", (1320, 2868)), ("6.3", (1206, 2622))):
                (pathlib.Path(folder) / sub).mkdir()
                for name in names:
                    (pathlib.Path(folder) / sub / name).write_bytes(png(*size))
            with mock.patch.dict(os.environ, {"ETF_BUNDLE_ID": "tw.test"}), \
                    mock.patch.object(asc_app, "call", side_effect=fake), \
                    mock.patch.object(asc_app, "send_part", lambda op, data: None), \
                    mock.patch.object(asc_app.time, "sleep", lambda s: None), \
                    contextlib.redirect_stdout(io.StringIO()):
                asc_app.custom_pages(folder, dry_run)
        return calls, pages

    def test_the_file_has_three_pages_with_unique_keywords(self):
        _, pages = asc_app.custom_pages_plan()
        self.assertEqual(len(pages), 3)
        keywords = pathlib.Path(asc_app.CUSTOM_PAGES_FILE).with_name("keywords.txt").read_text(encoding="utf-8").strip().split(",")
        for page in pages:
            self.assertLessEqual(set(page["keywords"]), set(keywords), page["name"])

    def test_nothing_before_a_version_is_live(self):
        calls = []
        with self.assertRaises(asc_app.Unfinished):
            calls, _ = self.run_pages(released=False)
        self.assertFalse([c for c in calls if c[0] != "GET"])

    def test_dry_run_writes_nothing(self):
        calls, _ = self.run_pages(dry_run=True)
        self.assertFalse([c for c in calls if c[0] != "GET"])

    def test_a_keyword_the_live_version_lacks_stops_before_writing(self):
        with self.assertRaises(asc_app.ApiError):
            self.run_pages(offered=["遊戲"])

    def test_pages_are_made_filled_keyworded_and_submitted(self):
        calls, pages = self.run_pages()
        made = [c[2]["data"]["attributes"]["name"] for c in calls if c[0] == "POST" and c[1] == "appCustomProductPages"]
        self.assertEqual(made, [p["name"] for p in pages])
        first = pages[0]
        shots = [c[2]["data"]["attributes"]["fileName"] for c in calls if c[0] == "POST" and c[1] == "appScreenshots"]
        self.assertEqual(shots[:len(first["screenshots"])], first["screenshots"])
        added = [c for c in calls if c[0] == "POST" and c[1] == f"appCustomProductPageLocalizations/CL-CV-P-{first['name']}/relationships/searchKeywords"]
        self.assertEqual([d["id"] for d in added[0][2]["data"]], first["keywords"])
        removed = [c for c in calls if c[0] == "DELETE" and c[1].endswith("/relationships/searchKeywords")]
        self.assertEqual(removed[0][2]["data"], [{"type": "appKeywords", "id": "舊字"}])
        items = [c for c in calls if c[0] == "POST" and c[1] == "reviewSubmissionItems"]
        self.assertEqual(len(items), 3)
        self.assertIn(("PATCH", "reviewSubmissions/R1", {"data": {"type": "reviewSubmissions", "id": "R1",
                                                               "attributes": {"submitted": True}}}), calls)

    def test_an_existing_page_is_not_made_twice_and_visibility_refusal_is_a_warning(self):
        calls, pages = self.run_pages(existing=[pages_name for pages_name in ("領息",)], visible_refused=True)
        made = [c[2]["data"]["attributes"]["name"] for c in calls if c[0] == "POST" and c[1] == "appCustomProductPages"]
        self.assertNotIn("領息", made)
        self.assertEqual(len(made), 2)

    def test_two_pages_sharing_a_keyword_is_refused(self):
        with tempfile.TemporaryDirectory() as folder:
            path = pathlib.Path(folder) / "x.json"
            path.write_text(json.dumps({"locale": "zh-Hant", "pages": [
                {"name": "a", "keywords": ["遊戲"], "promotionalText": "", "screenshots": ["1.png"]},
                {"name": "b", "keywords": ["遊戲"], "promotionalText": "", "screenshots": ["1.png"]}]}), encoding="utf-8")
            with self.assertRaises(asc_app.ApiError):
                asc_app.custom_pages_plan(path)


if __name__ == "__main__":
    unittest.main()
