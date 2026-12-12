plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.riba2534.skycoaster"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.riba2534.skycoaster"
        minSdk = 35
        targetSdk = 35
        versionCode = 20000
        versionName = "2.0.0"

        ndk { abiFilters.add("arm64-v8a") }
    }

    buildTypes {
        debug {
            val inspect = providers.gradleProperty("inspectPitch").orNull?.toInt() ?: 0
            require(inspect in 0..60)
            buildConfigField("int", "INSPECT_PITCH", inspect.toString())
            val reference = providers.gradleProperty("referenceTrim").orNull == "true"
            val allSectors = providers.gradleProperty("allSectors").orNull == "true"
            buildConfigField("boolean", "REFERENCE_TRIM", reference.toString())
            buildConfigField("boolean", "ALL_SECTORS", allSectors.toString())
        }
        release {
            buildConfigField("int", "INSPECT_PITCH", "0")
            buildConfigField("boolean", "REFERENCE_TRIM", "false")
            buildConfigField("boolean", "ALL_SECTORS", "false")
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        // SoundPool opens uncompressed samples by file descriptor.
        noCompress += listOf("wav")
    }
}

dependencies {
    implementation(platform(libs.spatial.bom))
    implementation(libs.spatial.core)
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.design)
    implementation(libs.spatial.ui.tracking)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.compose)
    testImplementation(libs.junit)
}

configurations.all {
    resolutionStrategy {
        exclude("androidx.compose.ui", "ui")
        exclude("androidx.compose.ui", "ui-graphics")
        exclude("androidx.compose.ui", "ui-text")
        exclude("androidx.compose.foundation", "foundation")
    }
}
