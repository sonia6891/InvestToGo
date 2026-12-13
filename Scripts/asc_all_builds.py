"""Read only: every app on the team with its recent builds (version, processing state, expired, dates, beta states).
Also prints any API error verbatim, since a missing agreement or a lapsed membership shows up as a 403 here."""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(__file__))
from asc_signing import ApiError, call  # noqa: E402


def get(path):
    try:
        return call("GET", path)
    except ApiError as error:
        print(f"  ! GET {path.split('?')[0]}: {error}")
        return None


apps = get("apps?limit=200&fields[apps]=name,bundleId")
if apps is None:
    sys.exit(0)
print(f"apps on team: {len(apps.get('data', []))}")
for app in apps.get("data", []):
    a = app["attributes"]
    print(f"\n== {a.get('name')} ({app['id']}) {a.get('bundleId')}")
    builds = get(f"builds?filter[app]={app['id']}&sort=-uploadedDate&limit=40"
                 "&include=preReleaseVersion,buildBetaDetail"
                 "&fields[builds]=version,processingState,expired,uploadedDate,expirationDate,preReleaseVersion,buildBetaDetail")
    if builds is None:
        continue
    inc = {(i["type"], i["id"]): i["attributes"] for i in builds.get("included", [])}
    rows = builds.get("data", [])
    print(f"  builds returned: {len(rows)}")
    for b in rows:
        ba = b["attributes"]
        rel = b.get("relationships") or {}
        pre = inc.get(("preReleaseVersions", ((rel.get("preReleaseVersion") or {}).get("data") or {}).get("id")), {})
        det = inc.get(("buildBetaDetails", ((rel.get("buildBetaDetail") or {}).get("data") or {}).get("id")), {})
        print(f"  {pre.get('version', '?')} ({ba.get('version')}) {ba.get('processingState')} expired={ba.get('expired')} "
              f"up={str(ba.get('uploadedDate'))[:19]} until={str(ba.get('expirationDate'))[:19]} "
              f"int={det.get('internalBuildState')} ext={det.get('externalBuildState')}")
