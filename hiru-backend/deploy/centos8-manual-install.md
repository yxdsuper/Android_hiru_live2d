# CentOS 8 手动部署指南（无 Docker）

在 VMware CentOS 8 虚拟机上手动安装 LiveKit + Redis + coturn + Go 后端。

## 环境要求

- CentOS 8 Stream / Rocky Linux 8
- 2核 CPU / 4GB 内存 / 20GB 磁盘
- 公网 IP 或内网 IP（App 可访问）
- 开放端口：7880(TCP), 7881(TCP), 7882(UDP), 3478(TCP/UDP), 10000-20000(UDP)

## 快速安装

```bash
# 1. 下载安装脚本
curl -fsSL https://your-domain/install.sh | bash

# 或手动执行下面步骤
```

## 手动步骤

### 1. 系统准备

```bash
# 关闭防火墙（或开放指定端口）
systemctl stop firewalld
systemctl disable firewalld

# 或开放端口
firewall-cmd --permanent --add-port=7880/tcp
firewall-cmd --permanent --add-port=7881/tcp
firewall-cmd --permanent --add-port=7882/udp
firewall-cmd --permanent --add-port=3478/tcp
firewall-cmd --permanent --add-port=3478/udp
firewall-cmd --permanent --add-port=5349/tcp
firewall-cmd --permanent --add-port=10000-20000/udp
firewall-cmd --reload

# 关闭 SELinux
setenforce 0
sed -i 's/SELINUX=enforcing/SELINUX=disabled/g' /etc/selinux/config

# 安装基础工具
yum install -y wget curl vim net-tools
```

### 2. 确认 Redis（已安装，密码 123456）

```bash
# 本机已有 Redis，确认运行正常
redis-cli -a 123456 ping
# 应返回 PONG

# 如未启动
systemctl start redis
```

> 注意：LiveKit 配置中的 redis password 必须与你的 Redis 密码一致（123456）。

### 3. 安装 LiveKit

```bash
# 创建目录
mkdir -p /opt/livekit
mkdir -p /etc/livekit
mkdir -p /var/log/livekit

# 下载 LiveKit 二进制（以 v1.8 为例，查看最新版本）
cd /opt/livekit
wget https://github.com/livekit/livekit/releases/download/v1.8.0/livekit_1.8.0_linux_amd64.tar.gz
tar -xzf livekit_1.8.0_linux_amd64.tar.gz
chmod +x livekit-server

# 创建配置文件 /etc/livekit/livekit.yaml
cat > /etc/livekit/livekit.yaml << 'EOF'
port: 7880

bind_addresses:
  - "0.0.0.0"

# API 密钥（secret 至少 32 字符）
keys:
  devkey: hiru-livekit-secret-key-2026-32chars-min

# Redis（本机，带密码）
redis:
  address: 127.0.0.1:6379
  password: "123456"

# RTC 配置
rtc:
  udp_port: 7882
  # 关闭自动探测公网IP（虚拟机会探测错），手动指定 CentOS 的 IP
  use_external_ip: false
  node_ip: "192.168.56.100"
  # TURN 服务器（coturn 装在本机 CentOS 上，host 必须是客户端可达的 IP）
  turn_servers:
    - host: 192.168.56.100
      port: 3478
      protocol: udp
      username: hiru
      credential: turn-secret-key-2026

# 房间配置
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

# 验证
systemctl status livekit
curl http://localhost:7880
```

### 4. 安装 coturn

```bash
# 安装依赖
yum install -y gcc make openssl-devel libevent-devel

# 下载编译 coturn
cd /usr/local/src
wget https://github.com/coturn/coturn/archive/refs/tags/4.6.2.tar.gz
tar -xzf 4.6.2.tar.gz
cd coturn-4.6.2
./configure
make
make install

# 创建配置文件 /etc/turnserver.conf
cat > /etc/turnserver.conf << 'EOF'
# 监听端口
listening-port=3478
tls-listening-port=5349

# 监听地址
listening-ip=0.0.0.0
relay-ip=0.0.0.0
external-ip=192.168.56.100

# 用户认证
user=hiru:turn-secret-key-2026

#  realm
realm=hiru.local

# 日志
log-file=/var/log/turnserver.log
verbose

# relay 端口范围
min-port=10000
max-port=20000

# 其他
fingerprint
lt-cred-mech
no-cli
EOF

# external-ip 已固定为 CentOS 的 IP 192.168.56.100（虚拟机不要用 curl ifconfig.me）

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

# 验证
systemctl status coturn
netstat -tunlp | grep turnserver
```

### 5. 部署 Go 后端

```bash
# 安装 Go 1.23+
cd /usr/local/src
wget https://go.dev/dl/go1.23.4.linux-amd64.tar.gz
tar -C /usr/local -xzf go1.23.4.linux-amd64.tar.gz

# 配置环境变量
echo 'export PATH=$PATH:/usr/local/go/bin' >> /etc/profile
echo 'export GOPATH=/root/go' >> /etc/profile
source /etc/profile

go version

# 创建应用目录
mkdir -p /opt/hiru-backend
mkdir -p /var/log/hiru-backend

# 复制项目代码（从开发机 scp 或 git clone）
# scp -r hiru-backend/ root@your-server:/opt/
# 或
cd /opt/hiru-backend
git clone https://your-git-repo/hiru.git .

# 编译
cd /opt/hiru-backend
/usr/local/go/bin/go build -o bin/hiru-backend .

# 配置文件确保 livekit 地址正确
# 修改 manifest/config/config.yaml:
# livekit:
#   url: "ws://192.168.56.100:7880"
#   apiKey: "devkey"
#   apiSecret: "hiru-livekit-secret-key-2026-32chars-min"   # 与 livekit.yaml 一致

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

# 验证
systemctl status hiru-backend
curl http://localhost:8222/api/v1/hello
```

### 6. 验证部署

```bash
# 检查所有服务
systemctl status redis
systemctl status livekit
systemctl status coturn
systemctl status hiru-backend

# 检查端口
netstat -tunlp | grep -E '7880|7882|3478|8222|6379'

# 获取 RTC Token 测试
curl -X POST http://localhost:8222/rtc/token \
  -H "Content-Type: application/json" \
  -d '{"room_name": "test-room"}'
```

## 常用命令

```bash
# 启动/停止/重启
systemctl start livekit
systemctl stop livekit
systemctl restart livekit

# 查看日志
journalctl -u livekit -f
journalctl -u coturn -f
journalctl -u hiru-backend -f

# 日志文件
tail -f /var/log/livekit/livekit.log
tail -f /var/log/turnserver.log
tail -f /var/log/hiru-backend/app.log
```

## 生产环境建议

1. **使用非 root 用户运行服务**
2. **配置 Nginx 反向代理 + HTTPS**
3. **修改默认 API 密钥**
4. **配置日志轮转（logrotate）**
5. **配置监控（Prometheus + Grafana）**
