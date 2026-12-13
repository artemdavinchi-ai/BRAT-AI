import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

plugins {
    id("com.android.application")
}

abstract class CompileVulkanShaderSet : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val shaderSources: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val glslcExecutable: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun compileShaders() {
        val compiler = glslcExecutable.get().asFile
        check(compiler.isFile) { "NDK glslc compiler not found: $compiler" }
        val sources = shaderSources.files.sortedBy { it.name }
        check(sources.isNotEmpty()) { "No Vulkan shader sources were configured" }

        sources.forEach { source ->
            check(source.isFile) { "Vulkan shader source not found: $source" }
            val output = outputDirectory.file("shaders/${source.name}.spv").get().asFile
            output.parentFile.mkdirs()

            val process = ProcessBuilder(
                compiler.absolutePath,
                "-O",
                source.absolutePath,
                "-o",
                output.absolutePath
            ).redirectErrorStream(true).start()

            val compilerOutput = process.inputStream.bufferedReader().use { it.readText() }
            val exitCode = process.waitFor()
            check(exitCode == 0) {
                "glslc failed for ${source.name} with exit code $exitCode: $compilerOutput"
            }

            check(output.isFile && output.length() >= 20L) {
                "glslc produced an invalid or empty SPIR-V file: $output"
            }
            val magic = output.inputStream().use { stream ->
                ByteArray(4).also { bytes ->
                    check(stream.read(bytes) == 4) { "SPIR-V output is too short: $output" }
                }
            }
            check(magic.contentEquals(byteArrayOf(0x03, 0x02, 0x23, 0x07))) {
                "Generated shader does not contain the SPIR-V magic number: $output"
            }
        }
    }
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

// Register generated SPIR-V as a variant asset source. AGP now owns the
// producer/consumer dependency graph for packaging, lint and other asset tasks.
val hostOs = System.getProperty("os.name").lowercase()
val hostArch = System.getProperty("os.arch").lowercase()
val ndkHostTag = when {
    hostOs.contains("win") -> "windows-x86_64"
    hostOs.contains("mac") && (hostArch.contains("aarch64") || hostArch.contains("arm64")) -> "darwin-arm64"
    hostOs.contains("mac") -> "darwin-x86_64"
    else -> "linux-x86_64"
}
val glslcFileName = if (hostOs.contains("win")) "glslc.exe" else "glslc"

androidComponents {
    onVariants(selector().all()) { variant ->
        val variantTaskName = variant.name.replaceFirstChar { it.uppercase() }
        val compileShader = tasks.register<CompileVulkanShaderSet>(
            "compile${variantTaskName}VulkanShaders"
        ) {
            shaderSources.from(
                layout.projectDirectory.file("src/main/shaders/compute_transform.comp"),
                layout.projectDirectory.file("src/main/shaders/orb.vert"),
                layout.projectDirectory.file("src/main/shaders/orb.frag"),
                layout.projectDirectory.file("src/main/shaders/orb_geometry.comp"),
                layout.projectDirectory.file("src/main/shaders/matter_volume.comp"),
                layout.projectDirectory.file("src/main/shaders/matter_force.comp"),
                layout.projectDirectory.file("src/main/shaders/matter_integrate.comp")
            )
            glslcExecutable.set(
                sdkComponents.ndkDirectory.map { ndkDirectory ->
                    ndkDirectory.file("shader-tools/${ndkHostTag}/${glslcFileName}")
                }
            )
            outputDirectory.set(
                layout.buildDirectory.dir("generated/vulkan-shaders/${variant.name}")
            )
        }

        variant.sources.assets?.addGeneratedSourceDirectory(
            compileShader,
            CompileVulkanShaderSet::outputDirectory
        )
    }
}
