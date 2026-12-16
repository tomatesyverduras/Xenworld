plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.xenworld.game"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.xenworld.game"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        // Filament trae .so para estas ABIs; arm64-v8a cubre casi todo móvil actual.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    buildTypes {
        release {
            // v1 sin ofuscación. En CI este APK sale SIN firma (app-release-unsigned.apk):
            // para publicarlo hay que firmarlo con una keystore (ver README > "Firma de release").
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // Motor de render de Google (PBR, Vulkan/OpenGL). 1.64.1 existe en Maven Central.
    implementation("com.google.android.filament:filament-android:1.64.1")
    // Permite compilar materiales Filament en tiempo de ejecución (sin necesitar matc).
    implementation("com.google.android.filament:filamat-android:1.64.1")
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.0.21")
}
