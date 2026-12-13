"""Resubmits the rejected App Review submission of 存股獸 1.0 unchanged, with the owner's go-ahead (2026-12-11).

Apple rejected version 1.0 (build 3.32) under 2.1(a) because the sign-in server was misconfigured; that was fixed on
the server, so the same submission (version 1.0 + the subscriptions that were already in it) goes back for review.
The script stops without changing anything unless exactly one submission has unresolved issues, its version is 1.0
with build 3.32 attached, and nothing else looks different. It never adds or removes items, never touches any other
submission, and prints the state afterwards. Running it again after a resubmission changes nothing.

Environment: ASC_KEY_ID, ASC_ISSUER_ID, ETF_BUNDLE_ID, RUNNER_TEMP (the key in $RUNNER_TEMP/etf-signing/AuthKey.p8).
"""
import json
import sys

from asc_app import app_id
from asc_signing import ApiError, call

VERSION, BUILD = "1.0", "3.32"


def rel(item: dict, name: str) -> str | None:
    return ((item.get("relationships", {}).get(name) or {}).get("data") or {}).get("id")


def main() -> int:
    app = app_id()
    subs = call("GET", f"reviewSubmissions?filter[app]={app}&filter[platform]=IOS&limit=20")["data"]
    for s in subs:
        print(f"submission {s['id']}: {json.dumps(s['attributes'], ensure_ascii=False)}")
    open_ones = [s for s in subs if s["attributes"].get("state") == "UNRESOLVED_ISSUES"]
    if len(open_ones) != 1:
        print(f"::error::Expected exactly one submission with unresolved issues, found {len(open_ones)}. Nothing changed.")
        return 1
    sub = open_ones[0]
    items = call("GET", f"reviewSubmissions/{sub['id']}/items?limit=50")["data"]
    rejected = [i for i in items if i["attributes"].get("state") == "REJECTED"]
    if len(rejected) != 1:
        print(f"::error::Expected one rejected item, found {len(rejected)}. Nothing changed.")
        return 1
    versions = call("GET", f"apps/{app}/appStoreVersions?filter[platform]=IOS&filter[versionString]={VERSION}&limit=5")["data"]
    if len(versions) != 1:
        print(f"::error::Expected one version {VERSION}, found {len(versions)}. Nothing changed.")
        return 1
    version_id = versions[0]["id"]
    version = versions[0]["attributes"]
    build = (call("GET", f"appStoreVersions/{version_id}/build").get("data") or {}).get("attributes", {})
    print(f"version {version.get('versionString')} state {version.get('appStoreState')}, build {build.get('version')}")
    if version.get("appStoreState") != "REJECTED" or build.get("version") != BUILD:
        print(f"::error::Expected version {VERSION} REJECTED with build {BUILD}. Nothing changed.")
        return 1
    for item in items:
        print(f"  item {item['id']}: {json.dumps(item['attributes'], ensure_ascii=False)}")
    for item in items:
        if item["attributes"].get("state") == "REJECTED" and not item["attributes"].get("resolved"):
            call("PATCH", f"reviewSubmissionItems/{item['id']}",
                 {"data": {"type": "reviewSubmissionItems", "id": item["id"], "attributes": {"resolved": True}}})
            print(f"  marked item {item['id']} resolved")
    try:
        call("PATCH", f"reviewSubmissions/{sub['id']}",
             {"data": {"type": "reviewSubmissions", "id": sub["id"], "attributes": {"submitted": True}}})
    except ApiError as error:
        print(f"::error::Resubmit failed: {error}")
        return 1
    after = call("GET", f"reviewSubmissions/{sub['id']}")["data"]["attributes"]
    print(f"AFTER submission {sub['id']}: {json.dumps(after, ensure_ascii=False)}")
    for item in call("GET", f"reviewSubmissions/{sub['id']}/items?limit=50")["data"]:
        print(f"  AFTER item {item['id']}: {json.dumps(item['attributes'], ensure_ascii=False)}")
    state = call("GET", f"appStoreVersions/{version_id}")["data"]["attributes"].get("appStoreState")
    print(f"AFTER version {VERSION} state {state}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
