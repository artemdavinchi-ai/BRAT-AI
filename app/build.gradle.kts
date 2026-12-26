plugins {
    id("com.android.application")
}

android {
    namespace = "com.bratai.assistant"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.bratai.assistant"
        minSdk = 26
        targetSdk = 36

        ndk {
            abiFilters += setOf("arm64-v8a")
        }

        val buildNumber =
            System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

        // Diagnostic build from the clean golden F32 baseline; preserve the app-wide install sequence.
        versionCode = 1154
        versionName = "0.3.5.11.4"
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
