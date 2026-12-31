import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktlint)
}

// 署名情報は環境変数か、Git 管理外の keystore.properties から読む。
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}

fun signingValue(env: String, key: String): String? =
    System.getenv(env)?.takeIf { it.isNotEmpty() } ?: keystoreProperties.getProperty(key)

val releaseStoreFile = signingValue("MOZU_KEYSTORE_FILE", "storeFile")

android {
    namespace = "dev.mozu.android"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "dev.mozu.android"
        minSdk = 28
        // 37 では LAN 内のサーバーへの接続に実行時の権限が要る可能性があるため、据え置く
        targetSdk = 36
        versionCode = 1
        versionName = "2026.12.31"

        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile)
                storePassword = signingValue("MOZU_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = signingValue("MOZU_KEY_ALIAS", "keyAlias")
                keyPassword = signingValue("MOZU_KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // 鍵がない環境では未署名 APK になる
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

// 同梱の AAR は proguard.txt が壊れていて R8 が読めないため、除いてから使う。
val sherpaOnnxAar = tasks.register<Zip>("sherpaOnnxAar") {
    from(zipTree("libs/sherpa-onnx.aar")) { exclude("proguard.txt") }
    archiveFileName = "sherpa-onnx.aar"
    destinationDirectory = layout.buildDirectory.dir("sherpa-onnx")
}

dependencies {
    implementation(files(sherpaOnnxAar))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.core.ktx)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
}
