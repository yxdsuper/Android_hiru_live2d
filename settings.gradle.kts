pluginManagement {
    repositories {
        // 阿里云镜像 - 优先使用
        maven { setUrl("https://maven.aliyun.com/repository/gradle-plugin") }
        maven { setUrl("https://maven.aliyun.com/repository/google") }
        maven { setUrl("https://maven.aliyun.com/repository/public") }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
        maven { setUrl("https://artifact.bytedance.com/repository/Volcengine/") }
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // 阿里云镜像 - 优先使用
        maven { setUrl("https://maven.aliyun.com/repository/google") }
        maven { setUrl("https://maven.aliyun.com/repository/public") }
        maven { setUrl("https://maven.aliyun.com/repository/central") }
        google()
        mavenCentral()
        maven { setUrl("https://artifact.bytedance.com/repository/Volcengine/") }
        // JitPack（LiveKit 依赖的 audioswitch 等托管于此）
        maven { setUrl("https://jitpack.io") }
    }
}

rootProject.name = "Hiru"
include(":app")
include(":toy-app")
include(":live2d")
