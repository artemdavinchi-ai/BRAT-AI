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

        // Continue the app-wide installable version sequence after versionCode 1135.
        // Do not derive versionCode from this feature branch's isolated Actions run number.
        versionCode = 1142
        // Per-run ARM F16xF32 path markers are included in this diagnostic build.
        versionName = "0.3.5.10.0"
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

    buildFeatures {
        buildConfig = true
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
