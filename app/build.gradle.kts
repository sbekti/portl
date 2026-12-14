// Every build is signed with the Portl key when scripts/gradle-docker provides it, so a
// debug build and a release build are the same app and replace each other on a device.
val signingDir = providers.environmentVariable("PORTL_SIGNING").orNull?.let(::File)

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.bekti.portl"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
        }
    }
    buildToolsVersion = libs.versions.android.buildTools.get()

    defaultConfig {
        applicationId = "com.bekti.portl"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 1
        versionName = "0.1.0"
        ndk.abiFilters += providers.gradleProperty("abi").orElse("arm64-v8a").get()
    }

    signingConfigs {
        if (signingDir != null) {
            create("portl") {
                storeFile = signingDir.resolve("signing.p12")
                storeType = "pkcs12"
                storePassword = signingDir.resolve("signing-password").readText().trim()
                keyAlias = "portl"
                keyPassword = storePassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        signingConfigs.findByName("portl")?.let { key ->
            getByName("debug").signingConfig = key
            getByName("release").signingConfig = key
        }
    }

    buildFeatures { compose = true }
    testOptions {
        screenshotTests.create("screenshotTest") {
            engineVersion = libs.versions.screenshot.get()
            targetVariants.add("debug")
            dependencies {
                implementation(libs.androidx.compose.ui.tooling)
                implementation(libs.screenshot.validation)
            }
        }
    }

    // libdnstt.so is an executable, not a library: extract it so it can run.
    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += "**/libdnstt.so"
            // DataStore's shared counter is prebuilt without symbols to strip.
            keepDebugSymbols += "**/libdatastore_shared_counter.so"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.material3.adaptive.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.datastore)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
