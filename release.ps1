# MobileHub 一键发布脚本
# 用法：powershell -ExecutionPolicy Bypass -File .\release.ps1 -Notes "本次更新说明"
# 作用：构建 -> 校验签名 -> 复制 APK 到 apk/ -> 重写 latest.json -> 提交并推送到 GitHub

param(
    [string]$Notes = "常规更新",
    [string]$Branch = "main"
)

$ErrorActionPreference = "Stop"
$proj = $PSScriptRoot
Set-Location -LiteralPath $proj

# ---- 工具链路径（换机器只改这三行）----
$JAVA_HOME_DIR = "D:\android-dev\jdk17\jdk-17.0.21.1+2"
$ANDROID_SDK   = "D:\android-dev\sdk"
$GRADLE_HOME   = "D:\android-dev\gradle-8.7"

$env:JAVA_HOME = $JAVA_HOME_DIR
$env:ANDROID_HOME = $ANDROID_SDK
$env:ANDROID_SDK_ROOT = $ANDROID_SDK

# ---- 从 build.gradle 读取版本号 ----
$gradleFile = Join-Path $proj "app\build.gradle"
$content = Get-Content -LiteralPath $gradleFile -Raw
$versionCode = [int]([regex]::Match($content, 'versionCode\s+(\d+)').Groups[1].Value)
$versionName = [regex]::Match($content, 'versionName\s+"([^"]+)"').Groups[1].Value
if (-not $versionCode -or -not $versionName) { throw "无法从 app\build.gradle 解析版本号" }
Write-Host "目标版本: $versionName ($versionCode)"

# ---- 1. 构建 ----
& "$GRADLE_HOME\bin\gradle.bat" -p $proj assembleRelease --no-daemon --console=plain
if ($LASTEXITCODE -ne 0) { throw "构建失败" }

$srcApk = Join-Path $proj "app\build\outputs\apk\release\app-release.apk"
if (-not (Test-Path -LiteralPath $srcApk)) { throw "未找到构建产物" }

# ---- 2. 校验签名 ----
$verify = & "$ANDROID_SDK\build-tools\34.0.0\apksigner.bat" verify --verbose $srcApk
$v1 = ($verify | Select-String 'v1 scheme').Line -match 'true'
$v2 = ($verify | Select-String 'v2 scheme').Line -match 'true'
Write-Host "签名: v1=$v1 v2=$v2"
if (-not $v2) { throw "v2 签名校验未通过，停止发布" }

# ---- 3. 放入 apk/ 并重写清单 ----
$apkDir = Join-Path $proj "apk"
if (-not (Test-Path -LiteralPath $apkDir)) { New-Item -ItemType Directory -Path $apkDir | Out-Null }

$apkName = "MobileHub-$versionName.apk"
$dstApk = Join-Path $apkDir $apkName
Copy-Item -LiteralPath $srcApk -Destination $dstApk -Force
$size = (Get-Item -LiteralPath $dstApk).Length

$json = [ordered]@{
    versionCode = $versionCode
    versionName = $versionName
    apk         = $apkName
    size        = $size
    notes       = $Notes
} | ConvertTo-Json -Depth 3
Set-Content -LiteralPath (Join-Path $apkDir "latest.json") -Value $json -Encoding UTF8
Write-Host "已更新 apk/latest.json ($([math]::Round($size/1MB,2)) MB)"

# ---- 4. 提交并推送 ----
git add -A
git -c user.name="kaige2019" -c user.email="kaige2019@users.noreply.github.com" commit -m "release: v$versionName ($versionCode)"
if ($LASTEXITCODE -ne 0) { Write-Host "没有需要提交的改动，继续推送" }
git push origin $Branch
if ($LASTEXITCODE -ne 0) { throw "推送失败，请检查 GitHub 凭证" }

Write-Host ""
Write-Host "发布完成：https://github.com/kaige2019/mobilehub/tree/$Branch/apk"
Write-Host "客户端下次检查更新即可拉到 v$versionName"