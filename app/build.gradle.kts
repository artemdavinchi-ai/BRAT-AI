 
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
    ndkVersion = "27.2.12479018"

    sourceSets.getByName("main").assets.directories.add(
        layout.buildDirectory.dir("generated/vulkan-shaders").get().asFile.absolutePath
    )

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

val compileVulkanComputeShader = tasks.register("compileVulkanComputeShader") {
    val shaderSource = layout.projectDirectory.file("src/main/shaders/compute_transform.comp")
    val generatedAssets = layout.buildDirectory.dir("generated/vulkan-shaders")
    inputs.file(shaderSource)
    outputs.dir(generatedAssets)

    doLast {
        val sdkRoot = System.getenv("ANDROID_HOME")
            ?: System.getenv("ANDROID_SDK_ROOT")
            ?: error("ANDROID_HOME/ANDROID_SDK_ROOT is required to compile Vulkan shaders")
        val ndkRoot = file("${sdkRoot}/ndk/27.2.12479018")
        val osName = System.getProperty("os.name").lowercase()
        val osArch = System.getProperty("os.arch").lowercase()
        val hostTag = when {
            osName.contains("win") -> "windows-x86_64"
            osName.contains("mac") && (osArch.contains("aarch64") || osArch.contains("arm64")) -> "darwin-arm64"
            osName.contains("mac") -> "darwin-x86_64"
            else -> "linux-x86_64"
        }
        val executableName = if (osName.contains("win")) "glslc.exe" else "glslc"
        val glslc = file("${ndkRoot}/shader-tools/${hostTag}/${executableName}")
        check(glslc.isFile) { "NDK glslc compiler not found: ${glslc}" }

        val outputFile = generatedAssets.get().file("shaders/compute_transform.comp.spv").asFile
        outputFile.parentFile.mkdirs()
        val compilerProcess = ProcessBuilder(
            glslc.absolutePath,
            "-O",
            shaderSource.asFile.absolutePath,
            "-o",
            outputFile.absolutePath
        ).redirectErrorStream(true).start()
        val compilerOutput = compilerProcess.inputStream.bufferedReader().use { it.readText() }
        val compilerExitCode = compilerProcess.waitFor()
        check(compilerExitCode == 0) {
            "glslc failed with exit code $compilerExitCode: $compilerOutput"
        }
    }
}

tasks.configureEach {
    if ((name.startsWith("merge") && name.endsWith("Assets")) || name.contains("LintVitalReportModel")) {
        dependsOn(compileVulkanComputeShader)
    }
}
