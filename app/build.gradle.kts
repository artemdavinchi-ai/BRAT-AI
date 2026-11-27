import java.util.Base64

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

        val buildNumber =
            System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

        versionCode = buildNumber
        versionName = "0.1.$buildNumber"
    }

    signingConfigs {
        create("release") {
            val keystoreBase64 =
                System.getenv("BRAT_KEYSTORE_BASE64")

            val keystoreFile =
                rootProject.file("brat-release.jks")

            if (!keystoreBase64.isNullOrBlank()) {
                keystoreFile.writeBytes(
                    java.util.Base64.getMimeDecoder().decode(keystoreBase64)
                )
            }

            storeFile = keystoreFile
            storePassword =
                System.getenv("BRAT_KEYSTORE_PASSWORD")
            keyAlias = "brat-ai"
            keyPassword =
                System.getenv("BRAT_KEYSTORE_PASSWORD")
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
