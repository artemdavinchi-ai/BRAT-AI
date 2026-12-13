 
plugins {
    id("com.android.application")
}

android {
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    namespace = "com.bratai.assistant"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.bratai.assistant"
        minSdk = 26
        targetSdk = 36

        val buildNumber =
            System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

        versionCode = buildNumber
        versionName = "0.2.$buildNumber"
        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++17"
            }
        }
        shaders {
            glslcArgs += listOf("-O")
        }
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

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Experimental renderer spike only. Keep these dependencies off production until validated.
    implementation("com.google.android.filament:filament-android:1.75.1")
    implementation("com.google.android.filament:filamat-android:1.75.1")

    testImplementation("junit:junit:4.13.2")
}
