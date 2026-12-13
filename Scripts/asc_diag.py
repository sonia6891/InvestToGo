"""Read only: why a TestFlight build will not install. Prints the app's availability, age rating, versions, review
submissions, newest builds with their beta states and groups, and each internal group's builds and testers. Testers are
shown only by state, with a short hash so no address lands in this public log. Nothing is changed."""
import hashlib
import json
import os
import sys
import urllib.parse

sys.path.insert(0, os.path.dirname(__file__))
from asc_signing import ApiError, call  # noqa: E402

V2 = "https://api.appstoreconnect.apple.com/v2/"


def get(path):
    try:
        return call("GET", path)
    except ApiError as error:
        print(f"  ! {path.split('?')[0]}: {error}")
        return {}


def short(value):
    return hashlib.sha256(value.strip().lower().encode()).hexdigest()[:12] if value else "-"


def app_of(bundle):
    apps = [a for a in get("apps?filter[bundleId]=" + urllib.parse.quote(bundle)).get("data", [])
            if a["attributes"]["bundleId"] == bundle]
    return apps[0] if apps else None


def availability(app_id):
    data = get(f"apps/{app_id}/appAvailabilityV2").get("data") or {}
    if not data:
        return
    attrs = data.get("attributes") or {}
    print(f"  availability: availableInNewTerritories={attrs.get('availableInNewTerritories')}")
    rows = get(V2 + f"appAvailabilities/{data['id']}/territoryAvailabilities?limit=200&include=territory")
    states = {}
    for row in rows.get("data", []):
        a = row["attributes"]
        terr = ((row.get("relationships") or {}).get("territory") or {}).get("data", {}).get("id")
        states.setdefault((a.get("available"), a.get("contentStatuses") and ",".join(a["contentStatuses"])), []).append(terr)
        if terr in ("TWN", "USA"):
            print(f"  territory {terr}: {json.dumps(a, ensure_ascii=False)}")
    for key, terrs in states.items():
        print(f"  available={key[0]} contentStatuses={key[1]}: {len(terrs)} territories")


def describe(bundle, deep):
    app = app_of(bundle)
    if not app:
        print(f"== {bundle}: not found")
        return
    aid = app["id"]
    print(f"== {app['attributes'].get('name')} ({aid}) {json.dumps({k: v for k, v in app['attributes'].items() if k != 'name'}, ensure_ascii=False)}")
    availability(aid)
    for info in get(f"apps/{aid}/appInfos").get("data", []):
        a = info["attributes"]
        print(f"  appInfo {info['id'][:8]}: state={a.get('state') or a.get('appStoreState')} ageRating={a.get('appStoreAgeRating')} "
              f"kids={a.get('kidsAgeBand')} brazil={a.get('brazilAgeRatingV2') or a.get('brazilAgeRating')}")
        if deep:
            age = get(f"appInfos/{info['id']}/ageRatingDeclaration").get("data") or {}
            print(f"    ageRatingDeclaration: {json.dumps(age.get('attributes'), ensure_ascii=False)}")
    for v in get(f"apps/{aid}/appStoreVersions?limit=10&include=build").get("data", []):
        a = v["attributes"]
        b = ((v.get("relationships") or {}).get("build") or {}).get("data") or {}
        print(f"  version {a.get('versionString')} {a.get('platform')}: {a.get('appStoreState')} / {a.get('appVersionState')} build={b.get('id', '-')[:8]}")
    for s in get(f"reviewSubmissions?filter[app]={aid}&limit=10").get("data", []):
        a = s["attributes"]
        print(f"  reviewSubmission {s['id'][:8]}: {a.get('state')} {a.get('platform')} submitted={a.get('submittedDate')}")
    print(f"  betaLicense: {bool(get(f'apps/{aid}/betaLicenseAgreement').get('data'))}")
    pre = {p['id']: p['attributes'].get('version') for p in get(f"preReleaseVersions?filter[app]={aid}&limit=20").get('data', [])}
    print(f"  preReleaseVersions: {sorted(set(pre.values()))}")
    for build in get(f"builds?filter[app]={aid}&sort=-uploadedDate&limit={6 if deep else 2}&include=preReleaseVersion,buildBetaDetail").get("data", []):
        a = build["attributes"]
        rel = build.get("relationships") or {}
        prv = pre.get(((rel.get("preReleaseVersion") or {}).get("data") or {}).get("id"), "?")
        detail = (get(f"builds/{build['id']}/buildBetaDetail").get("data") or {}).get("attributes") or {}
        print(f"  build {prv} ({a.get('version')}) id={build['id'][:8]}: {a.get('processingState')} expired={a.get('expired')} "
              f"exp={a.get('expirationDate')} uploaded={a.get('uploadedDate')} minOS={a.get('minOsVersion')} "
              f"encryption={a.get('usesNonExemptEncryption')} audience={a.get('buildAudienceType')} "
              f"internal={detail.get('internalBuildState')} external={detail.get('externalBuildState')} "
              f"autoNotify={detail.get('autoNotifyEnabled')}")
        if deep:
            ids = get(f"builds/{build['id']}/buildBundles?limit=5")
            for bb in ids.get("data", []):
                ba = bb["attributes"]
                print(f"    bundle {ba.get('bundleId')} type={ba.get('bundleType')} platformBuild={ba.get('platformBuild')} "
                      f"sdk={ba.get('sdkBuild')} minOS={ba.get('minOsVersion')} devices={ba.get('requiredCapabilities')} "
                      f"families={ba.get('deviceFamilies')}")
    for g in get(f"betaGroups?filter[app]={aid}&limit=50").get("data", []):
        a = g["attributes"]
        print(f"  group {a.get('name')}: internal={a.get('isInternalGroup')} allBuilds={a.get('hasAccessToAllBuilds')} "
              f"publicLink={a.get('publicLinkEnabled')} feedback={a.get('feedbackEnabled')}")
        builds = get(f"betaGroups/{g['id']}/builds?limit=10")
        print(f"    builds: {[b['attributes'].get('version') for b in builds.get('data', [])]}")
        for t in get(f"betaGroups/{g['id']}/betaTesters?limit=50").get("data", []):
            ta = t["attributes"]
            print(f"    tester {short(ta.get('email'))}: inviteType={ta.get('inviteType')} state={ta.get('state')} appDevices={ta.get('appDevices')}")


if __name__ == "__main__":
    describe(os.environ["ETF_BUNDLE_ID"], True)
    describe("com.lumilab.meowwork", False)
