# Hiru RTC 健康检查脚本
# 用法: .\health-check.ps1

param(
    [string]$BackendUrl = "http://localhost:8222",
    [string]$LiveKitUrl = "http://localhost:7880"
)

$ErrorActionPreference = "Continue"

function Test-Port($host_, $port) {
    try {
        $tcp = New-Object System.Net.Sockets.TcpClient
        $tcp.Connect($host_, $port)
        $tcp.Close()
        return $true
    } catch {
        return $false
    }
}

function Test-Http($url, $expectedCodes = @()) {
    try {
        $response = Invoke-WebRequest -Uri $url -Method GET -TimeoutSec 3 -ErrorAction SilentlyContinue
        if ($expectedCodes.Count -eq 0 -or $expectedCodes -contains $response.StatusCode) {
            return @{ Success = $true; StatusCode = $response.StatusCode }
        }
        return @{ Success = $false; StatusCode = $response.StatusCode }
    } catch {
        return @{ Success = $false; StatusCode = $_.Exception.Response.StatusCode.Value__ }
    }
}

Write-Host "========================================" -ForegroundColor Cyan
Write-Host "  Hiru RTC 健康检查" -ForegroundColor Cyan
Write-Host "========================================" -ForegroundColor Cyan

$allOk = $true

# 检查 LiveKit
Write-Host "`n[LiveKit] $LiveKitUrl" -ForegroundColor Yellow
$livekit = Test-Http $LiveKitUrl @(200, 404)
if ($livekit.Success) {
    Write-Host "  状态: 运行中 (HTTP $($livekit.StatusCode))" -ForegroundColor Green
    
    # 检查端口
    if (Test-Port "localhost" 7880) {
        Write-Host "  TCP 7880: 开放" -ForegroundColor Green
    } else {
        Write-Host "  TCP 7880: 未开放" -ForegroundColor Red
        $allOk = $false
    }
    if (Test-Port "localhost" 7881) {
        Write-Host "  TCP 7881: 开放" -ForegroundColor Green
    } else {
        Write-Host "  TCP 7881: 未开放" -ForegroundColor Yellow
    }
} else {
    Write-Host "  状态: 不可用 (HTTP $($livekit.StatusCode))" -ForegroundColor Red
    $allOk = $false
}

# 检查 Redis
Write-Host "`n[Redis] localhost:6379" -ForegroundColor Yellow
if (Test-Port "localhost" 6379) {
    Write-Host "  TCP 6379: 开放" -ForegroundColor Green
} else {
    Write-Host "  TCP 6379: 未开放" -ForegroundColor Red
    $allOk = $false
}

# 检查 coturn
Write-Host "`n[coturn] localhost:3478" -ForegroundColor Yellow
if (Test-Port "localhost" 3478) {
    Write-Host "  TCP 3478: 开放" -ForegroundColor Green
} else {
    Write-Host "  TCP 3478: 未开放" -ForegroundColor Yellow
}

# 检查后端
Write-Host "`n[Backend] $BackendUrl" -ForegroundColor Yellow
$backend = Test-Http "$BackendUrl/api/v1/hello"
if ($backend.Success) {
    Write-Host "  API: 运行中 (HTTP $($backend.StatusCode))" -ForegroundColor Green
} else {
    Write-Host "  API: 不可用" -ForegroundColor Red
    $allOk = $false
}

# 检查 RTC Token API
$tokenApi = Test-Http "$BackendUrl/rtc/token" @(200, 401, 403)
if ($tokenApi.Success) {
    Write-Host "  RTC Token API: 运行中 (HTTP $($tokenApi.StatusCode))" -ForegroundColor Green
} else {
    Write-Host "  RTC Token API: 不可用" -ForegroundColor Red
    $allOk = $false
}

# 检查 Docker 容器
Write-Host "`n[Docker 容器]" -ForegroundColor Yellow
try {
    $containers = docker compose ps --format json 2>$null | ConvertFrom-Json
    if ($containers) {
        foreach ($c in $containers) {
            $status = if ($c.State -eq "running") { "Green" } else { "Red" }
            Write-Host "  $($c.Name): $($c.State)" -ForegroundColor $status
            if ($c.State -ne "running") { $allOk = $false }
        }
    } else {
        Write-Host "  无运行中的容器" -ForegroundColor Yellow
    }
} catch {
    Write-Host "  Docker 未运行" -ForegroundColor Red
    $allOk = $false
}

# 总结
Write-Host "`n========================================" -ForegroundColor Cyan
if ($allOk) {
    Write-Host "  所有服务正常运行" -ForegroundColor Green
    Write-Host "========================================" -ForegroundColor Cyan
    exit 0
} else {
    Write-Host "  部分服务异常，请检查日志" -ForegroundColor Red
    Write-Host "========================================" -ForegroundColor Cyan
    Write-Host "查看日志: docker compose logs -f" -ForegroundColor Yellow
    exit 1
}
