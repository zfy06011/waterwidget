# 一键构建 WaterWidget 通用版 APK
#
# 把踩过的坑全部固化，避免每次重新摸索：
#  1. TMP 必须指到可写目录。Gradle daemon 会固化启动时的 java.io.tmpdir，
#     若沙箱拒绝该目录，Kotlin 编译器会报 AccessDeniedException。
#  2. 必须传四个 ANDROID_KEYSTORE_* 变量。缺了会静默回退到 Android Debug 签名，
#     覆盖安装时报 INSTALL_FAILED_UPDATE_INCOMPATIBLE。
#  3. GRADLE_USER_HOME 必须是 gradle-home，否则 native-platform.dll 加载失败。
#
# 用法：  pwsh -File build.ps1
#         pwsh -File build.ps1 -Install    # 构建后直接装到已连接设备
#         pwsh -File build.ps1 -Release    # 构建不可调试的正式候选包
#         pwsh -File build.ps1 -ArchiveUi  # 构建内置插件版的档案界面更新包
#
# 签名口令来源（按优先级）：
#   1. 已存在的环境变量 ANDROID_KEYSTORE_*（CI 注入）
#   2. 本地凭据文件 signing.local.psd1（已在 .gitignore）
# 两者都没有时**直接失败**，不回退到 debug 签名 —— 静默回退会让交付包
# 与既有安装的签名不一致，覆盖安装必然失败，且要等到安装那一步才发现。

param(
    [switch]$Install,
    [switch]$Clean,
    [switch]$Release,
    [switch]$ArchiveUi
)

$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$proj = Join-Path $root 'android'

# ---- 环境 ----
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = $env:ANDROID_SDK_ROOT }
if (-not $env:ANDROID_HOME) { throw '请设置 ANDROID_HOME，指向 Android SDK 目录。' }
if ($env:JAVA_HOME) { $env:PATH = "$env:JAVA_HOME\bin;$env:PATH" }
if ($ArchiveUi) { $Release = $true }
if ($env:FLUTTER_ROOT) { $env:PATH = "$env:FLUTTER_ROOT\bin;$env:PATH" }
$flutter = (Get-Command flutter -ErrorAction Stop).Source

# ---- 签名凭据 ----
# 本地文件格式（PowerShell 数据文件，不要提交）：
#   @{
#       KeystorePath = 'E:\path\to\waterwidget-ww.jks'
#       StorePassword = '...'
#       KeyAlias = 'ww'
#       KeyPassword = '...'
#   }
$credentialsFile = Join-Path $root 'signing.local.psd1'

$needed = @(
    'ANDROID_KEYSTORE_PATH',
    'ANDROID_KEYSTORE_PASSWORD',
    'ANDROID_KEY_ALIAS',
    'ANDROID_KEY_PASSWORD'
)

$missing = $needed | Where-Object {
    -not (Get-Item "env:$_" -ErrorAction SilentlyContinue) -or
    [string]::IsNullOrWhiteSpace((Get-Item "env:$_" -ErrorAction SilentlyContinue).Value)
}

if ($missing.Count -gt 0) {
    if (Test-Path $credentialsFile) {
        $creds = Import-PowerShellDataFile -Path $credentialsFile
        if ($creds.KeystorePath)    { $env:ANDROID_KEYSTORE_PATH     = $creds.KeystorePath }
        if ($creds.StorePassword)   { $env:ANDROID_KEYSTORE_PASSWORD = $creds.StorePassword }
        if ($creds.KeyAlias)        { $env:ANDROID_KEY_ALIAS         = $creds.KeyAlias }
        if ($creds.KeyPassword)     { $env:ANDROID_KEY_PASSWORD      = $creds.KeyPassword }
    } else {
        throw @"
缺少签名凭据，拒绝构建。

缺少的变量：$($missing -join ', ')

两种补法（任选其一）：
  A. 设置环境变量 ANDROID_KEYSTORE_PATH / ANDROID_KEYSTORE_PASSWORD /
     ANDROID_KEY_ALIAS / ANDROID_KEY_PASSWORD
  B. 创建本地凭据文件：$credentialsFile
     （格式见本脚本「签名凭据」注释；该文件已在 .gitignore 中排除）

不回退到 debug 签名是刻意设计：debug 签名与既有安装不一致，
覆盖安装会在最后一步失败，而那时已经浪费了一次完整构建。
"@
    }
}

# 复核：补齐之后仍缺就继续失败
$stillMissing = $needed | Where-Object {
    -not (Get-Item "env:$_" -ErrorAction SilentlyContinue) -or
    [string]::IsNullOrWhiteSpace((Get-Item "env:$_" -ErrorAction SilentlyContinue).Value)
}
if ($stillMissing.Count -gt 0) {
    throw "签名凭据不完整，仍缺少：$($stillMissing -join ', ')"
}

$keystorePath = $env:ANDROID_KEYSTORE_PATH
if (-not (Test-Path $keystorePath)) {
    throw "密钥库文件不存在：$keystorePath"
}

$gradle = Join-Path $proj 'gradlew.bat'

# ---- 任务 ----
# androidTest 必须一起编译：CI 会跑 assembleDebugAndroidTest，
# 只跑 testDebugUnitTest + assembleDebug 会漏掉 androidTest 里的死引用。
$tasks = @()
if ($Clean) { $tasks += 'clean' }
$reportTask = 'testDebugUnitTest'
Push-Location (Join-Path $proj 'flutter_ui')
try {
    & $flutter pub get
    if ($LASTEXITCODE) { throw "Flutter 依赖解析失败，exit=$LASTEXITCODE" }
    & $flutter analyze --no-pub lib test
    if ($LASTEXITCODE) { throw "Flutter 静态检查失败，exit=$LASTEXITCODE" }
    & $flutter test --no-pub
    if ($LASTEXITCODE) { throw "Flutter 界面测试失败，exit=$LASTEXITCODE" }
} finally { Pop-Location }
if ($ArchiveUi) {
    $reportTask = 'testReleaseUnitTest'
    $tasks += @('-PclientFixPreview=true', '-Pandroid.onlyEnableUnitTestForTheTestedBuildType=false', ':app:assembleRelease', ":app:$reportTask")
    foreach ($suite in @('builtin.BuiltinPluginsTest', 'plugin.PluginImporterTest', 'plugin.PluginClientTest', 'wplug.*', 'ui.*', 'WalletModelsTest', 'AccountDeviceMigrationTest', 'ble.DormDoor*Test')) {
        $tasks += @('--tests', "com.water.widget.$suite")
    }
} elseif ($Release) {
    $tasks += $reportTask
    $tasks += 'assembleRelease'
} else {
    $tasks += $reportTask
    $tasks += @('assembleDebug', 'assembleDebugAndroidTest')
}

Write-Host "构建：$($tasks -join ' ')" -ForegroundColor Cyan
& $gradle -p $proj @tasks
if ($LASTEXITCODE -ne 0) { throw "构建失败，exit=$LASTEXITCODE" }

# ---- 汇总测试结果 ----
$repDir = Join-Path $proj "app\build\test-results\$reportTask"
if (Test-Path $repDir) {
    $total = 0; $fail = 0; $skip = 0; $classes = 0
    foreach ($f in Get-ChildItem $repDir -Filter '*.xml') {
        [xml]$d = Get-Content $f.FullName
        $total += [int]$d.testsuite.tests
        $fail  += [int]$d.testsuite.failures
        $skip  += [int]$d.testsuite.skipped
        $classes++
    }
    Write-Host "单测：$classes 类 / $total 项，失败 $fail，跳过 $skip" -ForegroundColor Green
    if ($fail -gt 0) { throw "存在失败用例" }
} else {
    throw "未找到单测结果目录：$repDir"
}

# ---- 发布 ----
if ($Release) {
    $apk = Join-Path $proj 'app\build\outputs\apk\release\app-release.apk'
    $dst = if ($ArchiveUi) { Join-Path $root 'dist\WaterWidget-5.7.0-archive-ui.apk' } else { Join-Path $root 'dist\WaterWidget-release-candidate.apk' }
} else {
    $apk = Join-Path $proj 'app\build\outputs\apk\debug\app-debug.apk'
    $dst = Join-Path $root 'dist\WaterWidget-5.7.0.apk'
}

if (-not (Test-Path $apk)) { throw "构建产物不存在：$apk" }

New-Item -ItemType Directory -Force -Path (Split-Path $dst) | Out-Null
Copy-Item $apk $dst -Force
$hash = (Get-FileHash $dst -Algorithm SHA256).Hash
Write-Host "已发布：$dst" -ForegroundColor Green
Write-Host "SHA-256：$hash"

# ---- 签名与调试标记核验 ----
$apksigner = Join-Path $env:ANDROID_HOME 'build-tools\36.0.0\apksigner.bat'
$aapt2     = Join-Path $env:ANDROID_HOME 'build-tools\36.0.0\aapt2.exe'

if (Test-Path $aapt2) {
    $badging = & $aapt2 dump badging $dst 2>&1
    $debuggable = $badging | Where-Object { $_ -match 'application-debuggable' }
    $pkgLine    = $badging | Where-Object { $_ -match '^package:' } | Select-Object -First 1
    Write-Host "包信息：$pkgLine"
    if ($debuggable) {
        if ($Release) {
            throw "正式候选包仍带 debuggable 标记，拒绝发布"
        }
        Write-Host "提示：当前为调试包，带 debuggable 标记（正式包请用 -Release）" -ForegroundColor Yellow
    } else {
        Write-Host "debuggable：否" -ForegroundColor Green
    }
}

if (Test-Path $apksigner) {
    $certLine = & $apksigner verify --print-certs $dst 2>&1 |
        Where-Object { $_ -match 'SHA-256 digest' } | Select-Object -First 1
    Write-Host "签名：$certLine"
    if ($LASTEXITCODE -ne 0 -or -not $certLine) { throw "无法验证 APK 签名" }
}

if ($Install) {
    $adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
    $devices = & $adb devices | Where-Object { $_ -match '\sdevice$' }
    if (-not $devices) { throw "没有已连接的设备" }
    & $adb install -r $dst
    if ($LASTEXITCODE -ne 0) { throw "安装失败，exit=$LASTEXITCODE" }
    Write-Host '提示：覆盖安装后，通知栏磁贴需从面板移除再拖回一次才会恢复。' -ForegroundColor Yellow
}
