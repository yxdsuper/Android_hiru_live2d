# Hiru - AI Virtual Companion

## Project Overview

Hiru is an Android AI virtual companion application based on Live2D and large language models. It supports voice conversation and emotional interaction with a virtual character.

Key features:
- Interactive Live2D virtual character with touch interaction and animation playback
- Complete voice conversation flow: ASR → AI Chat → TTS
- Emotional interaction: AI responses include emotion tags that trigger different Live2D animations and expressions
- Conversation memory: AI remembers past interactions with the user
- Continuous conversation: Automatic voice recognition, no manual triggering needed

## Tech Stack

- **Architecture**: MVVM + Clean Architecture
- **UI**: Jetpack Compose + ViewBinding
- **Dependency Injection**: Koin
- **Network**: OkHttp + Kotlin Serialization
- **Live2D**: Native Live2D SDK for Android
- **Voice Engine**: ByteDance Volcengine Speech Engine
- **AI Chat**: OpenAI-compatible API interface

## Project Structure

```
├── app/                    # Main application module
│   ├── src/main/
│   │   ├── java/com/example/hiru/
│   │   │   ├── ui/         # UI layer (Activity, ViewModel)
│   │   │   ├── domain/     # Business logic layer (UseCase, Model)
│   │   │   ├── data/       # Data layer (Repository, Service)
│   │   │   ├── ai/         # AI chat client
│   │   │   └── tts/        # Voice processing
├── live2d/                 # Live2D rendering module
├── gradle/                 # Gradle wrapper files
└── docs/                   # Documentation
```

## Development Conventions

1. **Language**: All code is written in Kotlin
2. **Naming**: Follow standard Android/Kotlin naming conventions
   - Classes: PascalCase
   - Functions/variables: camelCase
   - Constants: UPPER_SNAKE_CASE
3. **Architecture**: Follow Clean Architecture boundaries
   - Domain layer depends on no other layers
   - Data layer implements domain interfaces
   - UI layer depends on domain layer
4. **Compose**: Use Material3 design components
5. **Comments**: Add comments for complex business logic, keep it concise

## Build & Run

### Requirements
- Android Studio Arctic Fox or newer
- JDK 17+
- Android SDK API 34
- Gradle 8.0+

### Build steps
1. Sync Gradle dependencies in Android Studio
2. Click "Run" to build and install to connected device
3. Or build from command line: `./gradlew assembleDebug`

### Configuration
On first launch, configure the following in the app settings:
1. AI service API endpoint and key (supports OpenAI-compatible APIs)
2. Volcengine speech service AppID and Token

## Common Tasks for AI Agents

When working on this project:
1. **New features**: Respect the existing architecture - add use cases to domain, implement in data, update UI layer
2. **Bug fixes**: Check layer boundaries first, reproduce before fixing
3. **UI changes**: Follow existing Compose patterns and Material3 design
4. **Dependency updates**: Update versions in `gradle.properties` and test thoroughly
