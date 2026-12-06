"""App Store Connect chores with the same API key as the TestFlight upload (see asc_signing.py for the token).

rename <name>: sets the app's name on every editable App Information localization.
subtitle <text>: sets the subtitle (at most 30 characters) the same way; the 1.0 text is in marketing/listing/subtitle.txt.
testflight [build]: waits for that build (default: the newest) to appear and finish processing, then makes sure every
internal TestFlight group has it. A just-uploaded build takes a few minutes to show up at all, so name it.
subscription [review.png]: the 會員＋AI subscription (tw.sonia.etftogo.member.ai.monthly) in 口袋會員's group, as
Backend/supabase/PRODUCTION_CHECKLIST.md §I step 5 describes it: ranked above 口袋會員, NT$390 in Taiwan and Apple's
equalized prices wherever 口袋會員 is sold, the same territories, a localization for each of 口袋會員's languages, the
review note and, when a picture of the 會員＋AI plan is given, the review screenshot. What is missing is added. Nothing
is deleted or submitted for review; in the subscriptions already there only the group level is changed, to put
會員＋AI above 口袋會員, and 會員＋AI's own territories are only ever added to. It can run again at any time. A run
that leaves something for the owner to do (listed as warnings) ends with exit 1.

Environment: ASC_KEY_ID, ASC_ISSUER_ID, ETF_BUNDLE_ID, RUNNER_TEMP (the key in $RUNNER_TEMP/etf-signing/AuthKey.p8).
`subscription` also uses Pillow when the screenshot has an alpha channel.
"""
import base64
import hashlib
import http.client
import io
import json
import os
import pathlib
import re
import ssl
import struct
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from decimal import Decimal, InvalidOperation

from asc_signing import ApiError, call

# A connection that broke or timed out, as urllib and http.client raise it (HTTP error answers are ApiError).
NETWORK_ERRORS = (urllib.error.URLError, TimeoutError, ConnectionError, http.client.HTTPException, ssl.SSLError)


def app_id() -> str:
    bundle = os.environ["ETF_BUNDLE_ID"]
    apps = [a for a in call("GET", "apps?filter[bundleId]=" + urllib.parse.quote(bundle))["data"] if a["attributes"]["bundleId"] == bundle]
    if not apps:
        raise ApiError(f"App Store Connect 沒有 Bundle ID 為 {bundle} 的 App。")
    print(f"App: {apps[0]['attributes']['name']} ({apps[0]['id']})")
    return apps[0]["id"]


def set_app_info(field: str, value: str) -> None:
    """Sets one App Information field (`name` or `subtitle`) on every localization App Store Connect lets change; a
    locked one (an app version under review or live) is reported and left as it is."""
    app = app_id()
    changed = 0
    for info in call("GET", f"apps/{app}/appInfos")["data"]:
        state = info["attributes"].get("state") or info["attributes"].get("appStoreState")
        for loc in call("GET", f"appInfos/{info['id']}/appInfoLocalizations")["data"]:
            old = loc["attributes"].get(field)
            if old == value:
                print(f"{loc['attributes']['locale']} ({state}): {field} already {value}")
                continue
            try:
                call("PATCH", f"appInfoLocalizations/{loc['id']}", {"data": {"type": "appInfoLocalizations", "id": loc["id"], "attributes": {field: value}}})
                print(f"{loc['attributes']['locale']} ({state}): {field} {old} -> {value}")
                changed += 1
            except ApiError as error:
                print(f"::warning::{loc['attributes']['locale']} ({state}) {field} not changed: {error}")
    print(f"Changed the {field} on {changed} localization(s).")


def rename(name: str) -> None:
    set_app_info("name", name)


def subtitle(text: str) -> None:
    # App Store Connect refuses a longer one; say so before calling it, in the words the person reads.
    if not text.strip() or len(text) > 30:
        raise ApiError(f"副標題要 1 到 30 個字（現在 {len(text)} 個字）。")
    set_app_info("subtitle", text)


def testflight(version: str = "") -> None:
    app = app_id()
    deadline = time.time() + 45 * 60
    while True:
        query = f"builds?filter[app]={app}&sort=-uploadedDate&limit=1" + (f"&filter[version]={urllib.parse.quote(version)}" if version else "")
        builds = call("GET", query)["data"]
        if not builds:
            if version and time.time() < deadline:
                print(f"Build {version}: not listed yet")
                time.sleep(60)
                continue
            raise ApiError(f"找不到組建 {version or ''}。".replace(" 。", "。"))
        build = builds[0]
        state = build["attributes"]["processingState"]
        print(f"Build {build['attributes']['version']}: {state}")
        if state == "VALID":
            break
        if state in ("FAILED", "INVALID"):
            raise ApiError(f"組建 {build['attributes']['version']} 處理失敗（{state}），請查看 App Store Connect 的電子郵件。")
        if time.time() > deadline:
            raise ApiError("等了 45 分鐘組建仍在處理中，請稍後在 TestFlight 查看。")
        time.sleep(60)
    for group in call("GET", f"betaGroups?filter[app]={app}&limit=50")["data"]:
        attrs = group["attributes"]
        if not attrs.get("isInternalGroup"):
            continue
        if attrs.get("hasAccessToAllBuilds"):
            print(f"Internal group {attrs['name']}: gets every build automatically.")
            continue
        call("POST", f"betaGroups/{group['id']}/relationships/builds", {"data": [{"type": "builds", "id": build["id"]}]})
        print(f"Internal group {attrs['name']}: build {build['attributes']['version']} added.")
    print(f"Build {build['attributes']['version']} is ready in TestFlight.")


def certificates() -> None:
    """The team's distribution certificates and where each came from, read only: the request a certificate was made
    from names its maker (this workflow's temporary ones say ETFToGo TestFlight); one without a request was made by
    Apple (cloud-managed) or by Xcode."""
    import base64
    from cryptography import x509
    for c in call("GET", "certificates?limit=200")["data"]:
        a = c["attributes"]
        if a.get("certificateType") not in ("DISTRIBUTION", "IOS_DISTRIBUTION"):
            continue
        maker = "no request on file"
        csr = a.get("csrContent")
        if csr:
            try:
                text = csr if "BEGIN" in csr else f"-----BEGIN CERTIFICATE REQUEST-----\n{csr}\n-----END CERTIFICATE REQUEST-----\n"
                maker = "request from " + x509.load_pem_x509_csr(text.encode()).subject.rfc4514_string()
            except Exception as error:
                maker = f"request unreadable ({type(error).__name__})"
        issued = ""
        if a.get("certificateContent"):
            cert = x509.load_der_x509_certificate(base64.b64decode(a["certificateContent"]))
            issued = f"issued {cert.not_valid_before_utc:%Y-%m-%d %H:%M} UTC · subject {cert.subject.rfc4514_string()}"
        print(f"{a.get('certificateType')} · name {a.get('name')} · {issued} · expires {a.get('expirationDate', '')[:10]} · {maker}")


# subscription: 會員＋AI beside 口袋會員 (PRODUCTION_CHECKLIST.md §I step 5).

POCKET_PRODUCT = "tw.sonia.etftogo.member.pocket.monthly"
AI_PRODUCT = "tw.sonia.etftogo.member.ai.monthly"
AI_REFERENCE_NAME = "會員＋AI 月費"
AI_TAIWAN_PRICE = Decimal(390)
AI_REVIEW_NOTE = "AI 回覆由 Anthropic 的模型產生，只在使用者按送出時傳送畫面上列出的資料，內容僅供參考，不構成投資建議。"
V2 = "https://api.appstoreconnect.apple.com/v2/"
# App Store Connect Help (In-App Purchase information): a display name of 2 to 30 characters, a description of at most
# 45, review notes of at most 4000. Checked before anything is sent, so a text that is too long costs nothing.
NAME_LENGTH, DESCRIPTION_LENGTH, REVIEW_NOTE_LENGTH = (2, 30), 45, 4000
# Display name and description per language. The seven tools go by the app's own names (問口袋、組合體檢、配息白話解讀、
# 口袋戰報、說明書重點、集保 PDF 匯入、語音記帳), two of them shortened: all seven in full do not fit in 45.
AI_TEXTS = {
    "zh-Hant": ("會員＋AI", "口袋會員全部＋AI：問口袋、組合體檢、配息解讀、口袋戰報、說明書重點、集保匯入、語音記帳"),
    "zh-Hans": ("会员＋AI", "口袋会员全部＋AI：问口袋、组合体检、配息解读、口袋战报、说明书重点、集保导入、语音记账"),
}
# English and Japanese call 口袋會員 by its own display name in that language ({pocket}), so the two plans read alike:
# the first wording that fits is used, with the fallback name when 口袋會員's own is too long.
AI_TEMPLATES = {
    "en": ("Member + AI", ("Everything in {pocket}, plus 7 AI tools", "All of {pocket}, plus 7 AI tools"), "Pocket Member"),
    "ja": ("メンバー＋AI", ("{pocket}の全機能に、AIツール7種をプラス", "{pocket}の全機能＋AIツール7種"), "ポケット会員"),
}
# A review screenshot may be any iPhone screenshot size the App Store takes (portrait; landscape is the pair swapped).
REVIEW_SIZES = {(1320, 2868), (1290, 2796), (1260, 2736), (1284, 2778), (1242, 2688), (1206, 2622), (1179, 2556),
                (1170, 2532), (1125, 2436), (1080, 2340), (1242, 2208), (750, 1334), (640, 1136), (640, 1096),
                (640, 960), (640, 920)}
STATES = {"MISSING_METADATA": "資料還不齊", "READY_TO_SUBMIT": "資料齊了，等下一個 App 版本一起送審",
          "WAITING_FOR_REVIEW": "等待審查", "IN_REVIEW": "審查中", "DEVELOPER_ACTION_NEEDED": "要處理，請看 App Store Connect",
          "PENDING_BINARY_APPROVAL": "等 App 版本審核通過", "APPROVED": "已核准", "DEVELOPER_REMOVED_FROM_SALE": "已自行下架",
          "REMOVED_FROM_SALE": "已下架", "REJECTED": "被退回"}
# The answers that say an endpoint itself is not there. Only these send a write to the deprecated endpoint: any other
# refusal (409, 422, 429...) is about the data or the moment, and a second write another way would not fix it.
NOT_THERE = (404, 405, 410)
# App Store Connect Help: once uploaded, a review screenshot "can be updated but not removed" there.
REPLACE_SHOT = "請到 App Store Connect › 會員＋AI › 審查資訊換一張（那裡只能換，不能刪）"
NO_PICTURE = ("審查截圖：還沒有會員＋AI 方案卡的截圖，請在 App Store Connect › 會員＋AI › 審查資訊上傳一張。CI 拍的 "
              "store-member.png 只有免費和口袋會員（NT$120）兩張卡，不能拿來當會員＋AI 的審查截圖。")


class Unfinished(ApiError):
    """The run did what it could; what is left for the owner is listed in the warnings above."""


def status(error: Exception) -> int | None:
    """The HTTP status an ApiError names (call() writes it as "HTTP <code>")."""
    found = re.search(r"HTTP (\d{3})", str(error))
    return int(found.group(1)) if found else None


def listing(path: str) -> tuple[list, list]:
    """Every item of a list and everything it included, page after page. Territories and equalized prices run to
    about 175 each; Apple hands back `links.next` as a whole address, which call() takes as it is."""
    data, included, seen = [], [], set()
    while path and path not in seen:
        seen.add(path)
        page = call("GET", path)
        data += page.get("data") or []
        included += page.get("included") or []
        path = (page.get("links") or {}).get("next")
    return data, included


def related(item: dict, name: str) -> str | None:
    """The id one of an item's relationships points to, when the answer carries it."""
    data = ((item.get("relationships") or {}).get(name) or {}).get("data")
    return data.get("id") if isinstance(data, dict) else None


def point_territory(point_id: str | None) -> str | None:
    """A price point's territory read from its id, for an answer that leaves out the relationship: the id is base64
    JSON {"s": subscription, "t": territory, "p": point}."""
    if not point_id:
        return None
    try:
        decoded = json.loads(base64.urlsafe_b64decode(point_id + "=" * (-len(point_id) % 4)))
    except ValueError:
        return None
    return decoded.get("t") if isinstance(decoded, dict) else None


def customer_price(point: dict) -> Decimal | None:
    """A price point's customer price as a number (Apple sends a string such as "390.0")."""
    try:
        return Decimal(str(point["attributes"]["customerPrice"]))
    except (KeyError, TypeError, InvalidOperation):
        return None


def check_texts(locale: str, name: str, description: str) -> None:
    if not NAME_LENGTH[0] <= len(name) <= NAME_LENGTH[1]:
        raise ApiError(f"{locale} 的顯示名稱要 {NAME_LENGTH[0]} 到 {NAME_LENGTH[1]} 個字（「{name}」是 {len(name)} 個字）。")
    if not description.strip() or len(description) > DESCRIPTION_LENGTH:
        raise ApiError(f"{locale} 的描述要 1 到 {DESCRIPTION_LENGTH} 個字（現在 {len(description)} 個字）。")


def texts_for(locale: str, pocket_name: str | None) -> tuple[str, str] | None:
    """(display name, description) of 會員＋AI in one of 口袋會員's languages; None for a language with no wording here."""
    for prefix, texts in AI_TEXTS.items():
        if locale == prefix or locale.startswith(prefix + "-"):
            return texts
    if locale.split("-")[0] not in AI_TEMPLATES:
        return None
    name, wordings, fallback = AI_TEMPLATES[locale.split("-")[0]]
    for pocket in [p for p in (pocket_name, fallback) if p]:
        for wording in wordings:
            if len(wording.format(pocket=pocket)) <= DESCRIPTION_LENGTH:
                return name, wording.format(pocket=pocket)
    return None


def png_has_alpha(data: bytes) -> bool:
    """Colour type 4 or 6 (grey or colour with alpha), or a tRNS chunk before the image data."""
    if data[25] in (4, 6):
        return True
    position = 8
    while position + 8 <= len(data):
        length, kind = struct.unpack(">I4s", data[position:position + 8])
        if kind == b"tRNS":
            return True
        if kind == b"IDAT":
            return False
        position += 12 + length
    return False


def review_png(path: str) -> bytes:
    """The review screenshot as App Store Connect takes it: a PNG at an iPhone screenshot size, without an alpha
    channel. The simulator's pictures carry one and Apple refuses images with transparency, so it is laid on white."""
    try:
        data = pathlib.Path(path).read_bytes()
    except OSError:
        raise ApiError(f"找不到審查截圖 {path}。") from None
    if len(data) < 33 or data[:8] != b"\x89PNG\r\n\x1a\n" or data[12:16] != b"IHDR":
        raise ApiError(f"審查截圖 {path} 不是 PNG 檔。")
    size = struct.unpack(">II", data[16:24])
    if size not in REVIEW_SIZES and size[::-1] not in REVIEW_SIZES:
        raise ApiError(f"審查截圖是 {size[0]}×{size[1]}，不是 App Store 收的 iPhone 截圖尺寸（例如 1206×2622、1320×2868）。")
    if png_has_alpha(data):
        try:
            from PIL import Image
        except ImportError:
            raise ApiError("審查截圖有透明通道，要先裝 Pillow（pip install pillow）才能轉成 App Store Connect 收的樣子。") from None
        with Image.open(io.BytesIO(data)) as image:
            flat = Image.alpha_composite(Image.new("RGBA", image.size, "white"), image.convert("RGBA")).convert("RGB")
        out = io.BytesIO()
        flat.save(out, "PNG")
        data = out.getvalue()
    return data


def send_part(operation: dict, data: bytes) -> None:
    """One upload operation as App Store Connect hands it out: its method, address, headers and byte range. Not
    through call(): the address is already signed and short-lived, and the API token must not go to Apple's storage."""
    if not operation.get("url", "").startswith("https://"):
        raise ApiError("App Store Connect 給的上傳網址不是 https，停下來不傳。")
    part = data[operation["offset"]:operation["offset"] + operation["length"]]
    headers = {h["name"]: h["value"] for h in operation.get("requestHeaders") or []}
    request = urllib.request.Request(operation["url"], method=operation.get("method") or "PUT", data=part, headers=headers)
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            response.read()
    except NETWORK_ERRORS as error:  # HTTPError is a URLError: a refused part lands here too
        raise ApiError(f"上傳審查截圖失敗：{error}") from None


def find_group(app: str) -> tuple[dict, dict, dict | None]:
    """(口袋會員's group, 口袋會員, 會員＋AI or None). Only that group: in a group of its own 會員＋AI would be sold beside
    口袋會員 (both at once) instead of as its upgrade, so no group is ever created here."""
    found, elsewhere = None, None
    for group in listing(f"apps/{app}/subscriptionGroups?limit=200")[0]:
        products = {s["attributes"].get("productId"): s for s in listing(f"subscriptionGroups/{group['id']}/subscriptions?limit=200")[0]}
        if POCKET_PRODUCT in products:
            found = (group, products[POCKET_PRODUCT], products.get(AI_PRODUCT))
        elif AI_PRODUCT in products:
            elsewhere = group
    if found is None:
        raise ApiError(f"App Store Connect 找不到口袋會員（{POCKET_PRODUCT}）所在的訂閱群組。會員＋AI 要加在同一個群組，"
                       "所以這裡不建新群組；請確認口袋會員已經建好，而且 ETF_BUNDLE_ID 是正式 App。")
    if elsewhere is not None:
        raise ApiError(f"會員＋AI（{AI_PRODUCT}）已經在另一個群組「{elsewhere['attributes'].get('referenceName')}」裡；"
                       "同一個產品 ID 不能再建，請在 App Store Connect 處理。")
    return found


def ensure_subscription(group: dict, existing: dict | None) -> str:
    """會員＋AI's id: the one already in the group (only an empty review note is filled in), else a new one."""
    if existing:
        attrs = existing["attributes"]
        print(f"會員＋AI（{AI_PRODUCT}）：已經有了，狀態 {attrs.get('state')}，沿用，不改它的設定。")
        if attrs.get("subscriptionPeriod") not in (None, "ONE_MONTH"):
            print(f"::warning::會員＋AI 的期間是 {attrs.get('subscriptionPeriod')}，不是一個月；這裡不改，請在 App Store Connect 確認。")
        if attrs.get("familySharable"):
            print("::warning::會員＋AI 開了家人共享（開了就關不掉）；這裡不改。")
        if (attrs.get("reviewNote") or "").strip():
            print("審查備註：已經有了，不動。")
        else:
            call("PATCH", f"subscriptions/{existing['id']}", {"data": {"type": "subscriptions", "id": existing["id"],
                                                                      "attributes": {"reviewNote": AI_REVIEW_NOTE}}})
            print("審查備註：原本是空的，已補上。")
        return existing["id"]
    created = call("POST", "subscriptions", {"data": {"type": "subscriptions",
        "attributes": {"name": AI_REFERENCE_NAME, "productId": AI_PRODUCT, "subscriptionPeriod": "ONE_MONTH",
                       "familySharable": False, "reviewNote": AI_REVIEW_NOTE},
        "relationships": {"group": {"data": {"type": "subscriptionGroups", "id": group["id"]}}}}})["data"]
    print(f"會員＋AI（{AI_PRODUCT}）：已建立。參考名稱「{AI_REFERENCE_NAME}」，期間一個月，不開家人共享，附審查備註。")
    return created["id"]


def set_level(subscription_id: str, level: int, label: str) -> None:
    call("PATCH", f"subscriptions/{subscription_id}", {"data": {"type": "subscriptions", "id": subscription_id,
                                                                "attributes": {"groupLevel": level}}})
    print(f"等級：{label} 設為第 {level} 級。")


def order_levels(group_id: str, ai_id: str, pocket_id: str) -> None:
    """會員＋AI above 口袋會員 (level 1 is the most service), so moving up takes effect at once and moving down at the
    next renewal. Apple documents neither the level a new subscription gets nor whether setting one moves the others,
    so the levels are read back after each step and checked at the end. Only groupLevel is ever changed."""
    def read() -> tuple[dict, dict]:
        subs = listing(f"subscriptionGroups/{group_id}/subscriptions?limit=200")[0]
        return ({s["id"]: s["attributes"].get("groupLevel") for s in subs},
                {s["id"]: s["attributes"].get("name") or s["attributes"].get("productId") for s in subs})

    before, names = read()
    names.update({ai_id: "會員＋AI", pocket_id: "口袋會員"})
    if None not in (before.get(ai_id), before.get(pocket_id)) and before[ai_id] < before[pocket_id]:
        print(f"等級：會員＋AI 第 {before[ai_id]} 級，在口袋會員（第 {before[pocket_id]} 級）之上，不用改。")
        return
    target = before.get(pocket_id) or 1
    set_level(ai_id, target, "會員＋AI")
    after, _ = read()
    # Taken as a plain number, the others stayed where they were and 口袋會員 now shares 會員＋AI's level: it and every
    # level below move down one, lowest first. Had Apple moved them itself, nothing is left to move.
    level = after.get(ai_id)
    below = [i for i in after if i != ai_id and (before.get(i) or target) >= target]
    if level is not None and any(after[i] is not None and after[i] <= level for i in below):
        for i in sorted((i for i in after if i != ai_id and after[i] is not None and after[i] >= level), key=lambda i: -after[i]):
            set_level(i, after[i] + 1, names[i])
        after, _ = read()
    if None in (after.get(ai_id), after.get(pocket_id)) or after[ai_id] >= after[pocket_id]:
        raise ApiError(f"等級沒有排好：會員＋AI 第 {after.get(ai_id)} 級、口袋會員第 {after.get(pocket_id)} 級。"
                       "請在 App Store Connect 的訂閱群組裡把會員＋AI 排到口袋會員上面。")
    others = [i for i in before if i != ai_id and before[i] is not None and after.get(i) is not None]
    if any((before[a] < before[b]) != (after[a] < after[b]) for a in others for b in others):
        print("::warning::群組裡其他訂閱的先後順序變了，請在 App Store Connect 的訂閱群組裡確認。")
    print("等級：" + "、".join(f"第 {after[i]} 級 {names[i]}" for i in sorted(after, key=lambda i: (after[i] is None, after[i] or 0))))


def availability_of(subscription_id: str) -> tuple[str, str, bool | None, list[str]] | None:
    """(kind, id, available in new territories, territory ids) of a subscription's availability, or None when it has
    none. Kind "plan" is its plan availability (API 4.4; a one-month subscription has one plan, UPFRONT), "old" the
    subscriptionAvailability that API 4.4 deprecated but still answers."""
    try:
        plans = listing(f"subscriptions/{subscription_id}/planAvailabilities?limit=200")[0]
    except ApiError as error:
        print(f"（讀不到新式的上架地區，改讀舊的：{error}）")
        plans = []
    if plans:
        plan = next((p for p in plans if p["attributes"].get("planType") in (None, "UPFRONT")), plans[0])
        territories = listing(f"subscriptionPlanAvailabilities/{plan['id']}/availableTerritories?limit=200")[0]
        return "plan", plan["id"], plan["attributes"].get("availableInNewTerritories"), [t["id"] for t in territories]
    try:
        old = call("GET", f"subscriptions/{subscription_id}/subscriptionAvailability").get("data")
    except ApiError as error:
        if status(error) == 404:
            return None
        raise
    if not old:
        return None
    territories = listing(f"subscriptionAvailabilities/{old['id']}/availableTerritories?limit=200")[0]
    return "old", old["id"], old["attributes"].get("availableInNewTerritories"), [t["id"] for t in territories]


def create_availability(ai_id: str, new_territories: bool, territories: list[str]) -> None:
    """會員＋AI's plan availability; the deprecated subscriptionAvailability only where the plan endpoint itself is
    missing (both take availableInNewTerritories as a boolean; the old request requires it)."""
    relationships = {"subscription": {"data": {"type": "subscriptions", "id": ai_id}},
                     "availableTerritories": {"data": [{"type": "territories", "id": t} for t in territories]}}
    try:
        call("POST", "subscriptionPlanAvailabilities", {"data": {"type": "subscriptionPlanAvailabilities",
             "attributes": {"planType": "UPFRONT", "availableInNewTerritories": new_territories},
             "relationships": relationships}})
        return
    except ApiError as first:
        if status(first) not in NOT_THERE:
            raise
        print(f"（App Store Connect 沒有新式的上架地區（{first}），改用舊的方式。）")
        try:
            call("POST", "subscriptionAvailabilities", {"data": {"type": "subscriptionAvailabilities",
                 "attributes": {"availableInNewTerritories": new_territories}, "relationships": relationships}})
        except ApiError as second:
            raise ApiError(f"設定上架地區失敗：{first}／舊的方式也不行：{second}") from None


def complete_availability(ai: tuple, territories: list[str], missing: list) -> list[str]:
    """會員＋AI's own availability, with 口袋會員's territories it lacks added (never one taken away)."""
    kind, availability_id, _, have = ai
    lacking = [t for t in territories if t not in set(have)]
    if not lacking:
        print(f"上架地區：會員＋AI 已經有口袋會員的 {len(territories)} 個地區，不動。")
        return have
    where = f"（App Store Connect › 會員＋AI › 上架地區）：{'、'.join(lacking)}"
    if kind != "plan":
        missing.append(f"會員＋AI 用的是舊式的上架地區，這裡不改；請自己加上口袋會員有、它沒有的地區{where}。")
        return have
    try:
        # The relationship is replaced as a whole: what 會員＋AI has, read just now, plus what it lacks.
        call("PATCH", f"subscriptionPlanAvailabilities/{availability_id}/relationships/availableTerritories",
             {"data": [{"type": "territories", "id": t} for t in have + lacking]})
    except ApiError as error:
        print(f"::warning::{error}")
        missing.append(f"會員＋AI 補不上這些口袋會員有上架的地區，請自己加{where}。")
        return have
    print(f"上架地區：會員＋AI 原本有 {len(have)} 個地區，補上口袋會員有、它沒有的 {len(lacking)} 個：{'、'.join(lacking)}。")
    return have + lacking


def ensure_availability(ai_id: str, pocket_id: str, missing: list) -> list[str]:
    """會員＋AI's territories: 口袋會員's, set when it has none and added to when it lacks some. Before the prices: a
    price in a territory the subscription is not available in is refused (UNSUPPORTED_TERRITORY)."""
    pocket = availability_of(pocket_id)
    if pocket is None or not pocket[3]:
        raise ApiError("口袋會員沒有設定上架地區，沒有可以照抄的；請先在 App Store Connect 設好口袋會員的上架地區。")
    _, _, new_territories, territories = pocket
    ai = availability_of(ai_id)
    if ai is None:
        try:
            create_availability(ai_id, bool(new_territories), territories)
            print(f"上架地區：照口袋會員設定 {len(territories)} 個地區，App Store 之後新開的地區{'會' if new_territories else '不會'}自動上架。")
            return territories
        except ApiError as error:
            # 409 is also what an availability that appeared meanwhile gets: that one is read and completed instead.
            if status(error) != 409 or (ai := availability_of(ai_id)) is None:
                raise
            print("上架地區：App Store Connect 說會員＋AI 已經有上架地區了，改成補齊它。")
    return complete_availability(ai, territories, missing)


def priced_territories(ai_id: str, territory: str = "") -> set:
    query = f"&filter[territory]={territory}" if territory else ""
    prices = listing(f"subscriptions/{ai_id}/prices?limit=200&include=territory,subscriptionPricePoint{query}")[0]
    return {related(p, "territory") or point_territory(related(p, "subscriptionPricePoint")) for p in prices}


def by_territory(rows: list) -> dict[str, str]:
    """{territory: price point id} of a list of price points (the first one of each territory)."""
    found = {}
    for row in rows:
        territory = related(row, "territory") or point_territory(row["id"])
        if territory:
            found.setdefault(territory, row["id"])
    return found


def equalized_points(taiwan_id: str) -> dict[str, str]:
    """{territory: price point id} equal to NT$390 elsewhere. Apple's guide (Configuring subscription prices across
    territories) reuses the adjusted equalizations, which follow each territory's local pricing rules where the plain
    conversion would break one; the plain equalizations fill in any territory those leave out."""
    plain = by_territory(listing(f"subscriptionPricePoints/{taiwan_id}/equalizations?limit=8000&include=territory")[0])
    try:
        adjusted = by_territory(listing(f"subscriptionPricePoints/{taiwan_id}/adjustedEqualizations?filter[planType]=UPFRONT"
                                        f"&filter[upfrontPricePointId]={taiwan_id}&limit=8000&include=territory")[0])
    except ApiError as error:
        print(f"（讀不到調整後的等值價，只用一般的等值價：{error}）")
        adjusted = {}
    differ = sorted(t for t in adjusted if t in plain and plain[t] != adjusted[t])
    if differ:
        print(f"價格：這些地區照當地的訂價規則用調整後的等值價：{'、'.join(differ)}。")
    return {**plain, **adjusted}


def ensure_prices(ai_id: str, territories: list[str], missing: list) -> None:
    """NT$390 in Taiwan and, in every other territory, the price point Apple equalizes to it; only where 會員＋AI has
    no price yet. A price cannot be edited, only replaced, and this never replaces one. Taiwan goes first; a territory
    App Store Connect refuses is listed for the owner and the others go on."""
    if not territories:
        missing.append("會員＋AI 沒有任何上架地區，所以一個價格也沒有設。")
        return
    priced = priced_territories(ai_id)
    wanted = sorted((t for t in territories if t not in priced), key=lambda t: t != "TWN")
    if not wanted:
        print(f"價格：{len(territories)} 個上架地區都有價格了，不動。")
        return
    # Price point ids belong to one subscription, so they are read with 會員＋AI's own id; Apple asks for the territory
    # filter on every such request.
    points = listing(f"subscriptions/{ai_id}/pricePoints?filter[territory]=TWN&limit=8000")[0]
    taiwan = next((p for p in points if customer_price(p) == AI_TAIWAN_PRICE), None)
    if taiwan is None:
        prices = {customer_price(p) for p in points} - {None}
        near = sorted(sorted(prices, key=lambda c: abs(c - AI_TAIWAN_PRICE))[:4])
        raise ApiError(f"台灣的價格表裡沒有 NT${AI_TAIWAN_PRICE} 這個價位；最接近的是 "
                       f"{'、'.join(f'NT${c.normalize():f}' for c in near) or '（讀不到任何價位）'}。"
                       "請決定價格，改 asc_app.py 的 AI_TAIWAN_PRICE 再跑。")
    point_for = {**equalized_points(taiwan["id"]), "TWN": taiwan["id"]}
    done, none, refused = [], [], []
    for territory in wanted:
        if territory not in point_for:
            none.append(territory)
            continue
        try:
            call("POST", "subscriptionPrices", {"data": {"type": "subscriptionPrices",
                "attributes": {"startDate": None, "planType": "UPFRONT"},
                "relationships": {"subscription": {"data": {"type": "subscriptions", "id": ai_id}},
                                  "subscriptionPricePoint": {"data": {"type": "subscriptionPricePoints", "id": point_for[territory]}},
                                  "territory": {"data": {"type": "territories", "id": territory}}}}})
        except ApiError as error:
            if status(error) in (401, 403):  # the key itself: every other territory would be refused the same way
                raise
            # 409 is also what a price already waiting in that territory gets: only that is let pass.
            if status(error) == 409 and territory in priced_territories(ai_id, territory):
                print(f"價格：{territory} 已經有一個排定的價格，不動。")
                continue
            print(f"::warning::價格：{territory} 沒有設成：{error}")
            refused.append(territory)
            continue
        done.append(territory)
    if "TWN" in done:
        print(f"價格：台灣 NT${AI_TAIWAN_PRICE} 已設定。")
    others = [t for t in done if t != "TWN"]
    if others:
        print(f"價格：另外 {len(others)} 個地區照 NT${AI_TAIWAN_PRICE} 的等值價設定：{'、'.join(others)}。")
    kept = [t for t in territories if t in priced]
    if kept:
        print(f"價格：{len(kept)} 個地區原本就有價格，不動。")
    if "TWN" not in territories:
        missing.append("台灣（TWN）不在會員＋AI 的上架地區裡，所以沒有 NT$390 的價格。")
    if none:
        missing.append(f"這些地區沒有對應 NT${AI_TAIWAN_PRICE} 的等值價位，請在 App Store Connect 手動訂價：{'、'.join(none)}。")
    if refused:
        missing.append(f"這些地區的價格 App Store Connect 不收（原因在上面的警告），請在 App Store Connect 手動訂價：{'、'.join(refused)}。")


def versions_of(subscription_id: str) -> list | None:
    """A subscription's versions (API 4.4.1: the draft that holds its localizations), or None where the API has none."""
    try:
        return listing(f"subscriptions/{subscription_id}/versions?limit=200")[0]
    except ApiError as error:
        if status(error) not in NOT_THERE:
            raise
        print(f"（App Store Connect 沒有訂閱版本，改用舊的本地化：{error}）")
        return None


def localizations_of(subscription_id: str, versions: list | None) -> dict[str, tuple[dict, str]]:
    """{locale: (localization, "v2" or "v1")}: the versions' localizations and the older per-subscription list
    (deprecated in API 4.4.1, still answering), so whichever way an earlier run added one, it is found."""
    found = {}
    try:
        for loc in listing(f"subscriptions/{subscription_id}/subscriptionLocalizations?limit=200")[0]:
            found[loc["attributes"].get("locale")] = (loc, "v1")
    except ApiError:
        pass
    for version in versions or []:
        for loc in listing(f"subscriptionVersions/{version['id']}/localizations?limit=200")[0]:
            found[loc["attributes"].get("locale")] = (loc, "v2")
    return found


def writable_version(ai_id: str, versions: list | None) -> tuple[str | None, bool]:
    """(version id, whether localizations can be added): the draft version new localizations go in, created when
    會員＋AI has none; (None, True) where the API has no versions and the older per-subscription way is used."""
    if versions is None:
        return None, True
    for version in versions:
        if version["attributes"].get("state") in (None, "PREPARE_FOR_SUBMISSION"):
            return version["id"], True
    if versions:
        print(f"本地化：會員＋AI 的版本是 {'、'.join(str(v['attributes'].get('state')) for v in versions)}，現在不能加。")
        return None, False
    try:
        created = call("POST", "subscriptionVersions", {"data": {"type": "subscriptionVersions",
            "relationships": {"subscription": {"data": {"type": "subscriptions", "id": ai_id}}}}})["data"]
    except ApiError as error:
        if status(error) == 409:  # one appeared meanwhile (Apple may add the first itself): use it
            for version in versions_of(ai_id) or []:
                if version["attributes"].get("state") in (None, "PREPARE_FOR_SUBMISSION"):
                    return version["id"], True
        if status(error) not in NOT_THERE:
            raise
        print(f"（App Store Connect 沒有建訂閱版本的方式，改用舊的本地化：{error}）")
        return None, True
    print("本地化：幫會員＋AI 建了第一個版本（本地化放在版本裡）。")
    return created["id"], True


def post_localization(ai_id: str, version_id: str | None, attributes: dict) -> str:
    """Where the localization went: "v2" on the version, or "v1", the deprecated way on the subscription itself, only
    where there is no version or the v2 endpoint itself is missing. A v2 refusal of the data (409, 422) is raised as
    it is: added the old way beside the version, it would not be in the draft that goes to review."""
    if version_id:
        try:
            call("POST", V2 + "subscriptionLocalizations", {"data": {"type": "subscriptionLocalizations", "attributes": attributes,
                 "relationships": {"version": {"data": {"type": "subscriptionVersions", "id": version_id}}}}})
            return "v2"
        except ApiError as error:
            if status(error) not in NOT_THERE:
                raise
            print(f"（App Store Connect 沒有 v2 的本地化，改用 v1 舊方式：{error}）")
    call("POST", "subscriptionLocalizations", {"data": {"type": "subscriptionLocalizations", "attributes": attributes,
         "relationships": {"subscription": {"data": {"type": "subscriptions", "id": ai_id}}}}})
    return "v1"


def ensure_localizations(ai_id: str, pocket_id: str, missing: list) -> None:
    """One localization for each of 口袋會員's languages. One already there is never rewritten: only a display name or
    description it left empty is filled in."""
    pocket = localizations_of(pocket_id, versions_of(pocket_id))
    if not pocket:
        print("本地化：讀不到口袋會員有哪些語言，只加繁體中文。")
        pocket = {"zh-Hant": ({"attributes": {}}, "")}
    wanted = []
    for locale in sorted(pocket):
        texts = texts_for(locale, pocket[locale][0]["attributes"].get("name"))
        if texts is None:
            missing.append(f"{locale}：口袋會員有這個語言，這裡沒有會員＋AI 的寫法，請在 App Store Connect 自己加。")
            continue
        check_texts(locale, *texts)
        wanted.append((locale, *texts))
    versions = versions_of(ai_id)
    have = localizations_of(ai_id, versions)
    version_id, writable = writable_version(ai_id, versions) if any(w[0] not in have for w in wanted) else (None, True)
    for locale, name, description in wanted:
        if locale in have:
            loc, source = have[locale]
            fill = {k: v for k, v in (("name", name), ("description", description)) if not (loc["attributes"].get(k) or "").strip()}
            if not fill:
                print(f"本地化 {locale}：已經有了（「{loc['attributes'].get('name')}」），不動。")
                continue
            path = f"subscriptionLocalizations/{loc['id']}"
            call("PATCH", V2 + path if source == "v2" else path,
                 {"data": {"type": "subscriptionLocalizations", "id": loc["id"], "attributes": fill}})
            print(f"本地化 {locale}：補上原本空著的{'和'.join({'name': '顯示名稱', 'description': '描述'}[k] for k in fill)}。")
            continue
        if not writable:
            missing.append(f"{locale}：會員＋AI 的版本現在不能改，這個語言還沒加。")
            continue
        attributes = {"locale": locale, "name": name, "description": description}
        try:
            where = post_localization(ai_id, version_id, attributes)
        except ApiError as error:
            # Apple turns away "special characters" in a display name; the full-width ＋ may count as one.
            if "＋" not in name + description or status(error) not in (409, 422):
                raise
            attributes = {k: v.replace("＋", "+") for k, v in attributes.items()}
            where = post_localization(ai_id, version_id, attributes)
            print(f"::notice::{locale} 的全形「＋」被 App Store Connect 退回，改用半形「+」。")
        print(f"本地化 {locale}：已加上「{attributes['name']}」，描述「{attributes['description']}」"
              f"{'（v1 舊方式，加在訂閱本身）' if where == 'v1' else '（v2，加在版本裡）'}。")


def ensure_review_screenshot(ai_id: str, png: bytes | None, file_name: str, missing: list) -> None:
    """The App Review screenshot (still on the subscription, not its version): reserved, uploaded in the parts Apple
    names, then committed with the MD5 of the whole file. One already attached is left as it is; without a picture
    (`png` None) nothing is uploaded and the owner is told to add one."""
    try:
        shot = call("GET", f"subscriptions/{ai_id}/appStoreReviewScreenshot").get("data")
    except ApiError as error:
        if status(error) != 404:
            raise
        shot = None
    if shot:
        attrs = shot["attributes"]
        state = (attrs.get("assetDeliveryState") or {}).get("state")
        print(f"審查截圖：已經有一張（{attrs.get('fileName')}，{state}），不動。")
        if state in ("FAILED", "AWAITING_UPLOAD"):
            missing.append(f"審查截圖 {attrs.get('fileName')} 是 {state}（沒傳完或處理失敗），再跑一次也不會換掉它；{REPLACE_SHOT}。")
        return
    if png is None:
        missing.append(NO_PICTURE)
        return
    reserved = call("POST", "subscriptionAppStoreReviewScreenshots", {"data": {"type": "subscriptionAppStoreReviewScreenshots",
        "attributes": {"fileName": file_name, "fileSize": len(png)},
        "relationships": {"subscription": {"data": {"type": "subscriptions", "id": ai_id}}}}})["data"]
    operations = reserved["attributes"].get("uploadOperations") or []
    if not operations:
        raise ApiError(f"App Store Connect 沒有給審查截圖的上傳位置，那張是空的；{REPLACE_SHOT}。")
    for operation in operations:
        send_part(operation, png)
    call("PATCH", f"subscriptionAppStoreReviewScreenshots/{reserved['id']}", {"data": {
        "type": "subscriptionAppStoreReviewScreenshots", "id": reserved["id"],
        "attributes": {"uploaded": True, "sourceFileChecksum": hashlib.md5(png).hexdigest()}}})
    print(f"審查截圖：{file_name}（{len(png):,} bytes）已上傳，等 App Store Connect 處理。")
    deadline = time.time() + 10 * 60
    while True:
        delivery = call("GET", f"subscriptionAppStoreReviewScreenshots/{reserved['id']}")["data"]["attributes"].get("assetDeliveryState") or {}
        if delivery.get("state") == "COMPLETE":
            print("審查截圖：處理完成。")
            return
        if delivery.get("state") == "FAILED":
            reasons = "; ".join(f"{e.get('code')}: {e.get('description')}" for e in delivery.get("errors") or [])
            raise ApiError(f"App Store Connect 處理審查截圖失敗（{reasons or '沒有說原因'}）；{REPLACE_SHOT}。")
        if time.time() > deadline:
            missing.append("審查截圖還在處理中；過幾分鐘在 App Store Connect 確認。")
            return
        time.sleep(5)


def report(ai_id: str, group_id: str, missing: list) -> None:
    try:
        named = listing(f"subscriptionGroups/{group_id}/subscriptionGroupLocalizations?limit=200")[0]
    except ApiError:
        named = None
    if named == []:
        missing.append("訂閱群組沒有任何語言的顯示名稱（App Store Connect › 訂閱群組 › 本地化），送審前要加。")
    state = call("GET", f"subscriptions/{ai_id}")["data"]["attributes"].get("state")
    print(f"會員＋AI 現在的狀態：{state}（{STATES.get(state, '請看 App Store Connect')}）。剛改的資料最久要一小時才會到沙盒和 TestFlight。")
    print("沒有送審：第一個訂閱要跟下一個 App 版本一起在 App Store Connect 送審。")
    for item in missing:
        print(f"::warning::還沒完成：{item}")
    if missing:
        # Not a green run: the subscription cannot go to review until these are done.
        raise Unfinished(f"會員＋AI 還有 {len(missing)} 項要處理，見上面的警告；其他的都做好了。")
    print("這個指令能做的都做好了。")


def subscription(screenshot: str | None = None) -> None:
    # What can be checked here is checked before App Store Connect is touched.
    png = review_png(screenshot) if screenshot else None
    if len(AI_REVIEW_NOTE) > REVIEW_NOTE_LENGTH:
        raise ApiError(f"審查備註最多 {REVIEW_NOTE_LENGTH} 個字。")
    for locale, (name, description) in AI_TEXTS.items():
        check_texts(locale, name, description)
    group, pocket, ai = find_group(app_id())
    print(f"訂閱群組「{group['attributes'].get('referenceName')}」：口袋會員第 {pocket['attributes'].get('groupLevel')} 級，"
          f"狀態 {pocket['attributes'].get('state')}。")
    missing: list[str] = []
    ai_id = ensure_subscription(group, ai)
    order_levels(group["id"], ai_id, pocket["id"])
    territories = ensure_availability(ai_id, pocket["id"], missing)
    ensure_prices(ai_id, territories, missing)
    ensure_localizations(ai_id, pocket["id"], missing)
    ensure_review_screenshot(ai_id, png, pathlib.Path(screenshot).name if screenshot else "", missing)
    report(ai_id, group["id"], missing)


def main(argv: list[str]) -> int:
    command = argv[1] if len(argv) > 1 else ""
    try:
        if command == "rename" and len(argv) > 2:
            rename(argv[2])
        elif command == "subtitle" and len(argv) > 2:
            subtitle(argv[2])
        elif command == "certificates":
            certificates()
        elif command == "testflight":
            testflight(argv[2] if len(argv) > 2 else "")
        elif command == "subscription":
            subscription(argv[2] if len(argv) > 2 else None)
        else:
            raise SystemExit("usage: asc_app.py rename <name> | subtitle <text> | testflight [build] | certificates"
                             " | subscription [review.png]")
    except ApiError as error:
        print(f"::error::{error}")
        return 1
    except NETWORK_ERRORS as error:
        print(f"::error::連不上 App Store Connect（{error}）；可以再跑一次，已經做好的不會重做。")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
