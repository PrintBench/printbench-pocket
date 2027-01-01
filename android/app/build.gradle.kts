plugins {
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.kotlin.android") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
}

android {
    namespace = "com.owlmedia.printbench"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.owlmedia.printbench"
        minSdk = 26
        targetSdk = 36
        versionCode = 6
        versionName = "1.4.0"
    }
    buildFeatures { compose = true }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
    }
    sourceSets["debug"].assets.apply {
        val ios = if (file("../../ios/DemoArt").exists()) "../../ios" else "../.."
        srcDirs("$ios/DemoArt", "$ios/Pocket/Assets.xcassets/Vase.imageset")
        exclude("Contents.json")
    }
    testOptions.unitTests.isIncludeAndroidResources = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    val compose = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(compose)
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Scanning. ZXing is bundled so that it needs neither Google Play services nor a download.
    val camera = "1.6.2"
    implementation("androidx.camera:camera-camera2:$camera")
    implementation("androidx.camera:camera-lifecycle:$camera")
    implementation("androidx.camera:camera-view:$camera")
    implementation("com.google.zxing:core:3.6.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Keep workshop dates stable for screenshot comparisons.
tasks.withType<Test>().configureEach {
    systemProperty("pocket.demoDate", "2026-01-15")
}
