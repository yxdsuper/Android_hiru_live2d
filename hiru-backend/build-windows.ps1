# Windows local dev build script (CGO + libopus)
# Prerequisite: MSYS2 installed, and in MINGW64 terminal run:
#   pacman -S mingw-w64-x86_64-gcc mingw-w64-x86_64-opus mingw-w64-x86_64-pkg-config
#
# Usage (run inside hiru-backend dir):
#   .\build-windows.ps1          # build only
#   .\build-windows.ps1 -Run     # build and run

param(
    [switch]$Run
)

$ErrorActionPreference = "Stop"

# MSYS2 MINGW64 bin path (edit if installed elsewhere; default C:\msys64)
$Msys2Bin = "C:\msys64\mingw64\bin"

if (-not (Test-Path "$Msys2Bin\gcc.exe")) {
    Write-Host "[ERROR] gcc not found at: $Msys2Bin\gcc.exe" -ForegroundColor Red
    Write-Host "Install MSYS2 first, then in MINGW64 terminal run:" -ForegroundColor Yellow
    Write-Host "  pacman -S mingw-w64-x86_64-gcc mingw-w64-x86_64-opus mingw-w64-x86_64-pkg-config" -ForegroundColor Yellow
    exit 1
}

# Add MSYS2 toolchain to PATH (gcc / pkg-config / libopus-0.dll all here)
$env:PATH = "$Msys2Bin;$env:PATH"

# Enable CGO with gcc
$env:CGO_ENABLED = "1"
$env:CC = "gcc"

Write-Host "[INFO] Checking opus via pkg-config..." -ForegroundColor Cyan
$opusFlags = & pkg-config --cflags --libs opus 2>$null
if ($LASTEXITCODE -ne 0) {
    Write-Host "[ERROR] pkg-config cannot find opus. Install mingw-w64-x86_64-opus" -ForegroundColor Red
    exit 1
}
Write-Host "       opus: $opusFlags" -ForegroundColor Green

Write-Host "[INFO] Downloading modules..." -ForegroundColor Cyan
go mod download

Write-Host "[INFO] Building with CGO..." -ForegroundColor Cyan
go build -o bin/hiru-backend.exe .

if ($LASTEXITCODE -eq 0) {
    Write-Host "[OK] Build done -> bin\hiru-backend.exe" -ForegroundColor Green
    Write-Host "     Runtime needs libopus-0.dll (provided via PATH: $Msys2Bin)" -ForegroundColor DarkGray
} else {
    Write-Host "[FAIL] Build error" -ForegroundColor Red
    exit 1
}

if ($Run) {
    Write-Host "[INFO] Starting backend..." -ForegroundColor Cyan
    & .\bin\hiru-backend.exe
}
