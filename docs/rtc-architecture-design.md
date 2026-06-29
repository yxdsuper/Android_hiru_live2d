# RTC 架构设计文档

## 1. 架构概述

全面迁移至 LiveKit RTC 架构，彻底移除 WebSocket。UDP 单链路承载全部业务：音频采集/播放、流式文本、表情指令、打断信令。

## 2. 服务端架构

### 2.1 组件
- **LiveKit Go SFU**: 开源 WebRTC SFU，负责音频流转发、DataChannel 信令
- **coturn**: STUN/TURN 服务，解决手表 4G/WiFi 内网穿透
- **RTC 适配层 (Go)**: 对接现有 ASR/LLM/TTS，打通 RTC 音频流与 AI 业务
- **Redis**: LiveKit 房间状态存储

### 2.2 数据流
```
手表 mic → LiveKit SFU → 适配层 → 流式 ASR → LLM → 流式 TTS
                                    ↓
                               DataChannel ← 表情#内容 标签
                                    ↓
                               LiveKit SFU → 手表 speaker
```

### 2.3 房间模型
- 每个用户一个 Room
- 用户发布一个 Audio Track（mic）
- 服务端发布一个 Audio Track（TTS 播放）
- DataChannel 双向传输：文本、表情、打断信令

## 3. 客户端架构（手表 Android 9）

### 3.1 LiveKit SDK 配置
- minSdk 26, targetSdk 28（手表保留）
- 开启 WebRTC AEC、ANS、AGC
- 开启本地 VAD（20ms 帧级检测）
- 低功耗模式：自适应码率、按需唤醒

### 3.2 核心模块
- **RtcManager**: LiveKit 连接、房间管理、Track 发布/订阅
- **LocalVad**: WebRTC VAD 实例，20ms 检测一次
- **AudioPipeline**: mic → AEC → VAD → 判定 → 发布/本地处理
- **TtsPlayer**: 订阅服务端 Audio Track，驱动口型
- **EmotionParser**: DataChannel 接收 LLM 流式文本，解析 emotion#content
- **InterruptHandler**: VAD 检测到人声 → DataChannel 发送 interrupt → 停止 TTS

## 4. 打断机制

### 4.1 本地优先打断
1. 客户端 VAD 实时检测（20ms）
2. 检测到有效人声 → 立即通过 DataChannel 发送 `{"type":"interrupt"}`
3. 本地立即停止 TTS 播放、重置表情
4. 服务端收到 interrupt → 终止 LLM/TTS → 等待新音频

### 4.2 音频流持续
- mic 采集永不关闭
- AI 播报时 mic 持续采集 + AEC 消除回声
- 打断后无需重建采集器，直接开始新一轮 ASR

## 5. 表情同步

### 5.1 协议
- LLM 输出格式保持: `emotion#content`
- 通过 DataChannel 实时分片推送
- 前端实时解析 emotion 标签 → 驱动 Live2D 表情

### 5.2 时序
```
DataChannel 分片: "happy#你好"
                 ↓
前端解析: emotion="happy", text="你好"
                 ↓
同步执行: 切换表情 + 开始 TTS 播放 + 唇形动画
```

## 6. 手表适配

### 6.1 低功耗
- 屏幕关闭 ≤2分钟: RTC 链路保活，仅收发数据时唤醒 CPU
- 屏幕关闭 >2分钟: 销毁本地 RTC 连接，释放资源
- 亮屏: 快速重连，复用后端 24h 工作记忆

### 6.2 小屏 UI
- Live2D 数字人全屏显示
- 底部状态栏: 声波动画（监听时）/ 停止按钮（说话时）
- 极简交互: 点击数字人唤醒/打断
