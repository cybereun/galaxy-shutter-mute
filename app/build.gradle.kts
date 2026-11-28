plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.shutter.mutes24"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.shutter.mutes24"
        minSdk = 29
        targetSdk = 35
        versionCode = 5
        versionName = "3.0.0"
        buildConfigField("String", "GITHUB_OWNER", "\"cybereun\"")
        buildConfigField("String", "GITHUB_REPO", "\"galaxy-shutter-mute\"")
    }

    signingConfigs {
        create("release") {
            val storePath = findProperty("RELEASE_STORE_FILE") as String?
            if (!storePath.isNullOrBlank() && file(storePath).exists()) {
                storeFile = file(storePath)
                storePassword = (findProperty("RELEASE_STORE_PASSWORD") as String?) ?: "shutter24"
                keyAlias = (findProperty("RELEASE_KEY_ALIAS") as String?) ?: "shutter"
                keyPassword = (findProperty("RELEASE_KEY_PASSWORD") as String?) ?: "shutter24"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val relStore = findProperty("RELEASE_STORE_FILE") as String?
            signingConfig = if (!relStore.isNullOrBlank() && file(relStore).exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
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

    buildFeatures {
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*"
            )
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")

    // In-app Wireless Debugging (ADB TLS 1.3 + SPAKE2 pairing)
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    implementation("org.bouncycastle:bcpkix-jdk15to18:1.81")
}
