<#
.SYNOPSIS
    将 Docker Desktop 安装并全部迁移数据目录至 E:\Docker（不占用 C 盘空间）
.DESCRIPTION
    请右键“以管理员身份运行 PowerShell”，然后执行本脚本。
#>

$ErrorActionPreference = "Stop"
$isAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $isAdmin) {
    Write-Host "[提示] 正在请求管理员权限以安装 Docker Desktop 到 E:\Docker..." -ForegroundColor Yellow
    Start-Process powershell -Verb RunAs -ArgumentList "-NoProfile -ExecutionPolicy Bypass -File `"$PSCommandPath`""
    exit 0
}

$dockerRoot = "E:\Docker"
$installDir = "$dockerRoot\DockerDesktop"
$wslDataDir = "$dockerRoot\wsl-data"
$winDataDir = "$dockerRoot\windows-data"
$installerPath = "$dockerRoot\DockerDesktopInstaller.exe"

New-Item -ItemType Directory -Force -Path $dockerRoot, $installDir, $wslDataDir, $winDataDir | Out-Null

Write-Host "[1/3] 确保 WSL2 功能已启用..." -ForegroundColor Cyan
wsl --install --no-distribution 2>$null | Out-Null

if (-not (Test-Path $installerPath)) {
    Write-Host "[2/3] 正在下载官方 Docker Desktop Installer 到 $installerPath ..." -ForegroundColor Cyan
    $url = "https://desktop.docker.com/win/main/amd64/Docker%20Desktop%20Installer.exe"
    Invoke-WebRequest -Uri $url -OutFile $installerPath -UseBasicParsing
} else {
    Write-Host "[2/3] 已存在安装包：$installerPath" -ForegroundColor Green
}

Write-Host "[3/3] 正在静默安装 Docker Desktop 到 $installDir（数据目录落 E 盘）..." -ForegroundColor Cyan
$argsList = @(
    "install",
    "--accept-license",
    "--installation-dir=`"$installDir`"",
    "--wsl-default-data-root=`"$wslDataDir`"",
    "--windows-containers-default-data-root=`"$winDataDir`""
)
Start-Process -FilePath $installerPath -ArgumentList $argsList -Wait

Write-Host "`n[完成] Docker Desktop 已安装到 E:\Docker！如需首次启用 WSL2 请重启电脑一次，之后即可运行：docker compose -f deploy/docker-compose.yml up -d" -ForegroundColor Green
