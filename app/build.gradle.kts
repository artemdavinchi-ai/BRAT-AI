plugins {
    id("com.android.application")
}

android {
    namespace = "com.bratai.assistant"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        applicationId = "com.bratai.assistant"
        minSdk = 26
        targetSdk = 36

        ndk {
            abiFilters += setOf("arm64-v8a")
        }

        // Native runtime is a single GGML CPU configuration; no backend/precision switches.

        val buildNumber =
            System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

        // Recovery build from the historical H-6d baseline. Must update over installed 1142.
        versionCode = 1143
        versionName = "0.3.5.10.1"
        buildConfigField("String", "BRAT_GIT_SHA", "\"${System.getenv("GITHUB_SHA") ?: "local"}\"")
        buildConfigField("String", "BRAT_GITHUB_RUN_ID", "\"${System.getenv("GITHUB_RUN_ID") ?: "local"}\"")
        buildConfigField("String", "BRAT_GITHUB_RUN_NUMBER", "\"${System.getenv("GITHUB_RUN_NUMBER") ?: "local"}\"")
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file("brat-release.jks")
            storePassword = System.getenv("BRAT_KEYSTORE_PASSWORD")
            keyAlias = "brat-ai"
            keyPassword = System.getenv("BRAT_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("org.apache.commons:commons-compress:1.28.0")

    testImplementation("junit:junit:4.13.2")
}