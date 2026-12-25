import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val keystoreProps = Properties().apply {
    val propsFile = rootProject.file("keystore.properties")
    if (propsFile.isFile) {
        propsFile.inputStream().use { load(it) }
    }
}

android {
    // Az 1. mérföldkő prototípusában megőrizzük az átvett modul eredeti névterét
    // (R és BuildConfig hivatkozások kompatibilitása), miközben az applicationId saját.
    namespace = "org.libreoffice"
    compileSdk = 35

    defaultConfig {
        applicationId = "hu.sajat.docviewer"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        ndk {
            abiFilters += "arm64-v8a"
        }

        // Szigorú csak olvasó mód (strippedUI)
        buildConfigField("boolean", "ALLOW_EDITING", "false")
        buildConfigField("String", "BUILD_ID_SHORT", "\"08dfbf04\"")
        buildConfigField("String", "VENDOR", "\"Saját Dokumentumnézegető\"")
        buildConfigField("String", "PRIVACY_POLICY_URL", "\"\"")

        vectorDrawables.useSupportLibrary = true
    }

    buildFeatures {
        buildConfig = true
    }

    packaging {
        jniLibs {
            // Az ellenőrzött F-Droid 26.2.7.3 APK-val egyezően (extractNativeLibs=true, tömörített .so)
            useLegacyPackaging = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    signingConfigs {
        if (keystoreProps.containsKey("storeFile")) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // Az első kiadási buildnél R8 kikapcsolva marad, hogy külön ellenőrizhető legyen a Release build és az aláírás
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }
}

dependencies {
    // Fordítási függőség a LOKitTileProvider.java 6 db com.sun.star.awt.Key konstansához
    compileOnly("org.libreoffice:libreoffice:24.8.4")

    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.1")
    implementation("androidx.preference:preference:1.2.1")
}
