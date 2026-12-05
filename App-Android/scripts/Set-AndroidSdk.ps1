param(
    [string]$SdkPath,
    [string]$ConfigPath,
    [switch]$OpenStudio
)

if ($OpenStudio -and -not $ConfigPath) {
    throw '启动 Android Studio 时请指定本机配置文件。'
}

if ($ConfigPath) {
    $config = Import-PowerShellDataFile -LiteralPath $ConfigPath -ErrorAction Stop
    if (-not $SdkPath) {
        $SdkPath = $config.SdkPath
    }
    $jdkBin = Join-Path $config.JdkPath 'bin'
    if (-not (Test-Path -LiteralPath (Join-Path $jdkBin 'javac.exe') -PathType Leaf)) {
        throw "找不到 JDK：$($config.JdkPath)。"
    }
}

if ($OpenStudio) {
    $androidProject = Join-Path $PSScriptRoot '../android'
    if (-not (Test-Path -LiteralPath $androidProject -PathType Container)) {
        throw 'App-Android/android 尚未生成，请先生成 Android 宿主。'
    }
    $androidProject = (Resolve-Path -LiteralPath $androidProject -ErrorAction Stop).ProviderPath
    if (Get-Process studio64 -ErrorAction SilentlyContinue) {
        throw '请先退出已打开的 Android Studio，再从此会话启动以使用本项目的 JDK。'
    }
    if (-not (Test-Path -LiteralPath $config.StudioPath -PathType Leaf)) {
        throw "找不到 Android Studio：$($config.StudioPath)。"
    }
}

if (-not $SdkPath) {
    $SdkPath = $env:ANDROID_HOME
}
if (-not $SdkPath) {
    $SdkPath = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
}

$SdkPath = (Resolve-Path -LiteralPath $SdkPath -ErrorAction Stop).ProviderPath
$platformTools = Join-Path $SdkPath 'platform-tools'
$adb = Join-Path $platformTools 'adb.exe'

if (-not (Test-Path -LiteralPath $adb -PathType Leaf)) {
    throw "找不到 adb.exe：$adb。请在对应的 SDK 中安装 Android SDK Platform-Tools。"
}

# 只配置当前 PowerShell 会话，让 adb 优先使用选定的 SDK。
$env:ANDROID_HOME = $SdkPath
if ($env:ANDROID_SDK_ROOT) {
    $env:ANDROID_SDK_ROOT = $SdkPath
}
$toolPaths = @($platformTools)
if ($ConfigPath) {
    $env:JAVA_HOME = $config.JdkPath
    $env:STUDIO_GRADLE_JDK = $config.JdkPath
    $toolPaths += $jdkBin
}

$otherPaths = $env:Path -split ';' | Where-Object { $_.TrimEnd('\', '/') -notin $toolPaths }
$env:Path = ($toolPaths + $otherPaths) -join ';'

if ($OpenStudio) {
    Start-Process -FilePath $config.StudioPath -ArgumentList ('"{0}"' -f $androidProject)
}
