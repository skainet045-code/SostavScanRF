plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val rustoreKeystoreFile = rootProject.file("keystore/rustore.jks")
val rustoreStorePassword = providers.environmentVariable("RUSTORE_STORE_PASSWORD").orNull
val rustoreKeyAlias = providers.environmentVariable("RUSTORE_KEY_ALIAS").orNull
val rustoreKeyPassword = providers.environmentVariable("RUSTORE_KEY_PASSWORD").orNull
val hasRustoreSigning = rustoreKeystoreFile.exists() &&
    !rustoreStorePassword.isNullOrBlank() &&
    !rustoreKeyAlias.isNullOrBlank() &&
    !rustoreKeyPassword.isNullOrBlank()

android {
    namespace = "ru.sostavscan.rf"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.sostavscan.rf"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlinOptions {
        jvmTarget = "21"
        freeCompilerArgs += listOf("-Xjvm-default=all")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    signingConfigs {
        if (hasRustoreSigning) {
            create("rustore") {
                storeFile = rustoreKeystoreFile
                storePassword = rustoreStorePassword
                keyAlias = rustoreKeyAlias
                keyPassword = rustoreKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = if (hasRustoreSigning) {
                signingConfigs.getByName("rustore")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        warningsAsErrors = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")

    // Bundled on-device ML Kit model; works offline after installation (Latin script only).
    // Bundled barcode model: detection is available immediately and works offline.\n    implementation("com.google.mlkit:barcode-scanning:17.3.0")\n    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Bundled Tesseract LSTM engine for offline Russian/Cyrillic OCR.
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlin:kotlin-test:2.1.20")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
