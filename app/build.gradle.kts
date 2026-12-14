import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 正式版的版本号和签名密钥由 GitHub Actions 通过环境变量传进来（见 .github/workflows/release.yml）。
// 本机直接编译时这些变量都没有：版本号是 0.0.0-dev，用调试密钥签名，不参与自动更新。
val releaseKeystore: String? = System.getenv("QUJING_KEYSTORE")

android {
    namespace = "app.qujing"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.qujing"
        minSdk = 29          // Android 10：存相册不需要申请存储权限
        targetSdk = 36
        versionCode = (System.getenv("QUJING_VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("QUJING_VERSION_NAME") ?: "0.0.0-dev"
    }

    signingConfigs {
        releaseKeystore?.let { path ->
            create("release") {
                storeFile = file(path)
                storePassword = System.getenv("QUJING_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("QUJING_KEY_ALIAS")
                keyPassword = System.getenv("QUJING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // 有固定密钥就用它；没有（本机编译）就退回调试密钥，至少能装
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":engine"))

    implementation(platform("androidx.compose:compose-bom:2025.08.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
