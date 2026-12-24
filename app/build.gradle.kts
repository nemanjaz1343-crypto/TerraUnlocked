plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
// A Play artifact must not use the standalone APK self-update channel.
val terraDistribution = providers.gradleProperty("terraDistribution").orElse("github").get()
require(terraDistribution in setOf("github", "play")) { "Unknown TERRA distribution" }
val isPlayDistribution = terraDistribution == "play"
// Local-only test build can coexist with the signed public app. Never expose
// development catalog access in the store or release distribution.
val isCloudDev = providers.gradleProperty("terraCloudDev").orElse("false").get().toBooleanStrict()
val isPrivateTest = providers.gradleProperty("terraPrivateTest").orElse("false").get().toBooleanStrict()
// Local experiment that installs next to the official app, signed with this computer's debug key.
val isLocalTest = providers.gradleProperty("terraLocalTest").orElse("false").get().toBooleanStrict()
require(!isLocalTest || !isPlayDistribution) { "A local test is not a Play distribution" }
require(!isPrivateTest || !isPlayDistribution) { "Private testing is not a Play distribution" }
require(!isCloudDev || !isPlayDistribution) { "Cloud development is not a Play distribution" }
android {
    namespace = "com.terraunlocked"
    compileSdk = if (isPlayDistribution) 36 else 35
    buildFeatures { buildConfig = true }
    if (!isPlayDistribution) {
        sourceSets.getByName("debug").manifest.srcFile("src/github/AndroidManifest.xml")
        sourceSets.getByName("release").manifest.srcFile("src/github/AndroidManifest.xml")
    }
    testBuildType = if (System.getenv("TERRA_SIGNED_SMOKE") == "true") "release" else "debug"
    signingConfigs {
        create("stableRelease") {
            val storePath = System.getenv("TERRA_KEYSTORE_PATH")
            if (!storePath.isNullOrBlank()) {
                storeFile = file(storePath)
                storePassword = System.getenv("TERRA_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("TERRA_KEY_ALIAS")
                keyPassword = System.getenv("TERRA_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        getByName("debug") {
            buildConfigField("boolean", "CLOUD_DEVELOPMENT", isCloudDev.toString())
            if (isCloudDev) {
                applicationIdSuffix = ".cloudtest"
                versionNameSuffix = "-cloud-dev"
                manifestPlaceholders["terraAppLabel"] = "TERRA Cloud Dev"
            }
        }
        getByName("release") {
            buildConfigField("boolean", "CLOUD_DEVELOPMENT", isPrivateTest.toString())
            if (!System.getenv("TERRA_KEYSTORE_PATH").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("stableRelease")
            }
            isMinifyEnabled = false
            if (isLocalTest) {
                applicationIdSuffix = ".marina"
                manifestPlaceholders["terraAppLabel"] = "TERRA Marina"
                signingConfig = signingConfigs.getByName("debug")
            }        }
    }
    defaultConfig {
        applicationId = "com.terraunlocked"
        manifestPlaceholders["terraAppLabel"] = "TerraUnlocked"
        minSdk = 26
        targetSdk = if (isPlayDistribution) 36 else 35
        buildConfigField("boolean", "PLAY_DISTRIBUTION", isPlayDistribution.toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("boolean", "PRIVATE_TEST", isPrivateTest.toString())
        buildConfigField("boolean", "LOCAL_TEST", isLocalTest.toString())
        versionCode = 182
        versionName = "0.5.53"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.core:core:1.15.0")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("org.maplibre.gl:android-sdk:12.0.1")
    implementation("org.locationtech.jts:jts-core:1.19.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

// Keep instrumented visual-review captures with the existing uploaded test reports.
val collectDesignReview by tasks.registering(Copy::class) {
    from(layout.buildDirectory.dir("outputs/connected_android_test_additional_output"))
    include("**/design-*.png", "**/map-readiness.txt")
    into(layout.buildDirectory.dir("reports/androidTests/design-review"))
}
tasks.matching { it.name == "connectedDebugAndroidTest" }.configureEach {
    finalizedBy(collectDesignReview)
}
