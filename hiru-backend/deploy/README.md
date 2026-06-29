# Hiru RTC 架构部署指南

## 快速开始

### 一键部署（推荐）

**Windows (PowerShell):**
```powershell
cd hiru-backend/deploy
.\deploy.ps1 all
```

**Linux/Mac:**
```bash
cd hiru-backend/deploy
chmod +x deploy.sh
./deploy.sh all
```

### 分步部署

#### 1. 启动基础设施（LiveKit + Redis + coturn）
```bash
# Windows
.\deploy.ps1 infra

# Linux/Mac
./deploy.sh infra
```

服务启动后：
- LiveKit: `ws://localhost:7880`
- Redis: `localhost:6379`
- coturn: `localhost:3478`

#### 2. 编译并启动后端
```bash
# Windows
.\deploy.ps1 backend

# Linux/Mac
./deploy.sh backend
```

后端启动后：
- API: `http://localhost:8222`
- Swagger: `http://localhost:8222/swagger`
- RTC Token API: `POST http://localhost:8222/rtc/token`

#### 3. 构建客户端（可选）
```bash
# Windows
.\deploy.ps1 client

# Linux/Mac
./deploy.sh client
```

## 配置说明

### 修改 LiveKit 密钥（生产环境必须）

编辑 `livekit.yaml`：
```yaml
keys:
  devkey: your-production-api-key    # <-- 修改
```

编辑 `config.yaml`：
```yaml
livekit:
  url: "ws://your-server-ip:7880"
  apiKey: "your-production-api-key"    # <-- 匹配 livekit.yaml
  apiSecret: "your-production-secret"  # <-- 修改
```

### 修改服务器地址（公网部署）

如果部署到公网服务器：
1. `livekit.yaml`: `bind_addresses` 改为 `"0.0.0.0"`
2. `config.yaml`: `livekit.url` 改为 `"ws://公网IP:7880"`
3. 客户端: `LIVEKIT_URL` 改为 `"ws://公网IP:7880"`

## 常用命令

| 命令 | 说明 |
|------|------|
| `deploy.ps1 all` / `deploy.sh all` | 一键部署全部 |
| `deploy.ps1 infra` | 只启动基础设施 |
| `deploy.ps1 backend` | 只编译启动后端 |
| `deploy.ps1 client` | 只构建客户端 |
| `deploy.ps1 stop` | 停止所有服务 |
| `deploy.ps1 logs` | 查看基础设施日志 |
| `deploy.ps1 clean` | 清理所有资源 |

## Docker 手动操作

```bash
# 启动
docker compose up -d

# 查看状态
docker compose ps

# 查看日志
docker compose logs -f livekit
docker compose logs -f coturn

# 停止
docker compose down

# 完全清理
docker compose down -v
docker system prune -f
```

## 验证部署

### 1. 验证 LiveKit
```bash
curl http://localhost:7880
# 应返回 404（表示服务在运行）
```

### 2. 获取 RTC Token
```bash
curl -X POST http://localhost:8222/rtc/token \
  -H "Content-Type: application/json" \
  -d '{"room_name": "test-room"}'
```

### 3. 验证后端运行
```bash
curl http://localhost:8222/api/v1/hello
# 应返回 hello 响应
```

## 故障排查

### LiveKit 启动失败
```bash
# 检查端口占用
netstat -ano | findstr 7880    # Windows
lsof -i :7880                  # Linux/Mac

# 查看日志
docker logs hiru-livekit
```

### 后端编译失败
```bash
# 清理缓存
go clean -cache
go mod tidy

# 重新编译
go build -o bin/hiru-backend .
```

### 客户端连接失败
1. 检查防火墙：确保 7880, 7881, 7882/udp 端口开放
2. 检查 TURN：确保 coturn 正常运行（用于 NAT 穿透）
3. 查看客户端日志：Android Studio logcat

## 生产环境部署

### 1. 使用 HTTPS/WSS
```yaml
# livekit.yaml
port: 7880
bind_addresses:
  - "0.0.0.0"
# 前置 Nginx 做 TLS 终止
```

### 2. 配置域名证书
```nginx
# Nginx 配置示例
server {
    listen 443 ssl;
    server_name rtc.yourdomain.com;
    
    ssl_certificate /path/to/cert.pem;
    ssl_certificate_key /path/to/key.pem;
    
    location / {
        proxy_pass http://localhost:7880;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
    }
}
```

### 3. 数据库持久化
```yaml
# docker-compose.yml
services:
  redis:
    volumes:
      - redis-data:/data

volumes:
  redis-data:
```

## 架构图

```
┌─────────────┐      WebRTC/UDP      ┌─────────────────┐
│   手表 App   │ ◄──────────────────► │   LiveKit SFU   │
│  (Android9)  │   DataChannel        │   (Port 7880)   │
└─────────────┘                      └────────┬────────┘
       ▲                                      │
       │ PCM音频                               │ 转发
       │ 表情标签                              │
       │ 打断信令                              ▼
       │                            ┌─────────────────┐
       └────────────────────────────│   Go 后端服务    │
                                    │   (Port 8222)   │
                                    └────────┬────────┘
                                             │
                                    ┌────────┴────────┐
                                    ▼                 ▼
                              ┌─────────┐      ┌─────────┐
                              │ 流式 ASR │      │ 流式 TTS │
                              └────┬────┘      └────┬────┘
                                   │                │
                                   ▼                ▼
                              ┌─────────────────────────┐
                              │         LLM 推理         │
                              │    (emotion#content)    │
                              └─────────────────────────┘
```

## 技术支持

- LiveKit 文档: https://docs.livekit.io
- WebRTC 文档: https://webrtc.org/getting-started/overview
- 项目文档: `../../docs/rtc-architecture-design.md`
