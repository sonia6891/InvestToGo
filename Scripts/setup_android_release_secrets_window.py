"""存股獸 安卓：跳出一個視窗，貼上金鑰別名和密碼，直接存成 GitHub 加密 Secret（只要做一次）。

執行：python Scripts/setup_android_release_secrets_window.py
只用 Python（tkinter）和 gh，不經過 PowerShell：這台電腦的「文件」在 OneDrive，OneDrive 卡住時 PowerShell 會跟著卡。
密碼只從標準輸入交給 gh，不寫檔、不印出；上傳金鑰檔和 Google Play 服務帳戶金鑰（.json）由這個視窗自己讀。
"""
import base64
import pathlib
import subprocess
import tkinter as tk

REPO = "sonia6891/InvestToGo"
KEYSTORE = pathlib.Path(r"D:\Projects\ETFToGo-android-key\upload.jks")
JSON = pathlib.Path.home() / "Downloads" / "meow-work-2f307f842db6.json"


def save_secret(name: str, value: str) -> None:
    done = subprocess.run(
        ["gh", "secret", "set", name, "--repo", REPO],
        input=value.encode("utf-8"),
        capture_output=True,
        creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
    )
    if done.returncode != 0:
        raise RuntimeError(f"{name} 沒存成功：{done.stderr.decode('utf-8', 'replace').strip()}")


def main() -> None:
    root = tk.Tk()
    root.title("存股獸 安卓：貼上金鑰密碼")
    root.attributes("-topmost", True)
    root.resizable(False, False)
    font = ("Microsoft JhengHei UI", 11)
    pad = {"padx": 16, "sticky": "w"}

    tk.Label(root, font=font, justify="left", wraplength=440,
             text="照「密碼-請保管好.txt」貼上下面三格，按「存進 GitHub」。\n"
                  "密碼只會存進 GitHub 的加密保管，Claude 看不到。").grid(row=0, pady=(14, 8), **pad)

    labels = ["金鑰別名（key alias）", "金鑰庫密碼（store password）", "金鑰密碼（key password，和上面一樣可留空）"]
    entries = []
    for i, text in enumerate(labels):
        tk.Label(root, text=text, font=font).grid(row=1 + i * 2, **pad)
        entry = tk.Entry(root, width=44, font=font, show="" if i == 0 else "●")
        entry.grid(row=2 + i * 2, padx=16, pady=(0, 8))
        entries.append(entry)
    entries[0].focus_set()

    status = tk.Label(root, font=font, justify="left", wraplength=440, text="")
    status.grid(row=7, pady=6, **pad)
    button = tk.Button(root, text="存進 GitHub", font=font, width=14)
    button.grid(row=8, padx=16, pady=(0, 14), sticky="e")

    def show(text: str, color: str) -> None:
        status.config(text=text, fg=color)
        root.update()

    def go(_event=None) -> None:
        alias = entries[0].get().strip()
        store = entries[1].get()
        key = entries[2].get() or store
        if not alias or not store:
            return show("別名和金鑰庫密碼都要填。", "firebrick")
        for path in (KEYSTORE, JSON):
            if not path.exists():
                return show(f"找不到 {path}", "firebrick")
        button.config(state="disabled")
        steps = [
            ("ETF_UPLOAD_KEYSTORE_BASE64", base64.b64encode(KEYSTORE.read_bytes()).decode("ascii")),
            ("ETF_UPLOAD_KEY_ALIAS", alias),
            ("ETF_UPLOAD_STORE_PASSWORD", store),
            ("ETF_UPLOAD_KEY_PASSWORD", key),
            ("PLAY_SERVICE_ACCOUNT_JSON", JSON.read_text(encoding="utf-8")),
        ]
        try:
            for n, (name, value) in enumerate(steps, 1):
                show(f"存第 {n} / 5 項…", "black")
                save_secret(name, value)
        except Exception as error:  # noqa: BLE001 - shown to the person in the window
            button.config(state="normal")
            print("FAILED", flush=True)
            return show(f"失敗：{error}", "firebrick")
        print("SAVED 5/5", flush=True)
        show("完成！5 項都存好了。可以關掉視窗，回去跟 Claude 說。", "darkgreen")

    button.config(command=go)
    root.bind("<Return>", go)
    root.mainloop()


if __name__ == "__main__":
    main()
