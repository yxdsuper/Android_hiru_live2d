plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.zx.hiru"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.zx.hiru"
        minSdk = 26
        targetSdk = 28 // 手表必须保留28，不能改！
        versionCode = 1
        versionName = "1.0"

        // 关键：开启 MultiDex，防止 32 位手表方法数超限闪退
        multiDexEnabled = true

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // 不限制 abiFilters，让所有架构都打进去
        // CD12Max 可能运行 32 位 Android 系统，需要 armeabi-v7a
        // Live2D 只有 arm64-v8a，需要 arm64-v8a
        // 两者都包含才能确保兼容
    }

    // 👇👇👇 关键：关闭Lint报错，让你可以打包
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    splits {
        abi {
            isEnable = false
        }
    }


    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
        viewBinding = true
    }
    androidResources {
        noCompress += listOf("fst", "mdl", "conf", "ark", "mat", "arpa", "txt", "ivector", "bin", "map", "int", "raw")
    }
    testOptions {
        unitTests.all { it.useJUnitPlatform() }
    }
}

dependencies {

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.cardview)

    // Koin - 依赖注入
    implementation("io.insert-koin:koin-android:3.5.3")
    implementation("io.insert-koin:koin-androidx-compose:3.5.3")

    // ViewModel
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.7.0")

    // Flow
    implementation("androidx.lifecycle:lifecycle-livedata-ktx:2.7.0")

    // LiveKit RTC SDK
    implementation(libs.livekit.android)

    // Silero VAD（ONNX Runtime 本地推理，区分人声/噪音）
    implementation(libs.onnxruntime.android)

    // 测试
    testImplementation(libs.junit)
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.1")
    testImplementation("io.mockk:mockk:1.13.9")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.0")
    testImplementation("app.cash.turbine:turbine:1.0.0")

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    implementation(project(":live2d"))
    implementation(fileTree(mapOf("dir" to "../live2d/libs", "include" to listOf("*.aar"))))
    // 离线 ASR - Vosk 中文模型，无需联网，无调用费用（默认使用）
    // 必须使用 AAR 版 JNA，否则运行时会缺少 libjnidispatch.so
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    implementation("com.alphacephei:vosk-android:0.3.45") {
        exclude(group = "net.java.dev.jna", module = "jna")
    }
    // 在线 ASR - 火山引擎（备选方案，可在设置页切换）
    implementation("com.bytedance.speechengine:speechengine_tob:0.0.14")
    // MultiDex - 32位手表必须，防止方法数超65535闪退
    implementation("androidx.multidex:multidex:2.0.1")
// Net  okhttp:4.9.1为默认依赖的网络库版本，若有其它版本需要，可引用相应okhttp版本
//    implementation("com.squareup.okhttp3:okhttp:4.9.1")
}

tasks.withType<Test> {
    useJUnitPlatform()
}