<#
.SYNOPSIS
  优脉云跨境 ERP 一键本地启动脚本（零 Docker 极速模式：直连本地 MySQL 8.0 + Redis 6379）
#>
$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "  优脉云跨境 ERP — 本地全栈启动 (local profile)" -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan

# 1. 检查 Redis 6379
$redisUp = Test-NetConnection -ComputerName 127.0.0.1 -Port 6379 -InformationLevel Quiet
if (-not $redisUp) {
    $localRedis = "D:\Redis\Redis-x64-3.0.504\redis-server.exe"
    if (Test-Path $localRedis) {
        Write-Host "[1/3] 启动本地 Redis 6379..." -ForegroundColor Yellow
        Start-Process -FilePath $localRedis -ArgumentList "D:\Redis\Redis-x64-3.0.504\redis.windows.conf" -WindowStyle Minimized
        Start-Sleep -Seconds 2
    } else {
        Write-Warning "Redis 6379 未监听且未检测到默认路径，请先启动本地 Redis 或 Docker Compose。"
    }
} else {
    Write-Host "[1/3] Redis 6379 已就绪。" -ForegroundColor Green
}

# 2. 启动 Spring Boot 3 后端 (8080)
Write-Host "[2/3] 启动后端 Spring Boot 3 服务 (http://127.0.0.1:8080)..." -ForegroundColor Yellow
Start-Process powershell -ArgumentList "-NoExit", "-Command", "Set-Location '$Root\backend'; mvn -pl youmai-bootstrap spring-boot:run"

# 3. 启动 Vue 3 + Element-Plus 前端 (5173)
Write-Host "[3/3] 启动前端 Vue 3 工作台 (http://127.0.0.1:5173)..." -ForegroundColor Yellow
Start-Process powershell -ArgumentList "-NoExit", "-Command", "Set-Location '$Root\frontend'; npm run dev"

Write-Host ""
Write-Host "启动指令已发出！稍等约 15 秒后访问：" -ForegroundColor Green
Write-Host "  - 前端跨境 ERP 工作台: http://127.0.0.1:5173" -ForegroundColor White
Write-Host "  - Knife4j API 文档:    http://127.0.0.1:8080/doc.html" -ForegroundColor White
Write-Host "  - 演示账号(密码123456): admin(全店) / ops_us(美区101,102) / ops_sea(新加坡103)" -ForegroundColor White
