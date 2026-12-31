plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.pumpkinlabs.pulp"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "dev.pumpkinlabs.pulp"
        minSdk = 24
        targetSdk = 37
        versionCode = 10
        versionName = "2.0.0-slice1"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        val keyStoreFile = System.getenv("PULP_KEYSTORE_FILE")
        if (!keyStoreFile.isNullOrBlank() && file(keyStoreFile).exists()) {
            create("release") {
                storeFile = file(keyStoreFile)
                storePassword = System.getenv("PULP_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("PULP_KEY_ALIAS")
                keyPassword = System.getenv("PULP_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Release signing is injected from CI secrets / environment when available.
            // Without credentials the release APK is intentionally unsigned.
            signingConfig = signingConfigs.findByName("release")
        }
    }

    val bundleOnly = providers.gradleProperty("pulp.bundle").isPresent
    splits {
        abi {
            // AGP 9 cannot emit shrunk resources for ABI splits and an app bundle in one
            // invocation; the bundle build passes -Ppulp.bundle and builds without splits.
            isEnable = !bundleOnly
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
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
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/*.kotlin_module",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
            )
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:data"))
    implementation(project(":core:pdf"))
    implementation(project(":core:rust"))
    implementation(project(":core:ui"))
    implementation(project(":feature:library"))
    implementation(project(":feature:reader"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
