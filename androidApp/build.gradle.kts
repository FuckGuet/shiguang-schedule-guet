import com.android.build.api.variant.FilterConfiguration

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.koin.compiler)
}

kotlin {
    jvmToolchain(25)
}

android {
    namespace = "com.xingheyuzhuan.shiguangschedule"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.guet.shiguangschedule"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        // guet.57：原生接入桂电智慧课堂（我的课程/全校今日/历史回放、Media3多机位播放、AI语音全文与课件PPT，不含教室点播）。
        versionCode = 92
        versionName = "2.2.0-guet.57"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // 正式发布签名：keystore 与口令只从用户级 gradle.properties 或环境变量读取，绝不入库。
    // 缺失时回退 debug 签名并告警，便于其他开发者本地编译；CI 仍通过 -Pandroid.injected.signing.* 注入。
    fun releaseSigningValue(name: String): String? =
        (findProperty(name) as String?)?.takeIf { it.isNotBlank() } ?: System.getenv(name)?.takeIf { it.isNotBlank() }
    val releaseStoreFile = releaseSigningValue("GUET_RELEASE_STORE_FILE")?.let(::file)?.takeIf { it.isFile }
    val releaseStorePassword = releaseSigningValue("GUET_RELEASE_STORE_PASSWORD")
    val releaseKeyAlias = releaseSigningValue("GUET_RELEASE_KEY_ALIAS")
    val releaseKeyPassword = releaseSigningValue("GUET_RELEASE_KEY_PASSWORD")
    val hasReleaseSigning = releaseStoreFile != null && releaseStorePassword != null &&
        releaseKeyAlias != null && releaseKeyPassword != null
    if (hasReleaseSigning) {
        signingConfigs {
            create("guetRelease") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    } else {
        logger.warn("WARNING: 未配置 GUET_RELEASE_* 正式签名，release 将回退 debug 签名，切勿用于发布！")
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName(if (hasReleaseSigning) "guetRelease" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_25
        targetCompatibility = JavaVersion.VERSION_25
    }

    splits {
        abi {
            isEnable = false // One all-supported-ABI APK; never output per-ABI releases.
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        generateLocaleConfig = true
        localeFilters += listOf("zh", "zh-rCN", "zh-rTW", "en")
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.core.remoteviews)
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.animation)
    implementation(libs.androidx.datastore.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.datetime)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.core)
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.workmanager)
    implementation(libs.koin.compose)
    implementation(libs.koin.compose.viewmodel)
    implementation(libs.koin.annotations)
    // GUET 专版：验证码 OCR（Tesseract 4.x，模型见 src/main/assets/tessdata/eng.traineddata）
    // 注意：必须依赖"单模块"坐标；聚合坐标 com.github.adaptech-cz:tesseract4android 会同时
    // 拉入 -openmp 模块，导致 libjpeg.so 等同名原生库重复而合并失败。
    implementation("com.github.adaptech-cz.tesseract4android:tesseract4android:4.7.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    testImplementation("junit:junit:4.13.2")
    debugImplementation(libs.compose.ui.tooling)
}

androidComponents {
    onVariants { variant ->
        val buildType = variant.buildType ?: ""
        val versionName = android.defaultConfig.versionName ?: ""

        variant.outputs.forEach { output ->
            val abiFilter = output.filters.find {
                it.filterType == FilterConfiguration.FilterType.ABI
            }?.identifier ?: "universal"

            // 动态设置输出的 APK 文件名
            output.outputFileName.set("shiguangschedule-v${versionName}-android-${abiFilter}-${buildType}.apk")
        }
    }
}
