#!/bin/bash
# Hiru RTC 架构一键部署脚本 (Linux/Mac)
# 用法: ./deploy.sh [command]
# 命令: all | infra | backend | client | stop | logs | clean

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"
INFRA_DIR="$SCRIPT_DIR"

# 颜色定义
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
CYAN='\033[0;36m'
MAGENTA='\033[0;35m'
NC='\033[0m' # No Color

# ==================== 工具函数 ====================
header() {
    echo -e "${CYAN}\n========================================"
    echo -e "  $1"
    echo -e "========================================${NC}"
}

success() {
    echo -e "${GREEN}[OK] $1${NC}"
}

error() {
    echo -e "${RED}[ERR] $1${NC}"
    exit 1
}

info() {
    echo -e "${YELLOW}[INFO] $1${NC}"
}

# ==================== 检查依赖 ====================
check_deps() {
    header "检查依赖"
    
    # Docker
    if ! command -v docker &> /dev/null; then
        error "Docker 未安装，请先安装 Docker"
    fi
    success "Docker 已安装 ($(docker --version | awk '{print $3}'))"
    
    # Docker Compose
    if ! docker compose version &> /dev/null; then
        error "Docker Compose 未安装"
    fi
    success "Docker Compose 已安装"
    
    # Go
    if ! command -v go &> /dev/null; then
        error "Go 未安装，请先安装 Go 1.23+"
    fi
    success "Go 已安装 ($(go version | awk '{print $3}'))"
    
    # 可选：Node.js
    if command -v node &> /dev/null; then
        success "Node.js 已安装"
    else
        info "Node.js 未安装（仅 hiru-admin 需要）"
    fi
}

# ==================== 启动基础设施 ====================
start_infra() {
    header "启动基础设施 (LiveKit + Redis + coturn)"
    
    cd "$INFRA_DIR"
    
    # 创建网络
    if docker network inspect hiru-net &> /dev/null; then
        info "网络 hiru-net 已存在"
    else
        docker network create hiru-net
        success "创建网络 hiru-net"
    fi
    
    # 启动服务
    docker compose up -d
    
    success "基础设施启动成功"
    info "LiveKit: ws://localhost:7880"
    info "Redis:   localhost:6379"
    info "coturn:  localhost:3478"
    
    # 等待 LiveKit 就绪
    info "等待 LiveKit 就绪..."
    retries=0
    while [ $retries -lt 30 ]; do
        if curl -s -o /dev/null -w "%{http_code}" http://localhost:7880 | grep -q "200\|404"; then
            success "LiveKit 已就绪"
            break
        fi
        sleep 1
        retries=$((retries + 1))
    done
    
    if [ $retries -ge 30 ]; then
        error "LiveKit 启动超时，请检查日志: docker logs hiru-livekit"
    fi
}

# ==================== 编译并启动后端 ====================
start_backend() {
    header "编译并启动后端服务"
    
    cd "$PROJECT_ROOT"
    
    # 下载依赖
    info "下载 Go 依赖..."
    go mod download || error "依赖下载失败"
    
    # 编译
    info "编译后端..."
    mkdir -p bin
    go build -o bin/hiru-backend . || error "后端编译失败"
    
    success "后端编译成功: bin/hiru-backend"
    
    # 启动后端
    info "启动后端服务..."
    export LIVEKIT_URL="ws://localhost:7880"
    export LIVEKIT_API_KEY="devkey"
    export LIVEKIT_API_SECRET="secret"
    
    nohup ./bin/hiru-backend > logs/hiru-backend.log 2>&1 &
    echo $! > /tmp/hiru-backend.pid
    
    success "后端服务已启动 (PID: $(cat /tmp/hiru-backend.pid))"
    info "API 地址: http://localhost:8222"
    info "Swagger:  http://localhost:8222/swagger"
    
    sleep 2
}

# ==================== 构建客户端 ====================
build_client() {
    header "构建 Android 客户端"
    
    local CLIENT_DIR="$PROJECT_ROOT/../app"
    
    if [ ! -d "$CLIENT_DIR" ]; then
        error "客户端目录未找到: $CLIENT_DIR"
    fi
    
    cd "$CLIENT_DIR"
    
    # 检查 Android SDK
    if [ -z "$ANDROID_SDK_ROOT" ] && [ -z "$ANDROID_HOME" ]; then
        error "ANDROID_SDK_ROOT 或 ANDROID_HOME 未设置"
    fi
    
    info "构建 Release APK..."
    ./gradlew assembleRelease || error "客户端构建失败"
    
    success "客户端构建成功"
    info "APK 路径: app/build/outputs/apk/release/app-release.apk"
}

# ==================== 停止服务 ====================
stop_all() {
    header "停止所有服务"
    
    # 停止后端进程
    info "停止后端进程..."
    if [ -f /tmp/hiru-backend.pid ]; then
        kill $(cat /tmp/hiru-backend.pid) 2>/dev/null || true
        rm -f /tmp/hiru-backend.pid
    fi
    pkill -f "hiru-backend" 2>/dev/null || true
    
    # 停止 Docker 服务
    cd "$INFRA_DIR"
    docker compose down
    
    success "所有服务已停止"
}

# ==================== 查看日志 ====================
show_logs() {
    header "查看基础设施日志"
    
    cd "$INFRA_DIR"
    docker compose logs -f
}

# ==================== 清理 ====================
clean_all() {
    header "清理所有资源"
    
    # 停止服务
    stop_all
    
    # 清理 Docker 资源
    info "清理 Docker 资源..."
    docker system prune -f
    
    # 清理构建产物
    info "清理构建产物..."
    rm -rf "$PROJECT_ROOT/bin"
    rm -rf "$PROJECT_ROOT/../app/build"
    rm -rf "$PROJECT_ROOT/logs"
    
    success "清理完成"
}

# ==================== 主流程 ====================
show_banner() {
    echo -e "${MAGENTA}"
    cat << "EOF"
 _   _ _     _              _     _
| | | (_)   | |            | |   (_)
| |_| |_  __| |_   _ ______| |    _ _ __   ___
|  _  | |/ _  | | | |______| |   | | '_ \ / _ \
| | | | | (_| | |_| |      | |___| | | | |  __/
|_| |_|_|\__,_|\__,_|      |_____|_|_| |_|\___|

           RTC Architecture Deployment
EOF
    echo -e "${NC}"
}

# 命令解析
COMMAND=${1:-all}

case "$COMMAND" in
    all)
        show_banner
        check_deps
        start_infra
        start_backend
        header "部署完成"
        info "LiveKit:  ws://localhost:7880"
        info "Backend:  http://localhost:8222"
        info "Swagger:  http://localhost:8222/swagger"
        echo -e "\n${CYAN}按 Enter 查看 LiveKit 日志（Ctrl+C 退出）...${NC}"
        read
        show_logs
        ;;
    infra)
        check_deps
        start_infra
        ;;
    backend)
        start_backend
        ;;
    client)
        build_client
        ;;
    stop)
        stop_all
        ;;
    logs)
        show_logs
        ;;
    clean)
        clean_all
        ;;
    *)
        echo "用法: $0 [all|infra|backend|client|stop|logs|clean]"
        exit 1
        ;;
esac
