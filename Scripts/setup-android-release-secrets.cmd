@echo off
rem ETFToGo Android: put the upload key and the Google Play service account into GitHub Secrets (once).
rem Double-click this file. It uses cmd and gh only, so PowerShell's script policy and a slow OneDrive profile do not matter.
rem Passwords are typed into gh's own hidden prompt; nothing is written to disk except a temporary base64 copy of the keystore.
setlocal
set REPO=sonia6891/InvestToGo
set KS=D:\Projects\ETFToGo-android-key\upload.jks
set JSON=%USERPROFILE%\Downloads\meow-work-2f307f842db6.json
set B64=%TEMP%\etf-upload-ks.b64

gh auth status >nul 2>&1 || (echo GitHub CLI is not signed in. Run: gh auth login & goto fail)
if not exist "%KS%" (echo Missing %KS% & goto fail)
if not exist "%JSON%" (echo Missing %JSON% & goto fail)

echo.
echo [1/5] Upload keystore  (automatic, nothing to type)
certutil -f -encodehex "%KS%" "%B64%" 0x40000001 >nul || goto fail
gh secret set ETF_UPLOAD_KEYSTORE_BASE64 --repo %REPO% < "%B64%" || goto fail
del "%B64%"

echo.
echo [2/5] Paste the KEY ALIAS, then press Enter
gh secret set ETF_UPLOAD_KEY_ALIAS --repo %REPO% || goto fail

echo.
echo [3/5] Paste the STORE PASSWORD, then press Enter  (hidden while typing)
gh secret set ETF_UPLOAD_STORE_PASSWORD --repo %REPO% || goto fail

echo.
echo [4/5] Paste the KEY PASSWORD, then press Enter  (often the same as the store password)
gh secret set ETF_UPLOAD_KEY_PASSWORD --repo %REPO% || goto fail

echo.
echo [5/5] Google Play service account key  (automatic, nothing to type)
gh secret set PLAY_SERVICE_ACCOUNT_JSON --repo %REPO% < "%JSON%" || goto fail

echo.
echo ===== DONE. Tell Claude. =====
pause
exit /b 0

:fail
if exist "%B64%" del "%B64%"
echo.
echo ===== Something failed (see above). Nothing more was saved. =====
pause
exit /b 1
