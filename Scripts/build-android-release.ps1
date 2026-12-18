# 存股獸 安卓 正式版 AAB 打包：在這台電腦打包，不用 GitHub（用 ETFToGo-android-key\upload.jks 簽名）
# 用法：在 PowerShell 執行  & "D:\Projects\ETFToGo\Scripts\build-android-release.ps1"
# 只問兩件事，複製貼上就好：
#   1. 金鑰庫密碼（D:\Projects\ETFToGo-android-key\密碼-請保管好.txt）
#   2. Meta 用戶端權杖（Meta 後台 › 存股獸 › 應用程式設定 › 進階 ›「用戶端權杖」）
# 金鑰別名自己從金鑰檔讀。金鑰密碼用金鑰庫密碼：upload.jks 是 PKCS12，keytool 不支援兩個密碼不同。
# 輸入的東西不會顯示、不會存檔，打包完就從這個視窗清掉。
# 會做：檢查別名和密碼 → 跑全部安卓測試 → 打包簽名 → 檢查簽名和 Meta 編號 → 把 AAB 放到 D:\Projects\ETFToGo-android-builds
# 不會上傳、也不會送審：AAB 要拖進 Play Console。
$ErrorActionPreference = 'Stop'
$repo = 'sonia6891/InvestToGo'
$android = (Resolve-Path (Join-Path $PSScriptRoot '..\android')).Path
$keystore = 'D:\Projects\ETFToGo-android-key\upload.jks'
$outDir = 'D:\Projects\ETFToGo-android-builds'
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = 'D:\dev\jdk17' }
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = 'D:\dev\Android\Sdk' }
if (-not $env:GRADLE_OPTS) { $env:GRADLE_OPTS = '-Djava.io.tmpdir=D:/dev/tmp' }
$keytool = Join-Path $env:JAVA_HOME 'bin\keytool.exe'
$jarsigner = Join-Path $env:JAVA_HOME 'bin\jarsigner.exe'

# Windows PowerShell 5.1 把外部程式寫到 stderr 的字（keytool 的警告、提示）當成錯誤，在 Stop 模式下會直接中斷；
# 跑外部程式時暫時用 Continue，成功與否看 $LASTEXITCODE。
function Invoke-Native([scriptblock]$block) {
    $old = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    try { & $block } finally { $ErrorActionPreference = $old }
}
function ConvertTo-PlainText([Security.SecureString]$s) {
    $p = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($s)
    try { [Runtime.InteropServices.Marshal]::PtrToStringBSTR($p) } finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($p) }
}

if (-not (Test-Path $keystore)) { throw "找不到 $keystore" }
if (-not (Test-Path $keytool)) { throw "找不到 $keytool（JAVA_HOME 要指到 JDK 17）" }

# Meta 應用程式編號不是祕密（和 iPhone 同一個）：從 GitHub 的 META_APP_ID 變數拿，拿不到才問。
$metaId = ''
try { $metaId = "$(Invoke-Native { gh variable get META_APP_ID --repo $repo 2>$null })".Trim() } catch { }
if (-not $metaId) { $metaId = (Read-Host 'Meta 應用程式編號（Meta 後台 › 存股獸 › 應用程式設定 › 基本資料）').Trim() }
if ($metaId -notmatch '^\d+$') { throw "Meta 應用程式編號不對：$metaId" }

# 金鑰別名不是祕密：不用密碼也列得出來（keytool 只會警告沒驗證完整性）。金鑰檔裡只有一把才自動用。
$aliases = @((Invoke-Native { '' | & $keytool -list -keystore $keystore 2>&1 }) | ForEach-Object { "$_" } | Where-Object { $_ -match ',\s*PrivateKeyEntry' } | ForEach-Object { ($_ -split ',')[0].Trim() })
if ($aliases.Count -eq 1) { $alias = $aliases[0]; Write-Host "金鑰別名：$alias" } else { $alias = (Read-Host '金鑰別名（key alias）').Trim() }

$storePass = ConvertTo-PlainText (Read-Host '貼上金鑰庫密碼（不會顯示），按 Enter' -AsSecureString)
$metaToken = (ConvertTo-PlainText (Read-Host '貼上 Meta 用戶端權杖（不會顯示），按 Enter' -AsSecureString)).Trim()
if (-not $metaToken) { throw '沒有 Meta 用戶端權杖：打出來的 App 不會回報給 Meta，所以沒有打包。' }

# Play 每次上傳都要更大的版本號碼：用現在的秒數（和 GitHub 打包同一個做法）。
$code = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
$env:ETF_UPLOAD_KEYSTORE = $keystore
$env:ETF_UPLOAD_KEY_ALIAS = $alias
$env:ETF_UPLOAD_STORE_PASSWORD = $storePass
$env:ETF_UPLOAD_KEY_PASSWORD = $storePass
$env:ETF_VERSION_CODE = "$code"
$env:META_APP_ID = $metaId
$env:META_CLIENT_TOKEN = $metaToken
try {
    Invoke-Native { & $keytool -list -keystore $keystore -alias $alias -storepass:env ETF_UPLOAD_STORE_PASSWORD *> $null }
    if ($LASTEXITCODE -ne 0) { throw '金鑰庫密碼不對，沒有打包。請再執行一次。' }
    Write-Host '別名和密碼對了。開始跑測試和打包（大約 5 到 10 分鐘）……'
    Push-Location $android
    try {
        & .\gradlew.bat :core:test :app:testDebugUnitTest :app:bundleRelease --console=plain
        if ($LASTEXITCODE -ne 0) { throw '測試或打包失敗，請看上面的錯誤訊息（金鑰密碼打錯也會在這裡失敗）。' }
    } finally { Pop-Location }
} finally {
    Remove-Item Env:ETF_UPLOAD_STORE_PASSWORD, Env:ETF_UPLOAD_KEY_PASSWORD, Env:ETF_UPLOAD_KEY_ALIAS, Env:ETF_UPLOAD_KEYSTORE, Env:ETF_VERSION_CODE, Env:META_APP_ID, Env:META_CLIENT_TOKEN -ErrorAction SilentlyContinue
    $storePass = $null; $keyPass = $null; $metaToken = $null
}

$aab = Join-Path $android 'app\build\outputs\bundle\release\app-release.aab'
$verify = (Invoke-Native { & $jarsigner -verify $aab 2>&1 } | Out-String)
if ($verify -notmatch 'jar verified') { throw "AAB 的簽名檢查沒過，不要上傳：$verify" }
# Meta 編號要真的進到這次的正式版，不然 App 不會回報給 Meta（只檢查有沒有，不印出權杖）。
$buildConfig = Get-Content -Raw -Encoding UTF8 (Join-Path $android 'app\build\generated\source\buildConfig\release\com\sonia\etftogo\BuildConfig.java')
if ($buildConfig -notmatch ('META_APP_ID = "' + $metaId + '"') -or $buildConfig -match 'META_CLIENT_TOKEN = ""') {
    throw 'Meta 編號沒有進到這次的打包，不要上傳。'
}
$version = ([regex]::Match((Get-Content -Raw (Join-Path $android 'app\build.gradle.kts')), 'versionName = "([^"]+)"')).Groups[1].Value
New-Item -ItemType Directory -Force $outDir | Out-Null
$out = Join-Path $outDir "etftogo-$version-code$code.aab"
Copy-Item $aab $out
Write-Host ''
Write-Host "完成：$out"
Write-Host "版本 $version，versionCode $code；測試全過、簽名對、Meta 編號在裡面。"
Write-Host '還沒上傳：要上架時把這個檔案拖進 Play Console 的正式版新版本。'
