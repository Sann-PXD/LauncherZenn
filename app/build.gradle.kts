plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.ringan.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.ringan.launcher"
        minSdk = 24
        targetSdk = 34
        // versionCode naik tiap build, jadi APK baru selalu bisa menimpa
        val kode = (project.findProperty("vCode") as String?)?.toIntOrNull() ?: 1
        versionCode = kode
        versionName = "0.3.$kode"
    }

    // Kunci tetap (dibuat workflow) supaya update tidak perlu uninstall
    signingConfigs {
        create("zenn") {
            storeFile = file("../keystore/zenn.jks")
            storePassword = "zennlauncher"
            keyAlias = "zenn"
            keyPassword = "zennlauncher"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("zenn")
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
