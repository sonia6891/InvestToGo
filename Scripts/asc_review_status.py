"""Read-only: prints where the app's App Review submissions stand, with the same API key as the TestFlight upload.

Apple's API has no endpoint for the reviewer's message itself (that stays on the App Review page), but it shows which
submission and which items were rejected, the version's state and build, and the state of every subscription and
in-app purchase, so the owner and whoever fixes the app know which part needs work. It only sends GET requests.
Demo-account credentials in the review details are never printed.

Environment: ASC_KEY_ID, ASC_ISSUER_ID, ETF_BUNDLE_ID, RUNNER_TEMP (the key in $RUNNER_TEMP/etf-signing/AuthKey.p8).
"""
import json
import sys

from asc_app import app_id
from asc_signing import ApiError, call

# The notes hold the review challenge code: only their length is printed (the logs are public).
SAFE_REVIEW_DETAIL = ("contactFirstName", "demoAccountRequired")


def show(label: str, attributes: dict, keys: tuple[str, ...] | None = None) -> None:
    picked = {k: v for k, v in attributes.items() if keys is None or k in keys}
    print(f"{label}: {json.dumps(picked, ensure_ascii=False)}")


def get(path: str) -> dict:
    try:
        return call("GET", path)
    except ApiError as error:
        print(f"::warning::GET {path} failed: {error}")
        return {"data": []}


def main() -> int:
    app = app_id()
    print("== Review submissions (newest first) ==")
    for sub in get(f"reviewSubmissions?filter[app]={app}&filter[platform]=IOS&limit=10")["data"]:
        show(f"submission {sub['id']}", sub["attributes"])
        for item in get(f"reviewSubmissions/{sub['id']}/items?limit=50")["data"]:
            rels = {k: (v.get("data") or {}).get("id") for k, v in item.get("relationships", {}).items() if isinstance(v, dict) and v.get("data")}
            print(f"  item {item['id']}: {json.dumps(item['attributes'], ensure_ascii=False)} {json.dumps(rels)}")
    print("== App Store versions ==")
    for ver in get(f"apps/{app}/appStoreVersions?filter[platform]=IOS&limit=5")["data"]:
        show(f"version {ver['id']}", ver["attributes"], ("versionString", "appStoreState", "appVersionState", "releaseType", "createdDate"))
        build = get(f"appStoreVersions/{ver['id']}/build").get("data")
        if build:
            show("  build", build["attributes"], ("version", "processingState", "uploadedDate"))
        detail = get(f"appStoreVersions/{ver['id']}/appStoreReviewDetail").get("data")
        if detail:
            show("  review detail", detail["attributes"], SAFE_REVIEW_DETAIL)
            print(f"  review notes: {len((detail['attributes'].get('notes') or '').encode('utf-8'))} bytes (not printed)")
    print("== Subscriptions ==")
    for group in get(f"apps/{app}/subscriptionGroups?limit=10")["data"]:
        for sub in get(f"subscriptionGroups/{group['id']}/subscriptions?limit=20")["data"]:
            show(f"subscription {sub['attributes'].get('productId')}", sub["attributes"], ("name", "state", "subscriptionPeriod", "groupLevel"))
    print("== Categories ==")
    for info in get(f"apps/{app}/appInfos?limit=10")["data"]:
        ids = {}
        for name in ("primaryCategory", "secondaryCategory", "primarySubcategoryOne", "primarySubcategoryTwo"):
            ids[name] = ((get(f"appInfos/{info['id']}/{name}").get("data")) or {}).get("id")
        print(f"app info {info['id']}: {info['attributes'].get('state') or info['attributes'].get('appStoreState')} {json.dumps(ids, ensure_ascii=False)}")
    print("== In-app purchases ==")
    for iap in get(f"apps/{app}/inAppPurchasesV2?limit=50")["data"]:
        show(f"iap {iap['attributes'].get('productId')}", iap["attributes"], ("name", "state", "inAppPurchaseType"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
