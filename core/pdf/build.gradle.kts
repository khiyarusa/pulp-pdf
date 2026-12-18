plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.pumpkinlabs.pulp.core.pdf"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        buildConfig = false
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    api(project(":core:common"))
    api(libs.pdfium)
    api(libs.pdfbox.android)
    api(libs.tesseract4android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}
