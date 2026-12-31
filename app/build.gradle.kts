plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val appVersionName: String = project.findProperty("appVersionName") as String? ?: "V4.0"
val appVersionCode: Int = (project.findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 200

android {
    namespace = "com.minimalpool"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.minimalpool"
        minSdk = 24
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        create("consistent") {
            storeFile = file("minimalpool.keystore")
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "minimalpool_pass"
            keyAlias = System.getenv("KEY_ALIAS") ?: "minimalpool"
            keyPassword = System.getenv("KEY_PASSWORD") ?: "minimalpool_pass"
        }
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("consistent")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("consistent")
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
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
}
