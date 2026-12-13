"""Owner asked 2026-12-13 (Taipei): rename the monthly 怪獸會員 subscription, still called 「口袋會員 月費」 in App Store
Connect, so every name says 怪獸會員. Only replaces the text 口袋會員 with 怪獸會員 in that one subscription's reference
name and its localizations' name and description. Prints every subscription's names before and after; touches nothing
else. If Apple refuses an edit (for example while the product is in review), it prints the refusal and changes nothing more.

Environment: as asc_review_status.py.
"""
import json
import sys

from asc_app import app_id
from asc_signing import ApiError, call

TARGET = "tw.sonia.etftogo.member.pocket.monthly"
OLD, NEW = "口袋會員", "怪獸會員"


def subs() -> list[dict]:
    out = []
    for group in call("GET", f"apps/{app_id()}/subscriptionGroups?limit=10")["data"]:
        out += call("GET", f"subscriptionGroups/{group['id']}/subscriptions?limit=20")["data"]
    return out


def show_all() -> None:
    for sub in subs():
        a = sub["attributes"]
        print(f"subscription {a.get('productId')}: name={a.get('name')!r} state={a.get('state')}")
        for loc in call("GET", f"subscriptions/{sub['id']}/subscriptionLocalizations?limit=50")["data"]:
            la = loc["attributes"]
            print(f"  {la.get('locale')}: name={la.get('name')!r} description={la.get('description')!r} state={la.get('state')}")


def main() -> int:
    print("== Before ==")
    show_all()
    target = next((s for s in subs() if s["attributes"].get("productId") == TARGET), None)
    if not target:
        print(f"::error::{TARGET} not found")
        return 1
    print("== Changes ==")
    name = target["attributes"].get("name") or ""
    if OLD in name:
        new_name = name.replace(OLD, NEW)
        try:
            call("PATCH", f"subscriptions/{target['id']}",
                 {"data": {"type": "subscriptions", "id": target["id"], "attributes": {"name": new_name}}})
            print(f"reference name: {name!r} -> {new_name!r}")
        except ApiError as error:
            print(f"::error::reference name refused: {error}")
            return 1
    for loc in call("GET", f"subscriptions/{target['id']}/subscriptionLocalizations?limit=50")["data"]:
        la = loc["attributes"]
        attrs = {k: la[k].replace(OLD, NEW) for k in ("name", "description") if la.get(k) and OLD in la[k]}
        if not attrs:
            continue
        try:
            call("PATCH", f"subscriptionLocalizations/{loc['id']}",
                 {"data": {"type": "subscriptionLocalizations", "id": loc["id"], "attributes": attrs}})
            print(f"{la.get('locale')}: {json.dumps(attrs, ensure_ascii=False)}")
        except ApiError as error:
            print(f"::error::{la.get('locale')} refused: {error}")
            return 1
    print("== After ==")
    show_all()
    return 0


if __name__ == "__main__":
    sys.exit(main())
