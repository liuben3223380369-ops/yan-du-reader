plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.yuanbao.reader"
    // Android 16 (API 36)：targetSdk 36 起系统禁用 edge-to-edge opt-out，
    // 且大屏忽略方向/尺寸限制，必须靠自适应布局而非写死尺寸。
    compileSdk = 36

    defaultConfig {
        applicationId = "com.yuanbao.reader"
        minSdk = 26
        targetSdk = 36
        versionCode = 24
        versionName = "5.1.0"
    }

    signingConfigs {
        // v4.0：CI 提供 secrets 时使用使用者自己的正式私钥；否则回退演示签名。
        // 正式私钥不入库、不写死，只通过环境变量指向 runner 上临时解码的文件。
        create("appRelease") {
            val official = System.getenv("YANDU_KEYSTORE")?.let { file(it) }
            if (official != null && official.exists()) {
                storeFile = official
                storePassword = System.getenv("YANDU_STORE_PASSWORD") ?: ""
                keyAlias = System.getenv("YANDU_KEY_ALIAS") ?: "yandu"
                keyPassword = System.getenv("YANDU_KEY_PASSWORD") ?: ""
            } else {
                storeFile = file("release.jks")
                storePassword = "yandu2026"
                keyAlias = "yandu"
                keyPassword = "yandu2026"
            }
        }
    }

    buildFeatures { compose = true; buildConfig = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.10" }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES",
            "META-INF/LICENSE", "META-INF/LICENSE.txt", "META-INF/NOTICE", "META-INF/NOTICE.txt"
        )
    }

    buildTypes {
        debug { isMinifyEnabled = false }
        release {
            // v3.0 起开启 R8；proguard-rules.pro 显式保留 Rhino / Compose / OkHttp 反射路径。
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("appRelease")
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.02.00"))
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    // 折叠屏真实铰链姿态（FoldingFeature），替代宽度阈值近似
    implementation("androidx.window:window:1.2.0")
    implementation("androidx.window:window-core:1.2.0")
    // 后台听书的媒体会话与耳机线控
    implementation("androidx.media:media:1.7.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // 完整 JS 沙箱：纯 Java、无 native，MPL-2.0（仅依赖调用，不修改其源码）
    implementation("org.mozilla:rhino:1.7.14")
    // v4.5：真 DOM 选择器底座（MIT，纯 Java）。替换正则级 CSS 近似实现，失败自动降级。
    implementation("org.jsoup:jsoup:1.17.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
    // Android 仪器测试（CI 编译验证，真机执行需 Firebase Test Lab 或本地设备）
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test:runner:1.5.2")
    // BOM 只作用于 implementation 配置，测试配置需显式锁定版本（BOM 2024.02.00 → ui 1.6.1）
    androidTestImplementation("androidx.compose.ui:ui-test-junit4:1.6.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.6.1")
}
