plugins {
    id("com.android.application")
}

// 版本号统一来自仓库根目录 VERSION 文件（与 tools/build_apk.sh 保持一致）。
val appVersionName: String = rootProject.file("../VERSION").readText().trim()
val appVersionCode: Int = appVersionName.split(".").map { it.toInt() }
    .let { (major, minor, patch) -> major * 10000 + minor * 100 + patch }

android {
    namespace = "com.mediatrace.mobile"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.mediatrace.mobile"
        minSdk = 26
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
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
