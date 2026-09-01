import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.example.deepchat"
    compileSdk = 35
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "com.example.deepchat"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        // 只编模拟器的 x86_64：编译快、APK 小。上真机时加 "arm64-v8a"
        ndk {
            abiFilters += listOf("x86_64")
        }

        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_shared")
            }
        }

        // App 出厂零 Key：不往包里埋任何密钥（拆包也拿不到）。钥匙只有一条路——
        // 用户在设置里手输，存本机 SharedPreferences。上生产环境再进一步：
        // App 只连自己的后端代理，由服务器保管 Key 调大模型接口
    }

    // JNI/C++ 层：cpp/CMakeLists.txt 负责编 llama.cpp 和我们的桥
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildTypes {
        release {
            // R8 混淆+裁剪：类名打乱、无用代码剔除。反射链路的 keep 规则见 proguard-rules.pro
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 本地验证直装用 debug 签名；正式上架前换正式 keystore
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Compose 界面：BOM 统一管理版本，所以下面的 Compose 库不用写版本号
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // 网络：Retrofit 负责"声明接口长什么样"，OkHttp 负责真正发请求
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // 本地存储：DataStore 存聊天记录（Kotlin 官方推荐，替代 SharedPreferences 存结构化数据）
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // JVM 单元测试：纯逻辑（估算/格式化）不起模拟器就能验
    testImplementation("junit:junit:4.13.2")

    // 泄漏哨兵：只在调试包生效，泄漏发生时自动抓堆转弹通知；发布包零开销
    debugImplementation("com.squareup.leakcanary:leakcanary-android:2.14")
}
