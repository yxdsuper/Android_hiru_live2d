# Hiru - AI Virtual Companion 开发文档

## 目录

- [1. 项目概述](#1-项目概述)
- [2. 产品功能](#2-产品功能)
- [3. 系统架构](#3-系统架构)
  - [3.1 整体架构](#31-整体架构)
  - [3.2 技术选型](#32-技术选型)
- [4. 客户端架构设计](#4-客户端架构设计)
  - [4.1 目录结构](#41-目录结构)
  - [4.2 UI Layer](#42-ui-layer)
  - [4.3 Domain Layer](#43-domain-layer)
  - [4.4 Data Layer](#44-data-layer)
  - [4.5 Live2D 模块](#45-live2d-模块)
- [5. 后端设计 (可扩展)](#5-后端设计-可扩展)
  - [5.1 为什么需要后端](#51-为什么需要后端)
  - [5.2 后端架构](#52-后端架构)
  - [5.3 API 设计](#53-api-设计)
  - [5.4 数据库设计](#54-数据库设计)
  - [5.5 管理后台设计](#55-管理后台设计)
- [6. 核心流程](#6-核心流程)
  - [6.1 启动流程](#61-启动流程)
  - [6.2 语音对话流程](#62-语音对话流程)
  - [6.3 情感动作触发流程](#63-情感动作触发流程)
- [7. 配置管理](#7-配置管理)
  - [7.1 运行时配置](#71-运行时配置)
  - [7.2 构建配置](#72-构建配置)
- [8. 开发指南](#8-开发指南)
  - [8.1 环境要求](#81-环境要求)
  - [8.2 编译运行](#82-编译运行)
  - [8.3 开发规范](#83-开发规范)
  - [8.4 测试](#84-测试)
- [9. 部署发布](#9-部署发布)
- [10. 扩展开发](#10-扩展开发)
  - [10.1 添加新功能](#101-添加新功能)
  - [10.2 更换 AI 服务](#102-更换-ai-服务)
  - [10.3 更换语音引擎](#103-更换语音引擎)

---

## 1. 项目概述

Hiru 是一个基于 Live2D 和大语言模型的 Android AI 虚拟伴侣应用。用户可以通过语音与虚拟角色进行持续对话，AI 会根据对话内容返回带有情感标签的回复，触发 Live2D 角色做出相应的表情和动作，实现沉浸式情感交互体验。

**项目特点：**
- 完全离线 ASR/TTS (依赖火山引擎云端)
- 支持任意 OpenAI 兼容 API
- 情感驱动 Live2D 动作
- 对话记忆功能
- 运行时可配置所有 API 参数

---

## 2. 产品功能

| 功能模块 | 功能描述 | 状态 |
|---------|---------|------|
| Live2D 交互 | 可拖动交互，眼球跟随，情感动作播放 | ✅ 完成 |
| 语音识别 (ASR) | 自动语音识别，支持连续对话 | ✅ 完成 |
| AI 对话 | 调用大语言模型进行对话，支持情感标签输出 | ✅ 完成 |
| 语音合成 (TTS) | 将 AI 回复合成为语音播放 | ✅ 完成 |
| 对话记忆 | 保存对话历史，提供上下文给 AI | ✅ 完成 |
| 运行时配置 | APP 内配置 API Key、地址等参数 | ✅ 完成 |
| 多角色切换 | 支持切换不同 Live2D 角色 | 📌 计划 |
| 对话历史查看 | 查看历史对话记录 | 📌 计划 |
| 用户画像 | 基于记忆构建用户画像 | 📌 计划 |

---

## 3. 系统架构

### 3.1 整体架构

当前项目是纯客户端架构：

```
┌─────────────────────────────────────────────────────────────┐
│                     Android 客户端                            │
│  ┌─────────┐ ┌─────────┐ ┌─────────┐ ┌─────────┐ ┌───────┐  │
│  │   UI    │ │  Domain │ │  Data   │ │  ASR/TTS│ │ Live2D│  │
│  └─────────┘ └─────────┘ └─────────┘ └─────────┘ └───────┘  │
└─────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────┐
│                   第三方服务                                  │
│  OpenAI 兼容 API  │  火山引擎 ASR  │  火山引擎 TTS            │
└─────────────────────────────────────────────────────────────┘
```

扩展为全栈架构：

```
┌─────────────┐    ┌─────────────┐
│ Android 端  │    │ 管理后台(Vue) │
└──────┬──────┘    └──────┬──────┘
       │ HTTPS/WSS         │ HTTP
       ▼                   ▼
┌──────────────────────────────────┐
│          后端服务(Go/Python)      │
└──────────────┬───────────────────┘
               │
       ┌───────┴───────┐
       ▼               ▼
┌───────────┐    ┌───────────┐
│  MySQL    │    │   Redis    │
│ (主数据)   │    │  (缓存)    │
└───────────┘    └───────────┘
```

### 3.2 技术选型

**客户端 (Android):**
| 技术 | 版本 | 用途 |
|------|------|------|
| Kotlin | 1.9+ | 开发语言 |
| Jetpack Compose | Latest | 声明式 UI |
| ViewBinding | Latest | 传统视图绑定 |
| MVVM | - | 架构模式 |
| Clean Architecture | - | 分层架构 |
| Koin | 3.5.3 | 依赖注入 |
| Flow + StateFlow | - | 响应式状态管理 |
| OkHttp | - | 网络请求 |
| Kotlin Serialization | - | JSON 序列化 |
| Live2D Android SDK | - | 2D 角色渲染 |
| JUnit 5 | - | 单元测试 |
| MockK | - | 测试 Mock |

**后端:**
| 技术 | 推荐 | 用途 |
|------|------|------|
| 语言 | Go / Python | 后端开发，Go 推荐用于 API 服务，Python 适合需要额外 AI 处理 |
| Web 框架 | Gin (Go) / FastAPI (Python) | HTTP 框架 |
| ORM | GORM (Go) / SQLAlchemy (Python) | ORM 框架 |
| 数据库 | MySQL 5.7+<br>**注意**: 所有表结构兼容 MySQL 5.7，不依赖 8.0 新特性 | 主数据存储 |
| 缓存 | Redis 3.2+ | 热点数据缓存 |
| 认证 | JWT | 用户认证 |

**管理后台:**
| 技术 | 版本 | 用途 |
|------|------|------|
| 框架 | Vue 3 | 前端框架 |
| UI 组件库 | Element Plus | 企业级组件库 |
| 路由 | Vue Router | 路由管理 |
| 状态管理 | Pinia | 状态管理 |
| HTTP 客户端 | Axios | 网络请求 |

---

## 4. 客户端架构设计

### 4.1 目录结构

```
app/src/main/java/com/zx/hiru/
├── HiruApplication.kt        # Application 入口，初始化 Koin
├── MainActivity.kt           # 主界面 Activity
├── ai/                       # 遗留: AI 相关实现 (逐步迁移到 Data)
│   ├── AiClient.kt
│   ├── AiConfig.kt
│   ├── AiRequest.kt
│   ├── AiResponse.kt
│   ├── DialogValidator.kt
│   └── MemoryManager.kt
├── cache/                    # 缓存管理
│   ├── CacheKeys.kt
│   └── CacheManager.kt
├── config/                   # 配置相关
│   ├── AppConfig.kt
│   ├── RuntimeApiConfig.kt
│   ├── RuntimeConfigRepository.kt
│   └── SettingsActivity.kt
├── data/                     # 数据层
│   ├── repository/           # Repository 接口
│   │   ├── AiRepository.kt
│   │   ├── ConfigRepository.kt
│   │   ├── MemoryRepository.kt
│   │   └── impl/             # 实现
│   │       ├── AiRepositoryImpl.kt
│   │       ├── ConfigRepositoryImpl.kt
│   │       └── MemoryRepositoryImpl.kt
│   └── service/              # 服务接口
│       ├── AsrService.kt
│       ├── TtsService.kt
│       └── impl/             # 实现
│           ├── AsrServiceImpl.kt
│           └── TtsServiceImpl.kt
├── di/                       # 依赖注入模块
│   └── AppModule.kt
├── domain/                   # 领域层
│   ├── model/                # 领域模型
│   │   ├── ChatResponse.kt
│   │   └── ChatState.kt
│   └── usecase/              # 用例
│       ├── ChatUseCase.kt
│       ├── ConfigUseCase.kt
│       ├── MemoryUseCase.kt
│       └── MotionUseCase.kt
├── tts/                      # 遗留: TTS/ASR 管理 (逐步迁移到 Data)
│   ├── AsrManager.kt
│   ├── EmotionMapper.kt
│   ├── HybridAsrManager.kt
│   ├── LocalAsrManager.kt
│   ├── TtsManager.kt
│   └── VoiceChatManager.kt
├── ui/                       # UI 层
│   ├── main/                 # 主界面
│   │   ├── MainUiState.kt
│   │   └── MainViewModel.kt
│   └── settings/             # 设置界面
│       ├── SettingsActivity.kt
│       ├── SettingsUiState.kt
│       └── SettingsViewModel.kt
└── util/
    └── NetworkKit.kt         # 网络工具类

live2d/                         # Live2D 独立模块
└── src/main/java/com/zx/live2d/
    ├── LAppModel.java
    ├── LAppView.java
    ├── LAppLive2DManager.java
    └── ...
```

### 4.2 UI Layer

**职责:**
- 展示界面
- 接收用户交互
- 观察状态更新
- 导航管理

**核心组件:**

- **MainViewModel**: 主界面 ViewModel，管理 UI 状态，协调各 UseCase 完成语音对话流程
- **SettingsViewModel**: 设置界面 ViewModel，加载和保存配置
- **MainUiState**: 主界面状态快照：
  ```kotlin
  data class MainUiState(
    val isListening: Boolean = false,    // 是否正在录音
    val isSpeaking: Boolean = false,    // 是否正在播放语音
    val isProcessing: Boolean = false,  // 是否正在处理对话
    val needsConfig: Boolean = false,   // 是否需要配置
    val error: String? = null          // 错误信息
  )
  ```

### 4.3 Domain Layer

**职责:**
- 封装业务逻辑
- 定义领域模型
- 对外提供 UseCase 接口
- 不依赖任何其他层

**核心 UseCases:**

| UseCase | 职责 |
|---------|------|
| **ChatUseCase** | 执行完整对话流程：验证 -> AI 请求 -> 返回结果 |
| **MemoryUseCase** | 管理对话记忆，更新和获取上下文 |
| **ConfigUseCase** | 加载保存运行时配置，检查配置完整性 |
| **MotionUseCase** | 触发 Live2D 动作，包括思考动作和情感动作 |

**领域模型:**
- **ChatState**: 对话状态密封类：`Idle`/`Validating`/`Filtered`/`Thinking`/`Responding`/`Error`
- **ChatResponse**: AI 回复，包含文本、语气、动作标签

### 4.4 Data Layer

**职责:**
- 实现 Domain 层定义的接口
- 封装数据源（网络、本地缓存等）
- 数据转换

**Repositories:**
- **AiRepository**: AI 对话接口，封装 AiClient
- **MemoryRepository**: 对话记忆接口，封装 MemoryManager
- **ConfigRepository**: 配置接口，封装 RuntimeConfigRepository

**Services:**
- **AsrService**: 语音识别接口，封装 AsrManager
- **TtsService**: 语音合成接口，封装 TtsManager

### 4.5 Live2D 模块

独立的 Android 模块，负责:
- Live2D 模型加载
- 渲染
- 触摸交互处理
- 参数调整（眼球跟随、动作切换）
- 动作播放

核心类:
- `LAppLive2DManager`: 单例，管理 Live2D 模型
- `LAppModel`: 模型实例，处理参数更新
- `LAppView`: 自定义 View，渲染和触摸处理

---

## 5. 后端设计 (可扩展)

### 5.1 为什么需要后端

当前纯客户端架构适合个人使用，但如果要开放给多用户使用，可以添加后端:
- 用户账户管理
- 对话记录云端同步
- 记忆持久化和压缩
- 角色模型管理和分发
- API Key 代理，避免客户端暴露密钥
- 管理后台方便运营

### 5.2 后端架构

```
┌─────────────┐
│  Android 客户端  │
└──────┬──────┘
       │ HTTPS / WebSocket
       ▼
┌──────────────────────────┐
│       API Gateway         │
└─────────────┬────────────┘
              │
┌─────────────▼─────────────┐
│  Auth Service             │  # JWT 认证
│  User Service             │  # 用户管理
│  Chat Service             │  # 对话转发
│  Memory Service           │  # 记忆管理
│  Character Service        │  # 角色管理
│  Config Service           │  # 配置管理
│  AdminService             │  # 管理后台服务
└─────────────┬────────────┘
              │
┌─────────────▼─────────────┐
│          MySQL 5.7+<br>**注意**: 所有表结构兼容 MySQL 5.7，不依赖 8.0 新特性       │  # 用户/对话/配置主数据
├──────────────────────────┤
│          Redis 3.2+       │  # 用户配置/记忆上下文缓存
└──────────────────────────┘
```

**Redis 使用场景:**

1. **用户配置缓存**: 减少 MySQL 查询，加速配置读取
   -  key: `user:{id}:config`
   -  过期: 配置变更主动过期，或 1 小时过期

2. **记忆上下文缓存**: 缓存压缩后的记忆上下文，对话时直接读取
   -  key: `user:{id}:memory`
   -  过期: 更新记忆时主动过期

3. **JWT token 黑名单**: 用于登出时作废 token
   -  key: `blacklist:token:{jwtid}`
   -  过期: 跟随 token 过期时间

### 5.3 API 设计

**公开 API (给 Android 客户端):**

**认证:**
- `POST /api/v1/auth/login` - 登录
- `POST /api/v1/auth/register` - 注册
- `POST /api/v1/auth/logout` - 登出

**对话:**
- `POST /api/v1/chat` - 发送对话，返回流式响应
- `GET /api/v1/chat/history` - 获取对话历史（分页）
- `DELETE /api/v1/chat/history` - 清空对话历史

**记忆:**
- `GET /api/v1/memory` - 获取压缩后的记忆上下文
- `POST /api/v1/memory` - 更新记忆

**角色:**
- `GET /api/v1/characters` - 获取角色列表
- `GET /api/v1/characters/{id}/download` - 下载角色模型

**配置:**
- `GET /api/v1/config` - 获取用户配置
- `POST /api/v1/config` - 更新用户配置

---

**管理后台 API (给 Vue 前端):**

**用户管理:**
- `GET /admin/api/users` - 用户列表（分页）
- `GET /admin/api/users/{id}` - 用户详情
- `DELETE /admin/api/users/{id}` - 删除用户
- `PUT /admin/api/users/{id}/status` - 禁用/启用用户

**对话管理:**
- `GET /admin/api/conversations` - 对话列表
- `GET /admin/api/conversations/{userId}` - 用户对话详情

**统计:**
- `GET /admin/api/stats/overview` - 概览统计（用户数、对话数等）

### 5.4 数据库设计

MySQL 表结构:

```sql
-- 用户表
CREATE TABLE `users` (
  `id` INT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `username` VARCHAR(50) NOT NULL UNIQUE,
  `email` VARCHAR(255) NOT NULL UNIQUE,
  `password_hash` VARCHAR(255) NOT NULL,
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '1-正常 0-禁用',
  `created_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  `updated_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 对话记录表
CREATE TABLE `chat_messages` (
  `id` INT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `user_id` INT UNSIGNED NOT NULL,
  `role` VARCHAR(20) NOT NULL COMMENT 'user/assistant',
  `content` TEXT NOT NULL,
  `emotion` VARCHAR(50) DEFAULT NULL,
  `created_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (`user_id`) REFERENCES `users`(`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 用户配置表
CREATE TABLE `user_configs` (
  `id` INT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `user_id` INT UNSIGNED NOT NULL UNIQUE,
  `ai_base_url` VARCHAR(255) DEFAULT NULL,
  `ai_api_key` VARCHAR(255) DEFAULT NULL,
  `ai_model` VARCHAR(100) DEFAULT NULL,
  `created_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  `updated_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  FOREIGN KEY (`user_id`) REFERENCES `users`(`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 角色表
CREATE TABLE `characters` (
  `id` INT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `name` VARCHAR(100) NOT NULL,
  `description` TEXT,
  `cover_url` VARCHAR(255),
  `model_url` VARCHAR(255) NOT NULL,
  `is_public` TINYINT NOT NULL DEFAULT 1,
  `created_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

### 5.5 管理后台设计

使用 **Vue 3 + Element Plus** 开发，项目结构:

```
hiru-admin/
├── src/
│   ├── main.js              # 入口文件
│   ├── App.vue             # 根组件
│   ├── router/index.js     # 路由配置
│   ├── store/index.js      # Pinia 状态管理
│   ├── api/
│   │   ├── user.js         # 用户接口
│   │   ├── chat.js         # 对话接口
│   │   └── stats.js        # 统计接口
│   ├── components/
│   │   └── ...             # 公共组件
│   └── views/
│       ├── Login.vue       # 登录页
│       ├── Home.vue        # 首页
│       ├── UserList.vue    # 用户管理
│       ├── ChatList.vue    # 对话管理
│       └── Stats.vue       # 数据统计
├── public/
├── package.json
└── vite.config.js
```

**核心页面:**

| 页面 | 功能 |
|------|------|
| 登录页 | 管理员登录 |
| 首页/概览 | 展示关键数据统计（用户数、日活、对话数） |
| 用户管理 | 用户列表、查看详情、禁用/删除用户 |
| 对话管理 | 查看用户对话历史 |
| 角色管理 | 添加/编辑/删除公共角色 |
| 统计分析 | 用户增长、对话量趋势 |

**开发启动:**
```bash
cd hiru-admin
npm install
npm run dev
```

**发布构建:**
```bash
npm run build
```
产物在 `dist/` 目录，可直接部署到 Nginx 或 CDN。

---

## 6. 核心流程

### 6.1 启动流程

```mermaid
sequenceDiagram
    participant A as MainActivity
    participant VM as MainViewModel
    participant UC as ConfigUseCase
    participant ASR as AsrService
    Note over A,ASR: 应用启动
    A->>VM: onCreate
    VM->>UC: isConfigComplete()
    alt 配置不完整
        VM->>A: needsConfig = true
        A->>A: 弹出设置对话框
    else 配置完整
        VM->>ASR: startListening()
    end
```

### 6.2 语音对话流程

```mermaid
sequenceDiagram
    participant VM as MainViewModel
    participant ASR as AsrService
    participant UC as ChatUseCase
    participant MU as MemoryUseCase
    participant AI as AiRepository
    participant MO as MotionUseCase
    participant TTS as TtsService

    Note over VM,TTS: 用户说话完毕
    ASR->>VM: onResult(text, final=true)
    VM->>UC: ChatUseCase.execute(text)

    UC->>UC: 验证输入
    alt 验证不通过
        UC-->>VM: ChatState.Filtered
        VM->>ASR: 重新开始监听
    else 验证通过
        UC->>MU: getMemoryContext()
        UC-->>VM: ChatState.Thinking
        VM->>MO: startThinkingMotion()

        UC->>AI: chat(text, memoryContext)
        AI-->>UC: ChatResponse

        UC-->>VM: ChatState.Responding(response)
        VM->>MO: stopThinkingMotion()
        VM->>MO: playEmotionMotion(response.action)

        VM->>TTS: speak(response.text, response.tone)

        TTS->>VM: onPlayComplete()
        VM->>MU: updateMemory(text, response.text)
        VM->>ASR: startListening()
    end
```

### 6.3 情感动作触发流程

AI 返回格式示例:
```json
{
  "text": "你好呀！很高兴见到你～",
  "tone": "happy",
  "action": "happy"
}
```

流程:
1. AI 返回 `action` 情感标签
2. `MotionUseCase` 根据标签映射到动作序号
3. `LAppLive2DManager` 播放对应动作
4. Live2D 模型展示对应表情/动作

---

## 7. 配置管理

### 7.1 运行时配置

配置保存在 `SharedPreferences`，支持运行修改立即生效:

```kotlin
data class RuntimeApiConfig(
    // AI 配置
    val aiBaseUrl: String = "",
    val aiApiKey: String = "",
    val aiModel: String = "",
    val aiTimeoutMs: Long = 30000,
    val aiSystemPrompt: String = "",

    // ASR 配置 (火山引擎)
    val asrAppId: String = "",
    val asrToken: String = "",
    val asrAddress: String = "wss://openspeech.bytedance.com",
    val asrUri: String = "/api/v3/sauc/bigmodel_async",
    val asrResourceId: String = "volc.bigasr.sauc.duration",

    // TTS 配置 (火山引擎)
    val ttsAppId: String = "",
    val ttsToken: String = "",
    val ttsAddress: String = "wss://openspeech.bytedance.com",
    val ttsUri: String = "/api/v3/tts/bidirection",
    val ttsResourceId: String = "seed-tts-2.0"
)
```

### 7.2 构建配置

- `gradle.properties`: Gradle 构建配置
- `local.properties`: Android SDK/NDK 路径 (git ignored)
- `app/build.gradle.kts`: app 模块依赖配置

---

## 8. 开发指南

### 8.1 环境要求

**客户端:**
- Android Studio Iguana (2023.2.1) 或更新
- JDK 17
- Android SDK API 34
- Gradle 8.0+

**后端:**
- Go 1.21+ (或 Python 3.10+)
- MySQL 5.7+<br>**注意**: 所有表结构兼容 MySQL 5.7，不依赖 8.0 新特性
- Redis 3.2+

**管理后台:**
- Node.js 18+
- npm / yarn

### 8.2 编译运行

**客户端:**
1. Clone 项目:
```bash
git clone <repo-url>
cd Android_hiru_live2d
```

2. 用 Android Studio 打开项目

3. Sync Gradle 依赖

4. 连接 Android 设备或启动模拟器

5. 点击 Run 按钮编译安装

6. 首次启动会弹出配置对话框，填入:
   - OpenAI 兼容 API 的 `baseUrl` 和 `apiKey`
   - 火山引擎语音服务的 `appId` 和 `token`

命令行编译:
```bash
./gradlew assembleDebug
```

生成 APK: `app/build/outputs/apk/debug/app-debug.apk`

**后端 (Go 示例):**
```bash
cd hiru-backend
go mod tidy
# 修改 config.yaml 配置 MySQL/Redis 连接
go run main.go
```

**管理后台:**
```bash
cd hiru-admin
npm install
# 修改 .env.development 配置 API 地址
npm run dev
```

### 8.3 开发规范

- **客户端**:
  - 所有代码使用 Kotlin，遗留代码逐步迁移
  - 遵循 Clean Architecture: Domain 不依赖任何其他层，Data 实现 Domain 接口，UI 依赖 Domain
  - 使用 Koin 依赖注入，不要硬编码

- **后端**:
  - 遵循 RESTful API 设计
  - 统一错误返回格式
  - 所有接口需要 JWT 认证（除登录注册）

- **管理后台**:
  - 遵循 Vue 3 Composition API 风格
  - 使用 Element Plus 组件保持一致风格
  - API 请求统一封装在 `api/` 目录

### 8.4 测试

**客户端单元测试:**
```bash
./gradlew app:testDebugUnitTest
```

测试覆盖重点:
- UseCase 业务逻辑
- ViewModel 状态转换
- Repository 数据处理

---

## 9. 部署发布

### Android APP
1. 修改 `app/build.gradle.kts` 中的 applicationId
2. 生成签名 keystore 放在 `cert/` 目录
3. 编译发布版本:
```bash
./gradlew assembleRelease
```
4. 上传 `app-release.apk` 分发

### 后端
1. 编译 Go:
```bash
go build -o hiru-server
```
2. 上传到服务器，使用 systemd 托管进程
3. Nginx 反向代理，配置 HTTPS

### 管理后台
```bash
cd hiru-admin
npm run build
```
将 `dist/` 目录部署到 Nginx，配置域名即可。

---

## 10. 扩展开发

### 10.1 添加新功能

遵循架构分层:
1. 在 `domain/model/` 添加新领域模型
2. 在 `domain/usecase/` 添加新 UseCase
3. 在 `data/repository/` 或 `data/service/` 添加接口
4. 在 `data/.../impl/` 实现接口
5. 在 `di/AppModule.kt` 注册
6. 在 UI 层添加 ViewModel 和界面
7. 在 `MainViewModel` 或对应 Activity 使用

### 10.2 更换 AI 服务

只需要修改:
- `AiRepositoryImpl.kt`: 修改 `chat()` 方法适配新 API
- 或新建 `AiRepository` 实现类，在 Koin 模块更换绑定

响应格式要求:
- 返回文本 `text`
- 可选语气标签 `tone`
- 可选动作标签 `action`

### 10.3 更换语音引擎

- ASR: 新建 `AsrService` 实现类，实现接口方法
- TTS: 新建 `TtsService` 实现类，实现接口方法
- 在 `AppModule.kt` 替换绑定即可


