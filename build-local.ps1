# 本机纯命令行构建 APK（无需 Android Studio）
# 用法：.\build-local.ps1
# 工具链默认在 D:\AndroidDev，可用环境变量 ANDROID_DEV_ROOT 覆盖

$ErrorActionPreference = 'Stop'
$env:HTTP_PROXY = ''
$env:HTTPS_PROXY = ''
$env:http_proxy = ''
$env:https_proxy = ''
$ProgressPreference = 'SilentlyContinue'

$dev = if ($env:ANDROID_DEV_ROOT) { $env:ANDROID_DEV_ROOT } else { 'D:\AndroidDev' }
$env:JAVA_HOME = "$dev\jdk-17"
$env:ANDROID_HOME = "$dev\sdk"
$env:ANDROID_SDK_ROOT = "$dev\sdk"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

$gradle = "$dev\gradle-x\gradle-8.9\bin\gradle.bat"
if (-not (Test-Path $gradle)) { throw "Gradle not found: $gradle" }
if (-not (Test-Path "$env:JAVA_HOME\bin\java.exe")) { throw "JDK not found: $env:JAVA_HOME" }
if (-not (Test-Path "$dev\sdk\platforms\android-35")) { throw "Android SDK 35 not found: $dev\sdk" }

$src = Split-Path -Parent $MyInvocation.MyCommand.Path
$buildDir = "$dev\SimplePodcast"

# Kotlin 编译器无法正确处理中文路径，同步到纯英文目录再编译
if ($src -ne $buildDir) {
    New-Item -ItemType Directory -Force -Path $buildDir | Out-Null
    Get-ChildItem -Path $src -Force | Where-Object {
        $_.Name -notin @('build', '.gradle', '.kotlin', '.git', 'app-debug.apk')
    } | ForEach-Object {
        Copy-Item -Path $_.FullName -Destination $buildDir -Recurse -Force
    }
}

& $gradle -p $buildDir assembleDebug --no-daemon
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed with exit code $LASTEXITCODE" }

$apk = "$buildDir\app\build\outputs\apk\debug\app-debug.apk"
$out = Join-Path $src 'app-debug.apk'
Copy-Item -Path $apk -Destination $out -Force
Write-Host "APK ready: $out"
