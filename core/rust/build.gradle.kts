plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.pumpkinlabs.pulp.core.rust"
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
    api("net.java.dev.jna:jna:5.13.0@aar")
    testImplementation(libs.junit)
}
