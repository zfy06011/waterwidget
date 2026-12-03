# 覆盖升级前置核验
#
# 在把候选包装到既有安装之上以前，先用这个脚本确认四件事。任何一项不过，
# 覆盖安装就必然在最后一步失败，或装上去后用户数据丢失。
#
# 用法：
#   pwsh -File verify-upgrade.ps1 -Candidate dist\WaterWidget-release-candidate.apk
#   pwsh -File verify-upgrade.ps1 -Candidate <new.apk> -Baseline dist\WaterWidget-5.7.0.apk
#
# 退出码：0 全部通过；1 存在不通过项。

param(
    [Parameter(Mandatory = $true)]
    [string]$Candidate,

    # 升级起点。默认用已核验的交付包。
    [string]$Baseline = 'dist\WaterWidget-5.7.0.apk',

    # 已知基线证书指纹。换签名密钥时显式传入新值，否则视为失败。
    [string]$ExpectedCertSha256 = '3febff01aafe32b56dddafd347614e244eb9d47a797ee5257e6e039bcf61c261',

    # 本地 adb install -r 场景。此时 versionCode 相等可接受；
    # 正式发版（默认）要求严格递增。
    [switch]$LocalInstall
)

$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $env:ANDROID_SDK_ROOT }
if (-not $sdk) { throw '请设置 ANDROID_HOME，指向 Android SDK 目录。' }
$aapt2     = Join-Path $sdk 'build-tools\36.0.0\aapt2.exe'
$apksigner = Join-Path $sdk 'build-tools\36.0.0\apksigner.bat'

foreach ($tool in @($aapt2, $apksigner)) {
    if (-not (Test-Path $tool)) { throw "缺少工具：$tool" }
}

function Resolve-ApkPath([string]$p) {
    if ([System.IO.Path]::IsPathRooted($p)) { return $p }
    return (Join-Path $root $p)
}

$candidatePath = Resolve-ApkPath $Candidate
$baselinePath  = Resolve-ApkPath $Baseline

if (-not (Test-Path $candidatePath)) { throw "候选包不存在：$candidatePath" }

# 读取 APK 的包信息与签名信息
function Get-ApkFacts([string]$path) {
    $badging = & $aapt2 dump badging $path 2>&1

    $pkgLine = $badging | Where-Object { $_ -match '^package:' } | Select-Object -First 1
    if (-not $pkgLine) { throw "无法读取包信息：$path" }

    $name    = if ($pkgLine -match "name='([^']*)'")          { $matches[1] } else { '' }
    $versionCode = if ($pkgLine -match "versionCode='([^']*)'") { $matches[1] } else { '' }
    $versionName = if ($pkgLine -match "versionName='([^']*)'") { $matches[1] } else { '' }

    $minSdk = $badging | Where-Object { $_ -match '^minSdkVersion:' } | Select-Object -First 1
    $minSdk = if ($minSdk -match "'([^']*)'") { $matches[1] } else { '' }

    $nativeCodes = ($badging | Where-Object { $_ -match '^native-code:' }) -join ' '

    $debuggable = [bool]($badging | Where-Object { $_ -match 'application-debuggable' })

    $certLine = & $apksigner verify --print-certs $path 2>&1 |
        Where-Object { $_ -match 'Signer #1 certificate SHA-256 digest' } | Select-Object -First 1
    $cert = if ($certLine -match 'digest:\s*([0-9a-fA-F]+)') { $matches[1].ToLower() } else { '' }

    $schemes = & $apksigner verify --verbose $path 2>&1 |
        Where-Object { $_ -match 'Verified using v' }

    $verified = $LASTEXITCODE -eq 0

    [pscustomobject]@{
        Path          = $path
        Package       = $name
        VersionCode   = $versionCode
        VersionName   = $versionName
        MinSdk        = $minSdk
        NativeCodes   = $nativeCodes.Trim()
        Debuggable    = $debuggable
        CertSha256    = $cert
        Schemes       = ($schemes -join '; ')
        SignatureOk   = $verified
        Sha256        = (Get-FileHash $path -Algorithm SHA256).Hash
    }
}

Write-Host "读取基线：$baselinePath" -ForegroundColor Cyan
$base = Get-ApkFacts $baselinePath
Write-Host "读取候选：$candidatePath" -ForegroundColor Cyan
$cand = Get-ApkFacts $candidatePath

Write-Host ''
Write-Host '--- 基线 ---' -ForegroundColor DarkGray
$base | Format-List | Out-String | Write-Host
Write-Host '--- 候选 ---' -ForegroundColor DarkGray
$cand | Format-List | Out-String | Write-Host

# ---- 四项硬性条件 ----
$results = [System.Collections.Generic.List[object]]::new()

function Add-Check([string]$name, [bool]$ok, [string]$detail) {
    $results.Add([pscustomobject]@{ Check = $name; Ok = $ok; Detail = $detail })
}

Add-Check 'applicationId 相同' ($cand.Package -eq $base.Package) `
    "基线 $($base.Package) / 候选 $($cand.Package)"

$baseVc = 0; $candVc = 0
[void][int]::TryParse($base.VersionCode, [ref]$baseVc)
[void][int]::TryParse($cand.VersionCode, [ref]$candVc)

# adb install -r 允许相同 versionCode 覆盖；正式发版要求严格递增。
# 真机实测（2026-11-27，小米 14 / Android 16）：同版本号 -r 安装成功。
if ($LocalInstall) {
    Add-Check 'versionCode 不低于基线（本地 -r 覆盖）' ($candVc -ge $baseVc) `
        "基线 $baseVc / 候选 $candVc"
} else {
    Add-Check 'versionCode 严格递增（正式发版）' ($candVc -gt $baseVc) `
        "基线 $baseVc / 候选 $candVc"
}

Add-Check '签名证书与基线一致' ($cand.CertSha256 -eq $ExpectedCertSha256.ToLower()) `
    "期望 $ExpectedCertSha256 / 实际 $($cand.CertSha256)"

Add-Check '候选包不可调试' (-not $cand.Debuggable) `
    $(if ($cand.Debuggable) { '仍带 application-debuggable 标记' } else { '无 debuggable 标记' })

# ---- 提示项（不计入失败，但覆盖安装后可能出问题） ----
$warnings = [System.Collections.Generic.List[string]]::new()

if ($cand.SignatureOk -ne $true) {
    $warnings.Add("候选包签名校验未通过，apksigner 退出码非 0")
}
if ($cand.MinSdk -ne $base.MinSdk) {
    $warnings.Add("minSdk 从 $($base.MinSdk) 变为 $($cand.MinSdk)，低于新值的设备无法安装")
}
if ($cand.NativeCodes -ne $base.NativeCodes) {
    $warnings.Add("原生库 ABI 从 [$($base.NativeCodes)] 变为 [$($cand.NativeCodes)]")
}
if ($cand.Schemes -notmatch 'v3 scheme \(APK Signature Scheme v3\): true') {
    $warnings.Add("候选包未启用 v3 签名方案（当前仅有 v2）")
}

Write-Host ''
Write-Host '=== 覆盖升级前置核验 ===' -ForegroundColor Cyan
$failed = 0
foreach ($r in $results) {
    if ($r.Ok) {
        Write-Host ("  [通过] {0}  —  {1}" -f $r.Check, $r.Detail) -ForegroundColor Green
    } else {
        Write-Host ("  [不通过] {0}  —  {1}" -f $r.Check, $r.Detail) -ForegroundColor Red
        $failed++
    }
}

if ($warnings.Count -gt 0) {
    Write-Host ''
    Write-Host '提示：' -ForegroundColor Yellow
    $warnings | ForEach-Object { Write-Host "  - $_" -ForegroundColor Yellow }
}

Write-Host ''
Write-Host '--- 需真机完成、本脚本无法验证 ---' -ForegroundColor DarkGray
@(
    '账号与设备绑定是否保留',
    '默认设备是否仍指向原设备',
    '历史账单与饮水记录是否完整',
    '待查充值订单是否仍可续查（PendingRechargeOrders）',
    '自动任务计划是否仍在调度',
    '桌面小部件是否需重新添加',
    '通知栏磁贴是否需移除再加（SystemUI 缓存绑定，Android 行为）'
) | ForEach-Object { Write-Host "  [待真机] $_" -ForegroundColor DarkGray }

Write-Host ''
if ($failed -gt 0) {
    Write-Host "结论：$failed 项不通过，不要执行覆盖安装。" -ForegroundColor Red
    exit 1
}

Write-Host '结论：四项前置条件全部通过，可以进入真机覆盖升级演练。' -ForegroundColor Green
exit 0
