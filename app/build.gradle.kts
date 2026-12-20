plugins {
    id("com.android.application")
}

android {
    namespace = "com.bratai.assistant"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.bratai.assistant"
        minSdk = 26
        targetSdk = 36

        ndk {
            abiFilters += setOf("arm64-v8a")
        }

        // Android Gradle Plugin exposes per-variant CMake arguments here.
        // Keep the host SPIRV-Headers path limited to the opt-in Vulkan experiment.
        if (System.getenv("BRAT_ENABLE_VULKAN") == "1") {
            val spirvHeadersDir =
                System.getenv("SPIRV_HEADERS_CMAKE_DIR")
                    ?: "/usr/local/share/cmake/SPIRV-Headers"
            externalNativeBuild {
                cmake {
                    arguments += listOf("-DSPIRV-Headers_DIR=$spirvHeadersDir")
                }
            }
        }

        val buildNumber =
            System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

        // Continue the app-wide installable version sequence after versionCode 1135.
        // Do not derive versionCode from this feature branch's isolated Actions run number.
        versionCode = 1136
        versionName = "0.3.$buildNumber"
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
