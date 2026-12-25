@file:OptIn(ExperimentalRoborazziApi::class)

import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import designsystem.CheckDesignSystem
import designtokens.GenerateDesignTokens
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

val appId = "com.afshinjalili.harf"
val nativeAbis = (findProperty("harf.abis") as String?)
    ?.split(",")
    ?.map(String::trim)
    ?.filter(String::isNotEmpty)
    ?: listOf("arm64-v8a", "armeabi-v7a", "x86_64")

android {
    namespace = appId
    compileSdk = libs.versions.app.compileSdk.get().toInt()

    defaultConfig {
        applicationId = appId
        minSdk = libs.versions.app.minSdk.get().toInt()
        targetSdk = libs.versions.app.targetSdk.get().toInt()
        versionCode = 2
        versionName = "0.2.0"
        ndk {
            abiFilters += nativeAbis
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.app.jvmTarget.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.app.jvmTarget.get())
    }

    androidResources {
        @Suppress("UnstableApiUsage")
        generateLocaleConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperties["robolectric.pixelCopyRenderMode"] = "hardware"
                it.maxHeapSize = "4096m"
            }
        }
    }

    dependenciesInfo {
        includeInApk = false
    }
}

kotlin {
    compilerOptions.jvmTarget = JvmTarget.fromTarget(libs.versions.app.jvmTarget.get())
}

// The Compose theme values, the window background and the Vazirmatn font resource come from
// design/tokens/tokens.json on every build.
val generateDesignTokens = tasks.register<GenerateDesignTokens>("generateDesignTokens") {
    tokens = rootProject.layout.projectDirectory.file("design/tokens/tokens.json")
    font = rootProject.layout.projectDirectory.file("../crates/harf/assets/Vazirmatn.ttf")
    namespace = appId
}

tasks.withType<Test>().configureEach {
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(libs.versions.app.testJdk.get())
    }
}

// Every @Preview is a screenshot test. The reference images live in src/test/screenshots and are
// committed; verifyRoborazziDebug fails on any difference.
roborazzi {
    outputDir = layout.projectDirectory.dir("src/test/screenshots")
    generateComposePreviewRobolectricTests {
        enable = true
        packages = listOf(appId)
        includePrivatePreviews = true
        robolectricConfig = mapOf("sdk" to "[36]", "qualifiers" to "RobolectricDeviceQualifiers.Pixel5")
    }
}

// Build tinyasr + tinylid Rust static libraries before CMake configures or links the JNI bridge.
val rustOutputDir = layout.buildDirectory.dir("rust")
val buildRust = tasks.register<Exec>("buildRust") {
    val script = rootProject.file("native/build_rust.sh")
    inputs.file(script)
    inputs.dir(rootProject.file("native/harf-rust"))
    inputs.dir(rootProject.file("../vendor/tinyasr"))
    inputs.dir(rootProject.file("../vendor/tinylid"))
    inputs.property("abis", nativeAbis.joinToString(","))
    outputs.dir(rustOutputDir)
    commandLine(listOf(script.absolutePath, rustOutputDir.get().asFile.absolutePath) + nativeAbis)
}

tasks.configureEach {
    if (name.startsWith("configureCMake") || name.startsWith("buildCMake")) {
        dependsOn(buildRust)
    }
}

// No colour, length, shape or font outside the theme owner.
val checkDesignSystem = tasks.register<CheckDesignSystem>("checkDesignSystem") {
    sources.from(fileTree("src/main/kotlin") { exclude("**/ui/theme/**") })
    sources.from(fileTree("src/main/res"))
    report = layout.buildDirectory.file("reports/design-system.txt")
}
tasks.named("check") { dependsOn(checkDesignSystem) }

androidComponents {
    onVariants { variant ->
        variant.sources.kotlin?.addGeneratedSourceDirectory(generateDesignTokens, GenerateDesignTokens::kotlinDir)
        variant.sources.res?.addGeneratedSourceDirectory(generateDesignTokens, GenerateDesignTokens::resDir)
        // The launcher and notification icons, as design/brand/build/android_icons.py draws them.
        variant.sources.res?.addStaticSourceDirectory(rootProject.file("design/brand/android/res").path)
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.savedstate)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.compose.preview.scanner.support)
    testImplementation(libs.composable.preview.scanner)
}
