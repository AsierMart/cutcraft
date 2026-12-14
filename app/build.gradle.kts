import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

val admobPropsFile = rootProject.file("admob.properties")
val admobProps = Properties().apply {
    if (admobPropsFile.exists()) {
        admobPropsFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.cutcraft"
    compileSdk = 36
    buildToolsVersion = "34.0.0"

    defaultConfig {
        applicationId = "com.asiermart.cutcraft"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "1.0.2"

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        create("release") {
            val storeFileName = keystoreProps.getProperty("storeFile")
            if (!storeFileName.isNullOrBlank()) {
                storeFile = rootProject.file(storeFileName)
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            // Official Google AdMob test IDs in Debug builds
            manifestPlaceholders["admobAppId"] = "ca-app-pub-3940256099942544~3347511713"
            buildConfigField(
                "String",
                "ADMOB_BANNER_AD_UNIT_ID",
                "\"ca-app-pub-3940256099942544/6300978111\""
            )
            buildConfigField(
                "String",
                "ADMOB_INTERSTITIAL_AD_UNIT_ID",
                "\"ca-app-pub-3940256099942544/1033173712\""
            )
            buildConfigField(
                "String",
                "ADMOB_REWARDED_AD_UNIT_ID",
                "\"ca-app-pub-3940256099942544/5224354917\""
            )
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (!keystoreProps.getProperty("storeFile").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Supply your production AdMob IDs in rootProject/admob.properties before uploading to Play Store
            val prodAppId = admobProps.getProperty(
                "ADMOB_APP_ID",
                "ca-app-pub-3940256099942544~3347511713"
            )
            val prodBannerId = admobProps.getProperty(
                "ADMOB_BANNER_AD_UNIT_ID",
                "ca-app-pub-3940256099942544/6300978111"
            )
            val prodInterstitialId = admobProps.getProperty(
                "ADMOB_INTERSTITIAL_AD_UNIT_ID",
                "ca-app-pub-3940256099942544/1033173712"
            )
            val prodRewardedId = admobProps.getProperty(
                "ADMOB_REWARDED_AD_UNIT_ID",
                "ca-app-pub-3940256099942544/5224354917"
            )
            manifestPlaceholders["admobAppId"] = prodAppId
            buildConfigField(
                "String",
                "ADMOB_BANNER_AD_UNIT_ID",
                "\"$prodBannerId\""
            )
            buildConfigField(
                "String",
                "ADMOB_INTERSTITIAL_AD_UNIT_ID",
                "\"$prodInterstitialId\""
            )
            buildConfigField(
                "String",
                "ADMOB_REWARDED_AD_UNIT_ID",
                "\"$prodRewardedId\""
            )
            ndk {
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
        }
    }

    bundle {
        abi { enableSplit = true }
        density { enableSplit = true }
        language { enableSplit = true }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        noCompress += listOf("onnx", "tflite", "task")
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.exifinterface)

    // 100% offline on-device AI segmentation (MobileSAM via ONNX Runtime)
    implementation(libs.onnxruntime.android)

    // Hybrid monetization: Google Play Billing (one-time Pro unlock) & AdMob (Rewarded 24h free pass)
    implementation(libs.play.billing.ktx)
    implementation(libs.play.services.ads)

    testImplementation(libs.junit)
    testImplementation(libs.onnxruntime.jvm)

    debugImplementation(libs.androidx.ui.tooling)
}
