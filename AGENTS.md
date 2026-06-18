# Hiru - AI Virtual Companion

## Project Overview

Hiru is an Android AI virtual companion project based on Live2D, ASR, TTS, BLE hardware interaction, and large language models. It includes the main Android app, a BLE toy-device simulator app, a Live2D rendering module, a GoFrame v2 backend, and a Vue admin dashboard.

Key features:
- Interactive Live2D virtual character with touch interaction and animation playback
- Complete voice conversation flow: ASR → AI Chat → TTS
- Offline ASR support via Vosk model and online ASR/TTS support via ByteDance Volcengine Speech Engine
- Emotional interaction: AI responses include emotion/action tags that trigger Live2D motions and expressions
- Conversation memory: AI remembers past interactions with the user
- Continuous conversation: automatic voice recognition restarts after TTS playback
- BLE hardware interaction: app can connect to toy-device protocol and trigger vibration/status exchange
- Admin backend and dashboard for users, conversations, characters, and statistics

## Tech Stack

### Android
- **Architecture**: MVVM + Clean Architecture
- **Language**: Kotlin
- **UI**: XML ViewBinding + partial Jetpack Compose dependencies
- **Dependency Injection**: Koin
- **Network**: OkHttp + Kotlin Serialization
- **Live2D**: Native Live2D SDK for Android via `:live2d`
- **ASR**: Vosk offline ASR + Volcengine online ASR
- **TTS**: ByteDance Volcengine Speech Engine
- **BLE**: Android Bluetooth LE APIs
- **MultiDex**: enabled for 32-bit watch/device compatibility

### Backend
- **Framework**: GoFrame v2
- **Language**: Go
- **Architecture**: `api` → `controller` → `service` interface → `logic` implementation
- **Database**: SQLite
- **DAO**: generated GoFrame DAO/DO/entity models

### Admin Frontend
- **Framework**: Vue 3 + Vite
- **UI**: Element Plus
- **Package Manager**: Yarn only, do not use npm

## Project Structure

```
├── app/                         # Main Android Hiru app (package: com.zx.hiru)
│   ├── src/main/java/com/zx/hiru/
│   │   ├── ai/                  # AI chat client, request/response models, memory helpers
│   │   ├── ble/                 # BLE client protocol, parser, manager, repository
│   │   ├── cache/               # Local key-value cache helpers
│   │   ├── config/              # Runtime config and AppConfig access
│   │   ├── data/                # Repository and service interfaces/implementations
│   │   ├── di/                  # Koin module definitions
│   │   ├── domain/              # Clean Architecture models and use cases
│   │   ├── tts/                 # ASR/TTS managers, Vosk local ASR, Volcengine TTS
│   │   ├── ui/                  # Main/settings ViewModels and screens
│   │   ├── util/                # Shared utilities
│   │   ├── HiruApplication.kt   # App startup: MultiDex, cache, Koin, AppConfig
│   │   └── MainActivity.kt      # Main Live2D/activity entry
│   ├── src/main/assets/
│   │   └── vosk-model-small-cn-0.22/ # Vosk offline Chinese ASR model assets
│   └── build.gradle.kts
│
├── toy-app/                     # BLE toy-device simulator Android app (package: com.example.toycup)
│   ├── src/main/java/com/example/toycup/
│   │   ├── ble/                 # BLE GATT server, protocol parser, CRC
│   │   └── MainActivity.kt      # Simulator UI and sensor/status update logic
│   └── build.gradle.kts
│
├── live2d/                      # Live2D rendering/library module
│   ├── libs/                    # Live2D AAR dependencies
│   └── src/main/assets/         # Live2D model files
│
├── hiru-backend/                # GoFrame v2 backend
│   ├── api/                     # API Req/Res definitions by module/version
│   ├── internal/controller/     # Controllers: only adapt API to service calls
│   ├── internal/service/        # Interfaces and Register functions only
│   ├── internal/logic/          # Business implementations, register services in init()
│   ├── internal/dao/            # Generated DAO files
│   ├── internal/model/do/       # Generated DO objects for DB writes/queries
│   ├── internal/model/entity/   # Generated entity structs
│   ├── manifest/config/         # GoFrame config
│   └── resource/schema.sql      # SQLite schema and seed data
│
├── hiru-admin/                  # Vue 3 admin dashboard
│   ├── src/api/                 # API request modules
│   ├── src/router/              # Vue Router
│   ├── src/store/               # Store
│   ├── src/views/               # Admin pages
│   ├── src/App.vue
│   └── package.json
│
├── docs/                        # Design docs and BLE protocol docs
├── gradle/                      # Gradle wrapper/catalog files
├── settings.gradle.kts          # Includes :app, :toy-app, :live2d
└── AGENTS.md                    # Agent instructions
```

## Development Conventions

1. **Language**
   - Android code: Kotlin
   - Backend code: Go
   - Admin frontend: Vue/JavaScript

2. **Kotlin naming**
   - Classes: PascalCase
   - Functions/variables: camelCase
   - Constants: UPPER_SNAKE_CASE

3. **Architecture boundaries**
   - Domain layer depends on no data/UI implementations
   - Data layer implements domain-facing repository/service contracts
   - UI layer depends on domain use cases and service abstractions
   - Keep conversation flow in ViewModel/UseCase, not Activity

4. **Android main app flow**
   - `MainActivity` handles Live2D rendering, permissions, settings navigation, and collecting UI/chat states
   - `MainViewModel` owns ASR → ChatUseCase → TTS loop
   - `ChatUseCase` emits `ChatState.Thinking`, `ChatState.Responding`, `ChatState.Filtered`, or `ChatState.Error`
   - TTS starts from `MainViewModel.speak()` after `ChatState.Responding`
   - ASR restarts after TTS playback completes

5. **Assets and native libraries**
   - Vosk model must be placed under `app/src/main/assets/vosk-model-small-cn-0.22/`
   - Keep the model's `uuid`, `am`, `conf`, `graph`, and `ivector` files intact
   - Do not remove `androidResources.noCompress` model file extensions from `app/build.gradle.kts`
   - Keep AAR JNA dependency and exclude Vosk's transitive JNA jar to avoid duplicate classes

6. **GoFrame v2 backend rules**
   - Use GoFrame v2 structure: `api/v1` Req/Res → `controller` → `service` interface → `logic` implementation
   - `internal/service` must contain only interfaces, getter, and register functions
   - `internal/logic` contains concrete implementations and calls `service.RegisterXxx()` in `init()`
   - Use generated `dao` and `do` objects for DB operations; do not use `g.Map` for table writes
   - Do not manually set `created_at` / `updated_at` fields if database/GoFrame handles them
   - Use GoFrame soft delete behavior instead of manual `WhereNull(deleted_at)` unless explicitly required

7. **Admin frontend rules**
   - Use Yarn commands only (`yarn install`, `yarn build`)
   - Do not use npm for this project
   - Keep API response handling compatible with backend response format

8. **Comments**
   - Add concise comments only for non-obvious business logic
   - Avoid noisy comments for simple assignments or framework boilerplate

## Build & Run

### Requirements
- Android Studio Arctic Fox or newer
- JDK 17+
- Android SDK / compileSdk 36 currently used by Android modules
- Gradle 8+
- Go 1.22+ for backend
- Node.js + Yarn for admin frontend

### Android build
```bash
./gradlew :app:assembleDebug
./gradlew :toy-app:assembleDebug
```

### Backend build/run
```bash
cd hiru-backend
go build ./...
go run main.go
```

Default SQLite database path is under `hiru-backend/hiru.db` when started from the backend directory.

### Admin frontend build
```bash
cd hiru-admin
yarn install
yarn build
```

## Configuration

On first launch, configure in the Android app settings:
1. AI service API endpoint, API key, and model name
2. Volcengine TTS/ASR AppID and Token if online speech is used
3. ASR engine mode if switching between local Vosk and online ASR

Backend default admin account is initialized from `hiru-backend/resource/schema.sql`.

## Common Tasks for AI Agents

When working on this project:
1. **Android bug fixes**: inspect the full flow before changing isolated lines: Activity → ViewModel → UseCase → Repository/Service → Manager
2. **ASR/TTS bugs**: check `MainViewModel`, `AsrServiceImpl`, `HybridAsrManager`, `LocalAsrManager`, `TtsServiceImpl`, and `TtsManager`
3. **BLE bugs**: check both `app/ble` client code and `toy-app/ble` GATT server code
4. **Backend changes**: strictly follow GoFrame v2 layering and use generated DAO/DO/entity code
5. **Admin frontend changes**: use Yarn and keep Vue Router/store/API modules consistent
6. **Dependency updates**: update Gradle/Yarn/Go files carefully and verify builds
7. **Do not create new files** unless necessary; prefer editing existing files

<skills_system priority="1">

## Available Skills

<!-- SKILLS_TABLE_START -->
<usage>
When users ask you to perform tasks, check if any of the available skills below can help complete the task more effectively. Skills provide specialized capabilities and domain knowledge.

How to use skills:
- Invoke: `npx openskills read <skill-name>` (run in your shell)
  - For multiple: `npx openskills read skill-one,skill-two`
- The skill content will load with detailed instructions on how to complete the task
- Base directory provided in output for resolving bundled resources (references/, scripts/, assets/)

Usage notes:
- Only use skills listed in <available_skills> below
- Do not invoke a skill that is already loaded in your context
- Each skill invocation is stateless
</usage>

<available_skills>

<skill>
<name>kotlin-types-value-class</name>
<description>Use when writing or reviewing Kotlin type declarations to choose @JvmInline value class over data class where appropriate, including Compose stability implications.</description>
<location>project</location>
</skill>

<skill>
<name>goframe-v2</name>
<description>GoFrame development skill. TRIGGER when writing/modifying Go files, implementing services, creating APIs, or database operations. DO NOT TRIGGER for frontend/shell scripts.</description>
<location>global</location>
</skill>

<skill>
<name>karpathy-guidelines</name>
<description>Behavioral guidelines to reduce common LLM coding mistakes. Use when writing, reviewing, or refactoring code to avoid overcomplication, make surgical changes, surface assumptions, and define verifiable success criteria.</description>
<location>global</location>
</skill>

</available_skills>
<!-- SKILLS_TABLE_END -->

</skills_system>
