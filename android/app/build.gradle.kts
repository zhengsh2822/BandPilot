import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 可选签名配置：优先读取 android/keystore.properties，其次读取环境变量。
// 两者都没有时回退 debug 签名，保证源码 clone 后仍可直接构建测试包。
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

fun signingValue(property: String, env: String): String? =
    keystoreProperties.getProperty(property)?.takeIf { it.isNotBlank() }
        ?: System.getenv(env)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("storeFile", "BANDPILOT_STORE_FILE")?.let { rootProject.file(it) }
val releaseStorePassword = signingValue("storePassword", "BANDPILOT_STORE_PASSWORD")
val releaseKeyAlias = signingValue("keyAlias", "BANDPILOT_KEY_ALIAS")
val releaseKeyPassword = signingValue("keyPassword", "BANDPILOT_KEY_PASSWORD")
val canSignRelease = releaseStoreFile?.exists() == true &&
    releaseStorePassword != null && releaseKeyAlias != null && releaseKeyPassword != null
val preferDomesticMirrors = System.getenv("CI").isNullOrBlank()

android {
    namespace = "io.bandpilot.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.bandpilot.app.custom"
        minSdk = 29
        targetSdk = 35
        versionCode = 10
        versionName = "1.2.5"
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        if (canSignRelease) {
            create("releaseLocal") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (canSignRelease)
                signingConfigs.getByName("releaseLocal")
            else
                signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    packaging {
        resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.kotlin_module")
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Robolectric 运行时要从仓库拉 android-all jar；国内本机走镜像，CI 走 Maven Central。
            it.systemProperty(
                "robolectric.dependency.repo.url",
                if (preferDomesticMirrors) "https://maven.aliyun.com/repository/public"
                else "https://repo1.maven.org/maven2",
            )
            it.systemProperty("robolectric.dependency.repo.id", if (preferDomesticMirrors) "aliyun" else "mavenCentral")
            it.maxHeapSize = "2g"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeVersion = "1.8.3"

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Jetpack Compose（与参考项目 qinglong_app_Android 同版本组合）
    implementation("androidx.compose.ui:ui:$composeVersion")
    implementation("androidx.compose.ui:ui-graphics:$composeVersion")
    implementation("androidx.compose.ui:ui-tooling-preview:$composeVersion")
    implementation("androidx.compose.foundation:foundation:$composeVersion")
    implementation("androidx.compose.animation:animation:$composeVersion")
    implementation("androidx.compose.material3:material3:1.3.2")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")

    // Shizuku（ADB 调试授权）：本地打包 AAR，离线构建可用
    implementation(files("libs/api-13.1.5.aar", "libs/provider-13.1.5.aar", "libs/aidl-13.1.5.aar", "libs/shared-13.1.5.aar"))

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.compose.ui:ui-test-junit4:$composeVersion")
    debugImplementation("androidx.compose.ui:ui-test-manifest:$composeVersion")
}
