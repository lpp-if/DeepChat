import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// local.properties 是"本机私密配置"文件，已被 .gitignore 排除，不会上传 GitHub
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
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

        // API Key 从 local.properties 编译时注入 BuildConfig：打包进 App，但绝不进 Git
        buildConfigField(
            "String",
            "DEEPSEEK_API_KEY",
            "\"${localProps.getProperty("DEEPSEEK_API_KEY", "")}\""
        )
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
            isMinifyEnabled = false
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

    // 单元测试：纯逻辑（工具注册表、屏幕摘要）跑在电脑 JVM 上，秒级反馈
    testImplementation("junit:junit:4.13.2")
}
