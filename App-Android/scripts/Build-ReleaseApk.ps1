param(
    [ValidateSet('release', 'internal')]
    [string]$Variant = 'release',
    [string]$ApiBaseUrl = '',
    [string]$Architectures = 'arm64-v8a',
    [int]$VersionCode = 0,
    [string]$SdkConfigPath = 'D:\CodeEnvironment\DriftingLeavesV2.Android.psd1',
    [string]$SigningConfigPath = 'D:\CodeEnvironment\DriftingLeavesV2-Android-Signing\signing.psd1',
    [string]$OutputDir = '',
    [string]$BuildStageDir = 'D:\.dl-b',
    [switch]$SkipPrebuild,
    [switch]$Offline
)

$ErrorActionPreference = 'Stop'

# 1. 加载本机 Android SDK、JDK 21 与外部签名配置（密钥库保存在仓库目录之外）。
$appDir = (Resolve-Path (Join-Path $PSScriptRoot '..')).ProviderPath
if (-not $OutputDir) {
    $OutputDir = Join-Path $appDir 'build'
}
& (Join-Path $PSScriptRoot 'Set-AndroidSdk.ps1') -ConfigPath $SdkConfigPath

if (-not (Test-Path -LiteralPath $SigningConfigPath -PathType Leaf)) {
    throw "找不到签名配置文件：$SigningConfigPath"
}
$signing = Import-PowerShellDataFile -LiteralPath $SigningConfigPath
$keystorePath = $signing.KeystorePath
if (-not (Test-Path -LiteralPath $keystorePath -PathType Leaf)) {
    throw "找不到签名密钥库：$keystorePath"
}

$buildTools = Get-ChildItem (Join-Path $env:ANDROID_HOME 'build-tools') -Directory |
    Sort-Object Name -Descending |
    Select-Object -First 1
if (-not $buildTools) {
    throw "找不到 Android SDK build-tools：$env:ANDROID_HOME\build-tools"
}
$zipalign = Join-Path $buildTools.FullName 'zipalign.exe'
$apksigner = Join-Path $buildTools.FullName 'apksigner.bat'

# 2. 解析站点地址，未传参时优先读取环境变量或 App-Android/.env。
if (-not $ApiBaseUrl) {
    $ApiBaseUrl = $env:EXPO_PUBLIC_API_BASE_URL
}
if (-not $ApiBaseUrl) {
    $envFile = Join-Path $appDir '.env'
    if (Test-Path -LiteralPath $envFile -PathType Leaf) {
        $line = Get-Content -LiteralPath $envFile | Where-Object { $_ -match '^\s*EXPO_PUBLIC_API_BASE_URL\s*=' } | Select-Object -First 1
        if ($line) {
            $ApiBaseUrl = ($line -split '=', 2)[1].Trim().Trim('"', "'")
        }
    }
}
if (-not $ApiBaseUrl -or -not $ApiBaseUrl.StartsWith('https://')) {
    throw "发布构建需要有效的 HTTPS 站点地址，当前值：$ApiBaseUrl"
}

$env:DL_ANDROID_VARIANT = $Variant
$env:EXPO_PUBLIC_API_BASE_URL = $ApiBaseUrl
if ($VersionCode -gt 0) {
    $env:DL_ANDROID_VERSION_CODE = [string]$VersionCode
}
if ($Offline) {
    $env:EXPO_OFFLINE = '1'
}

# 3. 同步源码到独立短路径构建目录，规避 Windows 下 Ninja / CMake 260 字符路径限制。
#    按完整路径排除根目录的 node_modules / android / build 等目录，避免误排除 modules/app-build-info/android。
New-Item -ItemType Directory -Path $BuildStageDir -Force | Out-Null
$lockBefore = if (Test-Path -LiteralPath (Join-Path $BuildStageDir 'package-lock.json')) {
    (Get-FileHash (Join-Path $BuildStageDir 'package-lock.json') -Algorithm SHA256).Hash
} else { '' }

$excludeDirs = @(
    (Join-Path $appDir 'node_modules'),
    (Join-Path $appDir 'android'),
    (Join-Path $appDir '.expo'),
    (Join-Path $appDir 'build'),
    (Join-Path $appDir '.gradle'),
    (Join-Path $appDir 'modules\app-build-info\android\build'),
    (Join-Path $appDir 'modules\app-build-info\android\.gradle'),
    (Join-Path $BuildStageDir 'node_modules'),
    (Join-Path $BuildStageDir 'android'),
    (Join-Path $BuildStageDir '.expo'),
    (Join-Path $BuildStageDir 'build'),
    (Join-Path $BuildStageDir '.gradle'),
    (Join-Path $BuildStageDir 'modules\app-build-info\android\build'),
    (Join-Path $BuildStageDir 'modules\app-build-info\android\.gradle')
)
& robocopy.exe $appDir $BuildStageDir /MIR /XD @excludeDirs /XF *.log *.apk /NFL /NDL /NJH /NJS | Out-Null
if ($LASTEXITCODE -gt 7) {
    throw "同步构建源码失败（robocopy 退出码 $LASTEXITCODE）"
}
if (-not (Test-Path -LiteralPath (Join-Path $BuildStageDir 'modules\app-build-info\android\src\main\java\xyz\driftingleaves\admin\buildinfo\MobileSessionModule.kt') -PathType Leaf)) {
    throw '本地原生模块 modules/app-build-info/android 未同步到构建目录'
}

$lockAfter = (Get-FileHash (Join-Path $BuildStageDir 'package-lock.json') -Algorithm SHA256).Hash
$needInstall = (-not (Test-Path -LiteralPath (Join-Path $BuildStageDir 'node_modules'))) -or ($lockBefore -ne $lockAfter)

Push-Location $BuildStageDir
try {
    if ($needInstall) {
        & npm.cmd ci
        if ($LASTEXITCODE -ne 0) { throw 'npm ci 失败' }
    }

    if (-not $SkipPrebuild) {
        & npx.cmd expo prebuild --platform android --clean --no-install
        if ($LASTEXITCODE -ne 0) { throw 'expo prebuild 失败' }
    }

    # 4. 在独立短路径下编译 Release APK。
    $gradleArgs = @(
        '-I', '../scripts/windows-cmake-paths.init.gradle',
        ':app:assembleRelease',
        "-PreactNativeArchitectures=$Architectures",
        '--console=plain'
    )
    if ($Offline) {
        $gradleArgs += '--offline'
    }
    Push-Location (Join-Path $BuildStageDir 'android')
    try {
        & .\gradlew.bat @gradleArgs
        if ($LASTEXITCODE -ne 0) { throw 'Gradle assembleRelease 失败' }
    } finally {
        Pop-Location
    }
} finally {
    Pop-Location
}

$apkDir = Join-Path $BuildStageDir 'android\app\build\outputs\apk\release'
$rawApk = Get-ChildItem -LiteralPath $apkDir -Filter '*.apk' | Select-Object -First 1
if (-not $rawApk) {
    throw "未找到构建输出的 Release APK：$apkDir"
}
$mappingFile = Join-Path $BuildStageDir 'android\app\build\outputs\mapping\release\mapping.txt'
if (Test-Path -LiteralPath $mappingFile -PathType Leaf) {
    $hasMobileSession = Select-String -LiteralPath $mappingFile -SimpleMatch 'xyz.driftingleaves.admin.buildinfo.MobileSessionModule' -Quiet
    $hasBuildInfo = Select-String -LiteralPath $mappingFile -SimpleMatch 'xyz.driftingleaves.admin.buildinfo.AppBuildInfoModule' -Quiet
    if (-not ($hasMobileSession -and $hasBuildInfo)) {
        throw 'Release APK 缺少本地原生模块（MobileSessionModule / AppBuildInfoModule），已中止签名'
    }
}

# 5. 使用固定密钥库对齐并签名，保证每次打包签名指纹完全一致、支持真机覆盖更新。
New-Item -ItemType Directory -Path $OutputDir -Force | Out-Null
$appJson = Get-Content -LiteralPath (Join-Path $appDir 'app.json') -Raw | ConvertFrom-Json
$version = $appJson.expo.version
$vcTag = if ($VersionCode -gt 0) { $VersionCode } elseif ($Variant -eq 'internal') { 4 } else { $appJson.expo.android.versionCode }
$alignedApk = Join-Path $OutputDir "DriftingLeaves-Admin-$Variant-v$version-vc$vcTag-aligned.apk"
$signedApk = Join-Path $OutputDir "DriftingLeaves-Admin-$Variant-v$version-vc$vcTag.apk"

& $zipalign -f -p 4 $rawApk.FullName $alignedApk
if ($LASTEXITCODE -ne 0) { throw 'zipalign 失败' }

& $apksigner sign `
    --ks $keystorePath `
    --ks-key-alias $signing.KeyAlias `
    --ks-pass "pass:$($signing.StorePassword)" `
    --key-pass "pass:$($signing.KeyPassword)" `
    --out $signedApk `
    $alignedApk
if ($LASTEXITCODE -ne 0) { throw 'apksigner sign 失败' }
Remove-Item -LiteralPath $alignedApk -Force -ErrorAction SilentlyContinue

& $apksigner verify --verbose --print-certs $signedApk
if ($LASTEXITCODE -ne 0) { throw 'apksigner verify 失败' }

Write-Host "SIGNED_APK: $signedApk"
