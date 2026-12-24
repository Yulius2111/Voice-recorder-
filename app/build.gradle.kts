plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Diisi workflow: -Pvc=<nomor build> -PGEMINI_KEY=<secret opsional>
val vc = (project.findProperty("vc") as String?)?.toIntOrNull() ?: 1
val geminiKey = (project.findProperty("GEMINI_KEY") as String?) ?: ""

android {
    namespace = "com.example.voicenote"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.voicenote"
        minSdk = 29
        targetSdk = 34
        versionCode = 1000 + vc  // selalu di atas build lama, walau nomor run workflow mulai dari 1 lagi
        versionName = "1.0.$vc"
        buildConfigField("String", "GEMINI_KEY", "\"$geminiKey\"")
    }

    // Keystore tetap (ikut di dalam zip) -> tanda tangan selalu sama -> APK baru bisa menimpa install lama.
    signingConfigs {
        create("app") {
            storeFile = file("keystore/voicenote.jks")
            storePassword = "voicenote"
            keyAlias = "voicenote"
            keyPassword = "voicenote"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("app")
        }
        debug {
            signingConfig = signingConfigs.getByName("app")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
}
