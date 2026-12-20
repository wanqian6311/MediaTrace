plugins {
    id("com.android.application")
}

android {
    namespace = "com.mediatrace.mobile"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.mediatrace.mobile"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.18"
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
}

// 纯 Android 框架 API 实现，不依赖 AndroidX 或其它第三方库。
dependencies {
}
