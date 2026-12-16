# 存股獸 安卓：把上傳金鑰和 Google Play 服務帳戶放進 GitHub Secrets（只要做一次）
# 用法：在 PowerShell 執行  & "D:\Projects\ETFToGo\Scripts\setup-android-release-secrets.ps1"
# 會問：金鑰別名、金鑰庫密碼、金鑰密碼（都在 D:\Projects\ETFToGo-android-key\密碼-請保管好.txt），
#       以及 Google Play 服務帳戶金鑰（.json 檔）的位置。
# 密碼不會顯示、不會存檔，也不會出現在指令列：直接從這個視窗交給 gh（GitHub CLI）存成加密的 Secret。
# 放好之後，推一個 android-v2.0.x 的標籤，GitHub 就會自己打包、簽名、上傳 Google Play 並送審。
$ErrorActionPreference = 'Stop'
$repo = 'sonia6891/InvestToGo'
$keystore = 'D:\Projects\ETFToGo-android-key\upload.jks'

function ConvertTo-PlainText([Security.SecureString]$s) {
    $p = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($s)
    try { [Runtime.InteropServices.Marshal]::PtrToStringBSTR($p) } finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($p) }
}
function Set-RepoSecret([string]$name, [string]$value) {
    if (-not $value) { throw "$name 是空的，沒有存。" }
    $value | gh secret set $name --repo $repo
    if ($LASTEXITCODE -ne 0) { throw "$name 沒存成功（gh 有登入嗎？先跑 gh auth status）" }
    Write-Host "已存：$name"
}

if (-not (Test-Path $keystore)) { throw "找不到 $keystore" }
$alias = Read-Host '金鑰別名（key alias）'
$storePass = ConvertTo-PlainText (Read-Host '金鑰庫密碼（store password）' -AsSecureString)
$keyPass = ConvertTo-PlainText (Read-Host '金鑰密碼（key password，和上面一樣就直接按 Enter）' -AsSecureString)
if (-not $keyPass) { $keyPass = $storePass }

# 先在這台電腦確認別名和密碼對得上，錯了就不存（keytool 在 Android Studio 或 JDK 裡）。
$keytool = Get-Command keytool -ErrorAction SilentlyContinue
if ($keytool) {
    $storePass | & $keytool.Source -list -keystore $keystore -alias $alias *> $null
    if ($LASTEXITCODE -ne 0) { throw '別名或金鑰庫密碼不對，什麼都沒存。請再執行一次。' }
}

Set-RepoSecret 'ETF_UPLOAD_KEYSTORE_BASE64' ([Convert]::ToBase64String([IO.File]::ReadAllBytes($keystore)))
Set-RepoSecret 'ETF_UPLOAD_KEY_ALIAS' $alias
Set-RepoSecret 'ETF_UPLOAD_STORE_PASSWORD' $storePass
Set-RepoSecret 'ETF_UPLOAD_KEY_PASSWORD' $keyPass
$storePass = $null; $keyPass = $null

$json = Read-Host 'Google Play 服務帳戶金鑰 .json 的完整路徑（還沒有就直接按 Enter 跳過）'
if ($json) {
    $json = $json.Trim('"')
    if (-not (Test-Path $json)) { throw "找不到 $json" }
    $text = Get-Content -Raw -Encoding UTF8 $json
    if ($text -notmatch '"type"\s*:\s*"service_account"') { throw '這不是服務帳戶金鑰（type 不是 service_account），沒有存。' }
    Set-RepoSecret 'PLAY_SERVICE_ACCOUNT_JSON' $text
} else {
    Write-Host '跳過服務帳戶：之後 GitHub 只會打包簽名，不會自動上傳。'
}
Write-Host ''
Write-Host '完成。'
