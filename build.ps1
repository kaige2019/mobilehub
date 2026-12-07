# MobileHub 一键构建脚本
# 用法：powershell -ExecutionPolicy Bypass -File .\build.ps1
# 可选参数：-Task assembleDebug（默认 assembleRelease）

param(
    [string]$Task = "assembleRelease"
)

$ErrorActionPreference = "Stop"
$proj = $PSScriptRoot

# ---- 工具链路径（换机器只改这三行）----
$JAVA_HOME_DIR = "D:\android-dev\jdk17\jdk-17.0.21.1+2"
$ANDROID_SDK   = "D:\android-dev\sdk"
$GRADLE_HOME   = "D:\android-dev\gradle-8.7"

if (-not (Test-Path $JAVA_HOME_DIR)) { throw "未找到 JDK 17：$JAVA_HOME_DIR" }
if (-not (Test-Path $ANDROID_SDK))   { throw "未找到 Android SDK：$ANDROID_SDK" }
if (-not (Test-Path $GRADLE_HOME))   { throw "未找到 Gradle：$GRADLE_HOME" }

$env:JAVA_HOME = $JAVA_HOME_DIR
$env:ANDROID_HOME = $ANDROID_SDK
$env:ANDROID_SDK_ROOT = $ANDROID_SDK

Write-Host "JDK    : $env:JAVA_HOME"
Write-Host "SDK    : $env:ANDROID_HOME"
Write-Host "Gradle : $GRADLE_HOME"
Write-Host "Task   : $Task"
Write-Host "项目   : $proj"
Write-Host ""

& "$GRADLE_HOME\bin\gradle.bat" -p $proj $Task --no-daemon
if ($LASTEXITCODE -ne 0) { throw "构建失败，退出码 $LASTEXITCODE" }

$apkDir = Join-Path $proj "app\build\outputs\apk"
Get-ChildItem $apkDir -Recurse -Filter *.apk | ForEach-Object {
    Write-Host ""
    Write-Host ("产物: " + $_.FullName + "  (" + [math]::Round($_.Length / 1MB, 2) + " MB)")
}