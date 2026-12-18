"""App Store Connect chores with the same API key as the TestFlight upload (see asc_signing.py for the token).

rename <name>: sets the app's name on every editable App Information localization.
subtitle <text>: sets the subtitle (at most 30 characters) the same way; the 1.0 text is in marketing/listing/subtitle.txt.
testflight [build]: waits for that build (default: the newest) to appear and finish processing, then makes sure every
internal TestFlight group has it. A just-uploaded build takes a few minutes to show up at all, so name it.
subscription [review.png]: the 會員＋AI subscription (tw.sonia.etftogo.member.ai.monthly) in 怪獸會員's group, as
Backend/supabase/PRODUCTION_CHECKLIST.md §I step 5 describes it: ranked above 怪獸會員, NT$390 in Taiwan and Apple's
equalized prices wherever 怪獸會員 is sold, the same territories, a localization for each of 怪獸會員's languages, the
review note and, when a picture of the 會員＋AI plan is given, the review screenshot. What is missing is added. Nothing
is deleted or submitted for review; in the subscriptions already there only the group level is changed, to put
會員＋AI above 怪獸會員, and 會員＋AI's own territories are only ever added to. It can run again at any time. A run
that leaves something for the owner to do (listed as warnings) ends with exit 1.
pocket [review-member-pocket.png]: 怪獸會員（月繳）, made when it was 口袋會員 at NT$120, brought to what the owner
decided on 2026-12-07: its Traditional Chinese display name (and the group's) 怪獸會員, NT$150 a month in Taiwan with
Apple's equalized prices where it is sold, and its review screenshot replaced with the NT$150 one. Run before `yearly`,
which names 怪獸會員（年繳） after it. A second run changes nothing; work left for the owner ends with exit 1.
yearly [ai-yearly.png|-] [pocket-yearly.png|-]: the two 年繳 plans (使用者 2026-12-07,
docs/2026-12-07-membership-pricing.md) in the same group, after `subscription`: 會員＋AI（年繳）
(tw.sonia.etftogo.member.ai.yearly, NT$2,990) and 怪獸會員（年繳）(tw.sonia.etftogo.member.pocket.yearly, NT$1,290),
each a year long, at the level of its monthly plan (so 月繳 ↔ 年繳 is neither an upgrade nor a downgrade), with
怪獸會員's territories, NT$ prices and Apple's equalized ones, a localization for each of 怪獸會員's languages, a
review note and, when given, its review screenshot ("-" for none). The same rules: only what is missing is added,
nothing is deleted or submitted, and work left for the owner ends with exit 1.
intro [--dry-run]: half price for a new subscriber's first month (owner 2026-12-13) on the two monthly plans, 怪獸會員
(tw.sonia.etftogo.member.pocket.monthly, NT$150 → NT$75) and 會員＋AI (tw.sonia.etftogo.member.ai.monthly, NT$390 →
NT$195), as an App Store introductory offer: PAY_AS_YOU_GO, ONE_MONTH, 1 period, no start or end date (starts now, never
ends), one offer per territory where the plan has a price. Taiwan gets the price point at exactly half the decided
price (or, with a warning, the highest one below half), every other priced territory Apple's equalization of that
point. It first prints each plan's state, the app's App Store versions and any open review submissions (read only). A
territory that already has a pay-as-you-go one-month one-period offer is left alone; one with any other offer is left
for the owner (App Store Connect lets a newer overlapping offer overwrite an older one). Nothing is deleted or
submitted, the yearly plans are not touched, and work left for the owner ends with exit 1. --dry-run only prints what
it would create.
Review, as Apple's documentation stood on 2026-12-13: no page says outright whether an introductory offer goes to App
Review. App Store Connect Help sets one up from the subscription's Subscription Prices section, says it then appears
on the product page by itself and starts at once when today is the start date, with no submission step and no app
version (https://developer.apple.com/help/app-store-connect/manage-subscriptions/set-up-introductory-offers-for-auto-renewable-subscriptions);
neither that page nor the API reference
(https://developer.apple.com/documentation/appstoreconnectapi/post-v1-subscriptionintroductoryoffers) names a
subscription state it needs; and while an In-App Purchase waits for or is in review only its reference name, pricing
and availability can be edited
(https://developer.apple.com/help/app-store-connect/reference/in-app-purchases-and-subscriptions/in-app-purchase-statuses).
So the offer needs neither review nor a new app version, and since it is part of the pricing it can be added while the
subscription is WAITING_FOR_REVIEW (an inference from those pages, not a sentence of Apple's); customers see it once
the subscription itself is approved and on sale. If App Store Connect refuses one, the run reports it per territory.

resubmit2 [--dry-run] [--texts DIR]: the owner's decision of 2026-12-13: version 1.0 (build 3.32), waiting for review in
submission 6cdc7cad-… together with the 4 subscriptions and their group, is withdrawn and goes back as version 2.0 with
the newest TestFlight build of 2.0. Step by step, printing everything, stopping at the first surprise: (0) local texts
are checked and the builds, iOS versions and both submissions (that one and the never-sent draft 4874c465-…) read;
(1) the newest VALID, unexpired build of 2.0, or stop; (2) the submission is canceled (only from WAITING_FOR_REVIEW or
IN_REVIEW; CANCELING/COMPLETE count as done) and the run waits up to 5 minutes for the version to be editable again;
(3) the version's versionString 1.0 → 2.0 (stop if a separate 2.0 version exists); (4) the build attached; (5) with
--texts, the zh-Hant description.txt/keywords.txt/promo.txt and review-notes.txt (App Review notes, never printed, at
most 4000 bytes) where they differ; (6) the version and the old submission's subscription items go into the draft
(when it holds nothing else) or a new iOS submission, and only when every one of them is in it is it submitted. If App
Store Connect refuses a subscription item the run stops before submitting and says what is left for the web page:
submitting the version without its first subscriptions would be wrong. Nothing is ever deleted. --dry-run only reads.
Apple's documentation as read on 2026-12-13 (JSON form of each page under developer.apple.com/tutorials/data/…):
cancel = PATCH /v1/reviewSubmissions/{id} attributes.canceled (ReviewSubmissionUpdateRequest has canceled, submitted,
platform; https://developer.apple.com/documentation/appstoreconnectapi/patch-v1-reviewsubmissions-_id_); versionString
is a writable AppStoreVersionUpdateRequest attribute
(https://developer.apple.com/documentation/appstoreconnectapi/appstoreversionupdaterequest/data-data.dictionary); the
build is PATCH /v1/appStoreVersions/{id}/relationships/build {data: {type: builds, id}} → 204
(https://developer.apple.com/documentation/appstoreconnectapi/patch-v1-appstoreversions-_id_-relationships-build); a
review submission item may point to subscriptionVersion, subscriptionGroupVersion or inAppPurchaseVersion
(https://developer.apple.com/documentation/appstoreconnectapi/reviewsubmissionitemcreaterequest/data-data.dictionary),
POST /v1/subscriptionSubmissions and subscriptionGroupSubmissions are deprecated for that workflow, and Apple's article
"Submitting subscriptions and subscription groups for App Review" says to submit the first subscription together with
an app binary through appstoreconnect.apple.com. Hence: try the API, stop safely before submitting if it refuses.

Environment: ASC_KEY_ID, ASC_ISSUER_ID, ETF_BUNDLE_ID, RUNNER_TEMP (the key in $RUNNER_TEMP/etf-signing/AuthKey.p8).
`subscription` also uses Pillow when the screenshot has an alpha channel.
"""
import base64
import datetime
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


# subscription: 會員＋AI beside 怪獸會員 (PRODUCTION_CHECKLIST.md §I step 5).

POCKET_PRODUCT = "tw.sonia.etftogo.member.pocket.monthly"
AI_PRODUCT = "tw.sonia.etftogo.member.ai.monthly"
AI_REFERENCE_NAME = "會員＋AI 月費"
AI_TAIWAN_PRICE = Decimal(390)
AI_REVIEW_NOTE = "AI 回覆由 Anthropic 的模型產生，只在使用者按送出時傳送畫面上列出的資料，內容僅供參考，不構成投資建議。"
V2 = "https://api.appstoreconnect.apple.com/v2/"
# App Store Connect Help (In-App Purchase information): a display name of 2 to 30 characters, a description of at most
# 45, review notes of at most 4000. Checked before anything is sent, so a text that is too long costs nothing.
NAME_LENGTH, DESCRIPTION_LENGTH, REVIEW_NOTE_LENGTH = (2, 30), 45, 4000
# Display name and description per language. The seven tools go by the app's own names (問怪獸、組合體檢、配息白話解讀、
# 怪獸戰報、說明書重點、集保 PDF 匯入、語音記帳), two of them shortened: all seven in full do not fit in 45.
AI_TEXTS = {
    "zh-Hant": ("會員＋AI", "怪獸會員全部＋AI：問怪獸、組合體檢、配息解讀、怪獸戰報、說明書重點、集保匯入、語音記帳"),
}
# The app is in Traditional Chinese only, for Taiwan's ETFs (使用者 2026-12-08: no English, Japanese or Simplified
# Chinese): a language of 怪獸會員's in App Store Connect other than this one is left alone, neither written, changed,
# deleted nor counted as unfinished.
LANGUAGE = "zh-Hant"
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


def replace_shot(label: str) -> str:
    return f"請到 App Store Connect › {label} › 審查資訊換一張（那裡只能換，不能刪）"


REPLACE_SHOT = replace_shot("會員＋AI")
NO_PICTURE = ("審查截圖：還沒有會員＋AI 月繳的截圖，請在 App Store Connect › 會員＋AI › 審查資訊上傳一張。CI 拍的 "
              "review-member-ai.png（--demo-monthly）是會員＋AI 選在 NT$390／月的會員頁；store-member.png 是怪獸會員"
              "年繳，不能拿來當會員＋AI 的審查截圖。")

# yearly: the two 年繳 plans (使用者 2026-12-07; docs/2026-12-07-membership-pricing.md: NT$1,290 and NT$2,990 a year;
# 怪獸會員's was NT$990 until the owner moved it with the monthly price, 120 → 150, the same day).
AI_YEARLY_PRODUCT = "tw.sonia.etftogo.member.ai.yearly"
POCKET_YEARLY_PRODUCT = "tw.sonia.etftogo.member.pocket.yearly"
# What each language adds to a monthly plan's display name for its yearly one.
YEARLY_SUFFIX = "（年繳）"
# 怪獸會員（年繳） in Traditional Chinese when 怪獸會員's own localization cannot be read.
# 怪獸會員's name before 2026-12-07 (口袋會員): a display name with it was never renamed in App Store Connect.
OLD_POCKET_NAME = "口袋"
POCKET_YEARLY_ZH = ("怪獸會員（年繳）", "回測、目標反推、月報年報、到價提醒、成分重疊、產業分布、全部外觀主題")


def gap(label: str) -> str:
    """A label as it sits before Chinese: 「會員＋AI 的」, 「怪獸會員（年繳）的」."""
    return label + " " if label[-1:].isascii() else label


class Plan:
    """One subscription this script makes beside 怪獸會員: its product, how the run names it, its period and Taiwan
    price, its review note, the plan whose level it shares (None: 會員＋AI 月繳, ranked by `order_levels`) and how its
    display name and description are written from one of 怪獸會員's localizations."""

    def __init__(self, product: str, label: str, reference_name: str, period: str, taiwan_price: Decimal,
                 price_setting: str, review_note: str, partner: str | None, ai: bool, no_picture: str):
        self.product, self.label, self.reference_name, self.period = product, label, reference_name, period
        self.taiwan_price, self.price_setting, self.review_note = taiwan_price, price_setting, review_note
        self.partner, self.ai, self.no_picture = partner, ai, no_picture

    @property
    def months(self) -> str:
        return {"ONE_MONTH": "一個月", "ONE_YEAR": "一年"}.get(self.period, self.period)

    @property
    def price_text(self) -> str:
        return f"NT${self.taiwan_price:,}"

    def texts(self, locale: str, pocket: dict) -> tuple[str, str] | None:
        """(display name, description) in one of 怪獸會員's languages, from 怪獸會員's localization `pocket` there."""
        if self.product == AI_PRODUCT:
            return texts_for(locale)
        suffix = yearly_suffix(locale)
        if suffix is None:
            return None
        if self.ai:
            texts = texts_for(locale)
            return None if texts is None else (texts[0] + suffix, texts[1])
        # 怪獸會員（年繳） is 怪獸會員 by the year: its own name with the suffix, and its own description.
        name, description = (pocket.get("name") or "").strip(), (pocket.get("description") or "").strip()
        if not (name and description):
            return POCKET_YEARLY_ZH if locale == "zh-Hant" else None
        return name + suffix, description


def traditional(locale: str) -> bool:
    """Traditional Chinese (zh-Hant, zh-Hant-TW...), the app's one language."""
    return locale == LANGUAGE or locale.startswith(LANGUAGE + "-")


def yearly_suffix(locale: str) -> str | None:
    return YEARLY_SUFFIX if traditional(locale) else None


def yearly_picture(label: str, picture: str) -> str:
    return (f"審查截圖：還沒有{gap(label)}的截圖，請在 App Store Connect › {label} › 審查資訊上傳一張，或把 CI 拍的 "
            f"{picture} 交給 asc_app.py yearly。")


AI_MONTHLY = Plan(AI_PRODUCT, "會員＋AI", AI_REFERENCE_NAME, "ONE_MONTH", AI_TAIWAN_PRICE, "AI_TAIWAN_PRICE", AI_REVIEW_NOTE,
                  None, True, NO_PICTURE)
AI_YEARLY = Plan(AI_YEARLY_PRODUCT, "會員＋AI（年繳）", "會員＋AI（年繳）", "ONE_YEAR", Decimal(2990), "AI_YEARLY.taiwan_price",
                 AI_REVIEW_NOTE + "這是會員＋AI 的年繳方案：內容和月繳相同，一年扣款一次。", AI_PRODUCT, True,
                 yearly_picture("會員＋AI（年繳）", "review-member-ai-yearly.png"))
POCKET_YEARLY = Plan(POCKET_YEARLY_PRODUCT, "怪獸會員（年繳）", "怪獸會員（年繳）", "ONE_YEAR", Decimal(1290),
                     "POCKET_YEARLY.taiwan_price", "怪獸會員的年繳方案：內容和怪獸會員（月繳）相同，一年扣款一次；"
                     "App 的會員頁可以切換月繳／年繳。", POCKET_PRODUCT, False,
                     yearly_picture("怪獸會員（年繳）", "store-member.png"))
YEARLY = (AI_YEARLY, POCKET_YEARLY)
PLANS = {plan.product: plan for plan in (AI_MONTHLY, *YEARLY)}


def label_of(product: str) -> str:
    return PLANS[product].label if product in PLANS else "怪獸會員"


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


def texts_for(locale: str) -> tuple[str, str] | None:
    """(display name, description) of 會員＋AI in Traditional Chinese; None for any other language."""
    return AI_TEXTS[LANGUAGE] if traditional(locale) else None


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


def plan_group(app: str, wanted: list[str]) -> tuple[dict, dict[str, dict]]:
    """(怪獸會員's group, {product id: subscription} of every subscription in it). Only that group: in a group of its
    own a plan would be sold beside 怪獸會員 (both at once) instead of as its upgrade or its other period, so no group
    is ever created here, and one of `wanted` already in another group stops the run."""
    found, elsewhere = None, None
    for group in listing(f"apps/{app}/subscriptionGroups?limit=200")[0]:
        products = {s["attributes"].get("productId"): s for s in listing(f"subscriptionGroups/{group['id']}/subscriptions?limit=200")[0]}
        if POCKET_PRODUCT in products:
            found = (group, products)
        elif elsewhere is None:
            elsewhere = next(((group, p) for p in wanted if p in products), None)
    if found is None:
        raise ApiError(f"App Store Connect 找不到怪獸會員（{POCKET_PRODUCT}）所在的訂閱群組。{gap(label_of(wanted[0]))}要加在同一個群組，"
                       "所以這裡不建新群組；請確認怪獸會員已經建好，而且 ETF_BUNDLE_ID 是正式 App。")
    if elsewhere is not None:
        group, product = elsewhere
        raise ApiError(f"{label_of(product)}（{product}）已經在另一個群組「{group['attributes'].get('referenceName')}」裡；"
                       "同一個產品 ID 不能再建，請在 App Store Connect 處理。")
    return found


def find_group(app: str) -> tuple[dict, dict, dict | None]:
    """(怪獸會員's group, 怪獸會員, 會員＋AI or None)."""
    group, products = plan_group(app, [AI_PRODUCT])
    return group, products[POCKET_PRODUCT], products.get(AI_PRODUCT)


def ensure_subscription(group: dict, existing: dict | None, plan: Plan = AI_MONTHLY) -> str:
    """The plan's id: the one already in the group (only an empty review note is filled in), else a new one."""
    label = plan.label
    if existing:
        attrs = existing["attributes"]
        print(f"{label}（{plan.product}）：已經有了，狀態 {attrs.get('state')}，沿用，不改它的設定。")
        if attrs.get("subscriptionPeriod") not in (None, plan.period):
            print(f"::warning::{gap(label)}的期間是 {attrs.get('subscriptionPeriod')}，不是{plan.months}；這裡不改，請在 App Store Connect 確認。")
        if attrs.get("familySharable"):
            print(f"::warning::{label} 開了家人共享（開了就關不掉）；這裡不改。")
        if (attrs.get("reviewNote") or "").strip():
            print("審查備註：已經有了，不動。")
        else:
            call("PATCH", f"subscriptions/{existing['id']}", {"data": {"type": "subscriptions", "id": existing["id"],
                                                                      "attributes": {"reviewNote": plan.review_note}}})
            print("審查備註：原本是空的，已補上。")
        return existing["id"]
    created = call("POST", "subscriptions", {"data": {"type": "subscriptions",
        "attributes": {"name": plan.reference_name, "productId": plan.product, "subscriptionPeriod": plan.period,
                       "familySharable": False, "reviewNote": plan.review_note},
        "relationships": {"group": {"data": {"type": "subscriptionGroups", "id": group["id"]}}}}})["data"]
    print(f"{label}（{plan.product}）：已建立。參考名稱「{plan.reference_name}」，期間{plan.months}，不開家人共享，附審查備註。")
    return created["id"]


def set_level(subscription_id: str, level: int, label: str) -> None:
    call("PATCH", f"subscriptions/{subscription_id}", {"data": {"type": "subscriptions", "id": subscription_id,
                                                                "attributes": {"groupLevel": level}}})
    print(f"等級：{label} 設為第 {level} 級。")


def order_levels(group_id: str, ai_id: str, pocket_id: str) -> None:
    """會員＋AI above 怪獸會員 (level 1 is the most service), so moving up takes effect at once and moving down at the
    next renewal. Apple documents neither the level a new subscription gets nor whether setting one moves the others,
    so the levels are read back after each step and checked at the end. Only groupLevel is ever changed."""
    def read() -> tuple[dict, dict]:
        subs = listing(f"subscriptionGroups/{group_id}/subscriptions?limit=200")[0]
        return ({s["id"]: s["attributes"].get("groupLevel") for s in subs},
                {s["id"]: s["attributes"].get("name") or s["attributes"].get("productId") for s in subs})

    before, names = read()
    names.update({ai_id: "會員＋AI", pocket_id: "怪獸會員"})
    if None not in (before.get(ai_id), before.get(pocket_id)) and before[ai_id] < before[pocket_id]:
        print(f"等級：會員＋AI 第 {before[ai_id]} 級，在怪獸會員（第 {before[pocket_id]} 級）之上，不用改。")
        return
    target = before.get(pocket_id) or 1
    set_level(ai_id, target, "會員＋AI")
    after, _ = read()
    # Taken as a plain number, the others stayed where they were and 怪獸會員 now shares 會員＋AI's level: it and every
    # level below move down one, lowest first. Had Apple moved them itself, nothing is left to move.
    level = after.get(ai_id)
    below = [i for i in after if i != ai_id and (before.get(i) or target) >= target]
    if level is not None and any(after[i] is not None and after[i] <= level for i in below):
        for i in sorted((i for i in after if i != ai_id and after[i] is not None and after[i] >= level), key=lambda i: -after[i]):
            set_level(i, after[i] + 1, names[i])
        after, _ = read()
    if None in (after.get(ai_id), after.get(pocket_id)) or after[ai_id] >= after[pocket_id]:
        raise ApiError(f"等級沒有排好：會員＋AI 第 {after.get(ai_id)} 級、怪獸會員第 {after.get(pocket_id)} 級。"
                       "請在 App Store Connect 的訂閱群組裡把會員＋AI 排到怪獸會員上面。")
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


def complete_availability(ai: tuple, territories: list[str], missing: list, label: str = "會員＋AI") -> list[str]:
    """The plan's own availability, with 怪獸會員's territories it lacks added (never one taken away)."""
    kind, availability_id, _, have = ai
    lacking = [t for t in territories if t not in set(have)]
    if not lacking:
        print(f"上架地區：{label} 已經有怪獸會員的 {len(territories)} 個地區，不動。")
        return have
    where = f"（App Store Connect › {label} › 上架地區）：{'、'.join(lacking)}"
    if kind != "plan":
        missing.append(f"{label} 用的是舊式的上架地區，這裡不改；請自己加上怪獸會員有、它沒有的地區{where}。")
        return have
    try:
        # The relationship is replaced as a whole: what the plan has, read just now, plus what it lacks.
        call("PATCH", f"subscriptionPlanAvailabilities/{availability_id}/relationships/availableTerritories",
             {"data": [{"type": "territories", "id": t} for t in have + lacking]})
    except ApiError as error:
        print(f"::warning::{error}")
        missing.append(f"{label} 補不上這些怪獸會員有上架的地區，請自己加{where}。")
        return have
    print(f"上架地區：{label} 原本有 {len(have)} 個地區，補上怪獸會員有、它沒有的 {len(lacking)} 個：{'、'.join(lacking)}。")
    return have + lacking


def ensure_availability(ai_id: str, pocket_id: str, missing: list, label: str = "會員＋AI") -> list[str]:
    """The plan's territories: 怪獸會員's, set when it has none and added to when it lacks some. Before the prices: a
    price in a territory the subscription is not available in is refused (UNSUPPORTED_TERRITORY)."""
    pocket = availability_of(pocket_id)
    if pocket is None or not pocket[3]:
        raise ApiError("怪獸會員沒有設定上架地區，沒有可以照抄的；請先在 App Store Connect 設好怪獸會員的上架地區。")
    _, _, new_territories, territories = pocket
    ai = availability_of(ai_id)
    if ai is None:
        try:
            create_availability(ai_id, bool(new_territories), territories)
            print(f"上架地區：照怪獸會員設定 {len(territories)} 個地區，App Store 之後新開的地區{'會' if new_territories else '不會'}自動上架。")
            return territories
        except ApiError as error:
            # 409 is also what an availability that appeared meanwhile gets: that one is read and completed instead.
            if status(error) != 409 or (ai := availability_of(ai_id)) is None:
                raise
            print(f"上架地區：App Store Connect 說{gap(label)}已經有上架地區了，改成補齊它。")
    return complete_availability(ai, territories, missing, label)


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


def plan_points(sid: str, plan: Plan) -> dict[str, str]:
    """{territory: price point id} of the plan's Taiwan price and Apple's equalized ones. Price point ids belong to one
    subscription, so they are read with the plan's own id; Apple asks for the territory filter on every such request."""
    points = listing(f"subscriptions/{sid}/pricePoints?filter[territory]=TWN&limit=8000")[0]
    price = plan.taiwan_price
    taiwan = next((p for p in points if customer_price(p) == price), None)
    if taiwan is None:
        prices = {customer_price(p) for p in points} - {None}
        near = sorted(sorted(prices, key=lambda c: abs(c - price))[:4])
        raise ApiError(f"台灣的價格表裡沒有 {plan.price_text} 這個價位（{plan.label}）；最接近的是 "
                       f"{'、'.join(f'NT${c.normalize():f}' for c in near) or '（讀不到任何價位）'}。"
                       f"請決定價格，改 asc_app.py 的 {plan.price_setting} 再跑。")
    return {**equalized_points(taiwan["id"]), "TWN": taiwan["id"]}


def ensure_prices(ai_id: str, territories: list[str], missing: list, plan: Plan = AI_MONTHLY) -> None:
    """The plan's price in Taiwan (NT$390 for 會員＋AI) and, in every other territory, the price point Apple equalizes
    to it; only where the plan has
    no price yet. A price cannot be edited, only replaced, and this never replaces one. Taiwan goes first; a territory
    App Store Connect refuses is listed for the owner and the others go on."""
    if not territories:
        missing.append(f"{plan.label} 沒有任何上架地區，所以一個價格也沒有設。")
        return
    priced = priced_territories(ai_id)
    wanted = sorted((t for t in territories if t not in priced), key=lambda t: t != "TWN")
    if not wanted:
        print(f"價格：{len(territories)} 個上架地區都有價格了，不動。")
        return
    point_for = plan_points(ai_id, plan)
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
        print(f"價格：台灣 {plan.price_text} 已設定。")
    others = [t for t in done if t != "TWN"]
    if others:
        print(f"價格：另外 {len(others)} 個地區照 {plan.price_text} 的等值價設定：{'、'.join(others)}。")
    kept = [t for t in territories if t in priced]
    if kept:
        print(f"價格：{len(kept)} 個地區原本就有價格，不動。")
    if "TWN" not in territories:
        missing.append(f"台灣（TWN）不在{gap(plan.label)}的上架地區裡，所以沒有 {plan.price_text} 的價格。")
    if none:
        missing.append(f"這些地區沒有對應 {plan.price_text} 的等值價位，請在 App Store Connect 手動訂價：{'、'.join(none)}。")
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


def writable_version(ai_id: str, versions: list | None, label: str = "會員＋AI") -> tuple[str | None, bool]:
    """(version id, whether localizations can be added): the draft version new localizations go in, created when
    會員＋AI has none; (None, True) where the API has no versions and the older per-subscription way is used."""
    if versions is None:
        return None, True
    for version in versions:
        if version["attributes"].get("state") in (None, "PREPARE_FOR_SUBMISSION"):
            return version["id"], True
    if versions:
        print(f"本地化：{gap(label)}的版本是 {'、'.join(str(v['attributes'].get('state')) for v in versions)}，現在不能加。")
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
    print(f"本地化：幫{label} 建了第一個版本（本地化放在版本裡）。")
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


def ensure_localizations(ai_id: str, pocket_id: str, missing: list, plan: Plan = AI_MONTHLY) -> None:
    """One localization for each of 怪獸會員's languages. One already there is never rewritten: only a display name or
    description it left empty is filled in."""
    pocket = localizations_of(pocket_id, versions_of(pocket_id))
    if not pocket:
        print("本地化：讀不到怪獸會員有哪些語言，只加繁體中文。")
        pocket = {"zh-Hant": ({"attributes": {}}, "")}
    wanted = []
    for locale in sorted(pocket):
        if not traditional(locale):
            print(f"本地化 {locale}：App 只有繁體中文，這個語言不加。")
            continue
        # 怪獸會員 was 口袋會員 until 2026-12-07, and nothing here renames it: a plan that copies its name waits for
        # the owner to rename it (PRODUCTION_CHECKLIST.md §I step 5a) rather than creating 「口袋會員（年繳）」.
        if not plan.ai and OLD_POCKET_NAME in (pocket[locale][0]["attributes"].get("name") or ""):
            missing.append(f"{locale}：怪獸會員在 App Store Connect 的顯示名稱還是舊的「{pocket[locale][0]['attributes']['name']}」，"
                           f"請先在 App Store Connect › 訂閱 › 怪獸會員 › 本地化改成「怪獸會員」，再跑一次。")
            continue
        texts = plan.texts(locale, pocket[locale][0]["attributes"])
        if texts is None:
            missing.append(f"{locale}：怪獸會員有這個語言，這裡沒有{gap(plan.label)}的寫法，請在 App Store Connect 自己加。")
            continue
        try:
            check_texts(locale, *texts)
        except ApiError as error:  # 怪獸會員's own name with 「（年繳）」 may be too long: the owner writes that one
            missing.append(f"{gap(plan.label)}的寫法超出 App Store Connect 的限制：{error}請在 App Store Connect 自己加。")
            continue
        wanted.append((locale, *texts))
    versions = versions_of(ai_id)
    have = localizations_of(ai_id, versions)
    version_id, writable = writable_version(ai_id, versions, plan.label) if any(w[0] not in have for w in wanted) else (None, True)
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
            missing.append(f"{locale}：{gap(plan.label)}的版本現在不能改，這個語言還沒加。")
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


def ensure_review_screenshot(ai_id: str, png: bytes | None, file_name: str, missing: list, plan: Plan = AI_MONTHLY) -> None:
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
            missing.append(f"審查截圖 {attrs.get('fileName')} 是 {state}（沒傳完或處理失敗），再跑一次也不會換掉它；{replace_shot(plan.label)}。")
        return
    if png is None:
        missing.append(plan.no_picture)
        return
    reserved = call("POST", "subscriptionAppStoreReviewScreenshots", {"data": {"type": "subscriptionAppStoreReviewScreenshots",
        "attributes": {"fileName": file_name, "fileSize": len(png)},
        "relationships": {"subscription": {"data": {"type": "subscriptions", "id": ai_id}}}}})["data"]
    operations = reserved["attributes"].get("uploadOperations") or []
    if not operations:
        raise ApiError(f"App Store Connect 沒有給審查截圖的上傳位置，那張是空的；{replace_shot(plan.label)}。")
    for operation in operations:
        send_part(operation, png)
    call("PATCH", f"subscriptionAppStoreReviewScreenshots/{reserved['id']}", {"data": {
        "type": "subscriptionAppStoreReviewScreenshots", "id": reserved["id"],
        "attributes": {"uploaded": True, "sourceFileChecksum": hashlib.md5(png).hexdigest()}}})
    print(f"審查截圖：{gap(plan.label)}的 {file_name}（{len(png):,} bytes）已上傳，等 App Store Connect 處理。")
    deadline = time.time() + 10 * 60
    while True:
        delivery = call("GET", f"subscriptionAppStoreReviewScreenshots/{reserved['id']}")["data"]["attributes"].get("assetDeliveryState") or {}
        if delivery.get("state") == "COMPLETE":
            print("審查截圖：處理完成。")
            return
        if delivery.get("state") == "FAILED":
            reasons = "; ".join(f"{e.get('code')}: {e.get('description')}" for e in delivery.get("errors") or [])
            raise ApiError(f"App Store Connect 處理審查截圖失敗（{reasons or '沒有說原因'}）；{replace_shot(plan.label)}。")
        if time.time() > deadline:
            missing.append("審查截圖還在處理中；過幾分鐘在 App Store Connect 確認。")
            return
        time.sleep(5)


def report(group_id: str, missing: list, plans: list[tuple[Plan, str]]) -> None:
    """Each plan's state, then what is left for the owner (an Unfinished run when anything is)."""
    try:
        named = listing(f"subscriptionGroups/{group_id}/subscriptionGroupLocalizations?limit=200")[0]
    except ApiError:
        named = None
    if named == []:
        missing.append("訂閱群組沒有任何語言的顯示名稱（App Store Connect › 訂閱群組 › 本地化），送審前要加。")
    for plan, sid in plans:
        state = call("GET", f"subscriptions/{sid}")["data"]["attributes"].get("state")
        print(f"{plan.label} 現在的狀態：{state}（{STATES.get(state, '請看 App Store Connect')}）。剛改的資料最久要一小時才會到沙盒和 TestFlight。")
    print("沒有送審：新的訂閱要跟下一個 App 版本一起在 App Store Connect 送審。")
    for item in missing:
        print(f"::warning::還沒完成：{item}")
    if missing:
        # Not a green run: the subscription cannot go to review until these are done.
        raise Unfinished(f"{gap('、'.join(plan.label for plan, _ in plans))}還有 {len(missing)} 項要處理，見上面的警告；其他的都做好了。")
    print("這個指令能做的都做好了。")


def subscription(screenshot: str | None = None) -> None:
    # What can be checked here is checked before App Store Connect is touched.
    png = review_png(screenshot) if screenshot else None
    if len(AI_REVIEW_NOTE) > REVIEW_NOTE_LENGTH:
        raise ApiError(f"審查備註最多 {REVIEW_NOTE_LENGTH} 個字。")
    for locale, (name, description) in AI_TEXTS.items():
        check_texts(locale, name, description)
    group, pocket, ai = find_group(app_id())
    print(f"訂閱群組「{group['attributes'].get('referenceName')}」：怪獸會員第 {pocket['attributes'].get('groupLevel')} 級，"
          f"狀態 {pocket['attributes'].get('state')}。")
    missing: list[str] = []
    ai_id = ensure_subscription(group, ai)
    order_levels(group["id"], ai_id, pocket["id"])
    territories = ensure_availability(ai_id, pocket["id"], missing)
    ensure_prices(ai_id, territories, missing)
    ensure_localizations(ai_id, pocket["id"], missing)
    ensure_review_screenshot(ai_id, png, pathlib.Path(screenshot).name if screenshot else "", missing)
    report(group["id"], missing, [(AI_MONTHLY, ai_id)])


# yearly: 會員＋AI（年繳） and 怪獸會員（年繳） beside their monthly plans.

def group_levels(group_id: str) -> dict[str, int | None]:
    """{subscription id: group level} of every subscription in the group."""
    return {s["id"]: s["attributes"].get("groupLevel") for s in listing(f"subscriptionGroups/{group_id}/subscriptions?limit=200")[0]}


def share_level(group_id: str, sid: str, partner_id: str, plan: Plan) -> None:
    """The yearly plan at its monthly plan's level: Apple's guide puts one service's durations on one level, so moving
    between 月繳 and 年繳 is a crossgrade (at the next renewal) and neither plan counts as more service. Only this
    plan's groupLevel is sent; whether a shared level holds is read back, and where Apple moved the others instead it
    is said, not fought (the order 會員＋AI above 怪獸會員 is checked by `check_order`)."""
    partner = label_of(plan.partner)
    before = group_levels(group_id)
    if before.get(partner_id) is None:
        print(f"::warning::等級：讀不到{gap(partner)}的等級，{gap(plan.label)}的等級沒有動。")
        return
    if before.get(sid) == before[partner_id]:
        print(f"等級：{plan.label} 和{partner}同在第 {before[sid]} 級，不用改。")
        return
    set_level(sid, before[partner_id], plan.label)
    after = group_levels(group_id)
    if after.get(sid) is None or after.get(sid) != after.get(partner_id):
        print(f"::warning::等級：{plan.label} 第 {after.get(sid)} 級、{partner}第 {after.get(partner_id)} 級，沒有排在同一級；"
              "請在 App Store Connect 的訂閱群組裡把同一個方案的月繳和年繳拖到同一級。")


def check_order(group_id: str, products: dict[str, str], missing: list) -> None:
    """Every 會員＋AI plan above every 怪獸會員 plan (level 1 is the most service)."""
    levels = group_levels(group_id)
    ai = [levels.get(sid) for product, sid in products.items() if PLANS.get(product) is not None and PLANS[product].ai]
    pocket = [levels.get(sid) for product, sid in products.items() if product in (POCKET_PRODUCT, POCKET_YEARLY_PRODUCT)]
    shown = "、".join(f"{gap(label_of(p))}第 {levels.get(s)} 級" for p, s in products.items())
    if None in ai + pocket or max(ai) >= min(pocket):
        missing.append(f"等級：會員＋AI 的月繳、年繳都要排在怪獸會員的月繳、年繳上面，現在是{shown}；請在 App Store Connect 的訂閱群組裡調整。")
        return
    print(f"等級：{shown}。")


def yearly(ai_screenshot: str | None = None, pocket_screenshot: str | None = None) -> None:
    # What can be checked here is checked before App Store Connect is touched.
    pictures = {AI_YEARLY.product: ai_screenshot, POCKET_YEARLY.product: pocket_screenshot}
    pngs = {product: review_png(path) if path else None for product, path in pictures.items()}
    for plan in YEARLY:
        if len(plan.review_note) > REVIEW_NOTE_LENGTH:
            raise ApiError(f"{gap(plan.label)}的審查備註最多 {REVIEW_NOTE_LENGTH} 個字。")
        check_texts("zh-Hant", *plan.texts("zh-Hant", {"name": "怪獸會員", "description": POCKET_YEARLY_ZH[1]}))
    group, subs = plan_group(app_id(), [plan.product for plan in YEARLY] + [AI_PRODUCT])
    pocket = subs[POCKET_PRODUCT]
    if AI_PRODUCT not in subs:
        raise ApiError(f"群組裡還沒有會員＋AI 月繳（{AI_PRODUCT}）；年繳排在月繳的等級，請先跑 asc_app.py subscription。")
    print(f"訂閱群組「{group['attributes'].get('referenceName')}」：怪獸會員第 {pocket['attributes'].get('groupLevel')} 級，"
          f"會員＋AI 第 {subs[AI_PRODUCT]['attributes'].get('groupLevel')} 級。")
    missing: list[str] = []
    made: list[tuple[Plan, str]] = []
    for plan in YEARLY:
        print(f"— {plan.label}（{plan.product}，{plan.price_text}／年）—")
        sid = ensure_subscription(group, subs.get(plan.product), plan)
        share_level(group["id"], sid, subs[plan.partner]["id"], plan)
        territories = ensure_availability(sid, pocket["id"], missing, plan.label)
        ensure_prices(sid, territories, missing, plan)
        ensure_localizations(sid, pocket["id"], missing, plan)
        path = pictures[plan.product]
        ensure_review_screenshot(sid, pngs[plan.product], pathlib.Path(path).name if path else "", missing, plan)
        made.append((plan, sid))
    check_order(group["id"], {AI_PRODUCT: subs[AI_PRODUCT]["id"], POCKET_PRODUCT: pocket["id"],
                              **{plan.product: sid for plan, sid in made}}, missing)
    report(group["id"], missing, made)


# pocket: 怪獸會員（月繳） brought in line with what the owner decided on 2026-12-07 (PRODUCTION_CHECKLIST.md §I step 5,
# 「怪獸會員改名」「怪獸會員（月繳）改價」 and §6 step 5.4): it is already in App Store Connect, made when it was 口袋會員 at
# NT$120, and `subscription`/`yearly` never change a plan that is there. Not sold yet (no subscriber has a price to
# keep), so the new price simply replaces the old one.

POCKET_NAME = "怪獸會員"
POCKET_MONTHLY = Plan(POCKET_PRODUCT, "怪獸會員", "怪獸會員 月費", "ONE_MONTH", Decimal(150), "POCKET_MONTHLY.taiwan_price",
                      "", None, False, "審查截圖：怪獸會員（月繳）還沒有 NT$150／月的審查截圖，請在 App Store Connect › 怪獸會員 › "
                      "審查資訊上傳 CI 拍的 review-member-pocket.png。")
POCKET_PICTURE = "review-member-pocket.png"


def without_old_name(field: str, value: str) -> str | None:
    """The text with 口袋會員 written as 怪獸會員; a display name that still says 口袋 some other way becomes 怪獸會員, a
    description like that is None (the owner rewrites it)."""
    new = value.replace("口袋會員", POCKET_NAME)
    if OLD_POCKET_NAME not in new:
        return new
    return POCKET_NAME if field == "name" else None


def renamed_fields(attributes: dict, fields: tuple[str, ...], where: str, missing: list) -> dict:
    """{field: new text} of the fields that still carry the old name."""
    fix = {}
    for field in fields:
        value = attributes.get(field) or ""
        if OLD_POCKET_NAME not in value:
            continue
        new = without_old_name(field, value)
        if new is None:
            missing.append(f"{where}的{field}還寫著舊名「{value}」，請在 App Store Connect 改寫。")
            continue
        fix[field] = new
    return fix


def rename_pocket(pocket_id: str, group_id: str, missing: list) -> None:
    """怪獸會員's display name and description, and the group's display name, in Traditional Chinese: 口袋會員 → 怪獸會員.
    Other languages are left alone (the app is in Traditional Chinese only)."""
    found = False
    for locale, (loc, source) in sorted(localizations_of(pocket_id, versions_of(pocket_id)).items()):
        if not traditional(locale):
            continue
        found = True
        fix = renamed_fields(loc["attributes"], ("name", "description"), f"怪獸會員 {locale} ", missing)
        if not fix:
            print(f"名稱 {locale}：怪獸會員的顯示名稱是「{loc['attributes'].get('name')}」，不用改。")
            continue
        path = f"subscriptionLocalizations/{loc['id']}"
        try:
            call("PATCH", V2 + path if source == "v2" else path,
                 {"data": {"type": "subscriptionLocalizations", "id": loc["id"], "attributes": fix}})
        except ApiError as error:
            if status(error) in (401, 403):
                raise
            missing.append(f"怪獸會員 {locale} 的名稱 App Store Connect 不讓改（{error}）；請在 App Store Connect › 訂閱 › "
                           f"怪獸會員 › 本地化把「{loc['attributes'].get('name')}」改成「{fix.get('name', POCKET_NAME)}」。")
            continue
        print(f"名稱 {locale}：怪獸會員「{loc['attributes'].get('name')}」改成「{fix.get('name', loc['attributes'].get('name'))}」"
              f"{'，描述裡的舊名也改了' if 'description' in fix else ''}。")
    if not found:
        missing.append("怪獸會員沒有繁體中文的本地化，請在 App Store Connect › 訂閱 › 怪獸會員加上「怪獸會員」。")
    try:
        named = listing(f"subscriptionGroups/{group_id}/subscriptionGroupLocalizations?limit=200")[0]
    except ApiError as error:
        if status(error) in (401, 403):
            raise
        missing.append(f"讀不到訂閱群組的顯示名稱（{error}）；請在 App Store Connect 確認群組名稱是「怪獸會員」。")
        return
    for loc in named:
        locale = loc["attributes"].get("locale") or ""
        if not traditional(locale):
            continue
        fix = renamed_fields(loc["attributes"], ("name", "customAppName"), f"訂閱群組 {locale} ", missing)
        if not fix:
            print(f"群組名稱 {locale}：「{loc['attributes'].get('name')}」，不用改。")
            continue
        try:
            call("PATCH", f"subscriptionGroupLocalizations/{loc['id']}",
                 {"data": {"type": "subscriptionGroupLocalizations", "id": loc["id"], "attributes": fix}})
        except ApiError as error:
            if status(error) in (401, 403):
                raise
            missing.append(f"訂閱群組 {locale} 的名稱 App Store Connect 不讓改（{error}）；請在 App Store Connect › 訂閱群組 › "
                           f"本地化改成「{fix.get('name', POCKET_NAME)}」。")
            continue
        print(f"群組名稱 {locale}：「{loc['attributes'].get('name')}」改成「{fix.get('name', loc['attributes'].get('name'))}」。")


def post_price(sid: str, point: str, territory: str, start: str | None) -> None:
    call("POST", "subscriptionPrices", {"data": {"type": "subscriptionPrices",
        "attributes": {"startDate": start, "preserveCurrentPrice": False, "planType": "UPFRONT"},
        "relationships": {"subscription": {"data": {"type": "subscriptions", "id": sid}},
                          "subscriptionPricePoint": {"data": {"type": "subscriptionPricePoints", "id": point}},
                          "territory": {"data": {"type": "territories", "id": territory}}}}})


def reprice_pocket(pocket_id: str, missing: list) -> None:
    """怪獸會員（月繳） at NT$150 in Taiwan and Apple's equalized price wherever it has a price now. A territory that
    already has that price point (now or scheduled) is left alone, so a second run changes nothing. A new price starts
    at once; where App Store Connect wants a date ahead (409), it starts tomorrow."""
    plan = POCKET_MONTHLY
    rows = listing(f"subscriptions/{pocket_id}/prices?limit=200&include=territory,subscriptionPricePoint")[0]
    have: dict[str, set] = {}
    for row in rows:
        point = related(row, "subscriptionPricePoint")
        territory = related(row, "territory") or point_territory(point)
        if territory:
            have.setdefault(territory, set()).add(point)
    if not have:
        missing.append("怪獸會員（月繳）一個價格也沒有，請在 App Store Connect 設定 NT$150。")
        return
    point_for = plan_points(pocket_id, plan)
    wanted = sorted((t for t in have if point_for.get(t) not in have[t]), key=lambda t: t != "TWN")
    if not wanted:
        print(f"價格：怪獸會員（月繳）{len(have)} 個地區都已經是 {plan.price_text} 或它的等值價，不動。")
        return
    tomorrow = (datetime.datetime.now(datetime.timezone.utc).date() + datetime.timedelta(days=1)).isoformat()
    done, later, none, refused = [], [], [], []
    for territory in wanted:
        if territory not in point_for:
            none.append(territory)
            continue
        try:
            post_price(pocket_id, point_for[territory], territory, None)
            done.append(territory)
            continue
        except ApiError as error:
            if status(error) in (401, 403):
                raise
            if status(error) != 409:
                print(f"::warning::價格：{territory} 沒有改成：{error}")
                refused.append(territory)
                continue
        try:
            post_price(pocket_id, point_for[territory], territory, tomorrow)
            later.append(territory)
        except ApiError as error:
            if status(error) in (401, 403):
                raise
            print(f"::warning::價格：{territory} 沒有改成：{error}")
            refused.append(territory)
    if "TWN" in done:
        print(f"價格：怪獸會員（月繳）台灣改成 {plan.price_text}，立即生效。")
    if "TWN" in later:
        print(f"價格：怪獸會員（月繳）台灣改成 {plan.price_text}，{tomorrow} 生效（App Store Connect 要排在之後的日子）。")
    others = [t for t in done + later if t != "TWN"]
    if others:
        print(f"價格：另外 {len(others)} 個地區改成 {plan.price_text} 的等值價：{'、'.join(others)}。")
    if "TWN" not in have:
        missing.append(f"台灣（TWN）沒有怪獸會員（月繳）的價格，請在 App Store Connect 設定 {plan.price_text}。")
    if none:
        missing.append(f"這些地區沒有對應 {plan.price_text} 的等值價位，請在 App Store Connect 手動改價：{'、'.join(none)}。")
    if refused:
        missing.append(f"這些地區的新價格 App Store Connect 不收（原因在上面的警告），請在 App Store Connect › 怪獸會員 › "
                       f"訂閱價格手動改：{'、'.join(refused)}。")


def replace_pocket_screenshot(pocket_id: str, png: bytes | None, missing: list) -> None:
    """The review screenshot of 怪獸會員（月繳）: the one made when it was 口袋會員 at NT$120 is swapped for CI's
    review-member-pocket.png (NT$150 / 月). One with that file name is left as it is."""
    try:
        shot = call("GET", f"subscriptions/{pocket_id}/appStoreReviewScreenshot").get("data")
    except ApiError as error:
        if status(error) != 404:
            raise
        shot = None
    if shot and shot["attributes"].get("fileName") == POCKET_PICTURE:
        ensure_review_screenshot(pocket_id, png, POCKET_PICTURE, missing, POCKET_MONTHLY)
        return
    if png is None:
        missing.append(f"審查截圖：怪獸會員（月繳）{'的截圖還是舊的（' + str(shot['attributes'].get('fileName')) + '），' if shot else '還沒有截圖，'}"
                       f"這次沒有拍到 {POCKET_PICTURE}；{replace_shot('怪獸會員')}。")
        return
    if shot:
        try:
            call("DELETE", f"subscriptionAppStoreReviewScreenshots/{shot['id']}")
        except ApiError as error:
            if status(error) in (401, 403):
                raise
            missing.append(f"審查截圖：舊的 {shot['attributes'].get('fileName')} App Store Connect 不讓換（{error}）；"
                           f"{replace_shot('怪獸會員')}，用 CI 拍的 {POCKET_PICTURE}。")
            return
        print(f"審查截圖：拿掉舊的 {shot['attributes'].get('fileName')}（口袋會員、NT$120 時拍的）。")
    ensure_review_screenshot(pocket_id, png, POCKET_PICTURE, missing, POCKET_MONTHLY)


def pocket(screenshot: str | None = None) -> None:
    # What can be checked here is checked before App Store Connect is touched.
    png = review_png(screenshot) if screenshot else None
    group, products = plan_group(app_id(), [POCKET_PRODUCT])
    pocket_sub = products[POCKET_PRODUCT]
    print(f"怪獸會員（月繳）：狀態 {pocket_sub['attributes'].get('state')}。")
    missing: list[str] = []
    rename_pocket(pocket_sub["id"], group["id"], missing)
    reprice_pocket(pocket_sub["id"], missing)
    replace_pocket_screenshot(pocket_sub["id"], png, missing)
    report(group["id"], missing, [(POCKET_MONTHLY, pocket_sub["id"])])


# intro: half price for the first month on the two monthly plans (owner 2026-12-13): 怪獸會員 NT$150 → NT$75 and
# 會員＋AI NT$390 → NT$195 for a new subscriber's first month, as an App Store introductory offer (pay as you go, one
# one-month period) in every territory where the plan has a price, starting now with no end date. The yearly plans get
# none. See the module docstring for what Apple's documentation says about review.
INTRO_PLANS = (POCKET_MONTHLY, AI_MONTHLY)
INTRO_MODE, INTRO_DURATION, INTRO_PERIODS = "PAY_AS_YOU_GO", "ONE_MONTH", 1
# A review submission in one of these states is still open (COMPLETE is the only finished one).
OPEN_SUBMISSIONS = {"READY_FOR_REVIEW", "WAITING_FOR_REVIEW", "IN_REVIEW", "UNRESOLVED_ISSUES", "CANCELING", "COMPLETING"}
INTRO_REVIEW_NOTE = ("說明：蘋果文件沒有直接寫首月半價（推廣價）要不要送審。查到的是：推廣價在訂閱的「訂閱價格」裡設定，設好就自動顯示"
                     "在商店頁、選今天開始就立即生效，沒有送審步驟，也不用新的 App 版本；訂閱在「等待審查」時仍可改價格和上架地區。"
                     "訂閱本身要先核准上架，顧客才看得到推廣價。最多一小時後才會到沙盒。")


def today() -> str:
    return datetime.datetime.now(datetime.timezone.utc).date().isoformat()


def print_app_state(app: str) -> None:
    """The app's App Store versions and its open review submissions, read only. A read that fails is said and the run
    goes on: it only tells the owner what is live."""
    try:
        versions = listing(f"apps/{app}/appStoreVersions?limit=200")[0]
        for v in versions:
            a = v["attributes"]
            print(f"App 版本 {a.get('versionString')}（{a.get('platform')}）：appVersionState {a.get('appVersionState')}，"
                  f"appStoreState {a.get('appStoreState')}")
        if not versions:
            print("App 版本：一個都沒有。")
    except ApiError as error:
        if status(error) in (401, 403):
            raise
        print(f"::warning::讀不到 App 版本：{error}")
    try:
        submissions = listing(f"reviewSubmissions?filter[app]={app}&limit=200")[0]
        open_ones = [s for s in submissions if s["attributes"].get("state") in OPEN_SUBMISSIONS]
        for s in open_ones:
            a = s["attributes"]
            print(f"送審中的項目 {s['id']}：{a.get('state')}（{a.get('platform')}，送出 {a.get('submittedDate') or '還沒送出'}）")
        if not open_ones:
            print("送審：沒有進行中的送審。")
    except ApiError as error:
        if status(error) in (401, 403):
            raise
        print(f"::warning::讀不到送審狀態：{error}")


def current_taiwan_price(sid: str) -> Decimal | None:
    """The plan's Taiwan price in effect today (a price scheduled for later is not it), or None when unreadable."""
    rows, included = listing(f"subscriptions/{sid}/prices?filter[territory]=TWN&include=subscriptionPricePoint&limit=200")
    prices = {p["id"]: customer_price(p) for p in included if p.get("type") == "subscriptionPricePoints"}
    now = today()
    current = [r for r in rows if ((r.get("attributes") or {}).get("startDate") or "") <= now]
    if not current:
        return None
    latest = max(current, key=lambda r: (r.get("attributes") or {}).get("startDate") or "")
    return prices.get(related(latest, "subscriptionPricePoint"))


def half_price_point(sid: str, plan: Plan) -> tuple[dict | None, Decimal]:
    """(Taiwan price point, half of the plan's price): the point at exactly half, else the highest one below half with
    a warning naming it; (None, half) when there is none below half."""
    half = plan.taiwan_price / 2
    points = listing(f"subscriptions/{sid}/pricePoints?filter[territory]=TWN&limit=8000")[0]
    exact = next((p for p in points if customer_price(p) == half), None)
    if exact is not None:
        return exact, half
    below = [p for p in points if customer_price(p) is not None and customer_price(p) < half]
    if not below:
        return None, half
    chosen = max(below, key=customer_price)
    print(f"::warning::{plan.label}：台灣的價格表沒有剛好 NT${half.normalize():f}（{plan.price_text} 的一半），"
          f"改用低於一半的最高價位 NT${customer_price(chosen).normalize():f}。")
    return chosen, half


def offer_territory(offer: dict) -> str | None:
    return related(offer, "territory") or point_territory(related(offer, "subscriptionPricePoint"))


def is_half_price_offer(offer: dict) -> bool:
    a = offer.get("attributes") or {}
    return (a.get("offerMode") == INTRO_MODE and a.get("duration") == INTRO_DURATION
            and a.get("numberOfPeriods") == INTRO_PERIODS and a.get("targetSubscriptionPlanType") in (None, "UPFRONT"))


def offers_by_territory(sid: str) -> dict[str, list[dict]]:
    """{territory: introductory offers there that have not ended}."""
    found: dict[str, list[dict]] = {}
    now = today()
    for offer in listing(f"subscriptions/{sid}/introductoryOffers?include=territory,subscriptionPricePoint&limit=200")[0]:
        end = (offer.get("attributes") or {}).get("endDate")
        territory = offer_territory(offer)
        if territory and not (end and end < now):
            found.setdefault(territory, []).append(offer)
    return found


def post_intro_offer(sid: str, territory: str, point: str) -> dict:
    """POST /v1/subscriptionIntroductoryOffers (SubscriptionIntroductoryOfferCreateRequest): offerMode, duration and
    numberOfPeriods are required; startDate and endDate are optional and left out (starts now, no end); the
    subscription relationship is required, territory and subscriptionPricePoint are given for the one territory."""
    return call("POST", "subscriptionIntroductoryOffers", {"data": {"type": "subscriptionIntroductoryOffers",
        "attributes": {"offerMode": INTRO_MODE, "duration": INTRO_DURATION, "numberOfPeriods": INTRO_PERIODS,
                       "endDate": INTRO_END},
        "relationships": {"subscription": {"data": {"type": "subscriptions", "id": sid}},
                          "territory": {"data": {"type": "territories", "id": territory}},
                          "subscriptionPricePoint": {"data": {"type": "subscriptionPricePoints", "id": point}}}}})


def intro_for(plan: Plan, sub: dict | None, dry_run: bool, missing: list) -> dict[str, int]:
    """One monthly plan's half-price first month in every territory where it has a price. Returns counts."""
    counts = {"created": 0, "kept": 0, "left": 0}
    if sub is None:
        missing.append(f"{plan.label}（{plan.product}）不在怪獸會員的訂閱群組裡，沒有設首月半價。")
        counts["left"] += 1
        return counts
    sid = sub["id"]
    state = sub["attributes"].get("state")
    print(f"— {plan.label}（{plan.product}）：狀態 {state}（{STATES.get(state, '請看 App Store Connect')}）—")
    priced = sorted((t for t in priced_territories(sid) if t), key=lambda t: t != "TWN")
    if not priced:
        missing.append(f"{plan.label} 一個價格也沒有，沒有地方設首月半價。")
        counts["left"] += 1
        return counts
    current = current_taiwan_price(sid)
    if current is None:
        print(f"::warning::{plan.label}：讀不到台灣現在的價格，照決定的 {plan.price_text} 算一半。")
    elif current != plan.taiwan_price:
        print(f"::warning::{plan.label}：台灣現在是 NT${current.normalize():f}，不是決定的 {plan.price_text}；"
              f"首月半價照 {plan.price_text} 的一半算。")
    else:
        print(f"{plan.label}：台灣現在 {plan.price_text}。")
    existing = offers_by_territory(sid)
    taiwan, half = half_price_point(sid, plan)
    if taiwan is None:
        missing.append(f"{plan.label}：台灣的價格表沒有 NT${half.normalize():f} 或更低的價位，沒有設首月半價。")
        counts["left"] += len(priced)
        return counts
    point_for = {**equalized_points(taiwan["id"]), "TWN": taiwan["id"]}
    print(f"{plan.label}：首月 NT${customer_price(taiwan).normalize():f}（台灣），其他地區用蘋果的等值價；"
          f"{len(priced)} 個有價格的地區。")
    made, kept, conflicts, none, refused = [], [], [], [], []
    for territory in priced:
        offers = existing.get(territory, [])
        if any(is_half_price_offer(o) for o in offers):
            kept.append(territory)
            continue
        if offers:
            # Another kind of offer (a free trial, another length...). App Store Connect lets a newer offer overwrite
            # an overlapping one, and nothing is ever replaced or deleted here: the owner decides.
            kinds = "、".join(f"{(o.get('attributes') or {}).get('offerMode')}/{(o.get('attributes') or {}).get('duration')}"
                             f"×{(o.get('attributes') or {}).get('numberOfPeriods')}" for o in offers)
            conflicts.append(f"{territory}（{kinds}）")
            continue
        if territory not in point_for:
            none.append(territory)
            continue
        if dry_run:
            made.append(territory)
            continue
        try:
            post_intro_offer(sid, territory, point_for[territory])
        except ApiError as error:
            if status(error) in (401, 403):  # the key itself: every other territory would be refused the same way
                raise
            print(f"::warning::{plan.label} {territory}：首月半價沒有建立：{error}")
            refused.append(territory)
            continue
        made.append(territory)
    verb = "會建立" if dry_run else "已建立"
    if made:
        print(f"{plan.label}：{verb} {len(made)} 個地區的首月半價：{'、'.join(made)}。")
    if kept:
        print(f"{plan.label}：{len(kept)} 個地區原本就有首月優惠（隨用隨付、一個月、一期），不動：{'、'.join(kept)}。")
    if conflicts:
        missing.append(f"{plan.label}：這些地區已經有別的推廣優惠，這裡不蓋過也不刪，請在 App Store Connect 決定："
                       f"{'、'.join(conflicts)}。")
    if none:
        missing.append(f"{plan.label}：這些地區沒有對應的等值價位，請在 App Store Connect 手動設首月半價：{'、'.join(none)}。")
    if refused:
        missing.append(f"{plan.label}：這些地區 App Store Connect 不收首月半價（原因在上面的警告），請在 App Store Connect "
                       f"確認：{'、'.join(refused)}。")
    counts.update(created=len(made), kept=len(kept), left=len(conflicts) + len(none) + len(refused))
    return counts


def intro(dry_run: bool = False) -> None:
    app = app_id()
    print_app_state(app)
    group, products = plan_group(app, [plan.product for plan in INTRO_PLANS])
    print(f"訂閱群組「{group['attributes'].get('referenceName')}」。{'（試跑：只列出會建立什麼，不寫入）' if dry_run else ''}")
    missing: list[str] = []
    summary = []
    for plan in INTRO_PLANS:
        counts = intro_for(plan, products.get(plan.product), dry_run, missing)
        summary.append((plan, counts))
    print(INTRO_REVIEW_NOTE)
    for plan, counts in summary:
        print(f"總結 {plan.label}：{'會建立' if dry_run else '新建立'} {counts['created']}、原本就有 {counts['kept']}、"
              f"沒做成 {counts['left']} 個地區。")
    print("年繳方案不設首月半價，沒有動。沒有刪除任何東西。")
    for item in missing:
        print(f"::warning::還沒完成：{item}")
    if missing:
        raise Unfinished(f"首月半價還有 {len(missing)} 項要處理，見上面的警告；其他的都做好了。")
    print("首月半價：試跑完成，沒有寫入。" if dry_run else "首月半價：這個指令能做的都做好了。")


# The offer runs to 2026-12-31 (owner 2026-12-13: 「活動期限只到十二月三十一號…要結束啊」). Apple's help says an offer
# "ends on the selected end date, with the exact time varying by region" without saying whether that day is included,
# so the end date is the next day, 2027-01-01: 12/31 is still half price everywhere. PATCH
# /v1/subscriptionIntroductoryOffers/{id} (SubscriptionIntroductoryOfferUpdateRequest) takes endDate as its only
# attribute; the help page says an offer can't be edited, so a refusal is reported, not worked around.
INTRO_END = "2027-01-01"


def intro_end(end: str = INTRO_END, dry_run: bool = False) -> None:
    app = app_id()
    group, products = plan_group(app, [plan.product for plan in INTRO_PLANS])
    print(f"首月半價的結束日設為 {end}（{'試跑，不寫入' if dry_run else '寫入'}）。")
    left: list[str] = []
    for plan in INTRO_PLANS:
        sub = products.get(plan.product)
        if sub is None:
            left.append(f"{plan.label} 不在訂閱群組裡")
            continue
        done = kept = 0
        for territory, offers in offers_by_territory(sub["id"]).items():
            for offer in offers:
                if not is_half_price_offer(offer):
                    continue
                if (offer.get("attributes") or {}).get("endDate") == end:
                    kept += 1
                    continue
                if dry_run:
                    done += 1
                    continue
                try:
                    call("PATCH", f"subscriptionIntroductoryOffers/{offer['id']}", {"data": {
                        "type": "subscriptionIntroductoryOffers", "id": offer["id"], "attributes": {"endDate": end}}})
                    done += 1
                except ApiError as error:
                    if status(error) in (401, 403):
                        raise
                    left.append(f"{plan.label} {territory}：{error}")
        print(f"總結 {plan.label}：{'會改' if dry_run else '已改'} {done}、原本就是 {end} 的 {kept} 個地區。")
    for item in left:
        print(f"::warning::沒改成：{item}")
    if left:
        raise Unfinished(f"首月半價結束日還有 {len(left)} 項沒改成，見上面的警告。")
    print("首月半價結束日：試跑完成，沒有寫入。" if dry_run else "首月半價結束日：都設好了。")


# The owner called the 年底限定 offer off on 2026-12-18 (「聖誕優惠拿掉，我不要了」, and chose 全部拿掉: the app's card and
# both stores' first month at half price). Google Play's two first-month-half offers were deactivated in Play Console
# that day. Here every half-price introductory offer of the two monthly plans is deleted with DELETE
# /v1/subscriptionIntroductoryOffers/{id} (Apple's "Delete an introductory offer for a subscription"; Apple's help page
# says an offer can't be edited once made, only deleted). The app's 年底限定 card and the plan page's 首月 line show only
# while the App Store has the offer for this Apple ID (`HolidayIntroNotice`, `MemberPage.introCopy`), so they go with it.
def intro_delete(dry_run: bool = False) -> None:
    app = app_id()
    group, products = plan_group(app, [plan.product for plan in INTRO_PLANS])
    print(f"刪除月繳的首月半價（{'試跑，不寫入' if dry_run else '寫入'}）。")
    left: list[str] = []
    for plan in INTRO_PLANS:
        sub = products.get(plan.product)
        if sub is None:
            left.append(f"{plan.label} 不在訂閱群組裡")
            continue
        done = 0
        taiwan = False
        for territory, offers in offers_by_territory(sub["id"]).items():
            for offer in offers:
                if not is_half_price_offer(offer):
                    continue
                if not dry_run:
                    try:
                        call("DELETE", f"subscriptionIntroductoryOffers/{offer['id']}")
                    except ApiError as error:
                        if status(error) in (401, 403):
                            raise
                        left.append(f"{plan.label} {territory}：{error}")
                        continue
                done += 1
                taiwan = taiwan or territory == "TWN"
        print(f"總結 {plan.label}：{'會刪' if dry_run else '已刪'} {done} 個地區（台灣{'在內' if taiwan else '不在內'}）。")
    for item in left:
        print(f"::warning::沒刪成：{item}")
    if left:
        raise Unfinished(f"首月半價還有 {len(left)} 項沒刪成，見上面的警告。")
    print("首月半價：試跑完成，沒有寫入。" if dry_run else "首月半價：都刪掉了。")


# finish2: the last step of resubmit2 without the web page. The App Review notes come from a template in the repo with
# the challenge code left out ({CHALLENGE_CODE}); the code is read from the notes already in App Store Connect, so it
# never sits in the public repo or a log. Items: the 2.0 version plus the subscription items the canceled submission
# held, whose ids are only in the item ids ("<submission>|<kind>|<id>", base64): kind 18 = subscription versions,
# 19 = the group's version (what App Store Connect showed for the 4 subscriptions and the group). It sends only when
# the version and all those items went in; otherwise nothing is sent.
NOTES_TEMPLATE = pathlib.Path(__file__).resolve().parent.parent / "docs" / "listing-2.0" / "review-notes.template.txt"
ITEM_KINDS = {"18": ("subscriptionVersion", "subscriptionVersions"), "19": ("subscriptionGroupVersion", "subscriptionGroupVersions")}


def decoded_item(item_id: str) -> tuple[str, str] | None:
    try:
        raw = base64.b64decode(item_id + "=" * (-len(item_id) % 4)).decode()
    except (ValueError, UnicodeDecodeError):
        return None
    parts = raw.split("|")
    return (parts[1], parts[2]) if len(parts) == 3 else None


def filled_notes(old: str) -> str | None:
    codes = set(re.findall(r"(?<!\d)(\d{6})(?!\d)", old))
    if len(codes) != 1 or not NOTES_TEMPLATE.exists():
        return None
    notes = NOTES_TEMPLATE.read_text(encoding="utf-8").strip().replace("{CHALLENGE_CODE}", codes.pop())
    return notes if len(notes.encode("utf-8")) <= REVIEW_NOTES_BYTES else None


def finish2(dry_run: bool = False) -> None:
    app = app_id()
    versions = call("GET", f"apps/{app}/appStoreVersions?filter[platform]=IOS&filter[versionString]={NEW_VERSION}")["data"]
    if len(versions) != 1:
        raise ApiError(f"找不到唯一的 iOS {NEW_VERSION} 版本（{len(versions)} 個）；什麼都沒改。")
    vid = versions[0]["id"]
    print(f"版本 {NEW_VERSION}（{vid}）：{version_state(versions[0])}")
    build = call("GET", f"appStoreVersions/{vid}/build").get("data") or {}
    print(f"組建：{(build.get('attributes') or {}).get('version') or '沒有'}")
    if not build:
        raise ApiError("版本沒有組建；什麼都沒改。")

    detail = review_detail(vid)
    old_notes = ((detail or {}).get("attributes") or {}).get("notes") or ""
    notes = filled_notes(old_notes)
    if notes is None:
        print("::warning::審查備註裡找不到唯一的挑戰碼（或範本不在），審查備註不動。")
    elif notes == old_notes:
        print("審查備註：已經是新的。")
    elif dry_run:
        print(f"審查備註：會換成新的（{len(notes.encode('utf-8'))} bytes，內容不印出）。")
    else:
        call("PATCH", f"appStoreReviewDetails/{detail['id']}",
             {"data": {"type": "appStoreReviewDetails", "id": detail["id"], "attributes": {"notes": notes}}})
        print(f"審查備註：已換成新的（{len(notes.encode('utf-8'))} bytes，內容不印出）。")

    draft = call("GET", f"reviewSubmissions/{DRAFT_SUBMISSION}")["data"]
    state = draft["attributes"].get("state")
    print(f"草稿 {DRAFT_SUBMISSION}：{state}")
    if state != "READY_FOR_REVIEW":
        raise ApiError(f"草稿是 {state}，不是還沒送出的草稿；不送。")
    for item in listing(f"reviewSubmissions/{DRAFT_SUBMISSION}/items?limit=200")[0]:
        print(f"  已在草稿裡：種類 {(decoded_item(item['id']) or ('?', '?'))[0]}，{item['attributes'].get('state')}")
    wanted = [("appStoreVersion", {"type": "appStoreVersions", "id": vid})]
    for item in listing(f"reviewSubmissions/{OLD_SUBMISSION}/items?limit=200")[0]:
        kind = decoded_item(item["id"])
        if kind and kind[0] in ITEM_KINDS:
            key, kind_type = ITEM_KINDS[kind[0]]
            wanted.append((key, {"type": kind_type, "id": kind[1]}))
    print(f"要放進草稿：版本 1 個、訂閱項目 {len(wanted) - 1} 個")
    if len(wanted) != 6:
        raise ApiError(f"舊送審裡讀到的訂閱項目是 {len(wanted) - 1} 個，不是 5 個（4 個訂閱＋群組）；不送。")
    if dry_run:
        print("試跑完成，沒有寫入。")
        return
    failed = []
    for key, ref in wanted:
        try:
            add_item(DRAFT_SUBMISSION, key, ref)
            print(f"  加入 {key}")
        except ApiError as error:
            if status(error) == 409:
                print(f"  {key} 已經在裡面（{error}）")
                continue
            failed.append(key)
            print(f"::warning::{key} 加不進去：{error}")
    if failed:
        raise Unfinished(f"{len(failed)} 個項目加不進草稿（{', '.join(failed)}），沒有送出；最後一步要在網頁做。")
    answer = call("PATCH", f"reviewSubmissions/{DRAFT_SUBMISSION}", {"data": {"type": "reviewSubmissions",
                  "id": DRAFT_SUBMISSION, "attributes": {"submitted": True}}})
    print(f"已送出：送審狀態 {((answer.get('data') or {}).get('attributes') or {}).get('state')}")


def beta_status() -> None:
    """Read only: the newest builds' TestFlight state (buildBetaDetails.internalBuildState) and the internal groups."""
    app = app_id()
    for build in call("GET", f"builds?filter[app]={app}&sort=-uploadedDate&limit=4&include=buildBetaDetail")["data"]:
        a = build["attributes"]
        detail = call("GET", f"builds/{build['id']}/buildBetaDetail").get("data") or {}
        d = detail.get("attributes") or {}
        print(f"組建 {a.get('version')}：{a.get('processingState')}，過期 {a.get('expired')}，到期 {a.get('expirationDate')}，"
              f"內部測試 {d.get('internalBuildState')}，外部測試 {d.get('externalBuildState')}")
    for group in call("GET", f"betaGroups?filter[app]={app}&limit=50")["data"]:
        g = group["attributes"]
        print(f"測試群組 {g.get('name')}：內部 {g.get('isInternalGroup')}，自動拿到所有組建 {g.get('hasAccessToAllBuilds')}")


def picture_argument(argv: list[str], index: int) -> str | None:
    """A picture given on the command line; "-" (or nothing) for none."""
    value = argv[index] if len(argv) > index else ""
    return None if value in ("", "-") else value


# listing: the 1.0 product page (使用者 2026-12-09 「定稿」): the text and the screenshots of the version still being
# prepared. The folder holds description.txt, keywords.txt, promo.txt and the pictures in 6.9/ (1320×2868) and 6.3/
# (1206×2622), uploaded in file-name order. A set that already has pictures is emptied first: only the version not yet
# sent for review is touched, never a version under review or on sale.
EDITABLE = {"PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED", "REJECTED", "METADATA_REJECTED", "INVALID_BINARY"}
# Folder → screenshotDisplayType. The API has no 6.9-inch name: the largest iPhone set (1290×2796 and 1320×2868) is
# APP_IPHONE_67; 1206×2622 belongs to the 6.1-inch (Dynamic Island, medium) set.
SHOT_SETS = (("6.9", "APP_IPHONE_67"), ("6.3", "APP_IPHONE_61"))


def editable_version(app: str) -> dict:
    versions = call("GET", f"apps/{app}/appStoreVersions?filter[platform]=IOS&limit=20")["data"]
    for version in versions:
        state = version["attributes"].get("appVersionState") or version["attributes"].get("appStoreState")
        if state in EDITABLE:
            print(f"版本 {version['attributes']['versionString']}（{state}）")
            return version
    states = ", ".join(f"{v['attributes']['versionString']}={v['attributes'].get('appStoreState')}" for v in versions)
    raise ApiError(f"沒有還能改的 iOS 版本（{states or '一個都沒有'}）。")


def upload_screenshot(set_id: str, path: pathlib.Path) -> str:
    data = path.read_bytes()
    made = call("POST", "appScreenshots", {"data": {"type": "appScreenshots",
        "attributes": {"fileName": path.name, "fileSize": len(data)},
        "relationships": {"appScreenshotSet": {"data": {"type": "appScreenshotSets", "id": set_id}}}}})["data"]
    for operation in made["attributes"].get("uploadOperations") or []:
        send_part(operation, data)
    call("PATCH", f"appScreenshots/{made['id']}", {"data": {"type": "appScreenshots", "id": made["id"],
        "attributes": {"uploaded": True, "sourceFileChecksum": hashlib.md5(data).hexdigest()}}})
    for _ in range(60):
        state = (call("GET", f"appScreenshots/{made['id']}")["data"]["attributes"].get("assetDeliveryState") or {})
        if state.get("state") == "COMPLETE":
            print(f"  {path.name}: 上傳完成")
            return made["id"]
        if state.get("state") == "FAILED":
            raise ApiError(f"{path.name} 被 App Store Connect 退回：{state.get('errors')}")
        time.sleep(5)
    print(f"::warning::{path.name} 還在處理中，App Store Connect 稍後會顯示。")
    return made["id"]


# The store text files of a listing folder and the version field each one fills.
LISTING_FILES = (("description", "description.txt"), ("keywords", "keywords.txt"), ("promotionalText", "promo.txt"))


def listing_texts(root: pathlib.Path) -> dict[str, str]:
    """{field: text} of the listing files the folder has, checked before anything is sent. Apple's Platform version
    information page (https://developer.apple.com/help/app-store-connect/reference/app-information/platform-version-information):
    a description of at most 4000 characters, promotional text of at most 170; keywords "up to 100 bytes", which is
    only checked here in characters (App Store Connect has the last word on a Chinese list)."""
    texts = {}
    for field, name in LISTING_FILES:
        path = root / name
        if path.exists():
            texts[field] = path.read_text(encoding="utf-8").strip()
    if len(texts.get("description", "")) > 4000 or len(texts.get("promotionalText", "")) > 170:
        raise ApiError("描述最多 4000 字、宣傳文字最多 170 字。")
    if len(texts.get("keywords", "")) > 100:
        raise ApiError("關鍵字最多 100 字。")
    return texts


def zh_hant_localization(version_id: str) -> dict:
    locs = call("GET", f"appStoreVersions/{version_id}/appStoreVersionLocalizations")["data"]
    print("語言：" + ", ".join(l["attributes"]["locale"] for l in locs))
    loc = next((l for l in locs if l["attributes"]["locale"] == "zh-Hant"), None)
    if loc is None:
        raise ApiError("這個版本沒有繁體中文（zh-Hant）的商店資料。")
    return loc


def product_page(folder: str) -> None:
    root = pathlib.Path(folder)
    texts = listing_texts(root)
    app = app_id()
    version = editable_version(app)
    loc = zh_hant_localization(version["id"])
    if texts:
        call("PATCH", f"appStoreVersionLocalizations/{loc['id']}",
             {"data": {"type": "appStoreVersionLocalizations", "id": loc["id"], "attributes": texts}})
        print("文字已更新：" + ", ".join(f"{k} {len(v)} 字" for k, v in texts.items()))
    sets = call("GET", f"appStoreVersionLocalizations/{loc['id']}/appScreenshotSets?limit=50")["data"]
    print("現有截圖組：" + (", ".join(s["attributes"]["screenshotDisplayType"] for s in sets) or "沒有"))
    for sub, display in SHOT_SETS:
        pictures = sorted(p for p in (root / sub).glob("*.png") if not p.name.startswith("_"))
        if not pictures:
            continue
        found = next((s for s in sets if s["attributes"]["screenshotDisplayType"] == display), None)
        if found is None:
            found = call("POST", "appScreenshotSets", {"data": {"type": "appScreenshotSets",
                "attributes": {"screenshotDisplayType": display},
                "relationships": {"appStoreVersionLocalization": {"data": {"type": "appStoreVersionLocalizations", "id": loc["id"]}}}}})["data"]
        old = call("GET", f"appScreenshotSets/{found['id']}/appScreenshots?limit=50")["data"]
        for shot in old:
            call("DELETE", f"appScreenshots/{shot['id']}")
        print(f"{display}（{sub}）：拿掉舊的 {len(old)} 張，上傳 {len(pictures)} 張")
        ids = [upload_screenshot(found["id"], p) for p in pictures]
        call("PATCH", f"appScreenshotSets/{found['id']}/relationships/appScreenshots",
             {"data": [{"type": "appScreenshots", "id": i} for i in ids]})
    print("商店頁完成。")


# resubmit2: 1.0 (build 3.32), waiting for review, is withdrawn and goes back as version 2.0 with the newest 2.0 build
# (owner 2026-12-13). See the module docstring for what Apple's documentation says about each step.
OLD_SUBMISSION = "6cdc7cad-93cc-47ce-9c9f-f1d25ac35917"
DRAFT_SUBMISSION = "4874c465-d613-4cdd-a9c8-b855b05be339"
OLD_VERSION, NEW_VERSION = "1.0", "2.0"
# A submission in these states can still be canceled; CANCELING or COMPLETE means an earlier run (or the owner) already
# did. Anything else (READY_FOR_REVIEW, UNRESOLVED_ISSUES, COMPLETING) is a surprise and nothing is changed.
CANCELLABLE = {"WAITING_FOR_REVIEW", "IN_REVIEW"}
ALREADY_CANCELED = {"CANCELING", "COMPLETE"}
IN_REVIEW_STATES = {"WAITING_FOR_REVIEW", "IN_REVIEW"}
# Version states (AppStoreVersionState) after which waiting is pointless: the version was approved or is live.
APPROVED_STATES = {"PENDING_DEVELOPER_RELEASE", "PENDING_APPLE_RELEASE", "PROCESSING_FOR_APP_STORE", "READY_FOR_SALE",
                   "PREORDER_READY_FOR_SALE", "REPLACED_WITH_NEW_VERSION", "REMOVED_FROM_SALE",
                   "DEVELOPER_REMOVED_FROM_SALE", "ACCEPTED"}
# Review submission item relationships (ReviewSubmissionItem.Relationships): the app version, the subscriptions and the
# group (as their version objects), and the kinds this app does not use, read only to recognise them.
SUBSCRIPTION_KEYS = ("subscriptionVersion", "subscriptionGroupVersion", "inAppPurchaseVersion")
ITEM_KEYS = ("appStoreVersion", *SUBSCRIPTION_KEYS, "appEvent", "appCustomProductPageVersion",
             "appStoreVersionExperiment", "appStoreVersionExperimentV2")
WAIT_SECONDS, POLL_SECONDS = 300, 15
# App Store Connect Help: "The Notes field can contain up to 4000 bytes."
REVIEW_NOTES_BYTES = 4000
GROUP_PAGE = "https://appstoreconnect.apple.com/apps/6822974128/distribution/subscription-groups/22575783"


def version_state(version: dict) -> str | None:
    return version["attributes"].get("appVersionState") or version["attributes"].get("appStoreState")


def newest_build(app: str, marketing: str) -> dict:
    """The newest processed, unexpired build of that marketing version (GET /v1/builds filters)."""
    # Read without the state filters and pick here: the filtered query once came back empty a minute after it
    # listed two VALID builds, so every build of the version is printed with its state.
    seen = call("GET", f"builds?filter[app]={app}&filter[preReleaseVersion.version]={urllib.parse.quote(marketing)}"
                       f"&sort=-uploadedDate&limit=10")["data"]
    for build in seen:
        a = build["attributes"]
        print(f"  組建 {a.get('version')}（{build['id']}）：{a.get('processingState')}，上傳 {a.get('uploadedDate')}，"
              f"過期 {a.get('expired')}，usesNonExemptEncryption {a.get('usesNonExemptEncryption')}")
    builds = [b for b in seen if b["attributes"].get("processingState") == "VALID" and not b["attributes"].get("expired")]
    if not builds:
        raise ApiError(f"TestFlight 沒有版本 {marketing} 處理完成（VALID）的組建；什麼都沒改。")
    return builds[0]


def items_of(submission_id: str) -> list:
    """A submission's items with what each one points to (the relationships only carry their ids when included)."""
    # App Store Connect refuses both experiment relationships in one include (HTTP 400, 2026-12-17): the old one is left
    # out first, then both, before reading the items without what they point to.
    for keys in (ITEM_KEYS, tuple(k for k in ITEM_KEYS if k != "appStoreVersionExperiment"),
                 tuple(k for k in ITEM_KEYS if not k.startswith("appStoreVersionExperiment"))):
        try:
            return listing(f"reviewSubmissions/{submission_id}/items?include={','.join(keys)}&limit=200")[0]
        except ApiError as error:
            if status(error) != 400:
                raise
            print(f"::warning::送審項目讀不到指向什麼（{error}），少帶一些關聯再讀。")
    return listing(f"reviewSubmissions/{submission_id}/items?limit=200")[0]


def item_target(item: dict) -> tuple[str, dict] | None:
    """(relationship, {type, id}) of what a review submission item is, or None when the answer does not say."""
    for key in ITEM_KEYS:
        data = ((item.get("relationships") or {}).get(key) or {}).get("data")
        if isinstance(data, dict) and data.get("id"):
            return key, {"type": data.get("type"), "id": data["id"]}
    return None


def target_key(item: dict) -> tuple[str, str] | None:
    """(relationship, id) of an item, for comparing items of two submissions."""
    target = item_target(item)
    return (target[0], target[1]["id"]) if target else None


def read_submission(label: str, submission_id: str) -> tuple[dict | None, list]:
    try:
        submission = call("GET", f"reviewSubmissions/{submission_id}")["data"]
    except ApiError as error:
        if status(error) != 404:
            raise
        print(f"{label} {submission_id}：找不到。")
        return None, []
    a = submission["attributes"]
    print(f"{label} {submission_id}：{a.get('state')}（{a.get('platform')}，送出 {a.get('submittedDate') or '還沒送出'}）")
    items = items_of(submission_id)
    for item in items:
        target = item_target(item)
        what = f"{target[0]} {target[1]['id']}" if target else "（回覆沒說是什麼）"
        print(f"  項目 {item['id']}：{item['attributes'].get('state')}，{what}")
    if not items:
        print("  沒有項目。")
    return submission, items


def read_version(version_id: str) -> dict:
    return call("GET", f"appStoreVersions/{version_id}")["data"]


def wait_until_editable(version_id: str) -> dict:
    """The version once App Store Connect lets it change again after the cancel (about five minutes at most)."""
    deadline = time.time() + WAIT_SECONDS
    while True:
        version = read_version(version_id)
        state = version_state(version)
        print(f"  版本 {version['attributes'].get('versionString')}：{state}")
        if state in EDITABLE:
            return version
        if state in APPROVED_STATES:
            raise ApiError(f"版本狀態是 {state}（已經核准或上架），不能改成 2.0；停下來，請看 App Store Connect。")
        if time.time() > deadline:
            raise ApiError(f"撤回後等了 {WAIT_SECONDS // 60} 分鐘，版本還是 {state}，還不能改；可以稍後再跑一次，已經做好的不會重做。")
        time.sleep(POLL_SECONDS)


def review_detail(version_id: str) -> dict | None:
    try:
        return call("GET", f"appStoreVersions/{version_id}/appStoreReviewDetail").get("data")
    except ApiError as error:
        if status(error) != 404:
            raise
        return None


def update_texts(version_id: str, texts: dict, notes: str | None, dry_run: bool) -> None:
    """Step 5: the zh-Hant description/keywords/promotional text and the App Review notes, only what differs. The
    notes are never printed (they hold the review challenge code), only their size."""
    if texts:
        loc = zh_hant_localization(version_id)
        changes = {}
        for field, text in texts.items():
            old = loc["attributes"].get(field) or ""
            if old == text:
                print(f"  {field}：不變（{len(text)} 字）")
            else:
                print(f"  {field}：{'會改' if dry_run else '改'}成新的（{len(old)} 字 → {len(text)} 字）")
                changes[field] = text
        if changes and not dry_run:
            call("PATCH", f"appStoreVersionLocalizations/{loc['id']}",
                 {"data": {"type": "appStoreVersionLocalizations", "id": loc["id"], "attributes": changes}})
            print("  商店文字已更新。")
    if notes is None:
        return
    detail = review_detail(version_id)
    old = ((detail or {}).get("attributes") or {}).get("notes") or ""
    size = f"{len(old.encode('utf-8'))} → {len(notes.encode('utf-8'))} bytes，內容不印出"
    if old == notes:
        print(f"  審查備註：不變（{len(notes.encode('utf-8'))} bytes）")
    elif dry_run:
        print(f"  審查備註：會更新（{size}）")
    elif detail is None:
        call("POST", "appStoreReviewDetails", {"data": {"type": "appStoreReviewDetails", "attributes": {"notes": notes},
             "relationships": {"appStoreVersion": {"data": {"type": "appStoreVersions", "id": version_id}}}}})
        print(f"  審查備註：建立（{size}）")
    else:
        call("PATCH", f"appStoreReviewDetails/{detail['id']}",
             {"data": {"type": "appStoreReviewDetails", "id": detail["id"], "attributes": {"notes": notes}}})
        print(f"  審查備註：已更新（{size}）")


def add_item(submission_id: str, key: str, ref: dict) -> None:
    call("POST", "reviewSubmissionItems", {"data": {"type": "reviewSubmissionItems", "relationships": {
        "reviewSubmission": {"data": {"type": "reviewSubmissions", "id": submission_id}}, key: {"data": ref}}}})


def web_step(submission_id: str | None) -> str:
    where = f"「iOS 提交項目草稿」（{submission_id}）" if submission_id else "iOS 的提交項目草稿"
    return (f"最後一步請在 App Store Connect 網頁做：打開 App 審查裡的{where}，確認裡面有 {NEW_VERSION} 版本；到訂閱群組"
            f"「會員方案」（{GROUP_PAGE}）按「新增以供審查」，把群組和 4 個訂閱加進同一份草稿，再按「提交以供審查」。"
            f"蘋果文件寫第一次的訂閱要跟 App 版本一起、在 App Store Connect 網頁送審；只送版本不送訂閱是錯的，所以這裡沒有送出。")


def resubmit2(dry_run: bool = False, texts_dir: str | None = None) -> None:
    print("試跑：只讀取、列出會做什麼，不寫入。" if dry_run else f"撤回 {OLD_VERSION} 的送審，改成 {NEW_VERSION} 重新送審。")
    # Local files first: a text that is too long stops the run before App Store Connect is even asked.
    texts, notes = {}, None
    if texts_dir:
        root = pathlib.Path(texts_dir)
        if not root.is_dir():
            raise ApiError(f"找不到文字資料夾 {texts_dir}。")
        texts = listing_texts(root)
        path = root / "review-notes.txt"
        if path.exists() and path.read_text(encoding="utf-8").strip():
            notes = path.read_text(encoding="utf-8").strip()
            if len(notes.encode("utf-8")) > REVIEW_NOTES_BYTES:
                raise ApiError(f"審查備註最多 {REVIEW_NOTES_BYTES} bytes（現在 {len(notes.encode('utf-8'))}）；什麼都沒改。")
        else:
            print("::warning::沒有審查備註（review-notes.txt），審查備註維持原樣。")
        print("要寫的文字：" + (", ".join(f"{k} {len(v)} 字" for k, v in texts.items()) or "沒有") +
              (f"；審查備註 {len(notes.encode('utf-8'))} bytes" if notes else ""))
    app = app_id()

    print(f"步驟 1：TestFlight 上最新的 {NEW_VERSION} 組建")
    build = newest_build(app, NEW_VERSION)
    print(f"  要用：組建 {build['attributes'].get('version')}（{build['id']}）")

    print("目前的 iOS 版本")
    versions = listing(f"apps/{app}/appStoreVersions?filter[platform]=IOS&limit=200")[0]
    for v in versions:
        print(f"  版本 {v['attributes'].get('versionString')}（{v['id']}）：{version_state(v)}")
    old = [v for v in versions if v["attributes"].get("versionString") == OLD_VERSION]
    new = [v for v in versions if v["attributes"].get("versionString") == NEW_VERSION]
    if old and new:
        raise ApiError(f"已經另外有一個 {NEW_VERSION} 版本（{new[0]['id']}），不知道要用哪一個；什麼都沒改，請看 App Store Connect。")
    if len(old) + len(new) != 1:
        raise ApiError(f"找不到唯一的 {OLD_VERSION}（或已改名的 {NEW_VERSION}）版本；什麼都沒改。")
    version = (old or new)[0]
    vid = version["id"]

    print("送審狀態")
    old_sub, old_items = read_submission("要撤回的送審", OLD_SUBMISSION)
    draft, draft_items = read_submission("草稿送審", DRAFT_SUBMISSION)
    if old_sub is None:
        raise ApiError(f"找不到送審 {OLD_SUBMISSION}；什麼都沒改。")
    others = [s for s in listing(f"reviewSubmissions?filter[app]={app}&filter[platform]=IOS&limit=200")[0]
              if s["id"] not in (OLD_SUBMISSION, DRAFT_SUBMISSION) and s["attributes"].get("state") in OPEN_SUBMISSIONS]
    for s in others:
        print(f"  另一個進行中的送審 {s['id']}：{s['attributes'].get('state')}")
    if others:
        raise ApiError("還有別的進行中的 iOS 送審，不知道該放哪裡；什麼都沒改，請看 App Store Connect。")
    old_state = old_sub["attributes"].get("state")
    if old_state not in OPEN_SUBMISSIONS and version_state(version) in IN_REVIEW_STATES:
        print(f"版本 {version['attributes'].get('versionString')} 已經是 {version_state(version)}，舊的送審已結束：已經重新送審過了，什麼都沒改。")
        return
    if old_state not in OPEN_SUBMISSIONS and version_state(version) == "READY_FOR_REVIEW":
        print(f"::warning::版本已經放進送審草稿（上一次停在最後一步）。{web_step(None)}")
        raise Unfinished("版本已經在送審草稿裡，等網頁上的最後一步；什麼都沒改。")

    # What the old submission held besides the version: brought into the new one.
    carried, left_behind = [], []
    for item in old_items:
        target = item_target(item)
        if target and target[0] == "appStoreVersion":
            if target[1]["id"] != vid:
                raise ApiError(f"舊送審裡的版本是 {target[1]['id']}，不是 {vid}；什麼都沒改。")
        elif target and target[0] in SUBSCRIPTION_KEYS:
            carried.append(target)
        else:
            left_behind.append(item["id"])
    print(f"舊送審裡要一起帶過去的訂閱項目：{len(carried)} 個" + (f"；認不出來、帶不過去的：{', '.join(left_behind)}" if left_behind else ""))
    if left_behind or not carried:
        print("::warning::舊送審裡的訂閱項目沒辦法全部認出來；版本會放進草稿，但不會自動送出。")

    # The draft (never sent) is used instead of a second one when it holds nothing but what goes in anyway.
    use_draft, web_finish = None, False
    if draft is not None and draft["attributes"].get("state") == "READY_FOR_REVIEW":
        wanted = {("appStoreVersion", vid)} | {(k, r["id"]) for k, r in carried}
        foreign = [i["id"] for i in draft_items if target_key(i) not in wanted]
        if foreign:
            # Apple's answer leaves these items' targets out, so they can't be told apart from what goes in; the
            # draft is left alone and the submission is finished on the web page, where they are named.
            web_finish = True
            print(f"::warning::草稿 {DRAFT_SUBMISSION} 裡有認不出來的項目（{', '.join(foreign)}），不動它；"
                  "撤回、改版本號、換組建、改文字照做，最後送出改在網頁做。")
        else:
            use_draft = DRAFT_SUBMISSION
        if use_draft:
            print(f"草稿 {DRAFT_SUBMISSION} 沒送出過、裡面只有要送的東西（或是空的）：會把項目放進這份草稿，不另外建一份。")

    print(f"步驟 2：撤回送審 {OLD_SUBMISSION}（{old_state}）")
    if old_state in CANCELLABLE:
        if dry_run:
            print("  會撤回（canceled = true）。")
        else:
            answer = call("PATCH", f"reviewSubmissions/{OLD_SUBMISSION}", {"data": {"type": "reviewSubmissions",
                          "id": OLD_SUBMISSION, "attributes": {"canceled": True}}})
            print(f"  已撤回，送審狀態 {((answer.get('data') or {}).get('attributes') or {}).get('state')}")
    elif old_state in ALREADY_CANCELED:
        print("  已經撤回過了。")
    else:
        raise ApiError(f"送審 {OLD_SUBMISSION} 是 {old_state}，不是可以撤回的狀態；什麼都沒改。")
    if dry_run:
        print(f"  （試跑不等；實際會等版本變成可以修改的狀態，最多 {WAIT_SECONDS // 60} 分鐘）")
    else:
        version = wait_until_editable(vid)

    print(f"步驟 3：版本號 {version['attributes'].get('versionString')} → {NEW_VERSION}")
    if version["attributes"].get("versionString") == OLD_VERSION:
        if dry_run:
            print(f"  會把 versionString 改成 {NEW_VERSION}。")
        else:
            call("PATCH", f"appStoreVersions/{vid}", {"data": {"type": "appStoreVersions", "id": vid,
                 "attributes": {"versionString": NEW_VERSION}}})
            version = read_version(vid)
            if version["attributes"].get("versionString") != NEW_VERSION:
                raise ApiError(f"改了版本號，讀回來還是 {version['attributes'].get('versionString')}；停下來。")
            print(f"  已改成 {NEW_VERSION}。")
    else:
        print(f"  已經是 {NEW_VERSION}。")

    print(f"步驟 4：版本換成組建 {build['attributes'].get('version')}")
    current = (call("GET", f"appStoreVersions/{vid}/build").get("data") or {})
    if current.get("id") == build["id"]:
        print("  已經是這個組建。")
    else:
        print(f"  現在的組建：{(current.get('attributes') or {}).get('version') or current.get('id') or '沒有'}")
        if dry_run:
            print(f"  會換成組建 {build['attributes'].get('version')}（{build['id']}）。")
        else:
            call("PATCH", f"appStoreVersions/{vid}/relationships/build", {"data": {"type": "builds", "id": build["id"]}})
            print(f"  已換成組建 {build['attributes'].get('version')}。")

    if texts or notes is not None:
        print("步驟 5：商店文字和審查備註")
        update_texts(vid, texts, notes, dry_run)
    else:
        print("步驟 5：沒有給 --texts，商店文字和審查備註不動。")

    print("步驟 6：送審")
    if web_finish:
        print(f"  {'會' if dry_run else ''}停在送出前：草稿 {DRAFT_SUBMISSION} 有認不出來的項目，送出改在網頁做——"
              f"打開 App Store Connect 的 {NEW_VERSION} 版本頁按「新增以供審查」，訂閱群組 {GROUP_PAGE}，最後「提交以供審查」。")
        if dry_run:
            print("試跑完成，沒有寫入。")
            return
        raise Unfinished(f"{NEW_VERSION} 已經準備好（撤回、版本號、組建、文字），最後送出要在網頁做。")
    have = {target_key(i) for i in (draft_items if use_draft else [])} - {None}
    version_ref = {"type": "appStoreVersions", "id": vid}
    to_add = [("appStoreVersion", version_ref)] if ("appStoreVersion", vid) not in have else []
    to_add += [(k, r) for k, r in carried if (k, r["id"]) not in have]
    if dry_run:
        print(f"  會{'用草稿 ' + use_draft if use_draft else '建立一份新的 iOS 送審'}，加入：" +
              (", ".join(f"{k} {r['id']}" for k, r in to_add) or "（都已經在裡面）"))
        print("  訂閱項目都加得進去、讀回來也都在，才會送出；蘋果拒絕訂閱項目就停在送出前，最後一步改在網頁做。")
        print("試跑完成，沒有寫入。")
        return
    submission_id = use_draft
    if submission_id is None:
        made = call("POST", "reviewSubmissions", {"data": {"type": "reviewSubmissions", "attributes": {"platform": "IOS"},
                    "relationships": {"app": {"data": {"type": "apps", "id": app}}}}})["data"]
        submission_id = made["id"]
        print(f"  建立了新的 iOS 送審 {submission_id}。")
    refused = []
    for key, ref in to_add:
        try:
            add_item(submission_id, key, ref)
            print(f"  加入 {key} {ref['id']}")
        except ApiError as error:
            if key == "appStoreVersion":
                raise ApiError(f"版本 {NEW_VERSION} 加不進送審 {submission_id}：{error}") from None
            refused.append(key)
            print(f"::warning::{key} {ref['id']} 加不進去：{error}")
    _, now_items = read_submission("送審（加完項目）", submission_id)
    present = {target_key(i) for i in now_items} - {None}
    expected = {("appStoreVersion", vid)} | {(k, r["id"]) for k, r in carried}
    if refused or left_behind or not carried or not expected <= present:
        print(f"準備好的：版本 {NEW_VERSION}、組建 {build['attributes'].get('version')}"
              f"{'、商店文字' if texts else ''}{'、審查備註' if notes else ''}，版本已放進送審草稿 {submission_id}。")
        print(f"::warning::{web_step(submission_id)}")
        raise Unfinished("訂閱沒辦法用 API 跟版本放在一起，沒有送出；最後一步請在 App Store Connect 網頁做（見上面的警告）。")
    call("PATCH", f"reviewSubmissions/{submission_id}", {"data": {"type": "reviewSubmissions", "id": submission_id,
         "attributes": {"submitted": True}}})
    print(f"  已送出送審 {submission_id}。")
    read_submission("送出後", submission_id)
    print(f"送出後 版本 {NEW_VERSION}：{version_state(read_version(vid))}")


# resubmit3 (owner 2026-12-17: 「苹果那边赶快送审」): 2.0 was rejected (2.1(a), Sign in with Apple did nothing on iPad);
# its submission stands at UNRESOLVED_ISSUES with the version item REJECTED and the subscriptions still in it. App Store
# Connect Help, "Manage a submission with unresolved issues": edit the rejected item, then "Resubmit to App Review"
# from the same submission ("When a submission has a status of Unresolved Issues, you can't add more items to it").
# The API has no page for that workflow; PATCH /v1/reviewSubmissions/{id} takes `submitted` (ReviewSubmissionUpdateRequest),
# which is what resubmitting the same submission is taken to be here. If App Store Connect refuses it, nothing else is
# sent and the run says to press "Resubmit to App Review" on the web page. Steps: the newest VALID 2.0 build, newer
# than the one the version has, is attached; the store texts and the review notes (the repo template, with the challenge
# code read from the notes already there) are written where they differ; then the submission is resubmitted.
REJECTED_STATES = {"REJECTED", "METADATA_REJECTED", "DEVELOPER_REJECTED"}


def resubmit3(dry_run: bool = False, texts_dir: str | None = None) -> None:
    print("試跑：只讀取、列出會做什麼，不寫入。" if dry_run else f"被退件的 {NEW_VERSION} 換新組建、更新文字後重新送審。")
    texts = listing_texts(pathlib.Path(texts_dir)) if texts_dir else {}
    app = app_id()
    versions = [v for v in listing(f"apps/{app}/appStoreVersions?filter[platform]=IOS&limit=200")[0]
                if v["attributes"].get("versionString") == NEW_VERSION]
    if len(versions) != 1:
        raise ApiError(f"找不到唯一的 iOS {NEW_VERSION} 版本（{len(versions)} 個）；什麼都沒改。")
    version = versions[0]
    vid, state = version["id"], version_state(version)
    print(f"版本 {NEW_VERSION}（{vid}）：{state}")
    if state in IN_REVIEW_STATES:
        print("已經在等審或審查中：已經重新送審過了，什麼都沒改。")
        return
    # Attaching a new build moves a rejected version to PREPARE_FOR_SUBMISSION (2026-12-17), so a second run after the
    # last step was refused starts from there; the unresolved submission below still has to hold the version.
    if state not in REJECTED_STATES | {"PREPARE_FOR_SUBMISSION"}:
        raise ApiError(f"版本是 {state}，不是被退件的狀態；什麼都沒改，請看 App Store Connect。")

    subs = [s for s in listing(f"reviewSubmissions?filter[app]={app}&filter[platform]=IOS&limit=200")[0]
            if s["attributes"].get("state") == "UNRESOLVED_ISSUES"]
    if len(subs) != 1:
        raise ApiError(f"找不到唯一一份「待解決問題」的 iOS 送審（{len(subs)} 份）；什麼都沒改。")
    sid = subs[0]["id"]
    _, items = read_submission("被退件的送審", sid)
    if ("appStoreVersion", vid) not in {target_key(i) for i in items}:
        raise ApiError(f"送審 {sid} 裡沒有版本 {vid}；什麼都沒改。")

    print(f"步驟 1：TestFlight 上最新的 {NEW_VERSION} 組建")
    build = newest_build(app, NEW_VERSION)
    current = call("GET", f"appStoreVersions/{vid}/build").get("data") or {}
    print(f"  版本現在的組建：{(current.get('attributes') or {}).get('version') or '沒有'}；最新：{build['attributes'].get('version')}")
    attached = current.get("id") == build["id"]
    if attached and state in REJECTED_STATES:
        raise ApiError("TestFlight 沒有比被退件那個更新的組建（新組建可能還在處理）；什麼都沒改。")

    old_notes = ((review_detail(vid) or {}).get("attributes") or {}).get("notes") or ""
    notes = filled_notes(old_notes)
    if notes is None:
        print("::warning::審查備註裡找不到唯一的 6 位數對戰碼（或範本太長），審查備註維持原樣。")
    print("要寫的文字：" + (", ".join(f"{k} {len(v)} 字" for k, v in texts.items()) or "沒有") +
          (f"；審查備註 {len(notes.encode('utf-8'))} bytes" if notes else ""))

    print(f"步驟 2：版本換成組建 {build['attributes'].get('version')}")
    if attached:
        print("  已經是這個組建（上一次已換好）。")
    elif dry_run:
        print(f"  會換成組建 {build['attributes'].get('version')}（{build['id']}）。")
    else:
        call("PATCH", f"appStoreVersions/{vid}/relationships/build", {"data": {"type": "builds", "id": build["id"]}})
        print("  已換。")

    print("步驟 3：商店文字和審查備註")
    update_texts(vid, texts, notes, dry_run)

    print(f"步驟 4：重新送審 {sid}")
    # The rejected item stays REJECTED and App Store Connect answers every resubmission with 409 "Version is not ready
    # to be submitted yet" until it is marked resolved (PATCH reviewSubmissionItems {resolved: true}; seen 2026-12-17,
    # and the same in github.com/spoonjoy/spoonjoy-apple/pull/179 and github.com/mikecann/walkies/pull/39).
    rejected = [i for i in items if (i.get("attributes") or {}).get("state") == "REJECTED"]
    for item in rejected:
        if dry_run:
            print(f"  會把被退件的項目 {item['id']} 標成已解決（resolved = true）。")
        else:
            call("PATCH", f"reviewSubmissionItems/{item['id']}", {"data": {"type": "reviewSubmissionItems",
                 "id": item["id"], "attributes": {"resolved": True}}})
            print(f"  被退件的項目 {item['id']}：已標成已解決。")
    if dry_run:
        print("  會送出（submitted = true）。")
        print("試跑完成，沒有寫入。")
        return
    try:
        call("PATCH", f"reviewSubmissions/{sid}", {"data": {"type": "reviewSubmissions", "id": sid,
             "attributes": {"submitted": True}}})
    except ApiError as error:
        print(f"::warning::App Store Connect 不接受用 API 重新送出：{error}")
        raise Unfinished("組建和文字都準備好了，最後一步請在 App Store Connect 的「App 審查」按「重新提交至 App 審查」。") from None
    read_submission("送出後", sid)
    print(f"送出後 版本 {NEW_VERSION}：{version_state(read_version(vid))}")


# auto-release (owner 2026-12-17: 「帮我改自动发布」): the 2.0 version goes on sale by itself once App Review approves it
# (releaseType AFTER_APPROVAL on appStoreVersions) instead of waiting for 「發布此版本」.
# resubmit4 (owner 2026-12-19: 「苹果的还没有审核，那你就把那版就拉下来，重新再送审」): 2.0 is waiting for review with an older
# build. The one open submission that holds the 2.0 version is canceled (PATCH reviewSubmissions {canceled: true}, as
# resubmit2 did), the version becomes editable again, the newest VALID 2.0 build is attached, the store texts, the
# review notes (repo template, challenge code read from the notes already there) and, when a pictures folder is given,
# the screenshots are replaced; then a new submission takes the version and everything the canceled one held (the 4
# subscriptions and their group, kinds 18 and 19 of the item ids, and the custom product pages, kind 20) and is sent.
# It is sent only when the version and all subscription items went in; a custom page that will not go in is a warning.
# Safe to run again: a run that stopped after the cancel finds the version editable and goes on from there.
CARRIED_KINDS = {**ITEM_KINDS, "20": ("appCustomProductPageVersion", "appCustomProductPageVersions")}


def replace_screenshots(version_id: str, folder: pathlib.Path, dry_run: bool) -> None:
    loc = zh_hant_localization(version_id)
    sets = call("GET", f"appStoreVersionLocalizations/{loc['id']}/appScreenshotSets?limit=50")["data"]
    for sub, display in SHOT_SETS:
        pictures = sorted(p for p in (folder / sub).glob("*.png") if not p.name.startswith("_"))
        if not pictures:
            print(f"  {display}（{sub}）：資料夾沒有圖，不動。")
            continue
        if dry_run:
            print(f"  {display}（{sub}）：會換成 {len(pictures)} 張。")
            continue
        found = next((s for s in sets if s["attributes"]["screenshotDisplayType"] == display), None)
        if found is None:
            found = call("POST", "appScreenshotSets", {"data": {"type": "appScreenshotSets",
                "attributes": {"screenshotDisplayType": display},
                "relationships": {"appStoreVersionLocalization": {"data": {"type": "appStoreVersionLocalizations", "id": loc["id"]}}}}})["data"]
        old = call("GET", f"appScreenshotSets/{found['id']}/appScreenshots?limit=50")["data"]
        for shot in old:
            call("DELETE", f"appScreenshots/{shot['id']}")
        print(f"  {display}（{sub}）：拿掉舊的 {len(old)} 張，上傳 {len(pictures)} 張")
        ids = [upload_screenshot(found["id"], p) for p in pictures]
        call("PATCH", f"appScreenshotSets/{found['id']}/relationships/appScreenshots",
             {"data": [{"type": "appScreenshots", "id": i} for i in ids]})


def resubmit4(dry_run: bool = False, texts_dir: str | None = None, shots_dir: str | None = None) -> None:
    print("試跑：只讀取、列出會做什麼，不寫入。" if dry_run else f"撤回等審中的 {NEW_VERSION}，換新組建、文字和截圖後重新送審。")
    texts = listing_texts(pathlib.Path(texts_dir)) if texts_dir else {}
    shots = pathlib.Path(shots_dir) if shots_dir else None
    if shots is not None and not shots.is_dir():
        raise ApiError(f"找不到截圖資料夾 {shots_dir}；什麼都沒改。")
    app = app_id()
    versions = [v for v in listing(f"apps/{app}/appStoreVersions?filter[platform]=IOS&limit=200")[0]
                if v["attributes"].get("versionString") == NEW_VERSION]
    if len(versions) != 1:
        raise ApiError(f"找不到唯一的 iOS {NEW_VERSION} 版本（{len(versions)} 個）；什麼都沒改。")
    version = versions[0]
    vid, state = version["id"], version_state(version)
    print(f"版本 {NEW_VERSION}（{vid}）：{state}")
    if state in APPROVED_STATES:
        raise ApiError(f"版本已經是 {state}（核准或上架了），不能撤回；什麼都沒改。")

    print(f"步驟 1：TestFlight 上最新的 {NEW_VERSION} 組建")
    build = newest_build(app, NEW_VERSION)
    current = call("GET", f"appStoreVersions/{vid}/build").get("data") or {}
    print(f"  版本現在的組建：{(current.get('attributes') or {}).get('version') or '沒有'}；最新：{build['attributes'].get('version')}")
    if current.get("id") == build["id"] and state in IN_REVIEW_STATES:
        raise ApiError("等審中的已經是最新的組建（新組建可能還在處理）；什麼都沒改。")

    # The submissions that matter: the open one holding the version (to cancel), or, on a second run, the newest
    # canceled one (its items are what goes into the new submission).
    subs = listing(f"reviewSubmissions?filter[app]={app}&filter[platform]=IOS&limit=200")[0]
    open_subs = [s for s in subs if s["attributes"].get("state") in OPEN_SUBMISSIONS]
    for s in open_subs:
        print(f"  進行中的送審 {s['id']}：{s['attributes'].get('state')}")
    source = None
    if state in IN_REVIEW_STATES:
        holding = [s for s in open_subs if s["attributes"].get("state") in CANCELLABLE]
        if len(holding) != 1 or len(open_subs) != 1:
            raise ApiError(f"找不到唯一一份等審中的 iOS 送審（進行中 {len(open_subs)} 份）；什麼都沒改。")
        source = holding[0]
    elif state in EDITABLE:
        if [s for s in open_subs if s["attributes"].get("state") != "CANCELING"]:
            raise ApiError("版本可以改了，但還有別的進行中的送審；什麼都沒改，請看 App Store Connect。")
        done = sorted((s for s in subs if s["attributes"].get("state") in ALREADY_CANCELED and s["attributes"].get("submittedDate")),
                      key=lambda s: s["attributes"]["submittedDate"], reverse=True)
        if not done:
            raise ApiError("找不到上一份送審；什麼都沒改。")
        source = done[0]
        print(f"  版本已經可以修改（上一次已撤回），項目照上一份送審 {source['id']}。")
    else:
        raise ApiError(f"版本是 {state}，不是等審中也不是可修改；什麼都沒改，請看 App Store Connect。")
    sid = source["id"]

    carried = []
    for item in listing(f"reviewSubmissions/{sid}/items?limit=200")[0]:
        kind = decoded_item(item["id"])
        if kind and kind[0] in CARRIED_KINDS:
            key, kind_type = CARRIED_KINDS[kind[0]]
            carried.append((key, {"type": kind_type, "id": kind[1]}))
        else:
            print(f"  項目種類 {(kind or ('?',))[0]}：{item['attributes'].get('state')}（版本本身，或認不出來，不另外帶）")
    needed = [c for c in carried if c[0] in SUBSCRIPTION_KEYS]
    print(f"  要帶過去：訂閱項目 {len(needed)} 個、自訂產品頁 {len(carried) - len(needed)} 個")
    if len(needed) != 5:
        raise ApiError(f"送審裡的訂閱項目是 {len(needed)} 個，不是 5 個（4 個訂閱＋群組）；什麼都沒改。")

    old_notes = ((review_detail(vid) or {}).get("attributes") or {}).get("notes") or ""
    notes = filled_notes(old_notes)
    if notes is None:
        print("::warning::審查備註裡找不到唯一的 6 位數對戰碼（或範本太長），審查備註維持原樣。")
    print("要寫的文字：" + (", ".join(f"{k} {len(v)} 字" for k, v in texts.items()) or "沒有") +
          (f"；審查備註 {len(notes.encode('utf-8'))} bytes" if notes else ""))

    print(f"步驟 2：撤回送審 {sid}（{source['attributes'].get('state')}）")
    if source["attributes"].get("state") in CANCELLABLE:
        if dry_run:
            print("  會撤回（canceled = true），再等版本變成可以修改。")
        else:
            answer = call("PATCH", f"reviewSubmissions/{sid}", {"data": {"type": "reviewSubmissions", "id": sid,
                          "attributes": {"canceled": True}}})
            print(f"  已撤回，送審狀態 {((answer.get('data') or {}).get('attributes') or {}).get('state')}")
    else:
        print("  已經撤回過了。")
    if not dry_run:
        wait_until_editable(vid)

    print(f"步驟 3：版本換成組建 {build['attributes'].get('version')}")
    if current.get("id") == build["id"]:
        print("  已經是這個組建。")
    elif dry_run:
        print(f"  會換成組建 {build['attributes'].get('version')}（{build['id']}）。")
    else:
        call("PATCH", f"appStoreVersions/{vid}/relationships/build", {"data": {"type": "builds", "id": build["id"]}})
        print("  已換。")

    print("步驟 4：商店文字和審查備註")
    if dry_run and state not in EDITABLE:
        print("  （試跑：版本撤回後才讀得到可改的文字，這裡只列大小）")
    update_texts(vid, texts, notes, dry_run)

    print("步驟 5：截圖")
    if shots is None:
        print("  沒有給截圖資料夾，截圖不動。")
    else:
        replace_screenshots(vid, shots, dry_run)

    print("步驟 6：建立新的送審並送出")
    wanted = [("appStoreVersion", {"type": "appStoreVersions", "id": vid})] + carried
    if dry_run:
        print("  會建立一份新的 iOS 送審，加入：" + ", ".join(k for k, _ in wanted))
        print("  版本和 5 個訂閱項目都加進去才會送出。試跑完成，沒有寫入。")
        return
    # The canceled submission has to be over before a new one can be made.
    deadline = time.time() + WAIT_SECONDS
    while True:
        busy = [s for s in listing(f"reviewSubmissions?filter[app]={app}&filter[platform]=IOS&limit=200")[0]
                if s["attributes"].get("state") in OPEN_SUBMISSIONS]
        drafts = [s for s in busy if s["attributes"].get("state") == "READY_FOR_REVIEW"]
        if not [s for s in busy if s not in drafts]:
            break
        if time.time() > deadline:
            raise ApiError("撤回的送審還沒結束，沒辦法建立新的；稍後再跑一次，已經做好的不會重做。")
        time.sleep(POLL_SECONDS)
    if drafts:
        submission_id = drafts[0]["id"]
        print(f"  用還沒送出的草稿 {submission_id}。")
    else:
        submission_id = call("POST", "reviewSubmissions", {"data": {"type": "reviewSubmissions", "attributes": {"platform": "IOS"},
                             "relationships": {"app": {"data": {"type": "apps", "id": app}}}}})["data"]["id"]
        print(f"  建立了新的 iOS 送審 {submission_id}。")
    failed, skipped = [], []
    for key, ref in wanted:
        try:
            add_item(submission_id, key, ref)
            print(f"  加入 {key}")
        except ApiError as error:
            if status(error) == 409 and "already" in str(error).lower():
                print(f"  {key} 已經在裡面")
            elif key == "appCustomProductPageVersion":
                skipped.append(key)
                print(f"::warning::自訂產品頁加不進去（之後可以單獨送）：{error}")
            else:
                failed.append(key)
                print(f"::warning::{key} 加不進去：{error}")
    if failed:
        print(f"::warning::{web_step(submission_id)}")
        raise Unfinished(f"{len(failed)} 個項目加不進送審（{', '.join(failed)}），沒有送出；版本、組建、文字都已換好。")
    answer = call("PATCH", f"reviewSubmissions/{submission_id}", {"data": {"type": "reviewSubmissions", "id": submission_id,
                  "attributes": {"submitted": True}}})
    print(f"已送出：送審狀態 {((answer.get('data') or {}).get('attributes') or {}).get('state')}"
          + (f"；自訂產品頁 {len(skipped)} 個沒放進去" if skipped else ""))
    print(f"送出後 版本 {NEW_VERSION}：{version_state(read_version(vid))}")


def resubmit4_args(args: list[str]) -> tuple[bool, str | None, str | None] | None:
    """(dry run, texts folder, pictures folder) from `[--dry-run] [--texts DIR] [--shots DIR]`."""
    dry_run, texts, shots, rest = False, None, None, list(args)
    while rest:
        arg = rest.pop(0)
        if arg == "--dry-run" and not dry_run:
            dry_run = True
        elif arg == "--texts" and rest and texts is None:
            texts = rest.pop(0)
        elif arg == "--shots" and rest and shots is None:
            shots = rest.pop(0)
        else:
            return None
    return dry_run, texts, shots


def auto_release(dry_run: bool = False) -> None:
    versions = [v for v in listing(f"apps/{app_id()}/appStoreVersions?filter[platform]=IOS&limit=200")[0]
                if v["attributes"].get("versionString") == NEW_VERSION]
    if len(versions) != 1:
        raise ApiError(f"找不到唯一的 iOS {NEW_VERSION} 版本（{len(versions)} 個）；什麼都沒改。")
    version = versions[0]
    vid, kind = version["id"], version["attributes"].get("releaseType")
    print(f"版本 {NEW_VERSION}（{vid}）：{version_state(version)}，發布方式 {kind}")
    if kind == "AFTER_APPROVAL":
        print("已經是審查通過後自動發布，什麼都沒改。")
        return
    if dry_run:
        print("會改成審查通過後自動發布（AFTER_APPROVAL）。試跑，沒有寫入。")
        return
    call("PATCH", f"appStoreVersions/{vid}", {"data": {"type": "appStoreVersions", "id": vid,
         "attributes": {"releaseType": "AFTER_APPROVAL"}}})
    print(f"已改：發布方式 {read_version(vid)['attributes'].get('releaseType')}")


def resubmit2_args(args: list[str]) -> tuple[bool, str | None] | None:
    """(dry run, texts folder) from `[--dry-run] [--texts DIR]`, or None when the arguments are anything else."""
    dry_run, texts, rest = False, None, list(args)
    while rest:
        arg = rest.pop(0)
        if arg == "--dry-run" and not dry_run:
            dry_run = True
        elif arg == "--texts" and rest and texts is None:
            texts = rest.pop(0)
        else:
            return None
    return dry_run, texts


# custom-pages: the App Store custom product pages in docs/listing-2.0/custom-pages.json (owner 2026-12-14: once 2.0 is
# approved, make these three pages, give each its own keywords, and send them to App Review on their own). Apple's
# rules, as read on 2026-12-14:
# - App Store Connect Help, "Configure multiple product page versions"
#   (https://developer.apple.com/help/app-store-connect/create-custom-product-pages/configure-multiple-product-page-versions/):
#   the app needs "Ready for Distribution" status in at least one country or region; keywords come from the latest
#   approved version; a page shows in search only after it is approved and visible; up to 70 pages per app.
# - API reference: POST /v1/appCustomProductPages (version and localization inline in `included`), screenshot sets
#   with the appCustomProductPageLocalization relationship, POST
#   /v1/appCustomProductPageLocalizations/{id}/relationships/searchKeywords with appKeywords linkages (no PATCH), and a
#   reviewSubmissionItem with the appCustomProductPageVersion relationship.
# Apple does not document what an appKeywords id looks like, so the ids are read from the app's own searchKeywords and
# matched to the wanted words (two other tools found them to be the keyword text itself). A page that already exists is
# filled in, never made twice; a page already in review or approved is left alone. Nothing is deleted except this
# run's own screenshot sets being refilled and keywords on these pages that the file no longer lists.
CUSTOM_PAGES_FILE = pathlib.Path(__file__).resolve().parent.parent / "docs" / "listing-2.0" / "custom-pages.json"
RELEASED_STATES = {"READY_FOR_SALE", "READY_FOR_DISTRIBUTION"}
CPP_EDITABLE = {"PREPARE_FOR_SUBMISSION", "REJECTED"}


def custom_pages_plan(path: pathlib.Path = CUSTOM_PAGES_FILE) -> tuple[str, list[dict]]:
    """(locale, pages) from the file, checked before anything is sent: a name, promotional text of at most 170
    characters without 免費, at least one keyword, no keyword on two pages, and the screenshots named."""
    plan = json.loads(path.read_text(encoding="utf-8"))
    pages, seen = plan["pages"], {}
    for page in pages:
        if not page.get("name") or not page.get("keywords") or not page.get("screenshots"):
            raise ApiError(f"自訂產品頁設定缺東西：{page.get('name')!r}")
        if len(page.get("promotionalText", "")) > 170 or "免費" in page.get("promotionalText", ""):
            raise ApiError(f"「{page['name']}」的宣傳文字超過 170 字或寫了「免費」。")
        for word in page["keywords"]:
            if word in seen:
                raise ApiError(f"關鍵字「{word}」同時在「{seen[word]}」和「{page['name']}」。")
            seen[word] = page["name"]
    return plan["locale"], pages


def released_version(app: str) -> dict | None:
    versions = call("GET", f"apps/{app}/appStoreVersions?filter[platform]=IOS&limit=20")["data"]
    for version in versions:
        attributes = version["attributes"]
        print(f"版本 {attributes['versionString']}：{attributes.get('appStoreState')}／{attributes.get('appVersionState')}")
    return next((v for v in versions if {v["attributes"].get("appStoreState"), v["attributes"].get("appVersionState")}
                 & RELEASED_STATES), None)


def app_keywords(app: str, locale: str) -> dict[str, str]:
    """{keyword text: appKeywords id} the app's released version offers in this locale."""
    rows, _ = listing(f"apps/{app}/searchKeywords?filter[platform]=IOS&filter[locale]={locale}&limit=200")
    found = {}
    for row in rows:
        text = (row.get("attributes") or {}).get("keyword") or (row.get("attributes") or {}).get("value") or row["id"]
        found[text] = row["id"]
    return found


def page_version(page_id: str) -> dict | None:
    versions = call("GET", f"appCustomProductPages/{page_id}/appCustomProductPageVersions?limit=50")["data"]
    return versions[-1] if versions else None


def page_localization(version_id: str, locale: str, promo: str) -> dict:
    locs = call("GET", f"appCustomProductPageVersions/{version_id}/appCustomProductPageLocalizations")["data"]
    loc = next((l for l in locs if l["attributes"]["locale"] == locale), None)
    if loc is None:
        loc = call("POST", "appCustomProductPageLocalizations", {"data": {"type": "appCustomProductPageLocalizations",
            "attributes": {"locale": locale, "promotionalText": promo},
            "relationships": {"appCustomProductPageVersion": {"data": {"type": "appCustomProductPageVersions", "id": version_id}}}}})["data"]
    elif (loc["attributes"].get("promotionalText") or "") != promo:
        call("PATCH", f"appCustomProductPageLocalizations/{loc['id']}", {"data": {"type": "appCustomProductPageLocalizations",
             "id": loc["id"], "attributes": {"promotionalText": promo}}})
    return loc


def fill_page_screenshots(loc_id: str, pictures: pathlib.Path, names: list[str]) -> None:
    sets = call("GET", f"appCustomProductPageLocalizations/{loc_id}/appScreenshotSets?limit=50")["data"]
    for sub, display in SHOT_SETS:
        files = [pictures / sub / name for name in names]
        missing = [str(f) for f in files if not f.exists()]
        if missing:
            raise ApiError("找不到截圖：" + ", ".join(missing))
        found = next((s for s in sets if s["attributes"]["screenshotDisplayType"] == display), None)
        if found is None:
            found = call("POST", "appScreenshotSets", {"data": {"type": "appScreenshotSets",
                "attributes": {"screenshotDisplayType": display},
                "relationships": {"appCustomProductPageLocalization": {"data": {"type": "appCustomProductPageLocalizations", "id": loc_id}}}}})["data"]
        old = call("GET", f"appScreenshotSets/{found['id']}/appScreenshots?limit=50")["data"]
        for shot in old:
            call("DELETE", f"appScreenshots/{shot['id']}")
        print(f"  {display}（{sub}）：拿掉舊的 {len(old)} 張，上傳 {len(files)} 張")
        ids = [upload_screenshot(found["id"], f) for f in files]
        call("PATCH", f"appScreenshotSets/{found['id']}/relationships/appScreenshots",
             {"data": [{"type": "appScreenshots", "id": i} for i in ids]})


def set_page_keywords(loc_id: str, wanted: list[str], offered: dict[str, str]) -> None:
    ids = [offered[w] for w in wanted]
    have = {row["id"] for row in call("GET", f"appCustomProductPageLocalizations/{loc_id}/relationships/searchKeywords?limit=200")["data"]}
    extra = sorted(have - set(ids))
    if extra:
        call("DELETE", f"appCustomProductPageLocalizations/{loc_id}/relationships/searchKeywords",
             {"data": [{"type": "appKeywords", "id": i} for i in extra]})
    add = [i for i in ids if i not in have]
    if add:
        call("POST", f"appCustomProductPageLocalizations/{loc_id}/relationships/searchKeywords",
             {"data": [{"type": "appKeywords", "id": i} for i in add]})
    print(f"  關鍵字：{'、'.join(wanted)}（新加 {len(add)} 個，拿掉 {len(extra)} 個）")


def make_visible(page: dict) -> None:
    """A page shows in search only once it is approved and visible. Whether App Store Connect takes `visible` before
    approval is not documented, so a refusal is a warning: running again after approval sets it."""
    if page["attributes"].get("visible"):
        return
    try:
        call("PATCH", f"appCustomProductPages/{page['id']}", {"data": {"type": "appCustomProductPages",
             "id": page["id"], "attributes": {"visible": True}}})
        print("  設為可見")
    except ApiError as error:
        print(f"::warning::「{page['attributes'].get('name')}」還不能設為可見（{error}）；審核通過後再跑一次。")


def open_submission(app: str) -> str:
    rows = call("GET", f"reviewSubmissions?filter[app]={app}&filter[platform]=IOS&filter[state]=READY_FOR_REVIEW&limit=10")["data"]
    if rows:
        return rows[0]["id"]
    return call("POST", "reviewSubmissions", {"data": {"type": "reviewSubmissions", "attributes": {"platform": "IOS"},
        "relationships": {"app": {"data": {"type": "apps", "id": app}}}}})["data"]["id"]


def custom_pages(pictures: str | None, dry_run: bool = False) -> None:
    locale, pages = custom_pages_plan()
    app = app_id()
    released = released_version(app)
    offered = app_keywords(app, locale) if released else {}
    for page in pages:
        lacking = [w for w in page["keywords"] if w not in offered]
        print(f"「{page['name']}」：關鍵字 {'、'.join(page['keywords'])}；截圖 {', '.join(page['screenshots'])}"
              + (f"；已上架版本沒有的關鍵字：{'、'.join(lacking)}" if released and lacking else ""))
    if released is None:
        raise Unfinished("還沒有上架的版本（Ready for Distribution）：Apple 要等 App 上架後才能建自訂產品頁、指派關鍵字。")
    lacking = sorted({w for p in pages for w in p["keywords"]} - set(offered))
    if lacking:
        raise ApiError("這些關鍵字不在已上架版本的關鍵字裡，不能指派：" + "、".join(lacking))
    existing = {p["attributes"]["name"]: p for p in call("GET", f"apps/{app}/appCustomProductPages?limit=200")["data"]}
    if dry_run:
        for page in pages:
            print(f"會{'補完' if page['name'] in existing else '建立'}「{page['name']}」並送審。")
        print("（dry-run：什麼都沒改）")
        return
    if pictures is None:
        raise ApiError("要給截圖資料夾（裡面有 6.9/ 和 6.3/）。")
    to_submit = []
    for page in pages:
        print(f"「{page['name']}」")
        made = existing.get(page["name"])
        if made is None:
            made = call("POST", "appCustomProductPages", {"data": {"type": "appCustomProductPages",
                "attributes": {"name": page["name"]},
                "relationships": {"app": {"data": {"type": "apps", "id": app}},
                                  "appCustomProductPageVersions": {"data": [{"type": "appCustomProductPageVersions", "id": "${v}"}]}}},
                "included": [
                    {"type": "appCustomProductPageVersions", "id": "${v}", "relationships": {
                        "appCustomProductPageLocalizations": {"data": [{"type": "appCustomProductPageLocalizations", "id": "${l}"}]}}},
                    {"type": "appCustomProductPageLocalizations", "id": "${l}",
                     "attributes": {"locale": locale, "promotionalText": page["promotionalText"]}}]})["data"]
            print("  已建立")
        version = page_version(made["id"])
        if version is None:
            version = call("POST", "appCustomProductPageVersions", {"data": {"type": "appCustomProductPageVersions",
                "relationships": {"appCustomProductPage": {"data": {"type": "appCustomProductPages", "id": made["id"]}}}}})["data"]
        make_visible(made)
        state = version["attributes"].get("state") or "PREPARE_FOR_SUBMISSION"
        if state not in CPP_EDITABLE:
            print(f"  已經是 {state}，不動它。")
            continue
        loc = page_localization(version["id"], locale, page["promotionalText"])
        fill_page_screenshots(loc["id"], pathlib.Path(pictures), page["screenshots"])
        set_page_keywords(loc["id"], page["keywords"], offered)
        to_submit.append(version["id"])
    if not to_submit:
        print("沒有要送審的頁面。")
        return
    submission = open_submission(app)
    for version_id in to_submit:
        try:
            call("POST", "reviewSubmissionItems", {"data": {"type": "reviewSubmissionItems", "relationships": {
                "reviewSubmission": {"data": {"type": "reviewSubmissions", "id": submission}},
                "appCustomProductPageVersion": {"data": {"type": "appCustomProductPageVersions", "id": version_id}}}}})
        except ApiError as error:
            if status(error) != 409:
                raise
    call("PATCH", f"reviewSubmissions/{submission}", {"data": {"type": "reviewSubmissions", "id": submission,
         "attributes": {"submitted": True}}})
    print(f"已送審：{len(to_submit)} 頁（{submission}）。")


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
        elif command == "pocket":
            pocket(argv[2] if len(argv) > 2 else None)
        elif command == "listing" and len(argv) > 2:
            product_page(argv[2])
        elif command == "yearly":
            yearly(picture_argument(argv, 2), picture_argument(argv, 3))
        elif command == "intro" and set(argv[2:]) <= {"--dry-run"}:
            intro("--dry-run" in argv[2:])
        elif command == "intro-end" and set(argv[2:]) <= {"--dry-run"}:
            intro_end(dry_run="--dry-run" in argv[2:])
        elif command == "intro-delete" and set(argv[2:]) <= {"--dry-run"}:
            intro_delete(dry_run="--dry-run" in argv[2:])
        elif command == "custom-pages":
            rest = argv[2:]
            dry = "--dry-run" in rest
            folders = [a for a in rest if a != "--dry-run"]
            if len(folders) > 1:
                raise SystemExit("usage: asc_app.py custom-pages [--dry-run] [pictures-folder]")
            custom_pages(folders[0] if folders else None, dry)
        elif command == "beta-status":
            beta_status()
        elif command == "finish2" and set(argv[2:]) <= {"--dry-run"}:
            finish2("--dry-run" in argv[2:])
        elif command == "resubmit2" and resubmit2_args(argv[2:]) is not None:
            resubmit2(*resubmit2_args(argv[2:]))
        elif command == "auto-release" and set(argv[2:]) <= {"--dry-run"}:
            auto_release("--dry-run" in argv[2:])
        elif command == "resubmit3" and resubmit2_args(argv[2:]) is not None:
            resubmit3(*resubmit2_args(argv[2:]))
        elif command == "resubmit4" and resubmit4_args(argv[2:]) is not None:
            resubmit4(*resubmit4_args(argv[2:]))
        else:
            raise SystemExit("usage: asc_app.py rename <name> | subtitle <text> | testflight [build] | certificates"
                             " | listing <folder> | pocket [review-member-pocket.png] | subscription [review.png] | yearly [ai-yearly.png|-] [pocket-yearly.png|-]"
                             " | intro [--dry-run] | intro-end [--dry-run] | intro-delete [--dry-run]"
                             " | resubmit2 [--dry-run] [--texts DIR]")
    except ApiError as error:
        print(f"::error::{error}")
        return 1
    except NETWORK_ERRORS as error:
        print(f"::error::連不上 App Store Connect（{error}）；可以再跑一次，已經做好的不會重做。")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
