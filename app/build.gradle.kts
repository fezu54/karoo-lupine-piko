import org.gradle.api.JavaVersion.VERSION_11
import org.happycode.karoo.lupinepiko.build.KarooAppManifestSpec
import org.happycode.karoo.lupinepiko.build.KarooManifestJsonSerializer
import org.happycode.karoo.lupinepiko.build.KarooManifestVersionNormalizer
import org.happycode.karoo.lupinepiko.build.ReleaseNotesFormatter
import org.happycode.karoo.lupinepiko.build.ReleaseNotesGenerator
import java.io.File
import java.util.concurrent.TimeUnit

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kover)
    alias(libs.plugins.ksp)
}

android {
    namespace = "org.happycode.karoo.lupinepiko"
    compileSdk = 37

    defaultConfig {
        applicationId = "org.happycode.karoo.lupinepiko"
        minSdk = 26
        targetSdk = 37
        versionCode = (project.findProperty("versionCode") as? String)?.toInt() ?: 1
        versionName = KarooManifestVersionNormalizer.normalize(
            (project.findProperty("versionName") as? String) ?: "1.0"
        )
        buildConfigField("String", "VERSION_NAME", "\"${versionName}\"")
    }
    val keystoreFile = file("${System.getProperty("user.home")}/.keystore/karoo-lupine-piko.jks")
    val hasReleaseSigning = keystoreFile.exists() &&
        System.getenv("STORE_PASSWORD") != null &&
        System.getenv("KEY_ALIAS") != null &&
        System.getenv("KEY_PASSWORD") != null

    if (hasReleaseSigning) {
        signingConfigs {
            create("release") {
                storeFile = keystoreFile
                storePassword = System.getenv("STORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = VERSION_11
        targetCompatibility = VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.all {
            it.useJUnitPlatform()
            it.systemProperty("project.rootDir", rootProject.projectDir.absolutePath)
        }
        unitTests.isReturnDefaultValues = true
    }
}

kover {
    reports {
        filters {
            excludes {
                classes("*.BuildConfig", "*.R", "*.R$*", "*_Impl", "*_Impl$*")
            }
        }
    }
}

dependencies {
    implementation(libs.hammerhead.karoo.ext)
    implementation(libs.kable.core)
    implementation(libs.timber)
    implementation(libs.androidx.core.ktx)
    implementation(libs.bundles.androidx.lifeycle)
    implementation(libs.androidx.activity.compose)
    implementation(libs.bundles.compose.ui)
    implementation(libs.androidx.compose.icons.extended)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    testImplementation(libs.kotest.runner.junit5)
    testImplementation(libs.kotest.assertions.core)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
}

kotlin {
    jvmToolchain(21)
}

tasks.register("generateReleaseNotes") {
    description = "Generates release_notes.md with full details for release commits and titles for others."
    group = "publishing"

    val previousTag = (project.findProperty("prevTag") as? String) ?: System.getenv("prev_tag")
    val outputPath = (project.findProperty("outputFile") as? String) ?: "release_notes.md"
    val rootDir = rootProject.projectDir
    val targetFile = File(outputPath).let { if (it.isAbsolute) it else rootDir.resolve(outputPath) }

    outputs.upToDateWhen { false }
    outputs.file(targetFile)

    doLast {
        val process = ProcessBuilder(ReleaseNotesGenerator.gitLogArgs(previousTag))
            .directory(rootDir)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        val finished = process.waitFor(30, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            throw GradleException("git log timed out while generating release notes.")
        }
        if (process.exitValue() != 0) {
            throw GradleException("git log failed (exit ${process.exitValue()}): $output")
        }

        val commits = ReleaseNotesGenerator.parseGitLog(output)
        val notes = ReleaseNotesGenerator.generate(commits)
        targetFile.parentFile?.mkdirs()
        targetFile.writeText(notes)
        println("Generated ${targetFile.absolutePath} from ${commits.size} commits")
    }
}

tasks.register("generateManifest") {
    description = "Generates manifest.json for the Hammerhead Karoo Extension Library."
    group = "publishing"

    val outputFile = layout.buildDirectory.file("outputs/manifest/manifest.json")
    val appId = requireNotNull(android.defaultConfig.applicationId)
    val resolvedVersion = requireNotNull(android.defaultConfig.versionName)
    val resolvedVersionCode = requireNotNull(android.defaultConfig.versionCode)
    val baseUrl = (project.findProperty("manifestBaseUrl") as? String)
        ?: "https://github.com/fezu54/karoo-lupine-piko/releases/latest/download"
    val releaseNotesPath = project.findProperty("releaseNotesFile") as? String
    val inlineReleaseNotes = project.findProperty("releaseNotes") as? String
    val rootDir = rootProject.projectDir
    val resolvedNotesFile = releaseNotesPath?.let { path ->
        File(path).let { if (it.isAbsolute) it else rootDir.resolve(path) }
    }

    inputs.property("packageName", appId)
    inputs.property("versionName", resolvedVersion)
    inputs.property("versionCode", resolvedVersionCode)
    inputs.property("baseUrl", baseUrl)
    inputs.property("inlineReleaseNotes", inlineReleaseNotes ?: "")
    inputs.property("releaseNotesPath", releaseNotesPath ?: "")
    resolvedNotesFile?.let { file -> inputs.file(file).optional() }
    outputs.file(outputFile)

    doLast {
        val rawNotes = resolvedNotesFile?.takeIf { it.exists() }?.readText()
            ?: inlineReleaseNotes

        val screenshotFiles = listOf(
            "datafields_ride.png",
            "datafields_high_beam.png",
            "cockpit_main.png",
            "cockpit_settings.png",
            "cockpit_modes.png"
        )

        val spec = KarooAppManifestSpec(
            label = "Karoo Lupine Piko",
            packageName = appId,
            latestApkUrl = "$baseUrl/app-release.apk",
            latestVersion = resolvedVersion,
            latestVersionCode = resolvedVersionCode,
            iconUrl = "$baseUrl/karoo-lupine-piko.png",
            developer = "fezu54",
            description = "Control your Lupine Piko Bluetooth bike light directly from Hammerhead Karoo. " +
                "Includes one-tap high-beam and dimmed dazzle protection, an interactive brightness bar, " +
                "auto-dim when stopped, live battery and power telemetry fields, and low-battery alerts.",
            releaseNotes = ReleaseNotesFormatter.format(rawNotes),
            screenshotUrls = screenshotFiles.map { fileName -> "$baseUrl/$fileName" },
            tags = emptyList()
        )

        val target = outputFile.get().asFile
        target.parentFile.mkdirs()
        target.writeText(KarooManifestJsonSerializer.toJson(spec))
        println("Generated ${target.absolutePath} for version $resolvedVersion ($resolvedVersionCode)")
    }
}
