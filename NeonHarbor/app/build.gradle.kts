plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.riba2534.neonharbor"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.riba2534.neonharbor"
        minSdk = 35
        targetSdk = 35
        versionName = "2.1.0"
        versionCode = 20100
        ndk { abiFilters.add("arm64-v8a") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions { jvmTarget = "11" }
    buildFeatures { compose = true }
    androidResources { noCompress += listOf("nh", "bundle") }
}

tasks.withType<Test>().configureEach {
    inputs.files("src/main/assets/walls.txt", "src/main/assets/panels.z")
}

dependencies {
    implementation(platform(libs.spatial.bom))
    implementation(libs.spatial.core)
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.design)
    implementation(libs.spatial.ui.tracking)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.compose)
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
