
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile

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

        // Continue the app-wide installable version sequence after versionCode 1134.
        // Do not derive versionCode from this feature branch's isolated Actions run number.
        versionCode = 1135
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

val piperPhonemizeAar = layout.buildDirectory.file("third-party/piper-phonemize-1.6.1.aar")
val verifyPiperPhonemizeAar = tasks.register("verifyPiperPhonemizeAar") {
    outputs.file(piperPhonemizeAar)
    // Always re-check the pinned digest, but avoid downloading an intact copy.
    outputs.upToDateWhen { false }

    doLast {
        val aarFile = piperPhonemizeAar.get().asFile
        check(aarFile.parentFile.mkdirs() || aarFile.parentFile.isDirectory) {
            "Cannot create Piper Phonemize dependency directory"
        }

        val expectedSha256 = "e8cf1b31c85a199f3258144bc5c4c23b1ce942c3e5ed7fea7dd0d4227980e285"
        fun sha256(file: File): String =
            MessageDigest.getInstance("SHA-256")
                .digest(file.readBytes())
                .joinToString("") { "%02x".format(it) }

        if (!aarFile.isFile || sha256(aarFile) != expectedSha256) {
            val temporaryFile = File(aarFile.parentFile, "${aarFile.name}.download")
            temporaryFile.delete()
            URL(
                "https://github.com/csukuangfj/piper-phonemize/releases/download/v1.6.1/piper-phonemize-1.6.1.aar"
            ).openStream().use { input ->
                temporaryFile.outputStream().use { output -> input.copyTo(output) }
            }
            check(sha256(temporaryFile) == expectedSha256) {
                "Piper Phonemize AAR SHA-256 verification failed"
            }
            if (aarFile.exists()) check(aarFile.delete()) {
                "Cannot replace the previous Piper Phonemize AAR"
            }
            check(temporaryFile.renameTo(aarFile)) {
                "Cannot publish the verified Piper Phonemize AAR"
            }
        }

        ZipFile(aarFile).use { archive ->
            val entries = archive.entries().asSequence().map { it.name }.toList()
            check(entries.contains("jni/arm64-v8a/libpiper-phonemize-jni.so")) {
                "Piper Phonemize AAR does not contain the required arm64 JNI library"
            }
            check(entries.any { it.startsWith("assets/espeak-ng-data/") }) {
                "Piper Phonemize AAR does not contain bundled espeak-ng-data"
            }
        }
    }
}

dependencies {
    implementation(files(piperPhonemizeAar).builtBy(verifyPiperPhonemizeAar))
    implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v2.0.4")
    implementation("org.apache.commons:commons-compress:1.28.0")

    testImplementation("junit:junit:4.13.2")
}
