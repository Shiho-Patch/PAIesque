plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "org.ojrandom.paiesque"
    compileSdk = 36  // CHANGED from 34 to 36 (required for Health Connect 1.1.0)

    buildFeatures {
        buildConfig = true
    }

    // F-Droid's official solution
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    defaultConfig {
        applicationId = "org.ojrandom.paiesque"
        minSdk = 34
        targetSdk = 34
        versionCode = 37
        versionName = "37"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Only configure signing if we're NOT in F-Droid build environment
    if (System.getenv("FDROID") != "true") {
        signingConfigs {
            create("release") {
                storeFile = file("../paiesque.keystore")
                storePassword = System.getenv("STORE_PASSWORD") ?: ""
                keyAlias = "paiesque"
                keyPassword = System.getenv("KEY_PASSWORD") ?: ""

                // Fix: Enable modern signing schemes with secure algorithms
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true

            // Only set signing config if it exists (not in F-Droid)
            if (System.getenv("FDROID") != "true") {
                signingConfig = signingConfigs.findByName("release")
            }

            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-DEBUG"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
    kotlinOptions {
        jvmTarget = "11"
    }
}

dependencies {
    // Main app dependencies
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.activity:activity:1.8.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("com.caverock:androidsvg:1.4")
    implementation("androidx.core:core-ktx:1.12.0")

    // Test dependencies (unchanged)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:4.11.0")
    testImplementation("androidx.test:core:1.5.0")
    testImplementation("org.robolectric:robolectric:4.10.3")

    // Android Test dependencies (unchanged)
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
    androidTestImplementation("org.mockito:mockito-android:4.11.0")

    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.preference:preference:1.2.1")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("androidx.cardview:cardview:1.0.0")

    // Health Connect - CHANGED: 1.1.0-alpha06 → 1.1.0 (stable)
    implementation("androidx.health.connect:connect-client:1.1.0")

    // Required for Java interop (unchanged)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-jdk8:1.7.3")
    // For ListenableFuture support
    implementation("androidx.concurrent:concurrent-futures:1.1.0")
    implementation ("com.google.guava:guava:31.0.1-android")
    implementation("org.jetbrains.kotlin:kotlin-reflect:1.9.22")

    implementation("org.jetbrains.kotlin:kotlin-stdlib:1.9.22")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
}