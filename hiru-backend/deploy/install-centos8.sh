#!/bin/bash
# Hiru RTC 架构 - CentOS 8 一键安装脚本（无 Docker）
# 用法: chmod +x install-centos8.sh && ./install-centos8.sh

set -e

RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
CYAN='\033[0;36m'
NC='\033[0m'

SERVER_IP=""
LIVEKIT_VERSION="1.8.0"
COTURN_VERSION="4.6.2"
GO_VERSION="1.23.4"
REDIS_PASSWORD="123456"

# ==================== 工具函数 ====================
header() {
    echo -e "${CYAN}\n========================================"
    echo -e "  $1"
    echo -e "========================================${NC}"
}

success() { echo -e "${GREEN}[OK] $1${NC}"; }
error() { echo -e "${RED}[ERR] $1${NC}"; exit 1; }
info() { echo -e "${YELLOW}[INFO] $1${NC}"; }

# ==================== 获取服务器 IP ====================
detect_ip() {
    SERVER_IP=$(curl -s ifconfig.me 2>/dev/null || hostname -I | awk '{print $1}')
    if [ -z "$SERVER_IP" ]; then
        error "无法获取服务器 IP，请手动设置"
    fi
    info "检测到服务器 IP: $SERVER_IP"
}

# ==================== 1. 系统准备 ====================
setup_system() {
    header "1. 系统准备"

    # 关闭防火墙（或开放端口）
    info "配置防火墙..."
    if command -v firewall-cmd &> /dev/null; then
        firewall-cmd --permanent --add-port=7880/tcp
        firewall-cmd --permanent --add-port=7881/tcp
        firewall-cmd --permanent --add-port=7882/udp
        firewall-cmd --permanent --add-port=3478/tcp
        firewall-cmd --permanent --add-port=3478/udp
        firewall-cmd --permanent --add-port=5349/tcp
        firewall-cmd --permanent --add-port=8222/tcp
        firewall-cmd --permanent --add-port=10000-20000/udp
        firewall-cmd --reload
        success "防火墙端口已开放"
    else
        info "firewalld 未安装，跳过防火墙配置"
    fi

    # 关闭 SELinux
    setenforce 0 2>/dev/null || true
    sed -i 's/SELINUX=enforcing/SELINUX=disabled/g' /etc/selinux/config 2>/dev/null || true

    # 安装基础工具（Redis 已存在，不安装）
    info "安装基础工具..."
    yum install -y wget curl vim net-tools gcc make openssl-devel libevent-devel opus-devel opusfile-devel soxr-devel pkgconfig

    success "系统准备完成"
}

# ==================== 2. 检查 Redis ====================
install_redis() {
    header "2. 检查 Redis"

    if redis-cli -a "${REDIS_PASSWORD}" ping 2>/dev/null | grep -q "PONG"; then
        success "Redis 已运行（带密码认证）"
    elif redis-cli ping 2>/dev/null | grep -q "PONG"; then
        info "Redis 已运行（无密码），将使用配置的密码连接"
    else
        error "Redis 未运行，请先启动 Redis"
    fi
}

# ==================== 3. 安装 LiveKit ====================
install_livekit() {
    header "3. 安装 LiveKit"

    mkdir -p /opt/livekit /etc/livekit /var/log/livekit

    cd /opt/livekit

    if [ ! -f "livekit-server" ]; then
        info "下载 LiveKit v${LIVEKIT_VERSION}..."
        wget -q --show-progress "https://github.com/livekit/livekit/releases/download/v${LIVEKIT_VERSION}/livekit_${LIVEKIT_VERSION}_linux_amd64.tar.gz"
        tar -xzf "livekit_${LIVEKIT_VERSION}_linux_amd64.tar.gz"
        chmod +x livekit-server
        rm -f "livekit_${LIVEKIT_VERSION}_linux_amd64.tar.gz"
    fi

    # 创建配置文件
    cat > /etc/livekit/livekit.yaml << EOF
port: 7880

bind_addresses:
  - "0.0.0.0"

keys:
  devkey: hiru-livekit-secret-key-2026-32chars-min

redis:
  address: 127.0.0.1:6379
  password: ${REDIS_PASSWORD}

rtc:
  udp_port: 7882
  # 对外公布的 IP（客户端据此连接媒体流）
  use_external_ip: false
  node_ip: "${SERVER_IP}"
  stun_servers:
    - "stun.l.google.com:19302"
  turn_servers:
    - host: ${SERVER_IP}
      port: 3478
      protocol: udp
      username: hiru
      credential: turn-secret-key-2026

room:
  auto_create: true
  empty_timeout: 300

logging:
  level: info
  json: false
EOF

    # 创建 systemd 服务
    cat > /etc/systemd/system/livekit.service << 'EOF'
[Unit]
Description=LiveKit Server
After=network.target redis.service

[Service]
Type=simple
User=root
WorkingDirectory=/opt/livekit
ExecStart=/opt/livekit/livekit-server --config /etc/livekit/livekit.yaml
Restart=on-failure
RestartSec=5
StandardOutput=append:/var/log/livekit/livekit.log
StandardError=append:/var/log/livekit/livekit.log

[Install]
WantedBy=multi-user.target
EOF

    systemctl daemon-reload
    systemctl enable livekit
    systemctl start livekit

    sleep 3

    if curl -s http://localhost:7880 > /dev/null; then
        success "LiveKit 启动成功"
    else
        error "LiveKit 启动失败，检查日志: journalctl -u livekit -n 20"
    fi
}

# ==================== 4. 安装 coturn ====================
install_coturn() {
    header "4. 安装 coturn"

    if command -v turnserver &> /dev/null; then
        info "coturn 已安装，跳过"
        return
    fi

    cd /usr/local/src

    if [ ! -d "coturn-${COTURN_VERSION}" ]; then
        info "下载 coturn v${COTURN_VERSION}..."
        wget -q --show-progress "https://github.com/coturn/coturn/archive/refs/tags/${COTURN_VERSION}.tar.gz"
        tar -xzf "${COTURN_VERSION}.tar.gz"
    fi

    cd "coturn-${COTURN_VERSION}"
    info "编译 coturn..."
    ./configure --prefix=/usr/local > /dev/null
    make -j$(nproc) > /dev/null
    make install > /dev/null

    # 创建配置文件
    cat > /etc/turnserver.conf << EOF
listening-port=3478
tls-listening-port=5349
listening-ip=0.0.0.0
relay-ip=0.0.0.0
external-ip=${SERVER_IP}
user=hiru:turn-secret-key-2026
realm=hiru.local
log-file=/var/log/turnserver.log
verbose
min-port=10000
max-port=20000
fingerprint
lt-cred-mech
no-cli
EOF

    # 创建 systemd 服务
    cat > /etc/systemd/system/coturn.service << 'EOF'
[Unit]
Description=Coturn TURN Server
After=network.target

[Service]
Type=simple
User=root
ExecStart=/usr/local/bin/turnserver -c /etc/turnserver.conf
Restart=on-failure
RestartSec=5

[Install]
WantedBy=multi-user.target
EOF

    systemctl daemon-reload
    systemctl enable coturn
    systemctl start coturn

    sleep 2

    if netstat -tunlp 2>/dev/null | grep -q ":3478"; then
        success "coturn 启动成功"
    else
        error "coturn 启动失败，检查日志: /var/log/turnserver.log"
    fi
}

# ==================== 5. 安装 Go ====================
install_go() {
    header "5. 安装 Go"

    if command -v go &> /dev/null && go version | grep -q "go1.23"; then
        info "Go 已安装，跳过"
        return
    fi

    cd /usr/local/src
    wget -q --show-progress "https://go.dev/dl/go${GO_VERSION}.linux-amd64.tar.gz"
    rm -rf /usr/local/go
    tar -C /usr/local -xzf "go${GO_VERSION}.linux-amd64.tar.gz"

    # 配置环境变量
    if ! grep -q "/usr/local/go/bin" /etc/profile; then
        echo 'export PATH=$PATH:/usr/local/go/bin' >> /etc/profile
        echo 'export GOPATH=/root/go' >> /etc/profile
    fi
    export PATH=$PATH:/usr/local/go/bin

    go version || error "Go 安装失败"
    success "Go ${GO_VERSION} 安装成功"
}

# ==================== 6. 部署后端 ====================
deploy_backend() {
    header "6. 部署 Go 后端"

    mkdir -p /opt/hiru-backend /var/log/hiru-backend

    # 检查是否有本地代码
    if [ -f "/opt/hiru-backend/main.go" ] || [ -f "/opt/hiru-backend/go.mod" ]; then
        info "检测到已有代码，更新编译..."
        cd /opt/hiru-backend
    else
        info "请将项目代码复制到 /opt/hiru-backend/"
        info "例如: scp -r hiru-backend/ root@${SERVER_IP}:/opt/"
        info "然后重新运行此脚本"
        error "后端代码未找到"
    fi

    # 编译（需要 CGO + libopus 用于 RTC 音频 Opus 编解码）
    info "编译后端（CGO 启用，依赖 opus-devel）..."
    /usr/local/go/bin/go mod download || true
    CGO_ENABLED=1 /usr/local/go/bin/go build -o bin/hiru-backend .

    # 修改配置文件
    sed -i "s|url: \"ws://localhost:7880\"|url: \"ws://${SERVER_IP}:7880\"|g" manifest/config/config.yaml

    # 创建 systemd 服务
    cat > /etc/systemd/system/hiru-backend.service << 'EOF'
[Unit]
Description=Hiru Backend Service
After=network.target livekit.service redis.service

[Service]
Type=simple
User=root
WorkingDirectory=/opt/hiru-backend
Environment="PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/usr/local/go/bin"
ExecStart=/opt/hiru-backend/bin/hiru-backend
Restart=on-failure
RestartSec=5
StandardOutput=append:/var/log/hiru-backend/app.log
StandardError=append:/var/log/hiru-backend/app.log

[Install]
WantedBy=multi-user.target
EOF

    systemctl daemon-reload
    systemctl enable hiru-backend
    systemctl start hiru-backend

    sleep 3

    if curl -s http://localhost:8222/api/v1/hello > /dev/null; then
        success "后端启动成功"
    else
        error "后端启动失败，检查日志: journalctl -u hiru-backend -n 20"
    fi
}

# ==================== 7. 验证 ====================
verify() {
    header "7. 部署验证"

    echo -e "${CYAN}服务状态:${NC}"
    systemctl status redis --no-pager | grep "Active:" || true
    systemctl status livekit --no-pager | grep "Active:" || true
    systemctl status coturn --no-pager | grep "Active:" || true
    systemctl status hiru-backend --no-pager | grep "Active:" || true

    echo -e "\n${CYAN}监听端口:${NC}"
    netstat -tunlp 2>/dev/null | grep -E "7880|7882|3478|8222|6379" || \
    ss -tunlp 2>/dev/null | grep -E "7880|7882|3478|8222|6379" || true

    echo -e "\n${CYAN}API 测试:${NC}"
    curl -s http://localhost:8222/api/v1/hello || echo "后端 API 未响应"

    header "部署完成"
    echo -e "${GREEN}LiveKit:  ws://${SERVER_IP}:7880${NC}"
    echo -e "${GREEN}Backend:  http://${SERVER_IP}:8222${NC}"
    echo -e "${GREEN}coturn:   ${SERVER_IP}:3478${NC}"
    echo -e "\n${YELLOW}请确保以下端口已开放:${NC}"
    echo "  TCP: 7880, 7881, 3478, 5349, 8222"
    echo "  UDP: 7882, 3478, 10000-20000"
}

# ==================== 主流程 ====================
main() {
    if [ "$EUID" -ne 0 ]; then
        error "请使用 root 用户运行此脚本"
    fi

    echo -e "${MAGENTA}"
    cat << "EOF"
 _   _ _     _              _     _
| | | (_)   | |            | |   (_)
| |_| |_  __| |_   _ ______| |    _ _ __   ___
|  _  | |/ _  | | | |______| |   | | '_ \ / _ \
| | | | | (_| | |_| |      | |___| | | | |  __/
|_| |_|_|\__,_|\__,_|      |_____|_|_| |_|\___|

     CentOS 8 Manual Install
EOF
    echo -e "${NC}"

    detect_ip
    setup_system
    install_redis
    install_livekit
    install_coturn
    install_go
    deploy_backend
    verify

    info "安装完成！请将后端代码复制到 /opt/hiru-backend/ 后重新运行脚本"
}

main "$@"
