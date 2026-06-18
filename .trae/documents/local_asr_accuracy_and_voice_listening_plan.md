# 本地 ASR 准确率、默认监听与声纹锁实现计划

## Summary

本计划目标是提升当前 Android 主应用 `app` 的本地 Vosk ASR 体验，并让 App 默认进入声音监听模式。核心方向：

1. 稳定连续监听链路：启动即监听、最终结果后明确停止 ASR、TTS 播放期间不继续收音，避免回录和重复识别。
2. 提升本地识别准确率：优化 Vosk 初始化、避免每轮重复 unpack、增加识别结果前置过滤、可选 grammar/热词约束。
3. 补齐 ASR 配置能力：设置页支持本地/在线 ASR 选择，本地模式不强制填写在线 ASR 参数，保存后 reload 当前 ASR 引擎。
4. 声纹锁方案：先实现可落地的“说话人门控”接口与本地占位策略；如果要真正只识别用户声音，需要引入说话人识别模型或后端/在线能力，不建议直接硬编码在 Vosk ASR 中。

本计划不直接替换大模型、不直接引入新的声纹第三方 SDK，避免一次性改动过大。先把当前链路稳定性和准确率基础做好，再预留声纹能力扩展点。

## Current State Analysis

### 当前默认监听入口

- `app/src/main/java/com/zx/hiru/MainActivity.kt`
  - `onCreate()` 第 123-124 行调用 `checkAndRequestAudioPermission()`。
  - `checkAndRequestAudioPermission()` 第 170-175 行：已有 `RECORD_AUDIO` 权限时调用 `viewModel.startListening()`。
  - `onRequestPermissionsResult()` 第 196-198 行：权限授权后调用 `viewModel.startListening()`。

结论：当前已经具备“App 打开后默认启动监听”的入口，但会被 `MainViewModel` 的 `needsConfig`、`isProcessing` 等状态拦截。

### 当前 ASR → AI → TTS 主流程

- `app/src/main/java/com/zx/hiru/ui/main/MainViewModel.kt`
  - `startListening()` 第 57-77 行：调用 `asrService.startRecognition()`。
  - `onResult()` 第 62-66 行：最终识别结果非空时进入 `processUserInput(text)`。
  - `processUserInput()` 第 82-109 行：调用 `chatUseCase.execute(text)`，收到 `ChatState.Responding` 后调用 `speak()`。
  - `speak()` 第 114-132 行：调用 `ttsService.speak()`，播放完成后再次 `startListening()`。

问题：收到最终识别结果后只更新 `isListening = false`，没有调用 `asrService.stopRecognition()`。这可能导致 AI/TTS 阶段底层仍在收音，降低准确率并造成 TTS 回录。

### 当前本地 Vosk 实现

- `app/src/main/java/com/zx/hiru/tts/LocalAsrManager.kt`
  - `MODEL_DIR = "vosk-model-small-cn-0.22"`。
  - `init()` 第 53-86 行每次调用都会进入 `StorageService.unpack()`。
  - `startRecognition()` 第 91-154 行创建 `Recognizer(model, 16000.0f)` 和 `SpeechService(rec, 16000.0f)`。
  - `onPartialResult()`、`onResult()`、`onFinalResult()` 都只是解析 JSON text/partial 后回调。

问题：

1. 没有 `isReady && model != null` 的快速路径，每轮监听都可能重复走 unpack/check。
2. 没有本地结果过滤，如过短文本、重复结果、噪音词、空白 partial 等。
3. 没有 grammar/热词约束，Vosk small 模型在开放式中文识别上准确率有限。
4. `onResult()` / `onFinalResult()` 回调最终结果后没有把本地 `isListening` 状态置回 false，也没有停止 `SpeechService`。

### 当前 ASR 引擎选择

- `app/src/main/java/com/zx/hiru/config/RuntimeApiConfig.kt`
  - `asrEngine: String = "local"`，已存在本地/在线字段。
  - `isComplete()` 第 38-52 行不区分本地/在线，始终要求 ASR 在线参数完整。

- `app/src/main/java/com/zx/hiru/config/RuntimeConfigRepository.kt`
  - `load()` 第 17 行读取 `CacheKeys.ASR_ENGINE`。
  - `save()` 第 43 行保存 `ASR_ENGINE`。

- `app/src/main/java/com/zx/hiru/tts/HybridAsrManager.kt`
  - `init()` 第 37-44 行读取 `asrEngine` 决定本地/在线。
  - `reload()` 第 52-67 行已存在，但设置保存流程未调用。

问题：底层支持切换，但设置页没有 UI 入口，保存设置也不会 reload ASR。

### 当前设置页

- `app/src/main/res/layout/activity_settings.xml`
  - ASR 卡片只有在线 ASR 参数输入框：App ID、Token、Address、URI、Resource ID。
  - 没有本地/在线选择控件。

- `app/src/main/java/com/zx/hiru/ui/settings/SettingsActivity.kt`
  - `initViews()` 第 108-129 行只绑定参数输入框。
  - `updateUiFromConfig()` 第 141-162 行不显示 `asrEngine`。
  - `buildConfigFromUi()` 第 167-205 行不传 `asrEngine`，因此会使用默认 `local`。
  - `checkInput()` 第 220-260 行始终要求 ASR 在线参数必填。

问题：用户不能选择在线 ASR；本地 ASR 场景也被在线参数校验牵制。

### 声纹锁现状

当前代码没有说话人识别、声纹注册、embedding 比对或唤醒词模块。Vosk 主要负责 ASR，不直接提供稳定可用的“只识别某个用户声音”的声纹锁能力。要做真正声纹锁，需要新增说话人验证模型/SDK或后端能力。

## Proposed Changes

### 1. 稳定默认监听和避免 TTS 回录

#### 文件：`app/src/main/java/com/zx/hiru/ui/main/MainViewModel.kt`

**What**

- 在 `startListening()` 中增加防重入判断，避免重复调用底层 ASR。
- 在收到最终结果后立即调用 `asrService.stopRecognition()`，再进入 `processUserInput(text)`。
- 对最终文本做基础过滤：trim、过短文本忽略、重复文本短时间内忽略。
- 在 TTS 开始前确保 ASR 已停止。
- 在 `onPlayComplete()` 后延迟一小段时间再重启监听，避免尾音被回录。

**Why**

当前 UI 状态和底层 ASR 状态不同步，TTS 播放期间可能仍在收音，严重影响识别准确率和对话稳定性。

**How**

- 新增字段：
  - `private var lastFinalText: String = ""`
  - `private var lastFinalAt: Long = 0L`
- `startListening()` 入口增加：
  - 如果 `isListening/isProcessing/isSpeaking/needsConfig` 任一为 true，则 return。
- `onResult()` 中：
  - `val finalText = text.trim()`
  - 过滤长度小于 2 的文本。
  - 过滤 1500ms 内重复的同一句。
  - 调用 `asrService.stopRecognition()`。
  - 更新 `_uiState.isListening = false`。
  - 调用 `processUserInput(finalText)`。
- `speak()` 前或 `ChatState.Responding` 分支里调用 `asrService.stopRecognition()`。
- `onPlayComplete()` 中 `delay(300)` 后再 `startListening()`。

### 2. 优化 LocalAsrManager 初始化和本地状态

#### 文件：`app/src/main/java/com/zx/hiru/tts/LocalAsrManager.kt`

**What**

- `init()` 增加模型已就绪快速路径。
- 防止并发重复 unpack。
- 最终结果或 timeout 提交后同步本地监听状态，必要时停止 `SpeechService`。
- 增加基础结果清洗方法。

**Why**

本地 Vosk 每轮监听都调用 unpack，增加延迟和不稳定性。最终结果后不停止底层监听会造成状态错乱。

**How**

- 新增字段：
  - `private val isInitializing = AtomicBoolean(false)`
- `init()` 开头：
  - `this.callback = callback`
  - 如果 `isReady.get() && model != null`，直接 `onReady()` 并 return。
  - 如果 `isInitializing` 为 true，返回错误或只更新 callback，避免并发 unpack。建议简单处理：如果正在初始化，记录 callback，return，不重复 unpack。
- unpack 成功/失败时设置 `isInitializing=false`。
- 新增私有方法：
  - `private fun finishRecognitionWith(text: String)`
  - 内部 trim，非空时 `callback?.onResult(cleaned, true)`，并将 `isListening=false`。
- `onResult()`、`onFinalResult()`、`onTimeout()` 使用 `finishRecognitionWith()`。
- 是否在 `finishRecognitionWith()` 内调用 `speechService?.stop()`：建议不直接在 Vosk 回调线程中强制 stop，先只更新状态；由 `MainViewModel` 收到最终结果后调用 `asrService.stopRecognition()`。

### 3. 添加 Vosk grammar/热词增强（轻量版）

#### 文件：`app/src/main/java/com/zx/hiru/tts/LocalAsrManager.kt`

**What**

- 在创建 `Recognizer` 时使用 Vosk grammar 构造器，加入虚拟伴侣常见短语和互动词。

**Why**

Vosk small 中文模型泛化识别准确率有限。对固定场景加入常用词/短句可以提升命中率，尤其是角色名、唤醒词、动作词、常用问候。

**How**

- 增加常量：
  - `private val DEFAULT_GRAMMAR = listOf("你好", "小日", "早上好", "晚上好", "开心", "难过", "生气", "唱歌", "跳舞", "陪我聊天", "你是谁", "我想你", "停止", "再见", "[unk]")`
- 使用 `org.json.JSONArray(DEFAULT_GRAMMAR).toString()` 生成 grammar JSON。
- 将：
  - `Recognizer(model, 16000.0f)`
- 改为：
  - `Recognizer(model, 16000.0f, grammarJson)`

**Decision**

保留 `[unk]`，避免完全限制到短语列表导致开放对话不可用。这样 grammar 更偏“热词增强/约束”，不是严格命令词模式。

### 4. 设置页支持本地/在线 ASR 选择

#### 文件：`app/src/main/res/layout/activity_settings.xml`

**What**

- 在 ASR 配置卡片顶部增加一个 `RadioGroup`：
  - `rb_asr_local`：本地 Vosk（默认）
  - `rb_asr_online`：在线火山 ASR
- 给在线 ASR 参数区域增加容器 id，例如 `ll_asr_online_config`，方便在本地模式下隐藏。

**Why**

底层已经有 `asrEngine` 字段，但用户无法切换；本地模式下展示在线参数会误导用户。

**How**

- 在 ASR 标题下插入 RadioGroup。
- 将 App ID/Token/Address/URI/Resource ID 包到 `LinearLayout android:id="@+id/ll_asr_online_config"`。

#### 文件：`app/src/main/java/com/zx/hiru/ui/settings/SettingsActivity.kt`

**What**

- 增加 `RadioGroup`、`RadioButton`、`LinearLayout` 引用。
- `updateUiFromConfig()` 根据 `config.asrEngine` 勾选本地/在线。
- 本地模式隐藏在线参数区域，在线模式显示。
- `buildConfigFromUi()` 将当前选择写入 `RuntimeApiConfig(asrEngine = ...)`。
- `checkInput()` 本地模式不校验 ASR 在线字段；在线模式才校验。

**Why**

避免本地 ASR 被在线字段阻塞，也让用户可以根据准确率切换到在线 ASR。

**How**

- 新增字段：
  - `private lateinit var rgAsrEngine: RadioGroup`
  - `private lateinit var llAsrOnlineConfig: LinearLayout`
- `initViews()` 绑定 id，并设置 `setOnCheckedChangeListener` 调用 `updateAsrOnlineConfigVisibility()`。
- 新增方法：
  - `private fun currentAsrEngine(): String`
  - `private fun updateAsrOnlineConfigVisibility(engine: String)`
- `checkInput()` 中：
  - `val requiresOnlineAsr = currentAsrEngine() == "online"`
  - 只有 online 时才检查 ASR 字段。

### 5. 本地模式下配置完整性不要求在线 ASR 参数

#### 文件：`app/src/main/java/com/zx/hiru/config/RuntimeApiConfig.kt`

**What**

- 修改 `isComplete()`，根据 `asrEngine` 区分校验逻辑。

**Why**

本地 Vosk 不需要火山 ASR 参数。当前逻辑会误判配置不完整，影响默认监听体验。

**How**

- 保留 AI 和 TTS 必填。
- 如果 `asrEngine == "online"`，校验 ASR 在线参数。
- 如果 `asrEngine == "local"`，不校验 ASR 在线参数。
- 对未知 `asrEngine` 返回 false。

### 6. 设置保存后 reload ASR 引擎

#### 文件：`app/src/main/java/com/zx/hiru/ui/main/MainViewModel.kt`

**What**

- `onConfigUpdated()` 中除更新 `needsConfig=false` 外，调用一个 ASR reload 能力，然后再 startListening。

#### 文件：`app/src/main/java/com/zx/hiru/data/service/AsrService.kt`

**What**

- 增加 `fun reload()`。

#### 文件：`app/src/main/java/com/zx/hiru/data/service/impl/AsrServiceImpl.kt`

**What**

- 实现 `reload()`，内部调用 `hybridAsr.reload()`。

**Why**

设置页切换本地/在线后，不 reload 会导致当前已初始化 ASR 引擎不切换。

**How**

- `AsrService` 增加接口方法。
- `AsrServiceImpl.reload()` 调用 `hybridAsr.reload()`。
- `MainViewModel.onConfigUpdated()` 调用 `asrService.reload()` 后再 `startListening()`。

### 7. 声纹锁能力设计：先做接口与占位，不默认强依赖

#### 推荐方案

本阶段不直接实现真正声纹识别模型，因为当前项目没有声纹 SDK/模型，Vosk ASR 本身不是说话人验证工具。先预留清晰接口和策略，后续可接入：

- 本地声纹模型，例如基于 TFLite 的 speaker embedding 模型。
- 在线声纹验证 API。
- 后端声纹注册与验证服务。

#### 新接口建议（后续执行时可作为独立任务）

- 新增或预留在 `data/service` 层：`SpeakerVerifyService`
  - `enroll(samplePathOrPcm)` 注册用户声音。
  - `verify(samplePcm): Boolean` 验证是否本人。
- 在 ASR 最终结果进入 `processUserInput()` 前做验证：
  - 若通过，继续 AI。
  - 若失败，忽略并继续监听。

#### 当前阶段可做的“轻量声纹锁替代”

- 先实现“唤醒词门控”：只有识别文本包含配置的唤醒词（例如“小日”“Hiru”）才进入 AI。
- 这是文本门控，不是真声纹，但落地成本低、能减少误触发。
- 可加入 `RuntimeApiConfig` 字段：`wakeWords` 或先写常量。

#### Decision

本计划实施阶段只做：

1. ASR 准确率和稳定性优化。
2. 设置页本地/在线切换。
3. 为声纹锁说明扩展方案，不默认引入新 SDK。

如用户明确要求“必须声纹锁”，再单独规划引入模型/SDK和录音样本管理。

## Assumptions & Decisions

1. 默认 ASR 引擎保持 `local`，符合当前用户“本地 ASR”的方向。
2. 默认打开 App 后继续自动监听，但要受权限、配置完整性、TTS 播放状态保护。
3. 不替换 Vosk 大模型作为第一阶段方案，因为会显著增加 APK 体积和内存，尤其对手表设备不友好。
4. 不直接实现真正声纹锁，因为当前项目没有说话人识别依赖。先给出可扩展设计；可先用唤醒词门控降低误识别。
5. 不改 `targetSdk = 28`，因为当前 `app/build.gradle.kts` 注释明确手表必须保留 28。
6. 不删除 `androidResources.noCompress` 和 JNA AAR/exclude 配置，它们是 Vosk 正常运行的必要修复。

## Verification steps

### 静态检查

1. Android Studio Sync 成功。
2. 确认新增 XML id 在 `SettingsActivity.kt` 中可解析。
3. 确认 `AsrService` 增加方法后所有实现类编译通过。

### 构建验证

```bash
./gradlew :app:assembleDebug
```

如终端 JDK 环境不满足，则在 Android Studio 使用 JDK 17 构建。

### 功能验证

1. 首次打开 App：
   - 有录音权限时自动进入监听状态。
   - 无录音权限时申请权限，授权后自动监听。

2. 本地 Vosk 模式：
   - 不填写在线 ASR 参数也不应阻止进入 App。
   - 设置页 ASR 在线参数区域应隐藏或标记为在线模式专用。
   - 说话后识别文本进入 AI。
   - AI/TTS 播放期间不应继续识别麦克风。
   - TTS 播放完成后自动恢复监听。

3. 在线 ASR 模式：
   - 设置页选择在线 ASR 后，在线参数必填。
   - 保存后应 reload ASR 引擎。
   - 再次监听走火山 ASR。

4. 准确率验证：
   - 测试常见短句：你好、陪我聊天、你是谁、停止、再见。
   - 测试 TTS 播放时是否被 ASR 回录。
   - 测试连续三轮对话是否出现 Already listening 或重复触发。

5. 回归验证：
   - Live2D 动作仍在 `ChatState.Responding` 后触发。
   - BLE 振动联动仍在 AI 回复后触发。
   - 设置页保存后能返回主界面并继续监听。
