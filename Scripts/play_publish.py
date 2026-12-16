"""Uploads a signed 存股獸 AAB to Google Play and sends it for review, with the Play Developer API (Android Publisher v3).

Owner 2026-12-17: 「安卓那边…以后可以你自己用 API 送上去」. Run by .github/workflows/android-release.yml after the signed
bundle is built. One edit, in order (Google's reference, developers.google.com/android-publisher/api-ref/rest/v3):
  1. edits.insert                      POST   applications/{pkg}/edits
  2. edits.bundles.upload              POST   upload/…/edits/{edit}/bundles   (the .aab bytes)
  3. edits.tracks.update               PUT    …/edits/{edit}/tracks/{track}   one release: the new versionCode, status
                                              "completed" (or "draft"), release notes in the listing's Chinese
  4. edits.listings.update (optional)  PUT    …/edits/{edit}/listings/{lang}  the full description from the repo; the
                                              title and short description are read back and kept as they are
  4b. edits.images (optional, --screens) DELETE + POST upload/…/listings/{lang}/phoneScreenshots: the phone screenshots
                                              replaced by the PNGs of a folder, in name order
  5. edits.commit                      POST   …/edits/{edit}:commit           sends everything for review. With managed
                                              publishing on (this app, 2026-12-14) a reviewed release still waits for
                                              「發布」 in Play Console's 發布總覽.
--dry-run does 1–4 and then edits.validate instead of commit, and deletes the edit: nothing reaches Play.

Environment: PLAY_SERVICE_ACCOUNT_JSON (the service account key, invited in Play Console › 使用者和權限 with release
rights for this app), PLAY_PACKAGE (default com.sonia.etftogo). The key is never printed.

usage: play_publish.py <app.aab> --version-code N --name 2.0 [--track production] [--status completed|draft]
                       [--notes FILE] [--description FILE] [--screens DIR] [--dry-run]
"""
import argparse
import json
import os
import pathlib
import sys

import google.auth.transport.requests
import requests
from google.oauth2 import service_account

API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications"
UPLOAD = "https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications"
SCOPE = "https://www.googleapis.com/auth/androidpublisher"
FULL_DESCRIPTION_LIMIT = 4000  # Play Console's limit for the full description
NOTES_LIMIT = 500  # Play Console's limit for release notes per language


class PlayError(Exception):
    pass


def session() -> requests.Session:
    raw = os.environ.get("PLAY_SERVICE_ACCOUNT_JSON", "").strip()
    if not raw:
        raise PlayError("沒有 PLAY_SERVICE_ACCOUNT_JSON（Google Play 服務帳戶金鑰）；什麼都沒送。")
    credentials = service_account.Credentials.from_service_account_info(json.loads(raw), scopes=[SCOPE])
    credentials.refresh(google.auth.transport.requests.Request())
    s = requests.Session()
    s.headers["Authorization"] = f"Bearer {credentials.token}"
    return s


def check(response: requests.Response, what: str) -> dict:
    if response.status_code >= 400:
        raise PlayError(f"{what} 失敗（HTTP {response.status_code}）：{response.text[:800]}")
    return response.json() if response.content else {}


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("bundle")
    parser.add_argument("--version-code", required=True)
    parser.add_argument("--name", required=True)
    parser.add_argument("--track", default="production")
    parser.add_argument("--status", default="completed", choices=["completed", "draft"])
    parser.add_argument("--notes")
    parser.add_argument("--description")
    parser.add_argument("--screens")
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args(argv)

    package = os.environ.get("PLAY_PACKAGE", "com.sonia.etftogo")
    bundle = pathlib.Path(args.bundle)
    if not bundle.is_file():
        raise PlayError(f"找不到 {bundle}")
    notes = pathlib.Path(args.notes).read_text(encoding="utf-8").strip() if args.notes else ""
    description = pathlib.Path(args.description).read_text(encoding="utf-8").strip() if args.description else ""
    if len(notes) > NOTES_LIMIT:
        raise PlayError(f"版本資訊最多 {NOTES_LIMIT} 字（現在 {len(notes)}）；什麼都沒送。")
    screens = sorted(pathlib.Path(args.screens).glob("*.png")) if args.screens else []
    if args.screens and not 2 <= len(screens) <= 8:
        raise PlayError(f"手機截圖要 2 到 8 張（{args.screens} 有 {len(screens)} 張）；什麼都沒送。")
    if len(description) > FULL_DESCRIPTION_LIMIT:
        raise PlayError(f"完整說明最多 {FULL_DESCRIPTION_LIMIT} 字（現在 {len(description)}）；什麼都沒送。")
    print(("試跑：送出前會先驗證再刪掉這次的修改，不會送到 Play。" if args.dry_run else "上傳並送審。") +
          f" {package} {args.name}（versionCode {args.version_code}），軌道 {args.track}，狀態 {args.status}")

    s = session()
    edit = check(s.post(f"{API}/{package}/edits", json={}), "建立修改（edits.insert）")["id"]
    try:
        with bundle.open("rb") as body:
            uploaded = check(s.post(f"{UPLOAD}/{package}/edits/{edit}/bundles", params={"uploadType": "media"},
                                    data=body, headers={"Content-Type": "application/octet-stream"}, timeout=600),
                             "上傳 AAB（edits.bundles.upload）")
        code = str(uploaded.get("versionCode"))
        print(f"已上傳：versionCode {code}，SHA-256 {uploaded.get('sha256')}")
        if code != str(args.version_code):
            raise PlayError(f"Play 讀到的 versionCode 是 {code}，不是 {args.version_code}；停下來。")

        listings = check(s.get(f"{API}/{package}/edits/{edit}/listings"), "讀商店資訊（edits.listings.list）").get("listings", [])
        languages = [item["language"] for item in listings]
        print(f"商店資訊語言：{', '.join(languages) or '沒有'}")
        chinese = next((lang for lang in languages if lang.lower().startswith("zh")), languages[0] if languages else "zh-TW")

        release = {"name": args.name, "versionCodes": [code], "status": args.status}
        if notes:
            release["releaseNotes"] = [{"language": chinese, "text": notes}]
        check(s.put(f"{API}/{package}/edits/{edit}/tracks/{args.track}", json={"track": args.track, "releases": [release]}),
              f"設定 {args.track} 軌道（edits.tracks.update）")
        print(f"{args.track}：{args.name}（{code}），{args.status}" + (f"，版本資訊 {len(notes)} 字（{chinese}）" if notes else ""))

        if description:
            current = next((item for item in listings if item["language"] == chinese), None)
            if current is None:
                raise PlayError(f"商店資訊沒有 {chinese}；完整說明沒改，停下來。")
            if current.get("fullDescription", "").strip() == description:
                print("完整說明：不變。")
            else:
                listing = {key: current[key] for key in ("language", "title", "shortDescription", "video") if current.get(key)}
                listing["fullDescription"] = description
                check(s.put(f"{API}/{package}/edits/{edit}/listings/{chinese}", json=listing),
                      "更新完整說明（edits.listings.update）")
                print(f"完整說明：{len(current.get('fullDescription', ''))} 字 → {len(description)} 字。")

        if screens:
            base = f"{package}/edits/{edit}/listings/{chinese}/phoneScreenshots"
            removed = check(s.delete(f"{API}/{base}"), "拿掉舊的手機截圖（edits.images.deleteall）").get("deleted", [])
            for shot in screens:
                check(s.post(f"{UPLOAD}/{base}", params={"uploadType": "media"}, data=shot.read_bytes(),
                             headers={"Content-Type": "image/png"}, timeout=300), f"上傳截圖 {shot.name}（edits.images.upload）")
            print(f"手機截圖（{chinese}）：拿掉 {len(removed)} 張，上傳 {len(screens)} 張：{', '.join(p.name for p in screens)}")

        if args.dry_run:
            check(s.post(f"{API}/{package}/edits/{edit}:validate"), "驗證（edits.validate）")
            print("驗證通過。試跑完成，這次的修改會刪掉，沒有送到 Play。")
            return 0
        check(s.post(f"{API}/{package}/edits/{edit}:commit"), "送出（edits.commit）")
        edit = None
        print("已送出。開了控管型發布：審核通過後，要在 Play Console 的「發布總覽」按「發布」才會上線。")
        return 0
    finally:
        if edit:
            s.delete(f"{API}/{package}/edits/{edit}")


if __name__ == "__main__":
    try:
        sys.exit(main(sys.argv[1:]))
    except PlayError as error:
        print(f"::error::{error}")
        sys.exit(1)
