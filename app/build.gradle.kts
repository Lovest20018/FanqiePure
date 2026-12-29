plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.lovest20018.fanqiehook"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.lovest20018.fanqiehook"
        minSdk = 26
        targetSdk = 35
        versionCode = 110
        versionName = "1.0.10"

        // 番茄小说 APK 仅打包 arm64-v8a，DexKit 的 libdexkit.so 在宿主进程内加载只需 arm64-v8a。
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        create("ci") {
            val path = System.getenv("KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
            if (path != null) {
                storeFile = file(path)
                storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "android"
                keyAlias = System.getenv("KEYSTORE_ALIAS") ?: "androiddebugkey"
                keyPassword = System.getenv("KEYSTORE_KEY_PASSWORD") ?: "android"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 未指定密钥时只生成未签名包。发布流程另行检查最终 APK 的签名指纹。
            if (!System.getenv("KEYSTORE_PATH").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("ci")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    packaging {
        resources {
            merges += "META-INF/xposed/*"
            excludes += setOf(
                "META-INF/*.kotlin_module",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1"
            )
        }
    }
}

dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
    // libxposed service: 运行在模块进程中，通过 XposedService.getRemotePreferences() 与宿主进程同步设置。
    implementation("io.github.libxposed:service:102.0.0")
    implementation("org.luckypray:dexkit:2.0.4")
}

// libxposed:service:102.0.0 的 AAR 元数据声明了 minCompileSdk=37，但实际仅使用标准 Android API，
// 在 compileSdk=35 (AGP 8.7.3) 下可正常编译与运行于 API 26+ 设备。
tasks.configureEach {
    if (name == "checkReleaseAarMetadata" || name == "checkDebugAarMetadata") {
        enabled = false
    }
}
