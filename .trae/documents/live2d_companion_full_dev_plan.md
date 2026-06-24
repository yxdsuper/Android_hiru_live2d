# Live2D智能陪伴数字人 完整开发计划 V1.0

> 基于《Live2D智能陪伴数字人Android开发者落地文档V1.0.md》
> 架构方向：完全按文档重写为 WebSocket 流式分离架构
> 覆盖范围：移动端 + 后端 + 管理后台 三端并行
> 代码策略：最大化保留 Live2D 渲染、BLE 协议、Koin DI、GoFrame 分层骨架、Vue3 后台骨架

## Summary

将当前项目从"端侧直连第三方 ASR/TTS/LLM + 后端仅管理"的客户端单体架构，改造为文档要求的"端侧 3A 音频 + 独立 WebSocket 流式分离架构"。后端统一承载移动端 HTTP/WS 接口和管理后台 REST 接口，代理 ASR/TTS/LLM 调用。移动端引入 Porcupine KWS 唤醒、WebRTC 3A 音频处理、前台保活服务、邮箱验证码登录、双 JWT 会话体系。管理后台补齐 WS 监控、设备黑名单、LLM 配置、异常日志、话术配置等页面。

## Current State Analysis

### 当前架构（需改造）
- 移动端：Vosk 本地 ASR + 火山 TTS + App 直连 LLM API，无 WebSocket，无登录，无前台保活
- 后端：GoFrame v2 + SQLite，仅管理端 CRUD，base64 伪 token 认证，无 WS 端点，无 LLM/ASR/TTS 代理
- 管理后台：Vue3 + Element Plus，仅 Login/Home/UserList/ChatList/CharacterList 五个页面

### 可保留的基础设施
| 模块 | 文件路径 | 保留原因 |
|------|----------|----------|
| Live2D 渲染 | `live2d/` 模块全部 | 符合文档 Cubism5 要求 |
| BLE 协议 | `app/ble/` + `toy-app/ble/` | 符合文档 GATT 定义 |
| Koin DI | `app/di/AppModule.kt` | 依赖注入框架保留 |
| GoFrame 分层 | `hiru-backend/internal/` 分层骨架 | 分层规范符合文档 |
| Vue3 骨架 | `hiru-admin/src/` | 技术栈符合文档 |
| 数据库 schema | `hiru-backend/resource/schema.sql` | 部分表可复用扩展 |

### 需要移除/替换的模块
| 模块 | 原因 |
|------|------|
| `app/tts/LocalAsrManager.kt` (Vosk) | 文档禁止端侧离线 ASR |
| `app/assets/vosk-model-small-cn-0.22/` | 同上 |
| `app/tts/HybridAsrManager.kt` | 改为 WebSocket 流式，不再本地管理 ASR |
| `app/tts/AsrManager.kt` (火山直连) | ASR 移至后端代理 |
| `app/tts/TtsManager.kt` (火山直连) | TTS 移至后端代理 |
| `app/ai/AiClient.kt` (直连 LLM) | LLM 移至后端代理 |
| `app/tts/VoiceChatManager.kt` | 旧封装，被新 WS 链路替代 |
| `app/ai/DialogValidator.kt` | 未使用死代码 |
| 后端 `logic/auth` base64 token | 改为双 JWT |
| 后端 `logic/system` Claims | 改为 JWT 中间件 |

---

## Proposed Changes

### 阶段划分

| 阶段 | 目标 | 三端并行任务 |
|------|------|-------------|
| P0 | 认证体系 + WS 骨架 | 移动端登录页+JWT / 后端双JWT+WS端点 / 管理后台JWT适配 |
| P1 | 核心流式对话链路 | 移动端WS客户端+3A音频 / 后端ASR/TTS/LLM代理 / 管理后台LLM配置 |
| P2 | 唤醒+保活+打断+计时器 | 移动端Porcupine+前台服务+EventBus / 后端会话管理 / 管理后台WS监控 |
| P3 | 管理后台完整能力 | 设备黑名单 / 异常日志 / 话术配置 / 模型管理增强 |

---

## P0：认证体系 + WebSocket 骨架

### P0-A 后端：双 JWT 认证 + WebSocket 端点

#### P0-A-1 新增双 JWT 服务

**文件**：`hiru-backend/internal/logic/auth/auth.go`（重写）

**What**：
- 移除 base64 token 逻辑
- 新增移动端 JWT 签发/验证（密钥 A，受众 `mobile`，有效期 2h）
- 新增管理端 JWT 签发/验证（密钥 B，受众 `admin`，有效期 4h）
- 使用 `github.com/golang-jwt/jwt/v5`
- `Logout` 实现：将 JWT jti 写入 `token_blacklist` 表

**文件**：`hiru-backend/manifest/config/config.yaml`

**What**：新增双 JWT 配置段
```yaml
jwt:
  mobile:
    secret: "hiru-mobile-jwt-secret-key-2026"
    expireHours: 2
  admin:
    secret: "hiru-admin-jwt-secret-key-2026"
    expireHours: 4
```

#### P0-A-2 新增邮箱验证码登录接口

**文件**：`hiru-backend/api/auth/v1/auth.go`（重写）

**What**：
- `SendCodeReq`：`{ email: string }` → `SendCodeRes`：`{ ok: bool }`
- `LoginReq`：`{ email: string, code: string }` → `LoginRes`：`{ token: string, expireAt: int64 }`
- 移除旧的 `RegisterReq`/`LoginReq`(username+password)

**文件**：`hiru-backend/internal/controller/auth/auth.go`（重写）

**What**：转调 `service.Auth().SendCode()` / `service.Auth().LoginByEmail()`

**文件**：`hiru-backend/internal/service/auth.go`（重写接口）

**What**：
```go
type IAuth interface {
    SendCode(ctx context.Context, email string) error
    LoginByEmail(ctx context.Context, email, code string) (*entity.Users, string, error)
    ParseMobileToken(ctx context.Context, token string) (*UserClaims, error)
    ParseAdminToken(ctx context.Context, token string) (*UserClaims, error)
    Logout(ctx context.Context, token string) error
}
```

**文件**：`hiru-backend/internal/logic/auth/auth.go`（重写实现）

**What**：
- `SendCode`：生成 6 位验证码，存入内存缓存（5 分钟过期），单邮箱 1 分钟限流，使用 GF `gmail` 发送
- `LoginByEmail`：校验验证码，查/建用户（email 唯一），签发移动端 JWT
- `ParseMobileToken` / `ParseAdminToken`：分别用不同密钥验证
- `Logout`：将 token jti 写入 `token_blacklist`

#### P0-A-3 新增 JWT 认证中间件

**文件**：`hiru-backend/internal/middleware/auth.go`（新建）

**What**：
- `MobileAuth` 中间件：解析 `Authorization: Bearer {mobileJWT}`，验证受众为 `mobile`，失败返回 401
- `AdminAuth` 中间件：验证受众为 `admin`，失败返回 401
- 将 `UserClaims` 注入 `context`

**文件**：`hiru-backend/internal/cmd/cmd.go`（重写路由）

**What**：
```go
// 移动端 HTTP 接口
group := s.Group("/api/mobile")
group.Middleware(middleware.MobileAuth)  // 除 login/send-code 外
group.Bind(auth)

// 移动端 WebSocket 接口
wsGroup := s.Group("/api/mobile/ws")
wsGroup.Middleware(middleware.MobileAuth)
wsGroup.ALL("/chat", controller.Ws().Chat)

// 管理后台接口
adminGroup := s.Group("/admin/api")
adminGroup.Middleware(middleware.AdminAuth)  // 除 login 外
adminGroup.Bind(admin, character)
```

#### P0-A-4 新增 WebSocket 端点骨架

**文件**：`hiru-backend/internal/controller/ws/ws.go`（新建）

**What**：
- `Chat` 方法：调用 `ghttp.Request.WebSocket()` 升级为 WS 连接
- 读取循环：解析 JSON 控制码 + 二进制音频分片
- 写入循环：下发 JSON 回复 + 二进制 TTS 分片
- 前置 JWT 校验已在中间件完成

**文件**：`hiru-backend/internal/service/ws.go`（新建接口）

**What**：
```go
type IWs struct {
    Chat(ctx context.Context, conn *ghttp.WebSocket) error
}
```

**文件**：`hiru-backend/internal/logic/ws/ws.go`（新建实现）

**What**：
- 维护连接池（最大 500 并发，闲置超时 45s）
- 心跳管理（前台 30s，后台 25s）
- 消息分发：控制码 JSON → 业务处理，二进制 → 音频缓冲

#### P0-A-5 数据库 schema 扩展

**文件**：`hiru-backend/resource/schema.sql`（扩展）

**What**：
- `users` 表：增加 `email` 唯一索引，移除 `username` 必填
- 新增 `device_blacklist` 表：`device_id, reason, blocked_at`
- 新增 `ws_connections` 表：`user_id, device_id, model, android_version, connected_at, disconnected_at`
- 新增 `error_logs` 表：`user_id, type(ws/llm/asr/tts), message, created_at`
- 保留 `token_blacklist` 表（已有）

---

### P0-B 移动端：登录页 + 本地 JWT + 页面路由

#### P0-B-1 新增 JWT 工具类

**文件**：`app/src/main/java/com/zx/hiru/data/local/JwtManager.kt`（新建）

**What**：
- `saveToken(token)` / `getToken()` / `clearToken()`：SharedPreferences 存储
- `isTokenValid()`：本地检查过期时间（解析 JWT payload 的 `exp`）
- `getClaims()`：解析 JWT payload 获取 userId/email

#### P0-B-2 新增登录页

**文件**：`app/src/main/res/layout/activity_login.xml`（新建）

**What**：
- 邮箱输入框
- 验证码输入框
- "发送验证码"按钮（60s 倒计时）
- "登录"按钮

**文件**：`app/src/main/java/com/zx/hiru/ui/login/LoginActivity.kt`（新建）

**What**：
- 调用 `POST /api/mobile/auth/send-code`
- 调用 `POST /api/mobile/auth/login`
- 登录成功：`JwtManager.saveToken(token)` → 跳转 `MainActivity`
- 60s 倒计时防止重复发送

**文件**：`app/src/main/java/com/zx/hiru/ui/login/LoginViewModel.kt`（新建）

**What**：管理发送验证码和登录状态

#### P0-B-3 新增 HTTP API 客户端

**文件**：`app/src/main/java/com/zx/hiru/data/api/BackendApi.kt`（新建）

**What**：
- OkHttp 封装，baseURL 从 `AppConfig` 读取
- `sendCode(email)` / `login(email, code)`
- 统一拦截器：自动附加 `Authorization: Bearer {jwt}`
- 401 拦截：清空 token，跳转登录页

#### P0-B-4 修改页面路由

**文件**：`app/src/main/java/com/zx/hiru/MainActivity.kt`（修改）

**What**：
- `onCreate()` 开头检查 `JwtManager.isTokenValid()`
- 无效 token → `startActivity(LoginActivity)` → `finish()`
- 有效 token → 正常初始化 Live2D

**文件**：`app/src/main/AndroidManifest.xml`（修改）

**What**：
- 将 `LoginActivity` 设为 LAUNCHER 入口
- `MainActivity` 不再是入口

---

### P0-C 管理后台：JWT 适配

#### P0-C-1 适配新认证接口

**文件**：`hiru-admin/src/api/auth.js`（修改）

**What**：
- 登录接口改为 `/admin/api/auth/login`（邮箱+验证码 或 用户名+密码，取决于后端实现）
- 响应中 token 字段适配新 JWT

**文件**：`hiru-admin/src/api/request.js`（修改）

**What**：
- 401 拦截：清空 token，`router.push('/login')`
- Authorization 头格式不变

---

## P1：核心流式对话链路

### P1-A 后端：ASR/TTS/LLM 代理服务

#### P1-A-1 新增 LLM 服务

**文件**：`hiru-backend/internal/service/llm.go`（新建）

**What**：
```go
type ILlm interface {
    Chat(ctx context.Context, messages []Message, memory string) (*LlmResponse, error)
}
```

**文件**：`hiru-backend/internal/logic/llm/llm.go`（新建）

**What**：
- 调用 OpenAI 兼容 API（从 `config.yaml` 读取 endpoint/key/model）
- 固定 Prompt 模板（文档 3.2）
- 返回结构化 JSON：`reply_text, emotion, intensity, emotion_duration`
- 内存缓存 5 分钟上下文

#### P1-A-2 新增流式 ASR 代理

**文件**：`hiru-backend/internal/service/asr.go`（新建）

**What**：
```go
type IAsr interface {
    Recognize(ctx context.Context, audioChunk []byte) (string, error)
}
```

**文件**：`hiru-backend/internal/logic/asr/asr.go`（新建）

**What**：
- 接收 OPUS 16k 单声道音频分片
- 解码为 PCM
- 调用火山引擎流式 ASR WebSocket
- 返回识别文本

#### P1-A-3 新增流式 TTS 代理

**文件**：`hiru-backend/internal/service/tts.go`（新建）

**What**：
```go
type ITts interface {
    Synthesize(ctx context.Context, text, emotion string) (<-chan []byte, error)
}
```

**文件**：`hiru-backend/internal/logic/tts/tts.go`（新建）

**What**：
- 调用火山引擎流式 TTS WebSocket
- 返回 PCM 16k 音频流 channel
- 编码为 OPUS 分片下行

#### P1-A-4 完善 WebSocket 流式处理

**文件**：`hiru-backend/internal/logic/ws/ws.go`（扩展 P0 骨架）

**What**：
- 上行二进制 → OPUS 解码 → `service.Asr().Recognize()`
- ASR 文本 → `service.Llm().Chat()`
- LLM 响应 → `service.Tts().Synthesize()`
- TTS 音频 → OPUS 编码 → 二进制下行
- 下行 JSON：`{type:"reply", text, emotion, intensity, emotion_duration, viseme}`
- 异步队列处理第三方调用，避免 WS 协程阻塞
- 失败重试 2 次，间隔 1s

#### P1-A-5 新增 OPUS 编解码

**文件**：`hiru-backend/pkg/audio/opus.go`（新建）

**What**：
- `Encode(pcm []byte) ([]byte, error)`
- `Decode(opus []byte) ([]byte, error)`
- 使用 `github.com/hraban/opus` 或纯 Go OPUS 库

---

### P1-B 移动端：WebSocket 客户端 + 3A 音频

#### P1-B-1 新增 WebSocket 客户端

**文件**：`app/src/main/java/com/zx/hiru/data/ws/WsClient.kt`（新建）

**What**：
- OkHttp WebSocket 连接后端 `/api/mobile/ws/chat`
- 心跳：前台 30s，后台 25s
- 发送：JSON 控制码 + 二进制 OPUS 音频分片
- 接收：JSON 回复 + 二进制 TTS 音频分片
- 重连策略：短时抖动 3s 内自动重连保留上下文；超时清空上下文重置麦克风
- 主动断开禁止重连

**文件**：`app/src/main/java/com/zx/hiru/data/ws/WsMessage.kt`（新建）

**What**：
- 上行：`{type:"abort"}`, `{type:"idle_talk", history}`
- 下行：`{type:"reply", text, emotion, intensity, emotion_duration, viseme}`, `{type:"error", msg}`

#### P1-B-2 新增 WebRTC 3A 音频处理

**文件**：`app/build.gradle.kts`（修改）

**What**：
```kotlin
implementation("org.webrtc:google-webrtc:1.0.32006@aar") {
    exclude(group = "androidx.core")
}
```

**文件**：`app/src/main/java/com/zx/hiru/audio/AudioProcessor.kt`（新建）

**What**：
- WebRTC AEC/ANS/VAD 差异化开关（文档 2.1.2 表格）
- 外放：AEC 开 + ANS 开 + VAD 0.06
- 通话蓝牙：AEC 关 + ANS 开 + VAD 0.05
- 音乐蓝牙：AEC 轻度 + ANS 开 + VAD 0.05
- 假打断过滤：人声有效时长 < 150ms 丢弃
- 音频焦点抢占（文档 2.1.3）

**文件**：`app/src/main/java/com/zx/hiru/audio/AudioCapturer.kt`（新建）

**What**：
- 16k 单声道 PCM 采集
- OPUS 编码
- 分片发送到 `WsClient`

#### P1-B-3 新增音频播放器

**文件**：`app/src/main/java/com/zx/hiru/audio/AudioPlayer.kt`（新建）

**What**：
- 接收 WS 二进制 TTS 分片
- OPUS 解码 → PCM
- AudioTrack 播放
- 口型同步：viseme 时间戳与播放进度绑定（16ms 帧间隔）
- 打断时立即停止播放

#### P1-B-4 重构 MainViewModel 为 WS 驱动

**文件**：`app/src/main/java/com/zx/hiru/ui/main/MainViewModel.kt`（重写）

**What**：
- 移除 `asrService` / `ttsService` 依赖
- 新增 `wsClient` 依赖
- 流程：KWS 唤醒 → 启动音频采集上行 → 等待 WS `reply` → 播放 TTS → 播放完成恢复 KWS
- 打断处理：收到 BLE/语音打断 → 发送 `abort` → 停止播放
- 错误处理：`{type:"error"}` → 思考表情 3s + 本地兜底提示音

#### P1-B-5 移除旧的直连 ASR/TTS/AI 模块

**文件**（删除或标记废弃）：
- `app/src/main/java/com/zx/hiru/tts/LocalAsrManager.kt`
- `app/src/main/java/com/zx/hiru/tts/HybridAsrManager.kt`
- `app/src/main/java/com/zx/hiru/tts/AsrManager.kt`
- `app/src/main/java/com/zx/hiru/tts/TtsManager.kt`
- `app/src/main/java/com/zx/hiru/tts/VoiceChatManager.kt`
- `app/src/main/java/com/zx/hiru/ai/AiClient.kt`
- `app/src/main/java/com/zx/hiru/ai/DialogValidator.kt`
- `app/src/main/assets/vosk-model-small-cn-0.22/`（整个目录）
- `app/build.gradle.kts` 中 Vosk 和 JNA 依赖

---

### P1-C 管理后台：LLM 配置页

#### P1-C-1 新增 LLM 配置页面

**文件**：`hiru-admin/src/views/LlmConfig.vue`（新建）

**What**：
- 温度、最大生成长度、Prompt 模板可视化编辑（Element Plus 表单弹窗）
- 调用后端 `GET/PUT /admin/api/llm/config`

**文件**：`hiru-admin/src/api/llm.js`（新建）

**What**：LLM 配置 CRUD API

**文件**：`hiru-admin/src/router/index.js`（修改）

**What**：新增 `/llm-config` 路由

#### P1-C-2 后端新增 LLM 配置接口

**文件**：`hiru-backend/api/admin/v1/admin.go`（扩展）

**What**：新增 `LlmConfigReq`/`LlmConfigRes`

**文件**：`hiru-backend/internal/logic/admin/admin.go`（扩展）

**What**：`GetLlmConfig` / `UpdateLlmConfig`，存储到 `user_configs` 或独立 `llm_config` 表

---

## P2：唤醒 + 保活 + 打断 + 计时器

### P2-A 移动端

#### P2-A-1 Porcupine KWS 唤醒

**文件**：`app/build.gradle.kts`（修改）

**What**：
```kotlin
implementation("ai.picovoice:porcupine-android:2.1.0")
```

**文件**：`app/src/main/assets/porcupine/`（新建目录）

**What**：放入唤醒词 `.ppn` 模型文件

**文件**：`app/src/main/java/com/zx/hiru/audio/KwsManager.kt`（新建）

**What**：
- Porcupine 初始化，灵敏度默认 0.5
- 误唤醒判定：3 秒人声能量 < 0.05 判定无效，连续 2 次无效降灵敏度至 0.2，10 分钟复原
- 唤醒后：启动音频采集上行 + 通知 UI 切换聆听表情
- 本地音频播放期间：灵敏度临时降至 0.1，暂停麦克风收音

#### P2-A-2 前台保活服务

**文件**：`app/src/main/java/com/zx/hiru/service/KeepAliveService.kt`（新建）

**What**：
- 继承 `Service`，`startForeground` 显示通知
- 维持 WebSocket 心跳
- Doze 休眠：暂停心跳和麦克风，保留 BLE 连接；唤醒后 250ms 内恢复
- 后台麦克风：休眠采样 500ms/次

**文件**：`app/src/main/AndroidManifest.xml`（修改）

**What**：
```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
<uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />
<service android:name=".service.KeepAliveService" android:foregroundServiceType="microphone" />
```

#### P2-A-3 全局事件总线打断

**文件**：`app/src/main/java/com/zx/hiru/event/InterruptEvent.kt`（新建）

**What**：
- `VAD_INTERRUPT`（WebRTC VAD 检测双讲人声）
- `BLE_INTERRUPT`（BLE 收到 0x01 握手）
- 统一后置动作（严格串行，文档 2.3）：
  1. 停止本地/云端 TTS 播放，释放音频焦点
  2. WS 下发 `abort` 报文
  3. 清空麦克风回声缓存与 VAD 历史
  4. 终止 Live2D 待机/表情/口型动画
  5. 0.1s 强制闭合嘴型
  6. 切换中性聆听表情

#### P2-A-4 双层计时器

**文件**：`app/src/main/java/com/zx/hiru/timer/SessionTimer.kt`（新建）

**What**：
- 会话计时器（30s）：无有效人声 → 关闭 WS/麦克风 → 启动闲置计时器
- 闲置计时器（默认 90s）：无唤醒/握手/点击/弹窗交互 → 触发闲置搭讪
- 闲置搭讪：优先本地话术，联网调 `idle_talk` WS 报文
- 搭讪完成 60s 冷却
- 任意用户交互强制清零闲置计时器
- 后台/锁屏/勿扰暂停所有计时器

#### P2-A-5 本地资源模块

**文件**：`app/src/main/assets/audio/`（新建目录）

**What**：
- 5 条握手 MP3 16k 单声道
- 本地兜底提示音

**文件**：`app/src/main/java/com/zx/hiru/data/local/LocalPhrases.kt`（新建）

**What**：
- 闲置话术两套：90s 轻度 + 300s 深度
- 断网兜底使用

### P2-B 后端：会话管理

#### P2-B-1 WS 会话上下文管理

**文件**：`hiru-backend/internal/logic/ws/session.go`（新建）

**What**：
- 内存缓存 5 分钟上下文（不持久化）
- 清空触发：App 进程销毁、账号退出、锁屏 10 分钟、用户清除
- 闲置搭讪处理：接收 `idle_talk` 报文 → 带上下文调 LLM

#### P2-B-2 异常响应兜底

**文件**：`hiru-backend/internal/logic/ws/error_handler.go`（新建）

**What**：
- ASR 超时 / LLM 失败 / TTS 失败 / WS 超时 / JWT 过期
- 统一下行 `{type:"error", msg:"网络异常"}`
- 记录 `error_logs` 表

### P2-C 管理后台：WS 连接监控

#### P2-C-1 WebSocket 连接监控页

**文件**：`hiru-admin/src/views/WsMonitor.vue`（新建）

**What**：
- 在线设备数、设备机型、Android 版本、连接时长
- Element Plus 表格 + 分页
- SSE 长轮询实时数据

**文件**：`hiru-admin/src/api/ws.js`（新建）

**What**：WS 监控数据 API

**文件**：`hiru-backend/api/admin/v1/admin.go`（扩展）

**What**：`WsListReq`/`WsListRes`，查询 `ws_connections` 表

---

## P3：管理后台完整能力

### P3-A 设备黑名单

**文件**：`hiru-admin/src/views/DeviceBlacklist.vue`（新建）

**What**：封禁/解封设备 ID，表格管理

**文件**：`hiru-backend/internal/logic/admin/admin.go`（扩展）

**What**：`BlockDevice` / `UnblockDevice` / `ListBlacklist`

**文件**：`hiru-backend/internal/middleware/auth.go`（扩展）

**What**：WS 连接时检查设备 ID 是否在黑名单

### P3-B 异常日志监控

**文件**：`hiru-admin/src/views/ErrorLogs.vue`（新建）

**What**：
- WS 断开 / LLM 失败 / 音频转码失败日志分页查询
- 导出 Excel
- 虚拟滚动表格

### P3-C 话术配置

**文件**：`hiru-admin/src/views/PhraseConfig.vue`（新建）

**What**：
- 闲置话术在线编辑
- 握手话术在线编辑
- 一键同步至移动端资源包

### P3-D 移动端全局参数配置

**文件**：`hiru-admin/src/views/GlobalConfig.vue`（新建）

**What**：
- 默认唤醒灵敏度
- 搭讪倒计时全局默认值
- 音频参数默认值

### P3-E 数字人模型管理增强

**文件**：`hiru-admin/src/views/CharacterList.vue`（重写）

**What**：
- 模型包上传（GF 文件服务）
- 差分资源配置
- md5 校验
- 可见范围设置
- 上下架管理

**文件**：`hiru-backend/api/character/v1/character.go`（扩展）

**What**：增加 `md5`, `visibility`, `status`, `file_upload` 字段

### P3-F 移动端设置页改造

**文件**：`app/src/main/java/com/zx/hiru/ui/settings/SettingsActivity.kt`（重写）

**What**：
- 数字人模型切换（从后端拉取模型列表，下载差分资源，校验 md5，检查存储空间 ≥200MB + 内存 ≥50MB）
- 音频参数：默认外放音量、KWS 灵敏度、闲置搭讪倒计时、麦克风休眠采样间隔
- 动画参数：待机微动作开关、表情插值时长、后台微动开关
- 账号功能：退出登录（调后端注销接口拉黑 JWT）、清除本地对话缓存
- 配置云端同步：从后端 `GET/PUT /api/mobile/config` 拉取/保存

---

## Assumptions & Decisions

1. **架构重写范围**：ASR/TTS/AI 通信链路完全改为 WS 流式，移除 Vosk 本地 ASR 和 App 直连第三方。保留 Live2D、BLE、Koin、GoFrame 分层、Vue3 骨架。
2. **SDK 版本**：按文档调整为 `compileSdk=34, minSdk=28, targetSdk=33`（当前项目 compileSdk=36, targetSdk=28 需修改）。
3. **第三方库版本**：固定 WebRTC M94 (`1.0.32006`)、Porcupine `2.1.0`、OkHttp `4.9.3`，避免 Android9 闪退。
4. **双 JWT 隔离**：移动端 JWT 和管理端 JWT 使用不同密钥、不同受众、不同过期时间（2h vs 4h）。
5. **记忆管理**：改为内存缓存 5 分钟不持久化（当前项目持久化到 SQLite 需移除）。
6. **OPUS 编解码**：后端使用 `github.com/hraban/opus`，移动端使用 WebRTC 内置 OPUS。
7. **管理后台实时数据**：使用 SSE 长轮询，不复用移动端 WS 通道。
8. **分阶段执行**：P0→P1→P2→P3 严格顺序，每阶段三端并行，每阶段完成后验证再进入下一阶段。
9. **Porcupine 唤醒词模型**：需要用户自行从 Picovoice 控制台获取 `.ppn` 文件放入 assets。
10. **不改变 BLE 协议**：现有 BLE 客户端/服务端代码保留，仅适配新的打断事件总线。

## Verification Steps

### P0 验证
1. 后端：`go build ./...` 通过；`POST /api/mobile/auth/send-code` 发送邮件成功；`POST /api/mobile/auth/login` 返回 JWT；WS 端点 `/api/mobile/ws/chat` 可建立连接
2. 移动端：App 冷启动跳转登录页；输入邮箱收到验证码；登录成功跳转主页；JWT 存入本地
3. 管理后台：登录接口适配新 JWT；401 正确跳转登录页

### P1 验证
1. 后端：WS 连接后接收 OPUS 音频 → ASR 识别 → LLM 推理 → TTS 合成 → OPUS 下行全链路打通
2. 移动端：KWS 唤醒后音频上行 → 收到 WS reply → 播放 TTS → 口型同步 → 播放完成恢复 KWS
3. 打断：说话中断 TTS → WS 发 abort → 停止播放 → 闭合嘴型
4. 管理后台：LLM 配置页可修改温度/Prompt 并生效

### P2 验证
1. 前台保活：App 退后台 5 分钟 WS 不断；Doze 休眠后恢复
2. 计时器：30s 无语音 → 闲置模式；90s 无交互 → 闲置搭讪
3. BLE 打断：握手 → 立即停止 TTS → 播放握手音频 → 振动
4. 管理后台：WS 监控页显示在线设备

### P3 验证
1. 设备黑名单：封禁设备后 WS 连接被拒
2. 异常日志：LLM 失败后日志页可见，可导出 Excel
3. 话术配置：编辑后移动端可拉取
4. 模型管理：上传模型包 → 移动端可切换 → md5 校验通过
5. 设置页云端同步：修改设置 → 云端保存 → 多设备同步

### 性能验收（文档第五章）
1. 唤醒 ≤ 300ms，语音打断 ≤ 500ms，蓝牙打断 ≤ 200ms，口型音画误差 ≤ 100ms
2. 前台内存 ≤ 200MB，后台 ≤ 80MB
3. Android9 后台每小时耗电 ≤ 2.5%
4. Android9 线上崩溃率 ≤ 0.05%
