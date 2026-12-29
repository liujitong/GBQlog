import java.io.File
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 发布签名从仓库外读取，不把 keystore/密码写进源码：
// 1) 环境变量 GBQLOG_ANDROID_KEYSTORE_PROPERTIES 指向 properties 文件；或
// 2) android/keystore.properties（已 gitignore）；或
// 3) android/app/keystore.properties；都没有时 release 产出未签名包。
val keystorePropsFile: File? = run {
    val candidates = listOfNotNull(
        System.getenv("GBQLOG_ANDROID_KEYSTORE_PROPERTIES")?.takeIf { it.isNotBlank() }?.let(::file),
        rootProject.file("keystore.properties"),
        file("keystore.properties")
    )
    candidates.firstOrNull { it.exists() }
}
val keystoreProps = Properties().apply {
    if (keystorePropsFile != null) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}
val hasReleaseKeystore = keystorePropsFile != null && !keystoreProps.getProperty("storeFile").isNullOrBlank()

android {
    namespace = "xyz.mlxkj.gbqlog.admin"
    compileSdk = 37

    defaultConfig {
        applicationId = "xyz.mlxkj.gbqlog.admin"
        minSdk = 24
        targetSdk = 37
        versionCode = 18003
        versionName = "1.80.3"
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                // storeFile 可能是相对 properties 文件的路径，不能用 project.file()（它会按 app 模块目录解析）
                val rawStore = keystoreProps.getProperty("storeFile").trim()
                val store = File(rawStore)
                storeFile = if (store.isAbsolute) store else (keystorePropsFile?.parentFile ?: rootProject.projectDir).resolve(rawStore)
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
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

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui:1.10.4")
    implementation("androidx.compose.ui:ui-tooling-preview:1.10.4")
    implementation("androidx.compose.foundation:foundation:1.10.4")
    implementation("androidx.compose.material3:material3:1.4.0")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.code.gson:gson:2.11.0")
    debugImplementation("androidx.compose.ui:ui-tooling:1.10.4")
    testImplementation("junit:junit:4.13.2")
}