# Hiru RTC 架构一键部署脚本 (Windows PowerShell)
# 用法: .\deploy.ps1 [command]
# 命令: all | infra | backend | client | stop | logs

param(
    [Parameter(Position=0)]
    [ValidateSet("all", "infra", "backend", "client", "stop", "logs", "clean")]
    [string]$Command = "all"
)

$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$projectRoot = Split-Path -Parent $scriptDir
$infraDir = "$scriptDir"

function Write-Header($text) {
    Write-Host "`n========================================" -ForegroundColor Cyan
    Write-Host "  $text" -ForegroundColor Cyan
    Write-Host "========================================" -ForegroundColor Cyan
}

function Write-Success($text) {
    Write-Host "[OK] $text" -ForegroundColor Green
}

function Write-Error($text) {
    Write-Host "[ERR] $text" -ForegroundColor Red
}

function Write-Info($text) {
    Write-Host "[INFO] $text" -ForegroundColor Yellow
}

# ==================== 检查依赖 ====================
function Test-Dependencies {
    Write-Header "检查依赖"
    
    # 检查 Docker
    try {
        docker --version | Out-Null
        Write-Success "Docker 已安装"
    } catch {
        Write-Error "Docker 未安装，请先安装 Docker Desktop"
        exit 1
    }
    
    # 检查 Docker Compose
    try {
        docker compose version | Out-Null
        Write-Success "Docker Compose 已安装"
    } catch {
        Write-Error "Docker Compose 未安装"
        exit 1
    }
    
    # 检查 Go
    try {
        go version | Out-Null
        Write-Success "Go 已安装"
    } catch {
        Write-Error "Go 未安装，请先安装 Go 1.23+"
        exit 1
    }
    
    # 检查 Node (用于前端可选)
    try {
        node --version | Out-Null
        Write-Success "Node.js 已安装"
    } catch {
        Write-Info "Node.js 未安装（仅 hiru-admin 需要）"
    }
}

# ==================== 启动基础设施 ====================
function Start-Infrastructure {
    Write-Header "启动基础设施 (LiveKit + Redis + coturn)"
    
    Set-Location $infraDir
    
    # 创建网络
    try {
        docker network inspect hiru-net 2>$null | Out-Null
        Write-Info "网络 hiru-net 已存在"
    } catch {
        docker network create hiru-net | Out-Null
        Write-Success "创建网络 hiru-net"
    }
    
    # 启动服务
    docker compose up -d
    
    if ($LASTEXITCODE -ne 0) {
        Write-Error "基础设施启动失败"
        exit 1
    }
    
    Write-Success "基础设施启动成功"
    Write-Info "LiveKit: ws://localhost:7880"
    Write-Info "Redis: localhost:6379"
    Write-Info "coturn: localhost:3478"
    
    # 等待 LiveKit 就绪
    Write-Info "等待 LiveKit 就绪..."
    $retries = 0
    while ($retries -lt 30) {
        try {
            $response = Invoke-WebRequest -Uri "http://localhost:7880" -Method GET -TimeoutSec 2 -ErrorAction SilentlyContinue
            if ($response.StatusCode -eq 200 -or $response.StatusCode -eq 404) {
                Write-Success "LiveKit 已就绪"
                break
            }
        } catch {}
        Start-Sleep -Seconds 1
        $retries++
    }
    
    if ($retries -ge 30) {
        Write-Error "LiveKit 启动超时，请检查日志: docker logs hiru-livekit"
        exit 1
    }
}

# ==================== 编译并启动后端 ====================
function Start-Backend {
    Write-Header "编译并启动后端服务"
    
    Set-Location $projectRoot
    
    # 下载依赖
    Write-Info "下载 Go 依赖..."
    go mod download
    if ($LASTEXITCODE -ne 0) {
        Write-Error "依赖下载失败"
        exit 1
    }
    
    # 编译
    Write-Info "编译后端..."
    go build -o bin/hiru-backend.exe .
    if ($LASTEXITCODE -ne 0) {
        Write-Error "后端编译失败"
        exit 1
    }
    
    Write-Success "后端编译成功: bin/hiru-backend.exe"
    
    # 启动后端
    Write-Info "启动后端服务..."
    Write-Info "后端将在 http://localhost:8222 启动"
    
    # 使用 Start-Process 后台启动
    $env:LIVEKIT_URL = "ws://localhost:7880"
    $env:LIVEKIT_API_KEY = "devkey"
    $env:LIVEKIT_API_SECRET = "secret"
    
    Start-Process -FilePath "$projectRoot\bin\hiru-backend.exe" -WorkingDirectory $projectRoot -WindowStyle Normal
    
    Write-Success "后端服务已启动"
    Write-Info "API 地址: http://localhost:8222"
    Write-Info "Swagger: http://localhost:8222/swagger"
    
    Start-Sleep -Seconds 2
}

# ==================== 构建客户端 ====================
function Build-Client {
    Write-Header "构建 Android 客户端"
    
    $clientDir = "$projectRoot\..\app"
    if (-not (Test-Path $clientDir)) {
        $clientDir = "$projectRoot\..\app"
    }
    
    if (-not (Test-Path $clientDir)) {
        Write-Error "客户端目录未找到: $clientDir"
        exit 1
    }
    
    Set-Location $clientDir
    
    # 检查 Android SDK
    if (-not $env:ANDROID_SDK_ROOT -and -not $env:ANDROID_HOME) {
        Write-Error "ANDROID_SDK_ROOT 或 ANDROID_HOME 未设置"
        exit 1
    }
    
    Write-Info "构建 Release APK..."
    .\gradlew assembleRelease
    
    if ($LASTEXITCODE -ne 0) {
        Write-Error "客户端构建失败"
        exit 1
    }
    
    Write-Success "客户端构建成功"
    Write-Info "APK 路径: app/build/outputs/apk/release/app-release.apk"
}

# ==================== 停止服务 ====================
function Stop-All {
    Write-Header "停止所有服务"
    
    # 停止后端进程
    Write-Info "停止后端进程..."
    Get-Process -Name "hiru-backend" -ErrorAction SilentlyContinue | Stop-Process -Force
    
    # 停止 Docker 服务
    Set-Location $infraDir
    docker compose down
    
    Write-Success "所有服务已停止"
}

# ==================== 查看日志 ====================
function Show-Logs {
    Write-Header "查看基础设施日志"
    
    Set-Location $infraDir
    docker compose logs -f
}

# ==================== 清理 ====================
function Clean-All {
    Write-Header "清理所有资源"
    
    # 停止服务
    Stop-All
    
    # 清理 Docker 资源
    Write-Info "清理 Docker 资源..."
    docker system prune -f
    
    # 清理构建产物
    Write-Info "清理构建产物..."
    Remove-Item -Path "$projectRoot\bin" -Recurse -Force -ErrorAction SilentlyContinue
    Remove-Item -Path "$projectRoot\..\app\build" -Recurse -Force -ErrorAction SilentlyContinue
    
    Write-Success "清理完成"
}

# ==================== 主流程 ====================
Write-Host @"
 _   _ _     _              _     _
| | | (_)   | |            | |   (_)
| |_| |_  __| |_   _ ______| |    _ _ __   ___
|  _  | |/ _  | | | |______| |   | |  _  / _ 
| | | | | (_| | |_| |      | |___| | | | |  __/
|_| |_|_|_____| __ _|      |_____|_|_| |_|____|
              __/ |
             |___/

     RTC Architecture Deployment
"@ -ForegroundColor Magenta

switch ($Command) {
    "all" {
        Test-Dependencies
        Start-Infrastructure
        Start-Backend
        Write-Header "部署完成"
        Write-Info "LiveKit:  ws://localhost:7880"
        Write-Info "Backend:  http://localhost:8222"
        Write-Info "Swagger:  http://localhost:8222/swagger"
        Write-Host "`n按任意键查看 LiveKit 日志（Ctrl+C 退出）..." -ForegroundColor Gray
        [void][System.Console]::ReadKey($true)
        Show-Logs
    }
    "infra" {
        Test-Dependencies
        Start-Infrastructure
    }
    "backend" {
        Start-Backend
    }
    "client" {
        Build-Client
    }
    "stop" {
        Stop-All
    }
    "logs" {
        Show-Logs
    }
    "clean" {
        Clean-All
    }
}
