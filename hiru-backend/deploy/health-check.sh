#!/bin/bash
# Hiru RTC 健康检查脚本 (Linux/Mac)
# 用法: ./health-check.sh

set -e

BACKEND_URL="${BACKEND_URL:-http://localhost:8222}"
LIVEKIT_URL="${LIVEKIT_URL:-http://localhost:7880}"

RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
CYAN='\033[0;36m'
NC='\033[0m'

all_ok=true

test_port() {
    nc -z "$1" "$2" 2>/dev/null
}

test_http() {
    local url=$1
    local code
    code=$(curl -s -o /dev/null -w "%{http_code}" "$url" --connect-timeout 3 || echo "000")
    echo "$code"
}

echo -e "${CYAN}\n========================================"
echo -e "  Hiru RTC 健康检查"
echo -e "========================================${NC}"

# LiveKit
echo -e "\n${YELLOW}[LiveKit] $LIVEKIT_URL${NC}"
code=$(test_http "$LIVEKIT_URL")
if [ "$code" = "200" ] || [ "$code" = "404" ]; then
    echo -e "${GREEN}  状态: 运行中 (HTTP $code)${NC}"
    
    if test_port localhost 7880; then
        echo -e "${GREEN}  TCP 7880: 开放${NC}"
    else
        echo -e "${RED}  TCP 7880: 未开放${NC}"
        all_ok=false
    fi
    if test_port localhost 7881; then
        echo -e "${GREEN}  TCP 7881: 开放${NC}"
    else
        echo -e "${YELLOW}  TCP 7881: 未开放${NC}"
    fi
else
    echo -e "${RED}  状态: 不可用 (HTTP $code)${NC}"
    all_ok=false
fi

# Redis
echo -e "\n${YELLOW}[Redis] localhost:6379${NC}"
if test_port localhost 6379; then
    echo -e "${GREEN}  TCP 6379: 开放${NC}"
else
    echo -e "${RED}  TCP 6379: 未开放${NC}"
    all_ok=false
fi

# coturn
echo -e "\n${YELLOW}[coturn] localhost:3478${NC}"
if test_port localhost 3478; then
    echo -e "${GREEN}  TCP 3478: 开放${NC}"
else
    echo -e "${YELLOW}  TCP 3478: 未开放${NC}"
fi

# Backend
echo -e "\n${YELLOW}[Backend] $BACKEND_URL${NC}"
code=$(test_http "$BACKEND_URL/api/v1/hello")
if [ "$code" = "200" ]; then
    echo -e "${GREEN}  API: 运行中 (HTTP $code)${NC}"
else
    echo -e "${RED}  API: 不可用${NC}"
    all_ok=false
fi

code=$(test_http "$BACKEND_URL/rtc/token")
if [ "$code" != "000" ]; then
    echo -e "${GREEN}  RTC Token API: 运行中 (HTTP $code)${NC}"
else
    echo -e "${RED}  RTC Token API: 不可用${NC}"
    all_ok=false
fi

# Docker containers
echo -e "\n${YELLOW}[Docker 容器]${NC}"
if command -v docker &> /dev/null; then
    cd "$(dirname "$0")"
    docker compose ps --format table 2>/dev/null || echo -e "${YELLOW}  无运行中的容器${NC}"
else
    echo -e "${RED}  Docker 未运行${NC}"
    all_ok=false
fi

# Summary
echo -e "${CYAN}\n========================================"
if [ "$all_ok" = true ]; then
    echo -e "${GREEN}  所有服务正常运行${NC}"
    echo -e "${CYAN}========================================${NC}"
    exit 0
else
    echo -e "${RED}  部分服务异常，请检查日志${NC}"
    echo -e "${CYAN}========================================${NC}"
    echo -e "${YELLOW}查看日志: docker compose logs -f${NC}"
    exit 1
fi
